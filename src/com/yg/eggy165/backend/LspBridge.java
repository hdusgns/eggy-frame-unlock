package com.yg.eggy165.backend;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import com.whale.eggy120.PatchPipeline;

import io.github.libxposed.service.XposedService;

/**
 * 通过官方 libxposed-service 查询本模块在 LSPosed 里的状态，全程不需要 root：
 *   - 能拿到 XposedService binder：说明框架已识别并加载了本模块（现代 API 模块）
 *   - XposedService.getScope()：当前模块已勾选的作用域包名列表 → 判断是否包含蛋仔派对
 *   - XposedService.getFrameworkName()/getFrameworkVersion()/getApiVersion()：框架信息
 *
 * binder 由 LSPosed daemon 经 XposedProvider 递进来（见 EggyApp），本类只保存状态并通知 UI。
 */
public final class LspBridge {

    public static final String MODULE_PKG = "com.yg.eggy165";
    public static final String TARGET_PKG = "com.netease.party";

    public interface Listener {
        void onLspStateChanged();
    }

    public static final class Status {
        public boolean serviceBound;
        public boolean scopeOk;
        public String frameworkName = "";
        public String frameworkVersion = "";
        public int apiVersion = 0;
        public String error = "";
    }

    private static volatile XposedService service;
    private static volatile List<String> scope = Collections.emptyList();
    private static volatile String frameworkName = "";
    private static volatile String frameworkVersion = "";
    private static volatile int apiVersion = 0;
    private static volatile String error = "";
    private static volatile Listener listener;

    private LspBridge() {
    }

    public static void setListener(Listener l) {
        listener = l;
    }

    public static void onServiceBind(XposedService svc) {
        service = svc;
        error = "";
        try {
            frameworkName = svc.getFrameworkName();
            frameworkVersion = svc.getFrameworkVersion();
            apiVersion = svc.getApiVersion();
        } catch (Throwable t) {
            error = "info: " + t;
        }
        refresh();
        notifyListener();
    }

    public static void onServiceDied(XposedService svc) {
        if (service == svc) {
            service = null;
            scope = Collections.emptyList();
            error = "";
            notifyListener();
        }
    }

    public static void setError(String msg) {
        error = msg == null ? "" : msg;
        notifyListener();
    }

    /** 重新向框架 binder 读取一次作用域；binder 调用很轻量，建议在后台线程调用。 */
    public static void refresh() {
        XposedService s = service;
        if (s == null) return;
        try {
            List<String> sc = s.getScope();
            scope = sc == null ? Collections.<String>emptyList() : new ArrayList<String>(sc);
            if (error.startsWith("info:") || error.startsWith("scope:")) error = "";
        } catch (Throwable t) {
            error = "scope: " + t;
        }
        notifyListener();
    }

    public static Status snapshot() {
        Status st = new Status();
        st.serviceBound = service != null;
        st.scopeOk = scope.contains(TARGET_PKG);
        st.frameworkName = frameworkName;
        st.frameworkVersion = frameworkVersion;
        st.apiVersion = apiVersion;
        st.error = error;
        return st;
    }

    /** 蛋仔进程里的模块回报的实际脚本状态（App 无文件权限时用它显示真实帧状态）。 */
    public static final class ActualState {
        /** -1 未知 / 0 原版 / N 已载入 N 帧补丁 */
        public int fps = -1;
        public String sha = "";
        public long at = 0L;
        /** 模块侧 ScriptStore.inspect 的结果码：确认当前脚本身份与账本/备份是否一致 */
        public int verdict = -1;
        public boolean stateValid = false;
        public boolean backupValid = false;
        public boolean auxStale = false;

        public boolean hasReport() {
            return at > 0L;
        }
    }

    /**
     * 读取「蛋仔进程里的模块广播回来、并已由 ScriptStateReceiver 落盘」的真实状态。
     * 模块侧 RemotePreferences 是只读实现，不能再从远程偏好读状态。
     */
    public static ActualState readActualState(Context context) {
        ActualState a = new ActualState();
        if (context == null) return a;
        try {
            SharedPreferences p = context.getSharedPreferences(PatchGuard.STATUS_STORE, Context.MODE_PRIVATE);
            a.at = p.getLong(PatchGuard.KEY_ACTUAL_AT, 0L);
            a.sha = p.getString(PatchGuard.KEY_ACTUAL_SHA, "");
            a.fps = p.getInt(PatchGuard.KEY_ACTUAL_FPS, -1);
            a.verdict = p.getInt(PatchGuard.KEY_ACTUAL_VERDICT, -1);
            a.stateValid = p.getBoolean(PatchGuard.KEY_ACTUAL_STATE_VALID, false);
            a.backupValid = p.getBoolean(PatchGuard.KEY_ACTUAL_BACKUP_VALID, false);
            a.auxStale = p.getBoolean(PatchGuard.KEY_ACTUAL_AUX_STALE, false);
            if (a.at <= 0L || a.fps < 0 || (a.fps > 0 && !PatchPipeline.isSupportedFps(a.fps))) {
                a.fps = -1;
            }
        } catch (Throwable t) {
            a.fps = -1;
        }
        return a;
    }

    public interface ScopeRequestCallback {
        void onResult(boolean ok, String message);
    }

    /**
     * 直接通过 libxposed-service 向框架申请把「蛋仔派对」加入本模块作用域。
     * 框架会在 LSPosed 里弹出用户确认框；用户允许后回调 onScopeRequestApproved。
     */
    public static void requestScope(final ScopeRequestCallback cb) {
        final XposedService s = service;
        if (s == null) {
            if (cb != null) cb.onResult(false, "未连接 LSPosed 服务，请先在 LSPosed 启用模块");
            return;
        }
        try {
            s.requestScope(Collections.singletonList(TARGET_PKG), new XposedService.OnScopeEventListener() {
                @Override
                public void onScopeRequestApproved(List<String> scopes) {
                    refresh();
                    if (cb != null) cb.onResult(true, "LSPosed 已允许：蛋仔派对已加入作用域");
                }

                @Override
                public void onScopeRequestFailed(String message) {
                    error = "requestScope: " + (message == null ? "失败" : message);
                    notifyListener();
                    if (cb != null) cb.onResult(false, message == null ? "作用域请求被拒绝" : message);
                }
            });
        } catch (Throwable t) {
            if (cb != null) cb.onResult(false, "requestScope 异常: " + t);
        }
    }

    /**
     * LSPosed 模式下的「载入 / 恢复」指令通道：
     * 通过 libxposed Remote Preferences 把 cmd + seq 写入框架，蛋仔进程里的模块轮询到新 seq 后执行，
     * 完全不需要 root / Shizuku，也不会和 Shizuku 通道互相抢权限。
     */
    public static boolean sendCommand(String cmd) {
        return sendCommand(cmd, PatchPipeline.TARGET_FPS);
    }

    public static boolean sendCommand(String cmd, int fps) {
        XposedService s = service;
        if (s == null) {
            error = "cmd: 服务未连接";
            notifyListener();
            return false;
        }
        if (!PatchGuard.CMD_PATCH.equals(cmd) && !PatchGuard.CMD_RESTORE.equals(cmd)
                && !PatchGuard.CMD_KILL.equals(cmd)) {
            return false;
        }
        if (PatchGuard.CMD_PATCH.equals(cmd) && !PatchPipeline.isSupportedFps(fps)) {
            error = "cmd: 不支持的帧率 " + fps;
            notifyListener();
            return false;
        }
        try {
            SharedPreferences p = s.getRemotePreferences(PatchGuard.PREF_GROUP);
            if (p == null) {
                error = "cmd: 远程偏好不可用";
                notifyListener();
                return false;
            }
            boolean ok = p.edit()
                    .putString(PatchGuard.KEY_CMD, cmd)
                    .putInt(PatchGuard.KEY_LIMIT, fps)
                    .putLong(PatchGuard.KEY_SEQ, System.currentTimeMillis())
                    .commit();
            if (!ok) error = "cmd: 写入失败";
            return ok;
        } catch (Throwable t) {
            error = "cmd: " + t;
            notifyListener();
            return false;
        }
    }

    private static void notifyListener() {
        final Listener l = listener;
        if (l == null) return;
        try {
            l.onLspStateChanged();
        } catch (Throwable ignored) {
        }
    }
}

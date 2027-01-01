package com.yg.eggy165.backend;

import android.content.Context;

import com.whale.eggy120.PatchPipeline;

import java.io.File;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Shizuku 模式的全部业务步骤（与 UI 解耦）：
 * 停蛋仔 → 读当前 script.npk 校验 → 备份原版 → 复制到 App 外置目录 → PatchPipeline(165) →
 * 原子写回游戏 Documents → 校验 SHA256 → 启动蛋仔。
 *
 *  UI 只需调用 {@link #runAsync(Context, Listener)} 并展示 Listener 回调。
 */
public final class PatchFlow {

    public static final String GAME_PKG = "com.netease.party";
    public static final String DOCS_DIR = "/sdcard/Android/data/com.netease.party/files/NeoX/Documents";
    public static final String SCRIPT_PATH = DOCS_DIR + "/script.npk";
    public static final String BACKUP_PATH = DOCS_DIR + "/" + ScriptStore.ORIG;
    public static final String CACHE_PATH = DOCS_DIR + "/" + ScriptStore.CACHE;
    public static final String TMP_PATH = DOCS_DIR + "/.script.npk.tmp.eggy_frame_unlock";
    /** 旧版 .eggy165_* 数据文件迁移为新名字（不覆盖已有新文件）。 */
    private static final String LEGACY_MIGRATE_CMD =
            "D='" + DOCS_DIR + "'; " +
            "[ -f \"$D/" + ScriptStore.LEGACY_ORIG + "\" ] && [ ! -f \"$D/" + ScriptStore.ORIG + "\" ] && mv -f \"$D/" + ScriptStore.LEGACY_ORIG + "\" \"$D/" + ScriptStore.ORIG + "\"; " +
            "[ -f \"$D/" + ScriptStore.LEGACY_PREV + "\" ] && [ ! -f \"$D/" + ScriptStore.PREV + "\" ] && mv -f \"$D/" + ScriptStore.LEGACY_PREV + "\" \"$D/" + ScriptStore.PREV + "\"; " +
            "[ -f \"$D/" + ScriptStore.LEGACY_STATE + "\" ] && [ ! -f \"$D/" + ScriptStore.STATE + "\" ] && mv -f \"$D/" + ScriptStore.LEGACY_STATE + "\" \"$D/" + ScriptStore.STATE + "\"; " +
            "[ -f \"$D/" + ScriptStore.LEGACY_CACHE + "\" ] && [ ! -f \"$D/" + ScriptStore.CACHE + "\" ] && mv -f \"$D/" + ScriptStore.LEGACY_CACHE + "\" \"$D/" + ScriptStore.CACHE + "\"";

    /** 进度/日志回调；回调发生在后台线程，UI 需自己切回主线程。 */
    public interface Listener {
        void onLog(String line);

        void onProgress(int percent, String label);

        void onFinished(boolean ok, String summary);
    }

    /** 可替换的命令执行器（真机用 Shizuku；测试用假的）。 */
    public interface ShellRunner {
        Shell.Result run(String cmd);
    }

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);

    private PatchFlow() {
    }

    public static boolean isRunning() {
        return RUNNING.get();
    }

    /** 在后台线程跑完整流程；已有任务在跑时直接回调失败。 */
    public static void runAsync(final Context ctx, final Listener listener) {
        if (!RUNNING.compareAndSet(false, true)) {
            if (listener != null) {
                listener.onLog("已有修补任务在运行，请稍候");
                listener.onFinished(false, "正在运行");
            }
            return;
        }
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = false;
                try {
                    ok = runInternal(ctx, listener, new ShellRunner() {
                        @Override
                        public Shell.Result run(String cmd) {
                            return Shell.run(cmd);
                        }
                    });
                } catch (Throwable t) {
                    if (listener != null) listener.onLog("失败: " + t);
                } finally {
                    RUNNING.set(false);
                }
                if (listener != null) listener.onFinished(ok, ok ? "165 帧补丁完成" : "修补失败，详见日志");
            }
        }, "eggy165-patch");
        t.setDaemon(true);
        t.start();
    }

    /**
     * 同步执行完整流程（供测试或 UI 自己起线程时调用）。
     * 返回是否成功；任何异常都会被捕获并回调到 listener。
     */
    public static boolean runInternal(Context ctx, Listener l, ShellRunner runner) {
        if (ctx == null || runner == null) {
            log(l, "失败: 参数为空");
            return false;
        }
        final File appDir = ctx.getExternalFilesDir(null);
        if (appDir == null) {
            log(l, "失败: 没有可用的外部存储目录");
            return false;
        }
        try {
            log(l, "========== 开始修补 165 帧 ==========");
            progress(l, 5, "停止蛋仔");
            Shell.Result r = runner.run("am force-stop " + GAME_PKG);
            log(l, "停止蛋仔: " + r.summary());
            runner.run(LEGACY_MIGRATE_CMD);

            progress(l, 12, "检查当前热更脚本");
            r = runner.run("sha256sum '" + SCRIPT_PATH + "'");
            log(l, "当前脚本: " + r.summary());
            boolean alreadyFinal = r.output.toLowerCase().contains(PatchPipeline.KNOWN_FINAL_SHA256.toLowerCase());
            String cacheProbe = runner.run("test -f '" + CACHE_PATH + "' && echo has_cache || echo no_cache").output;
            boolean hasCache = cacheProbe.contains("has_cache");

            progress(l, 20, "备份原版脚本");
            if (!alreadyFinal && !hasCache) {
                r = runner.run("cp '" + SCRIPT_PATH + "' '" + BACKUP_PATH + "'");
                log(l, "备份原版: " + r.summary());
                if (!r.ok()) throw new Exception("备份原版失败: " + r.summary());
            } else {
                log(l, "当前已是补丁版（或已有缓存），跳过原版备份");
            }

            progress(l, 30, "读取脚本到本 App");
            File in = new File(appDir, "in.npk");
            File out = new File(appDir, "out.npk");
            if (in.exists()) in.delete();
            if (out.exists()) out.delete();
            r = runner.run("cp '" + SCRIPT_PATH + "' '" + in.getAbsolutePath() + "'");
            log(l, "复制脚本到本 App: " + r.summary());
            if (!r.ok() || !in.exists() || in.length() == 0) {
                throw new Exception("复制脚本失败: " + r.summary());
            }

            progress(l, 40, "解析 NPK 并打入 165 帧补丁（约 2 秒）");
            PatchPipeline.Outcome o = PatchPipeline.apply(in, out);
            log(l, "打补丁: ok=" + o.ok + " already=" + o.already + " " + o.message);
            if (!o.ok) throw new Exception("打补丁失败: " + o.message);

            progress(l, 80, "原子写回游戏脚本");
            r = runner.run("cp '" + out.getAbsolutePath() + "' '" + TMP_PATH + "' && chmod 660 '" + TMP_PATH
                    + "' && mv -f '" + TMP_PATH + "' '" + SCRIPT_PATH + "'");
            log(l, "写回脚本: " + r.summary());
            if (!r.ok()) throw new Exception("写回脚本失败: " + r.summary());

            progress(l, 90, "校验写回结果");
            String after = runner.run("sha256sum '" + SCRIPT_PATH + "'").output;
            log(l, "写回后脚本: " + after);
            if (!after.toLowerCase().contains(o.sha256.toLowerCase())) {
                throw new Exception("写回后校验不一致，期望 " + o.sha256);
            }

            progress(l, 95, "启动蛋仔");
            r = runner.run("monkey -p " + GAME_PKG + " -c android.intent.category.LAUNCHER 1");
            log(l, "启动蛋仔: " + r.summary());

            progress(l, 100, "完成");
            log(l, "全部完成 ✓ 进游戏后到 设置→界面→帧率 选 165帧");
            return true;
        } catch (Throwable t) {
            log(l, "失败: " + t);
            return false;
        }
    }

    private static void log(Listener l, String s) {
        if (l != null) l.onLog(s);
    }

    private static void progress(Listener l, int percent, String label) {
        if (l != null) l.onProgress(percent, label);
    }
}

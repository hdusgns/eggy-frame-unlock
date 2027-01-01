package com.yg.eggy165.backend;

import android.content.Context;
import android.os.Environment;

import com.whale.eggy120.PatchPipeline;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 脚本管理（Shizuku / root shell 路径，以及「LSPosed 未生效时的本地后台」）：
 *  - 所有判断都走 ScriptStore 的账本 / 两份备份 / auxFp 规则
 *  - 文件操作用 shell 执行（App 进程本身没有蛋仔 Android/data 的访问权限）
 *  - 写回一律 临时文件 → chmod → mv 原子替换 → 重读 SHA 校验
 *  - 账本丢失 / 未知脚本 / 备份不一致 → 拒绝改动并给出「修复客户端」指引
 */
public final class ScriptManager {

    public static final String DOCS = "/sdcard/Android/data/com.netease.party/files/NeoX/Documents";
    public static final String SCRIPT = DOCS + "/script.npk";
    public static final String ORIG = DOCS + "/" + ScriptStore.ORIG;
    public static final String PREV = DOCS + "/" + ScriptStore.PREV;
    public static final String STATE = DOCS + "/" + ScriptStore.STATE;
    public static final String CACHE = DOCS + "/" + ScriptStore.CACHE;
    public static final String SP = DOCS + "/script_patch.npk";
    public static final String GAME_LOG = "/sdcard/Android/data/com.netease.party/files/NeoX/log.txt";
    public static final String LOCK_DIR = DOCS + "/" + ScriptStore.LOCK + ".d";

    private static final AtomicBoolean RUNNING = new AtomicBoolean(false);
    private static final Pattern SHA = Pattern.compile("[0-9a-fA-F]{64}");

    private ScriptManager() {}

    public interface Listener {
        void onLog(String line);
        void onFinished(boolean ok, boolean apply, String summary);
    }

    /** 给 UI 用的状态快照（字段名保持与旧版兼容，另加 verdict / needRepair / canRestore 等）。 */
    public static final class State {
        public boolean canRead;
        public boolean patched;
        public boolean currentBase;
        public boolean needRepair;
        public boolean auxStale;
        public boolean hasLedger;
        public boolean backupValid;
        public boolean canLoad;
        public boolean canRestore;
        public boolean cache;
        public int fps;
        public int verdict;
        public String label = "";
        public String detail = "";
        public String fpsText = "";
        public String scriptSha = "";
        public String backupSha = "";
        public String origSha = "";
        public String prevSha = "";
        public String stateJson = "";
        public String auxFp = "";
    }

    public static boolean isRunning() {
        return RUNNING.get();
    }

    /** 旧版 .eggy165_* 数据文件迁移为新名字（不覆盖已有新文件）；无权限时静默忽略。 */
    private static void migrateLegacyViaShell() {
        try {
            String[][] pairs = {
                    {ScriptStore.LEGACY_ORIG, ScriptStore.ORIG},
                    {ScriptStore.LEGACY_PREV, ScriptStore.PREV},
                    {ScriptStore.LEGACY_STATE, ScriptStore.STATE},
                    {ScriptStore.LEGACY_CACHE, ScriptStore.CACHE}
            };
            StringBuilder sb = new StringBuilder();
            for (String[] p : pairs) {
                String o = DOCS + "/" + p[0], n = DOCS + "/" + p[1];
                sb.append("[ -f '").append(o).append("' ] && [ ! -f '").append(n)
                        .append("' ] && mv -f '").append(o).append("' '").append(n).append("' 2>/dev/null; ");
            }
            PrivShell.run(sb.toString());
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ 检查

    public static State inspect() {
        State st = new State();
        migrateLegacyViaShell();
        String cmd = "echo @@CUR; sha256sum '" + SCRIPT + "' 2>&1; "
                + "echo @@ORIG; sha256sum '" + ORIG + "' 2>&1; "
                + "echo @@PREV; sha256sum '" + PREV + "' 2>&1; "
                + "echo @@STATE; cat '" + STATE + "' 2>&1; echo; "
                + "echo @@SP; sha256sum '" + SP + "' 2>&1; "
                + "echo @@LOG; tail -c 16384 '" + GAME_LOG + "' 2>&1 | grep -a 'RS_VER' | tail -n 1; "
                + "echo @@END";
        PrivShell.Result r;
        try {
            r = PrivShell.run(cmd);
        } catch (Throwable t) {
            st.canRead = false;
            st.label = "无法读取脚本状态";
            st.detail = String.valueOf(t);
            return st;
        }
        String out = r == null ? "" : r.output;
        if (out == null) out = "";
        if (out.isEmpty() && r != null && !r.ok()) {
            st.canRead = false;
            st.label = "需要 root 或 Shizuku 授权";
            st.detail = r.summary();
            return st;
        }

        String curSec = section(out, "@@CUR", "@@ORIG");
        String origSec = section(out, "@@ORIG", "@@PREV");
        String prevSec = section(out, "@@PREV", "@@STATE");
        String stateSec = section(out, "@@STATE", "@@SP");
        String spSec = section(out, "@@SP", "@@LOG");
        String logSec = section(out, "@@LOG", "@@END");

        String curSha = firstSha(curSec);
        String origSha = firstSha(origSec);
        String prevSha = firstSha(prevSec);
        String stateJson = looksLikeJson(stateSec) ? stateSec : "";
        String auxFp = ScriptStore.auxFp(firstSha(spSec), ScriptStore.extractRsVer(logSec));

        ScriptStore.Inspect iv;
        try {
            iv = ScriptStore.inspect(curSha, origSha, prevSha, stateJson, auxFp, 0);
        } catch (Throwable t) {
            st.canRead = false;
            st.label = "状态检查失败";
            st.detail = String.valueOf(t);
            return st;
        }

        st.canRead = true;
        st.scriptSha = iv.curSha;
        st.origSha = iv.origSha;
        st.prevSha = iv.prevSha;
        st.backupSha = iv.origSha;
        st.verdict = iv.code;
        st.fps = iv.state != null ? iv.state.fps : 0;
        st.fpsText = iv.fpsText;
        st.patched = iv.currentIsPatched;
        st.currentBase = iv.currentIsBase;
        st.auxStale = iv.auxStale;
        st.hasLedger = iv.stateValid;
        st.backupValid = iv.backupValid;
        st.stateJson = stateJson;
        st.auxFp = auxFp;
        st.needRepair = (iv.code == ScriptStore.C_REPAIR || iv.code == ScriptStore.C_LEDGER_LOST);
        st.canLoad = ScriptStore.canLoadFromInspect(iv.code);
        st.canRestore = iv.currentIsPatched && iv.backupValid;
        st.detail = iv.message;

        switch (iv.code) {
            case ScriptStore.C_PATCHED:
                st.label = st.fps + " 帧补丁版";
                break;
            case ScriptStore.C_ORIGINAL:
                st.label = "原版";
                break;
            case ScriptStore.C_BASE_NEW_VERSION:
                st.label = "原版（已更新）";
                break;
            case ScriptStore.C_PATCHED_STALE:
                st.label = st.fps + " 帧补丁版（已过期）";
                break;
            case ScriptStore.C_UNKNOWN:
                st.label = "未知（脚本已变化）";
                break;
            case ScriptStore.C_REPAIR:
            case ScriptStore.C_LEDGER_LOST:
                st.label = "需要修复客户端";
                break;
            case ScriptStore.C_NO_LEDGER:
                st.label = "尚未建立账本";
                break;
            case ScriptStore.C_MISSING:
                st.label = "未找到脚本";
                break;
            default:
                st.label = "未知状态";
                break;
        }
        return st;
    }

    private static String section(String out, String start, String end) {
        int i = out.indexOf(start);
        if (i < 0) return "";
        i += start.length();
        int j = out.indexOf(end, i);
        if (j < 0) j = out.length();
        return out.substring(i, j).trim();
    }

    private static String firstSha(String s) {
        if (s == null) return "";
        Matcher m = SHA.matcher(s);
        return m.find() ? m.group().toLowerCase() : "";
    }

    private static boolean looksLikeJson(String s) {
        if (s == null) return false;
        String t = s.trim();
        return t.startsWith("{") && t.endsWith("}");
    }

    // ------------------------------------------------------------------ 应用（打补丁/换帧率）

    public static void applyAsync(final Context ctx, final int fps, final Listener l) {
        if (!PatchPipeline.isSupportedFps(fps)) {
            l.onFinished(false, true, "不支持的帧率: " + fps);
            return;
        }
        if (!RUNNING.compareAndSet(false, true)) {
            l.onFinished(false, true, "已有任务在运行");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean lockHeld = false;
                try {
                    lockHeld = lockDir();
                    if (!lockHeld) throw new Exception("另一个修补/恢复操作正在进行（若确认没有在运行，请重启本应用）");

                    l.onLog("停止蛋仔");
                    shell("am force-stop com.netease.party");

                    State st = inspect();
                    if (!st.canRead) throw new Exception(st.detail.isEmpty() ? st.label : st.detail);
                    if (!st.canLoad) throw new Exception(st.detail.isEmpty() ? st.label : st.detail);

                    if (st.verdict == ScriptStore.C_PATCHED && st.fps == fps && !st.auxStale) {
                        l.onLog("已是 " + fps + " 帧补丁版");
                        l.onFinished(true, true, "已是同一帧率，未改动");
                        return;
                    }

                    boolean sourceIsOrig = (st.verdict == ScriptStore.C_PATCHED_STALE || st.verdict == ScriptStore.C_PATCHED);
                    String sourcePath = sourceIsOrig ? ORIG : SCRIPT;
                    String baseSha = sourceIsOrig ? st.origSha : st.scriptSha;
                    boolean needNewOrig = !sourceIsOrig && (!st.hasLedger || st.verdict == ScriptStore.C_BASE_NEW_VERSION);
                    if (!ScriptStore.isValidSha(baseSha)) throw new Exception("缺少可用原版信息，已拒绝改动。" + ScriptStore.REPAIR_HINT);

                    File appDir = stageDir();
                    File in = new File(appDir, "in.npk");
                    File out = new File(appDir, "out.npk");
                    File newOrig = new File(appDir, "neworig.npk");
                    ScriptStore.deleteQuiet(in);
                    ScriptStore.deleteQuiet(out);
                    ScriptStore.deleteQuiet(newOrig);

                    l.onLog("当前状态：" + st.label);
                    l.onLog("复制脚本");
                    PrivShell.Result cp = shell("cp '" + sourcePath + "' '" + in.getAbsolutePath() + "'");
                    if (!cp.ok() || !in.isFile() || in.length() == 0) throw new Exception("复制脚本失败: " + cp.summary());

                    if (!sourceIsOrig) {
                        int d = PatchPipeline.detectPatched(in);
                        if (d != 0) {
                            throw new Exception("当前脚本不是可识别的干净原版（" + (d == 1 ? "检测到已有补丁" : "无法解析")
                                    + "），已拒绝改动。" + ScriptStore.REPAIR_HINT);
                        }
                    }

                    if (needNewOrig) {
                        l.onLog("备份原版");
                        PrivShell.Result c2 = shell("cp '" + SCRIPT + "' '" + newOrig.getAbsolutePath() + "'");
                        if (!c2.ok() || !newOrig.isFile() || !PatchPipeline.sha256Hex(newOrig).equalsIgnoreCase(baseSha)) {
                            throw new Exception("原版备份准备失败（校验不一致）");
                        }
                    }

                    l.onLog("打 " + fps + " 帧补丁");
                    PatchPipeline.Outcome o = PatchPipeline.apply(in, out, fps);
                    if (o == null || !o.ok) throw new Exception(o == null ? "补丁失败" : o.message);
                    String newSha = PatchPipeline.sha256Hex(out);
                    if (!newSha.equalsIgnoreCase(o.sha256)) throw new Exception("补丁产物校验不一致");

                    l.onLog("写回脚本");
                    String tmp = DOCS + "/.script.npk.tmp." + System.nanoTime();
                    PrivShell.Result w = shell("cp '" + out.getAbsolutePath() + "' '" + tmp + "' && chmod 660 '" + tmp
                            + "' && mv -f '" + tmp + "' '" + SCRIPT + "'");
                    if (!w.ok()) throw new Exception("写回失败: " + w.summary());
                    l.onLog("校验通过");
                    String after = firstSha(shellOut("sha256sum '" + SCRIPT + "'"));
                    if (!after.equalsIgnoreCase(newSha)) throw new Exception("写回后校验不一致");

                    if (needNewOrig) {
                        l.onLog("备份原版");
                        if (st.hasLedger && ScriptStore.isValidSha(st.origSha) && !st.origSha.equalsIgnoreCase(baseSha)) {
                            PrivShell.Result rot = shell("cp '" + ORIG + "' '" + PREV + ".tmp' && mv -f '" + PREV + ".tmp' '" + PREV + "'");
                            if (!rot.ok()) throw new Exception("轮换旧原版备份失败: " + rot.summary());
                        }
                        PrivShell.Result bw = shell("cp '" + newOrig.getAbsolutePath() + "' '" + ORIG + ".tmp' && mv -f '" + ORIG + ".tmp' '" + ORIG + "'");
                        if (!bw.ok()) throw new Exception("写入原版备份失败: " + bw.summary());
                        String origAfter = firstSha(shellOut("sha256sum '" + ORIG + "'"));
                        if (!origAfter.equalsIgnoreCase(baseSha)) throw new Exception("原版备份写回校验不一致");
                    }

                    l.onLog("更新账本");
                    ScriptStore.State ns = new ScriptStore.State();
                    ns.baseSha = baseSha;
                    ns.patchedSha = newSha;
                    ns.fps = fps;
                    ns.baseSize = in.length();
                    ns.patchSize = out.length();
                    ns.updatedAt = System.currentTimeMillis();
                    ns.auxFp = st.auxFp;
                    String json = ScriptStore.stateToJson(ns);
                    if (json.isEmpty()) throw new Exception("账本序列化失败");
                    File stFile = new File(appDir, "state.json");
                    Files.write(stFile.toPath(), json.getBytes(StandardCharsets.UTF_8));
                    PrivShell.Result sw = shell("cp '" + stFile.getAbsolutePath() + "' '" + STATE + ".tmp' && mv -f '" + STATE + ".tmp' '" + STATE + "'");
                    if (!sw.ok()) throw new Exception("写入账本失败: " + sw.summary());
                    shell("rm -f '" + CACHE + "'");

                    shell("monkey -p com.netease.party -c android.intent.category.LAUNCHER 1");
                    l.onLog("已启动蛋仔");
                    l.onFinished(true, true, "补丁完成");
                } catch (Throwable t) {
                    l.onLog("失败: " + t.getMessage());
                    l.onFinished(false, true, t.getMessage() == null ? String.valueOf(t) : t.getMessage());
                } finally {
                    if (lockHeld) shell("rmdir '" + LOCK_DIR + "'");
                    RUNNING.set(false);
                }
            }
        }, "eggy165-script-apply").start();
    }

    // ------------------------------------------------------------------ 恢复原版

    public static void restoreAsync(final Listener l) {
        if (!RUNNING.compareAndSet(false, true)) {
            l.onFinished(false, false, "已有任务在运行");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean lockHeld = false;
                try {
                    lockHeld = lockDir();
                    if (!lockHeld) throw new Exception("另一个修补/恢复操作正在进行（若确认没有在运行，请重启本应用）");

                    l.onLog("停止蛋仔");
                    shell("am force-stop com.netease.party");

                    State st = inspect();
                    if (!st.canRead) throw new Exception(st.detail.isEmpty() ? st.label : st.detail);

                    if (st.patched && st.verdict == ScriptStore.C_PATCHED_STALE) {
                        // 补丁过期但当前仍是补丁版，照常允许恢复
                    }
                    if (!st.patched) {
                        if (st.verdict == ScriptStore.C_ORIGINAL || st.verdict == ScriptStore.C_BASE_NEW_VERSION) {
                            l.onLog("当前已是原版");
                            l.onFinished(true, false, "当前已是原版");
                            return;
                        }
                        throw new Exception("当前不是本工具补丁（脚本已变化/未知），已拒绝恢复。" + ScriptStore.REPAIR_HINT);
                    }
                    if (!st.backupValid && !ScriptStore.isValidSha(st.origSha)) {
                        throw new Exception("缺少可用的原版备份，已拒绝恢复。" + ScriptStore.REPAIR_HINT);
                    }
                    if (!st.canRestore) throw new Exception("原版备份与账本不一致，已拒绝恢复。" + ScriptStore.REPAIR_HINT);

                    l.onLog("当前状态：" + st.label);
                    l.onLog("恢复原版");
                    String tmp = DOCS + "/.script.npk.tmp." + System.nanoTime();
                    PrivShell.Result w = shell("cp '" + ORIG + "' '" + tmp + "' && chmod 660 '" + tmp + "' && mv -f '" + tmp + "' '" + SCRIPT + "'");
                    if (!w.ok()) throw new Exception("写回原版失败: " + w.summary());
                    l.onLog("校验通过");
                    String after = firstSha(shellOut("sha256sum '" + SCRIPT + "'"));
                    if (!after.equalsIgnoreCase(st.origSha)) throw new Exception("恢复后校验不一致（期望 " + st.origSha + "）");
                    shell("rm -f '" + CACHE + "'");

                    shell("monkey -p com.netease.party -c android.intent.category.LAUNCHER 1");
                    l.onLog("已启动蛋仔");
                    l.onFinished(true, false, "恢复完成");
                } catch (Throwable t) {
                    l.onLog("失败: " + t.getMessage());
                    l.onFinished(false, false, t.getMessage() == null ? String.valueOf(t) : t.getMessage());
                } finally {
                    if (lockHeld) shell("rmdir '" + LOCK_DIR + "'");
                    RUNNING.set(false);
                }
            }
        }, "eggy165-script-restore").start();
    }

    // ------------------------------------------------------------------ shell 工具

    private static File stageDir() throws Exception {
        File dir = new File(Environment.getExternalStorageDirectory(),
                "Android/data/com.yg.eggy165/files/stage");
        if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建临时目录: " + dir);
        return dir;
    }

    private static boolean lockDir() {
        try {
            PrivShell.Result r = PrivShell.run("mkdir '" + LOCK_DIR + "' 2>&1");
            return r != null && r.ok();
        } catch (Throwable t) {
            return false;
        }
    }

    private static PrivShell.Result shell(String cmd) {
        try {
            return PrivShell.run(cmd);
        } catch (Throwable t) {
            PrivShell.Result r = new PrivShell.Result();
            r.exitCode = -1;
            r.error = String.valueOf(t);
            return r;
        }
    }

    private static String shellOut(String cmd) {
        PrivShell.Result r = shell(cmd);
        return r == null ? "" : r.output;
    }
}

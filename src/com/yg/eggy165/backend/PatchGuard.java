package com.yg.eggy165.backend;

import com.whale.eggy120.PatchPipeline;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * 热更守卫后端（纯 Java，不依赖 Android/Xposed，可在 PC 上单测）：
 *  - 检测游戏 NeoX/log.txt 的资源更新阶段；
 *  - 更新前若当前 script.npk 是我们的补丁版（cache 命中），用整包备份 .eggy_frame_unlock_orig 还原原版；
 *  - 更新结束 +5s 后才打补丁；平时每 20s 检查一次，文件时间戳/大小变化 → 等 1.2s 稳定后重打；
 *  - 打补丁前整包备份原版，成功后写 .eggy_frame_unlock_cache（v1 修改时间 长度 sha256）。
 */
public final class PatchGuard {

    public static final String TAG = "eggy165";
    /** LSPosed 模式 App ↔ 模块指令通道（libxposed Remote Preferences，App 端可写、模块侧只读） */
    public static final String PREF_GROUP = "eggy165";
    /** 模块运行在蛋仔进程里，RemotePreferences 只读；状态改用显式广播回传给 App */
    public static final String STATUS_ACTION = "com.yg.eggy165.ACTION_SCRIPT_STATE";
    public static final String RESULT_ACTION = "com.yg.eggy165.ACTION_SCRIPT_RESULT";
    public static final String STATUS_RECEIVER = "com.yg.eggy165.backend.ScriptStateReceiver";
    public static final String MODULE_PKG = "com.yg.eggy165";
    /** 模块在蛋仔进程内监听的本地端口，App 用连接成功与否判断蛋仔进程是否在运行 */
    public static final int ALIVE_PORT = 39827;
    public static final String KEY_RESULT_OK = "result_ok";
    public static final String KEY_RESULT_MSG = "result_msg";
    public static final String KEY_RESULT_CMD = "result_cmd";
    public static final String KEY_RESULT_FPS = "result_fps";
    public static final String KEY_RESULT_AT = "result_at";
    public static final String KEY_RESULT_SHOWN_AT = "result_shown_at";
    /** App 本地 SharedPreferences 文件（接收模块广播后落盘） */
    public static final String STATUS_STORE = "eggy165_prefs";
    public static final String KEY_CMD = "cmd";
    public static final String KEY_SEQ = "seq";
    public static final String KEY_LIMIT = "limit";
    /** 蛋仔进程里的模块回传给 App 的实际脚本状态：-1 未知 / 0 原版 / N 已载入 N 帧补丁 */
    public static final String KEY_ACTUAL_FPS = "actual_fps";
    public static final String KEY_ACTUAL_SHA = "actual_sha";
    public static final String KEY_ACTUAL_AT = "actual_at";
    public static final String KEY_ACTUAL_VERDICT = "actual_verdict";
    public static final String KEY_ACTUAL_STATE_VALID = "actual_state_valid";
    public static final String KEY_ACTUAL_BACKUP_VALID = "actual_backup_valid";
    public static final String KEY_ACTUAL_AUX_STALE = "actual_aux_stale";
    public static final String CMD_PATCH = "patch";
    public static final String CMD_RESTORE = "restore";
    /** 点击载入/恢复时先让蛋仔进程里的模块结束蛋仔，再发真正的 patch/restore 指令 */
    public static final String CMD_KILL = "kill";
    public static final String CMD_SEQ_NAME = ".eggy_frame_unlock_cmd_seq";
    public static final String CACHE_VER = "v2";
    public static final String CACHE_NAME = ".eggy_frame_unlock_cache";
    public static final String BACKUP_NAME = ".eggy_frame_unlock_orig";
    public static final long GUARD_INTERVAL_MS = 20000L;
    public static final long GUARD_STABLE_WAIT_MS = 1200L;
    public static final long UPDATE_POLL_MS = 2000L;
    public static final long UPDATE_END_GRACE_MS = 5000L;
    public static final int LOG_TAIL_BYTES = 32768;

    private static final String GAME_PKG = "com.netease.party";
    private static final String[] GAME_SCRIPT_CANDIDATES = {
            "/sdcard/Android/data/" + GAME_PKG + "/files/NeoX/Documents/script.npk",
            "/storage/emulated/0/Android/data/" + GAME_PKG + "/files/NeoX/Documents/script.npk",
            "/mnt/sdcard/Android/data/" + GAME_PKG + "/files/NeoX/Documents/script.npk",
    };

    private static final String[] UPDATE_STAGES = {
            "PPKPrepareStage", "PPKPatchStage", "PPKPostStage",
            "NpkPrepareStage", "NpkPatchStage", "NpkPostStage",
            "DiffNpkPrepareStage", "DiffNPKPatchStage", "SmallPatchStage"
    };

    private static volatile String lastStamp = null;

    private PatchGuard() {
    }

    // ------------------------------------------------------------------ 路径

    public static File findScript() {
        for (String p : GAME_SCRIPT_CANDIDATES) {
            File f = new File(p);
            if (f.exists()) return f;
        }
        return null;
    }

    public static File gameLog(File script) {
        return new File(script.getParentFile().getParentFile(), "log.txt");
    }

    public static String stamp(File f) {
        return f.lastModified() + " " + f.length();
    }

    // ------------------------------------------------------------------ 更新流程检测

    private static String readTail(File f, int max) {
        RandomAccessFile raf = null;
        try {
            raf = new RandomAccessFile(f, "r");
            long len = raf.length();
            int n = (int) Math.min(len, max);
            byte[] b = new byte[n];
            raf.seek(len - n);
            raf.readFully(b);
            return new String(b, StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        } finally {
            if (raf != null) try { raf.close(); } catch (Throwable ignored) {}
        }
    }

    private static boolean isUpdateStage(String stage) {
        for (String s : UPDATE_STAGES) {
            if (s.equals(stage)) return true;
        }
        return false;
    }

    /** 看 log.txt 最后一行的更新阶段动作：enter/jump_next/goto_stage=还在更新；exit=更新收尾。 */
    public static boolean isPipelineBusy(File script) {
        File log = gameLog(script);
        if (!log.exists()) return false;
        String tail = readTail(log, LOG_TAIL_BYTES);
        if (tail.length() == 0) return false;
        String[] lines = tail.split("\n");
        for (int i = lines.length - 1; i >= 0; i--) {
            String l = lines[i];
            int p = l.indexOf(" - INFO - ");
            if (p < 0) continue;
            String before = l.substring(0, p);
            int sp = before.lastIndexOf(" - ");
            if (sp < 0) continue;
            String stage = before.substring(sp + 3).trim();
            if (!isUpdateStage(stage)) continue;
            String action = l.substring(p + " - INFO - ".length()).trim();
            if (action.startsWith("enter") || action.startsWith("jump_next") || action.startsWith("goto_stage")) {
                return true;
            }
            if (action.startsWith("exit")) {
                return false;
            }
        }
        return false;
    }

    public static void awaitUpdateEnd(File script) throws InterruptedException {
        while (true) {
            while (isPipelineBusy(script)) Thread.sleep(UPDATE_POLL_MS);
            Thread.sleep(UPDATE_END_GRACE_MS);
            if (!isPipelineBusy(script)) return;
        }
    }

    // ------------------------------------------------------------------ 备份 / 还原（整包）

    public static final class CacheInfo {
        public boolean matches;
        public int fps;
        public String sha = "";
    }

    /** 缓存格式：v2 &lt;lastModified&gt; &lt;length&gt; &lt;sha256&gt; &lt;fps&gt;；兼容 v1（视为 165） */
    public static CacheInfo readCache(File f) {
        CacheInfo ci = new CacheInfo();
        File cache = new File(f.getParentFile(), CACHE_NAME);
        if (!cache.exists()) return ci;
        try {
            String[] p = readText(cache).trim().split("\\s+");
            if (p.length < 4) return ci;
            if (!"v1".equals(p[0]) && !CACHE_VER.equals(p[0])) return ci;
            long cachedStamp;
            int cachedLen;
            try {
                cachedStamp = Long.parseLong(p[1]);
                cachedLen = Integer.parseInt(p[2]);
            } catch (Throwable t) {
                return ci;
            }
            if (cachedLen != (int) f.length()) return ci;
            // App 的 ScriptManager 通过 shell 只能拿到秒级时间戳（sec*1000），这里允许 1.5s 误差
            if (Math.abs(cachedStamp - f.lastModified()) > 1500L) return ci;
            // 时间戳+大小可能被外部操作伪装成没变，再核对一次真实 SHA256（48MB 约百毫秒级）
            String sha = PatchPipeline.sha256Hex(f);
            if (!p[3].equalsIgnoreCase(sha)) return ci;
            ci.matches = true;
            ci.sha = sha;
            if (p.length >= 5) {
                try { ci.fps = Integer.parseInt(p[4]); } catch (Throwable ignored) { }
            }
            if (ci.fps <= 0 && "v1".equals(p[0])) ci.fps = PatchPipeline.TARGET_FPS;
            return ci;
        } catch (Throwable t) {
            return ci;
        }
    }

    public static boolean cacheMatches(File f) {
        return readCache(f).matches;
    }

    private static boolean writeCache(File f, String sha, int fps) {
        try {
            writeText(new File(f.getParentFile(), CACHE_NAME), CACHE_VER + " " + stamp(f) + " " + sha + " " + fps);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void backupOriginal(File f) throws Exception {
        File b = new File(f.getParentFile(), BACKUP_NAME);
        File tmp = new File(f.getParentFile(), BACKUP_NAME + ".tmp");
        copyFile(f, tmp);
        if (b.exists()) b.delete();
        if (!tmp.renameTo(b)) {
            copyFile(tmp, b);
            tmp.delete();
        }
    }

    public static boolean restoreBackup(File script) {
        File b = new File(script.getParentFile(), BACKUP_NAME);
        if (!b.exists()) return false;
        try {
            File tmp = new File(script.getParentFile(), script.getName() + ".eggy_frame_unlock_restore");
            copyFile(b, tmp);
            if (!tmp.renameTo(script)) {
                copyFile(tmp, script);
                tmp.delete();
            }
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 更新流程中若当前 script.npk 正是我们打过的补丁版（cache 命中），先把整包原版还原回去再让游戏更新。 */
    public static boolean holdIfOurs(File f, GuardLog log) {
        if (!cacheMatches(f)) return false;
        boolean ok = restoreBackup(f);
        if (ok) {
            File cache = new File(f.getParentFile(), CACHE_NAME);
            try { cache.delete(); } catch (Throwable ignored) {}
        }
        if (log != null) log.log(TAG + " hold: restored whole-file original before update, ok=" + ok);
        return ok;
    }

    // ------------------------------------------------------------------ 打补丁

    /**
     * 打一次完整 165 流水线：
     *  - cache 命中直接返回 null（已是我们打过的当前版本，无需再动）；
     *  - 先整包备份当前文件到 .eggy_frame_unlock_orig，再 PatchPipeline.apply(f, f)；
     *  - 成功写 .eggy_frame_unlock_cache。
     */
    public static PatchPipeline.Outcome patchOnce(File f, String why, GuardLog log) throws Exception {
        return patchOnce(f, why, PatchPipeline.TARGET_FPS, log);
    }

    /**
     * 按指定帧率打流水线：
     *  - 当前缓存命中且帧率相同 → 跳过；
     *  - 当前已是其他帧率的补丁版（cache 命中）→ 先用 .eggy_frame_unlock_orig 还原原版，再打新帧率；
     *  - 当前是原版（或热更后的新版）→ 备份原版后打补丁；
     *  - 成功后写 v2 缓存（带帧率）。
     */
    public static PatchPipeline.Outcome patchOnce(File f, String why, int fps, GuardLog log) throws Exception {
        if (!PatchPipeline.isSupportedFps(fps)) {
            PatchPipeline.Outcome bad = new PatchPipeline.Outcome();
            bad.ok = false;
            bad.message = "不支持的帧率: " + fps;
            return bad;
        }
        CacheInfo ci = readCache(f);
        if (ci.matches && ci.fps == fps) {
            lastStamp = stamp(f);
            if (log != null) log.log(TAG + " " + why + ": cache hit fps=" + fps + ", skip");
            return null;
        }
        boolean knownFinal = false;
        try {
            String curSha = PatchPipeline.sha256Hex(f);
            if (PatchPipeline.KNOWN_FINAL_SHA256.equalsIgnoreCase(curSha)) {
                knownFinal = true;
                if (fps == PatchPipeline.TARGET_FPS) {
                    // 文件已经是已知 165 最终版但没有有效缓存：直接补写缓存并跳过，绝不能把补丁版覆盖进 .eggy_frame_unlock_orig
                    writeCache(f, curSha, fps);
                    lastStamp = stamp(f);
                    if (log != null) log.log(TAG + " " + why + ": known final sha, cache rewritten, skip");
                    PatchPipeline.Outcome a = new PatchPipeline.Outcome();
                    a.ok = true;
                    a.already = true;
                    a.sha256 = curSha;
                    a.message = "已是 165 帧最终版，跳过";
                    return a;
                }
            }
        } catch (Throwable t) {
            if (log != null) log.log(TAG + " " + why + ": pre-check failed: " + t);
        }
        try {
            boolean needRestore = ci.matches || (knownFinal && fps != PatchPipeline.TARGET_FPS);
            if (needRestore) {
                if (!restoreBackup(f)) {
                    if (log != null) log.log(TAG + " " + why + ": switch fps failed, backup missing");
                    PatchPipeline.Outcome bad = new PatchPipeline.Outcome();
                    bad.ok = false;
                    bad.message = "切换帧率失败：缺少原版备份 .eggy_frame_unlock_orig";
                    return bad;
                }
                File cache = new File(f.getParentFile(), CACHE_NAME);
                try { cache.delete(); } catch (Throwable ignored) { }
                if (log != null) log.log(TAG + " " + why + ": restored original before switching to fps=" + fps);
            } else {
                backupOriginal(f);
            }
        } catch (Throwable t) {
            if (log != null) log.log(TAG + " " + why + ": backup/restore failed, abort patch: " + t);
            PatchPipeline.Outcome bad = new PatchPipeline.Outcome();
            bad.ok = false;
            bad.message = "backup/restore failed: " + t;
            return bad;
        }
        long t0 = System.currentTimeMillis();
        PatchPipeline.Outcome o = PatchPipeline.apply(f, f, fps);
        long cost = System.currentTimeMillis() - t0;
        if (o != null && o.ok) writeCache(f, o.sha256, fps);
        lastStamp = stamp(f);
        if (log != null) {
            log.log(TAG + " " + why + ": fps=" + fps + " cost=" + cost + "ms ok=" + (o != null && o.ok)
                    + " already=" + (o != null && o.already) + " sha=" + (o == null ? "" : o.sha256)
                    + " msg=" + (o == null ? "" : o.message));
        }
        return o;
    }

    public static void logOutcome(PatchPipeline.Outcome o, String why, File f, GuardLog log) {
        if (log == null) return;
        if (o == null) {
            log.log(TAG + " " + why + ": skipped (cache)"
                    + (f != null && f.exists() ? " stamp=" + stamp(f) : ""));
            return;
        }
        log.log(TAG + " " + why + ": ok=" + o.ok + " already=" + o.already
                + " sha=" + o.sha256 + " msg=" + o.message);
    }

    // ------------------------------------------------------------------ 守卫循环

    /** 永不返回的守卫线程体：每 20s 检查更新阶段或文件变化并自动重打。 */
    public static void guardLoop(File script, GuardLog log) {
        while (true) {
            try {
                Thread.sleep(GUARD_INTERVAL_MS);
            } catch (InterruptedException e) {
                return;
            }
            try {
                File f = script.exists() ? script : null;
                if (f == null) continue;
                if (isPipelineBusy(f)) {
                    if (log != null) log.log(TAG + " guard: update pipeline detected");
                    holdIfOurs(f, log);
                    awaitUpdateEnd(f);
                    if (log != null) log.log(TAG + " guard: update finished +5s grace -> inject");
                    PatchPipeline.Outcome o = patchOnce(f, "guard-after-update", log);
                    logOutcome(o, "guard-after-update", f, log);
                    continue;
                }
                String s = stamp(f);
                if (s.equals(lastStamp)) continue;
                Thread.sleep(GUARD_STABLE_WAIT_MS);
                if (!stamp(f).equals(s)) continue;
                if (isPipelineBusy(f)) continue;
                if (log != null) log.log(TAG + " guard: script.npk changed -> repatch");
                PatchPipeline.Outcome o = patchOnce(f, "guard", log);
                logOutcome(o, "guard", f, log);
            } catch (Throwable t) {
                if (log != null) log.log(TAG + " guard err: " + t);
            }
        }
    }

    // ------------------------------------------------------------------ 工具

    public static String readText(File f) throws Exception {
        FileInputStream in = new FileInputStream(f);
        try {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[256];
            int n;
            while ((n = in.read(buf)) > 0) bos.write(buf, 0, n);
            return new String(bos.toByteArray(), "UTF-8").trim();
        } finally {
            in.close();
        }
    }

    public static void writeText(File f, String s) throws Exception {
        FileOutputStream out = new FileOutputStream(f);
        try {
            out.write(s.getBytes("UTF-8"));
            out.getFD().sync();
        } finally {
            out.close();
        }
    }

    public static void copyFile(File src, File dst) throws Exception {
        FileInputStream in = new FileInputStream(src);
        try {
            FileOutputStream out = new FileOutputStream(dst);
            try {
                byte[] buf = new byte[1 << 20];
                int n;
                while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
                out.getFD().sync();
            } finally {
                out.close();
            }
        } finally {
            in.close();
        }
    }
}

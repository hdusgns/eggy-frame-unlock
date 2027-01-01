package com.yg.eggy165.backend;

import android.os.Process;

import com.whale.eggy120.PatchPipeline;

import org.json.JSONObject;

import java.io.Closeable;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

/**
 * 蛋仔脚本文件的账本 / 备份 / 校验规则（纯工具层，不依赖 Context / root / Shizuku）。
 *
 * 目录内文件（都在 Documents/ 下）：
 *   script.npk                    当前游戏热更脚本
 *   .eggy_frame_unlock_orig       当前基线原版（账本 baseSha 对应）
 *   .eggy_frame_unlock_prev       上一代原版（轮换保留第二份）
 *   .eggy_frame_unlock_state.json 账本 {baseSha, patchedSha, fps, baseSize, patchSize, auxFp, updatedAt}
 *   .eggy_frame_unlock_cache      兼容旧字段（会刷新/删除，但不再作为判断依据）
 *   .eggy_frame_unlock.lock       修补/恢复互斥锁
 *
 * 旧版文件名（.eggy165_*）在首次运行时自动迁移为新名字，原有备份与账本继续有效。
 * 帧率档位与字节码锚点全部沿用现有的 PatchPipeline / 蛋仔 1.0.312 验证结果。
 */
public final class ScriptStore {

    public static final String ORIG = ".eggy_frame_unlock_orig";
    public static final String PREV = ".eggy_frame_unlock_prev";
    public static final String STATE = ".eggy_frame_unlock_state.json";
    public static final String CACHE = ".eggy_frame_unlock_cache";
    public static final String LOCK = ".eggy_frame_unlock.lock";
    /** 旧版（仓库改名前的 165 命名）文件名，仅用于自动迁移。 */
    public static final String LEGACY_ORIG = ".eggy165_orig";
    public static final String LEGACY_PREV = ".eggy165_prev";
    public static final String LEGACY_STATE = ".eggy165_state.json";
    public static final String LEGACY_CACHE = ".eggy165_cache";
    public static final String TMP_PREFIX = ".script.npk.tmp.";

    public static final long STAGE_STALE_MS = 120000L;
    /** 手动指令（cmd）+ seq 超过这个时间就不再执行，避免旧指令在下次启动被误跑。 */
    public static final long CMD_MAX_AGE_MS = 5 * 60 * 1000L;

    /** 检查结果码 */
    public static final int C_PATCHED = 1;
    public static final int C_ORIGINAL = 2;
    public static final int C_BASE_NEW_VERSION = 3;
    public static final int C_PATCHED_STALE = 4;
    public static final int C_UNKNOWN = 5;
    public static final int C_REPAIR = 6;
    public static final int C_NO_LEDGER = 7;
    public static final int C_LEDGER_LOST = 8;
    /** 脚本不存在 */
    public static final int C_MISSING = 9;

    public static final String REPAIR_HINT = "请打开蛋仔客户端 → 设置 → 修复客户端 重新下载资源";

    private ScriptStore() {}

    public static final class State {
        public String baseSha = "";
        public String patchedSha = "";
        public int fps;
        public long baseSize;
        public long patchSize;
        public long updatedAt;
        public String auxFp = "";
    }

    public static final class Inspect {
        public int code;
        public String message = "";
        public boolean hasState;
        public boolean stateValid;
        public boolean currentIsPatched;
        public boolean currentIsBase;
        public boolean backupValid;
        public boolean prevPresent;
        public boolean auxStale;
        public String fpsText = "";
        public String curSha = "";
        public String origSha = "";
        public String prevSha = "";
        public State state;
    }

    public static final class LockHandle implements Closeable {
        private final RandomAccessFile raf;
        private final FileLock lock;

        LockHandle(RandomAccessFile raf, FileLock lock) {
            this.raf = raf;
            this.lock = lock;
        }

        @Override
        public void close() {
            try { if (lock != null) lock.release(); } catch (Throwable ignored) {}
            try { if (raf != null) raf.close(); } catch (Throwable ignored) {}
        }
    }

    // ------------------------------------------------------------------ 文件名

    public static File file(File script, String name) {
        return new File(script.getParentFile(), name);
    }

    public static File origFile(File script) { return file(script, ORIG); }

    public static File prevFile(File script) { return file(script, PREV); }

    public static File stateFile(File script) { return file(script, STATE); }

    public static File cacheFile(File script) { return file(script, CACHE); }

    /**
     * 把旧版 .eggy165_* 数据文件改名为新名字（旧备份/账本/缓存继续可用）。
     * 只在旧文件存在且新文件不存在时改名，不覆盖已有新文件。
     */
    public static void migrateLegacy(File script) {
        File dir = script == null ? null : script.getParentFile();
        if (dir == null) return;
        migrateOne(dir, LEGACY_ORIG, ORIG);
        migrateOne(dir, LEGACY_PREV, PREV);
        migrateOne(dir, LEGACY_STATE, STATE);
        migrateOne(dir, LEGACY_CACHE, CACHE);
    }

    private static void migrateOne(File dir, String oldName, String newName) {
        try {
            File o = new File(dir, oldName);
            File n = new File(dir, newName);
            if (!o.isFile() || n.exists()) return;
            try {
                o.renameTo(n);
            } catch (Throwable ignored) {
            }
            if (!n.exists()) {
                Files.move(o.toPath(), n.toPath());
            }
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ 文件工具

    public static String readTextSafe(File f) {
        if (f == null || !f.isFile()) return "";
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (Throwable t) {
            return "";
        }
    }

    public static void writeAtomic(File dst, byte[] data) throws IOException {
        File dir = dst.getParentFile();
        if (dir != null && !dir.exists()) throw new IOException("目录不存在: " + dir);
        File tmp = new File(dir, "." + dst.getName() + ".tmp." + Process.myPid() + "." + System.nanoTime());
        try {
            FileOutputStream out = new FileOutputStream(tmp);
            try {
                out.write(data);
                out.getFD().sync();
            } finally {
                out.close();
            }
            moveReplace(tmp, dst);
        } finally {
            try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
        }
    }

    public static void writeAtomicText(File dst, String text) throws IOException {
        writeAtomic(dst, text.getBytes(StandardCharsets.UTF_8));
    }

    /** 同目录原子改名；失败时退回 REPLACE_EXISTING 改名。 */
    public static void moveReplace(File tmp, File dst) throws IOException {
        try {
            Files.move(tmp.toPath(), dst.toPath(),
                    StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
        } catch (Exception atomicFailed) {
            Files.move(tmp.toPath(), dst.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        if (!dst.isFile() || (tmp.exists() && tmp.length() != 0)) {
            // 成功时 tmp 已消失；这里只做最终存在性判断
            if (!dst.isFile()) throw new IOException("改名失败: " + dst);
        }
    }

    /** 复制到同目录临时文件再原子替换目标；大文件流式写，不整包读进内存。 */
    public static void copyAtomic(File src, File dst) throws IOException {
        File dir = dst.getParentFile();
        File tmp = new File(dir, "." + dst.getName() + ".cp." + Process.myPid() + "." + System.nanoTime());
        FileInputStream in = null;
        FileOutputStream out = null;
        try {
            in = new FileInputStream(src);
            out = new FileOutputStream(tmp);
            byte[] buf = new byte[1 << 16];
            int n;
            while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
            out.getFD().sync();
            out.close();
            out = null;
            in.close();
            in = null;
            moveReplace(tmp, dst);
        } finally {
            try { if (in != null) in.close(); } catch (Throwable ignored) {}
            try { if (out != null) out.close(); } catch (Throwable ignored) {}
            try { if (tmp.exists()) tmp.delete(); } catch (Throwable ignored) {}
        }
    }

    public static void deleteQuiet(File f) {
        try { if (f != null && f.exists()) f.delete(); } catch (Throwable ignored) {}
    }

    public static String sha256(File f) {
        if (f == null || !f.isFile()) return "";
        try {
            return PatchPipeline.sha256Hex(f);
        } catch (Throwable t) {
            return "";
        }
    }

    public static boolean isValidSha(String s) {
        if (s == null || s.length() != 64) return false;
        for (int i = 0; i < 64; i++) {
            char c = s.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
            if (!ok) return false;
        }
        return true;
    }

    public static String normSha(String s) {
        return s == null ? "" : s.trim().toLowerCase();
    }

    // ------------------------------------------------------------------ 锁

    /** 同目录互斥锁（tryLock）：已有操作在进行时直接抛 IOException，不做长时间等待。 */
    public static LockHandle lock(File script) throws IOException {
        File lf = file(script, LOCK);
        RandomAccessFile raf;
        try {
            raf = new RandomAccessFile(lf, "rw");
        } catch (IOException e) {
            throw new IOException("无法打开锁文件（目录不可写？）: " + e.getMessage());
        }
        try {
            FileChannel ch = raf.getChannel();
            FileLock lock = ch.tryLock();
            if (lock == null) {
                raf.close();
                throw new IOException("另一个修补/恢复操作正在进行，请稍后再试");
            }
            return new LockHandle(raf, lock);
        } catch (IOException e) {
            try { raf.close(); } catch (Throwable ignored) {}
            if (e.getMessage() != null && e.getMessage().contains("正在")) throw e;
            throw new IOException("加锁失败: " + e.getMessage());
        }
    }

    // ------------------------------------------------------------------ 账本

    public static State parseState(String json) {
        if (json == null || json.trim().isEmpty()) return null;
        try {
            JSONObject j = new JSONObject(json);
            State st = new State();
            st.baseSha = normSha(j.optString("baseSha", ""));
            st.patchedSha = normSha(j.optString("patchedSha", ""));
            st.fps = j.optInt("fps", 0);
            st.baseSize = j.optLong("baseSize", 0);
            st.patchSize = j.optLong("patchSize", 0);
            st.updatedAt = j.optLong("updatedAt", 0);
            st.auxFp = j.optString("auxFp", "");
            if (!isValidSha(st.baseSha) || !isValidSha(st.patchedSha)) return null;
            if (st.baseSha.equals(st.patchedSha)) return null;
            if (!PatchPipeline.isSupportedFps(st.fps)) return null;
            return st;
        } catch (Throwable t) {
            return null;
        }
    }

    public static String stateToJson(State st) {
        try {
            JSONObject j = new JSONObject();
            j.put("baseSha", st.baseSha);
            j.put("patchedSha", st.patchedSha);
            j.put("fps", st.fps);
            j.put("baseSize", st.baseSize);
            j.put("patchSize", st.patchSize);
            j.put("updatedAt", st.updatedAt);
            j.put("auxFp", st.auxFp == null ? "" : st.auxFp);
            return j.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    public static void writeState(File script, State st) throws IOException {
        String s = stateToJson(st);
        if (s.isEmpty()) throw new IOException("账本序列化失败");
        writeAtomicText(stateFile(script), s);
    }

    /** 与旧版 .eggy165_cache 兼容的文本（只用于观察/排障，程序以 state.json 为准）。 */
    public static void writeLegacyCache(File script, String sha, int fps) {
        try {
            State st = new State();
            st.baseSha = ""; st.patchedSha = sha; st.fps = fps; st.updatedAt = System.currentTimeMillis();
            writeAtomicText(cacheFile(script), "v2 " + st.updatedAt + " " + (sha == null ? "" : sha) + " " + fps + "\n");
        } catch (Throwable ignored) {}
    }

    // ------------------------------------------------------------------ 辅助指纹

    /** 从日志尾部文本中提取最后一条 RS_VER。 */
    public static String extractRsVer(String tail) {
        if (tail == null) return "";
        int p = tail.lastIndexOf("RS_VER");
        if (p < 0) return "";
        int e = tail.indexOf('\n', p);
        String line = e < 0 ? tail.substring(p) : tail.substring(p, e);
        if (line.length() > 160) line = line.substring(0, 160);
        return line.trim();
    }

    public static String auxFp(String scriptPatchSha, String rsVer) {
        return "sp:" + (scriptPatchSha == null ? "" : scriptPatchSha.trim())
                + "|log:" + (rsVer == null ? "" : rsVer.trim());
    }

    // ------------------------------------------------------------------ 判断

    /**
     * 根据当前脚本/两份备份/账本/辅助指纹/是否已检测到补丁标记，给出 UI 与操作决策。
     * 任何“账本与文件对不上”的情况都不伪装成可自动修复，而是给出修复指引（修复客户端）或允许恢复备份。
     */
    public static Inspect inspect(String curShaRaw, String origShaRaw, String prevShaRaw,
                                  String stateJson, String auxFp, int detectPatched) {
        Inspect v = new Inspect();
        v.curSha = normSha(curShaRaw);
        v.origSha = normSha(origShaRaw);
        v.prevSha = normSha(prevShaRaw);
        v.prevPresent = isValidSha(v.prevSha);
        State st = parseState(stateJson);
        boolean curOk = isValidSha(v.curSha);
        boolean origOk = isValidSha(v.origSha);

        if (!curOk) {
            v.code = C_MISSING;
            v.message = "未找到游戏热更脚本（请先启动一次蛋仔，让它下载热更资源）";
            return v;
        }

        if (st != null) {
            v.hasState = true;
            v.stateValid = true;
            v.state = st;
            v.fpsText = st.fps + "帧";
            v.currentIsPatched = v.curSha.equals(st.patchedSha);
            v.currentIsBase = v.curSha.equals(st.baseSha);
            v.backupValid = origOk && v.origSha.equals(st.baseSha);
            v.auxStale = !st.auxFp.isEmpty() && auxFp != null && !st.auxFp.equals(auxFp);

            if (v.currentIsPatched) {
                if (!v.backupValid) {
                    v.code = C_REPAIR;
                    v.message = "账本与备份不一致（原版备份缺失/损坏），已拒绝改动。" + REPAIR_HINT;
                } else if (v.auxStale) {
                    v.code = C_PATCHED_STALE;
                    v.message = "补丁已过期（游戏热更已更新）；当前仍是 " + st.fps + "帧 补丁版。"
                            + "再次载入会用原版备份重打（同时保留两份原版）。";
                } else {
                    v.code = C_PATCHED;
                    v.message = st.fps + "帧补丁版";
                }
                return v;
            }

            if (v.currentIsBase) {
                if (v.auxStale) {
                    v.code = C_BASE_NEW_VERSION;
                    v.message = "检测到游戏已更新为新原版（原补丁已过期）。载入补丁即可重新打；原版备份会保留两份。";
                } else {
                    v.code = C_ORIGINAL;
                    v.message = "原版脚本";
                }
                return v;
            }

            // 当前文件既不是账本里的原版也不是补丁版
            if (!v.backupValid) {
                v.code = C_REPAIR;
                v.message = "脚本出现未知变化且缺少可用原版备份（未知补丁或账本丢失）。" + REPAIR_HINT;
            } else {
                v.code = C_UNKNOWN;
                v.message = "检测到未知脚本（非本工具补丁，或第三方修改）。已拒绝改动；" + REPAIR_HINT;
            }
            return v;
        }

        // 没有有效账本
        v.hasState = false;
        v.stateValid = false;
        if (origOk) {
            // 账本丢了，但当前脚本和原版备份逐字节一致，且未检测到本工具补丁：
            // 可以确定当前就是原版；载入时会用这份原版重新建立账本（不会丢失原版备份）。
            if (v.curSha.equals(v.origSha) && detectPatched == 0) {
                v.code = C_ORIGINAL;
                v.message = "原版脚本（账本已丢失，但当前脚本与原版备份一致，载入时会自动重建账本）";
                return v;
            }
            v.code = C_LEDGER_LOST;
            v.message = "找到原版备份但账本丢失/损坏，无法判断当前脚本身份。" + REPAIR_HINT;
            return v;
        }
        if (detectPatched == 1) {
            v.code = C_REPAIR;
            v.message = "当前脚本是补丁版但账本/备份丢失，无法安全还原。" + REPAIR_HINT;
            return v;
        }
        if (detectPatched == -1) {
            v.code = C_REPAIR;
            v.message = "无法解析当前脚本且无账本/备份，已拒绝改动。" + REPAIR_HINT;
            return v;
        }
        v.code = C_NO_LEDGER;
        v.message = "首次使用：未检测到账本/备份，载入补丁时会自动备份当前原版并建立账本";
        return v;
    }

    /** 快速判断某个结果码是否属于“可以立即载入补丁”的状态。 */
    public static boolean canLoadFromInspect(int code) {
        return code == C_PATCHED || code == C_PATCHED_STALE || code == C_BASE_NEW_VERSION
                || code == C_ORIGINAL || code == C_NO_LEDGER;
    }

    public static String autoRsVerDirect(File script) {
        try {
            File log = new File(script.getParentFile().getParentFile(), "log.txt");
            if (!log.isFile()) return "";
            RandomAccessFile raf = new RandomAccessFile(log, "r");
            try {
                long len = raf.length();
                int n = (int) Math.min(16384L, len);
                byte[] b = new byte[n];
                raf.seek(len - n);
                raf.readFully(b);
                return extractRsVer(new String(b, StandardCharsets.UTF_8));
            } finally {
                raf.close();
            }
        } catch (Throwable t) {
            return "";
        }
    }

    public static String auxFpDirect(File script) {
        File sp = new File(script.getParentFile(), "script_patch.npk");
        return auxFp(sha256(sp), autoRsVerDirect(script));
    }
}

package com.whale.eggy120;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 蛋仔派对 165 帧最终补丁流水线（文件级，PC / LSPosed 模块 / Shizuku App 共用）：
 * 1) NpkPatcher.patchFile：放开 120、GameSettingHelper 扩成三档（120帧/高/节能）
 * 2) util_farm.apply_farm_frame_rate_by_setting -> return None（农场不再用自己的 60 上限覆盖全局）
 * 3) RenderManager.get_phone_high_fps_limit -> 常量 consts[1] 改成 165；保留函数开头的
 *    if self._high_fps_120 判断（7a 00 00 83 00 00 85 0c 00 8e 01 00），否则「高」档也会拿到 165
 * 4) GameSettingHelper 顶部档显示字面量 "165帧"，高/节能两档保持原 key 与原显示
 */
public final class PatchPipeline {
    public static final int TARGET_FPS = 165;
    public static final int[] SUPPORTED_FPS = {185, 165, 144, 120, 90};

    public static boolean isSupportedFps(int fps) {
        for (int v : SUPPORTED_FPS) if (v == fps) return true;
        return false;
    }
    /** 2027-01-01 版 48,058,712 B script.npk 打完流水线后的已知 SHA-256（仅作参考/回归校验用） */
    public static final String KNOWN_FINAL_SHA256 =
            "BC83D6FFA68D97AC644E660A6CDEF08B69C8AF4629AF406E9629FF960FCB9DE2";
    /** 旧版错误补丁（2027-01-01 16:05 之前推送版：get_phone_high_fps_limit 开头被覆盖成 8e 01 00，切到「高」仍是 165），遇到时修复开头 */
    public static final String OLD_BUGGY_SHA256 =
            "65DBD62735F23D2B960B1752076C8760636A520BCA9A77A52E1BF1CC1A8D492A";
    private static final int ENTRY_SIZE = 28;

    public static final class Outcome {
        public boolean ok;
        public boolean already;
        public String sha256 = "";
        public String message = "";
    }

    private PatchPipeline() {
    }

    /**
     * 读 src，打完整 165 流水线，写到 dst（可与 src 同路径：先写临时文件再原子替换）。
     * 失败时不写 dst，返回 ok=false 与原因。
     */
    public static Outcome apply(File src, File dst) {
        return apply(src, dst, TARGET_FPS);
    }

    /**
     * 参数化版本：fps 必须是 SUPPORTED_FPS 之一（185/165/144/120/90）。
     * 传入的 src 必须仍是原版三档脚本（可选帧率 120帧/高/节能）；已在补丁版的脚本需先还原原版再调用。
     */
    public static Outcome apply(File src, File dst, int fps) {
        Outcome out = new Outcome();
        if (!isSupportedFps(fps)) {
            out.message = "不支持的帧率: " + fps;
            return out;
        }
        try {
            if (src == null || dst == null || !src.isFile()) {
                out.message = "源文件不存在: " + src;
                return out;
            }
            String srcSha = sha256Hex(src);
            File dstAbs = dst.getAbsoluteFile();
            File dstParent = dstAbs.getParentFile();
            if (dstParent != null) dstParent.mkdirs();
            if (fps == TARGET_FPS && KNOWN_FINAL_SHA256.equalsIgnoreCase(srcSha)) {
                if (!src.getAbsolutePath().equals(dstAbs.getAbsolutePath())) copy(src, dst);
                out.ok = true;
                out.already = true;
                out.sha256 = srcSha;
                out.message = "已是 " + fps + " 帧最终版，跳过";
                return out;
            }
            File work = new File(dstParent, ".eggy_frame_unlock_work_" + System.nanoTime() + ".tmp");
            try {
                copy(src, work);
                NpkPatcher.Result r = NpkPatcher.patchFile(work, false);
                if (!(r.renderOk && r.settingOk)) {
                    out.message = "基础三档补丁失败: renderOk=" + r.renderOk + " settingOk=" + r.settingOk + " note=" + r.note;
                    return out;
                }
                byte[] d = Files.readAllBytes(work.toPath());
                String log = patchExtras(d, fps);
                if (log.startsWith("ERR")) {
                    out.message = log;
                    return out;
                }
                File tmp = new File(dstParent, dst.getName() + ".eggy_frame_unlock_tmp");
                Files.write(tmp.toPath(), d);
                if (dst.exists()) dst.delete();
                if (!tmp.renameTo(dst)) {
                    copy(tmp, dst);
                    tmp.delete();
                }
                out.ok = true;
                out.sha256 = sha256Hex(dst);
                out.message = log + "; sha256=" + out.sha256;
                if (fps == TARGET_FPS && KNOWN_FINAL_SHA256.equalsIgnoreCase(out.sha256)) {
                    out.message += " [与已知 165 最终版一致]";
                }
                return out;
            } finally {
                try {
                    work.delete();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable t) {
            out.ok = false;
            out.message = "补丁异常: " + t;
            return out;
        }
    }

    /** 在已做完基础三档补丁的整包字节上，一次扫描完成 农场 + 上限165 + 标签165帧。 */
    private static String patchExtras(byte[] d, int fps) {
        if (d == null || d.length <= 24) return "ERR 文件过短";
        int count = NpkPatcher.le32(d, 4), ioff = NpkPatcher.le32(d, 20);
        if (count <= 0 || ioff <= 0 || (long) ioff + (long) count * ENTRY_SIZE > d.length) {
            return "ERR NPK 头无效 count=" + count + " ioff=" + ioff;
        }
        byte[] idx = Arrays.copyOfRange(d, ioff, ioff + count * ENTRY_SIZE);
        Mode3.decryptIndex(idx, 0, idx.length);
        byte[] farm1 = "check_farm_high_fps_mode".getBytes(StandardCharsets.US_ASCII);
        byte[] farm2 = "FARM_FRAME_RATE_LIMIT_ANDROID_OPEN".getBytes(StandardCharsets.US_ASCII);
        byte[] lim1 = "get_phone_high_fps_limit".getBytes(StandardCharsets.ISO_8859_1);
        byte[] lim2 = "ALLOW_120_NON_PC".getBytes(StandardCharsets.ISO_8859_1);
        byte[] sHigh = "UI_SETTING_FPS_MODE_HIGH".getBytes(StandardCharsets.US_ASCII);
        byte[] sLow = "UI_SETTING_FPS_MODE_LOW".getBytes(StandardCharsets.US_ASCII);
        byte[] s120 = "UI_SETTING_FPS_MODE_120".getBytes(StandardCharsets.US_ASCII);
        byte[] label = (fps + "帧").getBytes(StandardCharsets.UTF_8);

        boolean farmDone = false, limitDone = false, uiDone = false;
        StringBuilder log = new StringBuilder();
        for (int i = 0; i < count && !(farmDone && limitDone && uiDone); i++) {
            int e = i * ENTRY_SIZE;
            int off = NpkPatcher.le32(idx, e + 4), ln = NpkPatcher.le32(idx, e + 8), orig = NpkPatcher.le32(idx, e + 12);
            if (off <= 0 || ln <= 0 || (long) off + ln > d.length) continue;
            byte[] raw = Arrays.copyOfRange(d, off, off + ln);
            byte[] pyc;
            try {
                pyc = NpkPatcher.decodeEntry(raw, orig);
            } catch (Exception ex) {
                continue;
            }

            if (!farmDone && NpkPatcher.contains(pyc, farm1) && NpkPatcher.contains(pyc, farm2)) {
                Marshal.CodeObj root = Marshal.parse(pyc);
                List<Marshal.CodeObj> all = new ArrayList<>();
                ExtraPatch.collect(root, all);
                Marshal.CodeObj fn = null;
                for (Marshal.CodeObj c : all) {
                    if ("apply_farm_frame_rate_by_setting".equals(new String(c.name, StandardCharsets.ISO_8859_1))) {
                        fn = c;
                        break;
                    }
                }
                if (fn == null || fn.codeStart < 0 || fn.code.length < 3) {
                    return "ERR 农场补丁：找不到 apply_farm_frame_rate_by_setting";
                }
                byte[] np = pyc.clone();
                boolean changed = false;
                if (!((np[fn.codeStart] & 0xff) == 0x8e && np[fn.codeStart + 1] == 0 && np[fn.codeStart + 2] == 0)) {
                    np[fn.codeStart] = (byte) 0x8e;
                    np[fn.codeStart + 1] = 0;
                    np[fn.codeStart + 2] = 0;
                    changed = true;
                }
                if (changed) {
                    byte[] enc = NpkPatcher.encodeWithTrim(np, ln);
                    if (enc == null || enc.length != ln) return "ERR 农场补丁：重编码失败";
                    System.arraycopy(enc, 0, d, off, ln);
                    log.append("farm@").append(i).append(" ");
                } else {
                    log.append("farm=already ");
                }
                farmDone = true;
            }

            if (!limitDone && NpkPatcher.contains(pyc, lim1) && NpkPatcher.contains(pyc, lim2)) {
                Marshal.CodeObj root = Marshal.parse(pyc);
                List<Marshal.CodeObj> all = new ArrayList<>();
                ExtraPatch.collect(root, all);
                Marshal.CodeObj fn = null;
                for (Marshal.CodeObj c : all) {
                    if ("get_phone_high_fps_limit".equals(new String(c.name, StandardCharsets.ISO_8859_1))) {
                        fn = c;
                        break;
                    }
                }
                if (fn == null || fn.constOffsets == null || fn.constOffsets.length < 2 || fn.codeStart < 0) {
                    return "ERR 帧率上限补丁：找不到 get_phone_high_fps_limit consts[1]";
                }
                int co = fn.constOffsets[1];
                if (co < 0 || co + 5 > pyc.length || (pyc[co] & 0xff) != 'i') {
                    return "ERR 帧率上限补丁：consts[1] 不是 int";
                }
                byte[] np = pyc.clone();
                int old = NpkPatcher.le32(np, co + 1);
                np[co + 1] = (byte) (fps & 0xff);
                np[co + 2] = (byte) ((fps >> 8) & 0xff);
                np[co + 3] = (byte) ((fps >> 16) & 0xff);
                np[co + 4] = (byte) ((fps >> 24) & 0xff);
                int cs = fn.codeStart;
                if (cs < 0 || cs + 12 > np.length) return "ERR 帧率上限补丁：codeStart 越界";
                byte[] tail = {(byte) 0x83, 0x00, 0x00, (byte) 0x85, 0x0c, 0x00, (byte) 0x8e, 0x01, 0x00};
                for (int k = 0; k < tail.length; k++) {
                    if (np[cs + 3 + k] != tail[k]) {
                        return "ERR 帧率上限补丁：函数开头结构不符 +" + (3 + k) + "=" + (np[cs + 3 + k] & 0xff);
                    }
                }
                boolean restored = false;
                if (!((np[cs] & 0xff) == 0x7a && np[cs + 1] == 0 && np[cs + 2] == 0)) {
                    np[cs] = 0x7a;
                    np[cs + 1] = 0x00;
                    np[cs + 2] = 0x00;
                    restored = true;
                }
                byte[] enc = NpkPatcher.encodeWithTrim(np, ln);
                if (enc == null || enc.length != ln) return "ERR 帧率上限补丁：重编码失败";
                if (!Arrays.equals(enc, raw)) {
                    System.arraycopy(enc, 0, d, off, ln);
                    log.append("limit@").append(i).append(":").append(old).append("->").append(fps)
                            .append(restored ? " restorePrologue " : " ");
                } else {
                    log.append("limit=already ");
                }
                limitDone = true;
            }

            if (!uiDone && NpkPatcher.contains(pyc, sHigh) && NpkPatcher.contains(pyc, sLow) && NpkPatcher.contains(pyc, s120)) {
                Marshal.CodeObj root = Marshal.parse(pyc);
                int base = root.codeStart;
                byte[] code = root.code;
                if (base < 0 || code == null) return "ERR 标签补丁：code 解析失败";
                int target = -1;
                for (int p = 0; p + 15 <= code.length; p++) {
                    if (!isOptionPair(code, p)) continue;
                    int keyIdx = (code[p + 7] & 0xff) | ((code[p + 8] & 0xff) << 8);
                    if (keyIdx >= root.consts.size()) continue;
                    Object key = root.consts.get(keyIdx);
                    if (key instanceof byte[] && Arrays.equals((byte[]) key, s120)) {
                        target = p;
                        break;
                    }
                }
                if (target >= 0) {
                    int cs = root.constsStart, ce = root.constsEnd;
                    if (cs < 0 || ce < 0) return "ERR 标签补丁：consts 边界无效";
                    int cnt = NpkPatcher.le32(pyc, cs + 1);
                    byte[] sb = label;
                    byte[] elem = new byte[5 + sb.length];
                    elem[0] = 's';
                    elem[1] = (byte) sb.length;
                    elem[2] = (byte) (sb.length >> 8);
                    elem[3] = (byte) (sb.length >> 16);
                    elem[4] = (byte) (sb.length >> 24);
                    System.arraycopy(sb, 0, elem, 5, sb.length);
                    int newIdx = cnt;
                    byte[] out = new byte[pyc.length + elem.length];
                    System.arraycopy(pyc, 0, out, 0, ce);
                    System.arraycopy(elem, 0, out, ce, elem.length);
                    System.arraycopy(pyc, ce, out, ce + elem.length, pyc.length - ce);
                    out[cs + 1] = (byte) (cnt + 1);
                    out[cs + 2] = (byte) ((cnt + 1) >> 8);
                    out[cs + 3] = (byte) ((cnt + 1) >> 16);
                    out[cs + 4] = (byte) ((cnt + 1) >> 24);
                    int p = base + target;
                    out[p + 7] = (byte) newIdx;
                    out[p + 8] = (byte) (newIdx >> 8);
                    byte[] enc = NpkPatcher.encodeWithTrim(out, ln);
                    if (enc == null || enc.length != ln) return "ERR 标签补丁：重编码失败";
                    System.arraycopy(enc, 0, d, off, ln);
                    log.append("label@").append(i).append("=").append(fps).append("帧 ");
                } else {
                    boolean hasLabel = false;
                    for (int p = 0; p + 15 <= code.length; p++) {
                        if (!isOptionPair(code, p)) continue;
                        int keyIdx = (code[p + 7] & 0xff) | ((code[p + 8] & 0xff) << 8);
                        if (keyIdx >= root.consts.size()) continue;
                        Object key = root.consts.get(keyIdx);
                        if (key instanceof byte[] && Arrays.equals((byte[]) key, label)) {
                            hasLabel = true;
                            break;
                        }
                    }
                    if (!hasLabel) return "ERR 标签补丁：找不到 UI_SETTING_FPS_MODE_120 选项对";
                    log.append("label=already ");
                }
                uiDone = true;
            }
        }
        if (!farmDone) return "ERR 农场补丁：未找到 util_farm 条目";
        if (!limitDone) return "ERR 帧率上限补丁：未找到 RenderManager 条目";
        if (!uiDone) return "ERR 标签补丁：未找到 GameSettingHelper 条目";
        return "OK " + log.toString().trim();
    }

    /**
     * 检测脚本包是否含本工具补丁痕迹（GameSettingHelper 新增的 UI_SETTING_FPS_MODE_120 常量）。
     * 返回：1=是补丁版；0=未发现（按干净原版看待）；-1=无法解析/读文件（调用方应拒绝改动并给出修复指引）。
     */
    public static int detectPatched(File f) {
        if (f == null || !f.isFile() || f.length() <= 24) return -1;
        try {
            byte[] d = Files.readAllBytes(f.toPath());
            int count = NpkPatcher.le32(d, 4), ioff = NpkPatcher.le32(d, 20);
            if (count <= 0 || ioff <= 0 || (long) ioff + (long) count * ENTRY_SIZE > d.length) return -1;
            byte[] idx = Arrays.copyOfRange(d, ioff, ioff + count * ENTRY_SIZE);
            Mode3.decryptIndex(idx, 0, idx.length);
            byte[] marker = "UI_SETTING_FPS_MODE_120".getBytes(StandardCharsets.US_ASCII);
            for (int i = 0; i < count; i++) {
                int e = i * ENTRY_SIZE;
                int off = NpkPatcher.le32(idx, e + 4), ln = NpkPatcher.le32(idx, e + 8), orig = NpkPatcher.le32(idx, e + 12);
                if (off <= 0 || ln <= 0 || (long) off + ln > d.length) continue;
                byte[] raw = Arrays.copyOfRange(d, off, off + ln);
                byte[] pyc;
                try { pyc = NpkPatcher.decodeEntry(raw, orig); } catch (Exception ex) { continue; }
                if (NpkPatcher.contains(pyc, marker)) return 1;
            }
            return 0;
        } catch (Throwable t) {
            return -1;
        }
    }

    private static boolean isOptionPair(byte[] code, int p) {
        return (code[p] & 0xff) == 0xa2 && (code[p + 3] & 0xff) == 0xae && (code[p + 6] & 0xff) == 0xa2
                && (code[p + 9] & 0xff) == 0x92 && code[p + 10] == 1 && code[p + 11] == 0
                && (code[p + 12] & 0xff) == 0x64 && code[p + 13] == 2 && code[p + 14] == 0;
    }

    public static String sha256Hex(File f) throws IOException {
        MessageDigest md;
        try {
            md = MessageDigest.getInstance("SHA-256");
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException("SHA-256 not available");
        }
        FileInputStream in = new FileInputStream(f);
        try {
            byte[] buf = new byte[1 << 20];
            int n;
            while ((n = in.read(buf)) > 0) md.update(buf, 0, n);
        } finally {
            in.close();
        }
        byte[] dig = md.digest();
        StringBuilder sb = new StringBuilder(dig.length * 2);
        for (byte b : dig) sb.append(Character.forDigit((b >> 4) & 0xf, 16)).append(Character.forDigit(b & 0xf, 16));
        return sb.toString();
    }

    private static void copy(File src, File dst) throws IOException {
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

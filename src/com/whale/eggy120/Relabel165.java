package com.whale.eggy120;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Arrays;

/** 在首版 120 三档补丁基础上：只把顶部那档（UI_SETTING_FPS_MODE_120）的显示改成字面量 "165帧"，高/节能量保持原 key 与显示。用法: Relabel165 <in> <out> */
public class Relabel165 {
    public static void main(String[] a) throws Exception {
        byte[] d = Files.readAllBytes(Paths.get(a[0]));
        byte[] m1 = "UI_SETTING_FPS_MODE_HIGH".getBytes(StandardCharsets.US_ASCII);
        byte[] m2 = "UI_SETTING_FPS_MODE_LOW".getBytes(StandardCharsets.US_ASCII);
        byte[] mk = "UI_SETTING_FPS_MODE_120".getBytes(StandardCharsets.US_ASCII);
        int count = NpkPatcher.le32(d, 4), ioff = NpkPatcher.le32(d, 20);
        byte[] idx = Arrays.copyOfRange(d, ioff, ioff + count * 28);
        Mode3.decryptIndex(idx, 0, idx.length);
        boolean hit = false;
        for (int i = 0; i < count; i++) {
            int e = i * 28;
            int off = NpkPatcher.le32(idx, e + 4), ln = NpkPatcher.le32(idx, e + 8), orig = NpkPatcher.le32(idx, e + 12);
            if (off <= 0 || ln <= 0 || (long) off + ln > d.length) continue;
            byte[] raw = Arrays.copyOfRange(d, off, off + ln);
            byte[] pyc;
            try { pyc = NpkPatcher.decodeEntry(raw, orig); } catch (Exception ex) { continue; }
            if (!NpkPatcher.contains(pyc, m1) || !NpkPatcher.contains(pyc, m2) || !NpkPatcher.contains(pyc, mk)) continue;
            hit = true;
            Marshal.CodeObj root = Marshal.parse(pyc);
            int base = root.codeStart;
            byte[] code = root.code;
            int target = -1;
            for (int p = 0; p + 15 <= code.length; p++) {
                if ((code[p] & 0xff) != 0xa2 || (code[p + 3] & 0xff) != 0xae || (code[p + 6] & 0xff) != 0xa2
                        || (code[p + 9] & 0xff) != 0x92 || code[p + 10] != 1 || code[p + 11] != 0
                        || (code[p + 12] & 0xff) != 0x64 || code[p + 13] != 2 || code[p + 14] != 0) continue;
                int valIdx = (code[p + 1] & 0xff) | ((code[p + 2] & 0xff) << 8);
                int keyIdx = (code[p + 7] & 0xff) | ((code[p + 8] & 0xff) << 8);
                if (valIdx >= root.consts.size() || keyIdx >= root.consts.size()) continue;
                Object key = root.consts.get(keyIdx);
                if (!(key instanceof byte[])) continue;
                String ks = new String((byte[]) key, StandardCharsets.US_ASCII);
                if (ks.equals("UI_SETTING_FPS_MODE_120")) {
                    target = p;
                    System.out.println("entry " + i + ": top option pos=" + p + " valIdx=" + valIdx + " val=" + root.consts.get(valIdx) + " key=" + ks);
                }
            }
            if (target < 0) { System.out.println("entry " + i + ": top option not found"); continue; }
            int cs = root.constsStart, ce = root.constsEnd;
            int cnt = NpkPatcher.le32(pyc, cs + 1);
            byte[] sb = "165帧".getBytes(StandardCharsets.UTF_8);
            byte[] elem = new byte[5 + sb.length];
            elem[0] = 's';
            elem[1] = (byte) sb.length; elem[2] = (byte) (sb.length >> 8);
            elem[3] = (byte) (sb.length >> 16); elem[4] = (byte) (sb.length >> 24);
            System.arraycopy(sb, 0, elem, 5, sb.length);
            int newIdx = cnt;
            byte[] out = new byte[pyc.length + elem.length];
            System.arraycopy(pyc, 0, out, 0, ce);
            System.arraycopy(elem, 0, out, ce, elem.length);
            System.arraycopy(pyc, ce, out, ce + elem.length, pyc.length - ce);
            out[cs + 1] = (byte) (cnt + 1); out[cs + 2] = (byte) ((cnt + 1) >> 8);
            out[cs + 3] = (byte) ((cnt + 1) >> 16); out[cs + 4] = (byte) ((cnt + 1) >> 24);
            int p = base + target;
            out[p + 7] = (byte) newIdx;
            out[p + 8] = (byte) (newIdx >> 8);
            System.out.println("new label constIdx=" + newIdx + " at pos=" + p);
            byte[] nraw = NpkPatcher.encodeWithTrim(out, ln);
            if (nraw == null || nraw.length != ln) { System.out.println("reencode failed " + (nraw == null ? -1 : nraw.length)); return; }
            System.arraycopy(nraw, 0, d, off, ln);
            System.out.println("entry " + i + " off=" + off + " len=" + ln + " ok");
        }
        if (!hit) { System.out.println("GameSettingHelper not found"); return; }
        Files.write(Paths.get(a[1]), d);
        System.out.println("wrote " + a[1]);
    }
}

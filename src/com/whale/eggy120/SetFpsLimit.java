package com.whale.eggy120;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 把 RenderManager.get_phone_high_fps_limit 的常量 consts[1] 改成目标帧率（默认 185），
 * 并确保函数开头为 `8e 01 00`（LOAD_CONST consts[1]; RETURN）。
 * 用法: SetFpsLimit <script.npk> [limit] [--dry]
 */
public class SetFpsLimit {
    public static void main(String[] a) throws Exception {
        File f = new File(a[0]);
        int limit = a.length > 1 ? Integer.parseInt(a[1]) : 185;
        boolean dry = a.length > 2 && a[2].equals("--dry");
        byte[] d = Files.readAllBytes(f.toPath());
        int count = NpkPatcher.le32(d, 4), ioff = NpkPatcher.le32(d, 20);
        byte[] idx = Arrays.copyOfRange(d, ioff, ioff + count * 28);
        Mode3.decryptIndex(idx, 0, idx.length);
        byte[] k1 = "get_phone_high_fps_limit".getBytes("ISO-8859-1");
        byte[] k2 = "ALLOW_120_NON_PC".getBytes("ISO-8859-1");
        for (int i = 0; i < count; i++) {
            int e = i * 28;
            int off = NpkPatcher.le32(idx, e + 4), ln = NpkPatcher.le32(idx, e + 8), orig = NpkPatcher.le32(idx, e + 12);
            if (off <= 0 || ln <= 0 || (long) off + ln > d.length) continue;
            byte[] raw = Arrays.copyOfRange(d, off, off + ln);
            byte[] pyc;
            try { pyc = NpkPatcher.decodeEntry(raw, orig); } catch (Exception ex) { continue; }
            if (!(NpkPatcher.contains(pyc, k1) && NpkPatcher.contains(pyc, k2))) continue;
            Marshal.CodeObj root = Marshal.parse(pyc);
            List<Marshal.CodeObj> all = new ArrayList<>();
            ExtraPatch.collect(root, all);
            for (Marshal.CodeObj c : all) {
                if (!"get_phone_high_fps_limit".equals(new String(c.name, "ISO-8859-1"))) continue;
                int co = c.constOffsets[1];
                int tp = pyc[co] & 0xff;
                System.out.printf("entry=%d off=%d len=%d consts[1]=%s type=0x%02x offset=%d%n",
                        i, off, ln, c.consts.get(1), tp, co);
                if (tp != 'i') { System.out.println("unexpected const type (not 'i')"); return; }
                int old = NpkPatcher.le32(pyc, co + 1);
                System.out.println("old value=" + old + " target=" + limit);
                byte[] np = pyc.clone();
                System.out.printf("code before: %02x %02x %02x%n", np[c.codeStart] & 0xff,
                        np[c.codeStart + 1] & 0xff, np[c.codeStart + 2] & 0xff);
                np[c.codeStart] = (byte) 0x8e;
                np[c.codeStart + 1] = 0x01;
                np[c.codeStart + 2] = 0x00;
                int v = limit;
                np[co + 1] = (byte) (v & 0xff);
                np[co + 2] = (byte) ((v >> 8) & 0xff);
                np[co + 3] = (byte) ((v >> 16) & 0xff);
                np[co + 4] = (byte) ((v >> 24) & 0xff);
                byte[] enc = NpkPatcher.encodeWithTrim(np, ln);
                if (enc == null) { System.out.println("re-encode failed"); return; }
                System.out.println("encoded changed=" + (!Arrays.equals(enc, raw)));
                if (!dry) {
                    System.arraycopy(enc, 0, d, off, enc.length);
                    Files.write(f.toPath(), d);
                    System.out.println("written " + f);
                }
                return;
            }
        }
        System.out.println("render entry not found");
    }
}

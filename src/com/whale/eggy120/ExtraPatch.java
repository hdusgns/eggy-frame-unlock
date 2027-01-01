package com.whale.eggy120;

import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 追加补丁：把 RenderManager.get_phone_high_fps_limit 的 code 开头改成
 * "LOAD_CONST 120; RETURN" 超级指令（8e 01 00，consts[1]=120），
 * 绕过 bindict 机型帧率上限（本机似乎默认钳 60）。
 * 用法: ExtraPatch <script.npk> [--dry]
 */
public class ExtraPatch {
    public static void main(String[] a) throws Exception {
        File f = new File(a[0]);
        boolean dry = a.length > 1 && a[1].equals("--dry");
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
            collect(root, all);
            for (Marshal.CodeObj c : all) {
                if (!"get_phone_high_fps_limit".equals(new String(c.name, "ISO-8859-1"))) continue;
                System.out.println("found method len=" + c.code.length + " start=" + c.codeStart
                        + " consts[1]=" + c.consts.get(1));
                byte[] code = c.code;
                System.out.printf("before: %02x %02x %02x%n", code[0] & 0xff, code[1] & 0xff, code[2] & 0xff);
                if ((code[0] & 0xff) == 0x8e && (code[1] & 0xff) == 0x01 && code[2] == 0) {
                    System.out.println("already patched");
                    return;
                }
                byte[] np = pyc.clone();
                np[c.codeStart] = (byte) 0x8e;
                np[c.codeStart + 1] = 0x01;
                np[c.codeStart + 2] = 0x00;
                byte[] enc = NpkPatcher.encodeWithTrim(np, ln);
                if (enc == null) { System.out.println("re-encode failed"); return; }
                if (Arrays.equals(enc, raw)) { System.out.println("encoded identical (no change)"); return; }
                System.out.println("patched entry=" + i + " off=" + off + " len=" + ln);
                if (!dry) {
                    System.arraycopy(enc, 0, d, off, enc.length);
                    Files.write(f.toPath(), d);
                    System.out.println("written " + f);
                }
                return;
            }
            System.out.println("method not found in entry " + i);
            return;
        }
        System.out.println("render entry not found");
    }

    static void collect(Object o, List<Marshal.CodeObj> out) {
        if (o instanceof Marshal.CodeObj) {
            out.add((Marshal.CodeObj) o);
            for (Object x : ((Marshal.CodeObj) o).consts) collect(x, out);
        } else if (o instanceof Marshal.TupleObj) {
            for (Object x : ((Marshal.TupleObj) o).items) collect(x, out);
        }
    }
}

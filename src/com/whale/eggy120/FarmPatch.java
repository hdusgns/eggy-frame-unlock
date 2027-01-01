package com.whale.eggy120;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** 让农场不再用自己的帧率上限覆盖全局设置：把 util_farm.apply_farm_frame_rate_by_setting 改成直接 return None。 */
public class FarmPatch {
    static String s(byte[] b) { return new String(b, StandardCharsets.ISO_8859_1); }

    static void collect(Object o, List<Marshal.CodeObj> out) {
        if (o instanceof Marshal.CodeObj) {
            Marshal.CodeObj c = (Marshal.CodeObj) o;
            out.add(c);
            for (Object k : c.consts) collect(k, out);
        } else if (o instanceof Marshal.TupleObj) {
            for (Object k : ((Marshal.TupleObj) o).items) collect(k, out);
        }
    }

    public static void main(String[] a) throws Exception {
        byte[] d = Files.readAllBytes(Paths.get(a[0]));
        byte[] marker1 = "check_farm_high_fps_mode".getBytes(StandardCharsets.US_ASCII);
        byte[] marker2 = "FARM_FRAME_RATE_LIMIT_ANDROID_OPEN".getBytes(StandardCharsets.US_ASCII);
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
            if (!NpkPatcher.contains(pyc, marker1) || !NpkPatcher.contains(pyc, marker2)) continue;
            hit = true;
            Marshal.CodeObj root = Marshal.parse(pyc);
            List<Marshal.CodeObj> all = new ArrayList<>();
            collect(root, all);
            Marshal.CodeObj fn = null;
            for (Marshal.CodeObj c : all) {
                if ("apply_farm_frame_rate_by_setting".equals(s(c.name))) { fn = c; break; }
            }
            if (fn == null || fn.codeStart < 0) { System.out.println("entry " + i + ": function not found"); continue; }
            if ((pyc[fn.codeStart] & 0xff) == 0x8e) {
                System.out.println("entry " + i + ": already no-op");
            } else {
                pyc[fn.codeStart] = (byte) 0x8e;
                pyc[fn.codeStart + 1] = 0;
                pyc[fn.codeStart + 2] = 0;
                byte[] nraw = NpkPatcher.encodeWithTrim(pyc, ln);
                if (nraw == null || nraw.length != ln) { System.out.println("entry " + i + ": reencode failed len=" + (nraw == null ? -1 : nraw.length)); break; }
                System.arraycopy(nraw, 0, d, off, ln);
                System.out.println("entry " + i + " off=" + off + " len=" + ln + ": apply_farm_frame_rate_by_setting -> return None");
            }
        }
        if (!hit) { System.out.println("util_farm entry not found"); return; }
        Files.write(Paths.get(a[1]), d);
        System.out.println("wrote " + a[1]);
    }
}

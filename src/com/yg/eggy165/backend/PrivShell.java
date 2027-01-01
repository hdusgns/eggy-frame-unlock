package com.yg.eggy165.backend;

import android.content.pm.PackageManager;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.concurrent.TimeUnit;

import rikka.shizuku.Shizuku;

/**
 * 特权 shell：优先走 root 的 su -c，失败/未授权时回退到已授权的 Shizuku（shell 身份）。
 * 只给「脚本管理」按钮用，不依赖 LSPosed 模块是否生效。
 */
public final class PrivShell {

    public static final class Result {
        public int exitCode = -1;
        public String output = "";
        public String error = "";
        public String via = "";

        public boolean ok() {
            return exitCode == 0;
        }

        public String summary() {
            StringBuilder sb = new StringBuilder("[").append(via).append("] (exit=").append(exitCode).append(") ").append(output);
            if (error != null && !error.isEmpty()) sb.append(" | ").append(error);
            return sb.toString().trim();
        }
    }

    private PrivShell() {
    }

    public static Result run(String cmd) {
        Result r = runRoot(cmd);
        if (r.ok()) return r;
        Result s = runShizuku(cmd);
        if (s != null) {
            if (!r.ok() && !r.error.isEmpty() && s.error.isEmpty()) {
                s.error = "root 失败: " + r.error;
            }
            return s;
        }
        if (r.error.isEmpty()) r.error = "未获得 root";
        r.error = r.error + "；且没有已授权且可用的 Shizuku";
        return r;
    }

    private static Result runRoot(String cmd) {
        Result r = new Result();
        r.via = "su";
        Process p = null;
        try {
            p = new ProcessBuilder("su", "-c", cmd).redirectErrorStream(true).start();
            final ByteArrayOutputStream bos = new ByteArrayOutputStream();
            final InputStream in = p.getInputStream();
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        byte[] b = new byte[4096];
                        int n;
                        while ((n = in.read(b)) > 0 && bos.size() < 131072) {
                            bos.write(b, 0, n);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
            t.setDaemon(true);
            t.start();
            boolean done = p.waitFor(45, TimeUnit.SECONDS);
            if (!done) {
                try { p.destroyForcibly(); } catch (Throwable ignored) {}
                r.exitCode = -2;
                r.error = "su 执行超时（可能在 KernelSU 里还没点允许）";
                return r;
            }
            r.exitCode = p.exitValue();
            t.join(1500);
            r.output = new String(bos.toByteArray(), "UTF-8").trim();
            if (r.exitCode != 0 && r.output.length() > 0) r.error = r.output;
            return r;
        } catch (Throwable t) {
            r.error = String.valueOf(t);
            return r;
        } finally {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) {}
        }
    }

    private static Result runShizuku(String cmd) {
        try {
            if (!Shizuku.pingBinder()) return null;
            if (Shizuku.checkSelfPermission() != PackageManager.PERMISSION_GRANTED) return null;
            if (!Shell.newProcessAvailable()) return null;
            Shell.Result sr = Shell.run(cmd);
            Result r = new Result();
            r.via = "Shizuku";
            r.exitCode = sr.exitCode;
            r.output = sr.output;
            r.error = sr.error;
            return r;
        } catch (Throwable t) {
            return null;
        }
    }
}

package com.yg.eggy165.backend;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Method;

import rikka.shizuku.Shizuku;

/**
 * 通过 Shizuku 以 shell 身份执行命令（反射调用 13.1.5 里的隐藏入口
 * private static ShizukuRemoteProcess newProcess(String[] cmd, String[] env, String dir)）。
 */
public final class Shell {

    public static final class Result {
        public int exitCode = -1;
        public String output = "";
        public String error = "";

        public boolean ok() {
            return exitCode == 0;
        }

        /** 单行摘要，便于写日志。 */
        public String summary() {
            StringBuilder sb = new StringBuilder("(exit=").append(exitCode).append(") ").append(output);
            if (!error.isEmpty()) sb.append(" | stderr: ").append(error);
            return sb.toString().trim();
        }

        @Override
        public String toString() {
            return summary();
        }
    }

    private Shell() {
    }

    public static boolean newProcessAvailable() {
        try {
            Shizuku.class.getDeclaredMethod("newProcess", String[].class, String[].class, String.class);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    public static Result run(String cmd) {
        Result r = new Result();
        Process p = null;
        try {
            Method m = Shizuku.class.getDeclaredMethod("newProcess",
                    String[].class, String[].class, String.class);
            m.setAccessible(true);
            Object proc = m.invoke(null, new String[]{"/system/bin/sh", "-c", cmd}, null, null);
            if (!(proc instanceof Process)) {
                r.error = "newProcess 未返回进程: " + proc;
                return r;
            }
            p = (Process) proc;
            final InputStream err = p.getErrorStream();
            final ByteArrayOutputStream eb = new ByteArrayOutputStream();
            Thread te = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        byte[] b = new byte[4096];
                        int n;
                        while ((n = err.read(b)) > 0) eb.write(b, 0, n);
                    } catch (Throwable ignored) {
                    }
                }
            });
            te.setDaemon(true);
            te.start();

            ByteArrayOutputStream ob = new ByteArrayOutputStream();
            InputStream in = p.getInputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) ob.write(buf, 0, n);
            r.exitCode = p.waitFor();
            te.join(1500);
            r.output = new String(ob.toByteArray(), "UTF-8").trim();
            r.error = new String(eb.toByteArray(), "UTF-8").trim();
            return r;
        } catch (Throwable t) {
            r.error = String.valueOf(t);
            return r;
        } finally {
            if (p != null) try { p.destroy(); } catch (Throwable ignored) {}
        }
    }
}

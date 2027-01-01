import com.whale.eggy120.PatchPipeline;
import com.yg.eggy165.backend.GuardLog;
import com.yg.eggy165.backend.PatchGuard;

import java.io.File;

/**
 * PC 单测：PatchGuard 后端守卫（默认包，main）。
 * 仅操作 build/guardtest_run 下的测试副本，不触碰 src/ 与手机。
 *
 * 场景：
 *   A 首次 patchOnce：非 null、ok=true、sha256=165 最终版、cache 命中、原版整包备份存在
 *   B 二次 patchOnce：cache 命中返回 null，script 哈希不变
 *   C isPipelineBusy：NeoX/log.txt 写 enter 行 -> true，追加 exit 行 -> false
 *   D holdIfOurs：cache 命中时恢复原版 sha256、删 .eggy_frame_unlock_cache、cacheMatches=false
 */
public final class GuardTest {

    private static final String SAMPLE_SHA256 =
            "15024017EEB64AD6D82C8D6DF6A0D3A86331BE8FDD4AD4E4B247B96C6D676E00";
    private static final String FINAL_SHA256 =
            "BC83D6FFA68D97AC644E660A6CDEF08B69C8AF4629AF406E9629FF960FCB9DE2";

    private static final GuardLog CONSOLE_LOG = line -> System.out.println("[guard-log] " + line);

    private static int total = 0;
    private static int failures = 0;

    private GuardTest() {
    }

    public static void main(String[] args) {
        System.out.println("==== GuardTest: PatchGuard backend tests ====");
        try {
            run();
        } catch (Throwable t) {
            total++;
            failures++;
            System.out.println("[FAIL] uncaught exception: " + t);
            t.printStackTrace(System.out);
        }
        System.out.println();
        System.out.println("==== SUMMARY: checks=" + total + " fail=" + failures + " ====");
        System.exit(failures == 0 ? 0 : 1);
    }

    private static void run() throws Exception {
        File root = new File(System.getProperty("user.dir")).getAbsoluteFile();
        File sample = locateSample(root);
        System.out.println("[setup] root=" + root);
        System.out.println("[setup] sample=" + sample + " exists=" + sample.isFile()
                + " len=" + (sample.isFile() ? sample.length() : -1));
        if (!sample.isFile()) {
            check("setup sample exists", false, sample.getAbsolutePath());
            return;
        }
        String sampleSha = PatchPipeline.sha256Hex(sample);
        check("setup sample sha256 == original", SAMPLE_SHA256.equalsIgnoreCase(sampleSha), sampleSha);
        if (!SAMPLE_SHA256.equalsIgnoreCase(sampleSha)) {
            return;
        }

        File runDir = new File(root, "build" + File.separator + "guardtest_run");
        File neoxDir = new File(runDir, "NeoX");
        File docsDir = new File(neoxDir, "Documents");
        File script = new File(docsDir, "script.npk");
        File logFile = new File(neoxDir, "log.txt");

        System.out.println("[setup] runDir=" + runDir.getAbsolutePath());
        deleteRecursively(runDir);
        if (!docsDir.mkdirs() && !docsDir.isDirectory()) {
            check("setup mkdirs Documents", false, docsDir.getAbsolutePath());
            return;
        }
        PatchGuard.copyFile(sample, script);
        String scriptSha = PatchPipeline.sha256Hex(script);
        check("setup script copy sha256 == original", SAMPLE_SHA256.equalsIgnoreCase(scriptSha), scriptSha);
        check("setup gameLog(script) keeps Neox/log.txt path",
                PatchGuard.gameLog(script).getAbsoluteFile().equals(logFile.getAbsoluteFile()),
                PatchGuard.gameLog(script).getAbsolutePath());

        // ---------------------------------------------------------------- A
        section("A: first patchOnce(script, \"test\", log)");
        long t0 = System.nanoTime();
        PatchPipeline.Outcome a = PatchGuard.patchOnce(script, "test", CONSOLE_LOG);
        long costA = (System.nanoTime() - t0) / 1_000_000L;
        check("A1 patchOnce returns non-null", a != null, a == null ? "null" : "outcome");
        check("A2 outcome.ok == true", a != null && a.ok,
                a == null ? "" : "ok=" + a.ok + " msg=" + a.message);
        check("A3 outcome.sha256 == FINAL", a != null && FINAL_SHA256.equalsIgnoreCase(a.sha256),
                a == null ? "" : a.sha256);
        check("A4 cacheMatches(script) == true", PatchGuard.cacheMatches(script),
                new File(script.getParentFile(), PatchGuard.CACHE_NAME).getAbsolutePath());
        File backup = new File(script.getParentFile(), PatchGuard.BACKUP_NAME);
        boolean backupExists = backup.isFile();
        check("A5 .eggy_frame_unlock_orig exists next to script", backupExists, backup.getAbsolutePath());
        String backupSha = backupExists ? PatchPipeline.sha256Hex(backup) : "";
        check("A6 .eggy_frame_unlock_orig sha256 == original",
                backupExists && SAMPLE_SHA256.equalsIgnoreCase(backupSha), backupSha);
        System.out.println("[A] wall=" + costA + "ms sha=" + (a == null ? "" : a.sha256)
                + " already=" + (a != null && a.already) + " scriptStamp=" + PatchGuard.stamp(script));

        // ---------------------------------------------------------------- B
        section("B: second patchOnce(script, \"test2\", log) -> cache hit");
        String beforeB = PatchPipeline.sha256Hex(script);
        long tb = System.nanoTime();
        PatchPipeline.Outcome b = PatchGuard.patchOnce(script, "test2", CONSOLE_LOG);
        long costB = (System.nanoTime() - tb) / 1_000_000L;
        String afterB = PatchPipeline.sha256Hex(script);
        check("B1 second patchOnce returns null", b == null,
                b == null ? "null" : "returned non-null ok=" + b.ok);
        check("B2 script sha256 unchanged", beforeB.equalsIgnoreCase(afterB), afterB);
        check("B3 script sha256 still FINAL", FINAL_SHA256.equalsIgnoreCase(afterB), afterB);
        System.out.println("[B] wall=" + costB + "ms sha=" + afterB);

        // ---------------------------------------------------------------- C
        section("C: isPipelineBusy via NeoX/log.txt");
        String enterLine = "[00:00:00.000] M [SCRIPT] - PPKPrepareStage - INFO - enter";
        String exitLine = "[00:00:01.000] M [SCRIPT] - PPKPrepareStage - INFO - exit";
        PatchGuard.writeText(logFile, enterLine + "\n");
        System.out.println("[C] wrote: " + enterLine);
        boolean busyEnter = PatchGuard.isPipelineBusy(script);
        check("C1 isPipelineBusy == true after enter line", busyEnter, "actual=" + busyEnter);
        PatchGuard.writeText(logFile, enterLine + "\n" + exitLine + "\n");
        System.out.println("[C] appended: " + exitLine);
        boolean busyExit = PatchGuard.isPipelineBusy(script);
        check("C2 isPipelineBusy == false after exit line", !busyExit, "actual=" + busyExit);

        // ---------------------------------------------------------------- D
        section("D: holdIfOurs(script, log) restores original");
        check("D0 pre-state cacheMatches(script) == true", PatchGuard.cacheMatches(script), "");
        String beforeHold = PatchPipeline.sha256Hex(script);
        boolean held = PatchGuard.holdIfOurs(script, CONSOLE_LOG);
        check("D1 holdIfOurs returns true", held, "beforeHoldSha=" + beforeHold);
        String afterHold = PatchPipeline.sha256Hex(script);
        check("D2 script.npk restored to original sha256",
                SAMPLE_SHA256.equalsIgnoreCase(afterHold), afterHold);
        File cache = new File(script.getParentFile(), PatchGuard.CACHE_NAME);
        check("D3 .eggy_frame_unlock_cache deleted", !cache.exists(), cache.getAbsolutePath());
        check("D4 cacheMatches(script) == false", !PatchGuard.cacheMatches(script), "");
        System.out.println("[D] restored sha=" + afterHold + " scriptStamp=" + PatchGuard.stamp(script));
    }

    private static File locateSample(File root) {
        String prop = System.getProperty("guardtest.sample");
        if (prop != null && !prop.isEmpty()) {
            return new File(prop);
        }
        File rel = new File(root, ".." + File.separator + "08-蛋仔120帧" + File.separator
                + "解包" + File.separator + "原始" + File.separator + "script_hot_orig.npk");
        if (rel.isFile()) {
            return rel;
        }
        return new File("D:" + File.separator + "DeepSeek Harness" + File.separator + "编程学习"
                + File.separator + "模块学习" + File.separator + "08-蛋仔120帧" + File.separator
                + "解包" + File.separator + "原始" + File.separator + "script_hot_orig.npk");
    }

    private static void section(String title) {
        System.out.println();
        System.out.println("-- " + title + " --");
    }

    private static void check(String name, boolean ok, String detail) {
        total++;
        if (!ok) {
            failures++;
        }
        System.out.println((ok ? "[PASS] " : "[FAIL] ") + name
                + (detail == null || detail.isEmpty() ? "" : " | " + detail));
    }

    private static void deleteRecursively(File f) {
        if (f == null || !f.exists()) {
            return;
        }
        if (f.isDirectory()) {
            File[] kids = f.listFiles();
            if (kids != null) {
                for (File k : kids) {
                    deleteRecursively(k);
                }
            }
        }
        if (!f.delete()) {
            System.out.println("[warn] cleanup failed: " + f);
        }
    }
}

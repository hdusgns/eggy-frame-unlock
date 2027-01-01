import com.whale.eggy120.PatchPipeline;

import java.io.File;

/** PC 端回归测试：PipelineTest <in.npk> <out.npk> [期望 sha256] */
public class PipelineTest {
    public static void main(String[] a) throws Exception {
        if (a.length < 2) {
            System.out.println("usage: PipelineTest <in.npk> <out.npk> [expectedSha]");
            System.exit(2);
        }
        long t0 = System.currentTimeMillis();
        PatchPipeline.Outcome o = PatchPipeline.apply(new File(a[0]), new File(a[1]));
        long cost = System.currentTimeMillis() - t0;
        System.out.println("ok=" + o.ok + " already=" + o.already + " cost=" + cost + "ms");
        System.out.println("message=" + o.message);
        System.out.println("sha256=" + o.sha256);
        if (!o.ok) {
            System.exit(1);
        }
        if (a.length >= 3 && !a[2].trim().equalsIgnoreCase(o.sha256)) {
            System.out.println("MISMATCH expected=" + a[2].trim());
            System.exit(3);
        }
    }
}

import com.yg.eggy165.backend.SponsorPolicy;

/** 赞助提醒 7 天循环逻辑的纯 Java 自测（无 Android 依赖）。 */
public class SponsorReminderTest {
    private static final long DAY = 24L * 60L * 60L * 1000L;
    private static int checks = 0;

    private static void check(boolean cond, String msg) {
        checks++;
        if (!cond) throw new AssertionError("FAIL: " + msg);
    }

    public static void main(String[] args) {
        long t0 = 1_700_000_000_000L;

        // 首次：前两次成功使用不提醒，第 3 次首次提醒
        check(!SponsorPolicy.shouldRemind(false, 0, 0L, t0), "count 0 should not remind");
        check(!SponsorPolicy.shouldRemind(false, 1, 0L, t0), "count 1 should not remind");
        check(!SponsorPolicy.shouldRemind(false, 2, 0L, t0), "count 2 should not remind");
        check(SponsorPolicy.shouldRemind(false, 3, 0L, t0), "count 3 first remind");
        check(!SponsorPolicy.shouldRemind(true, 3, 0L, t0), "sponsored never reminds");
        check(!SponsorPolicy.shouldRemind(true, 99, 0L, t0 + 365 * DAY), "sponsored never reminds later");

        // 第 1 次拒绝：7 天冷却
        long next = SponsorPolicy.cooldownUntil(t0);
        check(next == t0 + 7 * DAY, "cooldown exactly 7 days");
        check(!SponsorPolicy.shouldRemind(false, 3, next, t0 + 1L), "right after decline no remind");
        check(!SponsorPolicy.shouldRemind(false, 4, next, t0 + 7 * DAY - 1L), "1ms before 7 days no remind");
        check(SponsorPolicy.shouldRemind(false, 4, next, t0 + 7 * DAY), "exactly 7 days remind");
        check(SponsorPolicy.shouldRemind(false, 5, next, t0 + 8 * DAY), "after 7 days remind");

        // 第 2 次拒绝：仍是 7 天，而不是 30 天
        long t1 = t0 + 7 * DAY;
        long next2 = SponsorPolicy.cooldownUntil(t1);
        check(next2 == t1 + 7 * DAY, "second cooldown still 7 days");
        check(!SponsorPolicy.shouldRemind(false, 5, next2, t1 + 7 * DAY - 1L), "second: before 7 days no remind");
        check(SponsorPolicy.shouldRemind(false, 6, next2, t1 + 7 * DAY), "second: at 7 days remind");

        // 第 3 次及以后：循环仍为 7 天
        long t2 = t1 + 7 * DAY;
        long next3 = SponsorPolicy.cooldownUntil(t2);
        check(next3 == t2 + 7 * DAY, "third cooldown still 7 days");
        check(SponsorPolicy.shouldRemind(false, 7, next3, t2 + 7 * DAY), "third: at 7 days remind");
        check(SponsorPolicy.shouldRemind(false, 7, next3, t2 + 8 * DAY), "7d cooldown: reminds after 7d, not waiting 30d");
        check(SponsorPolicy.shouldRemind(false, 7, next3, t2 + 30 * DAY), "long after cooldown remind");

        // 从不被提醒（成功次数不到 3）即便冷却时间已过也不提醒
        check(!SponsorPolicy.shouldRemind(false, 2, t0 - 1L, t0), "count<3 never remind");

        // 模拟完整序列：第 3 次 -> 提醒 -> 冷却 -> 7 天后再次提醒 -> 再冷却 -> 7 天后再次提醒
        long now = t0;
        long cool = 0L;
        int count = 0;
        int reminds = 0;
        for (int i = 0; i < 20; i++) {
            now += 10 * DAY; // 每次成功使用间隔 10 天，保证冷却已过
            count++;
            if (SponsorPolicy.shouldRemind(false, count, cool, now)) {
                reminds++;
                cool = SponsorPolicy.cooldownUntil(now);
                check(!SponsorPolicy.shouldRemind(false, count + 1, cool, now + 1L), "no immediate re-remind");
                check(SponsorPolicy.shouldRemind(false, count + 1, cool, now + 7 * DAY), "remind after 7 days again");
            }
        }
        check(reminds == 18, "20 uses => first at #3 then every use afterwards (18 reminders), got " + reminds);

        // v1.13 升级迁移：补回 v1.12 因弹窗时序 bug 被消费却没显示的提醒
        check(SponsorPolicy.isStuckV112Cooldown(false, 3, false, t0 + 7 * DAY, t0), "v1.12 stuck cooldown detected");
        check(!SponsorPolicy.isStuckV112Cooldown(true, 3, false, t0 + 7 * DAY, t0), "sponsored not migrated");
        check(!SponsorPolicy.isStuckV112Cooldown(false, 2, false, t0 + 7 * DAY, t0), "count<3 not migrated");
        check(!SponsorPolicy.isStuckV112Cooldown(false, 3, true, t0 + 7 * DAY, t0), "already pending not migrated");
        check(!SponsorPolicy.isStuckV112Cooldown(false, 3, false, 0L, t0), "no cooldown not migrated");
        check(!SponsorPolicy.isStuckV112Cooldown(false, 3, false, t0 - 1L, t0), "expired cooldown not migrated");
        check(SponsorPolicy.shouldRemind(false, 3, 0L, t0), "after migrate cooldown cleared can remind");

        System.out.println("SponsorReminderTest OK (" + checks + " checks)");
    }
}

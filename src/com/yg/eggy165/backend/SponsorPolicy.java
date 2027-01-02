package com.yg.eggy165.backend;

/** 自愿赞助提醒的纯逻辑（不依赖 Android，可在 JVM 上单测）。 */
public final class SponsorPolicy {
    public static final int FIRST_REMIND_COUNT = 3;
    public static final long REMIND_INTERVAL_MS = 7L * 24L * 60L * 60L * 1000L;

    private SponsorPolicy() {
    }

    /** 已赞助永不提醒；第 3 次成功使用首提醒；之后每次冷却到期（7 天）后的下一次成功使用再提醒。 */
    public static boolean shouldRemind(boolean sponsored, int successCount, long nextRemindAt, long now) {
        if (sponsored) return false;
        if (successCount < FIRST_REMIND_COUNT) return false;
        if (nextRemindAt == 0L) return true;
        return now >= nextRemindAt;
    }

    public static long cooldownUntil(long now) {
        return now + REMIND_INTERVAL_MS;
    }

    /**
     * v1.13 升级迁移：v1.12 的提醒在「载入完成，是否启动蛋仔？」弹窗出现前被消费掉，
     * 结果写入了 7 天冷却却来不及显示。升级后命中该状态时补回这次错过的提醒。
     */
    public static boolean isStuckV112Cooldown(boolean sponsored, int successCount, boolean pending,
                                             long nextRemindAt, long now) {
        return !sponsored && successCount >= FIRST_REMIND_COUNT && !pending
                && nextRemindAt > now;
    }
}

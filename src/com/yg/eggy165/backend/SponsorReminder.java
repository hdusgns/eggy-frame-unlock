package com.yg.eggy165.backend;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * 自愿赞助提醒状态：
 * - 第 3 次成功载入帧率后首次提醒；
 * - 暂不支持/关闭提醒后 7 天冷却，之后每次拒绝仍是 7 天循环；
 * - 关于页点「我已赞助」后永不再提醒。
 */
public final class SponsorReminder {
    private static final String PREF = "eggy165_sponsor";
    private static final String K_COUNT = "success_count";
    private static final String K_NEXT = "next_remind_at";
    private static final String K_SPONSORED = "sponsored";
    private static final String K_PENDING = "pending_remind";

    private SponsorReminder() {
    }

    private static SharedPreferences prefs(Context c) {
        return c.getApplicationContext().getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static boolean isSponsored(Context c) {
        return prefs(c).getBoolean(K_SPONSORED, false);
    }

    public static boolean isPending(Context c) {
        return prefs(c).getBoolean(K_PENDING, false);
    }

    public static int successCount(Context c) {
        return prefs(c).getInt(K_COUNT, 0);
    }

    /** 一次性升级迁移：把 v1.12 因弹窗时序 bug 被消费却没显示的提醒补回 pending（只执行一次）。 */
    public static void ensureMigrated(Context c, long now) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean("migrated_v113", false)) return;
        SharedPreferences.Editor e = p.edit().putBoolean("migrated_v113", true);
        if (SponsorPolicy.isStuckV112Cooldown(
                p.getBoolean(K_SPONSORED, false), p.getInt(K_COUNT, 0),
                p.getBoolean(K_PENDING, false), p.getLong(K_NEXT, 0L), now)) {
            e.putLong(K_NEXT, 0L).putBoolean(K_PENDING, true);
        }
        e.apply();
    }

    /** 更新后确认更新日志时调用：未赞助则清冷却并置 pending，保证这次更新后弹一次。 */
    public static boolean triggerAfterUpdate(Context c) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean(K_SPONSORED, false)) return false;
        p.edit().putBoolean(K_PENDING, true).putLong(K_NEXT, 0L).apply();
        return true;
    }

    /** 记一次成功使用；满足提醒条件时置 pending 并返回 true（不在这里弹窗）。 */
    public static boolean noteSuccessfulUse(Context c, long now) {
        SharedPreferences p = prefs(c);
        if (p.getBoolean(K_SPONSORED, false)) return false;
        int count = p.getInt(K_COUNT, 0) + 1;
        boolean remind = SponsorPolicy.shouldRemind(false, count, p.getLong(K_NEXT, 0L), now);
        SharedPreferences.Editor e = p.edit().putInt(K_COUNT, count);
        if (remind) e.putBoolean(K_PENDING, true);
        e.apply();
        return remind;
    }

    /** 准备弹窗：若 pending 且条件满足，则设 7 天冷却、清 pending 并返回 true。 */
    public static boolean consumeReminder(Context c, long now) {
        SharedPreferences p = prefs(c);
        if (!p.getBoolean(K_PENDING, false)) return false;
        boolean sponsored = p.getBoolean(K_SPONSORED, false);
        int count = p.getInt(K_COUNT, 0);
        long next = p.getLong(K_NEXT, 0L);
        SharedPreferences.Editor e = p.edit().putBoolean(K_PENDING, false);
        boolean ok = SponsorPolicy.shouldRemind(sponsored, count, next, now);
        if (ok) e.putLong(K_NEXT, SponsorPolicy.cooldownUntil(now));
        e.apply();
        return ok;
    }

    /** 关于页「我已赞助」：之后永不再提醒。 */
    public static void markSponsored(Context c) {
        prefs(c).edit()
                .putBoolean(K_SPONSORED, true)
                .putBoolean(K_PENDING, false)
                .putLong(K_NEXT, 0L)
                .apply();
    }
}

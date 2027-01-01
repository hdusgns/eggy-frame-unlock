package com.yg.eggy165.backend;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;

import com.whale.eggy120.PatchPipeline;

/**
 * 接收蛋仔进程里的 LSPosed 模块广播回来的真实脚本状态，并保存到 App 本地偏好。
 * 模块侧 RemotePreferences 是只读实现，所以状态回传走显式广播。
 */
public class ScriptStateReceiver extends BroadcastReceiver {

    public interface Listener {
        void onScriptStateReceived();
    }

    private static volatile Listener listener;

    public static void setListener(Listener l) {
        listener = l;
    }

    @Override
    public void onReceive(Context context, Intent intent) {
        if (context == null || intent == null) return;
        if (PatchGuard.RESULT_ACTION.equals(intent.getAction())) {
            receiveResult(context, intent);
            return;
        }
        if (!PatchGuard.STATUS_ACTION.equals(intent.getAction())) return;

        int fps = intent.getIntExtra(PatchGuard.KEY_ACTUAL_FPS, -1);
        long at = intent.getLongExtra(PatchGuard.KEY_ACTUAL_AT, 0L);
        String sha = intent.getStringExtra(PatchGuard.KEY_ACTUAL_SHA);
        if (at <= 0L) return;
        if (fps < 0 || (fps > 0 && !PatchPipeline.isSupportedFps(fps))) fps = -1;

        SharedPreferences sp = context.getSharedPreferences(PatchGuard.STATUS_STORE, Context.MODE_PRIVATE);
        long prevAt = sp.getLong(PatchGuard.KEY_ACTUAL_AT, 0L);
        if (at < prevAt) return;
        int verdict = intent.getIntExtra(PatchGuard.KEY_ACTUAL_VERDICT, -1);
        boolean stateValid = intent.getBooleanExtra(PatchGuard.KEY_ACTUAL_STATE_VALID, false);
        boolean backupValid = intent.getBooleanExtra(PatchGuard.KEY_ACTUAL_BACKUP_VALID, false);
        boolean auxStale = intent.getBooleanExtra(PatchGuard.KEY_ACTUAL_AUX_STALE, false);
        boolean ok = sp.edit()
                .putInt(PatchGuard.KEY_ACTUAL_FPS, fps)
                .putString(PatchGuard.KEY_ACTUAL_SHA, sha == null ? "" : sha)
                .putLong(PatchGuard.KEY_ACTUAL_AT, at)
                .putInt(PatchGuard.KEY_ACTUAL_VERDICT, verdict)
                .putBoolean(PatchGuard.KEY_ACTUAL_STATE_VALID, stateValid)
                .putBoolean(PatchGuard.KEY_ACTUAL_BACKUP_VALID, backupValid)
                .putBoolean(PatchGuard.KEY_ACTUAL_AUX_STALE, auxStale)
                .commit();
        if (!ok) return;

        notifyListener();
    }

    private void receiveResult(Context context, Intent intent) {
        long at = intent.getLongExtra(PatchGuard.KEY_RESULT_AT, 0L);
        if (at <= 0L) return;
        boolean ok = intent.getBooleanExtra(PatchGuard.KEY_RESULT_OK, false);
        int fps = intent.getIntExtra(PatchGuard.KEY_RESULT_FPS, 0);
        String cmd = intent.getStringExtra(PatchGuard.KEY_RESULT_CMD);
        String msg = intent.getStringExtra(PatchGuard.KEY_RESULT_MSG);
        if (cmd == null) cmd = "";
        if (msg == null) msg = "";
        SharedPreferences sp = context.getSharedPreferences(PatchGuard.STATUS_STORE, Context.MODE_PRIVATE);
        if (at < sp.getLong(PatchGuard.KEY_RESULT_AT, 0L)) return;
        boolean stored = sp.edit()
                .putBoolean(PatchGuard.KEY_RESULT_OK, ok)
                .putInt(PatchGuard.KEY_RESULT_FPS, fps)
                .putString(PatchGuard.KEY_RESULT_CMD, cmd)
                .putString(PatchGuard.KEY_RESULT_MSG, msg)
                .putLong(PatchGuard.KEY_RESULT_AT, at)
                .commit();
        if (!stored) return;
        notifyListener();
    }

    private void notifyListener() {
        Listener l = listener;
        if (l != null) {
            try {
                l.onScriptStateReceived();
            } catch (Throwable ignored) {
            }
        }
    }
}

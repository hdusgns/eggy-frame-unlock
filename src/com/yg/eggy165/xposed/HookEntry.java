package com.yg.eggy165.xposed;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.util.Log;

import com.whale.eggy120.PatchPipeline;
import com.yg.eggy165.backend.GuardLog;
import com.yg.eggy165.backend.PatchGuard;
import com.yg.eggy165.backend.ScriptStore;

import java.io.File;

import io.github.libxposed.api.XposedModule;
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam;
import io.github.libxposed.api.XposedModuleInterface.PackageLoadedParam;

/**
 * LSPosed 入口（现代 libxposed API 102 模块）：只处理 com.netease.party 主进程。
 *
 * 行为约定（用户要求：只有点了「载入/恢复」才执行，且不要与 Shizuku/root 打架）：
 *  - 模块自身【不自动打补丁】、热更后不自动重打；
 *  - 只监听 App 通过 libxposed Remote Preferences 发出的明确指令：
 *      cmd=patch   → 按账本规则载入 fps 帧（两备份 + 状态账本 + 辅助指纹校验）
 *      cmd=restore → 校验当前确为本工具补丁且原版备份对应后，写回原版
 *  - seq 时间戳超过 5 分钟的旧指令直接作废，避免下次启动误执行；
 *  - 冷启动：只执行未处理且新鲜的指令，其余什么都不做；
 *  - 运行中：每 1.2s 轮询，执行成功后关闭游戏进程，重新打开才会加载新脚本；
 *  - 账本/备份不一致、未知脚本一律拒绝改动，并在日志里提示「修复客户端」。
 */
public class HookEntry extends XposedModule {

    private static final String PKG = "com.netease.party";
    private static final String TAG = PatchGuard.TAG;

    private final GuardLog LOG = new GuardLog() {
        @Override
        public void log(String line) {
            try {
                HookEntry.this.log(Log.INFO, TAG, line);
            } catch (Throwable ignored) {
                Log.i(TAG, line);
            }
        }
    };

    private volatile boolean mainProcess = false;
    private static volatile boolean done = false;
    private static volatile long handledSeq = 0L;
    private static volatile boolean applying = false;
    /** 本次指令是否真的改动了脚本文件；已是目标状态（noop）时不杀游戏进程。 */
    private boolean changed = false;
    /** 本次手动指令的结果说明（成功说明或失败原因），随广播回传给 App 提示用户。 */
    private String commandMessage = "";

    @Override
    public void onModuleLoaded(ModuleLoadedParam param) {
        String proc = param.getProcessName();
        mainProcess = PKG.equals(proc);
        try {
            LOG.log(TAG + ": module loaded in process " + proc + " (manual-command mode, ledger store)");
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onPackageLoaded(PackageLoadedParam param) {
        if (!mainProcess) return;
        if (!PKG.equals(param.getPackageName())) return;
        if (done) return;
        done = true;
        startAliveServer();
        try {
            final File f = PatchGuard.findScript();
            if (f == null) {
                LOG.log(TAG + ": script.npk not found");
                return;
            }
            final File seqFile = new File(f.getParentFile(), PatchGuard.CMD_SEQ_NAME);
            handledSeq = readSeq(seqFile);

            final SharedPreferences p;
            try {
                p = getRemotePreferences(PatchGuard.PREF_GROUP);
            } catch (Throwable t) {
                LOG.log(TAG + ": remote prefs unavailable: " + t);
                return;
            }
            if (p == null) {
                LOG.log(TAG + ": remote prefs null");
                return;
            }

            // 1) 冷启动：只处理 App 点「载入/恢复」留下的未执行指令；没有指令就什么都不做
            long seq = p.getLong(PatchGuard.KEY_SEQ, 0L);
            String cmd = p.getString(PatchGuard.KEY_CMD, "");
            int limit = p.getInt(PatchGuard.KEY_LIMIT, PatchPipeline.TARGET_FPS);
            boolean coldCommandRunning = false;
            if (seq > handledSeq && isCommand(cmd)) {
                if (!isFresh(seq)) {
                    LOG.log(TAG + " cold-start skip stale manual cmd=" + cmd + " seq=" + seq);
                    handledSeq = seq;
                    writeSeq(seqFile, seq);
                } else if (PatchGuard.CMD_KILL.equals(cmd)) {
                    // 刚启动不能自己把自己结束；App 稍后会把真正指令覆盖上来
                    LOG.log(TAG + " cold-start ignore kill cmd seq=" + seq);
                    handledSeq = seq;
                    writeSeq(seqFile, seq);
                } else if (PatchGuard.CMD_PATCH.equals(cmd)) {
                    // 打补丁很重（实测约 12 秒），不能在游戏启动主线程上同步做，否则会启动 ANR 闪退。
                    // 先认领 seq，让游戏正常启动，补丁在后台线程执行；成功后由模块结束进程，App 会自动重开蛋仔。
                    LOG.log(TAG + " cold-start defer patch to background seq=" + seq);
                    coldCommandRunning = true;
                    handledSeq = seq;
                    writeSeq(seqFile, seq);
                    Thread patchThread = new Thread(new Runnable() {
                        @Override
                        public void run() {
                            boolean ok = applyCommand(f, cmd, limit, true);
                            LOG.log(TAG + " cold-start background patch done ok=" + ok);
                        }
                    }, "eggy165-cold-patch");
                    patchThread.setDaemon(true);
                    patchThread.start();
                } else {
                    // restore 只是复制原版备份（约 0.3 秒），可以同步完成，首次打开即生效
                    LOG.log(TAG + " cold-start manual cmd=" + cmd + " limit=" + limit + " seq=" + seq);
                    coldCommandRunning = true;
                    boolean ok = applyCommand(f, cmd, limit, false);
                    LOG.log(TAG + " cold-start manual cmd done ok=" + ok);
                    handledSeq = seq;
                    writeSeq(seqFile, seq);
                }
            } else {
                LOG.log(TAG + ": no pending manual command; skip patch (manual mode)");
            }
            // 状态检查（读 48MB 脚本多次哈希）不能在游戏启动主线程上做，否则会 ANR 被系统杀掉
            if (!coldCommandRunning) {
                Thread initState = new Thread(new Runnable() {
                    @Override
                    public void run() {
                        publishActualState(f);
                    }
                }, "eggy165-state-init");
                initState.setDaemon(true);
                initState.start();
            }

            // 2) 游戏运行中：轮询 Remote Preferences，收到新的明确指令再执行
            Thread poll = new Thread(new Runnable() {
                @Override
                public void run() {
                    while (true) {
                        try {
                            Thread.sleep(1200L);
                        } catch (InterruptedException e) {
                            return;
                        }
                        if (applying) continue;
                        try {
                            // RemotePreferences 是创建时的快照；每轮重新向框架拉取，才能看到游戏运行中 App 新发的指令
                            SharedPreferences cur = getRemotePreferences(PatchGuard.PREF_GROUP);
                            if (cur == null) continue;
                            long s = cur.getLong(PatchGuard.KEY_SEQ, 0L);
                            String c = cur.getString(PatchGuard.KEY_CMD, "");
                            int lim = cur.getInt(PatchGuard.KEY_LIMIT, PatchPipeline.TARGET_FPS);
                            if (s <= handledSeq || !isCommand(c)) continue;
                            applying = true;
                            if (!isFresh(s)) {
                                LOG.log(TAG + " runtime skip stale manual cmd=" + c + " seq=" + s);
                                handledSeq = s;
                                writeSeq(seqFile, s);
                                applying = false;
                                continue;
                            }
                            LOG.log(TAG + " runtime manual cmd=" + c + " limit=" + lim + " seq=" + s);
                            if (PatchGuard.CMD_KILL.equals(c)) {
                                handledSeq = s;
                                writeSeq(seqFile, s);
                                applying = false;
                                LOG.log(TAG + " runtime kill requested -> closing game process");
                                try {
                                    android.os.Process.killProcess(android.os.Process.myPid());
                                } catch (Throwable t) {
                                    Log.i(TAG, "kill failed: " + t);
                                    System.exit(0);
                                }
                                continue;
                            }
                            boolean ok = applyCommand(f, c, lim, true);
                            handledSeq = s;
                            writeSeq(seqFile, s);
                            LOG.log(TAG + " runtime cmd done ok=" + ok);
                            applying = false;
                        } catch (Throwable t) {
                            applying = false;
                            LOG.log(TAG + " cmd loop err: " + t);
                        }
                    }
                }
            }, "eggy165-cmd-poll");
            poll.setDaemon(true);
            poll.start();
        } catch (Throwable t) {
            LOG.log(TAG + " err: " + t);
        }
    }

    private static boolean isCommand(String c) {
        return PatchGuard.CMD_PATCH.equals(c) || PatchGuard.CMD_RESTORE.equals(c)
                || PatchGuard.CMD_KILL.equals(c);
    }

    /** seq 是 App 发出的当前时间毫秒；过旧（>5 分钟）或来自异常未来时间都作废。 */
    private static boolean isFresh(long seq) {
        long age = System.currentTimeMillis() - seq;
        return age >= -60000L && age <= ScriptStore.CMD_MAX_AGE_MS;
    }

    /** 执行明确的手动指令；成功且 killAfter=true 时结束游戏进程。 */
    private boolean applyCommand(File f, String cmd, int limit, boolean killAfter) {
        boolean ok = false;
        changed = false;
        commandMessage = "";
        try {
            if (PatchGuard.CMD_RESTORE.equals(cmd)) {
                ok = applyRestore(f);
            } else if (PatchGuard.CMD_PATCH.equals(cmd)) {
                ok = applyPatch(f, limit);
            }
        } catch (Throwable t) {
            LOG.log(TAG + " manual cmd err: " + t);
            commandMessage = "指令执行异常：" + t;
        }
        if (commandMessage == null || commandMessage.isEmpty()) {
            commandMessage = ok
                    ? (PatchGuard.CMD_RESTORE.equals(cmd) ? "已恢复原版脚本" : "已载入 " + limit + " 帧补丁")
                    : "操作失败，请重试；如果仍然失败，请打开蛋仔客户端修复客户端后再试。";
        }
        // 指令执行后重新检查脚本并回传真实状态；结果也通知 App。
        // 冷启动时必须在主线程尽快返回让游戏继续加载，耗时检查放后台线程，避免启动 ANR。
        if (killAfter) {
            publishActualState(f);
            sendResultBroadcast(cmd, ok, limit, commandMessage, System.currentTimeMillis());
        } else {
            final String resultCmd = cmd;
            final boolean resultOk = ok;
            final int resultFps = limit;
            final String resultMsg = commandMessage;
            Thread publisher = new Thread(new Runnable() {
                @Override
                public void run() {
                    publishActualState(f);
                    sendResultBroadcast(resultCmd, resultOk, resultFps, resultMsg, System.currentTimeMillis());
                }
            }, "eggy165-cold-result");
            publisher.setDaemon(true);
            publisher.start();
        }
        if (killAfter && ok && !changed) {
            LOG.log(TAG + " manual cmd noop; keep process alive");
        }
        if (killAfter && ok && changed) {
            // 载入补丁完成后把 App 拉回前台，显示完成进度和「是否启动蛋仔」确认框；
            // 否则从桌面手动打开蛋仔时，结束后系统只会回到桌面。
            if (PatchGuard.CMD_PATCH.equals(cmd)) {
                bringAppToFront();
            }
            try {
                Thread.sleep(450L);
            } catch (InterruptedException ignored) {
            }
            LOG.log(TAG + " manual cmd applied -> closing game process");
            try {
                android.os.Process.killProcess(android.os.Process.myPid());
            } catch (Throwable t) {
                Log.i(TAG, "kill failed: " + t);
                System.exit(0);
            }
        }
        return ok;
    }

    /** 补丁完成后把本 App 的 MainActivity 拉回前台（调用时游戏进程仍是前台，允许启动 Activity）。 */
    private void bringAppToFront() {
        try {
            Context ctx = currentAppContext();
            if (ctx == null) {
                LOG.log(TAG + " bring app to front skipped: no context");
                return;
            }
            Intent intent = new Intent();
            intent.setComponent(new ComponentName(PatchGuard.MODULE_PKG, PatchGuard.MODULE_PKG + ".MainActivity"));
            intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP | Intent.FLAG_ACTIVITY_SINGLE_TOP);
            ctx.startActivity(intent);
            LOG.log(TAG + " bring app to front");
        } catch (Throwable t) {
            LOG.log(TAG + " bring app to front err: " + t);
        }
    }

    /**
     * 只读检查当前 script.npk（与 applyPatch/applyRestore 相同的账本/备份/指纹判据），
     * 把实际结果写回 Remote Preferences，供 App 在 LSPosed 文件不可读时显示真实帧状态。
     * 拿不准时写 -1（未知），绝不猜成原版或某个帧率。
     */
    private void publishActualState(File script) {
        int fps = -1;
        String sha = "";
        int verdict = -1;
        boolean stateValid = false, backupValid = false, auxStale = false;
        try {
            if (script != null) {
                sha = ScriptStore.sha256(script);
                File orig = ScriptStore.origFile(script);
                File prev = ScriptStore.prevFile(script);
                String origSha = ScriptStore.sha256(orig);
                String prevSha = ScriptStore.sha256(prev);
                String stateJson = ScriptStore.readTextSafe(ScriptStore.stateFile(script));
                String auxFp = ScriptStore.auxFpDirect(script);
                int detect = (ScriptStore.parseState(stateJson) == null && origSha.isEmpty())
                        ? PatchPipeline.detectPatched(script) : 0;
                ScriptStore.Inspect iv = ScriptStore.inspect(sha, origSha, prevSha, stateJson, auxFp, detect);
                verdict = iv.code;
                stateValid = iv.stateValid;
                backupValid = iv.backupValid;
                auxStale = iv.auxStale;
                if ((iv.code == ScriptStore.C_PATCHED || iv.code == ScriptStore.C_PATCHED_STALE)
                        && iv.currentIsPatched && iv.state != null
                        && PatchPipeline.isSupportedFps(iv.state.fps)) {
                    fps = iv.state.fps;
                } else if (iv.code == ScriptStore.C_ORIGINAL
                        || iv.code == ScriptStore.C_BASE_NEW_VERSION
                        || iv.code == ScriptStore.C_NO_LEDGER) {
                    fps = 0;
                }
            }
        } catch (Throwable t) {
            LOG.log(TAG + " actual state inspect err: " + t);
            fps = -1;
        }
        // 模块进程里的 RemotePreferences 是只读实现，改走显式广播回传给 App
        sendStateBroadcast(fps, sha == null ? "" : sha, System.currentTimeMillis(),
                verdict, stateValid, backupValid, auxStale);
    }

    /** 在蛋仔进程内监听本机端口，进程存活期间 App 能连上，进程结束后端口关闭。 */
    private void startAliveServer() {
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                java.net.ServerSocket ss = null;
                try {
                    ss = new java.net.ServerSocket();
                    ss.setReuseAddress(true);
                    ss.bind(new java.net.InetSocketAddress("127.0.0.1", PatchGuard.ALIVE_PORT), 4);
                    LOG.log(TAG + " alive server listening");
                    while (true) {
                        java.net.Socket s = ss.accept();
                        try {
                            s.getOutputStream().write("EGGY165\n".getBytes("UTF-8"));
                        } catch (Throwable ignored) {
                        }
                        try {
                            s.close();
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (Throwable ex) {
                    LOG.log(TAG + " alive server err: " + ex);
                } finally {
                    if (ss != null) {
                        try {
                            ss.close();
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }
        }, "eggy165-alive");
        t.setDaemon(true);
        t.start();
    }

    private static Context currentAppContext() {
        try {
            Class<?> at = Class.forName("android.app.ActivityThread");
            Object app = at.getMethod("currentApplication").invoke(null);
            if (app instanceof Context) return (Context) app;
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** onPackageLoaded 阶段 Application 可能还没创建，等它就绪后再发一次。 */
    private void sendStateBroadcast(final int fps, final String sha, final long at,
                                    final int verdict, final boolean stateValid,
                                    final boolean backupValid, final boolean auxStale) {
        Context ctx = currentAppContext();
        if (ctx != null) {
            doSendState(ctx, fps, sha, at, verdict, stateValid, backupValid, auxStale);
            return;
        }
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 600; i++) {
                    Context c = currentAppContext();
                    if (c != null) {
                        doSendState(c, fps, sha, at, verdict, stateValid, backupValid, auxStale);
                        return;
                    }
                    try {
                        Thread.sleep(100L);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
                LOG.log(TAG + " actual state broadcast skipped: no app context");
            }
        }, "eggy165-state-send");
        waiter.setDaemon(true);
        waiter.start();
    }

    private void doSendState(Context ctx, int fps, String sha, long at,
                             int verdict, boolean stateValid, boolean backupValid, boolean auxStale) {
        try {
            Intent intent = new Intent(PatchGuard.STATUS_ACTION);
            intent.setComponent(new ComponentName(PatchGuard.MODULE_PKG, PatchGuard.STATUS_RECEIVER));
            intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            intent.putExtra(PatchGuard.KEY_ACTUAL_FPS, fps);
            intent.putExtra(PatchGuard.KEY_ACTUAL_SHA, sha);
            intent.putExtra(PatchGuard.KEY_ACTUAL_AT, at);
            intent.putExtra(PatchGuard.KEY_ACTUAL_VERDICT, verdict);
            intent.putExtra(PatchGuard.KEY_ACTUAL_STATE_VALID, stateValid);
            intent.putExtra(PatchGuard.KEY_ACTUAL_BACKUP_VALID, backupValid);
            intent.putExtra(PatchGuard.KEY_ACTUAL_AUX_STALE, auxStale);
            ctx.sendBroadcast(intent);
            LOG.log(TAG + " actual state broadcast fps=" + fps + " at=" + at + " verdict=" + verdict);
        } catch (Throwable t) {
            LOG.log(TAG + " actual state broadcast err: " + t);
        }
    }

    private void sendResultBroadcast(final String cmd, final boolean ok, final int fps,
                                     final String msg, final long at) {
        Context ctx = currentAppContext();
        if (ctx != null) {
            doSendResult(ctx, cmd, ok, fps, msg, at);
            return;
        }
        Thread waiter = new Thread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 600; i++) {
                    Context c = currentAppContext();
                    if (c != null) {
                        doSendResult(c, cmd, ok, fps, msg, at);
                        return;
                    }
                    try {
                        Thread.sleep(100L);
                    } catch (InterruptedException e) {
                        return;
                    }
                }
            }
        }, "eggy165-result-send");
        waiter.setDaemon(true);
        waiter.start();
    }

    private void doSendResult(Context ctx, String cmd, boolean ok, int fps, String msg, long at) {
        try {
            Intent intent = new Intent(PatchGuard.RESULT_ACTION);
            intent.setComponent(new ComponentName(PatchGuard.MODULE_PKG, PatchGuard.STATUS_RECEIVER));
            intent.addFlags(Intent.FLAG_INCLUDE_STOPPED_PACKAGES);
            intent.putExtra(PatchGuard.KEY_RESULT_OK, ok);
            intent.putExtra(PatchGuard.KEY_RESULT_CMD, cmd);
            intent.putExtra(PatchGuard.KEY_RESULT_FPS, fps);
            intent.putExtra(PatchGuard.KEY_RESULT_MSG, msg == null ? "" : msg);
            intent.putExtra(PatchGuard.KEY_RESULT_AT, at);
            ctx.sendBroadcast(intent);
            LOG.log(TAG + " result broadcast cmd=" + cmd + " ok=" + ok + " msg=" + msg);
        } catch (Throwable t) {
            LOG.log(TAG + " result broadcast err: " + t);
        }
    }

    // ------------------------------------------------------------------ 载入（两备份 + 账本）

    private boolean applyPatch(File script, int fps) {
        if (!PatchPipeline.isSupportedFps(fps)) {
            LOG.log(TAG + " patch refused: unsupported fps=" + fps);
            commandMessage = "不支持的帧率：" + fps;
            return false;
        }
        ScriptStore.migrateLegacy(script);
        File dir = script.getParentFile();
        File orig = ScriptStore.origFile(script);
        File prev = ScriptStore.prevFile(script);
        File stageIn = null, stageOut = null, newOrigTmp = null, prevTmp = null;
        try {
            ScriptStore.LockHandle lock = ScriptStore.lock(script);
            try {
                String curSha = ScriptStore.sha256(script);
                String origSha = ScriptStore.sha256(orig);
                String prevSha = ScriptStore.sha256(prev);
                String stateJson = ScriptStore.readTextSafe(ScriptStore.stateFile(script));
                String auxFp = ScriptStore.auxFpDirect(script);
                String parsedState = stateJson;
                ScriptStore.State ps = ScriptStore.parseState(stateJson);
                int detect = (ps == null && origSha.isEmpty()) ? PatchPipeline.detectPatched(script) : 0;
                ScriptStore.Inspect iv = ScriptStore.inspect(curSha, origSha, prevSha, parsedState, auxFp, detect);

                if (iv.code == ScriptStore.C_PATCHED && iv.state != null && iv.state.fps == fps && !iv.auxStale) {
                    LOG.log(TAG + " already at " + fps + " fps; nothing to do");
                    commandMessage = "当前已是 " + fps + " 帧补丁版，无需重复载入。";
                    return true;
                }
                if (!ScriptStore.canLoadFromInspect(iv.code)) {
                    LOG.log(TAG + " patch refused: " + iv.message);
                    commandMessage = iv.message;
                    return false;
                }

                boolean sourceIsOrig = (iv.code == ScriptStore.C_PATCHED || iv.code == ScriptStore.C_PATCHED_STALE);
                File source = sourceIsOrig ? orig : script;
                String baseSha = sourceIsOrig ? iv.origSha : iv.curSha;
                boolean needNewOrig = !sourceIsOrig && (!iv.stateValid || iv.code == ScriptStore.C_BASE_NEW_VERSION);
                if (!ScriptStore.isValidSha(baseSha)) {
                    LOG.log(TAG + " patch refused: no valid base sha. " + ScriptStore.REPAIR_HINT);
                    commandMessage = "缺少可用的原版备份，无法载入补丁。" + ScriptStore.REPAIR_HINT;
                    return false;
                }

                stageIn = new File(dir, ".eggy_frame_unlock_stage_in_" + System.nanoTime() + ".npk");
                stageOut = new File(dir, ".eggy_frame_unlock_stage_out_" + System.nanoTime() + ".npk");
                ScriptStore.copyAtomic(source, stageIn);
                if (!sourceIsOrig) {
                    int d = PatchPipeline.detectPatched(stageIn);
                    if (d != 0) {
                        LOG.log(TAG + " patch refused: not a clean original (detect=" + d + "). " + ScriptStore.REPAIR_HINT);
                        commandMessage = "当前脚本不是干净的原版，可能被其他工具修改过，已拒绝载入。" + ScriptStore.REPAIR_HINT;
                        return false;
                    }
                }
                if (needNewOrig) {
                    newOrigTmp = new File(dir, ".eggy_frame_unlock_neworig_" + System.nanoTime() + ".npk");
                    ScriptStore.copyAtomic(script, newOrigTmp);
                    if (!baseSha.equals(ScriptStore.sha256(newOrigTmp))) {
                        LOG.log(TAG + " patch refused: new original copy sha mismatch");
                        commandMessage = "保存原版备份校验失败，已停止载入。请重试。";
                        return false;
                    }
                }

                PatchPipeline.Outcome o = PatchPipeline.apply(stageIn, stageOut, fps);
                if (o == null || !o.ok) {
                    LOG.log(TAG + " patch failed: " + (o == null ? "null" : o.message));
                    commandMessage = "生成补丁失败：" + (o == null ? "补丁流程没有返回结果" : o.message);
                    return false;
                }
                String newSha = ScriptStore.sha256(stageOut);
                if (!newSha.equalsIgnoreCase(o.sha256)) {
                    LOG.log(TAG + " patch refused: output sha mismatch");
                    commandMessage = "补丁输出校验失败，已停止载入。";
                    return false;
                }

                // 1) 写新脚本（同目录临时文件原子改名）→ 2) 校验
                ScriptStore.moveReplace(stageOut, script);
                String after = ScriptStore.sha256(script);
                if (!newSha.equals(after)) {
                    LOG.log(TAG + " patch failed: script sha after replace mismatch");
                    commandMessage = "脚本写入后校验不一致，已停止载入，请重试。";
                    return false;
                }

                // 3) 旧原版 → prev；4) 新原版 → orig
                if (needNewOrig) {
                    if (iv.stateValid && ScriptStore.isValidSha(iv.origSha) && !iv.origSha.equalsIgnoreCase(baseSha)) {
                        prevTmp = new File(dir, ".eggy_frame_unlock_prev_tmp_" + System.nanoTime() + ".npk");
                        ScriptStore.copyAtomic(orig, prevTmp);
                        ScriptStore.moveReplace(prevTmp, prev);
                    }
                    ScriptStore.moveReplace(newOrigTmp, orig);
                    String origAfter = ScriptStore.sha256(orig);
                    if (!baseSha.equals(origAfter)) {
                        LOG.log(TAG + " patch failed: orig backup sha mismatch");
                        commandMessage = "原版备份校验失败，已停止载入。请重试。";
                        return false;
                    }
                }

                // 5) 更新账本
                ScriptStore.State ns = new ScriptStore.State();
                ns.baseSha = baseSha;
                ns.patchedSha = newSha;
                ns.fps = fps;
                ns.baseSize = stageIn.length();
                ns.patchSize = (stageOut.exists() ? stageOut.length() : script.length());
                ns.updatedAt = System.currentTimeMillis();
                ns.auxFp = auxFp;
                ScriptStore.writeState(script, ns);
                ScriptStore.deleteQuiet(ScriptStore.cacheFile(script));
                LOG.log(TAG + " patch ok fps=" + fps + " base=" + shorten(baseSha) + " patched=" + shorten(newSha)
                        + " log=" + o.message);
                if (iv.code == ScriptStore.C_ORIGINAL && !iv.hasState) {
                    commandMessage = "已载入 " + fps + " 帧补丁（原账本丢失，已按当前原版备份重建账本）。";
                } else {
                    commandMessage = "已载入 " + fps + " 帧补丁。";
                }
                changed = true;
                return true;
            } finally {
                try { lock.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            LOG.log(TAG + " patch err: " + t);
            commandMessage = "载入补丁时出错：" + t;
            return false;
        } finally {
            if (stageIn != null) ScriptStore.deleteQuiet(stageIn);
            if (stageOut != null) ScriptStore.deleteQuiet(stageOut);
            if (newOrigTmp != null) ScriptStore.deleteQuiet(newOrigTmp);
            if (prevTmp != null) ScriptStore.deleteQuiet(prevTmp);
        }
    }

    // ------------------------------------------------------------------ 恢复原版

    private boolean applyRestore(File script) {
        ScriptStore.migrateLegacy(script);
        File dir = script.getParentFile();
        File orig = ScriptStore.origFile(script);
        File tmp = null;
        try {
            ScriptStore.LockHandle lock = ScriptStore.lock(script);
            try {
                String curSha = ScriptStore.sha256(script);
                String origSha = ScriptStore.sha256(orig);
                String prevSha = ScriptStore.sha256(ScriptStore.prevFile(script));
                String stateJson = ScriptStore.readTextSafe(ScriptStore.stateFile(script));
                String auxFp = ScriptStore.auxFpDirect(script);
                int detect = (ScriptStore.parseState(stateJson) == null && origSha.isEmpty())
                        ? PatchPipeline.detectPatched(script) : 0;
                ScriptStore.Inspect iv = ScriptStore.inspect(curSha, origSha, prevSha, stateJson, auxFp, detect);

                if (iv.code == ScriptStore.C_ORIGINAL || iv.code == ScriptStore.C_BASE_NEW_VERSION) {
                    LOG.log(TAG + " restore noop: already original");
                    commandMessage = "当前已是原版脚本，无需恢复。";
                    return true;
                }
                if (!iv.currentIsPatched) {
                    LOG.log(TAG + " restore refused: current script is not our patch. " + iv.message);
                    commandMessage = iv.message;
                    return false;
                }
                if (!iv.backupValid) {
                    LOG.log(TAG + " restore refused: backup missing/invalid. " + ScriptStore.REPAIR_HINT);
                    commandMessage = "原版备份与账本不一致，已拒绝恢复。" + ScriptStore.REPAIR_HINT;
                    return false;
                }
                tmp = new File(dir, ".script.npk.restore." + System.nanoTime());
                ScriptStore.copyAtomic(orig, tmp);
                if (!iv.origSha.equals(ScriptStore.sha256(tmp))) {
                    LOG.log(TAG + " restore refused: staged backup sha mismatch");
                    commandMessage = "恢复前原版备份校验失败，已取消恢复。";
                    return false;
                }
                ScriptStore.moveReplace(tmp, script);
                String after = ScriptStore.sha256(script);
                if (!iv.origSha.equals(after)) {
                    LOG.log(TAG + " restore failed: script sha after replace mismatch");
                    commandMessage = "恢复后脚本校验不一致，请重试；仍然失败时请在蛋仔客户端修复客户端。";
                    return false;
                }
                ScriptStore.deleteQuiet(ScriptStore.cacheFile(script));
                LOG.log(TAG + " restore ok; back to base=" + shorten(iv.origSha) + " (ledger kept)");
                commandMessage = "已恢复原版脚本。";
                changed = true;
                return true;
            } finally {
                try { lock.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            LOG.log(TAG + " restore err: " + t);
            commandMessage = "恢复原版时出错：" + t;
            return false;
        } finally {
            if (tmp != null) ScriptStore.deleteQuiet(tmp);
        }
    }

    private static String shorten(String sha) {
        return sha != null && sha.length() > 12 ? sha.substring(0, 12) : String.valueOf(sha);
    }

    private static long readSeq(File seqFile) {
        try {
            if (!seqFile.exists()) return 0L;
            return Long.parseLong(PatchGuard.readText(seqFile).trim());
        } catch (Throwable t) {
            return 0L;
        }
    }

    private static void writeSeq(File seqFile, long seq) {
        try {
            PatchGuard.writeText(seqFile, Long.toString(seq));
        } catch (Throwable ignored) {
        }
    }
}

package com.yg.eggy165.xposed;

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
            if (seq > handledSeq && isCommand(cmd)) {
                if (!isFresh(seq)) {
                    LOG.log(TAG + " cold-start skip stale manual cmd=" + cmd + " seq=" + seq);
                    handledSeq = seq;
                    writeSeq(seqFile, seq);
                } else {
                    LOG.log(TAG + " cold-start manual cmd=" + cmd + " limit=" + limit + " seq=" + seq);
                    boolean ok = applyCommand(f, cmd, limit, false);
                    LOG.log(TAG + " cold-start manual cmd done ok=" + ok);
                    handledSeq = seq;
                    writeSeq(seqFile, seq);
                }
            } else {
                LOG.log(TAG + ": no pending manual command; skip patch (manual mode)");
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
                            long s = p.getLong(PatchGuard.KEY_SEQ, 0L);
                            String c = p.getString(PatchGuard.KEY_CMD, "");
                            int lim = p.getInt(PatchGuard.KEY_LIMIT, PatchPipeline.TARGET_FPS);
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
        return PatchGuard.CMD_PATCH.equals(c) || PatchGuard.CMD_RESTORE.equals(c);
    }

    /** seq 是 App 发出的当前时间毫秒；过旧（>5 分钟）或来自异常未来时间都作废。 */
    private static boolean isFresh(long seq) {
        long age = System.currentTimeMillis() - seq;
        return age >= -60000L && age <= ScriptStore.CMD_MAX_AGE_MS;
    }

    /** 执行明确的手动指令；成功且 killAfter=true 时结束游戏进程。 */
    private boolean applyCommand(File f, String cmd, int limit, boolean killAfter) {
        boolean ok = false;
        try {
            if (PatchGuard.CMD_RESTORE.equals(cmd)) {
                ok = applyRestore(f);
            } else if (PatchGuard.CMD_PATCH.equals(cmd)) {
                ok = applyPatch(f, limit);
            }
        } catch (Throwable t) {
            LOG.log(TAG + " manual cmd err: " + t);
        }
        if (killAfter && ok) {
            try {
                Thread.sleep(250L);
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

    // ------------------------------------------------------------------ 载入（两备份 + 账本）

    private boolean applyPatch(File script, int fps) {
        if (!PatchPipeline.isSupportedFps(fps)) {
            LOG.log(TAG + " patch refused: unsupported fps=" + fps);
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
                    return true;
                }
                if (!ScriptStore.canLoadFromInspect(iv.code)) {
                    LOG.log(TAG + " patch refused: " + iv.message);
                    return false;
                }

                boolean sourceIsOrig = (iv.code == ScriptStore.C_PATCHED || iv.code == ScriptStore.C_PATCHED_STALE);
                File source = sourceIsOrig ? orig : script;
                String baseSha = sourceIsOrig ? iv.origSha : iv.curSha;
                boolean needNewOrig = !sourceIsOrig && (!iv.stateValid || iv.code == ScriptStore.C_BASE_NEW_VERSION);
                if (!ScriptStore.isValidSha(baseSha)) {
                    LOG.log(TAG + " patch refused: no valid base sha. " + ScriptStore.REPAIR_HINT);
                    return false;
                }

                stageIn = new File(dir, ".eggy_frame_unlock_stage_in_" + System.nanoTime() + ".npk");
                stageOut = new File(dir, ".eggy_frame_unlock_stage_out_" + System.nanoTime() + ".npk");
                ScriptStore.copyAtomic(source, stageIn);
                if (!sourceIsOrig) {
                    int d = PatchPipeline.detectPatched(stageIn);
                    if (d != 0) {
                        LOG.log(TAG + " patch refused: not a clean original (detect=" + d + "). " + ScriptStore.REPAIR_HINT);
                        return false;
                    }
                }
                if (needNewOrig) {
                    newOrigTmp = new File(dir, ".eggy_frame_unlock_neworig_" + System.nanoTime() + ".npk");
                    ScriptStore.copyAtomic(script, newOrigTmp);
                    if (!baseSha.equals(ScriptStore.sha256(newOrigTmp))) {
                        LOG.log(TAG + " patch refused: new original copy sha mismatch");
                        return false;
                    }
                }

                PatchPipeline.Outcome o = PatchPipeline.apply(stageIn, stageOut, fps);
                if (o == null || !o.ok) {
                    LOG.log(TAG + " patch failed: " + (o == null ? "null" : o.message));
                    return false;
                }
                String newSha = ScriptStore.sha256(stageOut);
                if (!newSha.equalsIgnoreCase(o.sha256)) {
                    LOG.log(TAG + " patch refused: output sha mismatch");
                    return false;
                }

                // 1) 写新脚本（同目录临时文件原子改名）→ 2) 校验
                ScriptStore.moveReplace(stageOut, script);
                String after = ScriptStore.sha256(script);
                if (!newSha.equals(after)) {
                    LOG.log(TAG + " patch failed: script sha after replace mismatch");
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
                return true;
            } finally {
                try { lock.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            LOG.log(TAG + " patch err: " + t);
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
                    return true;
                }
                if (!iv.currentIsPatched) {
                    LOG.log(TAG + " restore refused: current script is not our patch. " + iv.message);
                    return false;
                }
                if (!iv.backupValid) {
                    LOG.log(TAG + " restore refused: backup missing/invalid. " + ScriptStore.REPAIR_HINT);
                    return false;
                }
                tmp = new File(dir, ".script.npk.restore." + System.nanoTime());
                ScriptStore.copyAtomic(orig, tmp);
                if (!iv.origSha.equals(ScriptStore.sha256(tmp))) {
                    LOG.log(TAG + " restore refused: staged backup sha mismatch");
                    return false;
                }
                ScriptStore.moveReplace(tmp, script);
                String after = ScriptStore.sha256(script);
                if (!iv.origSha.equals(after)) {
                    LOG.log(TAG + " restore failed: script sha after replace mismatch");
                    return false;
                }
                ScriptStore.deleteQuiet(ScriptStore.cacheFile(script));
                LOG.log(TAG + " restore ok; back to base=" + shorten(iv.origSha) + " (ledger kept)");
                return true;
            } finally {
                try { lock.close(); } catch (Throwable ignored) {}
            }
        } catch (Throwable t) {
            LOG.log(TAG + " restore err: " + t);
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

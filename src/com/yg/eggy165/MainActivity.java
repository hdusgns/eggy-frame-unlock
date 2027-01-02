package com.yg.eggy165;

import android.animation.ArgbEvaluator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ContentValues;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.content.res.ColorStateList;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.VibrationEffect;
import android.os.Vibrator;
import android.provider.MediaStore;
import android.text.Editable;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.TextWatcher;
import android.text.style.ForegroundColorSpan;
import android.text.style.StyleSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.animation.Interpolator;
import android.view.animation.LinearInterpolator;
import android.view.animation.OvershootInterpolator;
import android.view.animation.PathInterpolator;
import android.view.inputmethod.EditorInfo;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.PopupWindow;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

import com.whale.eggy120.PatchPipeline;
import com.yg.eggy165.backend.LspBridge;
import com.yg.eggy165.backend.PatchFlow;
import com.yg.eggy165.backend.PatchGuard;
import com.yg.eggy165.backend.ScriptStore;
import com.yg.eggy165.backend.ScriptManager;
import com.yg.eggy165.backend.Shell;
import com.yg.eggy165.backend.SponsorReminder;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.WeakHashMap;

import org.json.JSONArray;
import org.json.JSONObject;

import rikka.shizuku.Shizuku;

/**
 * 蛋仔帧率破限 · 原生界面（按 docs/demo/index.html 定稿移植）：
 *  - 单页 + 双 Tab（LSPosed / Shizuku）权限窗口 + 始终可见的共享「帧率」脚本卡
 *  - 帧率自定义下拉（185/165/144/120/90）：M3 Expressive 风格弹性缩放 + 错峰出现 + 选中弹跳 + 勾选弹出 + 值脉冲
 *  - 卡片错峰入场、Tab 交叉滑动（旧窗淡出，新窗带弹簧从侧边划入）、按钮按压反馈、确认弹窗缩放、进度条与流光、结果态
 *  - 真实后端：LSPosed 模式通过 libxposed Remote Preferences 发 cmd+limit 指令；非 LSPosed 走 ScriptManager（su 优先 / Shizuku 回退）
 */
public class MainActivity extends Activity {

    private static final int REQ_SHIZUKU = 1001;
    private static final int REQ_SAVE_QR = 1002;
    private static final String GAME_PKG = "com.netease.party";
    private static final String LSPOSED_PKG = "org.lsposed.manager";
    private static final String SHIZUKU_PKG = "moe.shizuku.privileged.api";
    private static final String REPO_URL = "https://github.com/hdusgns/eggy-frame-unlock";
    private static final String RELEASES_URL = REPO_URL + "/releases/latest";
    private static final String RELEASES_API = "https://api.github.com/repos/hdusgns/eggy-frame-unlock/releases/latest";

    // 色板（浅蓝）
    private static final int C_BG = 0xFFF7FAFF;
    private static final int C_BG2 = 0xFFF2F7FF;
    private static final int C_CARD = 0xFFFFFFFF;
    private static final int C_TONAL = 0xFFEAF2FD;
    private static final int C_BORDER = 0xFFD7E3F2;
    private static final int C_TEXT = 0xFF0F1B2D;
    private static final int C_MUTED = 0xFF56697F;
    private static final int C_FAINT = 0xFF8A9CB3;
    private static final int C_ACCENT = 0xFF2E7CD6;
    private static final int C_ACCENT_FG = 0xFFFFFFFF;
    private static final int C_ACCENT_SOFT = 0xFFDCECFB;
    private static final int C_OK = 0xFF1F7A4D;
    private static final int C_OK_SOFT = 0xFFE3F3EA;
    private static final int C_WARN = 0xFF9A5B00;
    private static final int C_WARN_SOFT = 0xFFFBF0DA;
    private static final int C_DANGER = 0xFFC63C3C;
    private static final int C_DANGER_SOFT = 0xFFFBE8E8;

    private static final int TONE_OK = 1;
    private static final int TONE_WARN = 2;
    private static final int TONE_ACCENT = 3;
    private static final int TONE_DANGER = 4;

    private static final int[] FPS_OPTIONS = {185, 165, 144, 120, 90};

    // 首次启动免责声明
    private static final String NOTICE_PREF = "eggy165_prefs";
    private static final String NOTICE_KEY = "notice_ack_v1";
    private static final String NOTICE_PHRASE = "我已知风险并阅读声明";
    private static final String UI_PREF = "eggy165_ui";
    private static final String KEY_CHANGELOG_VC = "changelog_seen_vc";
    /** 当前版本内置更新日志：升级后首次打开离线也能看到。 */
    private static final String CHANGELOG_V1_8 =
            "• Shizuku 优先：两个权限都可用时默认进入 Shizuku 页，载入/恢复也优先走 Shizuku；Shizuku 不可用时才回退 LSPosed。\n"
                    + "• 载入完成后不再自动打开蛋仔：回到 App 显示完成进度，并弹出 10 秒「载入完成，是否启动蛋仔？」确认框；点「启动蛋仔」才打开，「暂不启动」或超时都不打开；恢复原版后也不自动打开蛋仔。\n"
                    + "• 倒计时放在「暂不启动（N）」按钮上：倒计时结束的结果是不启动；「启动蛋仔」为固定文字按钮。\n"
                    + "• 确认弹窗重做：彩色状态胶囊逐条错峰动画；新增「当前由 Shizuku / LSPosed 进行载入（恢复）」通道说明；提示按通道区分：Shizuku 运行中「操作前会自动终止蛋仔派对。」、LSPosed 未运行「请手动打开蛋仔派对。」\n"
                    + "• LSPosed 载入完成后自动回到 App：模块在结束蛋仔进程前把 App 拉回前台，从桌面打开蛋仔也能看到完成进度与启动确认框。\n"
                    + "• 修复已是目标帧率时 Shizuku 载入仍会先结束蛋仔的问题（无改动不再结束蛋仔）。\n"
                    + "• 适配 Android 17 环境：官方 Shizuku 13.6.0 的授权列表异常，可按 README 使用支持 Android 17 的 Shizuku 分支。";
    private static final String CHANGELOG_V1_9 =
            "• 新增更新日志弹窗：默认收起 3 行，点「展开更新日志」后可上下滑动查看完整内容，再点「收起更新日志」收起。\n"
                    + "• 更新后首次打开自动显示当前版本的更新日志（每个版本只展示一次；全新安装不弹）。\n"
                    + CHANGELOG_V1_8;
    private static final String CHANGELOG_V1_10 =
            "• 权限页明确区分未安装与未启用/未运行：未安装 LSPosed 显示「未安装 LSPosed」；未安装 Shizuku 显示「未安装 Shizuku」，已安装但 Shizuku 服务没运行显示「Shizuku 未运行」，已运行但未授权显示「未授权」。\n"
                    + CHANGELOG_V1_9;
    private static final String CHANGELOG_V1_12 =
            "v1.12\n"
                    + "【新增】\n"
                    + "• 新增悬浮底栏与「关于」页：可查看版本信息、GitHub 仓库、检查更新、微信赞赏码与支持状态；长按赞赏码可保存到相册，再用微信扫一扫→相册选择；底栏当前页胶囊可左右拖拽切换页面，页面切换带滑动淡入淡出动画。\n"
                    + "• 新增自愿赞助提醒：第 3 次成功载入帧率后弹出；更新后确认更新日志会再弹一次；暂不支持后 7 天再次提醒，标记已赞助后不再提醒。\n"
                    + "【修复】\n"
                    + "• 修复第 3 次成功载入帧率后赞助提醒被「载入完成，是否启动蛋仔？」弹窗覆盖的问题；现在会等该弹窗关闭后再弹出提醒。\n"
                    + "• 修复悬浮底栏遮挡首次启动免责声明弹窗与其它弹窗底部的问题。\n"
                    + "• 修复首页与关于切换时空白闪一下、底栏高亮与当前页面不一致的问题。\n\n"
                    + "v1.11\n"
                    + "【优化】\n"
                    + "• 更新日志弹窗改为分类展示（新增 / 修复 / 优化），只展示最近三个版本的更新内容。\n\n"
                    + "v1.10\n"
                    + "【新增】\n"
                    + "• 权限页明确区分未安装与未启用/未运行：未安装 LSPosed 显示「未安装 LSPosed」；已安装但模块没生效显示「模块未启用」；已生效但没加作用域显示「未授权作用域」。\n"
                    + "• 未安装 Shizuku 显示「未安装 Shizuku」；已安装但服务没运行显示「Shizuku 未运行」；服务在跑但没授权显示「未授权」。\n"
                    + "• 点「授权 Shizuku」时按情况提示「未安装 Shizuku，请先安装并启动 Shizuku（或使用 Sui）」或「请先启动 Shizuku（或 Sui）」。";
    /** 更新日志弹窗：只展示最近三个版本，按 新增/修复/优化 分类。 */
    private static final String CHANGELOG_V1_11 =
            "v1.11\n"
                    + "【优化】\n"
                    + "• 更新日志弹窗改为分类展示（新增 / 修复 / 优化），只展示最近三个版本的更新内容。\n\n"
                    + "v1.10\n"
                    + "【新增】\n"
                    + "• 权限页明确区分未安装与未启用/未运行：未安装 LSPosed 显示「未安装 LSPosed」；已安装但模块没生效显示「模块未启用」；已生效但没加作用域显示「未授权作用域」。\n"
                    + "• 未安装 Shizuku 显示「未安装 Shizuku」；已安装但服务没运行显示「Shizuku 未运行」；服务在跑但没授权显示「未授权」。\n"
                    + "• 点「授权 Shizuku」时按情况提示「未安装 Shizuku，请先安装并启动 Shizuku（或使用 Sui）」或「请先启动 Shizuku（或 Sui）」。\n\n"
                    + "v1.9\n"
                    + "【新增】\n"
                    + "• 新增更新日志弹窗：默认收起 3 行，点「展开更新日志」后固定高度可上下滑动查看完整内容，再点「收起更新日志」收起。\n"
                    + "• 更新后首次打开自动显示当前版本的更新日志（每个版本只展示一次，全新安装不弹）。";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Interpolator EMPH = new PathInterpolator(0.2f, 0.9f, 0.25f, 1f);
    private final Interpolator SPRING = new PathInterpolator(0.18f, 1.28f, 0.32f, 1f);
    private final Interpolator SPRING_SOFT = new OvershootInterpolator(0.9f);

    // ---------------------------------------------------------------- 状态

    private int selectedFps = PatchPipeline.TARGET_FPS;
    private boolean scriptBusy = false;
    private String busyAction = null; // "load" / "restore"
    private int scriptPercent = 0;
    private String progressLabel = "准备…";
    private boolean progressBusyStep = false;
    private int progressTone = TONE_ACCENT;
    private int progressToken = 0;
    private int scriptInspectToken = 0;

    private ScriptManager.State lastState;
    private boolean lspFallback = false;
    private LspBridge.ActualState lspActual;
    private boolean lspPreparing = false;
    private long loadRequestedAt = 0L;
    private boolean awaitingLoadResult = false;
    private boolean loadCompletionPending = false;
    private boolean loadCompletionAnimating = false;
    /** 载入完成流程（进度动画 → 「是否启动蛋仔」确认框）进行中：期间不弹赞助提醒，等弹窗关闭后再弹。 */
    private boolean loadCompletionFlowActive = false;
    private long lastHandledResultAt = 0L;
    private String loadResultMsg = "";
    private int loadResultFps = 0;
    private boolean restartPromptActive = false;
    private int restartCountdown = 0;
    private boolean activityResumed = false;

    private boolean shiAuthorized = false;
    private boolean shiRequesting = false;
    private boolean lspRequesting = false;

    private int currentTab = 0; // 0 LSPosed, 1 Shizuku
    private int tabToken = 0;
    private boolean userPickedTab = false;
    private final WeakHashMap<TextView, Boolean> scriptBtnEnabledStyle = new WeakHashMap<TextView, Boolean>();
    private final WeakHashMap<TextView, ValueAnimator> scriptBtnAnimators = new WeakHashMap<TextView, ValueAnimator>();
    private Vibrator vibrator;
    private long lastHapticAt = 0L;

    // ---------------------------------------------------------------- Views

    private FrameLayout root;
    private LinearLayout content;
    private LinearLayout headerView, tabbar;
    private FrameLayout permGrid;
    private LinearLayout panelLsp, panelShi;
    private LinearLayout scriptCard;
    // 首页 / 关于 页面与悬浮底栏
    private ScrollView rootScroll;
    private LinearLayout pageHome, pageAbout;
    private FrameLayout pageHost;
    /** 当前显示的页面（单一事实来源，不依赖 View 可见性，避免动画/快速切换时底栏状态错乱）。 */
    private boolean showingAbout = false;
    private FrameLayout bottomNav;
    private LinearLayout navHome, navAbout;
    private View navIndicator;
    private int navTabW = 0, navGap = 0;
    private int navDragTarget = 0;
    private boolean navDragging = false;
    private float navDownX = 0f, navDownY = 0f, navStartTrans = 0f;
    private int pageAnimToken = 0;
    private TextView navHomeLabel, navAboutLabel;
    private IconView navHomeIcon, navAboutIcon;
    private TextView aboutSponsorHint, aboutSponsorBtn, aboutSponsorDone;

    // LSP
    private FrameLayout lspIconBox;
    private IconView lspIcon;
    private TextView lspText, lspSub, lspBtn;
    // Shizuku
    private FrameLayout shiIconBox;
    private IconView shiIcon;
    private TextView shiText, shiSub, shiBtn, shiAuthVal;

    // 脚本卡
    private TextView smStatus, smDetail, smHeadState;
    private LinearLayout smProgress;
    private FrameLayout smTrack;
    private View smFill, smShimmer;
    private TextView smLabel, smNum;
    private TextView smLoadBtn, smRestoreBtn;

    // 帧率下拉
    private FrameLayout fpsField;
    private LinearLayout fpsTrigger, fpsTriggerValueRow;
    private TextView fpsValueNum, fpsValueUnit;
    private FrameLayout fpsChevBox;
    private ChevronView fpsChevron;
    private PopupWindow fpsPopup;
    private LinearLayout fpsMenu;
    private ScrollView fpsScroll;
    private final List<FpsOption> fpsOpts = new ArrayList<FpsOption>();
    private boolean dropdownOpen = false;
    private boolean triggerUiOpen = false;
    private boolean closingByCode = false;

    // 弹层
    private TextView toastView;
    private Runnable hideToastRunnable;
    private FrameLayout modalOverlay;
    private long modalOpenedAt;
    private LinearLayout modalCard;
    private TextView modalTitle, modalBody, modalCancel, modalOk;
    private LinearLayout modalStatusList;
    private int statusRowsToken = 0;
    private LinearLayout modalChangelogBox;
    private ScrollView modalChangelogScroll;
    private TextView modalChangelogIntro, modalChangelogText, modalChangelogToggle;
    private boolean modalChangelogExpanded = false;
    private Runnable pendingAction;
    private int modalGen = 0;
    private LinearLayout modalActions, modalReminderBox;
    private final Runnable maybeShowSponsorRunnable = new Runnable() {
        @Override
        public void run() {
            maybeShowSponsorReminder();
        }
    };

    // 应用内检查更新 / 下载安装
    private boolean updateChecking = false;
    private long pendingDownloadId = -1;
    private String pendingApkName;
    private File pendingInstallApk;
    private BroadcastReceiver downloadReceiver;
    private boolean downloadReceiverRegistered = false;
    private LinearLayout dlBox;
    private DownloadProgressView dlProgress;
    private TextView dlPercent, dlStats;
    private boolean dlModalMode = false;
    private boolean dlQueryInFlight = false;
    private int dlLastPct = -1;
    private String dlTag = "";

    // 首次启动免责声明
    private FrameLayout noticeOverlay;
    private ScrollView noticeScroll;
    private LinearLayout noticeCard;
    private EditText noticeInput;
    private NoticeBoxesView noticeBoxes;
    private FrameLayout noticeInputBox;
    private int noticeLastLen = -1;
    private boolean noticeWasReady = false;
    private boolean noticeTrimming = false;
    private final Runnable noticeReadyCheck = new Runnable() {
        @Override
        public void run() {
            if (!noticeTrimming) updateNoticeReady();
        }
    };
    private TextView noticeBtn, noticeHint;
    private boolean noticeAcked = false;

    private final WeakHashMap<TextView, Integer> swapTokens = new WeakHashMap<TextView, Integer>();

    private final Shizuku.OnRequestPermissionResultListener permListener =
            new Shizuku.OnRequestPermissionResultListener() {
                @Override
                public void onRequestPermissionResult(final int requestCode, final int grantResult) {
                    if (requestCode != REQ_SHIZUKU) return;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            shiRequesting = false;
                            refreshShizuku();
                            updateShiUi();
                            autoPickDefaultTab();
                            setScriptButtonsEnabled(!scriptBusy);
                            refreshScriptState();
                            toast(grantResult == PackageManager.PERMISSION_GRANTED ? "Shizuku 已授权" : "授权被拒绝");
                        }
                    });
                }
            };

    /** Shizuku 的 binder 由 ShizukuProvider 异步交付：就绪后重新判定默认 Tab（Shizuku 优先）。 */
    private final Shizuku.OnBinderReceivedListener shiBinderReceivedListener =
            new Shizuku.OnBinderReceivedListener() {
                @Override
                public void onBinderReceived() {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            refreshShizuku();
                            updateShiUi();
                            autoPickDefaultTab();
                            setScriptButtonsEnabled(!scriptBusy);
                            refreshScriptState();
                        }
                    });
                }
            };

    private final Shizuku.OnBinderDeadListener shiBinderDeadListener =
            new Shizuku.OnBinderDeadListener() {
                @Override
                public void onBinderDead() {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            refreshShizuku();
                            updateShiUi();
                            autoPickDefaultTab();
                            setScriptButtonsEnabled(!scriptBusy);
                        }
                    });
                }
            };

    private final class FpsOption {
        int fps;
        LinearLayout row;
        TextView name;
        TextView unit;
        FrameLayout check;
        IconView checkIcon;

        FpsOption(int fps) {
            this.fps = fps;
        }
    }

    // ================================================================ 生命周期

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        SponsorReminder.ensureMigrated(this, System.currentTimeMillis());
        vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
        Window w = getWindow();
        w.setStatusBarColor(C_BG2);
        w.setNavigationBarColor(C_BG);
        w.getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR | View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR);
        buildUi();
        registerDownloadReceiver();
        loadNoticeAck();
        try {
            Shizuku.addRequestPermissionResultListener(permListener);
            Shizuku.addBinderReceivedListenerSticky(shiBinderReceivedListener);
            Shizuku.addBinderDeadListener(shiBinderDeadListener);
        } catch (Throwable ignored) {
        }
        LspBridge.setListener(new LspBridge.Listener() {
            @Override
            public void onLspStateChanged() {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        updateLspUi();
                        autoPickDefaultTab();
                        setScriptButtonsEnabled(!scriptBusy);
                        refreshScriptState();
                    }
                });
            }
        });
        com.yg.eggy165.backend.ScriptStateReceiver.setListener(
                new com.yg.eggy165.backend.ScriptStateReceiver.Listener() {
                    @Override
                    public void onScriptStateReceived() {
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (!scriptBusy) refreshScriptState();
                                handleLspCommandResult();
                            }
                        });
                    }
                });
        refreshShizuku();
        updateLspUi();
        updateShiUi();
        setTab(defaultTabIndex(), true);
        setScriptButtonsEnabled(!scriptBusy);
        syncFpsSelectionUi(false, -1);
        showScriptStatus("检查中…", "正在读取脚本状态", C_MUTED, false);
        animateEntrance();
        refreshScriptState();
        if (!noticeAcked) showNotice();
        if (noticeAcked) {
            if (!maybeShowUpdateChangelogOnLaunch()) checkUpdate(true);
        }
    }

    @Override
    protected void onResume() {
        super.onResume();
        activityResumed = true;
        refreshShizuku();
        updateLspUi();
        updateShiUi();
        autoPickDefaultTab();
        setScriptButtonsEnabled(!scriptBusy);
        if (pendingInstallApk != null && canInstallPackages()) {
            File waiting = pendingInstallApk;
            pendingInstallApk = null;
            launchInstaller(waiting);
        }
        if (!scriptBusy) refreshScriptState();
        handleLspCommandResult();
        if (loadCompletionPending && activityResumed) showLoadCompletionProgress();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    LspBridge.refresh();
                } catch (Throwable ignored) {
                }
            }
        }, "eggy165-lsp-refresh").start();
        ui.postDelayed(maybeShowSponsorRunnable, 400L);
    }

    @Override
    protected void onPause() {
        activityResumed = false;
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(permListener);
            Shizuku.removeBinderReceivedListener(shiBinderReceivedListener);
            Shizuku.removeBinderDeadListener(shiBinderDeadListener);
        } catch (Throwable ignored) {
        }
        LspBridge.setListener(null);
        com.yg.eggy165.backend.ScriptStateReceiver.setListener(null);
        unregisterDownloadReceiver();
        if (fpsPopup != null) {
            try { fpsPopup.dismiss(); } catch (Throwable ignored) {}
        }
        ui.removeCallbacksAndMessages(null);
        super.onDestroy();
    }

    @Override
    public void onBackPressed() {
        if (noticeOverlay != null && noticeOverlay.getVisibility() == View.VISIBLE) {
            // 未确认风险提示前不允许跳过
            return;
        }
        if (modalOverlay != null && modalOverlay.getVisibility() == View.VISIBLE) {
            closeModal();
            return;
        }
        if (showingAbout) {
            setPage(false);
            return;
        }
        if (dropdownOpen) {
            closeFpsMenu(true);
            return;
        }
        super.onBackPressed();
    }

    // ================================================================ 尺寸 / 样式工具

    private int dp(int v) {
        return (int) (v * getResources().getDisplayMetrics().density + 0.5f);
    }

    private float dpF(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    private GradientDrawable bg(int color, float radiusDp, int strokeColor) {
        return bg(color, radiusDp, strokeColor, strokeColor == 0 ? 0f : 1f);
    }

    private GradientDrawable bg(int color, float radiusDp, int strokeColor, float strokeDp) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dpF(radiusDp));
        if (strokeColor != 0 && strokeDp > 0) g.setStroke(Math.max(1, (int) dpF(strokeDp)), strokeColor);
        return g;
    }

    private int toneColor(int tone) {
        if (tone == TONE_OK) return C_OK;
        if (tone == TONE_WARN) return C_WARN;
        if (tone == TONE_DANGER) return C_DANGER;
        if (tone == TONE_ACCENT) return C_ACCENT;
        return C_MUTED;
    }

    private int toneSoft(int tone) {
        if (tone == TONE_OK) return C_OK_SOFT;
        if (tone == TONE_WARN) return C_WARN_SOFT;
        if (tone == TONE_DANGER) return C_DANGER_SOFT;
        if (tone == TONE_ACCENT) return C_ACCENT_SOFT;
        return C_TONAL;
    }

    private TextView tv(String text, float sizeSp, boolean bold, int color) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(TypedValue.COMPLEX_UNIT_SP, sizeSp);
        t.setTextColor(color);
        t.setTypeface(bold ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
        t.setIncludeFontPadding(false);
        return t;
    }

    private LinearLayout.LayoutParams lp(int w, int h) {
        return new LinearLayout.LayoutParams(w, h);
    }

    private LinearLayout.LayoutParams lpm(int w, int h, int l, int t, int r, int b) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(w, h);
        p.setMargins(dp(l), dp(t), dp(r), dp(b));
        return p;
    }

    private LinearLayout card(int padDp, float radiusDp, float elevationDp) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(bg(C_CARD, radiusDp, C_BORDER));
        if (elevationDp > 0) c.setElevation(dpF(elevationDp));
        c.setPadding(dp(padDp), dp(padDp), dp(padDp), dp(padDp));
        return c;
    }

    private LinearLayout miniCard(String label, TextView value) {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(bg(C_CARD, 16, C_BORDER));
        c.setPadding(dp(14), dp(12), dp(14), dp(12));
        TextView l = tv(label, 11.5f, false, C_MUTED);
        c.addView(l);
        c.addView(value, lpm(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 3, 0, 0));
        return c;
    }

    /** 按钮基础：圆角、粗体居中、可点击、按压缩放反馈 */
    private TextView mkButton(String text, boolean accent) {
        TextView b = tv(text, 15f, true, accent ? C_ACCENT_FG : C_ACCENT);
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        b.setFocusable(true);
        b.setBackground(bg(accent ? C_ACCENT : C_TONAL, 14, accent ? 0 : C_BORDER));
        b.setLayoutParams(new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));
        if (accent) b.setElevation(dpF(3));
        b.setPadding(dp(8), 0, dp(8), 0);
        attachPress(b, accent ? 0.975f : 0.98f, accent);
        return b;
    }

    private void attachPress(final View v, final float scale, final boolean dim) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        buzz(6);
                        view.animate().cancel();
                        view.animate().scaleX(scale).scaleY(scale).setDuration(110).setInterpolator(EMPH).start();
                        if (dim) view.animate().alpha(0.92f).setDuration(110).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f).setDuration(180).setInterpolator(SPRING).start();
                        if (dim) view.animate().alpha(view.isEnabled() ? 1f : 0.55f).setDuration(150).start();
                        break;
                    default:
                        break;
                }
                return false;
            }
        });
    }

    private void setBigIcon(FrameLayout box, IconView icon, String name, int tone) {
        box.setBackground(bg(toneSoft(tone), 14, 0));
        icon.setIcon(name, toneColor(tone));
    }

    private void swapText(final TextView view, final String text) {
        if (view == null) return;
        final String target = text == null ? "" : text;
        CharSequence cur = view.getText();
        if (cur != null && target.contentEquals(cur)) return;
        Integer prev = swapTokens.get(view);
        final int tok = (prev == null ? 0 : prev) + 1;
        swapTokens.put(view, tok);
        view.animate().cancel();
        view.animate().alpha(0f).setDuration(110).setInterpolator(EMPH).withEndAction(new Runnable() {
            @Override
            public void run() {
                Integer curTok = swapTokens.get(view);
                if (curTok == null || curTok != tok) return;
                view.setText(target);
                view.animate().alpha(1f).setDuration(150).setInterpolator(EMPH).start();
            }
        }).start();
    }

    // ================================================================ 振动反馈

    /** 全局统一的轻震反馈（按钮/触摸 6ms，滚动 3ms，45ms 节流避免连点叠震） */
    private void buzz(int ms) {
        try {
            if (vibrator == null) vibrator = (Vibrator) getSystemService(Context.VIBRATOR_SERVICE);
            if (vibrator == null || !vibrator.hasVibrator()) return;
            long now = android.os.SystemClock.uptimeMillis();
            if (now - lastHapticAt < 45) return;
            lastHapticAt = now;
            if (Build.VERSION.SDK_INT >= 26) {
                vibrator.vibrate(VibrationEffect.createOneShot(ms, VibrationEffect.DEFAULT_AMPLITUDE));
            } else {
                vibrator.vibrate(ms);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 任何落在本界面上的按下（按钮、输入框、遮罩、开始滑动）都给一次轻震；弹窗选项另有 attachPress 的 buzz */
    @Override
    public boolean dispatchTouchEvent(MotionEvent ev) {
        if (ev != null && ev.getActionMasked() == MotionEvent.ACTION_DOWN) buzz(6);
        return super.dispatchTouchEvent(ev);
    }

    /** 页面或下拉列表滑动时，每滚过约 12dp 轻震一下（节流 45ms） */
    private void attachScrollHaptics(ScrollView sv) {
        sv.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int scrollX, int scrollY, int oldScrollX, int oldScrollY) {
                if (Math.abs(scrollY - oldScrollY) >= dp(12)) buzz(3);
            }
        });
    }

    // ================================================================ 界面搭建

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);
        setContentView(root);

        rootScroll = new ScrollView(this);
        rootScroll.setFillViewport(true);
        rootScroll.setVerticalScrollBarEnabled(false);
        attachScrollHaptics(rootScroll);
        root.addView(rootScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(18), dp(22), dp(96));
        rootScroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        pageHome = new LinearLayout(this);
        pageHome.setOrientation(LinearLayout.VERTICAL);
        pageHome.addView(buildHeader());
        pageHome.addView(buildTabbar());
        permGrid = buildPermGrid();
        pageHome.addView(permGrid, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));
        scriptCard = buildScriptCard();
        pageHome.addView(scriptCard, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));

        pageAbout = buildAboutPage();
        pageAbout.setVisibility(View.GONE);

        // 两页叠放在同一个 FrameLayout 里切换（不能直接放进纵向 LinearLayout，否则交叉动画时两页同时可见会把新页挤到下方，出现空白闪一下）。
        pageHost = new FrameLayout(this);
        pageHost.addView(pageHome, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        pageHost.addView(pageAbout, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        content.addView(pageHost, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        buildBottomNav();
        buildModal();
        buildToast();
        buildNotice();
    }

    // ================================================================ 关于页 / 悬浮底栏

    private LinearLayout buildNavTab(String label, final String iconName, final TextView[] labelOut, final IconView[] iconOut) {
        LinearLayout tab = new LinearLayout(this);
        tab.setOrientation(LinearLayout.HORIZONTAL);
        tab.setGravity(Gravity.CENTER);
        tab.setContentDescription(label);
        IconView icon = new IconView(this);
        icon.setIcon(iconName, C_MUTED);
        tab.addView(icon, new LinearLayout.LayoutParams(dp(19), dp(19)));
        TextView tvLabel = tv(label, 13f, true, C_MUTED);
        tab.addView(tvLabel, lpm(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 6, 0, 0, 0));
        labelOut[0] = tvLabel;
        iconOut[0] = icon;
        return tab;
    }

    private void buildBottomNav() {
        bottomNav = new FrameLayout(this);
        bottomNav.setBackground(bg(C_CARD, 999, C_BORDER));
        bottomNav.setElevation(dpF(10));

        // 当前页胶囊：放在两个标签下面，随拖动跟手左右移动。
        navIndicator = new View(this);
        navIndicator.setBackground(bg(C_ACCENT, 999, 0));
        FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(dp(100), dp(44));
        ilp.leftMargin = dp(5);
        ilp.topMargin = dp(5);
        bottomNav.addView(navIndicator, ilp);

        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setPadding(dp(5), dp(5), dp(5), dp(5));
        final TextView[] hl = new TextView[1], al = new TextView[1];
        final IconView[] hi = new IconView[1], ai = new IconView[1];
        navHome = buildNavTab("首页", "home", hl, hi);
        navAbout = buildNavTab("关于", "info", al, ai);
        navHomeLabel = hl[0]; navHomeIcon = hi[0];
        navAboutLabel = al[0]; navAboutIcon = ai[0];
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp1.rightMargin = dp(2);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp2.leftMargin = dp(2);
        row.addView(navHome, lp1);
        row.addView(navAbout, lp2);
        bottomNav.addView(row, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        bottomNav.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int or, int ob) {
                if (r - l != or - ol || b - t != ob - ot) layoutNavIndicator();
            }
        });
        bottomNav.setOnTouchListener(new View.OnTouchListener() {
            private final int slop = android.view.ViewConfiguration.get(MainActivity.this).getScaledTouchSlop();
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        navDownX = e.getX();
                        navDownY = e.getY();
                        navStartTrans = navIndicator.getTranslationX();
                        navDragging = false;
                        navDragTarget = showingAbout ? 1 : 0;
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        if (navTabW <= 0) return true;
                        float dx = e.getX() - navDownX;
                        float dy = e.getY() - navDownY;
                        if (!navDragging && Math.abs(dx) > slop && Math.abs(dx) > Math.abs(dy)) {
                            navDragging = true;
                        }
                        if (navDragging) {
                            float max = navTabW + navGap;
                            float nx = Math.max(0f, Math.min(max, navStartTrans + dx));
                            navIndicator.setTranslationX(nx);
                            int target = (nx + navTabW / 2f) >= bottomNav.getWidth() / 2f ? 1 : 0;
                            if (target != navDragTarget) {
                                navDragTarget = target;
                                applyNavColors(target == 1);
                                buzz(3);
                            }
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        boolean cur = showingAbout;
                        int target;
                        if (e.getActionMasked() == MotionEvent.ACTION_CANCEL) {
                            target = cur ? 1 : 0;
                        } else if (navDragging) {
                            target = navDragTarget;
                        } else {
                            target = e.getX() >= bottomNav.getWidth() / 2f ? 1 : 0;
                        }
                        navDragging = false;
                        if (target != (cur ? 1 : 0)) {
                            setPage(target == 1);
                        } else {
                            applyNavSelection(true);
                        }
                        return true;
                    }
                    default:
                        return true;
                }
            }
        });
        FrameLayout.LayoutParams flp = new FrameLayout.LayoutParams(dp(230), dp(54),
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        flp.bottomMargin = dp(16);
        root.addView(bottomNav, flp);
        bottomNav.post(new Runnable() {
            @Override
            public void run() {
                layoutNavIndicator();
            }
        });
        applyNavColors(false);
    }

    private void layoutNavIndicator() {
        if (bottomNav == null || navIndicator == null || navTabW > 0) return;
        int w = bottomNav.getWidth();
        int h = bottomNav.getHeight();
        if (w <= 0 || h <= 0) return;
        int pad = dp(5);
        int gap = dp(4);
        int tabW = (w - pad * 2 - gap) / 2;
        navTabW = tabW;
        navGap = gap;
        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) navIndicator.getLayoutParams();
        lp.width = tabW;
        lp.height = h - pad * 2;
        lp.leftMargin = pad;
        lp.topMargin = pad;
        navIndicator.setLayoutParams(lp);
        boolean about = showingAbout;
        navIndicator.animate().cancel();
        navIndicator.setTranslationX(about ? (tabW + gap) : 0f);
    }

    private void applyNavColors(boolean about) {
        if (navHomeLabel == null || navAboutLabel == null) return;
        navHomeLabel.setTextColor(about ? C_MUTED : C_ACCENT_FG);
        navAboutLabel.setTextColor(about ? C_ACCENT_FG : C_MUTED);
        navHomeIcon.setIcon("home", about ? C_MUTED : C_ACCENT_FG);
        navAboutIcon.setIcon("info", about ? C_ACCENT_FG : C_MUTED);
    }

    private void applyNavSelection() {
        applyNavSelection(true);
    }

    private void applyNavSelection(boolean animateIndicator) {
        if (pageAbout == null) return;
        boolean about = showingAbout;
        applyNavColors(about);
        if (navIndicator != null && navTabW > 0) {
            float target = about ? (navTabW + navGap) : 0f;
            navIndicator.animate().cancel();
            if (animateIndicator) {
                navIndicator.animate().translationX(target).setDuration(240).setInterpolator(SPRING).start();
            } else {
                navIndicator.setTranslationX(target);
            }
        }
    }

    /** 切换 首页 / 关于：旧页立即隐藏、新页滑入淡入（两页叠在 pageHost 里，不产生空白/布局跳动）；底栏状态由 showingAbout 唯一决定。 */
    private void setPage(final boolean about) {
        if (pageAbout == null) return;
        if (showingAbout == about) {
            applyNavSelection(true);
            return;
        }
        showingAbout = about;
        final int token = ++pageAnimToken;
        pageHome.animate().cancel();
        pageAbout.animate().cancel();
        final View in = about ? pageAbout : pageHome;
        final View out = about ? pageHome : pageAbout;
        out.setVisibility(View.GONE);
        out.setAlpha(1f);
        out.setTranslationX(0f);
        final float dir = about ? 1f : -1f;
        in.setVisibility(View.VISIBLE);
        in.setAlpha(0f);
        in.setTranslationX(dir * dpF(26));
        in.animate().alpha(1f).translationX(0f).setDuration(260).setInterpolator(EMPH)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (token != pageAnimToken) return;
                        in.setAlpha(1f);
                        in.setTranslationX(0f);
                    }
                }).start();
        if (dropdownOpen) closeFpsMenu(true);
        applyNavSelection(true);
        rootScroll.scrollTo(0, 0);
        if (about) refreshAboutSponsorUi();
    }

    private TextView aboutLinkButton(String text, final Runnable onClick) {
        TextView b = tv(text, 13.5f, true, C_ACCENT);
        b.setGravity(Gravity.CENTER);
        b.setClickable(true);
        b.setFocusable(true);
        b.setBackground(bg(C_TONAL, 13, C_BORDER));
        attachPress(b, 0.98f, false);
        b.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { onClick.run(); }
        });
        return b;
    }

    private LinearLayout buildAboutPage() {
        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        ImageView headIcon = new ImageView(this);
        int resId = getResources().getIdentifier("ic_launcher", "mipmap", getPackageName());
        if (resId != 0) headIcon.setImageResource(resId);
        headIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        headIcon.setBackground(bg(C_TONAL, 11, 0));
        headIcon.setClipToOutline(true);
        head.addView(headIcon, new LinearLayout.LayoutParams(dp(36), dp(36)));
        LinearLayout headCol = new LinearLayout(this);
        headCol.setOrientation(LinearLayout.VERTICAL);
        headCol.addView(tv("关于", 11f, true, C_MUTED));
        headCol.addView(tv("蛋仔帧率破限", 17f, true, C_TEXT), lpm(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 2, 0, 0));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        hlp.leftMargin = dp(11);
        head.addView(headCol, hlp);
        page.addView(head);

        // 应用信息 + 链接卡片
        LinearLayout info = card(16, 20, 0.6f);
        page.addView(info, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        ImageView appIcon = new ImageView(this);
        if (resId != 0) appIcon.setImageResource(resId);
        appIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        appIcon.setBackground(bg(C_TONAL, 14, 0));
        appIcon.setClipToOutline(true);
        row.addView(appIcon, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.addView(tv("蛋仔帧率破限", 16f, true, C_TEXT));
        col.addView(tv("版本 v" + localVersionName() + " · Eggy Frame Unlock", 12f, false, C_MUTED),
                lpm(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 3, 0, 0));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.leftMargin = dp(12);
        row.addView(col, clp);
        info.addView(row);
        info.addView(aboutLinkButton("GitHub 仓库", new Runnable() {
            @Override public void run() { openUrl(REPO_URL); }
        }), lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 0, 14, 0, 0));
        info.addView(aboutLinkButton("检查更新", new Runnable() {
            @Override public void run() { checkUpdate(); }
        }), lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 0, 8, 0, 0));

        // 支持作者卡片
        LinearLayout support = card(16, 20, 0.6f);
        page.addView(support, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        TextView sTitle = tv("支持作者", 15f, true, C_TEXT);
        sTitle.setGravity(Gravity.CENTER);
        support.addView(sTitle, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView sSub = tv("如果它帮到了你，欢迎请作者喝杯饮料。", 12f, false, C_MUTED);
        sSub.setGravity(Gravity.CENTER);
        support.addView(sSub, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 5, 0, 0));
        FrameLayout qrWrap = new FrameLayout(this);
        ImageView qr = new ImageView(this);
        int qrRes = getResources().getIdentifier("sponsor_qr", "drawable", getPackageName());
        if (qrRes != 0) qr.setImageResource(qrRes);
        qr.setScaleType(ImageView.ScaleType.FIT_CENTER);
        qr.setBackground(bg(0xFFFFFFFF, 14, C_BORDER));
        qr.setPadding(dp(5), dp(5), dp(5), dp(5));
        qr.setClipToOutline(true);
        qr.setContentDescription("微信赞赏码，长按保存到相册");
        qr.setOnLongClickListener(new View.OnLongClickListener() {
            @Override public boolean onLongClick(View v) {
                saveSponsorQrToGallery();
                return true;
            }
        });
        qrWrap.addView(qr, new FrameLayout.LayoutParams(dp(190), dp(190), Gravity.CENTER));
        support.addView(qrWrap, lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(190), 0, 14, 0, 10));
        TextView qrTip = tv("长按保存", 11f, false, C_MUTED);
        qrTip.setGravity(Gravity.CENTER);
        support.addView(qrTip, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 8));
        aboutSponsorHint = tv("完成赞赏后，点下方按钮记录支持。", 11.5f, false, C_MUTED);
        aboutSponsorHint.setGravity(Gravity.CENTER);
        support.addView(aboutSponsorHint, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        aboutSponsorBtn = mkButton("我已赞助", true);
        aboutSponsorBtn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f);
        aboutSponsorBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                SponsorReminder.markSponsored(MainActivity.this);
                refreshAboutSponsorUi();
                toast("已记录支持，感谢支持 💗");
            }
        });
        support.addView(aboutSponsorBtn, lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 0, 10, 0, 0));
        aboutSponsorDone = tv("已支持开发者 💗", 14f, true, C_OK);
        aboutSponsorDone.setGravity(Gravity.CENTER);
        aboutSponsorDone.setVisibility(View.GONE);
        support.addView(aboutSponsorDone, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 2));
        refreshAboutSponsorUi();
        return page;
    }

    private void refreshAboutSponsorUi() {
        if (aboutSponsorHint == null) return;
        boolean ok = SponsorReminder.isSponsored(this);
        aboutSponsorHint.setVisibility(ok ? View.GONE : View.VISIBLE);
        aboutSponsorBtn.setVisibility(ok ? View.GONE : View.VISIBLE);
        aboutSponsorDone.setVisibility(ok ? View.VISIBLE : View.GONE);
    }

    /** 把赞赏码 PNG 存到系统相册（Pictures/EggyFrameUnlock），之后可在微信「扫一扫 → 相册」里选择。 */
    private void saveSponsorQrToGallery() {
        try {
            int resId = getResources().getIdentifier("sponsor_qr", "drawable", getPackageName());
            if (resId == 0) { toast("未找到赞赏码图片"); return; }
            Bitmap bmp = BitmapFactory.decodeResource(getResources(), resId);
            if (bmp == null) { toast("读取赞赏码失败"); return; }
            String name = "eggy_sponsor_qr_" + System.currentTimeMillis() + ".png";
            if (Build.VERSION.SDK_INT >= 29) {
                ContentValues values = new ContentValues();
                values.put(MediaStore.Images.Media.DISPLAY_NAME, name);
                values.put(MediaStore.Images.Media.MIME_TYPE, "image/png");
                values.put(MediaStore.Images.Media.RELATIVE_PATH,
                        Environment.DIRECTORY_PICTURES + "/EggyFrameUnlock");
                values.put(MediaStore.Images.Media.IS_PENDING, 1);
                Uri uri = getContentResolver().insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values);
                if (uri == null) throw new Exception("无法创建相册文件");
                OutputStream os = getContentResolver().openOutputStream(uri);
                if (os == null) throw new Exception("无法写入相册文件");
                try {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, os);
                } finally {
                    os.close();
                }
                values.clear();
                values.put(MediaStore.Images.Media.IS_PENDING, 0);
                getContentResolver().update(uri, values, null, null);
                toast("已保存到相册 Pictures/EggyFrameUnlock，可在微信扫一扫→相册中选择");
            } else {
                if (checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        != PackageManager.PERMISSION_GRANTED) {
                    requestPermissions(new String[]{android.Manifest.permission.WRITE_EXTERNAL_STORAGE}, REQ_SAVE_QR);
                    return;
                }
                File dir = new File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "EggyFrameUnlock");
                if (!dir.exists() && !dir.mkdirs()) throw new Exception("无法创建相册目录");
                File out = new File(dir, name);
                FileOutputStream fos = new FileOutputStream(out);
                try {
                    bmp.compress(Bitmap.CompressFormat.PNG, 100, fos);
                } finally {
                    fos.close();
                }
                sendBroadcast(new Intent(Intent.ACTION_MEDIA_SCANNER_SCAN_FILE, Uri.fromFile(out)));
                toast("已保存到相册 Pictures/EggyFrameUnlock，可在微信扫一扫→相册中选择");
            }
        } catch (Throwable t) {
            toast("保存失败：" + (t.getMessage() == null ? t.toString() : t.getMessage()));
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        if (requestCode == REQ_SAVE_QR) {
            if (grantResults != null && grantResults.length > 0
                    && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                saveSponsorQrToGallery();
            } else {
                toast("未授予存储权限，无法保存赞赏码");
            }
        }
    }

    private LinearLayout buildHeader() {
        headerView = new LinearLayout(this);
        headerView.setOrientation(LinearLayout.HORIZONTAL);
        headerView.setGravity(Gravity.CENTER_VERTICAL);
        ImageView icon = new ImageView(this);
        int resId = getResources().getIdentifier("ic_launcher", "mipmap", getPackageName());
        if (resId != 0) icon.setImageResource(resId);
        icon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        icon.setBackground(bg(C_TONAL, 11, 0));
        icon.setClipToOutline(true);
        icon.setLayoutParams(new LinearLayout.LayoutParams(dp(36), dp(36)));
        headerView.addView(icon);
        TextView title = tv("蛋仔帧率破限", 17f, true, C_TEXT);
        headerView.addView(title, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 11, 0, 0, 0));
        ((LinearLayout.LayoutParams) title.getLayoutParams()).weight = 1f;

        // 右上角：GitHub 图标（打开仓库）+ 检查更新
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.CENTER_VERTICAL);

        ImageView gh = new ImageView(this);
        int ghRes = getResources().getIdentifier("ic_github", "drawable", getPackageName());
        if (ghRes != 0) gh.setImageResource(ghRes);
        gh.setColorFilter(C_MUTED);
        gh.setScaleType(ImageView.ScaleType.FIT_CENTER);
        gh.setPadding(dp(7), dp(7), dp(7), dp(7));
        gh.setContentDescription("GitHub 仓库");
        gh.setLayoutParams(new LinearLayout.LayoutParams(dp(34), dp(34)));
        attachPress(gh, 0.9f, false);
        gh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openUrl(REPO_URL);
            }
        });
        TextView checkUpdate = tv("检查更新", 12.5f, true, C_MUTED);
        checkUpdate.setGravity(Gravity.CENTER);
        checkUpdate.setPadding(dp(8), dp(6), dp(4), dp(6));
        checkUpdate.setClickable(true);
        checkUpdate.setFocusable(true);
        attachPress(checkUpdate, 0.92f, false);
        checkUpdate.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkUpdate();
            }
        });
        actions.addView(checkUpdate);
        actions.addView(gh);
        headerView.addView(actions, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return headerView;
    }

    private LinearLayout buildTabbar() {
        tabbar = new LinearLayout(this);
        tabbar.setOrientation(LinearLayout.HORIZONTAL);
        tabbar.setBackground(bg(C_TONAL, 999, 0));
        tabbar.setPadding(dp(4), dp(4), dp(4), dp(4));
        tabbar.setLayoutParams(lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(46), 0, 14, 0, 0));
        final TextView t0 = makeTab("LSPosed", 0);
        final TextView t1 = makeTab("Shizuku", 1);
        tabbar.addView(t0, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        tabbar.addView(t1, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f));
        return tabbar;
    }

    private TextView makeTab(String label, final int index) {
        final TextView t = tv(label, 14f, true, C_MUTED);
        t.setGravity(Gravity.CENTER);
        t.setClickable(true);
        t.setFocusable(true);
        t.setTag(index == 0 ? "tab0" : "tab1");
        attachPress(t, 0.97f, false);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                userPickedTab = true;
                if (currentTab != index) setTab(index, false);
            }
        });
        return t;
    }

    private FrameLayout buildPermGrid() {
        // 两个面板叠放在同一格：切换时按两者较大高度占位，下方共享脚本卡不跳动
        FrameLayout grid = new FrameLayout(this);
        panelLsp = buildLspPanel();
        panelShi = buildShiPanel();
        grid.addView(panelLsp, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        grid.addView(panelShi, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        panelShi.setVisibility(View.INVISIBLE);
        panelShi.setAlpha(1f);
        return grid;
    }

    private LinearLayout buildLspPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        LinearLayout state = card(18, 20, 0.6f);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        lspIconBox = new FrameLayout(this);
        lspIconBox.setBackground(bg(C_WARN_SOFT, 14, 0));
        lspIcon = new IconView(this);
        lspIconBox.addView(lspIcon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        top.addView(lspIconBox, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        lspText = tv("未生效", 18f, true, C_TEXT);
        lspSub = tv("", 12.5f, false, C_MUTED);
        lspSub.setVisibility(View.GONE);
        col.addView(lspText);
        col.addView(lspSub, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 2, 0, 0));
        top.addView(col, lpm(0, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 0, 0));
        ((LinearLayout.LayoutParams) col.getLayoutParams()).weight = 1f;
        state.addView(top);
        lspBtn = mkButton("启用模块", true);
        state.addView(lspBtn, lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(50), 0, 16, 0, 0));
        lspBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onLspButton();
            }
        });
        panel.addView(state);

        LinearLayout mini = miniCard("作用范围", tv("仅蛋仔派对", 14f, true, C_TEXT));
        panel.addView(mini, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        return panel;
    }

    private LinearLayout buildShiPanel() {
        LinearLayout panel = new LinearLayout(this);
        panel.setOrientation(LinearLayout.VERTICAL);

        LinearLayout state = card(18, 20, 0.6f);
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        shiIconBox = new FrameLayout(this);
        shiIconBox.setBackground(bg(C_WARN_SOFT, 14, 0));
        shiIcon = new IconView(this);
        shiIconBox.addView(shiIcon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        top.addView(shiIconBox, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        shiText = tv("未授权", 18f, true, C_TEXT);
        shiSub = tv("", 12.5f, false, C_MUTED);
        shiSub.setVisibility(View.GONE);
        col.addView(shiText);
        col.addView(shiSub, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 2, 0, 0));
        top.addView(col, lpm(0, ViewGroup.LayoutParams.WRAP_CONTENT, 12, 0, 0, 0));
        ((LinearLayout.LayoutParams) col.getLayoutParams()).weight = 1f;
        state.addView(top);
        shiBtn = mkButton("授权 Shizuku", true);
        state.addView(shiBtn, lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(50), 0, 16, 0, 0));
        shiBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onShiButton();
            }
        });
        panel.addView(state);

        LinearLayout grid = new LinearLayout(this);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        shiAuthVal = tv("未授权", 14f, true, C_WARN);
        LinearLayout c1 = miniCard("授权状态", shiAuthVal);
        LinearLayout c2 = miniCard("权限来源", tv("Shizuku", 14f, true, C_TEXT));
        LinearLayout.LayoutParams g1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        g1.rightMargin = dp(5);
        LinearLayout.LayoutParams g2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        g2.leftMargin = dp(5);
        grid.addView(c1, g1);
        grid.addView(c2, g2);
        panel.addView(grid, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
        return panel;
    }

    private LinearLayout buildScriptCard() {
        LinearLayout card = card(18, 20, 0.6f);
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        IconView info = new IconView(this);
        info.setIcon("info", C_ACCENT);
        head.addView(info, new LinearLayout.LayoutParams(dp(18), dp(18)));
        TextView title = tv("帧率", 15f, true, C_TEXT);
        head.addView(title, lpm(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 8, 0, 0, 0));
        View headFlex = new View(this);
        head.addView(headFlex, new LinearLayout.LayoutParams(0, 1, 1f));
        smHeadState = tv("检查中", 12f, true, C_MUTED);
        smHeadState.setPadding(dp(9), dp(3), dp(9), dp(3));
        smHeadState.setGravity(Gravity.CENTER);
        smHeadState.setBackground(bg(C_TONAL, 999, 0));
        head.addView(smHeadState, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        card.addView(head);

        smStatus = tv("检查中…", 16f, true, C_MUTED);
        card.addView(smStatus, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 10, 0, 0));
        smDetail = tv("正在读取脚本状态", 12f, false, C_MUTED);
        smDetail.setLineSpacing(dpF(2), 1f);
        card.addView(smDetail, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 3, 0, 0));

        // ---- 帧率下拉 ----
        fpsField = new FrameLayout(this);
        fpsField.setLayoutParams(lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(58), 0, 15, 0, 0));
        fpsTrigger = new LinearLayout(this);
        fpsTrigger.setOrientation(LinearLayout.HORIZONTAL);
        fpsTrigger.setGravity(Gravity.CENTER_VERTICAL);
        fpsTrigger.setBackground(bg(C_TONAL, 16, C_BORDER));
        fpsTrigger.setPadding(dp(16), 0, dp(12), 0);
        fpsTrigger.setClickable(true);
        fpsTrigger.setFocusable(true);
        fpsTriggerValueRow = new LinearLayout(this);
        fpsTriggerValueRow.setOrientation(LinearLayout.HORIZONTAL);
        fpsTriggerValueRow.setGravity(Gravity.BOTTOM);
        fpsValueNum = tv(String.valueOf(selectedFps), 20f, true, C_TEXT);
        fpsValueUnit = tv("帧", 12f, true, C_MUTED);
        fpsValueNum.setTypeface(Typeface.DEFAULT_BOLD);
        fpsTriggerValueRow.addView(fpsValueNum);
        fpsTriggerValueRow.addView(fpsValueUnit, lpm(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 2, 0, 0, 2));
        fpsTrigger.addView(fpsTriggerValueRow, lpm(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));
        View spacer = new View(this);
        fpsTrigger.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));
        fpsChevBox = new FrameLayout(this);
        fpsChevBox.setBackground(bg(C_CARD, 999, C_BORDER));
        fpsChevron = new ChevronView(this);
        fpsChevron.setColor(C_MUTED);
        fpsChevBox.addView(fpsChevron, new FrameLayout.LayoutParams(dp(18), dp(18), Gravity.CENTER));
        fpsTrigger.addView(fpsChevBox, new LinearLayout.LayoutParams(dp(34), dp(34)));
        fpsField.addView(fpsTrigger, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        attachPress(fpsTrigger, 0.985f, false);
        fpsTrigger.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (scriptBusy) {
                    toast("脚本操作进行中，先等这一步完成");
                    return;
                }
                fpsTrigger.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
                if (dropdownOpen) closeFpsMenu(true);
                else openFpsMenu();
            }
        });
        card.addView(fpsField);

        // ---- 进度区（默认隐藏） ----
        smProgress = new LinearLayout(this);
        smProgress.setOrientation(LinearLayout.VERTICAL);
        smProgress.setVisibility(View.GONE);
        smProgress.setLayoutParams(lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));
        smTrack = new FrameLayout(this);
        smTrack.setBackground(bg(C_TONAL, 999, 0));
        smTrack.setClipToOutline(true);
        smFill = new View(this);
        smFill.setBackground(bg(C_ACCENT, 999, 0));
        smFill.setScaleX(0f);
        smFill.setPivotX(0f);
        smTrack.addView(smFill, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        smShimmer = new View(this);
        GradientDrawable sh = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0x00FFFFFF, 0x8CFFFFFF, 0x00FFFFFF});
        smShimmer.setBackground(sh);
        smShimmer.setVisibility(View.GONE);
        smTrack.addView(smShimmer, new FrameLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT));
        smProgress.addView(smTrack, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(8)));
        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        smLabel = tv("准备…", 12f, false, C_MUTED);
        smNum = tv("0%", 12f, true, C_MUTED);
        smNum.setTypeface(Typeface.MONOSPACE);
        meta.addView(smLabel, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        meta.addView(smNum);
        smProgress.addView(meta, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        card.addView(smProgress);

        // ---- 动作按钮 ----
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setLayoutParams(lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(46), 0, 14, 0, 0));
        smLoadBtn = tv("载入 " + selectedFps + " 帧", 14f, true, C_ACCENT_FG);
        smLoadBtn.setGravity(Gravity.CENTER);
        smLoadBtn.setClickable(true);
        smLoadBtn.setFocusable(true);
        smLoadBtn.setBackground(bg(C_ACCENT, 12, 0));
        attachPress(smLoadBtn, 0.975f, true);
        smLoadBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onScriptLoadClicked();
            }
        });
        smRestoreBtn = tv("恢复原版", 14f, true, C_ACCENT);
        smRestoreBtn.setGravity(Gravity.CENTER);
        smRestoreBtn.setClickable(true);
        smRestoreBtn.setFocusable(true);
        smRestoreBtn.setBackground(bg(C_TONAL, 12, C_BORDER));
        attachPress(smRestoreBtn, 0.975f, false);
        smRestoreBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                onScriptRestoreClicked();
            }
        });
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp1.rightMargin = dp(5);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        lp2.leftMargin = dp(5);
        actions.addView(smLoadBtn, lp1);
        actions.addView(smRestoreBtn, lp2);
        card.addView(actions);
        return card;
    }

    // ================================================================ 入场 / Tab 动画

    private void animateEntrance() {
        final View[] views = new View[]{headerView, tabbar, permGrid, scriptCard};
        for (int i = 0; i < views.length; i++) {
            views[i].setAlpha(0f);
            views[i].setTranslationY(dpF(8));
            views[i].animate()
                    .alpha(1f).translationY(0f)
                    .setStartDelay(i * 45L)
                    .setDuration(260)
                    .setInterpolator(EMPH)
                    .start();
        }
    }

    private void setTab(final int index, boolean instant) {
        final int prev = currentTab;
        currentTab = index;
        TextView t0 = (TextView) tabbar.findViewWithTag("tab0");
        TextView t1 = (TextView) tabbar.findViewWithTag("tab1");
        applyTabStyle(t0, index == 0);
        applyTabStyle(t1, index == 1);

        final View incoming = index == 0 ? panelLsp : panelShi;
        final View outgoing = prev == 0 ? panelLsp : panelShi;
        final int myToken = ++tabToken;

        if (instant || incoming == outgoing) {
            panelLsp.animate().cancel();
            panelShi.animate().cancel();
            panelLsp.setVisibility(index == 0 ? View.VISIBLE : View.INVISIBLE);
            panelShi.setVisibility(index == 1 ? View.VISIBLE : View.INVISIBLE);
            panelLsp.setAlpha(1f);
            panelShi.setAlpha(1f);
            panelLsp.setTranslationX(0f);
            panelShi.setTranslationX(0f);
            return;
        }

        outgoing.animate().cancel();
        incoming.animate().cancel();
        boolean forward = index > prev; // LSPosed(0) → Shizuku(1) 向右滑
        // 进来的一侧：整块卡片保持不透明，从侧边滑入并带一点回弹
        incoming.setVisibility(View.VISIBLE);
        incoming.setAlpha(1f);
        incoming.setTranslationX(dpF(forward ? 88 : -88));
        incoming.bringToFront();
        incoming.animate()
                .translationX(0f)
                .setDuration(340)
                .setInterpolator(SPRING)
                .start();
        // 旧窗同时向左/右平移并淡出
        outgoing.bringToFront();
        incoming.bringToFront();
        outgoing.animate()
                .translationX(dpF(forward ? -64 : 64))
                .alpha(0f)
                .setDuration(200)
                .setInterpolator(EMPH)
                .start();
        ui.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (myToken != tabToken) return;
                outgoing.setVisibility(View.INVISIBLE);
                outgoing.setAlpha(1f);
                outgoing.setTranslationX(0f);
                incoming.setAlpha(1f);
                incoming.setTranslationX(0f);
            }
        }, 380);
    }

    private void applyTabStyle(TextView t, boolean selected) {
        if (t == null) return;
        t.setTextColor(selected ? C_ACCENT_FG : C_MUTED);
        t.setBackground(selected ? bg(C_ACCENT, 999, 0) : null);
    }

    // ================================================================ 帧率下拉

    private Drawable optionBg(boolean selected) {
        GradientDrawable base = bg(selected ? C_ACCENT_SOFT : Color.TRANSPARENT, 13, 0);
        GradientDrawable mask = bg(Color.WHITE, 13, 0);
        return new RippleDrawable(ColorStateList.valueOf(0x332E7CD6), base, mask);
    }

    private void ensureFpsMenu() {
        if (fpsMenu != null) return;
        fpsMenu = new LinearLayout(this);
        fpsMenu.setOrientation(LinearLayout.VERTICAL);
        fpsMenu.setBackgroundColor(Color.TRANSPARENT);
        fpsMenu.setPadding(dp(7), dp(7), dp(7), dp(7));
        fpsMenu.setClipToPadding(false);
        // 外层 ScrollView 负责圆角卡片背景 + 滚动；一次最多显示 3 个选项，其余滑动查看
        fpsScroll = new ScrollView(this);
        fpsScroll.setBackground(bg(C_CARD, 20, C_BORDER));
        fpsScroll.setElevation(dpF(12));
        // 常驻细滚动条 + 上下渐隐边缘：明确提示下面还有选项（同时下方会露出下一项的一小截）
        fpsScroll.setVerticalScrollBarEnabled(true);
        fpsScroll.setScrollbarFadingEnabled(false);
        fpsScroll.setScrollBarStyle(View.SCROLLBARS_INSIDE_OVERLAY);
        fpsScroll.setVerticalFadingEdgeEnabled(true);
        fpsScroll.setFadingEdgeLength(dp(14));
        fpsScroll.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);
        fpsScroll.setClipToOutline(true);
        attachScrollHaptics(fpsScroll);
        fpsMenu.setLayoutParams(new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        fpsScroll.addView(fpsMenu);
        fpsOpts.clear();
        for (int i = 0; i < FPS_OPTIONS.length; i++) {
            final FpsOption o = new FpsOption(FPS_OPTIONS[i]);
            o.row = new LinearLayout(this);
            o.row.setOrientation(LinearLayout.HORIZONTAL);
            o.row.setGravity(Gravity.CENTER_VERTICAL);
            o.row.setPadding(dp(14), 0, dp(11), 0);
            o.row.setClickable(true);
            o.row.setFocusable(true);
            o.row.setBackground(optionBg(false));
            LinearLayout nameRow = new LinearLayout(this);
            nameRow.setOrientation(LinearLayout.HORIZONTAL);
            nameRow.setGravity(Gravity.BOTTOM);
            o.name = tv(String.valueOf(o.fps), 15f, true, C_TEXT);
            o.unit = tv("帧", 11.5f, true, C_MUTED);
            nameRow.addView(o.name);
            nameRow.addView(o.unit, lpm(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, 4, 0, 0, 1));
            o.row.addView(nameRow, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            o.check = new FrameLayout(this);
            o.check.setBackground(bg(C_CARD, 999, C_BORDER, 1.5f));
            o.checkIcon = new IconView(this);
            o.checkIcon.setIcon("check", C_ACCENT_FG);
            o.checkIcon.setVisibility(View.INVISIBLE);
            o.check.addView(o.checkIcon, new FrameLayout.LayoutParams(dp(13), dp(13), Gravity.CENTER));
            o.row.addView(o.check, new LinearLayout.LayoutParams(dp(21), dp(21)));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(47));
            if (i > 0) rlp.topMargin = dp(3);
            fpsMenu.addView(o.row, rlp);
            o.row.setTag(o);
            attachPress(o.row, 0.975f, false);
            o.row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selectFps(o.fps);
                }
            });
            fpsOpts.add(o);
        }
        fpsPopup = new PopupWindow(fpsScroll,
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        fpsPopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        fpsPopup.setOutsideTouchable(true);
        fpsPopup.setFocusable(true);
        fpsPopup.setElevation(0f);
        fpsPopup.setAnimationStyle(0);
        fpsPopup.setOnDismissListener(new PopupWindow.OnDismissListener() {
            @Override
            public void onDismiss() {
                if (dropdownOpen) {
                    dropdownOpen = false;
                }
                applyTriggerClosed();
            }
        });
    }

    private void openFpsMenu() {
        if (dropdownOpen) return;
        if (fpsTrigger.getWidth() <= 0) return;
        ensureFpsMenu();
        dropdownOpen = true;
        syncOptionVisuals(false, -1);
        fpsPopup.setWidth(fpsTrigger.getWidth());
        // 3 个完整选项 + 14dp 露出下一项的一截作为可滚动提示
        final int menuMaxH = dp(7) * 2 + dp(47) * 3 + dp(3) * 2 + dp(14);
        fpsPopup.setHeight(FPS_OPTIONS.length > 3 ? menuMaxH : ViewGroup.LayoutParams.WRAP_CONTENT);
        fpsScroll.setAlpha(0f);
        fpsScroll.setTranslationY(dpF(-10));
        fpsScroll.setScaleX(0.94f);
        fpsScroll.setScaleY(0.94f);
        fpsScroll.setPivotX(fpsTrigger.getWidth() / 2f);
        fpsScroll.setPivotY(0f);
        for (int i = 0; i < fpsOpts.size(); i++) {
            View row = fpsOpts.get(i).row;
            row.setAlpha(0f);
            row.setTranslationY(dpF(-6));
            row.setScaleX(0.98f);
            row.setScaleY(0.98f);
        }
        fpsPopup.showAsDropDown(fpsTrigger, 0, dp(8));
        fpsScroll.post(new Runnable() {
            @Override
            public void run() {
                if (!dropdownOpen) return;
                int selIdx = 0;
                for (int i = 0; i < FPS_OPTIONS.length; i++) {
                    if (FPS_OPTIONS[i] == selectedFps) { selIdx = i; break; }
                }
                int maxScroll = Math.max(0, fpsMenu.getHeight() - fpsScroll.getHeight());
                fpsScroll.scrollTo(0, selIdx >= 3 ? maxScroll : 0);
                fpsScroll.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                        .setDuration(360).setInterpolator(SPRING).start();
                for (int i = 0; i < fpsOpts.size(); i++) {
                    View row = fpsOpts.get(i).row;
                    row.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                            .setStartDelay(36L + i * 28L)
                            .setDuration(300).setInterpolator(EMPH).start();
                }
            }
        });
        applyTriggerOpen();
    }

    private void closeFpsMenu(boolean animate) {
        if (!dropdownOpen) {
            applyTriggerClosed();
            return;
        }
        dropdownOpen = false;
        applyTriggerClosed();
        if (fpsPopup == null || !fpsPopup.isShowing()) return;
        if (animate) {
            fpsScroll.animate().cancel();
            fpsScroll.animate().alpha(0f).translationY(dpF(-8)).scaleX(0.96f).scaleY(0.96f)
                    .setDuration(150).setInterpolator(EMPH)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (!dropdownOpen && fpsPopup != null && fpsPopup.isShowing()) {
                                fpsPopup.dismiss();
                            }
                        }
                    }).start();
        } else {
            fpsPopup.dismiss();
        }
    }

    private void applyTriggerOpen() {
        triggerUiOpen = true;
        fpsTrigger.setBackground(bg(C_ACCENT_SOFT, 16, C_ACCENT, 1f));
        fpsValueUnit.setTextColor(C_ACCENT);
        fpsChevBox.setBackground(bg(C_ACCENT_SOFT, 999, C_ACCENT, 1f));
        fpsChevron.setColor(C_ACCENT);
        fpsChevron.animate().rotation(180f).setDuration(340).setInterpolator(SPRING).start();
        fpsChevBox.setElevation(dpF(1));
    }

    private void applyTriggerClosed() {
        boolean wasOpen = triggerUiOpen;
        triggerUiOpen = false;
        fpsTrigger.setBackground(bg(C_TONAL, 16, C_BORDER, 1f));
        fpsValueUnit.setTextColor(C_MUTED);
        fpsChevBox.setBackground(bg(C_CARD, 999, C_BORDER, 1f));
        fpsChevron.setColor(C_MUTED);
        fpsChevBox.setElevation(0f);
        if (wasOpen) {
            fpsChevron.animate().rotation(0f).setDuration(340).setInterpolator(SPRING).start();
        }
    }

    private void syncOptionVisuals(boolean animate, int pickedFps) {
        for (int i = 0; i < fpsOpts.size(); i++) {
            FpsOption o = fpsOpts.get(i);
            final boolean sel = o.fps == selectedFps;
            o.row.setBackground(optionBg(sel));
            o.name.setTextColor(sel ? C_ACCENT : C_TEXT);
            o.unit.setTextColor(sel ? C_ACCENT : C_MUTED);
            o.name.setTypeface(sel ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);
            o.check.setBackground(sel ? bg(C_ACCENT, 999, 0) : bg(C_CARD, 999, C_BORDER, 1.5f));
            o.check.animate().cancel();
            o.checkIcon.animate().cancel();
            if (sel) {
                if (animate && pickedFps == o.fps) {
                    o.checkIcon.setVisibility(View.VISIBLE);
                    o.checkIcon.setAlpha(0f);
                    o.checkIcon.setScaleX(0.72f);
                    o.checkIcon.setScaleY(0.72f);
                    o.checkIcon.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(280).setInterpolator(SPRING).start();
                    o.check.setScaleX(0.72f);
                    o.check.setScaleY(0.72f);
                    o.check.animate().scaleX(1f).scaleY(1f).setDuration(280).setInterpolator(SPRING).start();
                    final FpsOption opt = o;
                    opt.row.animate().cancel();
                    opt.row.animate().scaleX(0.965f).scaleY(0.965f).setDuration(90).setInterpolator(EMPH)
                            .withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    opt.row.animate().scaleX(1.012f).scaleY(1.012f).setDuration(110)
                                            .setInterpolator(EMPH).withEndAction(new Runnable() {
                                                @Override
                                                public void run() {
                                                    opt.row.animate().scaleX(1f).scaleY(1f)
                                                            .setDuration(150).setInterpolator(SPRING).start();
                                                }
                                            }).start();
                                }
                            }).start();
                } else {
                    o.checkIcon.setVisibility(View.VISIBLE);
                    o.checkIcon.setAlpha(1f);
                    o.checkIcon.setScaleX(1f);
                    o.checkIcon.setScaleY(1f);
                    o.check.setScaleX(1f);
                    o.check.setScaleY(1f);
                }
            } else {
                o.checkIcon.setVisibility(View.INVISIBLE);
                o.checkIcon.setAlpha(0f);
                o.checkIcon.setScaleX(0.72f);
                o.checkIcon.setScaleY(0.72f);
                o.check.setScaleX(1f);
                o.check.setScaleY(1f);
            }
        }
    }

    private void syncFpsSelectionUi(boolean animate, int oldFps) {
        fpsValueNum.setText(String.valueOf(selectedFps));
        smLoadBtn.setText("载入 " + selectedFps + " 帧");
        syncOptionVisuals(animate, animate ? selectedFps : -1);
        if (animate) {
            fpsValueNum.animate().cancel();
            fpsValueNum.setAlpha(0f);
            fpsValueNum.setTranslationY(dpF(7));
            fpsValueNum.setScaleX(0.96f);
            fpsValueNum.setScaleY(0.96f);
            fpsValueNum.setPivotX(dpF(14));
            fpsValueNum.setPivotY(dpF(20));
            fpsValueNum.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
                    .setDuration(340).setInterpolator(SPRING).start();
            smLoadBtn.animate().cancel();
            smLoadBtn.setAlpha(0.2f);
            smLoadBtn.setTranslationY(dpF(3));
            smLoadBtn.animate().alpha(1f).translationY(0f).setDuration(280).setInterpolator(SPRING).start();
        }
    }

    private void selectFps(int val) {
        boolean supported = false;
        for (int f : FPS_OPTIONS) if (f == val) supported = true;
        if (!supported) return;
        if (scriptBusy) {
            toast("脚本操作进行中，先等这一步完成");
            closeFpsMenu(true);
            return;
        }
        if (selectedFps == val) {
            closeFpsMenu(true);
            return;
        }
        final int old = selectedFps;
        selectedFps = val;
        syncFpsSelectionUi(true, old);
        fpsTrigger.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
        if (!scriptBusy) applyScriptModelToViews(true);
        closeFpsMenu(true);
    }

    // ================================================================ 权限窗口：LSPosed / Shizuku

    private void refreshShizuku() {
        boolean ok = false;
        try {
            ok = Shizuku.pingBinder() && Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED;
        } catch (Throwable ignored) {
        }
        shiAuthorized = ok;
    }

    private void updateLspUi() {
        if (lspText == null) return;
        LspBridge.Status st = LspBridge.snapshot();
        boolean active = st.serviceBound && st.scopeOk;
        String text;
        String btnText;
        if (active) {
            text = "已生效";
            btnText = "打开蛋仔派对";
        } else if (st.serviceBound) {
            text = "未授权作用域";
            btnText = "请求作用域";
        } else if (isPackageInstalled(LSPOSED_PKG)) {
            text = "模块未启用";
            btnText = "启用模块";
        } else {
            text = "未安装 LSPosed";
            btnText = "启用模块";
        }
        swapText(lspText, text);
        swapText(lspBtn, btnText);
        lspSub.setVisibility(View.GONE);
        if (active) {
            setBigIcon(lspIconBox, lspIcon, "shieldCheck", TONE_OK);
        } else if (st.serviceBound) {
            setBigIcon(lspIconBox, lspIcon, "alert", TONE_WARN);
        } else {
            setBigIcon(lspIconBox, lspIcon, "alert", TONE_WARN);
        }
        lspBtn.setEnabled(!lspRequesting);
        lspBtn.setAlpha(lspRequesting ? 0.55f : 1f);
    }

    private void onLspButton() {
        LspBridge.Status st = LspBridge.snapshot();
        if (st.serviceBound && st.scopeOk) {
            openPackage(GAME_PKG, "蛋仔派对");
        } else if (st.serviceBound) {
            requestScopeFromLsp();
        } else {
            openPackage(LSPOSED_PKG, "LSPosed 管理器");
        }
    }

    private void requestScopeFromLsp() {
        if (lspRequesting) return;
        lspRequesting = true;
        updateLspUi();
        toast("已向 LSPosed 申请添加蛋仔派对作用域");
        LspBridge.requestScope(new LspBridge.ScopeRequestCallback() {
            @Override
            public void onResult(final boolean ok, final String message) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        lspRequesting = false;
                        toast(message == null ? (ok ? "作用域已添加" : "作用域请求失败") : message);
                        updateLspUi();
                        autoPickDefaultTab();
                        setScriptButtonsEnabled(!scriptBusy);
                        refreshScriptState();
                    }
                });
            }
        });
    }

    private void updateShiUi() {
        if (shiText == null) return;
        boolean busy = shiRequesting;
        String text, btnText;
        int tone;
        String icon;
        if (busy) {
            text = "等待授权…";
            btnText = "等待授权…";
            tone = TONE_ACCENT;
            icon = "bolt";
        } else if (shiAuthorized) {
            text = "已授权";
            btnText = "打开蛋仔派对";
            tone = TONE_OK;
            icon = "check";
        } else {
            boolean binder = false;
            try { binder = Shizuku.pingBinder(); } catch (Throwable ignored) {}
            if (!binder && !isPackageInstalled(SHIZUKU_PKG)) {
                text = "未安装 Shizuku";
            } else if (!binder) {
                text = "Shizuku 未运行";
            } else {
                text = "未授权";
            }
            btnText = "授权 Shizuku";
            tone = TONE_WARN;
            icon = "lock";
        }
        swapText(shiText, text);
        swapText(shiBtn, btnText);
        swapText(shiAuthVal, busy ? "等待授权…" : text);
        shiAuthVal.setTextColor(toneColor(tone));
        setBigIcon(shiIconBox, shiIcon, icon, tone);
        shiBtn.setEnabled(!busy);
        shiBtn.setAlpha(busy ? 0.55f : 1f);
    }

    private void onShiButton() {
        if (shiRequesting) return;
        refreshShizuku();
        if (shiAuthorized) {
            openPackage(GAME_PKG, "蛋仔派对");
            return;
        }
        requestShizuku();
    }

    private void requestShizuku() {
        try {
            if (!Shizuku.pingBinder()) {
                toast(isPackageInstalled(SHIZUKU_PKG)
                        ? "请先启动 Shizuku（或 Sui）"
                        : "未安装 Shizuku，请先安装并启动 Shizuku（或使用 Sui）");
                return;
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshShizuku();
                updateShiUi();
                autoPickDefaultTab();
                setScriptButtonsEnabled(!scriptBusy);
                refreshScriptState();
                return;
            }
            shiRequesting = true;
            updateShiUi();
            toast("等待授权弹窗…");
            Shizuku.requestPermission(REQ_SHIZUKU);
        } catch (Throwable t) {
            shiRequesting = false;
            updateShiUi();
            toast("授权失败: " + t);
        }
    }

    // ---------------------------------------------------------------- 应用内检查更新 / 下载安装

    private String localVersionName() {
        try {
            return getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Throwable t) {
            return "1.7";
        }
    }

    private static int[] parseVer(String v) {
        if (v == null) return new int[]{0};
        String s = v.trim();
        if (s.startsWith("v") || s.startsWith("V")) s = s.substring(1);
        int dash = s.indexOf('-');
        if (dash > 0) s = s.substring(0, dash);
        String[] parts = s.split("\\.");
        int[] out = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try { out[i] = Integer.parseInt(parts[i].replaceAll("[^0-9].*$", "")); } catch (Throwable t) { out[i] = 0; }
        }
        return out;
    }

    private static int compareVer(String a, String b) {
        int[] x = parseVer(a), y = parseVer(b);
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = i < x.length ? x[i] : 0;
            int yi = i < y.length ? y[i] : 0;
            if (xi != yi) return xi < yi ? -1 : 1;
        }
        return 0;
    }

    private String changelogForVersion(long vc) {
        if (vc == 12L) return CHANGELOG_V1_12;
        if (vc == 11L) return CHANGELOG_V1_11;
        if (vc == 10L) return CHANGELOG_V1_10;
        if (vc == 9L) return CHANGELOG_V1_9;
        if (vc == 8L) return CHANGELOG_V1_8;
        return "";
    }

    /**
     * 更新后第一次打开：弹出当前版本的内置更新日志（默认收起，可展开滑动）。
     * 全新安装（lastUpdateTime 与 firstInstallTime 相同）不弹；每个版本只展示一次。
     * 返回 true 表示已弹出日志，此时不叠加检查更新的弹窗。
     */
    private boolean maybeShowUpdateChangelogOnLaunch() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager().getPackageInfo(getPackageName(), 0);
            long vc = Build.VERSION.SDK_INT >= 28 ? pi.getLongVersionCode() : pi.versionCode;
            SharedPreferences sp = getSharedPreferences(UI_PREF, MODE_PRIVATE);
            long seen = sp.getLong(KEY_CHANGELOG_VC, -1L);
            if (seen == vc) return false;
            boolean wasUpdate = pi.lastUpdateTime - pi.firstInstallTime > 60_000L;
            sp.edit().putLong(KEY_CHANGELOG_VC, vc).apply();
            if (!wasUpdate) return false;
            String text = changelogForVersion(vc);
            if (text == null || text.isEmpty()) return false;
            openChangelogModal("更新日志 v" + localVersionName(), null, text, "知道了", new Runnable() {
                @Override
                public void run() {
                    SponsorReminder.triggerAfterUpdate(MainActivity.this);
                    checkUpdate(true);
                }
            });
            modalCancel.setVisibility(View.GONE);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private void checkUpdate() {
        checkUpdate(false);
    }

    /** silent=true：启动时自动检查，已是最新或失败都静默；发现新版本仍会弹更新提示。 */
    private void checkUpdate(final boolean silent) {
        if (updateChecking) { if (!silent) toast("正在检查更新…"); return; }
        updateChecking = true;
        if (!silent) toast("正在检查更新…");
        final String local = localVersionName();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    HttpURLConnection c = (HttpURLConnection) new URL(RELEASES_API).openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "eggy-frame-unlock");
                    c.setInstanceFollowRedirects(true);
                    int code = c.getResponseCode();
                    InputStream is = (code >= 200 && code < 300) ? c.getInputStream() : c.getErrorStream();
                    ByteArrayOutputStream bo = new ByteArrayOutputStream();
                    if (is != null) {
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = is.read(buf)) > 0) bo.write(buf, 0, n);
                        is.close();
                    }
                    String txt = new String(bo.toByteArray(), "UTF-8");
                    c.disconnect();
                    if (code != 200) throw new Exception("GitHub 返回 HTTP " + code);
                    JSONObject j = new JSONObject(txt);
                    final String tag = j.optString("tag_name", "");
                    final String body = j.optString("body", "");
                    String apkUrl = null, apkName = null;
                    JSONArray arr = j.optJSONArray("assets");
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject a = arr.optJSONObject(i);
                            if (a == null) continue;
                            String nm = a.optString("name", "");
                            if (nm.toLowerCase().endsWith(".apk")) {
                                apkUrl = a.optString("browser_download_url", "");
                                apkName = nm;
                                if (nm.toLowerCase().contains("eggframeunlock")) break;
                            }
                        }
                    }
                    final String fApkUrl = apkUrl, fApkName = apkName;
                    final int cmp = compareVer(local, tag);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            updateChecking = false;
                            if (cmp < 0) {
                                String intro = "当前版本：" + local + "    最新版本：" + tag;
                                String b = body == null ? "" : body.trim();
                                if (fApkUrl == null || fApkUrl.length() == 0) {
                                    openChangelogModal("发现新版本 " + tag, intro,
                                            b.isEmpty() ? "该版本没有可下载的 APK 文件。" : b + "\n\n该版本没有可下载的 APK 文件。",
                                            "知道了", null);
                                    modalCancel.setVisibility(View.GONE);
                                } else {
                                    final String u = fApkUrl, n = fApkName;
                                    openChangelogModal("发现新版本 " + tag, intro, b, "下载并安装", new Runnable() {
                                        @Override public void run() { startApkDownload(u, n, tag); }
                                    });
                                }
                            } else if (!silent) {
                                toast("当前已是最新版本（" + local + "）");
                            }
                        }
                    });
                } catch (final Throwable t) {
                    updateChecking = false;
                    if (!silent) runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            toast("检查更新失败，请检查网络后重试");
                        }
                    });
                }
            }
        }, "eggy165-update-check").start();
    }

    private boolean canInstallPackages() {
        return Build.VERSION.SDK_INT < 26 || getPackageManager().canRequestPackageInstalls();
    }

    /** 从应用内检查更新后，APK 下载统一交给浏览器打开 Release 附件链接，不在应用内下载/安装。 */
    private void openInBrowser(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            toast("打开浏览器失败，请手动访问 GitHub Release 下载：" + url);
        }
    }

    private void startApkDownload(final String url, final String fileName, final String tag) {
        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) dir = new File(getFilesDir(), "downloads");
            if (!dir.exists()) dir.mkdirs();
            String safeName = (fileName == null || fileName.length() == 0) ? "EggFrameUnlock-update.apk" : fileName;
            File stale = new File(dir, safeName);
            if (stale.exists()) stale.delete();
            DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
            if (dm == null) throw new Exception("系统下载服务不可用");
            DownloadManager.Request req = new DownloadManager.Request(Uri.parse(url));
            req.setTitle("蛋仔帧率破限 " + tag);
            req.setDescription("正在下载应用更新");
            req.setMimeType("application/vnd.android.package-archive");
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_HIDDEN);
            req.setDestinationInExternalFilesDir(MainActivity.this, Environment.DIRECTORY_DOWNLOADS, safeName);
            pendingApkName = safeName;
            pendingDownloadId = dm.enqueue(req);
            dlTag = tag == null ? "" : tag;
            dlLastPct = -1;
            openDownloadModal(dlTag);
            pollDownload(pendingDownloadId);
        } catch (Throwable t) {
            openModal("下载失败", "无法开始下载：" + t, "知道了", null);
        }
    }

    private void openDownloadModal(String tag) {
        resetModalForStandard();
        dlModalMode = true;
        modalOverlay.animate().cancel();
        modalCard.animate().cancel();
        modalGen++;
        modalOpenedAt = android.os.SystemClock.uptimeMillis();
        pendingAction = null;
        modalTitle.setText("正在下载更新 " + tag);
        modalBody.setText("更新包下载完成后会自动打开系统安装器。点空白可隐藏本窗口，下载继续。");
        modalCancel.setText("隐藏");
        modalCancel.setVisibility(View.VISIBLE);
        modalOk.setText("停止下载");
        modalOk.setVisibility(View.VISIBLE);
        if (dlBox != null) dlBox.setVisibility(View.VISIBLE);
        if (dlProgress != null) { dlProgress.reset(); dlProgress.setActive(true); }
        if (dlPercent != null) dlPercent.setText("0%");
        if (dlStats != null) dlStats.setText("正在连接…");
        animateModalIn();
    }

    private void pollDownload(final long id) {
        if (id <= 0L || id != pendingDownloadId) return;
        if (dlQueryInFlight) return;
        final DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
        if (dm == null) return;
        dlQueryInFlight = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                int status = -1, reason = 0;
                long done = 0L, total = 0L;
                boolean has = false;
                Cursor c = null;
                try {
                    c = dm.query(new DownloadManager.Query().setFilterById(id));
                    if (c != null && c.moveToFirst()) {
                        has = true;
                        status = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
                        done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR));
                        total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES));
                        reason = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_REASON));
                    }
                } catch (Throwable ignored) {
                } finally {
                    if (c != null) try { c.close(); } catch (Throwable ignored) {}
                }
                final int fStatus = status, fReason = reason;
                final long fDone = done, fTotal = total;
                final boolean fHas = has;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        dlQueryInFlight = false;
                        if (id != pendingDownloadId) return;
                        if (!fHas) {
                            ui.postDelayed(new Runnable() {
                                @Override public void run() { pollDownload(id); }
                            }, 200);
                            return;
                        }
                        if (fStatus == DownloadManager.STATUS_SUCCESSFUL) {
                            onDownloadProgressUi(1f, fTotal > 0 ? fTotal : fDone, fTotal);
                            handleDownloadComplete(id);
                        } else if (fStatus == DownloadManager.STATUS_FAILED) {
                            handleDownloadFailed(id, "下载失败（错误码 " + fReason + "），请检查网络后重试");
                        } else {
                            float frac = fTotal > 0 ? (float) fDone / (float) fTotal : 0f;
                            onDownloadProgressUi(frac, fDone, fTotal);
                            ui.postDelayed(new Runnable() {
                                @Override public void run() { pollDownload(id); }
                            }, 200);
                        }
                    }
                });
            }
        }, "eggy165-dl-poll").start();
    }

    private void onDownloadProgressUi(float frac, long done, long total) {
        if (dlProgress != null) {
            dlProgress.setTarget(frac);
            dlProgress.setActive(frac < 1f && pendingDownloadId > 0L);
        }
        int pct = Math.round(frac * 100f);
        if (pct != dlLastPct) {
            dlLastPct = pct;
            if (dlPercent != null) dlPercent.setText(pct + "%");
        }
        if (dlStats != null) {
            dlStats.setText(formatBytes(done) + " / " + (total > 0L ? formatBytes(total) : "未知大小"));
        }
    }

    private static String formatBytes(long b) {
        if (b < 0L) b = 0L;
        if (b < 1024L) return b + " B";
        if (b < 1024L * 1024L) return String.format(java.util.Locale.US, "%.0f KB", b / 1024f);
        return String.format(java.util.Locale.US, "%.2f MB", b / (1024f * 1024f));
    }

    private void handleDownloadComplete(long id) {
        if (id != pendingDownloadId) return;
        pendingDownloadId = -1L;
        final String name = pendingApkName;
        if (dlProgress != null) { dlProgress.setTarget(1f); dlProgress.setActive(false); }
        if (dlPercent != null) dlPercent.setText("100%");
        File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (dir == null) dir = new File(getFilesDir(), "downloads");
        final File apk = new File(dir, name == null ? "" : name);
        boolean wasDl = dlModalMode;
        dlModalMode = false;
        if (wasDl && modalOverlay != null && modalOverlay.getVisibility() == View.VISIBLE) closeModal();
        if (apk.exists()) promptInstall(apk);
        else {
            toast("下载完成但安装包不存在，请重试");
            openModal("下载失败", "安装包不存在，请重试。", "知道了", null);
        }
    }

    private void handleDownloadFailed(long id, String msg) {
        if (id != pendingDownloadId) return;
        pendingDownloadId = -1L;
        dlModalMode = false;
        if (dlProgress != null) dlProgress.setActive(false);
        openModal("下载失败", msg, "知道了", null);
    }

    private void cancelApkDownload() {
        long id = pendingDownloadId;
        pendingDownloadId = -1L;
        if (id > 0L) {
            try {
                DownloadManager dm = (DownloadManager) getSystemService(DOWNLOAD_SERVICE);
                if (dm != null) dm.remove(id);
            } catch (Throwable ignored) {}
        }
        if (dlProgress != null) dlProgress.setActive(false);
        dlModalMode = false;
        closeModal();
        toast("已停止下载");
    }

    private void registerDownloadReceiver() {
        if (downloadReceiverRegistered) return;
        downloadReceiver = new BroadcastReceiver() {
            @Override
            public void onReceive(Context context, Intent intent) {
                if (intent == null || !DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(intent.getAction())) return;
                long id = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (id != pendingDownloadId) return;
                pollDownload(id);
            }
        };
        try {
            IntentFilter f = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
            if (Build.VERSION.SDK_INT >= 33) registerReceiver(downloadReceiver, f, Context.RECEIVER_EXPORTED);
            else registerReceiver(downloadReceiver, f);
            downloadReceiverRegistered = true;
        } catch (Throwable ignored) {
        }
    }

    private void unregisterDownloadReceiver() {
        if (downloadReceiverRegistered && downloadReceiver != null) {
            try { unregisterReceiver(downloadReceiver); } catch (Throwable ignored) {}
        }
        downloadReceiverRegistered = false;
    }

    private void promptInstall(File apk) {
        if (!apk.exists()) { toast("安装包不存在"); return; }
        if (!canInstallPackages()) {
            pendingInstallApk = apk;
            toast("请允许本应用安装未知应用，返回后继续");
            try {
                Intent i = new Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + getPackageName()));
                i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                startActivity(i);
            } catch (Throwable t) {
                toast("无法打开安装权限设置: " + t);
            }
            return;
        }
        launchInstaller(apk);
    }

    private void launchInstaller(File apk) {
        try {
            Uri uri = new Uri.Builder().scheme("content")
                    .authority(ApkFileProvider.AUTHORITY)
                    .appendPath("apk")
                    .appendPath(apk.getName())
                    .build();
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, "application/vnd.android.package-archive");
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            i.setClipData(ClipData.newRawUri(apk.getName(), uri));
            startActivity(i);
        } catch (Throwable t) {
            openModal("安装失败", "无法打开系统安装器：" + t + "\n可在系统通知栏或下载目录手动安装。", "知道了", null);
        }
    }

    // ---------------------------------------------------------------- 打开链接

    private void openUrl(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            android.widget.Toast.makeText(this, "无法打开链接", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    private void openPackage(String pkg, String label) {
        try {
            Intent i = getPackageManager().getLaunchIntentForPackage(pkg);
            if (i == null) {
                toast(label + " 未安装或无法启动");
                return;
            }
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable t) {
            toast(label + " 打开失败: " + t);
        }
    }

    private boolean isPackageInstalled(String pkg) {
        try {
            getPackageManager().getPackageInfo(pkg, 0);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    private boolean isLspActive() {
        LspBridge.Status lsp = LspBridge.snapshot();
        return lsp.serviceBound && lsp.scopeOk;
    }

    /** 只要 LSPosed 已生效或 Shizuku 已授权，就允许操作脚本；两者都有时优先 Shizuku。 */
    private boolean hasPermission() {
        return shiAuthorized || isLspActive();
    }

    private int defaultTabIndex() {
        if (shiAuthorized) return 1;
        if (isLspActive()) return 0;
        return 0;
    }

    /** 首次打开（以及确认免责声明后）按当前权限挑默认 Tab；用户手动点过 Tab 后不再抢焦点。 */
    private void autoPickDefaultTab() {
        if (userPickedTab) return;
        int target = defaultTabIndex();
        if (currentTab != target) setTab(target, false);
    }

    // ================================================================ 脚本状态 / 操作

    private void showScriptStatus(String status, String detail, int color, boolean animate) {
        if (animate) {
            swapText(smStatus, status);
            swapText(smDetail, detail);
        } else {
            smStatus.setText(status);
            smDetail.setText(detail);
        }
        smStatus.setTextColor(color);
        updateHeadState(status, color);
    }

    /** 帧率标题行右侧的当前脚本状态（如 165 帧 / 原版 / 检查中 / 需修复 / 未知）。 */
    private void updateHeadState(String status, int color) {
        if (smHeadState == null || status == null) return;
        String head;
        int fi = status.indexOf('帧');
        if (status.contains("补丁版") && fi > 0) {
            head = status.substring(0, fi + 1);
        } else if (status.startsWith("原版")) {
            head = "原版";
        } else if (status.startsWith("尚未建立账本")) {
            head = "原版·未记账";
        } else if (status.startsWith("检查中")) {
            head = "检查中";
        } else if (status.startsWith("载入中")) {
            head = "载入中";
        } else if (status.startsWith("恢复中")) {
            head = "恢复中";
        } else if (status.startsWith("已发送指令")) {
            head = "待执行";
        } else if (status.startsWith("需要修复")) {
            head = "需修复";
        } else if (status.startsWith("未找到")) {
            head = "未找到";
        } else if (status.startsWith("由 LSPosed")) {
            // 授权方式不是帧状态；拿不到真实脚本状态时只能显示未知
            head = "未知";
        } else if (status.startsWith("未知")) {
            head = "未知";
        } else {
            head = status.length() <= 8 ? status : "未知";
        }
        smHeadState.setText(head);
        smHeadState.setTextColor(color);
    }

    private void refreshScriptState() {
        if (scriptBusy) return;
        if (ScriptManager.isRunning() || PatchFlow.isRunning()) return;
        final int token = ++scriptInspectToken;
        new Thread(new Runnable() {
            @Override
            public void run() {
                final ScriptManager.State st = ScriptManager.inspect();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (token != scriptInspectToken || scriptBusy) return;
                        boolean lspActive = isLspActive();
                        if (!st.canRead && lspActive) {
                            lspFallback = true;
                            lastState = null;
                            // App 读不到蛋仔数据目录，只能用蛋仔进程里的模块回报的真实脚本状态
                            lspActual = LspBridge.readActualState(MainActivity.this);
                            applyScriptModelToViews(true);
                            return;
                        }
                        lspFallback = false;
                        lspActual = null;
                        lastState = st;
                        if (st.patched && st.fps > 0 && st.fps != selectedFps) {
                            selectedFps = st.fps;
                            syncFpsSelectionUi(false, -1);
                        }
                        applyScriptModelToViews(true);
                    }
                });
            }
        }, "eggy165-script-inspect").start();
    }

    private void applyScriptModelToViews(boolean animate) {
        if (lspFallback && lastState == null) {
            LspBridge.ActualState a = lspActual;
            if (a != null && a.fps > 0) {
                showScriptStatus(a.fps + " 帧补丁版",
                        "由 LSPosed 模块回报 · 当前实际载入 " + a.fps + " 帧",
                        C_ACCENT, animate);
            } else if (a != null && a.fps == 0) {
                showScriptStatus("原版",
                        "由 LSPosed 模块回报 · 当前为原版脚本，可载入 " + selectedFps + " 帧",
                        C_OK, animate);
            } else {
                showScriptStatus("未知（等待模块回报）",
                        "请更新 APK 后重开一次蛋仔，由模块确认当前脚本状态",
                        C_MUTED, animate);
            }
            setScriptButtonsEnabled(!scriptBusy);
            return;
        }
        if (lastState == null) {
            showScriptStatus("检查中…", "正在读取脚本状态", C_MUTED, animate);
            setScriptButtonsEnabled(false);
            return;
        }
        ScriptManager.State st = lastState;
        if (!st.canRead) {
            int color = st.label.contains("授权") ? C_WARN : C_MUTED;
            showScriptStatus(st.label, st.detail, color, animate);
            setScriptButtonsEnabled(!scriptBusy);
            return;
        }
        if (st.needRepair) {
            showScriptStatus("需要修复客户端", st.detail, C_WARN, animate);
            setScriptButtonsEnabled(!scriptBusy);
            return;
        }
        switch (st.verdict) {
            case ScriptStore.C_PATCHED:
                showScriptStatus(st.fps + " 帧补丁版",
                        "上限 " + st.fps + " 帧 · 高 / 节能两档保持不变", C_ACCENT, animate);
                break;
            case ScriptStore.C_PATCHED_STALE:
                showScriptStatus(st.fps + " 帧补丁版（已过期）",
                        "蛋仔脚本已热更；当前补丁版可能已过期，建议重新载入 " + selectedFps + " 帧", C_WARN, animate);
                break;
            case ScriptStore.C_ORIGINAL:
                showScriptStatus("原版", "未打补丁 · 可安全载入 " + selectedFps + " 帧", C_OK, animate);
                break;
            case ScriptStore.C_BASE_NEW_VERSION:
                showScriptStatus("原版（已更新）", "蛋仔客户端已热更；重新载入时会备份新的原版", C_OK, animate);
                break;
            case ScriptStore.C_NO_LEDGER:
                showScriptStatus("尚未建立账本", "当前像是原版脚本；首次载入时会保存两份备份并建立账本", C_MUTED, animate);
                break;
            case ScriptStore.C_MISSING:
                showScriptStatus("未找到脚本", ScriptStore.REPAIR_HINT, C_WARN, animate);
                break;
            default:
                showScriptStatus("未知（脚本已变化）", st.detail, C_WARN, animate);
                break;
        }
        setScriptButtonsEnabled(!scriptBusy);
    }

    private void applyButtonEnabled(final TextView btn, final boolean enabled, final boolean primary) {
        if (btn == null) return;
        Boolean last = scriptBtnEnabledStyle.get(btn);
        boolean changed = last == null || last.booleanValue() != enabled;
        btn.setEnabled(enabled);
        if (!changed) return;
        scriptBtnEnabledStyle.put(btn, enabled);

        final int toText = enabled ? (primary ? C_ACCENT_FG : C_ACCENT) : C_MUTED;
        final int toBg = enabled ? (primary ? C_ACCENT : C_TONAL) : C_BG2;
        final int toStroke = enabled ? (primary ? 0 : C_BORDER) : C_BORDER;

        ValueAnimator old = scriptBtnAnimators.get(btn);
        if (old != null) { try { old.cancel(); } catch (Throwable ignored) {} }

        if (last == null) {
            btn.setTextColor(toText);
            btn.setBackground(bg(toBg, 12, toStroke));
            btn.setAlpha(enabled ? 1f : 0.55f);
            btn.setScaleX(enabled ? 1f : 0.985f);
            btn.setScaleY(enabled ? 1f : 0.985f);
            return;
        }

        final int fromText = btn.getCurrentTextColor();
        final int fromBg = buttonBgColor(btn, toBg);
        final GradientDrawable target = bg(toBg, 12, toStroke);
        btn.setBackground(target);
        btn.animate().cancel();
        btn.animate().alpha(enabled ? 1f : 0.55f)
                .scaleX(enabled ? 1f : 0.985f)
                .scaleY(enabled ? 1f : 0.985f)
                .setDuration(enabled ? 260 : 300)
                .setInterpolator(EMPH).start();

        final ArgbEvaluator ev = new ArgbEvaluator();
        ValueAnimator va = ValueAnimator.ofFloat(0f, 1f);
        va.setDuration(260);
        va.setInterpolator(EMPH);
        va.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float f = a.getAnimatedFraction();
                target.setColor((Integer) ev.evaluate(f, fromBg, toBg));
                btn.setTextColor((Integer) ev.evaluate(f, fromText, toText));
            }
        });
        scriptBtnAnimators.put(btn, va);
        va.start();
    }

    private int buttonBgColor(TextView btn, int fallback) {
        try {
            Drawable d = btn.getBackground();
            if (d instanceof GradientDrawable) {
                ColorStateList c = ((GradientDrawable) d).getColor();
                if (c != null) return c.getDefaultColor();
            }
        } catch (Throwable ignored) {
        }
        return fallback;
    }

    private void setScriptButtonsEnabled(boolean enabled) {
        boolean allowed = enabled && hasPermission() && !scriptBusy
                && !ScriptManager.isRunning() && !PatchFlow.isRunning();
        applyButtonEnabled(smLoadBtn, allowed, true);
        applyButtonEnabled(smRestoreBtn, allowed, false);
    }

    private void onScriptLoadClicked() {
        if (scriptBusy || ScriptManager.isRunning() || PatchFlow.isRunning()) {
            toast("已有脚本任务在运行");
            return;
        }
        if (!hasPermission()) {
            toast("需要先让 LSPosed 生效或授权 Shizuku");
            return;
        }
        final int fps = selectedFps;
        openStatusModal("载入 " + fps + " 帧补丁？",
                buildLoadStatusRows(fps, currentDialogInfo()),
                "载入", new Runnable() {
                    @Override
                    public void run() {
                        runScript("load");
                    }
                });
    }

    private void onScriptRestoreClicked() {
        if (scriptBusy || ScriptManager.isRunning() || PatchFlow.isRunning()) {
            toast("已有脚本任务在运行");
            return;
        }
        if (!hasPermission()) {
            toast("需要先让 LSPosed 生效或授权 Shizuku");
            return;
        }
        if (lastState != null && lastState.canRead && !lastState.patched
                && (lastState.verdict == ScriptStore.C_ORIGINAL || lastState.verdict == ScriptStore.C_BASE_NEW_VERSION)) {
            toast("当前已是原版脚本，无需恢复");
            return;
        }
        if (!isLspActive()) {
            if (lastState == null || !lastState.canRead) {
                toast("需要 root 或 Shizuku 才能恢复，或先让 LSPosed 模块生效");
                return;
            }
            if (!lastState.patched) {
                if (lastState.verdict == ScriptStore.C_ORIGINAL || lastState.verdict == ScriptStore.C_BASE_NEW_VERSION) {
                    toast("当前已是原版脚本");
                } else {
                    toast(lastState.detail);
                }
                return;
            }
            if (!lastState.backupValid || !lastState.canRestore) {
                toast("原版备份与账本不一致，已拒绝恢复。请到蛋仔客户端修复客户端");
                return;
            }
        }
        openStatusModal("恢复原版脚本？",
                buildRestoreStatusRows(currentDialogInfo()),
                "恢复", new Runnable() {
                    @Override
                    public void run() {
                        runScript("restore");
                    }
                });
    }

    private static final class DialogInfo {
        boolean known;
        int verdict = -1;
        boolean stateValid;
        boolean backupValid;
        boolean auxStale;
        int fps;
    }

    /** 当前账本/备份/脚本状态：Shizuku 路径读本地检查，LSPosed 路径用模块广播回来的检查结果。 */
    private DialogInfo currentDialogInfo() {
        DialogInfo info = new DialogInfo();
        if (lastState != null && lastState.canRead) {
            info.known = true;
            info.verdict = lastState.verdict;
            info.stateValid = lastState.hasLedger;
            info.backupValid = lastState.backupValid;
            info.auxStale = lastState.auxStale;
            info.fps = lastState.fps;
            return info;
        }
        LspBridge.ActualState a = LspBridge.readActualState(this);
        if (a != null && a.hasReport()) {
            info.known = true;
            info.verdict = a.verdict;
            info.stateValid = a.stateValid;
            info.backupValid = a.backupValid;
            info.auxStale = a.auxStale;
            info.fps = a.fps;
        }
        return info;
    }

    private static String scriptStatusLabel(DialogInfo info) {
        if (!info.known) return "未知（等待模块回报）";
        switch (info.verdict) {
            case ScriptStore.C_PATCHED:
                return (info.fps > 0 ? info.fps + " 帧补丁版" : "补丁版");
            case ScriptStore.C_PATCHED_STALE:
                return (info.fps > 0 ? info.fps + " 帧补丁版" : "补丁版") + "（已过期）";
            case ScriptStore.C_ORIGINAL:
                return "原版";
            case ScriptStore.C_BASE_NEW_VERSION:
                return "原版（游戏已更新）";
            case ScriptStore.C_NO_LEDGER:
                return "尚未建立账本";
            case ScriptStore.C_REPAIR:
            case ScriptStore.C_LEDGER_LOST:
            case ScriptStore.C_UNKNOWN:
                return "异常（账本/备份不一致）";
            case ScriptStore.C_MISSING:
                return "未找到 script.npk";
            default:
                return info.fps > 0 ? info.fps + " 帧补丁版" : "未知";
        }
    }

    /** 蛋仔进程内的 LSPosed 模块监听本机端口；能连上说明进程仍在运行（后台冻结也算运行）。 */
    private static boolean isGameProcessRunning() {
        final java.util.concurrent.atomic.AtomicBoolean alive =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                java.net.Socket s = new java.net.Socket();
                try {
                    s.connect(new java.net.InetSocketAddress("127.0.0.1", PatchGuard.ALIVE_PORT), 150);
                    alive.set(true);
                } catch (Throwable ignored) {
                } finally {
                    try {
                        s.close();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "eggy165-alive-check");
        t.setDaemon(true);
        t.start();
        try {
            t.join(220);
        } catch (InterruptedException ignored) {
        }
        return alive.get();
    }

    private static String loadDialogBody(int targetFps, DialogInfo info) {
        boolean running = isGameProcessRunning();
        StringBuilder b = new StringBuilder();
        b.append(running ? "• 蛋仔派对正在运行。\n" : "• 蛋仔派对当前未运行。\n");
        if (!info.known) {
            b.append("• 本次将在写入补丁后结束蛋仔；校验不通过时不会终止。\n");
            b.append("• 已有有效备份时不会修改原版备份；首次使用或游戏更新时会备份原版。\n");
            b.append("• 账本和备份对不上时会拒绝写入并提示修复客户端。");
            return b.toString();
        }
        int v = info.verdict;
        if (v == ScriptStore.C_REPAIR || v == ScriptStore.C_LEDGER_LOST
                || v == ScriptStore.C_UNKNOWN || v == ScriptStore.C_MISSING || v < 0) {
            b.append("• 本次不会终止蛋仔，也不会写入脚本或修改备份文件。\n");
            b.append("• 账本、备份或脚本对不上，本次会拒绝写入，请先修复客户端。");
            return b.toString();
        }
        if (v == ScriptStore.C_PATCHED && !info.auxStale && info.fps == targetFps) {
            b.append("• 当前已是 ").append(targetFps).append(" 帧补丁，本次不会终止蛋仔，也不会写入脚本或修改备份文件。\n");
            b.append("• 账本、原版备份与当前补丁一致。");
        } else if (v == ScriptStore.C_PATCHED || v == ScriptStore.C_PATCHED_STALE) {
            if (running) {
                b.append("• 本次将终止蛋仔，重新打补丁完成后结束蛋仔进程。\n");
            } else {
                b.append("• 本次不会终止任何进程；打开蛋仔后会自动打补丁，完成后自动结束蛋仔并重载。\n");
            }
            b.append("• 本次将使用现有原版备份重新打 ").append(targetFps).append(" 帧补丁。\n");
            b.append("• 本次不会修改或重新创建备份文件，只复用现有原版备份。\n");
            b.append("• 账本与原版备份一致；当前补丁为 ").append(info.fps).append(" 帧")
                    .append(v == ScriptStore.C_PATCHED_STALE ? "，已过期" : "").append("。");
        } else if (v == ScriptStore.C_ORIGINAL && info.stateValid) {
            if (running) {
                b.append("• 本次将终止蛋仔，补丁写入完成后结束蛋仔进程。\n");
            } else {
                b.append("• 本次不会终止任何进程；打开蛋仔后会自动打补丁，完成后自动结束蛋仔并重载。\n");
            }
            b.append("• 本次将直接写入 ").append(targetFps).append(" 帧补丁，不会备份或修改原版备份文件。\n");
            b.append("• 账本与原版备份一致，当前脚本也与账本中的原版一致。");
        } else if (v == ScriptStore.C_ORIGINAL && !info.stateValid) {
            if (running) {
                b.append("• 本次将终止蛋仔，补丁写入完成后结束蛋仔进程。\n");
            } else {
                b.append("• 本次不会终止任何进程；打开蛋仔后会自动打补丁，完成后自动结束蛋仔并重载。\n");
            }
            b.append("• 账本已丢失，但当前脚本与原版备份一致；本次将重建账本并写入 ")
                    .append(targetFps).append(" 帧补丁。\n");
            b.append("• 本次将重新写入原版备份 .eggy_frame_unlock_orig，并重建校验账本。\n");
            b.append("• 数据一致，可以安全恢复。");
        } else if (v == ScriptStore.C_BASE_NEW_VERSION) {
            if (running) {
                b.append("• 本次将终止蛋仔，补丁写入完成后结束蛋仔进程。\n");
            } else {
                b.append("• 本次不会终止任何进程；打开蛋仔后会自动打补丁，完成后自动结束蛋仔并重载。\n");
            }
            b.append("• 游戏已更新为新原版，本次将备份新原版并写入 ").append(targetFps).append(" 帧补丁。\n");
            b.append("• 本次将更新两份原版备份，旧原版轮换到 .prev，新原版写入 .orig，同时更新账本。\n");
            b.append("• 当前脚本与账本原版基线一致，旧补丁已过期。");
        } else if (v == ScriptStore.C_NO_LEDGER) {
            if (running) {
                b.append("• 本次将终止蛋仔，补丁写入完成后结束蛋仔进程。\n");
            } else {
                b.append("• 本次不会终止任何进程；打开蛋仔后会自动打补丁，完成后自动结束蛋仔并重载。\n");
            }
            b.append("• 首次载入 ").append(targetFps).append(" 帧补丁，本次将先备份当前原版。\n");
            b.append("• 本次将新建 .eggy_frame_unlock_orig 原版备份并建立校验账本。\n");
            b.append("• 尚未建立账本（首次使用）。");
        } else {
            b.append("• 写入成功后会结束蛋仔；失败则不会终止。\n");
            b.append("• 本次将尝试载入 ").append(targetFps).append(" 帧补丁，失败时不会写入。\n");
            b.append("• 首次使用或游戏更新时会更新备份，已有有效备份时复用。\n");
            b.append("• 载入时由模块现场校验，对不上会拒绝写入。");
        }
        return b.toString();
    }

    private static String restoreDialogBody(DialogInfo info) {
        boolean running = isGameProcessRunning();
        StringBuilder b = new StringBuilder();
        b.append(running ? "• 蛋仔派对正在运行。\n" : "• 蛋仔派对当前未运行。\n");
        if (!info.known) {
            b.append(running ? "• 本次会在恢复写入后终止蛋仔；校验不通过则不会终止。\n"
                    : "• 本次不会终止任何进程。\n");
            b.append("• 本次会在校验通过后把原版备份写回 script.npk，并清除补丁缓存标记。\n");
            b.append("• 本次不会修改或重新创建备份文件，只读取 .orig 原版备份。\n");
            b.append("• 账本和备份对不上时会拒绝恢复，并提示修复客户端。");
            return b.toString();
        }
        int v = info.verdict;
        if (v == ScriptStore.C_PATCHED || v == ScriptStore.C_PATCHED_STALE) {
            if (info.backupValid) {
                b.append(running ? "• 本次将终止蛋仔，恢复完成后请重新打开蛋仔。\n"
                        : "• 本次不会终止任何进程。\n");
                b.append("• 本次将把原版备份写回 script.npk，恢复原版并清除补丁缓存标记。\n");
                b.append("• 本次不会修改或重新创建备份文件，.orig / .prev 原版备份保持不变。\n");
                b.append("• 账本与原版备份一致；当前为 ").append(info.fps).append(" 帧补丁")
                        .append(v == ScriptStore.C_PATCHED_STALE ? "，已过期" : "").append("。");
            } else {
                b.append("• 本次不会终止蛋仔，也不会写入脚本或修改或新建备份文件。\n");
                b.append("• 账本与原版备份对不上，本次会拒绝恢复，请先修复客户端。");
            }
        } else if (v == ScriptStore.C_ORIGINAL || v == ScriptStore.C_BASE_NEW_VERSION) {
            b.append("• 当前已是原版，本次不会终止蛋仔，也不会改动脚本或备份文件。\n");
            if (v == ScriptStore.C_ORIGINAL && !info.stateValid) {
                b.append("• 当前脚本与原版备份一致（原账本丢失，无需恢复）。");
            } else {
                b.append("• 当前脚本与账本中的原版一致")
                        .append(v == ScriptStore.C_BASE_NEW_VERSION ? "；游戏已更新" : "").append("。");
            }
        } else {
            b.append("• 本次不会终止蛋仔，也不会写入脚本或修改或新建备份文件。\n");
            b.append("• 账本、备份或脚本对不上，本次会拒绝恢复，请先修复客户端。");
        }
        return b.toString();
    }

    private List<StatusRow> buildLoadStatusRows(int targetFps, DialogInfo info) {
        List<StatusRow> rows = new ArrayList<>();
        rows.add(StatusRow.plain("载入后将返回模块。"));
        rows.add(StatusRow.status("当前由", shiAuthorized ? "Shizuku" : "LSPosed",
                C_ACCENT, C_ACCENT_SOFT, "进行载入", ""));
        if (isGameProcessRunning()) {
            rows.add(StatusRow.status("蛋仔派对", "正在运行", C_ACCENT, C_ACCENT_SOFT, "",
                    shiAuthorized ? "操作前会自动终止蛋仔派对。" : ""));
        } else {
            // 只有走 LSPosed 通道（Shizuku 未授权）时才需要先打开蛋仔；Shizuku 通道可直接载入。
            rows.add(StatusRow.status("蛋仔派对", "未运行", C_WARN, C_WARN_SOFT, "",
                    shiAuthorized ? "" : "请手动打开蛋仔派对。"));
        }
        if (!info.known) {
            rows.add(StatusRow.status("本次", "由模块现场判断", C_MUTED, C_TONAL, "备份文件",
                    "首次使用或游戏更新时会备份原版；已有有效备份时复用。"));
            rows.add(StatusRow.status("账本与原版备份", "待校验", C_MUTED, C_TONAL, "",
                    "对不上时会拒绝写入并提示修复客户端。"));
            return rows;
        }
        int v = info.verdict;
        if (v == ScriptStore.C_REPAIR || v == ScriptStore.C_LEDGER_LOST
                || v == ScriptStore.C_UNKNOWN || v == ScriptStore.C_MISSING || v < 0) {
            rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                    "本次不会写入脚本。"));
            if (v == ScriptStore.C_MISSING) {
                rows.add(StatusRow.status("游戏脚本", "未找到", C_DANGER, C_DANGER_SOFT, "",
                        "请先打开蛋仔完成热更后再载入。"));
            } else {
                rows.add(StatusRow.status("账本与原版备份", "对不上", C_DANGER, C_DANGER_SOFT, "",
                        "本次会拒绝写入，请先修复客户端。"));
            }
            return rows;
        }
        if (v == ScriptStore.C_PATCHED && !info.auxStale && info.fps == targetFps) {
            rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                    "当前已是 " + targetFps + " 帧补丁，不会写入脚本。"));
            rows.add(StatusRow.status("账本与原版备份", "一致", C_OK, C_OK_SOFT, "", ""));
        } else if (v == ScriptStore.C_PATCHED || v == ScriptStore.C_PATCHED_STALE) {
            rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                    "将使用现有原版备份重新打 " + targetFps + " 帧补丁。"));
            rows.add(StatusRow.status("账本与原版备份", "一致", C_OK, C_OK_SOFT, "",
                    "当前补丁为 " + info.fps + " 帧" + (v == ScriptStore.C_PATCHED_STALE ? "，已过期" : "") + "。"));
        } else if (v == ScriptStore.C_ORIGINAL && info.stateValid) {
            rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                    "将直接写入 " + targetFps + " 帧补丁。"));
            rows.add(StatusRow.status("账本与原版备份", "一致", C_OK, C_OK_SOFT, "",
                    "当前脚本也与账本中的原版一致。"));
        } else if (v == ScriptStore.C_ORIGINAL && !info.stateValid) {
            rows.add(StatusRow.status("本次", "会修改", C_WARN, C_WARN_SOFT, "备份文件",
                    "将重新写入 .eggy_frame_unlock_orig，并重建校验账本。"));
            rows.add(StatusRow.status("账本与原版备份", "一致", C_OK, C_OK_SOFT, "",
                    "原账本丢失，但当前脚本与原版备份一致，可以安全恢复。"));
        } else if (v == ScriptStore.C_BASE_NEW_VERSION) {
            rows.add(StatusRow.status("本次", "会修改", C_WARN, C_WARN_SOFT, "备份文件",
                    "旧原版轮换到 .prev，新原版写入 .orig，同时更新账本。"));
            rows.add(StatusRow.status("账本与原版备份", "一致", C_OK, C_OK_SOFT, "",
                    "旧账本和旧原版备份一致；游戏已更新，旧补丁已过期。"));
        } else if (v == ScriptStore.C_NO_LEDGER) {
            rows.add(StatusRow.status("本次", "会修改", C_WARN, C_WARN_SOFT, "备份文件",
                    "首次使用，将新建 .eggy_frame_unlock_orig 原版备份并建立校验账本。"));
            rows.add(StatusRow.status("账本与原版备份", "待建立", C_ACCENT, C_ACCENT_SOFT, "",
                    "首次使用，载入时会先备份当前原版并建立账本。"));
        } else {
            rows.add(StatusRow.status("本次", "由模块现场判断", C_MUTED, C_TONAL, "备份文件",
                    "首次使用或游戏更新时会更新备份，已有有效备份时复用。"));
            rows.add(StatusRow.status("账本与原版备份", "待校验", C_MUTED, C_TONAL, "",
                    "载入时由模块现场校验，对不上会拒绝写入。"));
        }
        return rows;
    }

    private List<StatusRow> buildRestoreStatusRows(DialogInfo info) {
        List<StatusRow> rows = new ArrayList<>();
        rows.add(StatusRow.status("当前由", shiAuthorized ? "Shizuku" : "LSPosed",
                C_ACCENT, C_ACCENT_SOFT, "进行恢复", ""));
        if (isGameProcessRunning()) {
            rows.add(StatusRow.status("蛋仔派对", "正在运行", C_ACCENT, C_ACCENT_SOFT, "",
                    shiAuthorized ? "操作前会自动终止蛋仔派对。" : ""));
        } else {
            rows.add(StatusRow.status("蛋仔派对", "未运行", C_WARN, C_WARN_SOFT, "",
                    shiAuthorized ? "" : "请手动打开蛋仔派对。"));
        }
        if (!info.known) {
            rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                    "只读取 .orig 原版备份写回 script.npk，并清除补丁缓存标记。"));
            rows.add(StatusRow.status("账本与原版备份", "待校验", C_MUTED, C_TONAL, "",
                    "对不上时会拒绝恢复并提示修复客户端。"));
            return rows;
        }
        int v = info.verdict;
        if (v == ScriptStore.C_PATCHED || v == ScriptStore.C_PATCHED_STALE) {
            if (info.backupValid) {
                rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                        "将原版备份写回 script.npk，恢复原版并清除补丁缓存标记。"));
                rows.add(StatusRow.status("账本与原版备份", "一致", C_OK, C_OK_SOFT, "",
                        "当前为 " + info.fps + " 帧补丁" + (v == ScriptStore.C_PATCHED_STALE ? "，已过期" : "") + "。"));
            } else {
                rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                        "本次不会写入脚本。"));
                rows.add(StatusRow.status("账本与原版备份", "对不上", C_DANGER, C_DANGER_SOFT, "",
                        "本次会拒绝恢复，请先修复客户端。"));
            }
        } else if (v == ScriptStore.C_ORIGINAL || v == ScriptStore.C_BASE_NEW_VERSION) {
            rows.add(StatusRow.plain("当前已是原版，无需恢复。"));
            rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                    "本次不会改动脚本。"));
            if (v == ScriptStore.C_ORIGINAL && !info.stateValid) {
                rows.add(StatusRow.status("当前脚本与原版备份", "一致", C_OK, C_OK_SOFT, "",
                        "原账本丢失，但无需恢复。"));
            } else {
                rows.add(StatusRow.status("当前脚本与账本原版", "一致", C_OK, C_OK_SOFT, "",
                        v == ScriptStore.C_BASE_NEW_VERSION ? "游戏已更新。" : ""));
            }
        } else {
            rows.add(StatusRow.status("本次", "不会修改或新建", C_OK, C_OK_SOFT, "备份文件",
                    "本次不会写入脚本。"));
            rows.add(StatusRow.status("账本与原版备份", "对不上", C_DANGER, C_DANGER_SOFT, "",
                    "本次会拒绝恢复，请先修复客户端。"));
        }
        return rows;
    }

    private void runScript(String action) {
        if (scriptBusy) return;
        if (ScriptManager.isRunning() || PatchFlow.isRunning()) {
            toast("已有修补任务在运行");
            return;
        }
        // Shizuku 优先：已授权时始终走 Shizuku；Shizuku 不可用时才回退 LSPosed。
        if (shiAuthorized) {
            runLocalScript(action);
            return;
        }
        if (isLspActive()) {
            runLspCommand(action);
            return;
        }
        toast("需要先让 LSPosed 生效或授权 Shizuku");
    }

    private void runLspCommand(final String action) {
        if (lspPreparing || scriptBusy) return;
        // 直接发送指令：蛋仔正在运行时由模块在后台线程打补丁，完成后自动结束蛋仔；
        // 蛋仔没运行时指令等下次打开执行，冷启动会把耗时的打补丁放到后台线程，不再卡启动导致闪退。
        if ("load".equals(action)) {
            loadRequestedAt = System.currentTimeMillis();
            awaitingLoadResult = true;
            loadCompletionPending = false;
        } else {
            awaitingLoadResult = false;
            loadCompletionPending = false;
        }
        sendLspCommand(action);
    }

    private void sendLspCommand(final String action) {
        boolean ok = LspBridge.sendCommand(
                "load".equals(action) ? PatchGuard.CMD_PATCH : PatchGuard.CMD_RESTORE, selectedFps);
        if (!ok) {
            scriptBusy = false;
            busyAction = null;
            awaitingLoadResult = false;
            loadCompletionPending = false;
            setScriptButtonsEnabled(true);
            toast("指令发送失败：请确认 LSPosed 模块仍生效");
            refreshScriptState();
            return;
        }
        scriptBusy = true;
        busyAction = action;
        progressTone = TONE_ACCENT;
        scriptPercent = 0;
        progressLabel = "准备…";
        progressBusyStep = false;
        setScriptButtonsEnabled(false);
        lspFallback = true;
        final boolean isLoad = "load".equals(action);
        if (isLoad) {
            // 载入：保持等待状态，进度条自动爬升，直到模块广播结果回来
            showScriptStatus("请打开蛋仔派对",
                    "正在载入 " + selectedFps + " 帧，完成后自动返回本页",
                    C_ACCENT, true);
            ui.removeCallbacks(progressCreep);
            progressToken++;
            showProgress(true);
            updateProgressViews(26, "载入 " + selectedFps + " 帧", true);
            ui.postDelayed(progressCreep, 420);
        } else {
            showScriptStatus("已发送指令",
                    "已交给 LSPosed 模块：打开蛋仔派对恢复原版（运行中会自动结束蛋仔）",
                    C_ACCENT, true);
            ui.removeCallbacks(progressCreep);
            final int token = ++progressToken;
            showProgress(true);
            updateProgressViews(26, "已交给 LSPosed 模块", false);
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (token != progressToken || !scriptBusy) return;
                    updateProgressViews(100, "指令已发送", false);
                    ui.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            if (token != progressToken || !scriptBusy) return;
                            finishScript(true, "恢复指令已发送 · 请打开蛋仔派对");
                        }
                    }, 260);
                }
            }, 520);
        }
    }

    private void runLocalScript(final String action) {
        scriptBusy = true;
        busyAction = action;
        progressTone = TONE_ACCENT;
        scriptPercent = 0;
        progressLabel = "准备…";
        progressBusyStep = false;
        setScriptButtonsEnabled(false);
        lastState = null;
        showScriptStatus("load".equals(action) ? "载入中…" : "恢复中…",
                "正在执行，请勿关闭应用", C_ACCENT, true);

        final int token = ++progressToken;
        showProgress(true);
        updateProgressViews(4, "准备…", false);
        ui.removeCallbacks(progressCreep);
        ui.postDelayed(progressCreep, 420);

        ScriptManager.Listener listener = new ScriptManager.Listener() {
            @Override
            public void onLog(final String line) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (token != progressToken) return;
                        onScriptLog(line);
                    }
                });
            }

            @Override
            public void onFinished(final boolean ok, final boolean apply, final String summary) {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (token != progressToken) return;
                        if (ok) {
                            final boolean noopRestore = summary != null && summary.contains("已是原版");
                            final boolean noopLoad = summary != null
                                    && (summary.contains("未改动") || summary.contains("已是同一帧率"));
                            final boolean noop = noopRestore || noopLoad;
                            if ("load".equals(action) && !noopLoad) {
                                // Shizuku/本地通道载入完成：不自动打开蛋仔，回 App 播放完成进度并询问是否重启。
                                ui.removeCallbacks(progressCreep);
                                stopShimmer();
                                progressTone = TONE_OK;
                                progressBusyStep = false;
                                loadResultMsg = summary == null ? "" : summary;
                                loadResultFps = selectedFps;
                                loadCompletionPending = true;
                                onSponsorSuccessfulUse();
                                if (activityResumed) showLoadCompletionProgress();
                                return;
                            }
                            ui.removeCallbacks(progressCreep);
                            progressTone = noop ? TONE_WARN : TONE_OK;
                            progressBusyStep = false;
                            scriptPercent = 100;
                            updateProgressViews(100, noop ? (noopRestore ? "已是原版" : "未改动") : "完成", false);
                            smStatus.setTextColor(noop ? C_WARN : C_OK);
                            ui.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (token != progressToken) return;
                                    finishScript(true, noop
                                            ? (noopRestore ? "当前已是原版，无需恢复" : "当前已是同一帧率，无需改动")
                                            : (apply
                                                    ? "已载入 " + selectedFps + " 帧补丁"
                                                    : "已恢复原版脚本"));
                                }
                            }, 220);
                        } else {
                            ui.removeCallbacks(progressCreep);
                            progressTone = TONE_DANGER;
                            progressBusyStep = false;
                            progressLabel = summary == null || summary.isEmpty() ? "失败" : summary;
                            smLabel.setTextColor(C_DANGER);
                            smNum.setTextColor(C_DANGER);
                            smLabel.setText(progressLabel);
                            smNum.setText("失败");
                            smFill.setBackground(bg(C_DANGER, 999, 0));
                            stopShimmer();
                            toast("失败：" + progressLabel);
                            scriptBusy = false;
                            setScriptButtonsEnabled(true);
                            ui.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (token != progressToken || scriptBusy) return;
                                    showProgress(false);
                                    refreshScriptState();
                                }
                            }, 1600);
                        }
                    }
                });
            }
        };
        if ("load".equals(action)) ScriptManager.applyAsync(this, selectedFps, listener);
        else ScriptManager.restoreAsync(listener);
    }

    private final Runnable progressCreep = new Runnable() {
        @Override
        public void run() {
            if (!scriptBusy) return;
            if (scriptPercent < 70) {
                scriptPercent = Math.min(70, scriptPercent + 1);
                updateProgressViews(scriptPercent, progressLabel, progressBusyStep);
            }
            ui.postDelayed(this, 420);
        }
    };

    private void onScriptLog(String line) {
        if (line == null) return;
        String label = null;
        int p = scriptPercent;
        boolean busyStep = progressBusyStep;
        boolean restore = "restore".equals(busyAction);
        if (line.contains("停止蛋仔")) {
            p = Math.max(p, 5); label = "停止蛋仔";
        } else if (line.contains("当前状态")) {
            p = Math.max(p, 12); label = "检查脚本";
        } else if (line.contains("备份原版")) {
            p = Math.max(p, 22); label = "备份原版";
        } else if (line.contains("复制")) {
            p = Math.max(p, 34); label = restore ? "读取原版备份" : "读取脚本";
        } else if (line.contains("打 ") && line.contains("帧补丁")) {
            p = Math.max(p, 48); label = "打 " + selectedFps + " 帧补丁"; busyStep = true;
        } else if (line.contains("写回 script.npk")) {
            p = Math.max(p, 88); label = "写回脚本"; busyStep = false;
        } else if (line.contains("写回后脚本")) {
            p = Math.max(p, 94); label = "校验写回";
        } else if (line.contains("缓存标记")) {
            p = Math.max(p, 97); label = "记录状态";
        } else if (line.contains("恢复原版") && (line.contains("写回") || line.contains("开始"))) {
            p = Math.max(p, 45); label = "写回原版"; busyStep = true;
        } else if (line.contains("写回") && restore) {
            p = Math.max(p, 45); label = "写回原版"; busyStep = true;
        } else if (line.contains("校验") && restore) {
            p = Math.max(p, 91); label = "校验原版";
        } else if (line.contains("清除") && line.contains("缓存")) {
            p = Math.max(p, 96); label = "清理标记";
        } else if (line.contains("失败") || line.contains("错误")) {
            label = line;
        }
        if (label != null) {
            scriptPercent = p;
            progressLabel = label;
            progressBusyStep = busyStep;
            updateProgressViews(scriptPercent, progressLabel, progressBusyStep);
        }
    }

    private void updateProgressViews(int percent, String label, boolean busyStep) {
        scriptPercent = percent;
        progressLabel = label;
        progressBusyStep = busyStep;
        int color = toneColor(progressTone);
        smFill.setBackground(bg(color, 999, 0));
        smFill.animate().cancel();
        smFill.animate().scaleX(Math.max(0f, Math.min(1f, percent / 100f)))
                .setDuration(320).setInterpolator(EMPH).start();
        smNum.setText(percent + "%");
        smLabel.setText(label == null ? "" : label);
        boolean failed = progressTone == TONE_DANGER;
        smNum.setTextColor(failed ? C_DANGER : C_MUTED);
        smLabel.setTextColor(failed ? C_DANGER : C_MUTED);
        if (busyStep) startShimmer(); else stopShimmer();
    }

    private android.animation.ObjectAnimator shimmerAnim;

    private void startShimmer() {
        if (smShimmer.getVisibility() == View.VISIBLE && shimmerAnim != null && shimmerAnim.isRunning()) return;
        smShimmer.setVisibility(View.VISIBLE);
        smTrack.post(new Runnable() {
            @Override
            public void run() {
                if (smTrack.getWidth() <= 0) return;
                int w = smTrack.getWidth();
                int sw = (int) (w * 0.42f);
                ViewGroup.LayoutParams lp = smShimmer.getLayoutParams();
                lp.width = sw;
                lp.height = ViewGroup.LayoutParams.MATCH_PARENT;
                smShimmer.setLayoutParams(lp);
                smShimmer.setTranslationX(-sw);
                stopShimmer();
                shimmerAnim = android.animation.ObjectAnimator.ofFloat(smShimmer,
                        "translationX", -sw, w);
                shimmerAnim.setDuration(1050);
                shimmerAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                shimmerAnim.setRepeatMode(android.animation.ValueAnimator.RESTART);
                shimmerAnim.setInterpolator(new LinearInterpolator());
                if (progressBusyStep) shimmerAnim.start();
            }
        });
    }

    private void stopShimmer() {
        if (shimmerAnim != null) {
            try { shimmerAnim.cancel(); } catch (Throwable ignored) {}
            shimmerAnim = null;
        }
        smShimmer.setVisibility(View.GONE);
    }

    private void showProgress(boolean show) {
        if (show) {
            smProgress.setVisibility(View.VISIBLE);
            smProgress.setAlpha(0f);
            smProgress.setTranslationY(dpF(6));
            smProgress.animate().alpha(1f).translationY(0f)
                    .setDuration(260).setInterpolator(EMPH).start();
        } else {
            stopShimmer();
            smProgress.animate().cancel();
            smProgress.animate().alpha(0f).translationY(dpF(4)).setDuration(200).setInterpolator(EMPH)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            if (!scriptBusy) {
                                smProgress.setVisibility(View.GONE);
                                smProgress.setAlpha(1f);
                                smProgress.setTranslationY(0f);
                            }
                        }
                    }).start();
        }
    }

    private void finishScript(boolean ok, String message) {
        ui.removeCallbacks(progressCreep);
        stopShimmer();
        scriptBusy = false;
        progressBusyStep = false;
        setScriptButtonsEnabled(true);
        if (ok) {
            progressTone = TONE_OK;
            smFill.setBackground(bg(C_OK, 999, 0));
            smFill.setScaleX(1f);
            smLabel.setTextColor(C_MUTED);
            smNum.setTextColor(C_MUTED);
            ui.postDelayed(new Runnable() {
                @Override
                public void run() {
                    progressToken++;
                    showProgress(false);
                }
            }, 160);
            String msg = message == null ? ("load".equals(busyAction) ? "已载入 " + selectedFps + " 帧补丁" : "已恢复原版脚本") : message;
            toast(msg);
            busyAction = null;
            if (!lspFallback) refreshScriptState();
        } else {
            toast("失败：" + message);
            busyAction = null;
        }
    }

    // ================================================================ 首次启动免责声明

    private void loadNoticeAck() {
        SharedPreferences sp = getSharedPreferences(NOTICE_PREF, MODE_PRIVATE);
        noticeAcked = sp.getBoolean(NOTICE_KEY, false);
    }

    private void buildNotice() {
        noticeOverlay = new FrameLayout(this);
        // 高于悬浮底栏（10dp），否则 elevation 会让底栏画在免责声明遮罩之上。
        noticeOverlay.setElevation(dpF(30));
        noticeOverlay.setBackgroundColor(0xB3142238);
        noticeOverlay.setVisibility(View.GONE);
        noticeOverlay.setClickable(true);
        noticeOverlay.setFocusable(true);
        noticeOverlay.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, android.view.MotionEvent event) {
                return true;
            }
        });
        root.addView(noticeOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        noticeScroll = new ScrollView(this);
        noticeScroll.setFillViewport(true);
        noticeScroll.setVerticalScrollBarEnabled(false);
        noticeScroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        noticeOverlay.addView(noticeScroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        wrap.setPadding(dp(20), dp(20), dp(20), dp(20));
        noticeScroll.addView(wrap, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        noticeCard = new LinearLayout(this);
        noticeCard.setOrientation(LinearLayout.VERTICAL);
        noticeCard.setBackground(bg(C_CARD, 26, C_BORDER));
        noticeCard.setElevation(dpF(10));
        noticeCard.setPadding(dp(22), dp(22), dp(22), dp(22));
        wrap.addView(noticeCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout iconBox = new FrameLayout(this);
        iconBox.setBackground(bg(C_WARN_SOFT, 13, 0));
        IconView icon = new IconView(this);
        icon.setIcon("shieldCheck", C_WARN);
        iconBox.addView(icon, new FrameLayout.LayoutParams(dp(24), dp(24), Gravity.CENTER));
        LinearLayout.LayoutParams ibp = new LinearLayout.LayoutParams(dp(44), dp(44));
        ibp.rightMargin = dp(12);
        head.addView(iconBox, ibp);

        LinearLayout titles = new LinearLayout(this);
        titles.setOrientation(LinearLayout.VERTICAL);
        titles.addView(tv("免责声明 · 风险提示", 11f, true, C_WARN));
        titles.addView(tv("使用前请阅读", 19f, true, C_TEXT));
        head.addView(titles, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        noticeCard.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        noticeCard.addView(tv("「蛋仔帧率破限」（下称「本工具」）是由个人开发者独立制作的非官方本地工具，与网易公司、蛋仔派对及其运营方、关联公司之间不存在任何合作、授权、认可或关联关系。文案中提及的游戏名称仅用于说明适用对象，不代表任何官方身份或官方背书。本工具仅供个人学习、技术研究及在本人设备上的个人娱乐使用，不得用于商业用途，不得出售、出租、二次分发、代充、代练、直播牟利，亦不得用于任何违反游戏规则或法律法规的用途。",
                11.5f, false, C_MUTED),
                lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));

        noticeSection("一、功能范围");
        noticePara("本工具仅在本机修改蛋仔派对热更脚本（script.npk）中的帧率上限及对应档位显示；不修改游戏安装包，不向游戏注入第三方外挂或作弊代码，不在游戏运行时内存中修改数值；不提供、不绕过充值、付费、实名认证、防沉迷、社交、匹配等功能；不收集、不上传任何个人信息、账号信息或游戏数据（本工具不申请网络权限，补丁与备份仅保存在本机）。");
        noticeSection("二、可能风险");
        noticePara("1. 使用本工具可能违反蛋仔派对的用户协议、服务条款或运营规则，可能导致账号被警告、限制、封禁、成绩清零或其他处罚；");
        noticePara("2. 游戏版本更新、热更覆盖或资源校验可能导致补丁失效、脚本被还原或需要重新载入；版本未适配时补丁可能失败；");
        noticePara("3. 高帧率可能增加设备发热、耗电与硬件负载，可能引起画面异常、闪烁、撕裂、卡顿、闪退等问题；");
        noticePara("4. 若脚本来源不明，或备份、账本丢失、校验不一致，本工具将拒绝写入，此时请通过蛋仔派对客户端内的「修复客户端」重新下载资源。");
        noticeSection("三、责任承担");
        noticePara("使用本工具前请自行评估风险，并自行承担由此产生的一切后果，包括但不限于账号处罚、数据丢失、设备损坏、游戏体验受影响及其他直接或间接损失。开发者不对上述风险与后果作任何保证或承担责任。若您不同意本声明或无法承担相关风险，请立即退出并卸载本工具。");
        noticeSection("四、其他");
        noticePara("本声明可能随版本更新而调整，最新内容以应用内展示为准。继续使用即视为您已阅读、理解并同意本声明的全部内容。");

        SpannableStringBuilder ackBoxText = new SpannableStringBuilder("若继续使用，请确认：" + NOTICE_PHRASE + "。");
        int start = ackBoxText.toString().indexOf(NOTICE_PHRASE);
        if (start >= 0) {
            ackBoxText.setSpan(new ForegroundColorSpan(C_ACCENT), start, start + NOTICE_PHRASE.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ackBoxText.setSpan(new StyleSpan(Typeface.BOLD), start, start + NOTICE_PHRASE.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        TextView ackBox = tv(ackBoxText.toString(), 13f, false, C_TEXT);
        ackBox.setText(ackBoxText);
        ackBox.setLineSpacing(dpF(2), 1.15f);
        ackBox.setPadding(dp(12), dp(12), dp(12), dp(12));
        ackBox.setBackground(bg(C_TONAL, 12, 0));
        noticeCard.addView(ackBox, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));

        noticeCard.addView(tv("请逐字输入确认语", 12f, false, C_MUTED),
                lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));

        // 确认语输入：上层是透明的 EditText 输入代理（保留系统输入法/粘贴），下层是 10 个方格
        noticeInputBox = new FrameLayout(this);
        noticeInputBox.setBackground(null);
        noticeInputBox.setClickable(true);
        noticeInputBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                noticeInput.requestFocus();
            }
        });

        noticeBoxes = new NoticeBoxesView(this);
        noticeBoxes.setPhrase(NOTICE_PHRASE);
        noticeInputBox.addView(noticeBoxes, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        noticeInput = new NoticeInputProxy(this);
        noticeInput.setHint("");
        noticeInput.setTextColor(Color.TRANSPARENT);
        noticeInput.setHighlightColor(Color.TRANSPARENT);
        noticeInput.setCursorVisible(false);
        noticeInput.setTextSize(16f);
        noticeInput.setTypeface(Typeface.DEFAULT);
        noticeInput.setGravity(Gravity.CENTER_VERTICAL);
        noticeInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        noticeInput.setSingleLine(true);
        noticeInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        noticeInput.setPadding(0, 0, 0, 0);
        noticeInput.setBackground(null);
        noticeInput.setContentDescription("按顺序逐字输入确认语");
        noticeInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable e) {
                if (noticeTrimming) return;
                updateNoticeReady();
                // 有的输入法结束拼音组合时只移除 composing span、不再回调 TextWatcher；稍后再复核一次
                if (noticeInput != null) {
                    noticeInput.removeCallbacks(noticeReadyCheck);
                    noticeInput.postDelayed(noticeReadyCheck, 80);
                }
            }
        });
        noticeInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == EditorInfo.IME_ACTION_DONE) {
                    attemptNoticeAck();
                    return true;
                }
                return false;
            }
        });
        noticeInputBox.addView(noticeInput, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        noticeCard.addView(noticeInputBox, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));

        noticeHint = tv("", 12f, false, C_DANGER);
        noticeHint.setVisibility(View.GONE);
        noticeCard.addView(noticeHint, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));

        noticeBtn = tv("同意并继续", 15f, true, C_ACCENT_FG);
        noticeBtn.setGravity(Gravity.CENTER);
        noticeBtn.setBackground(bg(C_ACCENT, 12, 0));
        noticeBtn.setClickable(true);
        attachPress(noticeBtn, 0.97f, true);
        noticeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                attemptNoticeAck();
            }
        });
        noticeCard.addView(noticeBtn, lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(50), 0, 14, 0, 0));

        updateNoticeReady();
    }

    private void noticeSection(String text) {
        noticeCard.addView(tv(text, 12.5f, true, C_TEXT),
                lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));
    }

    private void noticePara(String text) {
        TextView t = tv(text, 11.5f, false, C_MUTED);
        t.setLineSpacing(dpF(1.5f), 1.12f);
        noticeCard.addView(t, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 5, 0, 0));
    }

    private void updateNoticeReady() {
        if (noticeBtn == null || noticeInput == null) return;
        Editable e = noticeInput.getText();
        // 中文输入法拼音还没上屏（composing）时不校验、不标红，避免把拼音字母当错字
        if (e != null && android.view.inputmethod.BaseInputConnection.getComposingSpanStart(e) >= 0) return;
        String s = e == null ? "" : e.toString();
        // 最多 10 个字：只截断已上屏文本，不在拼音组合阶段截断
        if (s.length() > NOTICE_PHRASE.length() && e != null) {
            noticeTrimming = true;
            try {
                e.delete(NOTICE_PHRASE.length(), s.length());
            } finally {
                noticeTrimming = false;
            }
            s = e.toString();
        }
        if (noticeBoxes != null) noticeBoxes.setInput(s, true);
        updateNoticeCaret();
        boolean ready = NOTICE_PHRASE.equals(s);
        noticeBtn.setEnabled(ready);
        noticeBtn.setAlpha(ready ? 1f : 0.45f);
        boolean hasWrong = false;
        for (int i = 0; i < s.length(); i++) {
            if (i >= NOTICE_PHRASE.length() || s.charAt(i) != NOTICE_PHRASE.charAt(i)) {
                hasWrong = true;
                break;
            }
        }
        if (s.length() != noticeLastLen) {
            noticeLastLen = s.length();
            animateNoticeTyping();
        }
        if (ready && !noticeWasReady) {
            noticeWasReady = true;
            animateNoticeReady();
            hideNoticeKeyboard();
        } else if (!ready) {
            noticeWasReady = false;
        }
        if (s.length() == 0 || ready) {
            if (noticeHint.getVisibility() == View.VISIBLE) {
                noticeHint.animate().cancel();
                noticeHint.setVisibility(View.GONE);
            }
        } else {
            boolean wasVisible = noticeHint.getVisibility() == View.VISIBLE;
            noticeHint.setText(hasWrong ? "红框是错字，请删除后重新输入。" : "请继续输入完整确认语。");
            noticeHint.setTextColor(hasWrong ? C_DANGER : C_MUTED);
            if (!wasVisible) {
                noticeHint.setVisibility(View.VISIBLE);
                noticeHint.setAlpha(0f);
                noticeHint.animate().alpha(1f).setDuration(150).start();
            } else {
                noticeHint.setAlpha(1f);
            }
        }
    }

    /**
     * 把输入代理 EditText 的光标/选区起点送到方格视图：
     * 非组合输入时蓝框就是光标所在格；拼音组合中把光标映射回已上屏文本的位置，蓝框不跟着拼音字母乱跑。
     */
    private void updateNoticeCaret() {
        if (noticeInput == null || noticeBoxes == null) return;
        Editable e = noticeInput.getText();
        if (e == null) {
            noticeBoxes.setCaret(0);
            return;
        }
        int pos = noticeInput.getSelectionStart();
        if (pos < 0) pos = e.length();
        int compStart = android.view.inputmethod.BaseInputConnection.getComposingSpanStart(e);
        int compEnd = android.view.inputmethod.BaseInputConnection.getComposingSpanEnd(e);
        if (compStart >= 0 && compEnd >= compStart) {
            if (pos > compEnd) pos -= (compEnd - compStart);
            else if (pos >= compStart) pos = compStart;
        }
        noticeBoxes.setCaret(pos);
    }

    /** 代理输入框：光标或选区移动时同步蓝框（不依赖文本是否变化） */
    private class NoticeInputProxy extends EditText {
        NoticeInputProxy(Context context) {
            super(context);
        }

        @Override
        protected void onSelectionChanged(int selStart, int selEnd) {
            super.onSelectionChanged(selStart, selEnd);
            if (noticeInput == this) updateNoticeCaret();
        }
    }

    /** 每敲/删一个字：方格整体轻微回弹（demo .notice-input-wrap.is-typing） */
    private void animateNoticeTyping() {
        if (noticeBoxes == null) return;
        noticeBoxes.animate().cancel();
        noticeBoxes.setScaleX(0.985f);
        noticeBoxes.setScaleY(0.985f);
        noticeBoxes.setAlpha(0.72f);
        noticeBoxes.animate().scaleX(1.025f).scaleY(1.025f).alpha(1f)
                .setDuration(100).setInterpolator(EMPH)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        if (noticeBoxes == null) return;
                        noticeBoxes.animate().scaleX(1f).scaleY(1f)
                                .setDuration(70).setInterpolator(SPRING).start();
                    }
                }).start();
    }

    /** 确认语输入完整且正确后直接收起输入法。 */
    private void hideNoticeKeyboard() {
        try {
            android.view.inputmethod.InputMethodManager imm =
                    (android.view.inputmethod.InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null && noticeInput != null) {
                imm.hideSoftInputFromWindow(noticeInput.getWindowToken(), 0);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 显示模块回传的载入/恢复结果：失败必弹原因提示；成功但重建过账本也提示一次；
     * 普通成功只更新状态胶囊，不打扰用户。
     */
    private void showPendingScriptResult() {
        if (modalOverlay == null) return;
        SharedPreferences sp = getSharedPreferences(PatchGuard.STATUS_STORE, MODE_PRIVATE);
        long at = sp.getLong(PatchGuard.KEY_RESULT_AT, 0L);
        if (at <= 0L) return;
        long shown = sp.getLong(PatchGuard.KEY_RESULT_SHOWN_AT, 0L);
        if (at <= shown) return;
        boolean ok = sp.getBoolean(PatchGuard.KEY_RESULT_OK, false);
        int fps = sp.getInt(PatchGuard.KEY_RESULT_FPS, 0);
        String cmd = sp.getString(PatchGuard.KEY_RESULT_CMD, "");
        String msg = sp.getString(PatchGuard.KEY_RESULT_MSG, "");
        sp.edit().putLong(PatchGuard.KEY_RESULT_SHOWN_AT, at).apply();
        boolean ledgerPrompt = msg.contains("账本") || msg.contains("重建");
        if (ok && !ledgerPrompt) return;
        String title;
        String base = msg == null ? "" : msg;
        String body;
        if (ok) {
            title = PatchGuard.CMD_RESTORE.equals(cmd)
                    ? "已恢复原版"
                    : "已载入 " + (fps > 0 ? fps + " 帧" : "补丁");
            body = base + "\n\n处理结果：原账本丢失，已按当前脚本与原版备份自动重建账本，后续可以正常载入/恢复。";
        } else if (PatchGuard.CMD_RESTORE.equals(cmd)) {
            title = "恢复原版失败";
            body = base + "\n\n解决方案：" + solutionForFailure(base);
        } else {
            title = "载入 " + (fps > 0 ? fps + " 帧" : "补丁") + "失败";
            body = base + "\n\n解决方案：" + solutionForFailure(base);
        }
        openModal(title, body, "知道了", null);
        modalCancel.setVisibility(View.GONE);
    }

    private static String solutionForFailure(String msg) {
        if (msg != null && (msg.contains("修复客户端") || msg.contains("账本丢失")
                || msg.contains("账本与备份不一致") || msg.contains("备份缺失")
                || msg.contains("不是干净的原版") || msg.contains("未知脚本"))) {
            return "在蛋仔派对「设置 → 修复客户端」重新下载资源，完成后重新打开蛋仔，再回到本工具载入/恢复。";
        }
        if (msg != null && msg.contains("不支持")) {
            return "请在本工具里重新选择 185 / 165 / 144 / 120 / 90 帧后再载入。";
        }
        return "重新打开蛋仔后再试一次；如果仍然失败，请在蛋仔客户端「设置 → 修复客户端」重新下载资源，然后回来再载入/恢复。";
    }

    /**
     * 处理模块回传的指令结果。载入成功且仍在等本次载入时：
     * 回到 App 后先让进度条走到 100%，再弹 10 秒倒计时的「是否重启蛋仔」确认框；
     * 只有用户点「重启蛋仔」才打开蛋仔，超时/取消都不自动打开。
     */
    private void handleLspCommandResult() {
        SharedPreferences sp = getSharedPreferences(PatchGuard.STATUS_STORE, MODE_PRIVATE);
        long at = sp.getLong(PatchGuard.KEY_RESULT_AT, 0L);
        if (at <= 0L || at <= lastHandledResultAt) return;
        boolean ok = sp.getBoolean(PatchGuard.KEY_RESULT_OK, false);
        String cmd = sp.getString(PatchGuard.KEY_RESULT_CMD, "");
        int fps = sp.getInt(PatchGuard.KEY_RESULT_FPS, 0);
        String msg = sp.getString(PatchGuard.KEY_RESULT_MSG, "");
        if (awaitingLoadResult && loadRequestedAt > 0L && at >= loadRequestedAt
                && PatchGuard.CMD_PATCH.equals(cmd)) {
            lastHandledResultAt = at;
            awaitingLoadResult = false;
            if (ok) {
                sp.edit().putLong(PatchGuard.KEY_RESULT_SHOWN_AT, at).apply();
                loadResultMsg = msg == null ? "" : msg;
                loadResultFps = fps > 0 ? fps : selectedFps;
                loadCompletionPending = true;
                boolean noopLsp = msg != null && (msg.contains("无需重复载入")
                        || msg.contains("未改动") || msg.contains("已是同一帧率"));
                if (!noopLsp) onSponsorSuccessfulUse();
                if (activityResumed) showLoadCompletionProgress();
            } else {
                ui.removeCallbacks(progressCreep);
                scriptBusy = false;
                busyAction = null;
                progressTone = TONE_DANGER;
                progressBusyStep = false;
                stopShimmer();
                updateProgressViews(Math.max(scriptPercent, 26), "载入失败", false);
                setScriptButtonsEnabled(true);
                refreshScriptState();
                showPendingScriptResult();
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!scriptBusy) showProgress(false);
                    }
                }, 700L);
            }
            return;
        }
        lastHandledResultAt = at;
        showPendingScriptResult();
    }

    /** 回到 App 后进度条从当前位置走到 100%，结束后弹是否重启蛋仔的确认框。 */
    private void showLoadCompletionProgress() {
        if (!activityResumed || loadCompletionAnimating) return;
        loadCompletionAnimating = true;
        loadCompletionFlowActive = true;
        loadCompletionPending = false;
        ui.removeCallbacks(progressCreep);
        stopShimmer();
        scriptBusy = true;
        busyAction = "load";
        progressTone = TONE_OK;
        progressBusyStep = false;
        showProgress(true);
        final int token = ++progressToken;
        final int startPct = Math.max(scriptPercent, 26);
        ValueAnimator anim = ValueAnimator.ofFloat(startPct, 100f);
        anim.setDuration(650L);
        anim.setInterpolator(EMPH);
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                if (token != progressToken) return;
                int pct = Math.round((Float) a.getAnimatedValue());
                updateProgressViews(pct, "载入完成", false);
            }
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                if (token != progressToken) return;
                loadCompletionAnimating = false;
                updateProgressViews(100, "载入完成", false);
                scriptBusy = false;
                busyAction = null;
                progressBusyStep = false;
                setScriptButtonsEnabled(true);
                refreshScriptState();
                if (!activityResumed) {
                    loadCompletionPending = true;
                    return;
                }
                ui.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (token != progressToken) return;
                        if (!activityResumed) {
                            loadCompletionPending = true;
                            return;
                        }
                        showProgress(false);
                        ui.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (token == progressToken && activityResumed) {
                                    showRestartConfirmDialog(loadResultFps, loadResultMsg);
                                }
                            }
                        }, 180L);
                    }
                }, 220L);
            }
        });
        anim.start();
    }

    /** 载入完成后询问是否重启蛋仔，10 秒倒计时内不确认就不打开。 */
    private void showRestartConfirmDialog(final int fps, final String msg) {
        if (!activityResumed) {
            loadCompletionPending = true;
            return;
        }
        String base = "已载入 " + (fps > 0 ? fps + " 帧" : "补丁") + "。";
        if (msg != null && (msg.contains("账本") || msg.contains("重建"))) {
            base = base + "\n" + msg;
        }
        String body = base + "\n\n是否立即启动蛋仔使新帧率生效？\n10 秒后自动关闭，不会打开蛋仔。";
        openModal("载入完成，是否启动蛋仔？", body, "启动蛋仔", new Runnable() {
            @Override
            public void run() {
                launchGameAfterLoad();
            }
        });
        // 倒计时结束的结果是“不启动”，所以倒计时放在「暂不启动」按钮上。
        modalCancel.setText("暂不启动（10）");
        restartPromptActive = true;
        restartCountdown = 10;
        ui.removeCallbacks(restartCountdownTask);
        ui.postDelayed(restartCountdownTask, 1000L);
    }

    private final Runnable restartCountdownTask = new Runnable() {
        @Override
        public void run() {
            if (!restartPromptActive) return;
            if (modalOverlay == null || modalOverlay.getVisibility() != View.VISIBLE || pendingAction == null) {
                restartPromptActive = false;
                return;
            }
            restartCountdown--;
            if (restartCountdown <= 0) {
                closeModal();
                return;
            }
            modalCancel.setText("暂不启动（" + restartCountdown + "）");
            ui.postDelayed(this, 1000L);
        }
    };

    private void stopRestartCountdown() {
        restartPromptActive = false;
        restartCountdown = 0;
        ui.removeCallbacks(restartCountdownTask);
    }

    private void launchGameAfterLoad() {
        try {
            Intent launch = getPackageManager().getLaunchIntentForPackage(GAME_PKG);
            if (launch != null) {
                launch.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
                startActivity(launch);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 输入完全匹配时：同意按钮弹入（对齐 demo noticeBtnPop） */
    private void animateNoticeReady() {
        if (noticeBtn != null) {
            noticeBtn.animate().cancel();
            noticeBtn.setScaleX(0.92f);
            noticeBtn.setScaleY(0.92f);
            noticeBtn.setAlpha(0.4f);
            noticeBtn.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(340).setInterpolator(SPRING).start();
        }
    }

    private void shakeNoticeInput() {
        if (noticeBoxes != null) noticeBoxes.shakeAll();
    }

    private void attemptNoticeAck() {
        if (noticeInput == null || noticeBtn == null) return;
        Editable editing = noticeInput.getText();
        if (editing != null && android.view.inputmethod.BaseInputConnection.getComposingSpanStart(editing) >= 0) return;
        String s = editing == null ? "" : editing.toString();
        if (!NOTICE_PHRASE.equals(s)) {
            updateNoticeReady();
            if (noticeHint != null) {
                noticeHint.setVisibility(View.VISIBLE);
                noticeHint.setAlpha(0f);
                noticeHint.animate().alpha(1f).setDuration(150).start();
            }
            shakeNoticeInput();
            toast("确认语有误，请核对后重新输入");
            return;
        }
        noticeAcked = true;
        try {
            getSharedPreferences(NOTICE_PREF, MODE_PRIVATE).edit().putBoolean(NOTICE_KEY, true).apply();
        } catch (Throwable ignored) {
        }
        noticeInputBox.animate().scaleX(1.02f).scaleY(1.02f).setDuration(120).setInterpolator(EMPH)
                .withEndAction(new Runnable() {
                    @Override public void run() {
                        noticeInputBox.animate().scaleX(1f).scaleY(1f).setDuration(160)
                                .setInterpolator(EMPH).start();
                    }
                }).start();
        hideNotice();
        autoPickDefaultTab();
        setScriptButtonsEnabled(!scriptBusy);
        toast("已确认风险提示");
        if (!maybeShowUpdateChangelogOnLaunch()) checkUpdate(true);
    }

    private void showNotice() {
        if (noticeOverlay == null || noticeCard == null) return;
        if (noticeInput != null) noticeInput.setText("");
        if (noticeBoxes != null) noticeBoxes.reset();
        noticeOverlay.animate().cancel();
        noticeCard.animate().cancel();
        noticeOverlay.setVisibility(View.VISIBLE);
        // 打开声明时从最上方开始；不要自动聚焦底部输入框，否则系统会把长卡片滚到输入框位置
        if (noticeScroll != null) {
            noticeScroll.scrollTo(0, 0);
            noticeScroll.post(new Runnable() {
                @Override
                public void run() {
                    if (noticeScroll != null) noticeScroll.scrollTo(0, 0);
                }
            });
        }
        if (noticeBoxes != null) noticeBoxes.setCaretBlinking(true);
        noticeOverlay.setAlpha(0f);
        noticeOverlay.animate().alpha(1f).setDuration(220).setInterpolator(EMPH).start();
        noticeCard.setScaleX(0.94f);
        noticeCard.setScaleY(0.94f);
        noticeCard.setTranslationY(dpF(14));
        noticeCard.animate().scaleX(1f).scaleY(1f).translationY(0f).setDuration(300).setInterpolator(SPRING).start();
        if (noticeInput != null) {
            noticeInput.setAlpha(1f);
            noticeInput.setScaleX(1f);
            noticeInput.setScaleY(1f);
        }
        if (noticeInputBox != null) {
            noticeInputBox.setScaleX(1f);
            noticeInputBox.setScaleY(1f);
            noticeInputBox.setTranslationY(0f);
        }
        noticeLastLen = -1;
        noticeWasReady = false;
        updateNoticeReady();
    }

    private void hideNotice() {
        if (noticeOverlay == null) return;
        if (noticeBoxes != null) noticeBoxes.setCaretBlinking(false);
        noticeOverlay.animate().cancel();
        noticeCard.animate().cancel();
        noticeOverlay.animate().alpha(0f).setDuration(180).setInterpolator(EMPH)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (noticeAcked) noticeOverlay.setVisibility(View.GONE);
                    }
                }).start();
        noticeCard.animate().scaleX(0.94f).scaleY(0.94f).translationY(dpF(10)).setDuration(180).setInterpolator(EMPH).start();
    }

    // ================================================================ 确认弹窗

    private void buildModal() {
        modalOverlay = new FrameLayout(this);
        modalOverlay.setElevation(dpF(20));
        modalOverlay.setBackgroundColor(0x80101826);
        modalOverlay.setVisibility(View.GONE);
        modalOverlay.setAlpha(0f);
        modalOverlay.setClickable(true);
        // 点空白遮罩可取消；但打开后的 350ms 内忽略点击，避免弹窗刚出现就被误触/残余触摸闪掉。
        modalOverlay.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (android.os.SystemClock.uptimeMillis() - modalOpenedAt < 350L) return;
                closeModal();
            }
        });
        root.addView(modalOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        modalCard = new LinearLayout(this);
        modalCard.setOrientation(LinearLayout.VERTICAL);
        modalCard.setBackground(bg(C_CARD, 22, C_BORDER));
        modalCard.setElevation(dpF(8));
        modalCard.setPadding(dp(18), dp(18), dp(18), dp(18));
        modalCard.setClickable(true);
        modalOverlay.addView(modalCard, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER));
        modalOverlay.setPadding(dp(22), dp(22), dp(22), dp(22));

        modalTitle = tv("", 16f, true, C_TEXT);
        modalCard.addView(modalTitle);
        modalBody = tv("", 12.5f, false, C_MUTED);
        modalBody.setLineSpacing(dpF(2), 1.15f);
        modalCard.addView(modalBody, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 7, 0, 0));
        modalStatusList = new LinearLayout(this);
        modalStatusList.setOrientation(LinearLayout.VERTICAL);
        modalStatusList.setVisibility(View.GONE);
        modalCard.addView(modalStatusList, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 7, 0, 0));

        // 更新日志：默认收起 3 行，点「展开更新日志」后固定高度可滑动，再点收起。
        modalChangelogBox = new LinearLayout(this);
        modalChangelogBox.setOrientation(LinearLayout.VERTICAL);
        modalChangelogBox.setVisibility(View.GONE);
        modalChangelogIntro = tv("", 12f, false, C_MUTED);
        modalChangelogIntro.setLineSpacing(dpF(2), 1.12f);
        modalChangelogIntro.setVisibility(View.GONE);
        modalChangelogBox.addView(modalChangelogIntro, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 7, 0, 0));
        modalChangelogScroll = new ScrollView(this);
        modalChangelogScroll.setVerticalScrollBarEnabled(true);
        modalChangelogScroll.setScrollbarFadingEnabled(false);
        modalChangelogText = tv("", 12.5f, false, C_MUTED);
        modalChangelogText.setLineSpacing(dpF(2), 1.15f);
        modalChangelogScroll.addView(modalChangelogText, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        modalChangelogBox.addView(modalChangelogScroll, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 7, 0, 0));
        modalChangelogToggle = tv("展开更新日志", 12.5f, true, C_ACCENT);
        modalChangelogToggle.setGravity(Gravity.CENTER);
        modalChangelogToggle.setPadding(dp(8), dp(9), dp(8), dp(9));
        modalChangelogToggle.setClickable(true);
        attachPress(modalChangelogToggle, 0.98f, false);
        modalChangelogToggle.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                setChangelogExpanded(!modalChangelogExpanded);
            }
        });
        modalChangelogBox.addView(modalChangelogToggle, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 2, 0, 0));
        modalCard.addView(modalChangelogBox, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 0, 0, 0));

        dlBox = new LinearLayout(this);
        dlBox.setOrientation(LinearLayout.VERTICAL);
        dlBox.setVisibility(View.GONE);
        dlProgress = new DownloadProgressView(this);
        dlBox.addView(dlProgress, lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(10), 0, 14, 0, 0));
        LinearLayout dlRow = new LinearLayout(this);
        dlRow.setOrientation(LinearLayout.HORIZONTAL);
        dlPercent = tv("0%", 22f, true, C_TEXT);
        dlStats = tv("", 11.5f, false, C_MUTED);
        dlStats.setGravity(Gravity.RIGHT);
        dlRow.addView(dlPercent, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
        dlRow.addView(dlStats, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        dlBox.addView(dlRow, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        modalCard.addView(dlBox);

        // 自愿赞助提醒（独立内容区；打开时隐藏默认标题/正文/按钮）
        modalReminderBox = new LinearLayout(this);
        modalReminderBox.setOrientation(LinearLayout.VERTICAL);
        modalReminderBox.setVisibility(View.GONE);

        LinearLayout hero = new LinearLayout(this);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setGravity(Gravity.CENTER_HORIZONTAL);
        hero.setBackground(bg(C_CARD, 20, C_BORDER));
        hero.setElevation(dpF(0.6f));
        hero.setPadding(dp(12), dp(14), dp(12), dp(13));
        FrameLayout heartBox = new FrameLayout(this);
        IconView heart = new IconView(this);
        heart.setIcon("heart", 0xFFD4A017);
        heartBox.addView(heart, new FrameLayout.LayoutParams(dp(40), dp(40), Gravity.CENTER));
        hero.addView(heartBox, new LinearLayout.LayoutParams(dp(40), dp(40)));
        TextView rTitle = tv("让这个项目继续走下去", 19f, true, C_TEXT);
        rTitle.setGravity(Gravity.CENTER);
        hero.addView(rTitle, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 7, 0, 0));
        TextView rSub = tv("Eggy Frame Unlock 是一个独立开发项目。", 12f, false, C_MUTED);
        rSub.setGravity(Gravity.CENTER);
        hero.addView(rSub, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 5, 0, 0));
        modalReminderBox.addView(hero, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout infoCard = new LinearLayout(this);
        infoCard.setOrientation(LinearLayout.VERTICAL);
        infoCard.setBackground(bg(C_TONAL, 16, C_BORDER));
        infoCard.setPadding(dp(13), dp(12), dp(13), dp(12));
        LinearLayout infoHead = new LinearLayout(this);
        infoHead.setOrientation(LinearLayout.HORIZONTAL);
        infoHead.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout clockBox = new FrameLayout(this);
        clockBox.setBackground(bg(C_CARD, 9, 0));
        clockBox.setElevation(dpF(0.6f));
        IconView clock = new IconView(this);
        clock.setIcon("clock", C_ACCENT);
        clockBox.addView(clock, new FrameLayout.LayoutParams(dp(16), dp(16), Gravity.CENTER));
        infoHead.addView(clockBox, new LinearLayout.LayoutParams(dp(28), dp(28)));
        TextView infoLead = tv("每一次更新，都需要投入时间。", 13.5f, true, C_TEXT);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        ilp.leftMargin = dp(9);
        infoHead.addView(infoLead, ilp);
        infoCard.addView(infoHead);
        TextView infoLine1 = tv("兼容性测试、问题修复、设备适配，都需要持续维护。", 12f, false, C_MUTED);
        infoLine1.setLineSpacing(dpF(1.5f), 1.15f);
        infoCard.addView(infoLine1, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));
        TextView infoLine2 = tv("如果它曾经帮到你，希望你能给开发者一点支持。", 12f, false, C_TEXT);
        infoLine2.setLineSpacing(dpF(1.5f), 1.15f);
        infoCard.addView(infoLine2, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 6, 0, 0));
        modalReminderBox.addView(infoCard, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));

        LinearLayout amountCard = new LinearLayout(this);
        amountCard.setOrientation(LinearLayout.VERTICAL);
        amountCard.setGravity(Gravity.CENTER_HORIZONTAL);
        amountCard.setBackground(bg(C_WARN_SOFT, 16, C_BORDER));
        amountCard.setPadding(dp(12), dp(14), dp(12), dp(12));
        TextView price = tv("¥10", 28f, true, C_TEXT);
        price.setGravity(Gravity.CENTER);
        amountCard.addView(price, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        TextView priceNote = tv("一次性自愿支持，不是购买软件功能。", 11.5f, false, C_MUTED);
        priceNote.setGravity(Gravity.CENTER);
        amountCard.addView(priceNote, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 4, 0, 0));
        modalReminderBox.addView(amountCard, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 8, 0, 0));

        TextView supportBtn = tv("💗 支持独立开发者", 14f, true, C_ACCENT_FG);
        supportBtn.setGravity(Gravity.CENTER);
        supportBtn.setClickable(true);
        supportBtn.setFocusable(true);
        supportBtn.setBackground(bg(C_ACCENT, 12, 0));
        supportBtn.setElevation(dpF(2));
        attachPress(supportBtn, 0.975f, true);
        supportBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (android.os.SystemClock.uptimeMillis() - modalOpenedAt < 350L) return;
                closeModal();
                setPage(true);
            }
        });
        modalReminderBox.addView(supportBtn, lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(48), 0, 12, 0, 0));

        TextView laterBtn = tv("暂时不了，继续免费使用", 12.5f, false, C_MUTED);
        laterBtn.setGravity(Gravity.CENTER);
        laterBtn.setClickable(true);
        laterBtn.setFocusable(true);
        laterBtn.setPadding(dp(8), dp(11), dp(8), dp(6));
        attachPress(laterBtn, 0.97f, false);
        laterBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (android.os.SystemClock.uptimeMillis() - modalOpenedAt < 350L) return;
                closeModal();
            }
        });
        modalReminderBox.addView(laterBtn, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        modalCard.addView(modalReminderBox, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        modalActions = new LinearLayout(this);
        modalActions.setOrientation(LinearLayout.HORIZONTAL);
        modalActions.setLayoutParams(lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 0, 16, 0, 0));
        modalCancel = tv("取消", 14f, true, C_TEXT);
        modalCancel.setGravity(Gravity.CENTER);
        modalCancel.setBackground(bg(C_CARD, 12, C_BORDER));
        modalCancel.setClickable(true);
        attachPress(modalCancel, 0.97f, false);
        modalCancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (android.os.SystemClock.uptimeMillis() - modalOpenedAt < 350L) return;
                closeModal();
            }
        });
        // 下载弹窗里「停止下载」复用 modalOk，由 dlModalMode 区分。
        modalOk = tv("继续", 14f, true, C_ACCENT_FG);
        modalOk.setGravity(Gravity.CENTER);
        modalOk.setBackground(bg(C_ACCENT, 12, 0));
        modalOk.setClickable(true);
        attachPress(modalOk, 0.97f, true);
        modalOk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (android.os.SystemClock.uptimeMillis() - modalOpenedAt < 350L) return;
                if (dlModalMode) {
                    cancelApkDownload();
                    return;
                }
                final Runnable cb = pendingAction;
                closeModal();
                if (cb != null) cb.run();
            }
        });
        LinearLayout.LayoutParams c1 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        c1.rightMargin = dp(4);
        LinearLayout.LayoutParams c2 = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f);
        c2.leftMargin = dp(4);
        modalActions.addView(modalCancel, c1);
        modalActions.addView(modalOk, c2);
        modalCard.addView(modalActions);
    }

    private void resetModalForStandard() {
        if (modalReminderBox != null) modalReminderBox.setVisibility(View.GONE);
        if (modalActions != null) modalActions.setVisibility(View.VISIBLE);
        modalTitle.setVisibility(View.VISIBLE);
        modalCard.setBackground(bg(C_CARD, 22, C_BORDER));
    }

    private void openModal(String title, String body, String okText, Runnable onOk) {
        stopRestartCountdown();
        resetModalForStandard();
        statusRowsToken++;
        dlModalMode = false;
        modalOverlay.animate().cancel();
        modalCard.animate().cancel();
        modalGen++;
        modalOpenedAt = android.os.SystemClock.uptimeMillis();
        pendingAction = onOk;
        modalTitle.setText(title);
        if (modalStatusList != null) {
            modalStatusList.removeAllViews();
            modalStatusList.setVisibility(View.GONE);
        }
        if (modalChangelogBox != null) {
            modalChangelogBox.setVisibility(View.GONE);
            modalChangelogExpanded = false;
        }
        modalBody.setVisibility(View.VISIBLE);
        modalBody.setText(body);
        modalCancel.setText("取消");
        modalCancel.setVisibility(View.VISIBLE);
        modalOk.setText(okText);
        modalOk.setVisibility(View.VISIBLE);
        if (dlBox != null) dlBox.setVisibility(View.GONE);
        if (dlProgress != null) dlProgress.setActive(false);
        animateModalIn();
    }

    /** 带彩色状态胶囊的弹窗：内容逐条错峰弹入。 */
    private void openStatusModal(String title, List<StatusRow> rows, String okText, Runnable onOk) {
        stopRestartCountdown();
        resetModalForStandard();
        dlModalMode = false;
        modalOverlay.animate().cancel();
        modalCard.animate().cancel();
        modalGen++;
        modalOpenedAt = android.os.SystemClock.uptimeMillis();
        pendingAction = onOk;
        modalTitle.setText(title);
        modalBody.setVisibility(View.GONE);
        if (modalChangelogBox != null) {
            modalChangelogBox.setVisibility(View.GONE);
            modalChangelogExpanded = false;
        }
        modalCancel.setText("取消");
        modalCancel.setVisibility(View.VISIBLE);
        modalOk.setText(okText);
        modalOk.setVisibility(View.VISIBLE);
        if (dlBox != null) dlBox.setVisibility(View.GONE);
        if (dlProgress != null) dlProgress.setActive(false);
        populateStatusRows(rows);
        animateModalIn();
    }

    /** 弹出自愿赞助提醒：所有退出方式都算暂不支持，7 天冷却已在 consumeReminder 里写定。 */
    private void openSponsorReminderModal() {
        if (scriptBusy) return;
        stopRestartCountdown();
        dlModalMode = false;
        modalOverlay.animate().cancel();
        modalCard.animate().cancel();
        modalGen++;
        modalOpenedAt = android.os.SystemClock.uptimeMillis();
        pendingAction = null;
        modalTitle.setVisibility(View.GONE);
        modalBody.setVisibility(View.GONE);
        if (modalStatusList != null) {
            modalStatusList.removeAllViews();
            modalStatusList.setVisibility(View.GONE);
        }
        if (modalChangelogBox != null) {
            modalChangelogBox.setVisibility(View.GONE);
            modalChangelogExpanded = false;
        }
        if (dlBox != null) dlBox.setVisibility(View.GONE);
        if (dlProgress != null) dlProgress.setActive(false);
        modalActions.setVisibility(View.GONE);
        modalReminderBox.setVisibility(View.VISIBLE);
        modalCard.setBackground(bg(C_BG, 22, C_BORDER));
        animateModalIn();
    }

    /** 成功载入一次后调用：记账；达到条件时置 pending，等当前载入流程的弹窗结束后再尝试弹出。 */
    private void onSponsorSuccessfulUse() {
        SponsorReminder.noteSuccessfulUse(this, System.currentTimeMillis());
        ui.removeCallbacks(maybeShowSponsorRunnable);
        ui.postDelayed(maybeShowSponsorRunnable, 900L);
    }

    /** 有 pending 且此刻无其它弹窗/声明/任务时，消费 pending（设 7 天冷却）并弹出提醒。 */
    private void maybeShowSponsorReminder() {
        if (modalOverlay == null || noticeOverlay == null) return;
        if (!activityResumed) return;
        if (modalOverlay.getVisibility() == View.VISIBLE) return;
        if (noticeOverlay.getVisibility() == View.VISIBLE) return;
        if (scriptBusy || loadCompletionAnimating || loadCompletionPending || loadCompletionFlowActive || awaitingLoadResult) return;
        if (dropdownOpen) closeFpsMenu(true);
        if (!SponsorReminder.consumeReminder(this, System.currentTimeMillis())) return;
        openSponsorReminderModal();
    }

    /** 更新日志弹窗：默认收起 3 行，展开后固定高度可滑动；intro 可空。 */
    private void openChangelogModal(String title, String intro, String changelog, String okText, Runnable onOk) {
        openModal(title, "", okText, onOk);
        modalBody.setVisibility(View.GONE);
        modalChangelogBox.setVisibility(View.VISIBLE);
        if (intro != null && intro.length() > 0) {
            modalChangelogIntro.setText(intro);
            modalChangelogIntro.setVisibility(View.VISIBLE);
        } else {
            modalChangelogIntro.setVisibility(View.GONE);
        }
        String text = changelog == null ? "" : changelog.trim();
        modalChangelogText.setText(text);
        setChangelogExpanded(false);
        modalChangelogToggle.setVisibility(text.length() > 40 ? View.VISIBLE : View.GONE);
    }

    private void setChangelogExpanded(boolean expanded) {
        modalChangelogExpanded = expanded;
        if (modalChangelogText == null) return;
        ViewGroup.LayoutParams lp = modalChangelogScroll.getLayoutParams();
        if (expanded) {
            modalChangelogText.setMaxLines(Integer.MAX_VALUE);
            modalChangelogText.setEllipsize(null);
            lp.height = dp(220);
            modalChangelogToggle.setText("收起更新日志");
        } else {
            modalChangelogText.setMaxLines(3);
            modalChangelogText.setEllipsize(android.text.TextUtils.TruncateAt.END);
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            modalChangelogToggle.setText("展开更新日志");
        }
        modalChangelogScroll.setLayoutParams(lp);
        modalChangelogScroll.scrollTo(0, 0);
    }

    private void populateStatusRows(List<StatusRow> rows) {
        statusRowsToken++;
        final int token = statusRowsToken;
        modalStatusList.removeAllViews();
        modalStatusList.setVisibility(View.VISIBLE);
        final List<View> rowViews = new ArrayList<>();
        final List<View> chips = new ArrayList<>();
        for (int i = 0; i < rows.size(); i++) {
            StatusRow sr = rows.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rowLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            if (i > 0) rowLp.topMargin = dp(9);
            row.setLayoutParams(rowLp);
            TextView dot = tv("•", 12.5f, true, C_ACCENT);
            dot.setGravity(Gravity.TOP);
            row.addView(dot, new LinearLayout.LayoutParams(dp(14), ViewGroup.LayoutParams.WRAP_CONTENT));

            LinearLayout content = new LinearLayout(this);
            content.setOrientation(LinearLayout.VERTICAL);
            row.addView(content, new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
            if (sr.plain) {
                TextView t = tv(sr.text, 12.5f, false, C_TEXT);
                t.setLineSpacing(dpF(1.5f), 1.12f);
                content.addView(t, new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            } else {
                LinearLayout headerRow = new LinearLayout(this);
                headerRow.setOrientation(LinearLayout.HORIZONTAL);
                headerRow.setGravity(Gravity.CENTER_VERTICAL);
                if (sr.prefix != null && !sr.prefix.isEmpty()) {
                    headerRow.addView(tv(sr.prefix, 12.5f, false, C_MUTED));
                }
                TextView chip = tv(sr.status, 11.5f, true, sr.color);
                chip.setPadding(dp(8), dp(2), dp(8), dp(2));
                chip.setBackground(bg(sr.bgColor, 999, 0));
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (sr.prefix != null && !sr.prefix.isEmpty()) clp.leftMargin = dp(6);
                headerRow.addView(chip, clp);
                if (sr.suffix != null && !sr.suffix.isEmpty()) {
                    TextView suffix = tv(sr.suffix, 12.5f, false, C_TEXT);
                    LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                    slp.leftMargin = dp(5);
                    headerRow.addView(suffix, slp);
                }
                content.addView(headerRow);
                if (sr.detail != null && !sr.detail.isEmpty()) {
                    TextView detail = tv(sr.detail, 12f, false, C_MUTED);
                    detail.setLineSpacing(dpF(1.5f), 1.12f);
                    content.addView(detail, lpm(ViewGroup.LayoutParams.MATCH_PARENT,
                            ViewGroup.LayoutParams.WRAP_CONTENT, 0, 5, 0, 0));
                }
                row.setAlpha(0f);
                row.setTranslationY(dpF(7));
                chip.setAlpha(0f);
                chip.setScaleX(0.78f);
                chip.setScaleY(0.78f);
                chips.add(chip);
            }
            if (sr.plain) {
                row.setAlpha(0f);
                row.setTranslationY(dpF(7));
            }
            rowViews.add(row);
            modalStatusList.addView(row);
        }
        modalStatusList.post(new Runnable() {
            @Override
            public void run() {
                if (token != statusRowsToken) return;
                for (int i = 0; i < rowViews.size(); i++) {
                    View rv = rowViews.get(i);
                    rv.animate().alpha(1f).translationY(0f)
                            .setStartDelay(i * 55L).setDuration(240L).setInterpolator(EMPH).start();
                }
                for (int i = 0; i < chips.size(); i++) {
                    View chip = chips.get(i);
                    chip.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .setStartDelay(70L + i * 55L).setDuration(340L).setInterpolator(SPRING).start();
                }
            }
        });
    }

    /** 状态胶囊：plain 是普通句子，status 是“前缀 + 彩色胶囊 + 后缀 + 可选说明”。 */
    private static final class StatusRow {
        final boolean plain;
        final String text;
        final String prefix;
        final String status;
        final String suffix;
        final String detail;
        final int color;
        final int bgColor;

        private StatusRow(boolean plain, String text, String prefix, String status,
                          String suffix, String detail, int color, int bgColor) {
            this.plain = plain;
            this.text = text;
            this.prefix = prefix;
            this.status = status;
            this.suffix = suffix;
            this.detail = detail;
            this.color = color;
            this.bgColor = bgColor;
        }

        static StatusRow plain(String text) {
            return new StatusRow(true, text, null, null, null, null, 0, 0);
        }

        static StatusRow status(String prefix, String status, int color, int bgColor,
                                String suffix, String detail) {
            return new StatusRow(false, null, prefix, status, suffix, detail, color, bgColor);
        }
    }

    /** 所有弹窗共用：背景淡入 + 卡片弹性放大回弹并上浮就位。 */
    private void animateModalIn() {
        modalOverlay.setVisibility(View.VISIBLE);
        modalOverlay.setAlpha(0f);
        modalCard.setAlpha(0f);
        modalCard.setScaleX(0.86f);
        modalCard.setScaleY(0.86f);
        modalCard.setTranslationY(dpF(26));
        modalOverlay.animate().alpha(1f).setDuration(200).setInterpolator(EMPH).start();
        modalCard.animate().alpha(1f).scaleX(1f).scaleY(1f).translationY(0f)
                .setDuration(280).setInterpolator(SPRING).start();
    }

    private void closeModal() {
        stopRestartCountdown();
        pendingAction = null;
        loadCompletionFlowActive = false;
        ui.removeCallbacks(maybeShowSponsorRunnable);
        ui.postDelayed(maybeShowSponsorRunnable, 260L);
        if (modalOverlay.getVisibility() != View.VISIBLE) return;
        if (dlModalMode && dlProgress != null) dlProgress.setActive(false);
        dlModalMode = false;
        final int atClose = modalGen;
        modalOverlay.animate().cancel();
        modalCard.animate().cancel();
        modalOverlay.animate().alpha(0f).setDuration(180).setInterpolator(EMPH)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (modalGen == atClose) modalOverlay.setVisibility(View.GONE);
                    }
                }).start();
        modalCard.animate().alpha(0f).scaleX(0.94f).scaleY(0.94f).translationY(dpF(12))
                .setDuration(180).setInterpolator(EMPH).start();
    }

    // ================================================================ Toast

    private void buildToast() {
        toastView = tv("", 12.5f, true, C_BG);
        toastView.setGravity(Gravity.CENTER);
        toastView.setBackground(bg(C_TEXT, 12, 0));
        toastView.setPadding(dp(14), dp(9), dp(14), dp(9));
        toastView.setAlpha(0f);
        toastView.setTranslationY(dpF(12));
        toastView.setElevation(dpF(6));
        int maxW = (int) (getResources().getDisplayMetrics().widthPixels * 0.86f);
        toastView.setMaxWidth(maxW);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
        lp.bottomMargin = dp(86);
        root.addView(toastView, lp);
    }

    private void toast(String msg) {
        if (toastView == null || msg == null) return;
        toastView.setText(msg);
        toastView.animate().cancel();
        ui.removeCallbacks(hideToastRunnable);
        toastView.animate().alpha(1f).translationY(0f).setDuration(180).setInterpolator(EMPH).start();
        hideToastRunnable = new Runnable() {
            @Override
            public void run() {
                toastView.animate().alpha(0f).translationY(dpF(10)).setDuration(170).setInterpolator(EMPH).start();
            }
        };
        ui.postDelayed(hideToastRunnable, 1700);
    }

    // ================================================================ 自定义小控件

    /** 下拉箭头：V 形描边，随展开旋转 180° */
    private static class ChevronView extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        ChevronView(Context c) {
            super(c);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);
            paint.setColor(0xFF56697F);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setColor(int color) {
            paint.setColor(color);
            invalidate();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth();
            float h = getHeight();
            float s = Math.min(w, h);
            if (s <= 0) return;
            paint.setStrokeWidth(s * 0.11f);
            path.reset();
            float cx = w / 2f, cy = h / 2f;
            path.moveTo(cx - s * 0.26f, cy - s * 0.13f);
            path.lineTo(cx, cy + s * 0.14f);
            path.lineTo(cx + s * 0.26f, cy - s * 0.13f);
            canvas.drawPath(path, paint);
        }
    }
}

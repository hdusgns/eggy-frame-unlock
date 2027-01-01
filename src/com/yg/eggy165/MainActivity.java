package com.yg.eggy165;

import android.app.Activity;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Environment;
import android.content.res.ColorStateList;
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

import com.whale.eggy120.PatchPipeline;
import com.yg.eggy165.backend.LspBridge;
import com.yg.eggy165.backend.PatchFlow;
import com.yg.eggy165.backend.PatchGuard;
import com.yg.eggy165.backend.ScriptStore;
import com.yg.eggy165.backend.ScriptManager;
import com.yg.eggy165.backend.Shell;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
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
    private static final String GAME_PKG = "com.netease.party";
    private static final String LSPOSED_PKG = "org.lsposed.manager";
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
    private static final String NOTICE_PHRASE = "我已明确风险并同意声明";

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

    private boolean shiAuthorized = false;
    private boolean shiRequesting = false;
    private boolean lspRequesting = false;

    private int currentTab = 0; // 0 LSPosed, 1 Shizuku
    private int tabToken = 0;

    // ---------------------------------------------------------------- Views

    private FrameLayout root;
    private LinearLayout content;
    private LinearLayout headerView, tabbar;
    private FrameLayout permGrid;
    private LinearLayout panelLsp, panelShi;
    private LinearLayout scriptCard;

    // LSP
    private FrameLayout lspIconBox;
    private IconView lspIcon;
    private TextView lspText, lspSub, lspBtn;
    // Shizuku
    private FrameLayout shiIconBox;
    private IconView shiIcon;
    private TextView shiText, shiSub, shiBtn, shiAuthVal;

    // 脚本卡
    private TextView smStatus, smDetail;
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
    private Runnable pendingAction;
    private int modalGen = 0;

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
    private LinearLayout noticeCard;
    private EditText noticeInput;
    private FrameLayout noticeInputBox;
    private int noticeLastLen = -1;
    private boolean noticeWasReady = false;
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
                            toast(grantResult == PackageManager.PERMISSION_GRANTED ? "Shizuku 已授权" : "授权被拒绝");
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
        } catch (Throwable ignored) {
        }
        LspBridge.setListener(new LspBridge.Listener() {
            @Override
            public void onLspStateChanged() {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        updateLspUi();
                        refreshScriptState();
                    }
                });
            }
        });
        refreshShizuku();
        updateLspUi();
        updateShiUi();
        setTab(0, true);
        syncFpsSelectionUi(false, -1);
        showScriptStatus("检查中…", "正在读取脚本状态", C_MUTED, false);
        animateEntrance();
        refreshScriptState();
        if (!noticeAcked) showNotice();
        if (noticeAcked) checkUpdate(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshShizuku();
        updateLspUi();
        updateShiUi();
        if (pendingInstallApk != null && canInstallPackages()) {
            File waiting = pendingInstallApk;
            pendingInstallApk = null;
            launchInstaller(waiting);
        }
        if (!scriptBusy) refreshScriptState();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    LspBridge.refresh();
                } catch (Throwable ignored) {
                }
            }
        }, "eggy165-lsp-refresh").start();
    }

    @Override
    protected void onDestroy() {
        try {
            Shizuku.removeRequestPermissionResultListener(permListener);
        } catch (Throwable ignored) {
        }
        LspBridge.setListener(null);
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

    // ================================================================ 界面搭建

    private void buildUi() {
        root = new FrameLayout(this);
        root.setBackgroundColor(C_BG);
        setContentView(root);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(22), dp(18), dp(22), dp(28));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        content.addView(buildHeader());
        content.addView(buildTabbar());
        permGrid = buildPermGrid();
        content.addView(permGrid, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));
        scriptCard = buildScriptCard();
        content.addView(scriptCard, lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 12, 0, 0));

        buildModal();
        buildToast();
        buildNotice();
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
        lspBtn = mkButton("去 LSPosed 勾选作用域", true);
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
        fpsMenu.setBackground(bg(C_CARD, 20, C_BORDER));
        fpsMenu.setElevation(dpF(12));
        fpsMenu.setPadding(dp(7), dp(7), dp(7), dp(7));
        fpsMenu.setClipToPadding(false);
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
        fpsPopup = new PopupWindow(fpsMenu,
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, true);
        fpsPopup.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        fpsPopup.setOutsideTouchable(true);
        fpsPopup.setFocusable(true);
        fpsPopup.setElevation(dpF(10));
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
        fpsMenu.setAlpha(0f);
        fpsMenu.setTranslationY(dpF(-10));
        fpsMenu.setScaleX(0.94f);
        fpsMenu.setScaleY(0.94f);
        fpsMenu.setPivotX(fpsTrigger.getWidth() / 2f);
        fpsMenu.setPivotY(0f);
        for (int i = 0; i < fpsOpts.size(); i++) {
            View row = fpsOpts.get(i).row;
            row.setAlpha(0f);
            row.setTranslationY(dpF(-6));
            row.setScaleX(0.98f);
            row.setScaleY(0.98f);
        }
        fpsPopup.showAsDropDown(fpsTrigger, 0, dp(8));
        fpsMenu.post(new Runnable() {
            @Override
            public void run() {
                if (!dropdownOpen) return;
                fpsMenu.animate().alpha(1f).translationY(0f).scaleX(1f).scaleY(1f)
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
            fpsMenu.animate().cancel();
            fpsMenu.animate().alpha(0f).translationY(dpF(-8)).scaleX(0.96f).scaleY(0.96f)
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
        String text = active ? "已生效" : "未生效";
        String btnText = active ? "打开蛋仔派对" : "去 LSPosed 勾选作用域";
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
            text = "未授权";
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
                toast("请先启动 Shizuku（或 Sui）");
                return;
            }
            if (Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED) {
                refreshShizuku();
                updateShiUi();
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
            return "1.5";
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
                                String msg = "当前版本：" + local + "\n最新版本：" + tag;
                                String b = body == null ? "" : body.trim();
                                if (b.length() > 0) {
                                    msg += "\n\n" + (b.length() > 400 ? b.substring(0, 400) + "…" : b);
                                }
                                if (fApkUrl == null || fApkUrl.length() == 0) {
                                    msg += "\n\n该版本没有可下载的 APK 文件。";
                                    openModal("发现新版本 " + tag, msg, "知道了", null);
                                } else {
                                    final String u = fApkUrl, n = fApkName;
                                    openModal("发现新版本 " + tag, msg, "下载并安装", new Runnable() {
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
            req.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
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

    private boolean isLspActive() {
        LspBridge.Status lsp = LspBridge.snapshot();
        return lsp.serviceBound && lsp.scopeOk;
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
                            applyScriptModelToViews(true);
                            return;
                        }
                        lspFallback = false;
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
            showScriptStatus("由 LSPosed 模块管理",
                    "点「载入」后打开蛋仔，由模块在蛋仔进程里执行，不需要 root / Shizuku",
                    C_ACCENT, animate);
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

    private void applyButtonEnabled(TextView btn, boolean enabled) {
        if (btn == null) return;
        btn.setEnabled(enabled);
        btn.setAlpha(enabled ? 1f : 0.45f);
    }

    private void setScriptButtonsEnabled(boolean enabled) {
        boolean lsp = isLspActive();
        boolean allowed = enabled && !scriptBusy && !ScriptManager.isRunning() && !PatchFlow.isRunning();
        boolean fallback = lspFallback && lastState == null;
        boolean ready = lastState != null && lastState.canRead;
        boolean load = allowed && (lsp || fallback || (ready && lastState.canLoad));
        boolean restore = allowed && (lsp || fallback || (ready && lastState.canRestore));
        applyButtonEnabled(smLoadBtn, load);
        applyButtonEnabled(smRestoreBtn, restore);
    }

    private void onScriptLoadClicked() {
        if (scriptBusy || ScriptManager.isRunning() || PatchFlow.isRunning()) {
            toast("已有脚本任务在运行");
            return;
        }
        final int fps = selectedFps;
        openModal("载入 " + fps + " 帧补丁？",
                "会强制停止蛋仔（对局中会掉线）。首次载入会在同目录保存两份原版备份（.eggy_frame_unlock_orig / .eggy_frame_unlock_prev）并建立校验账本；"
                        + "之后会先校验账本与备份一致，再改用原版备份重新打补丁。账本或备份丢失、脚本与账本对不上时不会写入，需要先修复客户端。",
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
        openModal("恢复原版脚本？",
                "会强制停止蛋仔，校验通过后把 .eggy_frame_unlock_orig 原版备份写回 script.npk，并清除补丁缓存标记。",
                "恢复", new Runnable() {
                    @Override
                    public void run() {
                        runScript("restore");
                    }
                });
    }

    private void runScript(String action) {
        if (scriptBusy) return;
        if (ScriptManager.isRunning() || PatchFlow.isRunning()) {
            toast("已有修补任务在运行");
            return;
        }
        if (isLspActive()) {
            runLspCommand(action);
            return;
        }
        runLocalScript(action);
    }

    private void runLspCommand(final String action) {
        boolean ok = LspBridge.sendCommand(
                "load".equals(action) ? PatchGuard.CMD_PATCH : PatchGuard.CMD_RESTORE, selectedFps);
        if (!ok) {
            toast("指令发送失败：请确认 LSPosed 模块仍生效");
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
        showScriptStatus("已发送指令",
                "load".equals(action)
                        ? "已交给 LSPosed 模块：打开蛋仔派对后执行载入 " + selectedFps + " 帧"
                        : "已交给 LSPosed 模块：打开蛋仔派对后执行恢复原版",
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
                        finishScript(true, "load".equals(action)
                                ? "指令已发送 · 请打开蛋仔派对载入 " + selectedFps + " 帧"
                                : "恢复指令已发送 · 请打开蛋仔派对");
                    }
                }, 260);
            }
        }, 520);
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
                            ui.removeCallbacks(progressCreep);
                            progressTone = TONE_OK;
                            progressBusyStep = false;
                            scriptPercent = 100;
                            updateProgressViews(100, "完成", false);
                            smStatus.setTextColor(C_OK);
                            ui.postDelayed(new Runnable() {
                                @Override
                                public void run() {
                                    if (token != progressToken) return;
                                    finishScript(true, apply
                                            ? "已载入 " + selectedFps + " 帧补丁"
                                            : "已恢复原版脚本");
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

        ScrollView sv = new ScrollView(this);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        sv.setOverScrollMode(View.OVER_SCROLL_NEVER);
        noticeOverlay.addView(sv, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setGravity(Gravity.CENTER);
        wrap.setPadding(dp(20), dp(20), dp(20), dp(20));
        sv.addView(wrap, new FrameLayout.LayoutParams(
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

        SpannableStringBuilder ackBoxText = new SpannableStringBuilder("若继续使用，请确认：我已明确风险并同意声明。");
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

        noticeCard.addView(tv("请输入确认语", 12f, false, C_MUTED),
                lpm(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, 0, 14, 0, 0));

        noticeInputBox = new FrameLayout(this);
        noticeInputBox.setBackground(bg(C_CARD, 12, C_ACCENT, 1.5f));
        noticeInputBox.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                noticeInput.requestFocus();
            }
        });

        noticeInput = new EditText(this);
        noticeInput.setHint("");
        noticeInput.setTextColor(C_TEXT);
        noticeInput.setTextSize(18f);
        noticeInput.setTypeface(Typeface.create("serif", Typeface.BOLD));
        noticeInput.setLetterSpacing(0.08f);
        noticeInput.setGravity(Gravity.CENTER_VERTICAL);
        noticeInput.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        noticeInput.setSingleLine(true);
        noticeInput.setImeOptions(EditorInfo.IME_ACTION_DONE);
        noticeInput.setPadding(dp(14), dp(13), dp(14), dp(13));
        noticeInput.setBackground(null);
        noticeInput.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            @Override public void onTextChanged(CharSequence s, int st, int b, int c) {}
            @Override public void afterTextChanged(Editable e) { updateNoticeReady(); }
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
                ViewGroup.LayoutParams.MATCH_PARENT, dp(50)));

        noticeCard.addView(noticeInputBox, lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(50), 0, 8, 0, 0));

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
        String s = noticeInput.getText() == null ? "" : noticeInput.getText().toString();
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
        noticeInput.setTextColor(ready ? C_OK : (hasWrong ? C_DANGER : C_TEXT));
        if (noticeInputBox != null) {
            noticeInputBox.setBackground(bg(C_CARD, 12, ready ? C_OK : (hasWrong ? C_DANGER : C_ACCENT), 1.5f));
        }
        if (s.length() != noticeLastLen) {
            noticeLastLen = s.length();
            animateNoticeTyping();
        }
        if (ready && !noticeWasReady) {
            noticeWasReady = true;
            animateNoticeReady();
        } else if (!ready) {
            noticeWasReady = false;
        }
        if (!ready && s.length() > 0) {
            if (noticeHint.getVisibility() != View.VISIBLE) {
                noticeHint.setVisibility(View.VISIBLE);
                noticeHint.setAlpha(0f);
                noticeHint.animate().alpha(1f).setDuration(150).start();
            }
            noticeHint.setText(hasWrong ? "红色字是错字，请删除后重新输入。" : "请继续输入完整确认语。");
        } else if (noticeHint.getVisibility() == View.VISIBLE) {
            noticeHint.setVisibility(View.GONE);
        }
    }

    /** 每敲/删一个字：输入框轻微回弹，输入文字淡入到清晰 */
    private void animateNoticeTyping() {
        if (noticeInput == null) return;
        noticeInput.animate().cancel();
        noticeInput.setScaleX(1.03f);
        noticeInput.setScaleY(1.03f);
        noticeInput.setAlpha(0.72f);
        noticeInput.animate().scaleX(1f).scaleY(1f).alpha(1f)
                .setDuration(170).setInterpolator(SPRING).start();
        if (noticeInputBox != null) {
            noticeInputBox.animate().cancel();
            noticeInputBox.setTranslationY(dpF(-1.5f));
            noticeInputBox.animate().translationY(0f).setDuration(200).setInterpolator(EMPH).start();
        }
    }

    /** 输入完全匹配时：输入框绿框一次呼吸脉冲 + 按钮从缩到弹 */
    private void animateNoticeReady() {
        if (noticeInputBox != null) {
            noticeInputBox.animate().cancel();
            noticeInputBox.setScaleX(0.985f);
            noticeInputBox.setScaleY(0.985f);
            noticeInputBox.animate().scaleX(1.035f).scaleY(1.035f).setDuration(120).setInterpolator(EMPH)
                    .withEndAction(new Runnable() {
                        @Override public void run() {
                            if (noticeInputBox == null) return;
                            noticeInputBox.animate().scaleX(1f).scaleY(1f)
                                    .setDuration(240).setInterpolator(SPRING).start();
                        }
                    }).start();
        }
        if (noticeBtn != null) {
            noticeBtn.animate().cancel();
            noticeBtn.setScaleX(0.92f);
            noticeBtn.setScaleY(0.92f);
            noticeBtn.setAlpha(0f);
            noticeBtn.animate().scaleX(1f).scaleY(1f).alpha(1f)
                    .setDuration(300).setInterpolator(SPRING).start();
        }
    }

    private void shakeNoticeInput() {
        if (noticeInputBox == null) return;
        android.animation.ObjectAnimator anim = android.animation.ObjectAnimator.ofFloat(
                noticeInputBox, "translationX", 0f, -dpF(8), dpF(8), -dpF(6), dpF(6), 0f);
        anim.setDuration(320);
        anim.start();
    }

    private void attemptNoticeAck() {
        if (noticeInput == null || noticeBtn == null) return;
        String s = noticeInput.getText() == null ? "" : noticeInput.getText().toString();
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
        toast("已确认风险提示");
        checkUpdate(true);
    }

    private void showNotice() {
        if (noticeOverlay == null || noticeCard == null) return;
        noticeOverlay.animate().cancel();
        noticeCard.animate().cancel();
        noticeOverlay.setVisibility(View.VISIBLE);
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

        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setLayoutParams(lpm(ViewGroup.LayoutParams.MATCH_PARENT, dp(44), 0, 16, 0, 0));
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
        actions.addView(modalCancel, c1);
        actions.addView(modalOk, c2);
        modalCard.addView(actions);
    }

    private void openModal(String title, String body, String okText, Runnable onOk) {
        dlModalMode = false;
        modalOverlay.animate().cancel();
        modalCard.animate().cancel();
        modalGen++;
        modalOpenedAt = android.os.SystemClock.uptimeMillis();
        pendingAction = onOk;
        modalTitle.setText(title);
        modalBody.setText(body);
        modalCancel.setText("取消");
        modalCancel.setVisibility(View.VISIBLE);
        modalOk.setText(okText);
        modalOk.setVisibility(View.VISIBLE);
        if (dlBox != null) dlBox.setVisibility(View.GONE);
        if (dlProgress != null) dlProgress.setActive(false);
        animateModalIn();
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
        pendingAction = null;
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
        lp.bottomMargin = dp(22);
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

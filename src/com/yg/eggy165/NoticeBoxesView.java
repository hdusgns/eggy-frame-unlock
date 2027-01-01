package com.yg.eggy165;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.os.SystemClock;
import android.view.Choreographer;
import android.view.View;

/**
 * 免责声明确认语的 10 个独立方格（对齐 demo 的 .notice-boxes）。
 * 只负责绘制与方格自身动效；真正的键盘输入由覆盖在上面的透明 EditText 代理。
 * 光标不画在格子里，而是在格与格之间的间隔中画一条蓝色竖线，
 * 位置严格等于输入框的插入位置（删除键删的是光标前面的字符）。
 */
public class NoticeBoxesView extends View {

    private static final int C_BG2 = 0xFFF2F7FF;
    private static final int C_BORDER = 0xFFD7E3F2;
    private static final int C_FAINT = 0xFF8A9CB3;
    private static final int C_ACCENT = 0xFF2E7CD6;
    private static final int C_OK = 0xFF1F7A4D;
    private static final int C_DANGER = 0xFFC63C3C;
    private static final int C_DANGER_SOFT = 0xFFFBE8E8;

    private static final long POP_MS = 200L;
    private static final long SHAKE_MS = 240L;
    private static final long CARET_MOVE_MS = 110L;
    private static final long CARET_BLINK_MS = 1800L;

    private String phrase = "";
    private String input = "";
    /** 插入位置：0 在最前面，等于文本长度时在最后面；就是 EditText 光标的位置 */
    private int caret = 0;
    private float caretFromPos = 0f;
    private long caretMoveStart = 0L;
    private boolean caretMoving = false;
    private boolean caretBlinking = false;
    private long caretBlinkStart = 0L;

    private long[] popAt = new long[0];
    private long[] shakeAt = new long[0];

    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint textPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint caretPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();

    private float gap;
    private float inset;
    private float boxSize;
    private float radius;
    private float borderWidth;
    private float density;

    private boolean frameScheduled;
    private final Choreographer.FrameCallback frameCallback = new Choreographer.FrameCallback() {
        @Override
        public void doFrame(long frameTimeNanos) {
            frameScheduled = false;
            long now = SystemClock.uptimeMillis();
            if (caretMoving && now - caretMoveStart >= CARET_MOVE_MS) caretMoving = false;
            invalidate();
            if (hasRunningAnimation(now)) scheduleFrame();
        }
    };

    public NoticeBoxesView(Context context) {
        super(context);
        density = getResources().getDisplayMetrics().density;
        gap = 4f * density;
        inset = 4f * density;
        radius = 3f * density;
        borderWidth = 1.5f * density;
        fillPaint.setStyle(Paint.Style.FILL);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeWidth(borderWidth);
        caretPaint.setStyle(Paint.Style.STROKE);
        caretPaint.setStrokeCap(Paint.Cap.ROUND);
        caretPaint.setStrokeWidth(2.2f * density);
        textPaint.setTypeface(Typeface.DEFAULT);
        textPaint.setTextAlign(Paint.Align.CENTER);
        textPaint.setTextSize(16f * getResources().getDisplayMetrics().scaledDensity);
        setClickable(false);
        setFocusable(false);
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    public void setPhrase(String value) {
        phrase = value == null ? "" : value;
        popAt = new long[phrase.length()];
        shakeAt = new long[phrase.length()];
        input = "";
        caret = 0;
        caretFromPos = 0f;
        caretMoving = false;
        requestLayout();
        invalidate();
    }

    /** 更新竖线光标的位置（严格来自输入代理 EditText 的插入光标，不是某个方格）。 */
    public void setCaret(int position) {
        int next = position;
        int len = input == null ? 0 : input.length();
        if (next < 0) next = 0;
        if (next > len) next = len;
        if (next == caret) return;
        long now = SystemClock.uptimeMillis();
        caretFromPos = caretVisualPosition(now);
        caret = next;
        caretMoveStart = now;
        caretMoving = true;
        caretBlinkStart = now;
        invalidate();
        scheduleFrame();
    }

    /** 声明显示时开启光标闪烁，隐藏时关闭，避免后台空转帧回调。 */
    public void setCaretBlinking(boolean enabled) {
        if (caretBlinking == enabled) return;
        caretBlinking = enabled;
        long now = SystemClock.uptimeMillis();
        if (enabled) caretBlinkStart = now;
        invalidate();
        if (enabled) scheduleFrame();
    }

    /** 传入已经上屏的文本；拼音组合阶段的字母不要传进来。 */
    public void setInput(String value, boolean animate) {
        String next = value == null ? "" : value;
        String old = input == null ? "" : input;
        input = next;
        int n = phrase.length();
        long now = SystemClock.uptimeMillis();
        if (animate) {
            for (int i = 0; i < n; i++) {
                boolean oldFilled = i < old.length();
                boolean newFilled = i < next.length();
                char expected = phrase.charAt(i);
                boolean oldMatch = oldFilled && old.charAt(i) == expected;
                boolean newMatch = newFilled && next.charAt(i) == expected;
                if (newFilled && newMatch && !oldMatch) {
                    if (i < popAt.length) popAt[i] = now;
                }
                if (newFilled && !newMatch && (!oldFilled || oldMatch)) {
                    if (i < shakeAt.length) shakeAt[i] = now;
                }
            }
        }
        invalidate();
        if (animate && hasRunningAnimation(now)) scheduleFrame();
    }

    public void reset() {
        input = "";
        caret = 0;
        caretFromPos = 0f;
        caretMoving = false;
        caretBlinkStart = SystemClock.uptimeMillis();
        for (int i = 0; i < popAt.length; i++) popAt[i] = 0L;
        for (int i = 0; i < shakeAt.length; i++) shakeAt[i] = 0L;
        invalidate();
    }

    /** 提交时整排轻抖（逐个错字本身在输入时已经会抖）。 */
    public void shakeAll() {
        long now = SystemClock.uptimeMillis();
        for (int i = 0; i < shakeAt.length; i++) shakeAt[i] = now;
        scheduleFrame();
    }

    /** 竖线光标的当前视觉位置：光标跳格时用 110ms ease-out 滑过去，连续移动也不生硬。 */
    private float caretVisualPosition(long now) {
        float target = caret;
        if (!caretMoving) return target;
        float p = (now - caretMoveStart) / (float) CARET_MOVE_MS;
        if (p >= 1f) return target;
        if (p < 0f) p = 0f;
        float eased = 1f - (float) Math.pow(1f - p, 3f);
        return caretFromPos + (target - caretFromPos) * eased;
    }

    private boolean hasRunningAnimation(long now) {
        if (caretMoving && now - caretMoveStart < CARET_MOVE_MS) return true;
        if (caretBlinking && isShown()) return true;
        for (int i = 0; i < popAt.length; i++) {
            long t = popAt[i];
            if (t > 0L && now - t < POP_MS) return true;
        }
        for (int i = 0; i < shakeAt.length; i++) {
            long t = shakeAt[i];
            if (t > 0L && now - t < SHAKE_MS) return true;
        }
        return false;
    }

    private void scheduleFrame() {
        if (frameScheduled) return;
        frameScheduled = true;
        Choreographer.getInstance().postFrameCallback(frameCallback);
    }

    @Override
    public void onVisibilityAggregated(boolean isVisible) {
        super.onVisibilityAggregated(isVisible);
        if (isVisible && caretBlinking) {
            caretBlinkStart = SystemClock.uptimeMillis();
            invalidate();
            scheduleFrame();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        Choreographer.getInstance().removeFrameCallback(frameCallback);
        frameScheduled = false;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int width = MeasureSpec.getSize(widthMeasureSpec);
        int n = Math.max(1, phrase.length());
        float contentWidth = Math.max(0f, width - inset * 2f);
        boxSize = Math.max(1f, (contentWidth - gap * (n - 1)) / n);
        int height = (int) Math.ceil(boxSize + inset * 2f);
        setMeasuredDimension(width, height);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        int n = phrase.length();
        if (n == 0) return;
        int len = input == null ? 0 : Math.min(input.length(), n);
        long now = SystemClock.uptimeMillis();
        float top = inset;

        for (int i = 0; i < n; i++) {
            boolean filled = i < len;
            boolean match = filled && input.charAt(i) == phrase.charAt(i);
            boolean bad = filled && !match;

            float left = inset + i * (boxSize + gap);
            rect.set(left, top, left + boxSize, top + boxSize);

            float scale = 1f;
            float dx = 0f;
            if (i < popAt.length && popAt[i] > 0L) {
                long e = now - popAt[i];
                if (e >= 0L && e < POP_MS) {
                    float p = e / (float) POP_MS;
                    if (p < 0.6f) scale = 0.94f + 0.12f * (p / 0.6f);
                    else scale = 1.06f - 0.06f * ((p - 0.6f) / 0.4f);
                }
            }
            if (i < shakeAt.length && shakeAt[i] > 0L) {
                long e = now - shakeAt[i];
                if (e >= 0L && e < SHAKE_MS) {
                    float p = e / (float) SHAKE_MS;
                    dx = -(float) Math.sin(p * Math.PI * 2.0) * 2f * density;
                }
            }

            canvas.save();
            canvas.translate(rect.centerX() + dx, rect.centerY());
            canvas.scale(scale, scale);
            canvas.translate(-rect.centerX(), -rect.centerY());

            // 底色：正确格浅绿、错误格浅红、其余默认底色
            if (match) fillPaint.setColor(blend(C_BG2, C_OK, 0.12f));
            else if (bad) fillPaint.setColor(C_DANGER_SOFT);
            else fillPaint.setColor(C_BG2);
            canvas.drawRoundRect(rect, radius, radius, fillPaint);

            // 方格边框只表示对错（绿/红），不再承担光标提示
            int borderColor = match ? C_OK : (bad ? C_DANGER : C_BORDER);
            strokePaint.setColor(borderColor);
            strokePaint.setStrokeWidth(borderWidth);
            canvas.drawRoundRect(rect, radius, radius, strokePaint);

            // 字：空位显示 45% 淡灰预览字；已填显示用户字（绿/红）
            float centerY = rect.centerY();
            Paint.FontMetrics fm = textPaint.getFontMetrics();
            float baseline = centerY - (fm.ascent + fm.descent) / 2f;
            if (filled) {
                textPaint.setColor(match ? C_OK : C_DANGER);
                textPaint.setAlpha(255);
                canvas.drawText(String.valueOf(input.charAt(i)), rect.centerX(), baseline, textPaint);
            } else {
                textPaint.setColor(C_FAINT);
                textPaint.setAlpha((int) (255 * 0.45f));
                canvas.drawText(String.valueOf(phrase.charAt(i)), rect.centerX(), baseline, textPaint);
            }
            canvas.restore();
        }

        // 真实插入光标：画在两格之间的间隔中心（位置 0 在首格左侧，位置 n 在末格右侧）
        float pos = caretVisualPosition(now);
        float caretX = inset - gap * 0.5f + pos * (boxSize + gap);
        float centerY = inset + boxSize * 0.5f;
        float caretHeight = Math.min(Math.max(boxSize * 1.10f, 22f * density), getHeight() - 2f * density);
        float caretAlpha = 1f;
        if (caretBlinking && isShown()) {
            long e = now - caretBlinkStart;
            if (e < 0L) e = 0L;
            float phase = (e % CARET_BLINK_MS) / (float) CARET_BLINK_MS;
            // 柔和呼吸闪烁：完全不消失（最低约 20%），位置始终可辨
            caretAlpha = 0.2f + 0.8f * (0.5f + 0.5f * (float) Math.cos(phase * Math.PI * 2.0));
        }
        caretPaint.setColor(C_ACCENT);
        caretPaint.setAlpha((int) (255 * caretAlpha));
        canvas.drawLine(caretX, centerY - caretHeight / 2f, caretX, centerY + caretHeight / 2f, caretPaint);
    }

    private static int blend(int base, int over, float amount) {
        float a = amount;
        if (a < 0f) a = 0f;
        if (a > 1f) a = 1f;
        int r = (int) (Color.red(base) * (1 - a) + Color.red(over) * a + 0.5f);
        int g = (int) (Color.green(base) * (1 - a) + Color.green(over) * a + 0.5f);
        int b = (int) (Color.blue(base) * (1 - a) + Color.blue(over) * a + 0.5f);
        return Color.argb(255, r, g, b);
    }
}

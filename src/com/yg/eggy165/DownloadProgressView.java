package com.yg.eggy165;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.os.SystemClock;
import android.util.AttributeSet;
import android.view.View;

/**
 * 更新包下载进度条：
 *  - 外层整条为轨道，已下载部分用圆角填充；
 *  - 已下载填充内部有一枚更亮的小进度条来回循环滑动；
 *  - 全部由逐帧刷新驱动（postOnAnimation），显示进度按时间常数指数平滑追赶目标值，更新不跳、不卡。
 */
public class DownloadProgressView extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint runnerPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final float density;
    private final float runnerW;
    private final float pad;

    private float target = 0f;
    private float shown = 0f;
    private boolean active = false;
    private boolean attached = false;
    private long lastNanos = 0L;

    private final Runnable frame = new Runnable() {
        @Override
        public void run() {
            step();
        }
    };

    public DownloadProgressView(Context context) {
        this(context, null);
    }

    public DownloadProgressView(Context context, AttributeSet attrs) {
        super(context, attrs);
        density = context.getResources().getDisplayMetrics().density;
        runnerW = 34f * density;
        pad = 2f * density;
        trackPaint.setColor(0xFFE3EDF9);
        fillPaint.setColor(0xFF2E7CD6);
        runnerPaint.setColor(0x99FFFFFF);
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        attached = true;
        if (active || Math.abs(target - shown) > 0.0005f) schedule();
    }

    @Override
    protected void onDetachedFromWindow() {
        attached = false;
        removeCallbacks(frame);
        super.onDetachedFromWindow();
    }

    public void reset() {
        target = 0f;
        shown = 0f;
        active = false;
        lastNanos = 0L;
        removeCallbacks(frame);
        invalidate();
    }

    public void setTarget(float f) {
        if (f < 0f) f = 0f;
        if (f > 1f) f = 1f;
        target = f;
        if (f >= 1f) active = false;
        schedule();
    }

    public void setActive(boolean on) {
        active = on;
        lastNanos = 0L;
        schedule();
    }

    private void schedule() {
        if (!attached) return;
        removeCallbacks(frame);
        postOnAnimation(frame);
    }

    private void step() {
        long now = System.nanoTime();
        if (lastNanos == 0L) lastNanos = now;
        float dt = (now - lastNanos) / 1000000000f;
        lastNanos = now;
        if (dt < 0f) dt = 0f;
        if (dt > 0.05f) dt = 0.05f;

        // 时间常数 90ms 的指数平滑：即使进度回调有跳跃，视觉上也顺滑。
        float k = 1f - (float) Math.exp(-dt / 0.09f);
        shown += (target - shown) * k;
        if (Math.abs(target - shown) < 0.0005f) shown = target;

        invalidate();
        if (active || Math.abs(target - shown) > 0.0005f) {
            postOnAnimation(frame);
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float w = getWidth();
        if (w <= 0f) return;
        int hgt = getHeight();
        float hh = Math.min(hgt, 10f * density);
        float top = (hgt - hh) / 2f;
        float rad = hh / 2f;

        rect.set(0f, top, w, top + hh);
        canvas.drawRoundRect(rect, rad, rad, trackPaint);

        float fw = w * clamp(shown);
        if (fw <= 0.5f) return;

        rect.set(0f, top, fw, top + hh);
        canvas.drawRoundRect(rect, rad, rad, fillPaint);

        if (!active) return;

        // 小进度条：在已下载的填充内部往返循环（短填充时按比例收缩）
        float rw = Math.min(runnerW, fw);
        float avail = fw - rw;
        if (avail < 0f) avail = 0f;
        float phase = (SystemClock.uptimeMillis() % 1400L) / 1400f;
        float tri = phase < 0.5f ? phase * 2f : 2f - phase * 2f;
        float eased = tri * tri * (3f - 2f * tri); // smoothstep 缓入缓出
        float x = eased * avail;
        float rh = hh - pad * 2f;
        if (rh < 1f) rh = 1f;
        rect.set(x, top + pad, x + rw, top + pad + rh);
        canvas.drawRoundRect(rect, rh / 2f, rh / 2f, runnerPaint);
    }

    private static float clamp(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }
}

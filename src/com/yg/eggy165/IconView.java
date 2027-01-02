package com.yg.eggy165;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/** 简单的线性图标 View（lucide/tabler 风格的 24 网格路径，2dp 圆头描边）。 */
public class IconView extends View {
    private String icon = "info";
    private int tint = Color.BLACK;
    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path path = new Path();
    private final RectF rect = new RectF();

    public IconView(Context c) { super(c); }
    public IconView(Context c, AttributeSet a) { super(c, a); }

    public void setIcon(String name, int color) {
        icon = name == null ? "info" : name;
        tint = color;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float size = Math.min(getWidth(), getHeight());
        if (size <= 0) return;
        float scale = size / 24f;
        canvas.save();
        canvas.translate((getWidth() - size) / 2f, (getHeight() - size) / 2f);
        canvas.scale(scale, scale);
        paint.setColor(tint);
        paint.setStyle(Paint.Style.STROKE);
        paint.setStrokeWidth(2f);
        paint.setStrokeCap(Paint.Cap.ROUND);
        paint.setStrokeJoin(Paint.Join.ROUND);
        drawIcon(canvas, icon);
        canvas.restore();
    }

    private void line(Canvas c, float x1, float y1, float x2, float y2) {
        c.drawLine(x1, y1, x2, y2, paint);
    }

    private void circle(Canvas c, float cx, float cy, float r) {
        c.drawCircle(cx, cy, r, paint);
    }

    private void dot(Canvas c, float cx, float cy, float r) {
        paint.setStyle(Paint.Style.FILL);
        c.drawCircle(cx, cy, r, paint);
        paint.setStyle(Paint.Style.STROKE);
    }

    private void drawIcon(Canvas c, String name) {
        if ("egg".equals(name)) {
            path.reset();
            path.moveTo(12, 2);
            path.cubicTo(8, 2, 4, 8, 4, 14);
            path.cubicTo(4, 18.5f, 7.5f, 22, 12, 22);
            path.cubicTo(16.5f, 22, 20, 18.5f, 20, 14);
            path.cubicTo(20, 8, 16, 2, 12, 2);
            path.close();
            c.drawPath(path, paint);
        } else if ("bolt".equals(name)) {
            path.reset();
            path.moveTo(13, 2);
            path.lineTo(4.5f, 13.5f);
            path.lineTo(11, 13.5f);
            path.lineTo(10, 22);
            path.lineTo(19.5f, 10.5f);
            path.lineTo(13, 10.5f);
            path.close();
            c.drawPath(path, paint);
        } else if ("check".equals(name)) {
            circle(c, 12, 12, 9.5f);
            path.reset();
            path.moveTo(8, 12.2f);
            path.lineTo(11, 15.2f);
            path.lineTo(16.2f, 9.4f);
            c.drawPath(path, paint);
        } else if ("x".equals(name)) {
            circle(c, 12, 12, 9.5f);
            line(c, 9, 9, 15, 15);
            line(c, 15, 9, 9, 15);
        } else if ("alert".equals(name)) {
            path.reset();
            path.moveTo(12, 3.2f);
            path.lineTo(21.6f, 19.5f);
            path.lineTo(2.4f, 19.5f);
            path.close();
            c.drawPath(path, paint);
            line(c, 12, 9, 12, 14);
            dot(c, 12, 17.2f, 0.9f);
        } else if ("shieldCheck".equals(name)) {
            path.reset();
            path.moveTo(12, 2.8f);
            path.lineTo(19.2f, 5.6f);
            path.lineTo(19.2f, 12.5f);
            path.cubicTo(19.2f, 17, 16.2f, 20, 12, 21.4f);
            path.cubicTo(7.8f, 20, 4.8f, 17, 4.8f, 12.5f);
            path.lineTo(4.8f, 5.6f);
            path.close();
            c.drawPath(path, paint);
            path.reset();
            path.moveTo(8.6f, 12);
            path.lineTo(11, 14.4f);
            path.lineTo(15.4f, 9.6f);
            c.drawPath(path, paint);
        } else if ("lock".equals(name)) {
            rect.set(4.5f, 10.5f, 19.5f, 21);
            c.drawRoundRect(rect, 2.2f, 2.2f, paint);
            path.reset();
            path.moveTo(8, 10.5f);
            path.lineTo(8, 7.5f);
            path.cubicTo(8, 2.8f, 16, 2.8f, 16, 7.5f);
            path.lineTo(16, 10.5f);
            c.drawPath(path, paint);
        } else if ("home".equals(name)) {
            path.reset();
            path.moveTo(3, 10.5f);
            path.lineTo(12, 3);
            path.lineTo(21, 10.5f);
            c.drawPath(path, paint);
            path.reset();
            path.moveTo(5, 9.5f);
            path.lineTo(5, 21);
            path.lineTo(19, 21);
            path.lineTo(19, 9.5f);
            c.drawPath(path, paint);
            path.reset();
            path.moveTo(9, 21);
            path.lineTo(9, 15);
            path.lineTo(15, 15);
            path.lineTo(15, 21);
            c.drawPath(path, paint);
        } else if ("heart".equals(name)) {
            path.reset();
            path.moveTo(12, 20.5f);
            path.cubicTo(9.5f, 18.2f, 3f, 13.8f, 3f, 8.8f);
            path.cubicTo(3f, 6.2f, 5f, 4.4f, 7.4f, 4.4f);
            path.cubicTo(9.3f, 4.4f, 10.9f, 5.4f, 12f, 7.2f);
            path.cubicTo(13.1f, 5.4f, 14.7f, 4.4f, 16.6f, 4.4f);
            path.cubicTo(19f, 4.4f, 21f, 6.2f, 21f, 8.8f);
            path.cubicTo(21f, 13.8f, 14.5f, 18.2f, 12f, 20.5f);
            path.close();
            c.drawPath(path, paint);
        } else if ("clock".equals(name)) {
            circle(c, 12, 12, 9.5f);
            line(c, 12, 7, 12, 12);
            line(c, 12, 12, 15.6f, 14);
        } else {
            circle(c, 12, 12, 9.5f);
            line(c, 12, 11, 12, 16.2f);
            dot(c, 12, 7.8f, 1.05f);
        }
    }
}

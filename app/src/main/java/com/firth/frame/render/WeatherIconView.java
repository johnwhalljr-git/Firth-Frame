package com.firth.frame.render;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.view.View;

/**
 * Pure-vector weather icon artwork for the Art Mode / screensaver pill.
 * Zero bitmaps, crisp at 1080p and 4K.
 */
public final class WeatherIconView extends View {

    public static final int KIND_CLEAR = 0;
    public static final int KIND_PARTLY_CLOUDY = 1;
    public static final int KIND_CLOUDY = 2;
    public static final int KIND_FOG = 3;
    public static final int KIND_RAIN = 4;
    public static final int KIND_SNOW = 5;
    public static final int KIND_STORM = 6;

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint strokePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path boltPath = new Path();
    private int kind = KIND_CLEAR;

    public WeatherIconView(Context context) {
        super(context);
        strokePaint.setStyle(Paint.Style.STROKE);
        strokePaint.setStrokeCap(Paint.Cap.ROUND);
    }

    public void setWmoCode(int code) {
        int next;
        if (code == 0) next = KIND_CLEAR;
        else if (code <= 2) next = KIND_PARTLY_CLOUDY;
        else if (code == 3) next = KIND_CLOUDY;
        else if (code == 45 || code == 48) next = KIND_FOG;
        else if ((code >= 51 && code <= 67) || (code >= 80 && code <= 82)) next = KIND_RAIN;
        else if ((code >= 71 && code <= 77) || code == 85 || code == 86) next = KIND_SNOW;
        else if (code >= 95) next = KIND_STORM;
        else next = KIND_PARTLY_CLOUDY;

        if (next != kind) {
            kind = next;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float w = getWidth();
        float h = getHeight();
        float s = Math.min(w, h);
        float cx = w * 0.5f;
        float cy = h * 0.5f;

        switch (kind) {
            case KIND_CLEAR:
                drawSun(canvas, cx, cy, s * 0.24f);
                break;
            case KIND_PARTLY_CLOUDY:
                drawSun(canvas, cx + s * 0.14f, cy - s * 0.12f, s * 0.17f);
                drawCloud(canvas, cx - s * 0.04f, cy + s * 0.10f, s * 0.32f, 0xFFF5F2EB);
                break;
            case KIND_CLOUDY:
                drawCloud(canvas, cx + s * 0.10f, cy - s * 0.06f, s * 0.26f, 0xFFC8C2B6);
                drawCloud(canvas, cx - s * 0.06f, cy + s * 0.10f, s * 0.30f, 0xFFF5F2EB);
                break;
            case KIND_FOG:
                strokePaint.setColor(0xFFD8D2C5);
                strokePaint.setStrokeWidth(s * 0.09f);
                canvas.drawLine(cx - s * 0.32f, cy - s * 0.16f, cx + s * 0.30f, cy - s * 0.16f, strokePaint);
                canvas.drawLine(cx - s * 0.24f, cy, cx + s * 0.36f, cy, strokePaint);
                canvas.drawLine(cx - s * 0.34f, cy + s * 0.16f, cx + s * 0.22f, cy + s * 0.16f, strokePaint);
                break;
            case KIND_RAIN:
                drawCloud(canvas, cx, cy - s * 0.08f, s * 0.30f, 0xFFE6E1D6);
                strokePaint.setColor(0xFF7DD3FC);
                strokePaint.setStrokeWidth(s * 0.07f);
                for (int i = -1; i <= 1; i++) {
                    float rx = cx + i * s * 0.17f;
                    canvas.drawLine(rx, cy + s * 0.18f, rx - s * 0.06f, cy + s * 0.36f, strokePaint);
                }
                break;
            case KIND_SNOW:
                drawCloud(canvas, cx, cy - s * 0.08f, s * 0.30f, 0xFFF5F2EB);
                paint.setColor(Color.WHITE);
                for (int i = -1; i <= 1; i++) {
                    float sx = cx + i * s * 0.18f;
                    float sy = cy + (i == 0 ? s * 0.32f : s * 0.22f);
                    canvas.drawCircle(sx, sy, s * 0.055f, paint);
                }
                break;
            case KIND_STORM:
                drawCloud(canvas, cx, cy - s * 0.10f, s * 0.30f, 0xFFB8B2A6);
                boltPath.reset();
                boltPath.moveTo(cx + s * 0.04f, cy + s * 0.06f);
                boltPath.lineTo(cx - s * 0.10f, cy + s * 0.24f);
                boltPath.lineTo(cx + s * 0.02f, cy + s * 0.24f);
                boltPath.lineTo(cx - s * 0.06f, cy + s * 0.44f);
                boltPath.lineTo(cx + s * 0.12f, cy + s * 0.19f);
                boltPath.lineTo(cx, cy + s * 0.19f);
                boltPath.close();
                paint.setColor(0xFFFACC15);
                canvas.drawPath(boltPath, paint);
                break;
            default:
                drawSun(canvas, cx, cy, s * 0.24f);
                break;
        }
    }

    private void drawSun(Canvas canvas, float cx, float cy, float r) {
        paint.setColor(0xFFFACC15);
        canvas.drawCircle(cx, cy, r, paint);
        strokePaint.setColor(0xFFFDE047);
        strokePaint.setStrokeWidth(Math.max(2f, r * 0.26f));
        for (int i = 0; i < 8; i++) {
            double ang = i * (Math.PI / 4.0);
            float x1 = cx + (float) Math.cos(ang) * (r * 1.38f);
            float y1 = cy + (float) Math.sin(ang) * (r * 1.38f);
            float x2 = cx + (float) Math.cos(ang) * (r * 1.72f);
            float y2 = cy + (float) Math.sin(ang) * (r * 1.72f);
            canvas.drawLine(x1, y1, x2, y2, strokePaint);
        }
    }

    private void drawCloud(Canvas canvas, float cx, float cy, float w, int color) {
        paint.setColor(color);
        canvas.drawCircle(cx - w * 0.42f, cy + w * 0.06f, w * 0.36f, paint);
        canvas.drawCircle(cx, cy - w * 0.14f, w * 0.46f, paint);
        canvas.drawCircle(cx + w * 0.44f, cy + w * 0.08f, w * 0.32f, paint);
        canvas.drawRoundRect(
                cx - w * 0.72f, cy + w * 0.02f,
                cx + w * 0.72f, cy + w * 0.42f,
                w * 0.20f, w * 0.20f, paint);
    }
}

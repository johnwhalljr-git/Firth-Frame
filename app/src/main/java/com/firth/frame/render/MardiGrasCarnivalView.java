package com.firth.frame.render;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.os.SystemClock;
import android.view.View;

import java.util.Random;

/**
 * Pure-vector animated Mardi Gras Carnival Night backdrop (adapted from Shield Home):
 * - Deep velvet violet / royal gold / emerald parade gradients
 * - Gently rising golden lantern bokeh orbs
 * - Tumbling metallic foil confetti (purple, emerald, gold)
 * - Gently swaying carnival bead scallops in the top corners
 *
 * Zero bitmaps, zero per-frame allocations, 45 ms tick (~22 fps) for tiny TV CPU/RAM usage.
 */
public final class MardiGrasCarnivalView extends View {

    public static final String MODE_BOURBON = "bourbon";
    public static final String MODE_ROYAL = "royal";
    public static final String MODE_EMERALD = "emerald";

    private static final long FRAME_MS = 45L;
    private static final int CONFETTI_COUNT = 54;
    private static final int BOKEH_COUNT = 14;
    private static final int[] CARNIVAL_COLORS = {
            0xFFFACC15, // Metallic gold
            0xFFA855F7, // Royal purple
            0xFF22C55E, // Carnival emerald
            0xFFFDE047  // Champagne gold
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private final float[] px = new float[CONFETTI_COUNT];
    private final float[] py = new float[CONFETTI_COUNT];
    private final float[] speed = new float[CONFETTI_COUNT];
    private final float[] swayPhase = new float[CONFETTI_COUNT];
    private final float[] size = new float[CONFETTI_COUNT];
    private final int[] colorIdx = new int[CONFETTI_COUNT];

    private final float[] bx = new float[BOKEH_COUNT];
    private final float[] by = new float[BOKEH_COUNT];
    private final float[] br = new float[BOKEH_COUNT];
    private final float[] bSpeed = new float[BOKEH_COUNT];

    private final float density;
    private String mode = MODE_BOURBON;
    private boolean running = false;
    private int cachedW = 0;
    private int cachedH = 0;

    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            invalidate();
            postDelayed(this, FRAME_MS);
        }
    };

    public MardiGrasCarnivalView(Context context) {
        super(context);
        this.density = context.getResources().getDisplayMetrics().density;
        Random r = new Random(2026L);
        for (int i = 0; i < CONFETTI_COUNT; i++) {
            px[i] = r.nextFloat();
            py[i] = r.nextFloat();
            speed[i] = 0.0018f + r.nextFloat() * 0.0032f;
            swayPhase[i] = r.nextFloat() * 6.283f;
            size[i] = 5f + r.nextFloat() * 7f;
            colorIdx[i] = i % CARNIVAL_COLORS.length;
        }
        for (int i = 0; i < BOKEH_COUNT; i++) {
            bx[i] = r.nextFloat();
            by[i] = r.nextFloat();
            br[i] = 0.035f + r.nextFloat() * 0.075f;
            bSpeed[i] = 0.0005f + r.nextFloat() * 0.0011f;
        }
    }

    public void setMode(String mode) {
        this.mode = mode != null ? mode : MODE_BOURBON;
        cachedW = 0; // force gradient rebuild
        invalidate();
    }

    public void start() {
        if (running) return;
        running = true;
        removeCallbacks(tick);
        post(tick);
    }

    public void stop() {
        running = false;
        removeCallbacks(tick);
    }

    @Override
    protected void onDetachedFromWindow() {
        stop();
        super.onDetachedFromWindow();
    }

    @Override
    protected void onDraw(Canvas canvas) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;

        if (w != cachedW || h != cachedH) {
            cachedW = w;
            cachedH = h;
            int topColor;
            int midColor;
            int botColor;
            int glowColor;
            if (MODE_ROYAL.equals(mode)) {
                topColor = Color.parseColor("#2A1645");
                midColor = Color.parseColor("#3D2414");
                botColor = Color.parseColor("#180D2B");
                glowColor = Color.argb(95, 250, 204, 21);
            } else if (MODE_EMERALD.equals(mode)) {
                topColor = Color.parseColor("#0B2E22");
                midColor = Color.parseColor("#143D2C");
                botColor = Color.parseColor("#071C15");
                glowColor = Color.argb(90, 34, 197, 94);
            } else {
                topColor = Color.parseColor("#1B0F30");
                midColor = Color.parseColor("#2B1642");
                botColor = Color.parseColor("#0F0A1C");
                glowColor = Color.argb(85, 245, 190, 70);
            }
            bgPaint.setShader(new LinearGradient(
                    0, 0, w * 0.6f, h,
                    new int[]{topColor, midColor, botColor},
                    new float[]{0f, 0.55f, 1f},
                    Shader.TileMode.CLAMP));
            glowPaint.setShader(new RadialGradient(
                    w * 0.5f, h * 0.45f, Math.max(w, h) * 0.55f,
                    glowColor, Color.TRANSPARENT, Shader.TileMode.CLAMP));
        }

        canvas.drawRect(0, 0, w, h, bgPaint);
        canvas.drawRect(0, 0, w, h, glowPaint);

        long now = SystemClock.uptimeMillis();
        float t = now * 0.001f;

        // Rising golden lantern bokeh orbs
        for (int i = 0; i < BOKEH_COUNT; i++) {
            float cy = (by[i] - (t * bSpeed[i] * 25f)) % 1.2f;
            if (cy < -0.15f) cy += 1.2f;
            float cx = bx[i] + (float) Math.sin(t * 0.5f + i) * 0.025f;
            float rad = br[i] * Math.min(w, h);
            int orbColor = (i % 3 == 0) ? 0x2AFACC15 : (i % 3 == 1 ? 0x22A855F7 : 0x2222C55E);
            paint.setColor(orbColor);
            canvas.drawCircle(cx * w, cy * h, rad, paint);
        }

        // Tumbling metallic foil confetti (density-scaled for 1080p & 4K TVs)
        for (int i = 0; i < CONFETTI_COUNT; i++) {
            float fy = (py[i] + t * speed[i] * 22f) % 1.08f - 0.04f;
            float fx = px[i] + (float) Math.sin(t * 1.4f + swayPhase[i]) * 0.02f;
            float spin = (float) Math.cos(t * 2.5f + swayPhase[i]);
            float s = size[i] * density;
            float cw = s * 1.5f;
            float ch = Math.max(2f * density, s * Math.abs(spin));
            paint.setColor(CARNIVAL_COLORS[colorIdx[i]]);
            paint.setAlpha(185 + (int) (Math.abs(spin) * 60));
            canvas.drawRoundRect(
                    fx * w - cw * 0.5f,
                    fy * h - ch * 0.5f,
                    fx * w + cw * 0.5f,
                    fy * h + ch * 0.5f,
                    2f * density, 2f * density, paint);
        }

        // Subtle golden starburst sparkles
        paint.setColor(0xFFFDE047);
        for (int i = 0; i < 10; i++) {
            float pulse = (float) Math.max(0.0, Math.sin(t * 1.9f + i * 1.7f));
            if (pulse < 0.25f) continue;
            float sx = ((i * 0.137f + 0.08f) % 0.88f + 0.06f) * w;
            float sy = ((i * 0.219f + 0.15f) % 0.72f + 0.14f) * h;
            float arm = (5f + pulse * 8f) * density;
            paint.setAlpha((int) (pulse * 210));
            paint.setStrokeWidth(1.5f * density);
            canvas.drawLine(sx - arm, sy, sx + arm, sy, paint);
            canvas.drawLine(sx, sy - arm, sx, sy + arm, paint);
        }

        // Subtle draped carnival bead scallops in top corners
        drawBeadScallop(canvas, 0, 0, w * 0.28f, h * 0.14f, t);
        drawBeadScallop(canvas, w, 0, w * 0.72f, h * 0.14f, -t);
    }

    private void drawBeadScallop(Canvas canvas, float startX, float startY, float endX, float dropY, float t) {
        float sway = (float) Math.sin(t * 0.8f) * (5f * density);
        float rad = 6f * density;
        int steps = 12;
        for (int i = 0; i <= steps; i++) {
            float f = i / (float) steps;
            float x = startX + (endX - startX) * f;
            float y = startY + (float) Math.sin(f * Math.PI) * (dropY + sway);
            paint.setColor(CARNIVAL_COLORS[i % 3]);
            paint.setAlpha(215);
            canvas.drawCircle(x, y, rad, paint);
        }
    }
}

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
 * Cinematic, zero-bitmap animated New Orleans Mardi Gras Carnival Night backdrop:
 * - Soft radial-gradient lens bokeh orbs at multiple depths (warm gaslight gold, royal purple, emerald)
 * - Subtle French Quarter balcony & glowing gas streetlamp silhouette along the lower edge
 * - 3D-tumbling, rotating metallic foil confetti with specular light-catch flashes
 * - Gently swaying draped carnival beads with glossy highlights & gold fleur-de-lis medallions
 * - Twinkling golden starburst glints
 */
public final class MardiGrasCarnivalView extends View {

    public static final String MODE_BOURBON = "bourbon";
    public static final String MODE_ROYAL = "royal";
    public static final String MODE_EMERALD = "emerald";

    private static final long FRAME_MS = 33L; // ~30 fps smooth animation
    private static final int CONFETTI_COUNT = 64;
    private static final int BOKEH_COUNT = 22;
    private static final int STAR_COUNT = 14;
    private static final int[] CARNIVAL_COLORS = {
            0xFFFACC15, // Metallic gold
            0xFFA855F7, // Royal purple
            0xFF22C55E, // Carnival emerald
            0xFFFDE047, // Champagne gold
            0xFFC084FC  // Soft amethyst
    };

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint glowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint horizonGlowPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bokehGoldPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bokehPurplePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint bokehEmeraldPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Path fleurPath = new Path();

    private final float[] px = new float[CONFETTI_COUNT];
    private final float[] py = new float[CONFETTI_COUNT];
    private final float[] speed = new float[CONFETTI_COUNT];
    private final float[] swayPhase = new float[CONFETTI_COUNT];
    private final float[] swayAmp = new float[CONFETTI_COUNT];
    private final float[] rotSpeed = new float[CONFETTI_COUNT];
    private final float[] size = new float[CONFETTI_COUNT];
    private final int[] colorIdx = new int[CONFETTI_COUNT];

    private final float[] bx = new float[BOKEH_COUNT];
    private final float[] by = new float[BOKEH_COUNT];
    private final float[] br = new float[BOKEH_COUNT];
    private final float[] bSpeed = new float[BOKEH_COUNT];
    private final float[] bPhase = new float[BOKEH_COUNT];
    private final int[] bKind = new int[BOKEH_COUNT];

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

        bokehGoldPaint.setShader(new RadialGradient(
                0f, 0f, 1f,
                new int[]{Color.argb(115, 255, 224, 130), Color.argb(45, 250, 204, 21), Color.TRANSPARENT},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        bokehPurplePaint.setShader(new RadialGradient(
                0f, 0f, 1f,
                new int[]{Color.argb(95, 216, 180, 254), Color.argb(38, 168, 85, 247), Color.TRANSPARENT},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));
        bokehEmeraldPaint.setShader(new RadialGradient(
                0f, 0f, 1f,
                new int[]{Color.argb(85, 134, 239, 172), Color.argb(32, 34, 197, 94), Color.TRANSPARENT},
                new float[]{0f, 0.55f, 1f},
                Shader.TileMode.CLAMP));

        linePaint.setStyle(Paint.Style.STROKE);
        linePaint.setStrokeCap(Paint.Cap.ROUND);

        Random r = new Random(2026L);
        for (int i = 0; i < CONFETTI_COUNT; i++) {
            px[i] = r.nextFloat();
            py[i] = r.nextFloat();
            speed[i] = 0.0014f + r.nextFloat() * 0.0028f;
            swayPhase[i] = r.nextFloat() * 6.283f;
            swayAmp[i] = 0.012f + r.nextFloat() * 0.024f;
            rotSpeed[i] = (r.nextFloat() - 0.5f) * 3.4f;
            size[i] = 4.5f + r.nextFloat() * 7.5f;
            colorIdx[i] = i % CARNIVAL_COLORS.length;
        }
        for (int i = 0; i < BOKEH_COUNT; i++) {
            bx[i] = r.nextFloat();
            by[i] = r.nextFloat();
            br[i] = 0.032f + r.nextFloat() * 0.085f;
            bSpeed[i] = 0.0003f + r.nextFloat() * 0.0008f;
            bPhase[i] = r.nextFloat() * 6.283f;
            bKind[i] = i % 3;
        }
    }

    public void setMode(String mode) {
        this.mode = mode != null ? mode : MODE_BOURBON;
        cachedW = 0;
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
            int horColor;
            if (MODE_ROYAL.equals(mode)) {
                topColor = Color.parseColor("#24113E");
                midColor = Color.parseColor("#3B2118");
                botColor = Color.parseColor("#140B24");
                glowColor = Color.argb(100, 250, 204, 21);
                horColor = Color.argb(95, 217, 155, 45);
            } else if (MODE_EMERALD.equals(mode)) {
                topColor = Color.parseColor("#08261C");
                midColor = Color.parseColor("#103B2A");
                botColor = Color.parseColor("#051610");
                glowColor = Color.argb(95, 52, 211, 153);
                horColor = Color.argb(85, 234, 179, 8);
            } else {
                topColor = Color.parseColor("#140B26");
                midColor = Color.parseColor("#27133D");
                botColor = Color.parseColor("#0C0717");
                glowColor = Color.argb(88, 245, 190, 70);
                horColor = Color.argb(85, 168, 85, 247);
            }
            bgPaint.setShader(new LinearGradient(
                    0, 0, w * 0.55f, h,
                    new int[]{topColor, midColor, botColor},
                    new float[]{0f, 0.58f, 1f},
                    Shader.TileMode.CLAMP));
            glowPaint.setShader(new RadialGradient(
                    w * 0.5f, h * 0.42f, Math.max(w, h) * 0.58f,
                    glowColor, Color.TRANSPARENT, Shader.TileMode.CLAMP));
            horizonGlowPaint.setShader(new LinearGradient(
                    0, h * 0.72f, 0, h,
                    Color.TRANSPARENT, horColor, Shader.TileMode.CLAMP));
        }

        // Deep velvet night backdrop + ambient Carnival wash
        canvas.drawRect(0, 0, w, h, bgPaint);
        canvas.drawRect(0, 0, w, h, glowPaint);
        canvas.drawRect(0, h * 0.72f, w, h, horizonGlowPaint);

        float t = SystemClock.uptimeMillis() * 0.001f;

        // Soft out-of-focus radial-gradient lens bokeh orbs
        float minDim = Math.min(w, h);
        for (int i = 0; i < BOKEH_COUNT; i++) {
            float cy = (by[i] - (t * bSpeed[i] * 22f)) % 1.24f;
            if (cy < -0.15f) cy += 1.24f;
            float cx = bx[i] + (float) Math.sin(t * 0.35f + bPhase[i]) * 0.025f;
            float pulse = 0.78f + 0.22f * (float) Math.sin(t * 0.9f + bPhase[i]);
            float rad = br[i] * minDim * pulse;

            Paint bp = bKind[i] == 0 ? bokehGoldPaint : (bKind[i] == 1 ? bokehPurplePaint : bokehEmeraldPaint);
            bp.setAlpha((int) (175 * pulse));
            canvas.save();
            canvas.translate(cx * w, cy * h);
            canvas.scale(rad, rad);
            canvas.drawCircle(0f, 0f, 1f, bp);
            canvas.restore();
        }

        // Subtle French Quarter balcony silhouette & warm glowing gas streetlamps
        drawGasLamp(canvas, w * 0.14f, h * 0.78f, minDim, t, 0f);
        drawGasLamp(canvas, w * 0.86f, h * 0.78f, minDim, t, 1.9f);
        drawIronBalconyHint(canvas, w, h);

        // 3D tumbling & rotating metallic foil confetti with specular light-catch sheen
        for (int i = 0; i < CONFETTI_COUNT; i++) {
            float fy = (py[i] + t * speed[i] * 20f) % 1.08f - 0.04f;
            float fx = px[i] + (float) Math.sin(t * 1.1f + swayPhase[i]) * swayAmp[i];
            float tilt = (float) Math.cos(t * 2.4f + swayPhase[i]);
            float angleDeg = (float) Math.toDegrees(t * rotSpeed[i] + swayPhase[i]);
            float s = size[i] * density;
            float cw = s * 1.55f;
            float ch = Math.max(1.8f * density, s * Math.abs(tilt));

            canvas.save();
            canvas.translate(fx * w, fy * h);
            canvas.rotate(angleDeg);
            int baseColor = CARNIVAL_COLORS[colorIdx[i]];
            paint.setColor(baseColor);
            paint.setAlpha(185 + (int) (Math.abs(tilt) * 65));
            canvas.drawRoundRect(-cw * 0.5f, -ch * 0.5f, cw * 0.5f, ch * 0.5f,
                    1.8f * density, 1.8f * density, paint);

            // Specular metallic glint flash when confetti faces nearly flat
            if (Math.abs(tilt) > 0.88f) {
                paint.setColor(Color.WHITE);
                paint.setAlpha(125);
                canvas.drawRoundRect(-cw * 0.35f, -ch * 0.25f, cw * 0.35f, ch * 0.25f,
                        1f * density, 1f * density, paint);
            }
            canvas.restore();
        }

        // Twinkling golden starburst glints
        linePaint.setColor(0xFFFFF3B0);
        for (int i = 0; i < STAR_COUNT; i++) {
            float pulse = (float) Math.max(0.0, Math.sin(t * 1.7f + i * 1.93f));
            if (pulse < 0.25f) continue;
            float sx = ((i * 0.173f + 0.09f) % 0.84f + 0.08f) * w;
            float sy = ((i * 0.227f + 0.13f) % 0.62f + 0.14f) * h;
            float arm = (4f + pulse * 8.5f) * density;
            linePaint.setAlpha((int) (pulse * 220));
            linePaint.setStrokeWidth(1.4f * density);
            canvas.drawLine(sx - arm, sy, sx + arm, sy, linePaint);
            canvas.drawLine(sx, sy - arm, sx, sy + arm, linePaint);
            paint.setColor(Color.WHITE);
            paint.setAlpha((int) (pulse * 230));
            canvas.drawCircle(sx, sy, 1.6f * density, paint);
        }

        // Draped carnival bead scallops with glossy highlights & gold fleur-de-lis medallions
        drawBeadScallop(canvas, 0f, 0f, w * 0.29f, h * 0.13f, t);
        drawBeadScallop(canvas, w, 0f, w * 0.71f, h * 0.13f, -t);
    }

    private void drawGasLamp(Canvas canvas, float x, float lampY, float minDim, float t, float phase) {
        float flicker = 0.90f + 0.10f * (float) Math.sin(t * 6.5f + phase) * (float) Math.cos(t * 3.1f + phase);
        float haloR = minDim * 0.14f * flicker;

        // Warm gaslight halo
        bokehGoldPaint.setAlpha((int) (140 * flicker));
        canvas.save();
        canvas.translate(x, lampY);
        canvas.scale(haloR, haloR);
        canvas.drawCircle(0f, 0f, 1f, bokehGoldPaint);
        canvas.restore();

        // Subtle dark cast-iron post & flame
        paint.setColor(Color.argb(135, 12, 8, 18));
        float postW = 3.5f * density;
        canvas.drawRect(x - postW * 0.5f, lampY + 12f * density, x + postW * 0.5f, getHeight(), paint);

        paint.setColor(Color.argb((int) (235 * flicker), 255, 241, 180));
        canvas.drawCircle(x, lampY, 5.5f * density * flicker, paint);
    }

    private void drawIronBalconyHint(Canvas canvas, int w, int h) {
        float railY = h * 0.92f;
        paint.setColor(Color.argb(95, 8, 5, 14));
        canvas.drawRect(0, railY, w, h, paint);
        linePaint.setColor(Color.argb(115, 20, 12, 32));
        linePaint.setStrokeWidth(2.2f * density);
        canvas.drawLine(0, railY, w, railY, linePaint);
        float spacing = 36f * density;
        for (float rx = spacing * 0.5f; rx < w; rx += spacing) {
            canvas.drawLine(rx, railY, rx, h, linePaint);
        }
    }

    private void drawBeadScallop(Canvas canvas, float startX, float startY, float endX, float dropY, float t) {
        float sway = (float) Math.sin(t * 0.75f) * (5f * density);
        float rad = 6.2f * density;
        int steps = 14;

        // Subtle connecting cord
        linePaint.setColor(Color.argb(120, 250, 204, 21));
        linePaint.setStrokeWidth(1.5f * density);
        float prevX = startX;
        float prevY = startY;
        for (int i = 1; i <= steps; i++) {
            float f = i / (float) steps;
            float x = startX + (endX - startX) * f;
            float y = startY + (float) Math.sin(f * Math.PI) * (dropY + sway);
            canvas.drawLine(prevX, prevY, x, y, linePaint);
            prevX = x;
            prevY = y;
        }

        // Glossy beads with specular highlight dots
        for (int i = 0; i <= steps; i++) {
            float f = i / (float) steps;
            float x = startX + (endX - startX) * f;
            float y = startY + (float) Math.sin(f * Math.PI) * (dropY + sway);
            paint.setColor(CARNIVAL_COLORS[i % 3]);
            paint.setAlpha(235);
            canvas.drawCircle(x, y, rad, paint);
            paint.setColor(Color.WHITE);
            paint.setAlpha(155);
            canvas.drawCircle(x - rad * 0.3f, y - rad * 0.3f, rad * 0.28f, paint);
        }

        // Gold fleur-de-lis medallion hanging at center of scallop
        float mx = (startX + endX) * 0.5f;
        float my = startY + dropY + sway + 14f * density;
        drawFleurDeLis(canvas, mx, my, 12f * density);
    }

    private void drawFleurDeLis(Canvas canvas, float cx, float cy, float s) {
        fleurPath.reset();
        // Center petal
        fleurPath.moveTo(cx, cy - s);
        fleurPath.quadTo(cx + s * 0.42f, cy - s * 0.2f, cx + s * 0.14f, cy + s * 0.35f);
        fleurPath.lineTo(cx - s * 0.14f, cy + s * 0.35f);
        fleurPath.quadTo(cx - s * 0.42f, cy - s * 0.2f, cx, cy - s);
        fleurPath.close();

        paint.setColor(0xFFFACC15);
        paint.setAlpha(235);
        canvas.drawPath(fleurPath, paint);

        // Left & right curved petals + horizontal band
        linePaint.setColor(0xFFFDE047);
        linePaint.setAlpha(235);
        linePaint.setStrokeWidth(s * 0.24f);
        canvas.drawLine(cx - s * 0.55f, cy + s * 0.25f, cx + s * 0.55f, cy + s * 0.25f, linePaint);
        canvas.drawCircle(cx - s * 0.52f, cy - s * 0.05f, s * 0.22f, paint);
        canvas.drawCircle(cx + s * 0.52f, cy - s * 0.05f, s * 0.22f, paint);
        canvas.drawCircle(cx, cy + s * 0.65f, s * 0.20f, paint);
    }
}

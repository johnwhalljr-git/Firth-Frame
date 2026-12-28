package com.firth.frame.render;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.AnimatorSet;
import android.animation.ObjectAnimator;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.BitmapDrawable;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaPlayer;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.VideoView;

import com.firth.frame.data.FramePrefs;
import com.firth.frame.data.WeatherRepository;
import com.firth.frame.model.ArtItem;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Shared full-screen art stage used by both FrameDreamService (screensaver)
 * and ArtDisplayActivity (manual Frame Mode).
 */
public final class ArtStageView extends FrameLayout {

    private static final long FADE_DURATION_MS = 1200L;
    private static final String[] OFFLINE_ASSETS = new String[]{
            "asset://offline/southern_oaks.jpg",
            "asset://offline/coastal_sun.jpg",
            "asset://offline/classic_starry.jpg"
    };

    private final FrameLayout frameContainer;
    private final FrameLayout matteBox;
    private final FrameLayout artBevelBox;
    private final ImageView layerA;
    private final ImageView layerB;
    private final MardiGrasCarnivalView carnivalView;
    private final VideoView videoView;
    private final LinearLayout captionBox;
    private final TextView captionTitle;
    private final TextView captionSubtitle;
    private final TextClock clockView;
    private final TextClock dateView;
    private final LinearLayout weatherRow;
    private final WeatherIconView weatherIconView;
    private final TextView weatherView;
    private final LinearLayout cornerInfoBox;
    private final ImageCacheManager imageCache;
    private final WeatherRepository weatherRepo;
    private final Handler handler = new Handler(Looper.getMainLooper());

    private List<ArtItem> items = Collections.emptyList();
    private int currentIndex = 0;
    private boolean showingLayerA = true;
    private String frameStyle = FramePrefs.STYLE_MATTE;
    private String clockMode = FramePrefs.CLOCK_BOTTOM_RIGHT;
    private String clockFont = FramePrefs.FONT_SERIF;
    private int intervalSec = 60;
    private boolean motionEnabled = true;
    private boolean showCaptions = true;
    private boolean shuffleEnabled = true;
    private boolean showWeather = true;
    private boolean running = false;
    private boolean paused = false;
    private int consecutiveLoadFailures = 0;

    private ObjectAnimator activeFadeAnim;
    private AnimatorSet activeMotionAnim;

    private final Runnable advanceRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running || paused || items.size() <= 1 || intervalSec <= 0) return;
            currentIndex = (currentIndex + 1) % items.size();
            showCurrentItem();
            scheduleNext();
        }
    };

    private final Runnable retryRunnable = new Runnable() {
        @Override
        public void run() {
            if (!running) return;
            nextArtwork();
        }
    };

    public ArtStageView(Context context) {
        super(context);
        this.imageCache = ImageCacheManager.getInstance(context);
        this.weatherRepo = WeatherRepository.getInstance(context);
        setBackgroundColor(Color.parseColor("#141413"));

        frameContainer = new FrameLayout(context);
        addView(frameContainer, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        matteBox = new FrameLayout(context);
        frameContainer.addView(matteBox, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        artBevelBox = new FrameLayout(context);
        matteBox.addView(artBevelBox, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        layerA = createArtImageView(context);
        layerB = createArtImageView(context);
        layerB.setAlpha(0f);
        artBevelBox.addView(layerA, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));
        artBevelBox.addView(layerB, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        carnivalView = new MardiGrasCarnivalView(context);
        carnivalView.setVisibility(View.GONE);
        artBevelBox.addView(carnivalView, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        videoView = new VideoView(context);
        videoView.setVisibility(View.GONE);
        videoView.setOnPreparedListener(mp -> {
            mp.setVolume(0f, 0f);
            mp.setLooping(true);
            mp.setVideoScalingMode(MediaPlayer.VIDEO_SCALING_MODE_SCALE_TO_FIT_WITH_CROPPING);
            if (running) {
                videoView.start();
            }
        });
        videoView.setOnErrorListener((mp, what, extra) -> {
            stopVideo();
            if (running && items.size() > 1 && consecutiveLoadFailures < items.size()) {
                consecutiveLoadFailures++;
                handler.removeCallbacks(retryRunnable);
                handler.postDelayed(retryRunnable, 800L);
            }
            return true;
        });
        LayoutParams videoLp = new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER);
        artBevelBox.addView(videoView, videoLp);

        // Subtle rounded gallery caption pill at bottom-left
        captionBox = new LinearLayout(context);
        captionBox.setOrientation(LinearLayout.VERTICAL);
        captionBox.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable capBg = new GradientDrawable();
        capBg.setColor(Color.argb(145, 16, 16, 15));
        capBg.setCornerRadius(dp(10));
        captionBox.setBackground(capBg);

        captionTitle = new TextView(context);
        captionTitle.setTextColor(Color.parseColor("#F5F2EB"));
        captionTitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        captionTitle.setTypeface(Typeface.SERIF, Typeface.NORMAL);
        captionBox.addView(captionTitle);

        captionSubtitle = new TextView(context);
        captionSubtitle.setTextColor(Color.parseColor("#C8C2B6"));
        captionSubtitle.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        captionBox.addView(captionSubtitle);

        LayoutParams capLp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
        capLp.setMargins(dp(40), 0, dp(40), dp(36));
        addView(captionBox, capLp);

        // Optional clock, short date & weather dark-glass pill
        cornerInfoBox = new LinearLayout(context);
        cornerInfoBox.setOrientation(LinearLayout.VERTICAL);
        cornerInfoBox.setGravity(Gravity.END);
        cornerInfoBox.setPadding(dp(18), dp(10), dp(18), dp(10));
        GradientDrawable infoBg = new GradientDrawable();
        infoBg.setColor(Color.argb(145, 16, 16, 15));
        infoBg.setCornerRadius(dp(12));
        cornerInfoBox.setBackground(infoBg);

        weatherRow = new LinearLayout(context);
        weatherRow.setOrientation(LinearLayout.HORIZONTAL);
        weatherRow.setGravity(Gravity.CENTER_VERTICAL);
        weatherRow.setVisibility(View.GONE);

        weatherIconView = new WeatherIconView(context);
        LinearLayout.LayoutParams wiLp = new LinearLayout.LayoutParams(dp(24), dp(24));
        wiLp.setMarginEnd(dp(8));
        weatherRow.addView(weatherIconView, wiLp);

        weatherView = new TextView(context);
        weatherView.setTextColor(Color.parseColor("#E5C17B"));
        weatherView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        weatherRow.addView(weatherView);
        cornerInfoBox.addView(weatherRow);

        clockView = new TextClock(context);
        clockView.setTextColor(Color.parseColor("#F5F2EB"));
        clockView.setFormat12Hour("h:mm");
        clockView.setFormat24Hour("HH:mm");
        clockView.setTypeface(Typeface.SERIF, Typeface.NORMAL);
        cornerInfoBox.addView(clockView);

        dateView = new TextClock(context);
        dateView.setTextColor(Color.parseColor("#C8C2B6"));
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
        dateView.setFormat12Hour("EEE, MMM d");
        dateView.setFormat24Hour("EEE, MMM d");
        cornerInfoBox.addView(dateView);

        LayoutParams cornerLp = new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
        cornerLp.setMargins(0, 0, dp(48), dp(44));
        addView(cornerInfoBox, cornerLp);
    }

    private static ImageView createArtImageView(Context context) {
        ImageView iv = new ImageView(context);
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        return iv;
    }

    public void configure(
            List<ArtItem> sourceItems,
            String frameStyle,
            String clockMode,
            String clockFont,
            int intervalSec,
            boolean motionEnabled,
            boolean showCaptions,
            boolean shuffleEnabled,
            boolean showWeather) {
        List<ArtItem> prepared = sourceItems == null
                ? Collections.emptyList()
                : new ArrayList<>(sourceItems);
        if (shuffleEnabled && prepared.size() > 1) {
            Collections.shuffle(prepared);
        }
        this.items = prepared;
        this.frameStyle = frameStyle != null ? frameStyle : FramePrefs.STYLE_MATTE;
        this.clockMode = normalizeClockMode(clockMode);
        this.clockFont = clockFont != null ? clockFont : FramePrefs.FONT_SERIF;
        this.intervalSec = intervalSec;
        this.motionEnabled = motionEnabled;
        this.showCaptions = showCaptions;
        this.shuffleEnabled = shuffleEnabled;
        this.showWeather = showWeather;
        this.currentIndex = 0;
        applyStyle();
    }

    public boolean matchesConfiguration(
            List<ArtItem> candidateItems,
            String style,
            String clock,
            String font,
            int interval,
            boolean motion,
            boolean captions,
            boolean shuffle,
            boolean weather) {
        if (!this.frameStyle.equals(style)
                || !this.clockMode.equals(normalizeClockMode(clock))
                || !this.clockFont.equals(font != null ? font : FramePrefs.FONT_SERIF)
                || this.intervalSec != interval
                || this.motionEnabled != motion
                || this.showCaptions != captions
                || this.shuffleEnabled != shuffle
                || this.showWeather != weather) {
            return false;
        }
        int newSize = candidateItems == null ? 0 : candidateItems.size();
        return this.items.size() == newSize;
    }

    private static String normalizeClockMode(String mode) {
        if (mode == null || FramePrefs.CLOCK_CORNER.equals(mode)) {
            return FramePrefs.CLOCK_BOTTOM_RIGHT;
        }
        return mode;
    }

    private static Typeface resolveTypeface(String fontKey) {
        if (FramePrefs.FONT_SANS.equals(fontKey)) return Typeface.SANS_SERIF;
        if (FramePrefs.FONT_CONDENSED.equals(fontKey)) return Typeface.create("sans-serif-condensed", Typeface.NORMAL);
        if (FramePrefs.FONT_MONO.equals(fontKey)) return Typeface.MONOSPACE;
        return Typeface.SERIF;
    }

    public void start() {
        running = true;
        showCurrentItem();
        scheduleNext();
        if (showWeather) {
            weatherRepo.getWeatherAsync((text, wmoCode) -> {
                if (running && showWeather && text != null && !text.isEmpty()) {
                    weatherIconView.setWmoCode(wmoCode);
                    weatherView.setText(text);
                    weatherRow.setVisibility(View.VISIBLE);
                    cornerInfoBox.setVisibility(View.VISIBLE);
                }
            });
        } else {
            weatherRow.setVisibility(View.GONE);
        }
    }

    public void stop() {
        running = false;
        handler.removeCallbacksAndMessages(null);
        cancelAnimations();
        carnivalView.stop();
        stopVideo();
    }

    private void stopVideo() {
        if (videoView.getVisibility() == View.VISIBLE || videoView.isPlaying()) {
            try {
                videoView.stopPlayback();
            } catch (Exception ignored) {}
            videoView.setVisibility(View.GONE);
        }
    }

    public static boolean isVideoUrl(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase(java.util.Locale.US);
        int q = lower.indexOf('?');
        if (q >= 0) lower = lower.substring(0, q);
        return lower.endsWith(".mp4") || lower.endsWith(".webm");
    }

    public void nextArtwork() {
        if (!running || items.size() <= 1) return;
        handler.removeCallbacks(advanceRunnable);
        handler.removeCallbacks(retryRunnable);
        currentIndex = (currentIndex + 1) % items.size();
        showCurrentItem();
        scheduleNext();
    }

    public void previousArtwork() {
        if (!running || items.size() <= 1) return;
        handler.removeCallbacks(advanceRunnable);
        handler.removeCallbacks(retryRunnable);
        currentIndex = (currentIndex - 1 + items.size()) % items.size();
        showCurrentItem();
        scheduleNext();
    }

    public boolean togglePause() {
        paused = !paused;
        if (paused) {
            handler.removeCallbacks(advanceRunnable);
        } else {
            scheduleNext();
        }
        return paused;
    }

    private void cancelAnimations() {
        if (activeFadeAnim != null) {
            activeFadeAnim.cancel();
            activeFadeAnim = null;
        }
        if (activeMotionAnim != null) {
            activeMotionAnim.cancel();
            activeMotionAnim = null;
        }
    }

    private void applyStyle() {
        boolean isMatte = FramePrefs.STYLE_MATTE.equals(frameStyle);
        int inset = isMatte ? dp(46) : dp(32);

        if (isMatte) {
            frameContainer.setBackgroundColor(Color.parseColor("#EFECE4"));
            frameContainer.setPadding(0, 0, 0, 0);
            matteBox.setBackgroundColor(Color.parseColor("#EFECE4"));
            int matPad = dp(28);
            matteBox.setPadding(matPad, matPad, matPad, matPad);
            artBevelBox.setBackgroundColor(Color.parseColor("#BDB6A8"));
            int bevel = dp(2);
            artBevelBox.setPadding(bevel, bevel, bevel, bevel);
        } else {
            frameContainer.setBackgroundColor(Color.BLACK);
            frameContainer.setPadding(0, 0, 0, 0);
            matteBox.setBackgroundColor(Color.BLACK);
            matteBox.setPadding(0, 0, 0, 0);
            artBevelBox.setBackgroundColor(Color.BLACK);
            artBevelBox.setPadding(0, 0, 0, 0);
        }

        Typeface tf = resolveTypeface(clockFont);
        clockView.setTypeface(tf, Typeface.NORMAL);
        dateView.setTypeface(tf, Typeface.NORMAL);
        weatherView.setTypeface(tf, Typeface.NORMAL);

        // Tuck caption pill neatly inside artwork area, shifting right if clock is bottom-left
        boolean clockIsBottomLeft = FramePrefs.CLOCK_BOTTOM_LEFT.equals(clockMode);
        int capGravity = clockIsBottomLeft ? (Gravity.BOTTOM | Gravity.END) : (Gravity.BOTTOM | Gravity.START);
        LayoutParams capLp = new LayoutParams(
                LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, capGravity);
        capLp.setMargins(inset, 0, inset, inset);
        captionBox.setLayoutParams(capLp);

        if (FramePrefs.CLOCK_OFF.equals(clockMode)) {
            clockView.setVisibility(View.GONE);
            dateView.setVisibility(View.GONE);
            cornerInfoBox.setGravity(Gravity.END);
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            lp.setMargins(0, 0, inset, inset);
            cornerInfoBox.setLayoutParams(lp);
            boolean hasWeatherText = weatherView.getText() != null && weatherView.getText().length() > 0;
            cornerInfoBox.setVisibility(showWeather && hasWeatherText ? View.VISIBLE : View.GONE);
        } else if (FramePrefs.CLOCK_CENTER.equals(clockMode)) {
            clockView.setVisibility(View.VISIBLE);
            dateView.setVisibility(View.VISIBLE);
            clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 68);
            cornerInfoBox.setGravity(Gravity.CENTER_HORIZONTAL);
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.CENTER);
            cornerInfoBox.setLayoutParams(lp);
            cornerInfoBox.setVisibility(View.VISIBLE);
        } else if (FramePrefs.CLOCK_TOP_LEFT.equals(clockMode)) {
            clockView.setVisibility(View.VISIBLE);
            dateView.setVisibility(View.VISIBLE);
            clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
            cornerInfoBox.setGravity(Gravity.START);
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.START);
            lp.setMargins(inset, inset, inset, 0);
            cornerInfoBox.setLayoutParams(lp);
            cornerInfoBox.setVisibility(View.VISIBLE);
        } else if (FramePrefs.CLOCK_TOP_RIGHT.equals(clockMode)) {
            clockView.setVisibility(View.VISIBLE);
            dateView.setVisibility(View.VISIBLE);
            clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
            cornerInfoBox.setGravity(Gravity.END);
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            lp.setMargins(inset, inset, inset, 0);
            cornerInfoBox.setLayoutParams(lp);
            cornerInfoBox.setVisibility(View.VISIBLE);
        } else if (FramePrefs.CLOCK_BOTTOM_LEFT.equals(clockMode)) {
            clockView.setVisibility(View.VISIBLE);
            dateView.setVisibility(View.VISIBLE);
            clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
            cornerInfoBox.setGravity(Gravity.START);
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.START);
            lp.setMargins(inset, 0, inset, inset);
            cornerInfoBox.setLayoutParams(lp);
            cornerInfoBox.setVisibility(View.VISIBLE);
        } else {
            clockView.setVisibility(View.VISIBLE);
            dateView.setVisibility(View.VISIBLE);
            clockView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 38);
            cornerInfoBox.setGravity(Gravity.END);
            LayoutParams lp = new LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM | Gravity.END);
            lp.setMargins(0, 0, inset, inset);
            cornerInfoBox.setLayoutParams(lp);
            cornerInfoBox.setVisibility(View.VISIBLE);
        }
        if (!showWeather) {
            weatherRow.setVisibility(View.GONE);
        }
    }

    private void showCurrentItem() {
        if (items.isEmpty()) return;
        final ArtItem item = items.get(currentIndex);
        final int expectedIndex = currentIndex;

        updateCaption(item);

        if (items.size() > 1) {
            ArtItem next = items.get((currentIndex + 1) % items.size());
            if (next.imageUrl != null
                    && !next.imageUrl.startsWith("live://")
                    && !isVideoUrl(next.imageUrl)) {
                imageCache.prefetch(next.imageUrl);
            }
        }

        if (isVideoUrl(item.imageUrl)) {
            cancelAnimations();
            carnivalView.stop();
            carnivalView.setVisibility(View.GONE);
            layerA.setImageDrawable(null);
            layerB.setImageDrawable(null);
            videoView.setVisibility(View.VISIBLE);
            videoView.bringToFront();
            videoView.setVideoURI(Uri.parse(item.imageUrl));
            consecutiveLoadFailures = 0;
            return;
        } else {
            stopVideo();
        }

        if (item.imageUrl != null && item.imageUrl.startsWith("live://mardigras")) {
            cancelAnimations();
            layerA.setImageDrawable(null);
            layerB.setImageDrawable(null);
            String mode = MardiGrasCarnivalView.MODE_BOURBON;
            if (item.imageUrl.endsWith("royal")) mode = MardiGrasCarnivalView.MODE_ROYAL;
            else if (item.imageUrl.endsWith("emerald")) mode = MardiGrasCarnivalView.MODE_EMERALD;
            carnivalView.setMode(mode);
            carnivalView.setVisibility(View.VISIBLE);
            carnivalView.bringToFront();
            carnivalView.start();
            consecutiveLoadFailures = 0;
            return;
        } else {
            carnivalView.stop();
            carnivalView.setVisibility(View.GONE);
        }

        imageCache.loadBitmap(
                item.imageUrl,
                ImageCacheManager.FULL_MAX_WIDTH,
                ImageCacheManager.FULL_MAX_HEIGHT,
                bitmap -> {
                    if (!running || currentIndex != expectedIndex) return;
                    if (bitmap == null) {
                        if (items.size() > 1 && consecutiveLoadFailures < items.size()) {
                            consecutiveLoadFailures++;
                            handler.removeCallbacks(retryRunnable);
                            handler.postDelayed(retryRunnable, 800L);
                            return;
                        }
                        // All network images failed: show built-in offline gallery art
                        String offlineUrl = OFFLINE_ASSETS[currentIndex % OFFLINE_ASSETS.length];
                        imageCache.loadBitmap(
                                offlineUrl,
                                ImageCacheManager.FULL_MAX_WIDTH,
                                ImageCacheManager.FULL_MAX_HEIGHT,
                                fallbackBmp -> {
                                    if (!running || currentIndex != expectedIndex) return;
                                    crossfadeTo(fallbackBmp, item.fallbackColor);
                                });
                        return;
                    }
                    consecutiveLoadFailures = 0;
                    crossfadeTo(bitmap, item.fallbackColor);
                });
    }

    private void crossfadeTo(Bitmap bitmap, int fallbackColor) {
        final ImageView incoming = showingLayerA ? layerB : layerA;
        final ImageView outgoing = showingLayerA ? layerA : layerB;
        showingLayerA = !showingLayerA;

        cancelAnimations();

        if (bitmap != null) {
            float aspect = bitmap.getHeight() > 0 ? (bitmap.getWidth() / (float) bitmap.getHeight()) : 1.77f;
            boolean needsEchoBackdrop = aspect < 1.0f; // vertical/portrait photos only
            if (needsEchoBackdrop) {
                incoming.setScaleType(ImageView.ScaleType.FIT_CENTER);
                Bitmap blurred = createBlurredEchoBackdrop(bitmap);
                if (blurred != null) {
                    BitmapDrawable bg = new BitmapDrawable(getResources(), blurred);
                    bg.setGravity(Gravity.FILL);
                    incoming.setBackground(bg);
                } else {
                    incoming.setBackgroundColor(Color.parseColor("#1D1C1A"));
                }
            } else {
                incoming.setScaleType(ImageView.ScaleType.CENTER_CROP);
                incoming.setBackgroundColor(Color.TRANSPARENT);
            }
            incoming.setImageBitmap(bitmap);
        } else {
            incoming.setImageDrawable(null);
            incoming.setBackgroundColor(fallbackColor != 0 ? fallbackColor : Color.parseColor("#232220"));
        }

        incoming.setScaleX(1.0f);
        incoming.setScaleY(1.0f);
        incoming.setAlpha(0f);
        incoming.bringToFront();

        activeFadeAnim = ObjectAnimator.ofFloat(incoming, View.ALPHA, 0f, 1f);
        activeFadeAnim.setDuration(FADE_DURATION_MS);
        activeFadeAnim.addListener(new AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(Animator animation) {
                outgoing.setAlpha(0f);
                outgoing.setImageDrawable(null);
                outgoing.setBackground(null);
            }
        });
        activeFadeAnim.start();

        if (motionEnabled) {
            long motionMs = intervalSec > 0 ? Math.max(intervalSec * 1000L, 15000L) : 45000L;
            ObjectAnimator sx = ObjectAnimator.ofFloat(incoming, View.SCALE_X, 1.0f, 1.06f);
            ObjectAnimator sy = ObjectAnimator.ofFloat(incoming, View.SCALE_Y, 1.0f, 1.06f);
            activeMotionAnim = new AnimatorSet();
            activeMotionAnim.playTogether(sx, sy);
            activeMotionAnim.setDuration(motionMs);
            activeMotionAnim.setInterpolator(new LinearInterpolator());
            activeMotionAnim.start();
        }
    }

    private void updateCaption(ArtItem item) {
        boolean isGenericLocal = "Family Photo".equals(item.title) && item.subtitle.isEmpty();
        if (!showCaptions || isGenericLocal || (item.title.isEmpty() && item.subtitle.isEmpty())) {
            captionBox.setVisibility(View.GONE);
            return;
        }
        captionBox.setVisibility(View.VISIBLE);
        captionTitle.setText(item.title);
        if (item.subtitle.isEmpty()) {
            captionSubtitle.setVisibility(View.GONE);
        } else {
            captionSubtitle.setVisibility(View.VISIBLE);
            captionSubtitle.setText(item.subtitle);
        }
    }

    private void scheduleNext() {
        handler.removeCallbacks(advanceRunnable);
        if (running && !paused && items.size() > 1 && intervalSec > 0) {
            handler.postDelayed(advanceRunnable, intervalSec * 1000L);
        }
    }

    private static Bitmap createBlurredEchoBackdrop(Bitmap src) {
        try {
            final int bw = 64;
            final int bh = 36;
            Bitmap small = Bitmap.createScaledBitmap(src, bw, bh, true);
            Bitmap out = small.copy(Bitmap.Config.ARGB_8888, true);
            if (small != src) small.recycle();

            int[] px = new int[bw * bh];
            int[] tmp = new int[bw * bh];
            out.getPixels(px, 0, bw, 0, 0, bw, bh);

            // Fast 2-pass separable box blur (radius 3)
            int r = 3;
            for (int pass = 0; pass < 2; pass++) {
                // Horizontal pass
                for (int y = 0; y < bh; y++) {
                    int row = y * bw;
                    for (int x = 0; x < bw; x++) {
                        int rr = 0, gg = 0, bb = 0, cnt = 0;
                        for (int k = -r; k <= r; k++) {
                            int nx = x + k;
                            if (nx >= 0 && nx < bw) {
                                int c = px[row + nx];
                                rr += (c >> 16) & 0xFF;
                                gg += (c >> 8) & 0xFF;
                                bb += c & 0xFF;
                                cnt++;
                            }
                        }
                        tmp[row + x] = Color.rgb(rr / cnt, gg / cnt, bb / cnt);
                    }
                }
                // Vertical pass
                for (int x = 0; x < bw; x++) {
                    for (int y = 0; y < bh; y++) {
                        int rr = 0, gg = 0, bb = 0, cnt = 0;
                        for (int k = -r; k <= r; k++) {
                            int ny = y + k;
                            if (ny >= 0 && ny < bh) {
                                int c = tmp[ny * bw + x];
                                rr += (c >> 16) & 0xFF;
                                gg += (c >> 8) & 0xFF;
                                bb += c & 0xFF;
                                cnt++;
                            }
                        }
                        px[y * bw + x] = Color.rgb(rr / cnt, gg / cnt, bb / cnt);
                    }
                }
            }
            out.setPixels(px, 0, bw, 0, 0, bw, bh);

            // Gentle dark scrim so the sharp foreground portrait pops
            Canvas c = new Canvas(out);
            c.drawColor(Color.argb(95, 10, 10, 10));
            return out;
        } catch (Exception ignored) {
            return null;
        }
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

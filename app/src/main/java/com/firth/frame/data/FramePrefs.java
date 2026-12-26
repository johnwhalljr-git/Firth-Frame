package com.firth.frame.data;

import android.content.Context;
import android.content.SharedPreferences;

import com.firth.frame.model.RemoteConfig;

/**
 * Persists user-chosen display options and cached remote catalog JSON.
 */
public final class FramePrefs {
    private static final String PREFS_NAME = "firth_frame_prefs";

    public static final String STYLE_MATTE = "MATTE";
    public static final String STYLE_FULL = "FULL";

    public static final String CLOCK_OFF = "OFF";
    public static final String CLOCK_CORNER = "CORNER"; // legacy alias for BOTTOM_RIGHT
    public static final String CLOCK_BOTTOM_RIGHT = "BOTTOM_RIGHT";
    public static final String CLOCK_BOTTOM_LEFT = "BOTTOM_LEFT";
    public static final String CLOCK_TOP_RIGHT = "TOP_RIGHT";
    public static final String CLOCK_TOP_LEFT = "TOP_LEFT";
    public static final String CLOCK_CENTER = "CENTER";

    public static final String FONT_SERIF = "SERIF";
    public static final String FONT_SANS = "SANS";
    public static final String FONT_CONDENSED = "CONDENSED";
    public static final String FONT_MONO = "MONO";

    private static final String KEY_COLLECTION_ID = "selected_collection_id";
    private static final String KEY_FRAME_STYLE = "frame_style";
    private static final String KEY_CLOCK_MODE = "clock_mode";
    private static final String KEY_CLOCK_FONT = "clock_font";
    private static final String KEY_INTERVAL_SEC = "interval_sec";
    private static final String KEY_MOTION_ENABLED = "motion_enabled";
    private static final String KEY_SHUFFLE_ENABLED = "shuffle_enabled";
    private static final String KEY_WEATHER_ENABLED = "weather_enabled";
    private static final String KEY_SHOW_CAPTIONS = "show_captions";
    private static final String KEY_CACHED_CATALOG = "cached_catalog_json";
    private static final String KEY_APPLIED_REVISION = "applied_config_revision";

    private final SharedPreferences prefs;

    public FramePrefs(Context context) {
        this.prefs = context.getApplicationContext().getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE);
    }

    public String getSelectedCollectionId() {
        return prefs.getString(KEY_COLLECTION_ID, "classics");
    }

    public void setSelectedCollectionId(String id) {
        prefs.edit().putString(KEY_COLLECTION_ID, id).apply();
    }

    public String getFrameStyle() {
        return prefs.getString(KEY_FRAME_STYLE, STYLE_MATTE);
    }

    public void setFrameStyle(String style) {
        prefs.edit().putString(KEY_FRAME_STYLE, style).apply();
    }

    public String cycleFrameStyle() {
        String next = STYLE_MATTE.equals(getFrameStyle()) ? STYLE_FULL : STYLE_MATTE;
        setFrameStyle(next);
        return next;
    }

    public String getClockMode() {
        String raw = prefs.getString(KEY_CLOCK_MODE, CLOCK_BOTTOM_RIGHT);
        return CLOCK_CORNER.equals(raw) ? CLOCK_BOTTOM_RIGHT : raw;
    }

    public void setClockMode(String mode) {
        prefs.edit().putString(KEY_CLOCK_MODE, mode).apply();
    }

    public String cycleClockMode() {
        String cur = getClockMode();
        String next;
        if (CLOCK_BOTTOM_RIGHT.equals(cur)) next = CLOCK_BOTTOM_LEFT;
        else if (CLOCK_BOTTOM_LEFT.equals(cur)) next = CLOCK_TOP_RIGHT;
        else if (CLOCK_TOP_RIGHT.equals(cur)) next = CLOCK_TOP_LEFT;
        else if (CLOCK_TOP_LEFT.equals(cur)) next = CLOCK_CENTER;
        else if (CLOCK_CENTER.equals(cur)) next = CLOCK_OFF;
        else next = CLOCK_BOTTOM_RIGHT;
        setClockMode(next);
        return next;
    }

    public String getClockFont() {
        return prefs.getString(KEY_CLOCK_FONT, FONT_SERIF);
    }

    public String cycleClockFont() {
        String cur = getClockFont();
        String next;
        if (FONT_SERIF.equals(cur)) next = FONT_SANS;
        else if (FONT_SANS.equals(cur)) next = FONT_CONDENSED;
        else if (FONT_CONDENSED.equals(cur)) next = FONT_MONO;
        else next = FONT_SERIF;
        prefs.edit().putString(KEY_CLOCK_FONT, next).apply();
        return next;
    }

    public int getIntervalSec() {
        return prefs.getInt(KEY_INTERVAL_SEC, 60);
    }

    public void setIntervalSec(int sec) {
        prefs.edit().putInt(KEY_INTERVAL_SEC, sec).apply();
    }

    public int cycleIntervalSec() {
        int cur = getIntervalSec();
        int next;
        if (cur == 30) next = 60;
        else if (cur == 60) next = 120;
        else if (cur == 120) next = 300;
        else if (cur == 300) next = 900;
        else if (cur == 900) next = 0;
        else next = 30;
        setIntervalSec(next);
        return next;
    }

    public boolean isMotionEnabled() {
        return prefs.getBoolean(KEY_MOTION_ENABLED, true);
    }

    public void setMotionEnabled(boolean enabled) {
        prefs.edit().putBoolean(KEY_MOTION_ENABLED, enabled).apply();
    }

    public boolean toggleMotion() {
        boolean next = !isMotionEnabled();
        setMotionEnabled(next);
        return next;
    }

    public boolean isShuffleEnabled() {
        return prefs.getBoolean(KEY_SHUFFLE_ENABLED, true);
    }

    public boolean toggleShuffle() {
        boolean next = !isShuffleEnabled();
        prefs.edit().putBoolean(KEY_SHUFFLE_ENABLED, next).apply();
        return next;
    }

    public boolean isWeatherEnabled() {
        return prefs.getBoolean(KEY_WEATHER_ENABLED, true);
    }

    public boolean toggleWeather() {
        boolean next = !isWeatherEnabled();
        prefs.edit().putBoolean(KEY_WEATHER_ENABLED, next).apply();
        return next;
    }

    public boolean isShowCaptions() {
        return prefs.getBoolean(KEY_SHOW_CAPTIONS, true);
    }

    public void setShowCaptions(boolean show) {
        prefs.edit().putBoolean(KEY_SHOW_CAPTIONS, show).apply();
    }

    public boolean toggleCaptions() {
        boolean next = !isShowCaptions();
        setShowCaptions(next);
        return next;
    }

    public String getCachedCatalogJson() {
        return prefs.getString(KEY_CACHED_CATALOG, null);
    }

    public void setCachedCatalogJson(String json) {
        prefs.edit().putString(KEY_CACHED_CATALOG, json).apply();
    }

    /**
     * Applies remote defaults only when John bumps configRevision in catalog.json,
     * allowing remote pushes without overriding her choices on every launch.
     */
    public void applyRemoteDefaultsIfNewRevision(RemoteConfig.DefaultSettings defaults) {
        if (defaults == null) return;
        int applied = prefs.getInt(KEY_APPLIED_REVISION, 0);
        if (defaults.configRevision > applied) {
            prefs.edit()
                    .putString(KEY_COLLECTION_ID, defaults.collectionId)
                    .putString(KEY_FRAME_STYLE, defaults.frameStyle)
                    .putString(KEY_CLOCK_MODE, defaults.clockMode)
                    .putInt(KEY_INTERVAL_SEC, defaults.intervalSec)
                    .putBoolean(KEY_MOTION_ENABLED, defaults.motionEnabled)
                    .putBoolean(KEY_SHOW_CAPTIONS, defaults.showCaptions)
                    .putInt(KEY_APPLIED_REVISION, defaults.configRevision)
                    .apply();
        }
    }
}

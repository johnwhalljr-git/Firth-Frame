package com.firth.frame.model;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Remote configuration, art catalog, feature flags, and OTA update metadata
 * fetched from GitHub (feed/catalog.json).
 */
public final class RemoteConfig {

    public static final class FeatureFlags {
        public final boolean allowStyleChoice;
        public final boolean allowClockChoice;
        public final boolean allowSpeedChoice;
        public final boolean allowMotionChoice;
        public final boolean allowCaptions;

        public FeatureFlags(
                boolean allowStyleChoice,
                boolean allowClockChoice,
                boolean allowSpeedChoice,
                boolean allowMotionChoice,
                boolean allowCaptions) {
            this.allowStyleChoice = allowStyleChoice;
            this.allowClockChoice = allowClockChoice;
            this.allowSpeedChoice = allowSpeedChoice;
            this.allowMotionChoice = allowMotionChoice;
            this.allowCaptions = allowCaptions;
        }

        public static FeatureFlags defaults() {
            return new FeatureFlags(true, true, true, true, true);
        }
    }

    public static final class DefaultSettings {
        public final int configRevision;
        public final String collectionId;
        public final String frameStyle;
        public final String clockMode;
        public final int intervalSec;
        public final boolean motionEnabled;
        public final boolean showCaptions;

        public DefaultSettings(
                int configRevision,
                String collectionId,
                String frameStyle,
                String clockMode,
                int intervalSec,
                boolean motionEnabled,
                boolean showCaptions) {
            this.configRevision = configRevision;
            this.collectionId = collectionId;
            this.frameStyle = frameStyle;
            this.clockMode = clockMode;
            this.intervalSec = intervalSec;
            this.motionEnabled = motionEnabled;
            this.showCaptions = showCaptions;
        }

        public static DefaultSettings defaults() {
            return new DefaultSettings(0, "classics", "MATTE", "CORNER", 120, true, true);
        }
    }

    public static final class UpdateInfo {
        public final int latestVersionCode;
        public final String latestVersionName;
        public final String apkUrl;
        public final String sha256;
        public final boolean forceUpdate;
        public final String releaseNotes;

        public UpdateInfo(
                int latestVersionCode,
                String latestVersionName,
                String apkUrl,
                String sha256,
                boolean forceUpdate,
                String releaseNotes) {
            this.latestVersionCode = latestVersionCode;
            this.latestVersionName = latestVersionName;
            this.apkUrl = apkUrl;
            this.sha256 = sha256;
            this.forceUpdate = forceUpdate;
            this.releaseNotes = releaseNotes;
        }

        public boolean hasUpdate(int currentVersionCode) {
            return latestVersionCode > currentVersionCode && apkUrl != null && !apkUrl.isEmpty();
        }
    }

    public final String appSubtitle;
    public final String announcementBanner;
    public final FeatureFlags featureFlags;
    public final DefaultSettings defaults;
    public final List<ArtCollection> collections;
    public final UpdateInfo updateInfo;

    public RemoteConfig(
            String appSubtitle,
            String announcementBanner,
            FeatureFlags featureFlags,
            DefaultSettings defaults,
            List<ArtCollection> collections,
            UpdateInfo updateInfo) {
        this.appSubtitle = appSubtitle;
        this.announcementBanner = announcementBanner;
        this.featureFlags = featureFlags;
        this.defaults = defaults;
        this.collections = collections == null ? Collections.emptyList() : Collections.unmodifiableList(collections);
        this.updateInfo = updateInfo;
    }

    public static RemoteConfig fromJson(String rawJson) throws JSONException {
        JSONObject root = new JSONObject(rawJson);
        String appSubtitle = optNonEmpty(root, "appSubtitle");
        String banner = optNonEmpty(root, "announcementBanner");

        JSONObject flagsObj = root.optJSONObject("featureFlags");
        FeatureFlags flags = flagsObj == null ? FeatureFlags.defaults() : new FeatureFlags(
                flagsObj.optBoolean("allowStyleChoice", true),
                flagsObj.optBoolean("allowClockChoice", true),
                flagsObj.optBoolean("allowSpeedChoice", true),
                flagsObj.optBoolean("allowMotionChoice", true),
                flagsObj.optBoolean("allowCaptions", true)
        );

        JSONObject defObj = root.optJSONObject("defaults");
        DefaultSettings defaults = defObj == null ? DefaultSettings.defaults() : new DefaultSettings(
                defObj.optInt("configRevision", 0),
                defObj.optString("collectionId", "classics"),
                defObj.optString("frameStyle", "MATTE"),
                defObj.optString("clockMode", "CORNER"),
                defObj.optInt("intervalSec", 120),
                defObj.optBoolean("motionEnabled", true),
                defObj.optBoolean("showCaptions", true)
        );

        List<ArtCollection> collections = new ArrayList<>();
        JSONArray colArr = root.optJSONArray("collections");
        if (colArr != null) {
            for (int i = 0; i < colArr.length(); i++) {
                JSONObject c = colArr.optJSONObject(i);
                if (c == null) continue;
                boolean enabled = c.optBoolean("enabled", true);
                if (!enabled) continue;

                List<ArtItem> items = new ArrayList<>();
                JSONArray itemsArr = c.optJSONArray("items");
                if (itemsArr != null) {
                    for (int j = 0; j < itemsArr.length(); j++) {
                        JSONObject it = itemsArr.optJSONObject(j);
                        if (it == null) continue;
                        String imageUrl = optNonEmpty(it, "imageUrl");
                        if (imageUrl == null) continue;
                        items.add(new ArtItem(
                                it.optString("id", "item_" + j),
                                it.optString("title", ""),
                                it.optString("subtitle", ""),
                                imageUrl,
                                0xFF232220
                        ));
                    }
                }
                if (items.isEmpty()) continue;

                String coverUrl = optNonEmpty(c, "coverUrl");
                if (coverUrl == null) coverUrl = items.get(0).imageUrl;

                collections.add(new ArtCollection(
                        c.optString("id", "col_" + i),
                        c.optString("title", "Gallery"),
                        c.optString("description", ""),
                        optNonEmpty(c, "badge"),
                        coverUrl,
                        true,
                        items
                ));
            }
        }

        UpdateInfo updateInfo = null;
        JSONObject updObj = root.optJSONObject("appUpdate");
        if (updObj != null) {
            updateInfo = new UpdateInfo(
                    updObj.optInt("latestVersionCode", 0),
                    updObj.optString("latestVersionName", ""),
                    optNonEmpty(updObj, "apkUrl"),
                    optNonEmpty(updObj, "sha256"),
                    updObj.optBoolean("forceUpdate", false),
                    optNonEmpty(updObj, "releaseNotes")
            );
        }

        return new RemoteConfig(appSubtitle, banner, flags, defaults, collections, updateInfo);
    }

    private static String optNonEmpty(JSONObject obj, String key) {
        if (!obj.has(key) || obj.isNull(key)) return null;
        String val = obj.optString(key, "").trim();
        return val.isEmpty() ? null : val;
    }
}

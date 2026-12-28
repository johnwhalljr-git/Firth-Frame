package com.firth.frame;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.os.Bundle;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.firth.frame.data.CatalogRepository;
import com.firth.frame.data.FramePrefs;
import com.firth.frame.data.LocalPhotoStore;
import com.firth.frame.model.ArtCollection;
import com.firth.frame.model.RemoteConfig;
import com.firth.frame.render.ImageCacheManager;
import com.firth.frame.update.UpdateManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Friendly 10-foot TV home screen for Firth Frame.
 * Keeps D-pad focus rock-solid when toggling options or double-clicking galleries.
 */
public final class MainActivity extends Activity {

    private FramePrefs prefs;
    private CatalogRepository repository;
    private ImageCacheManager imageCache;
    private UpdateManager updateManager;
    private RemoteConfig currentConfig;

    private TextView subtitleView;
    private TextView memoryStatusView;
    private TextView bannerView;
    private ScrollView mainScrollView;
    private Button startArtButton;
    private Button updateButton;
    private RecyclerView galleryList;
    private LinearLayout optionsContainer;
    private GalleryAdapter galleryAdapter;

    // Live references to option value TextViews so clicks update IN PLACE without losing D-pad focus
    private TextView styleValueTv;
    private TextView clockValueTv;
    private TextView fontValueTv;
    private TextView speedValueTv;
    private TextView motionValueTv;
    private TextView shuffleValueTv;
    private TextView captionsValueTv;
    private TextView weatherValueTv;
    private RemoteConfig.FeatureFlags builtFlags;

    // Force-update overlay views
    private FrameLayout forceUpdateOverlay;
    private TextView forceUpdateStatus;
    private Button forceInstallButton;
    private File stagedUpdateApk;
    private boolean updateCheckInFlight = false;
    private long lastAutoCheckMs = 0L;
    private final java.util.concurrent.ExecutorService ioExecutor =
            java.util.concurrent.Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = new FramePrefs(this);
        repository = new CatalogRepository(prefs);
        imageCache = ImageCacheManager.getInstance(this);
        updateManager = new UpdateManager(this);

        buildUi();
        currentConfig = repository.loadCachedOrFallback();
        renderConfig(currentConfig, true);
        checkForRemoteUpdate(true);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshOptionValuesInPlace();
        refreshLocalDataAsync();
        // SingleTask launches hit onResume() instead of onCreate() when reopening from Home
        checkForRemoteUpdate(false);
    }

    private void refreshLocalDataAsync() {
        ioExecutor.execute(() -> {
            LocalPhotoStore photoStore = new LocalPhotoStore(this);
            List<ArtCollection> localCols = photoStore.buildCollections();
            int count = photoStore.count();
            double photosMb = photoStore.getTotalStorageBytes() / (1024.0 * 1024.0);
            double cacheMb = imageCache != null ? imageCache.getDiskCacheBytes() / (1024.0 * 1024.0) : 0.0;
            runOnUiThread(() -> {
                if (isDestroyed()) return;
                if (currentConfig != null && galleryAdapter != null) {
                    List<ArtCollection> merged = new ArrayList<>(localCols);
                    if (currentConfig.collections != null) merged.addAll(currentConfig.collections);
                    galleryAdapter.setCollections(merged, prefs.getSelectedCollectionId());
                }
                if (memoryStatusView != null) {
                    Runtime rt = Runtime.getRuntime();
                    long ramMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
                    memoryStatusView.setText(String.format(
                            java.util.Locale.US,
                            "App RAM: %d MB  •  Family Photos: %d / %d (%.1f MB)  •  Art Cache: %.1f / 100 MB",
                            ramMb, count, LocalPhotoStore.getMaxPhotos(), photosMb, cacheMb));
                }
            });
        });
    }

    private void checkForRemoteUpdate(boolean force) {
        if (updateCheckInFlight) return;
        if (forceUpdateOverlay != null && forceUpdateOverlay.getVisibility() == View.VISIBLE) return;
        long now = System.currentTimeMillis();
        if (!force && (now - lastAutoCheckMs) < 15_000L) return;
        updateCheckInFlight = true;
        lastAutoCheckMs = now;
        repository.refreshAsync((config, fromNetwork) -> {
            updateCheckInFlight = false;
            currentConfig = config;
            renderConfig(config, false);
            if (fromNetwork && updateManager.isUpdateAvailable(config.updateInfo)) {
                handleAvailableUpdate(config.updateInfo);
            } else if (fromNetwork) {
                updateManager.cleanupStaleApks();
            }
        });
    }

    @Override
    protected void onDestroy() {
        ioExecutor.shutdownNow();
        if (repository != null) repository.shutdown();
        if (updateManager != null) updateManager.shutdown();
        super.onDestroy();
    }

    @Override
    public void onTrimMemory(int level) {
        super.onTrimMemory(level);
        if (level >= TRIM_MEMORY_MODERATE && imageCache != null) {
            imageCache.trimMemory();
        }
    }

    private void buildUi() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(getColor(R.color.bg_gallery));

        ScrollView scroll = new ScrollView(this);
        this.mainScrollView = scroll;
        scroll.setFillViewport(true);
        scroll.setClipChildren(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setClipChildren(false);
        content.setClipToPadding(false);
        content.setPadding(dp(48), dp(32), dp(48), dp(36));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header row
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setClipChildren(false);
        content.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        header.addView(titleCol, titleLp);

        TextView titleView = new TextView(this);
        titleView.setText(R.string.app_name);
        titleView.setTextColor(getColor(R.color.text_primary));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 32);
        titleView.setTypeface(Typeface.SERIF, Typeface.BOLD);
        titleCol.addView(titleView);

        subtitleView = new TextView(this);
        subtitleView.setText(R.string.default_subtitle);
        subtitleView.setTextColor(getColor(R.color.text_secondary));
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        titleCol.addView(subtitleView);

        updateButton = new Button(this);
        updateButton.setText("Up to Date • v" + BuildConfig.VERSION_NAME);
        updateButton.setTextColor(getColor(R.color.text_primary));
        updateButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        updateButton.setBackgroundResource(R.drawable.secondary_button_bg);
        updateButton.setPadding(dp(22), dp(12), dp(22), dp(12));
        attachFocusScale(updateButton);
        updateButton.setOnClickListener(v -> {
            if (stagedUpdateApk != null && stagedUpdateApk.exists()) {
                updateManager.launchInstaller(this, stagedUpdateApk);
            } else if (currentConfig != null && updateManager.isUpdateAvailable(currentConfig.updateInfo)) {
                triggerManualOrStagedUpdate();
            } else {
                Toast.makeText(this, "Checking for updates...", Toast.LENGTH_SHORT).show();
                repository.refreshAsync((cfg, fromNetwork) -> {
                    currentConfig = cfg;
                    renderConfig(cfg, false);
                    if (!fromNetwork) {
                        Toast.makeText(this, "Could not reach GitHub right now.", Toast.LENGTH_SHORT).show();
                    } else if (updateManager.isUpdateAvailable(cfg.updateInfo)) {
                        handleAvailableUpdate(cfg.updateInfo);
                    } else {
                        Toast.makeText(this, "You have the latest version!", Toast.LENGTH_SHORT).show();
                    }
                });
            }
        });
        LinearLayout.LayoutParams updLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        updLp.setMarginEnd(dp(16));
        header.addView(updateButton, updLp);

        startArtButton = new Button(this);
        startArtButton.setText(R.string.start_art_mode);
        startArtButton.setTextColor(Color.parseColor("#181715"));
        startArtButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        startArtButton.setTypeface(Typeface.DEFAULT_BOLD);
        startArtButton.setBackgroundResource(R.drawable.primary_button_bg);
        startArtButton.setPadding(dp(28), dp(14), dp(28), dp(14));
        attachFocusScale(startArtButton);
        startArtButton.setOnClickListener(v -> openArtDisplay(prefs.getSelectedCollectionId()));
        header.addView(startArtButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Optional announcement banner
        bannerView = new TextView(this);
        bannerView.setTextColor(getColor(R.color.accent_gold));
        bannerView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        bannerView.setBackgroundColor(Color.parseColor("#24221D"));
        bannerView.setPadding(dp(20), dp(10), dp(20), dp(10));
        bannerView.setVisibility(View.GONE);
        LinearLayout.LayoutParams banLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        banLp.setMargins(0, dp(14), 0, 0);
        content.addView(bannerView, banLp);

        // Galleries Section
        TextView galleriesHeader = createSectionHeader(getString(R.string.section_galleries)
                + "  (Click once to select, twice to view)");
        content.addView(galleriesHeader);

        galleryList = new RecyclerView(this);
        galleryList.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        galleryList.setClipChildren(false);
        galleryList.setClipToPadding(false);
        galleryList.setPadding(dp(4), dp(10), dp(4), dp(10));
        galleryList.setItemAnimator(null);
        galleryAdapter = new GalleryAdapter();
        galleryList.setAdapter(galleryAdapter);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(250));
        listLp.setMargins(0, dp(4), 0, 0);
        content.addView(galleryList, listLp);

        // Simple Options Section (2 clean rows so cards are spacious and never wrap)
        TextView optionsHeader = createSectionHeader(getString(R.string.section_options));
        content.addView(optionsHeader);

        optionsContainer = new LinearLayout(this);
        optionsContainer.setOrientation(LinearLayout.VERTICAL);
        optionsContainer.setClipChildren(false);
        optionsContainer.setClipToPadding(false);
        LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        optLp.setMargins(0, dp(10), 0, 0);
        content.addView(optionsContainer, optLp);

        // Subtle memory & storage indicator at bottom
        memoryStatusView = new TextView(this);
        memoryStatusView.setTextColor(getColor(R.color.text_secondary));
        memoryStatusView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        memoryStatusView.setAlpha(0.75f);
        LinearLayout.LayoutParams memLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        memLp.setMargins(0, dp(14), 0, 0);
        content.addView(memoryStatusView, memLp);
        refreshMemoryStatus();

        // Force-update overlay (hidden unless forceUpdate is active)
        forceUpdateOverlay = buildForceUpdateOverlay();
        forceUpdateOverlay.setVisibility(View.GONE);
        root.addView(forceUpdateOverlay, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        setContentView(root);
        startArtButton.requestFocus();
    }

    private TextView createSectionHeader(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextColor(getColor(R.color.text_primary));
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 19);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(20), 0, 0);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void renderConfig(RemoteConfig config, boolean forceRebuildOptions) {
        if (config == null) return;
        subtitleView.setText(config.appSubtitle != null
                ? config.appSubtitle
                : getString(R.string.default_subtitle));

        if (config.announcementBanner != null) {
            bannerView.setText(config.announcementBanner);
            bannerView.setVisibility(View.VISIBLE);
        } else {
            bannerView.setVisibility(View.GONE);
        }

        galleryAdapter.setCollections(buildDisplayCollections(config), prefs.getSelectedCollectionId());

        RemoteConfig.FeatureFlags flags = config.featureFlags != null
                ? config.featureFlags
                : RemoteConfig.FeatureFlags.defaults();
        if (forceRebuildOptions || !flagsEqual(builtFlags, flags)) {
            buildOptionsGrid(flags);
        } else {
            refreshOptionValuesInPlace();
        }

        if (updateManager.isUpdateAvailable(config.updateInfo)) {
            updateButton.setText("Update Available (v" + config.updateInfo.latestVersionName + ")");
        } else {
            updateButton.setText("Up to Date • v" + BuildConfig.VERSION_NAME);
        }
    }

    private List<ArtCollection> buildDisplayCollections(RemoteConfig config) {
        List<ArtCollection> list = new ArrayList<>();
        list.addAll(new LocalPhotoStore(this).buildCollections());
        if (config != null && config.collections != null) {
            list.addAll(config.collections);
        }
        return list;
    }

    private void refreshMemoryStatus() {
        if (memoryStatusView == null) return;
        Runtime rt = Runtime.getRuntime();
        long ramMb = (rt.totalMemory() - rt.freeMemory()) / (1024L * 1024L);
        LocalPhotoStore photoStore = new LocalPhotoStore(this);
        int count = photoStore.count();
        double photosMb = photoStore.getTotalStorageBytes() / (1024.0 * 1024.0);
        double cacheMb = imageCache != null ? imageCache.getDiskCacheBytes() / (1024.0 * 1024.0) : 0.0;
        memoryStatusView.setText(String.format(
                java.util.Locale.US,
                "App RAM: %d MB  •  Family Photos: %d / %d (%.1f MB)  •  Art Cache: %.1f / 100 MB",
                ramMb, count, LocalPhotoStore.getMaxPhotos(), photosMb, cacheMb));
    }

    private static boolean flagsEqual(RemoteConfig.FeatureFlags a, RemoteConfig.FeatureFlags b) {
        if (a == null || b == null) return false;
        return a.allowStyleChoice == b.allowStyleChoice
                && a.allowClockChoice == b.allowClockChoice
                && a.allowSpeedChoice == b.allowSpeedChoice
                && a.allowMotionChoice == b.allowMotionChoice
                && a.allowCaptions == b.allowCaptions;
    }

    private void buildOptionsGrid(RemoteConfig.FeatureFlags f) {
        builtFlags = f;
        optionsContainer.removeAllViews();
        styleValueTv = null;
        clockValueTv = null;
        fontValueTv = null;
        speedValueTv = null;
        motionValueTv = null;
        shuffleValueTv = null;
        captionsValueTv = null;
        weatherValueTv = null;

        List<View> cards = new ArrayList<>();

        if (f.allowStyleChoice) {
            OptionCardHolder h = createOptionCard("Frame Style", formatStyle(prefs.getFrameStyle()), v -> {
                prefs.cycleFrameStyle();
                refreshOptionValuesInPlace();
            });
            styleValueTv = h.valueTv;
            cards.add(h.card);
        }
        if (f.allowClockChoice) {
            OptionCardHolder h = createOptionCard("Clock & Weather", formatClock(prefs.getClockMode()), v -> {
                prefs.cycleClockMode();
                refreshOptionValuesInPlace();
            });
            clockValueTv = h.valueTv;
            cards.add(h.card);

            OptionCardHolder fh = createOptionCard("Clock Font", formatFont(prefs.getClockFont()), v -> {
                prefs.cycleClockFont();
                refreshOptionValuesInPlace();
            });
            fontValueTv = fh.valueTv;
            cards.add(fh.card);
        }
        if (f.allowSpeedChoice) {
            OptionCardHolder h = createOptionCard("Change Photo", formatInterval(prefs.getIntervalSec()), v -> {
                prefs.cycleIntervalSec();
                refreshOptionValuesInPlace();
            });
            speedValueTv = h.valueTv;
            cards.add(h.card);
        }
        if (f.allowMotionChoice) {
            OptionCardHolder h = createOptionCard("Gentle Motion", prefs.isMotionEnabled() ? "On" : "Off", v -> {
                prefs.toggleMotion();
                refreshOptionValuesInPlace();
            });
            motionValueTv = h.valueTv;
            cards.add(h.card);
        }
        {
            OptionCardHolder h = createOptionCard("Shuffle", prefs.isShuffleEnabled() ? "On" : "Off", v -> {
                prefs.toggleShuffle();
                refreshOptionValuesInPlace();
            });
            shuffleValueTv = h.valueTv;
            cards.add(h.card);
        }
        if (f.allowCaptions) {
            OptionCardHolder h = createOptionCard("Art Titles", prefs.isShowCaptions() ? "Show" : "Hide", v -> {
                prefs.toggleCaptions();
                refreshOptionValuesInPlace();
            });
            captionsValueTv = h.valueTv;
            cards.add(h.card);
        }
        {
            OptionCardHolder h = createOptionCard("Local Weather", prefs.isWeatherEnabled() ? "On" : "Off", v -> {
                prefs.toggleWeather();
                refreshOptionValuesInPlace();
            });
            weatherValueTv = h.valueTv;
            cards.add(h.card);
        }
        {
            OptionCardHolder h = createOptionCard("Add Photos", "Scan QR Code", v ->
                    startActivity(new Intent(this, UploadActivity.class)));
            cards.add(h.card);
        }

        // Lay out cards in clean rows of 4 so every card is spacious on a 65" TV
        int perRow = 4;
        for (int i = 0; i < cards.size(); i += perRow) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setClipChildren(false);
            row.setClipToPadding(false);
            row.setPadding(dp(4), dp(6), dp(4), dp(6));

            int end = Math.min(i + perRow, cards.size());
            for (int j = i; j < end; j++) {
                LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                        0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
                lp.setMarginEnd(j < i + perRow - 1 ? dp(14) : 0);
                row.addView(cards.get(j), lp);
            }
            // Add invisible spacers to keep column alignment consistent on the second row
            for (int k = end; k < i + perRow; k++) {
                View spacer = new View(this);
                LinearLayout.LayoutParams spLp = new LinearLayout.LayoutParams(
                        0, 1, 1f);
                spLp.setMarginEnd(k < i + perRow - 1 ? dp(14) : 0);
                row.addView(spacer, spLp);
            }
            optionsContainer.addView(row, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        }
    }

    private void refreshOptionValuesInPlace() {
        if (styleValueTv != null) styleValueTv.setText(formatStyle(prefs.getFrameStyle()));
        if (clockValueTv != null) clockValueTv.setText(formatClock(prefs.getClockMode()));
        if (fontValueTv != null) fontValueTv.setText(formatFont(prefs.getClockFont()));
        if (speedValueTv != null) speedValueTv.setText(formatInterval(prefs.getIntervalSec()));
        if (motionValueTv != null) motionValueTv.setText(prefs.isMotionEnabled() ? "On" : "Off");
        if (shuffleValueTv != null) shuffleValueTv.setText(prefs.isShuffleEnabled() ? "On" : "Off");
        if (captionsValueTv != null) captionsValueTv.setText(prefs.isShowCaptions() ? "Show" : "Hide");
        if (weatherValueTv != null) weatherValueTv.setText(prefs.isWeatherEnabled() ? "On" : "Off");
    }

    private static final class OptionCardHolder {
        final LinearLayout card;
        final TextView valueTv;

        OptionCardHolder(LinearLayout card, TextView valueTv) {
            this.card = card;
            this.valueTv = valueTv;
        }
    }

    private OptionCardHolder createOptionCard(String label, String value, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackgroundResource(R.drawable.card_bg);
        card.setPadding(dp(20), dp(14), dp(20), dp(14));
        attachFocusScale(card);
        card.setOnClickListener(onClick);

        TextView labelTv = new TextView(this);
        labelTv.setText(label);
        labelTv.setTextColor(getColor(R.color.text_secondary));
        labelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        labelTv.setSingleLine(true);
        card.addView(labelTv);

        TextView valueTv = new TextView(this);
        valueTv.setText(value);
        valueTv.setTextColor(getColor(R.color.text_primary));
        valueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 18);
        valueTv.setTypeface(Typeface.DEFAULT_BOLD);
        valueTv.setSingleLine(true);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.setMargins(0, dp(4), 0, 0);
        card.addView(valueTv, vLp);

        return new OptionCardHolder(card, valueTv);
    }

    private void showForceUpdateOverlay(boolean show) {
        if (show) {
            mainScrollView.setDescendantFocusability(ViewGroup.FOCUS_BLOCK_DESCENDANTS);
            mainScrollView.setEnabled(false);
            forceUpdateOverlay.setVisibility(View.VISIBLE);
            forceUpdateOverlay.bringToFront();
            forceUpdateOverlay.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            forceUpdateOverlay.requestFocus();
        } else {
            forceUpdateOverlay.setVisibility(View.GONE);
            mainScrollView.setEnabled(true);
            mainScrollView.setDescendantFocusability(ViewGroup.FOCUS_AFTER_DESCENDANTS);
            startArtButton.requestFocus();
        }
    }

    private void handleAvailableUpdate(RemoteConfig.UpdateInfo info) {
        if (info == null) return;
        if (info.forceUpdate) {
            stagedUpdateApk = null;
            showForceUpdateOverlay(true);
            forceUpdateStatus.setText("Downloading update v" + info.latestVersionName + "...");
            forceInstallButton.setClickable(false);
            forceInstallButton.setFocusable(true);
            forceInstallButton.setAlpha(0.55f);
            forceInstallButton.setText("Downloading...");
            forceInstallButton.requestFocus();
            updateManager.downloadUpdateAsync(info, new UpdateManager.DownloadCallback() {
                @Override
                public void onReady(File apkFile) {
                    stagedUpdateApk = apkFile;
                    String notes = info.releaseNotes != null ? "\n\n" + info.releaseNotes : "";
                    forceUpdateStatus.setText("Firth Frame v" + info.latestVersionName + " is ready." + notes);
                    forceInstallButton.setAlpha(1f);
                    forceInstallButton.setClickable(true);
                    forceInstallButton.setFocusable(true);
                    forceInstallButton.setText(R.string.install_update_now);
                    forceInstallButton.requestFocus();
                }

                @Override
                public void onError(String message) {
                    showForceUpdateOverlay(false);
                    Toast.makeText(MainActivity.this, "Update error: " + message, Toast.LENGTH_LONG).show();
                }
            });
        } else {
            updateButton.setText("Update Available (v" + info.latestVersionName + ")");
        }
    }

    private void triggerManualOrStagedUpdate() {
        if (stagedUpdateApk != null && stagedUpdateApk.exists()) {
            updateManager.launchInstaller(this, stagedUpdateApk);
            return;
        }
        if (currentConfig == null || currentConfig.updateInfo == null) return;
        updateButton.setText("Downloading...");
        updateButton.setEnabled(false);
        updateManager.downloadUpdateAsync(currentConfig.updateInfo, new UpdateManager.DownloadCallback() {
            @Override
            public void onReady(File apkFile) {
                stagedUpdateApk = apkFile;
                updateButton.setEnabled(true);
                updateButton.setText(R.string.install_update_now);
                updateManager.launchInstaller(MainActivity.this, apkFile);
            }

            @Override
            public void onError(String message) {
                updateButton.setEnabled(true);
                updateButton.setText(R.string.update_available);
                Toast.makeText(MainActivity.this, "Update failed: " + message, Toast.LENGTH_LONG).show();
            }
        });
    }

    private FrameLayout buildForceUpdateOverlay() {
        FrameLayout overlay = new FrameLayout(this);
        overlay.setBackgroundColor(Color.argb(235, 18, 18, 17));
        overlay.setClickable(true);
        overlay.setFocusable(false);
        overlay.setFocusableInTouchMode(false);

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setBackgroundResource(R.drawable.card_bg);
        box.setPadding(dp(40), dp(32), dp(40), dp(32));

        TextView title = new TextView(this);
        title.setText(R.string.force_update_title);
        title.setTextColor(getColor(R.color.accent_gold));
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 26);
        title.setTypeface(Typeface.SERIF, Typeface.BOLD);
        box.addView(title);

        forceUpdateStatus = new TextView(this);
        forceUpdateStatus.setText(R.string.force_update_body);
        forceUpdateStatus.setTextColor(getColor(R.color.text_primary));
        forceUpdateStatus.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        forceUpdateStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(dp(520), ViewGroup.LayoutParams.WRAP_CONTENT);
        stLp.setMargins(0, dp(16), 0, dp(24));
        box.addView(forceUpdateStatus, stLp);

        forceInstallButton = new Button(this);
        forceInstallButton.setText(R.string.install_update_now);
        forceInstallButton.setTextColor(Color.parseColor("#181715"));
        forceInstallButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        forceInstallButton.setTypeface(Typeface.DEFAULT_BOLD);
        forceInstallButton.setBackgroundResource(R.drawable.primary_button_bg);
        forceInstallButton.setPadding(dp(32), dp(14), dp(32), dp(14));
        forceInstallButton.setOnClickListener(v -> {
            if (stagedUpdateApk != null && stagedUpdateApk.exists()) {
                updateManager.launchInstaller(this, stagedUpdateApk);
            }
        });
        box.addView(forceInstallButton);

        FrameLayout.LayoutParams boxLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.CENTER);
        overlay.addView(box, boxLp);
        return overlay;
    }

    @Override
    public boolean dispatchKeyEvent(android.view.KeyEvent event) {
        if (forceUpdateOverlay != null && forceUpdateOverlay.getVisibility() == View.VISIBLE) {
            int code = event.getKeyCode();
            if (code == android.view.KeyEvent.KEYCODE_DPAD_CENTER
                    || code == android.view.KeyEvent.KEYCODE_ENTER
                    || code == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER) {
                if (event.getAction() == android.view.KeyEvent.ACTION_UP
                        && stagedUpdateApk != null && stagedUpdateApk.exists()) {
                    updateManager.launchInstaller(this, stagedUpdateApk);
                }
                return true;
            }
        }
        return super.dispatchKeyEvent(event);
    }

    private void openArtDisplay(String collectionId) {
        Intent intent = new Intent(this, ArtDisplayActivity.class);
        intent.putExtra("collection_id", collectionId);
        startActivity(intent);
    }

    private static String formatStyle(String style) {
        return FramePrefs.STYLE_FULL.equals(style) ? "Full Screen" : "Museum Mat";
    }

    private static String formatClock(String mode) {
        if (FramePrefs.CLOCK_OFF.equals(mode)) return "Off";
        if (FramePrefs.CLOCK_CENTER.equals(mode)) return "Center";
        if (FramePrefs.CLOCK_TOP_LEFT.equals(mode)) return "Top Left";
        if (FramePrefs.CLOCK_TOP_RIGHT.equals(mode)) return "Top Right";
        if (FramePrefs.CLOCK_BOTTOM_LEFT.equals(mode)) return "Bottom Left";
        return "Bottom Right";
    }

    private static String formatFont(String font) {
        if (FramePrefs.FONT_SANS.equals(font)) return "Modern Sans";
        if (FramePrefs.FONT_CONDENSED.equals(font)) return "Sleek Thin";
        if (FramePrefs.FONT_MONO.equals(font)) return "Typewriter";
        return "Classic Serif";
    }

    private static String formatInterval(int sec) {
        if (sec <= 0) return "One Photo";
        if (sec < 60) return sec + " sec";
        return (sec / 60) + " min";
    }

    private static void attachFocusScale(View view) {
        view.setOnFocusChangeListener((v, hasFocus) -> {
            float target = hasFocus ? 1.04f : 1.0f;
            v.animate().scaleX(target).scaleY(target).setDuration(140).start();
        });
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }

    private final class GalleryAdapter extends RecyclerView.Adapter<GalleryAdapter.Holder> {
        private final List<ArtCollection> data = new ArrayList<>();
        private String selectedId = "";

        void setCollections(List<ArtCollection> items, String newSelectedId) {
            String targetSelected = newSelectedId != null ? newSelectedId : "";
            // Avoid full RecyclerView reset if collections haven't changed
            if (items != null && items.size() == data.size()) {
                boolean same = true;
                for (int i = 0; i < items.size(); i++) {
                    ArtCollection a = items.get(i);
                    ArtCollection b = data.get(i);
                    if (!a.id.equals(b.id) || a.items.size() != b.items.size()
                            || !a.coverUrl.equals(b.coverUrl)) {
                        same = false;
                        break;
                    }
                }
                if (same) {
                    updateSelectedIdInPlace(targetSelected);
                    return;
                }
            }
            data.clear();
            if (items != null) data.addAll(items);
            this.selectedId = targetSelected;
            notifyDataSetChanged();
        }

        void updateSelectedIdInPlace(String newSelectedId) {
            String target = newSelectedId != null ? newSelectedId : "";
            if (target.equals(selectedId)) return;
            String prev = selectedId;
            selectedId = target;
            for (int i = 0; i < data.size(); i++) {
                String id = data.get(i).id;
                if (id.equals(prev) || id.equals(selectedId)) {
                    notifyItemChanged(i, "selection");
                }
            }
        }

        @Override
        public Holder onCreateViewHolder(ViewGroup parent, int viewType) {
            LinearLayout card = new LinearLayout(parent.getContext());
            card.setOrientation(LinearLayout.VERTICAL);
            card.setFocusable(true);
            card.setClickable(true);
            card.setBackgroundResource(R.drawable.card_bg);
            card.setPadding(dp(12), dp(12), dp(12), dp(12));
            attachFocusScale(card);
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(dp(260), dp(224));
            lp.setMarginEnd(dp(16));
            card.setLayoutParams(lp);

            FrameLayout thumbFrame = new FrameLayout(parent.getContext());
            ImageView thumb = new ImageView(parent.getContext());
            thumb.setScaleType(ImageView.ScaleType.CENTER_CROP);
            thumb.setBackgroundColor(Color.parseColor("#2A2824"));
            thumbFrame.addView(thumb, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

            TextView badge = new TextView(parent.getContext());
            badge.setText("Active ✓");
            badge.setTextColor(Color.parseColor("#141413"));
            badge.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
            badge.setTypeface(Typeface.DEFAULT_BOLD);
            badge.setBackgroundResource(R.drawable.badge_active_bg);
            badge.setPadding(dp(10), dp(4), dp(10), dp(4));
            FrameLayout.LayoutParams badgeLp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.TOP | Gravity.END);
            badgeLp.setMargins(0, dp(8), dp(8), 0);
            thumbFrame.addView(badge, badgeLp);

            card.addView(thumbFrame, new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(134)));

            TextView title = new TextView(parent.getContext());
            title.setTextColor(getColor(R.color.text_primary));
            title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
            title.setTypeface(Typeface.DEFAULT_BOLD);
            title.setSingleLine(true);
            title.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams tLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            tLp.setMargins(0, dp(10), 0, 0);
            card.addView(title, tLp);

            TextView desc = new TextView(parent.getContext());
            desc.setTextColor(getColor(R.color.text_secondary));
            desc.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            desc.setSingleLine(true);
            desc.setEllipsize(TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams dLp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            dLp.setMargins(0, dp(2), 0, 0);
            card.addView(desc, dLp);

            return new Holder(card, thumb, badge, title, desc);
        }

        @Override
        public void onBindViewHolder(Holder h, int position, List<Object> payloads) {
            if (!payloads.isEmpty()) {
                ArtCollection col = data.get(position);
                boolean isSelected = col.id.equals(selectedId);
                h.itemView.setSelected(isSelected);
                h.badge.setVisibility(isSelected ? View.VISIBLE : View.GONE);
                return;
            }
            onBindViewHolder(h, position);
        }

        @Override
        public void onBindViewHolder(Holder h, int position) {
            ArtCollection col = data.get(position);
            boolean isSelected = col.id.equals(selectedId);
            h.itemView.setSelected(isSelected);
            h.badge.setVisibility(isSelected ? View.VISIBLE : View.GONE);
            h.title.setText(col.title);
            String countText = col.items.size() + (col.items.size() == 1 ? " photo" : " photos");
            h.desc.setText(col.description.isEmpty() ? countText : col.description + " • " + countText);

            if (!col.coverUrl.equals(h.boundUrl)) {
                h.thumb.setImageDrawable(null);
                h.boundUrl = col.coverUrl;
                imageCache.loadBitmap(col.coverUrl, 480, 270, bmp -> {
                    if (bmp != null && col.coverUrl.equals(h.boundUrl)) {
                        h.thumb.setImageBitmap(bmp);
                    }
                });
            }

            h.itemView.setOnClickListener(v -> {
                if (col.id.equals(prefs.getSelectedCollectionId())) {
                    openArtDisplay(col.id);
                } else {
                    prefs.setSelectedCollectionId(col.id);
                    updateSelectedIdInPlace(col.id);
                    Toast.makeText(MainActivity.this,
                            col.title + " selected! Press OK again to start.",
                            Toast.LENGTH_SHORT).show();
                }
            });
        }

        @Override
        public int getItemCount() {
            return data.size();
        }

        final class Holder extends RecyclerView.ViewHolder {
            final ImageView thumb;
            final TextView badge;
            final TextView title;
            final TextView desc;
            String boundUrl;

            Holder(View itemView, ImageView thumb, TextView badge, TextView title, TextView desc) {
                super(itemView);
                this.thumb = thumb;
                this.badge = badge;
                this.title = title;
                this.desc = desc;
            }
        }
    }
}

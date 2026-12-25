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
import com.firth.frame.model.ArtCollection;
import com.firth.frame.model.RemoteConfig;
import com.firth.frame.render.ImageCacheManager;
import com.firth.frame.update.UpdateManager;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Friendly 10-foot TV home screen for Firth Frame.
 * Lets her pick a gallery, toggle simple display options, start Art Mode immediately,
 * and install pushed updates with a single OK press.
 */
public final class MainActivity extends Activity {

    private FramePrefs prefs;
    private CatalogRepository repository;
    private ImageCacheManager imageCache;
    private UpdateManager updateManager;
    private RemoteConfig currentConfig;

    private TextView subtitleView;
    private TextView bannerView;
    private Button startArtButton;
    private Button updateButton;
    private RecyclerView galleryList;
    private LinearLayout optionsRow;
    private GalleryAdapter galleryAdapter;

    // Force-update overlay views
    private FrameLayout forceUpdateOverlay;
    private TextView forceUpdateStatus;
    private Button forceInstallButton;
    private File stagedUpdateApk;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        prefs = new FramePrefs(this);
        repository = new CatalogRepository(prefs);
        imageCache = ImageCacheManager.getInstance(this);
        updateManager = new UpdateManager(this);

        buildUi();
        currentConfig = repository.loadCachedOrFallback();
        renderConfig(currentConfig);

        // Fetch latest catalog, remote feature flags, and update info from GitHub
        repository.refreshAsync((config, fromNetwork) -> {
            currentConfig = config;
            renderConfig(config);
            if (fromNetwork && updateManager.isUpdateAvailable(config.updateInfo)) {
                handleAvailableUpdate(config.updateInfo);
            } else if (fromNetwork) {
                updateManager.cleanupStaleApks();
            }
        });
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (currentConfig != null) {
            renderConfig(currentConfig);
        }
    }

    @Override
    protected void onDestroy() {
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
        scroll.setFillViewport(true);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(48), dp(36), dp(48), dp(36));
        scroll.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // Header row
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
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
        subtitleView.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        titleCol.addView(subtitleView);

        updateButton = new Button(this);
        updateButton.setText(R.string.update_available);
        updateButton.setTextColor(getColor(R.color.text_primary));
        updateButton.setTextSize(TypedValue.COMPLEX_UNIT_SP, 15);
        updateButton.setBackgroundResource(R.drawable.secondary_button_bg);
        updateButton.setPadding(dp(22), dp(12), dp(22), dp(12));
        updateButton.setVisibility(View.GONE);
        updateButton.setOnClickListener(v -> triggerManualOrStagedUpdate());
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
        banLp.setMargins(0, dp(16), 0, 0);
        content.addView(bannerView, banLp);

        // Galleries Section
        TextView galleriesHeader = createSectionHeader(getString(R.string.section_galleries));
        content.addView(galleriesHeader);

        galleryList = new RecyclerView(this);
        galleryList.setLayoutManager(new LinearLayoutManager(this, LinearLayoutManager.HORIZONTAL, false));
        galleryList.setClipToPadding(false);
        galleryList.setItemAnimator(null);
        galleryAdapter = new GalleryAdapter();
        galleryList.setAdapter(galleryAdapter);
        LinearLayout.LayoutParams listLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(245));
        listLp.setMargins(0, dp(12), 0, 0);
        content.addView(galleryList, listLp);

        // Simple Options Section
        TextView optionsHeader = createSectionHeader(getString(R.string.section_options));
        content.addView(optionsHeader);

        optionsRow = new LinearLayout(this);
        optionsRow.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams optLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        optLp.setMargins(0, dp(12), 0, 0);
        content.addView(optionsRow, optLp);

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
        tv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 20);
        tv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, dp(26), 0, 0);
        tv.setLayoutParams(lp);
        return tv;
    }

    private void renderConfig(RemoteConfig config) {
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

        galleryAdapter.setCollections(config.collections, prefs.getSelectedCollectionId());
        rebuildOptionsRow(config.featureFlags);

        if (updateManager.isUpdateAvailable(config.updateInfo)) {
            updateButton.setVisibility(View.VISIBLE);
        } else {
            updateButton.setVisibility(View.GONE);
        }
    }

    private void rebuildOptionsRow(RemoteConfig.FeatureFlags flags) {
        optionsRow.removeAllViews();
        RemoteConfig.FeatureFlags f = flags != null ? flags : RemoteConfig.FeatureFlags.defaults();

        if (f.allowStyleChoice) {
            addOptionCard("Frame Style", formatStyle(prefs.getFrameStyle()), v -> {
                prefs.cycleFrameStyle();
                rebuildOptionsRow(f);
            });
        }
        if (f.allowClockChoice) {
            addOptionCard("Clock", formatClock(prefs.getClockMode()), v -> {
                prefs.cycleClockMode();
                rebuildOptionsRow(f);
            });
        }
        if (f.allowSpeedChoice) {
            addOptionCard("Change Photo", formatInterval(prefs.getIntervalSec()), v -> {
                prefs.cycleIntervalSec();
                rebuildOptionsRow(f);
            });
        }
        if (f.allowMotionChoice) {
            addOptionCard("Gentle Motion", prefs.isMotionEnabled() ? "On" : "Off", v -> {
                prefs.toggleMotion();
                rebuildOptionsRow(f);
            });
        }
        addOptionCard("Shuffle", prefs.isShuffleEnabled() ? "On" : "Off", v -> {
            prefs.toggleShuffle();
            rebuildOptionsRow(f);
        });
        if (f.allowCaptions) {
            addOptionCard("Art Titles", prefs.isShowCaptions() ? "Show" : "Hide", v -> {
                prefs.toggleCaptions();
                rebuildOptionsRow(f);
            });
        }

        addOptionCard("App Version", "v" + BuildConfig.VERSION_NAME + " • Check", v -> {
            Toast.makeText(this, "Checking for updates...", Toast.LENGTH_SHORT).show();
            repository.refreshAsync((cfg, fromNetwork) -> {
                currentConfig = cfg;
                renderConfig(cfg);
                if (!fromNetwork) {
                    Toast.makeText(this, "Could not reach GitHub right now.", Toast.LENGTH_SHORT).show();
                } else if (updateManager.isUpdateAvailable(cfg.updateInfo)) {
                    handleAvailableUpdate(cfg.updateInfo);
                } else {
                    Toast.makeText(this, "You have the latest version!", Toast.LENGTH_SHORT).show();
                }
            });
        });
    }

    private void addOptionCard(String label, String value, View.OnClickListener onClick) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setFocusable(true);
        card.setClickable(true);
        card.setBackgroundResource(R.drawable.card_bg);
        card.setPadding(dp(18), dp(14), dp(18), dp(14));
        attachFocusScale(card);
        card.setOnClickListener(onClick);

        TextView labelTv = new TextView(this);
        labelTv.setText(label);
        labelTv.setTextColor(getColor(R.color.text_secondary));
        labelTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        card.addView(labelTv);

        TextView valueTv = new TextView(this);
        valueTv.setText(value);
        valueTv.setTextColor(getColor(R.color.text_primary));
        valueTv.setTextSize(TypedValue.COMPLEX_UNIT_SP, 17);
        valueTv.setTypeface(Typeface.DEFAULT_BOLD);
        LinearLayout.LayoutParams vLp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        vLp.setMargins(0, dp(4), 0, 0);
        card.addView(valueTv, vLp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMarginEnd(dp(12));
        optionsRow.addView(card, lp);
    }

    private void handleAvailableUpdate(RemoteConfig.UpdateInfo info) {
        if (info == null) return;
        if (info.forceUpdate) {
            forceUpdateOverlay.setVisibility(View.VISIBLE);
            forceUpdateStatus.setText("Downloading update v" + info.latestVersionName + "...");
            forceInstallButton.setEnabled(false);
            forceInstallButton.setText("Downloading...");
            updateManager.downloadUpdateAsync(info, new UpdateManager.DownloadCallback() {
                @Override
                public void onReady(File apkFile) {
                    stagedUpdateApk = apkFile;
                    String notes = info.releaseNotes != null ? "\n\n" + info.releaseNotes : "";
                    forceUpdateStatus.setText("Firth Frame v" + info.latestVersionName + " is ready." + notes);
                    forceInstallButton.setEnabled(true);
                    forceInstallButton.setText(R.string.install_update_now);
                    forceInstallButton.requestFocus();
                }

                @Override
                public void onError(String message) {
                    forceUpdateOverlay.setVisibility(View.GONE);
                    Toast.makeText(MainActivity.this, "Update error: " + message, Toast.LENGTH_LONG).show();
                }
            });
        } else {
            updateButton.setVisibility(View.VISIBLE);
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
        overlay.setFocusable(true);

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
        return "Corner";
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

        void setCollections(List<ArtCollection> items, String selectedId) {
            data.clear();
            if (items != null) data.addAll(items);
            this.selectedId = selectedId != null ? selectedId : "";
            notifyDataSetChanged();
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
            RecyclerView.LayoutParams lp = new RecyclerView.LayoutParams(dp(260), dp(230));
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
                    ViewGroup.LayoutParams.MATCH_PARENT, dp(136)));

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
        public void onBindViewHolder(Holder h, int position) {
            ArtCollection col = data.get(position);
            boolean isSelected = col.id.equals(selectedId);
            h.itemView.setSelected(isSelected);
            h.badge.setVisibility(isSelected ? View.VISIBLE : View.GONE);
            h.title.setText(col.title);
            String countText = col.items.size() + (col.items.size() == 1 ? " photo" : " photos");
            h.desc.setText(col.description.isEmpty() ? countText : col.description + " • " + countText);

            h.thumb.setImageDrawable(null);
            h.boundUrl = col.coverUrl;
            imageCache.loadBitmap(col.coverUrl, 480, 270, bmp -> {
                if (bmp != null && col.coverUrl.equals(h.boundUrl)) {
                    h.thumb.setImageBitmap(bmp);
                }
            });

            h.itemView.setOnClickListener(v -> {
                if (col.id.equals(prefs.getSelectedCollectionId())) {
                    // Second click (or fast double-click) on a gallery opens Art Mode immediately
                    openArtDisplay(col.id);
                } else {
                    String prevId = selectedId;
                    prefs.setSelectedCollectionId(col.id);
                    selectedId = col.id;
                    for (int i = 0; i < data.size(); i++) {
                        String id = data.get(i).id;
                        if (id.equals(prevId) || id.equals(selectedId)) {
                            notifyItemChanged(i);
                        }
                    }
                    Toast.makeText(MainActivity.this,
                            col.title + " selected! Click again to start.",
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

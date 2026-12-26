package com.firth.frame;

import android.service.dreams.DreamService;

import com.firth.frame.data.BuiltinCatalog;
import com.firth.frame.data.CatalogRepository;
import com.firth.frame.data.FramePrefs;
import com.firth.frame.data.LocalPhotoStore;
import com.firth.frame.model.ArtCollection;
import com.firth.frame.model.ArtItem;
import com.firth.frame.model.RemoteConfig;
import com.firth.frame.render.ArtStageView;

import java.util.List;

/**
 * System screensaver service (Google TV Ambient Mode replacement).
 * Activated automatically when the TV sits idle after one-time ADB setup.
 */
public final class FrameDreamService extends DreamService {

    private ArtStageView stageView;
    private FramePrefs prefs;
    private CatalogRepository repository;

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();
        setInteractive(false);
        setFullscreen(true);
        setScreenBright(true);

        prefs = new FramePrefs(this);
        repository = new CatalogRepository(prefs);
        stageView = new ArtStageView(this);
        setContentView(stageView);

        RemoteConfig initial = repository.loadCachedOrFallback();
        applyConfig(initial);
    }

    @Override
    public void onDreamingStarted() {
        super.onDreamingStarted();
        if (stageView != null) {
            stageView.start();
        }
        // Silently refresh remote catalog in background so new family photos appear automatically
        if (repository != null) {
            repository.refreshAsync((config, fromNetwork) -> {
                if (!fromNetwork || stageView == null) return;
                List<ArtItem> items = resolveActiveItems(config);
                if (!stageView.matchesConfiguration(
                        items,
                        prefs.getFrameStyle(),
                        prefs.getClockMode(),
                        prefs.getClockFont(),
                        prefs.getIntervalSec(),
                        prefs.isMotionEnabled(),
                        prefs.isShowCaptions(),
                        prefs.isShuffleEnabled(),
                        prefs.isWeatherEnabled())) {
                    applyConfig(config);
                    stageView.start();
                }
            });
        }
    }

    @Override
    public void onDreamingStopped() {
        if (stageView != null) {
            stageView.stop();
        }
        if (repository != null) {
            repository.shutdown();
        }
        super.onDreamingStopped();
    }

    private List<ArtItem> resolveActiveItems(RemoteConfig config) {
        String id = prefs.getSelectedCollectionId();
        if (id != null && (LocalPhotoStore.COLLECTION_ID.equals(id)
                || id.startsWith(LocalPhotoStore.ALBUM_PREFIX))) {
            ArtCollection local = new LocalPhotoStore(this).buildCollectionById(id);
            if (local != null && !local.items.isEmpty()) return local.items;
        }
        return BuiltinCatalog.resolveItems(config, id);
    }

    private void applyConfig(RemoteConfig config) {
        List<ArtItem> items = resolveActiveItems(config);
        stageView.configure(
                items,
                prefs.getFrameStyle(),
                prefs.getClockMode(),
                prefs.getClockFont(),
                prefs.getIntervalSec(),
                prefs.isMotionEnabled(),
                prefs.isShowCaptions(),
                prefs.isShuffleEnabled(),
                prefs.isWeatherEnabled()
        );
    }
}

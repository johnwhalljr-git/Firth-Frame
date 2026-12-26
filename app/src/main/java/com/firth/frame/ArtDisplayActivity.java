package com.firth.frame;

import android.app.Activity;
import android.os.Bundle;
import android.view.KeyEvent;
import android.view.WindowManager;
import android.widget.Toast;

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
 * Full-screen "Art Mode Now" activity so she can display art anytime
 * without waiting for the TV idle timeout. Left/Right skips artwork; Back exits.
 */
public final class ArtDisplayActivity extends Activity {

    private ArtStageView stageView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        FramePrefs prefs = new FramePrefs(this);
        CatalogRepository repository = new CatalogRepository(prefs);
        RemoteConfig config = repository.loadCachedOrFallback();

        String collectionId = getIntent().getStringExtra("collection_id");
        if (collectionId == null) {
            collectionId = prefs.getSelectedCollectionId();
        }
        List<ArtItem> items = null;
        if (collectionId != null && (LocalPhotoStore.COLLECTION_ID.equals(collectionId)
                || collectionId.startsWith(LocalPhotoStore.ALBUM_PREFIX))) {
            ArtCollection local = new LocalPhotoStore(this).buildCollectionById(collectionId);
            if (local != null) items = local.items;
        }
        if (items == null) {
            items = BuiltinCatalog.resolveItems(config, collectionId);
        }

        stageView = new ArtStageView(this);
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
        setContentView(stageView);
    }

    @Override
    protected void onResume() {
        super.onResume();
        if (stageView != null) {
            stageView.start();
        }
    }

    @Override
    protected void onPause() {
        if (stageView != null) {
            stageView.stop();
        }
        super.onPause();
    }

    @Override
    public boolean onKeyDown(int keyCode, KeyEvent event) {
        if (keyCode == KeyEvent.KEYCODE_DPAD_RIGHT || keyCode == KeyEvent.KEYCODE_DPAD_CENTER) {
            stageView.nextArtwork();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_DPAD_LEFT) {
            stageView.previousArtwork();
            return true;
        }
        if (keyCode == KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_PAUSE
                || keyCode == KeyEvent.KEYCODE_MEDIA_PLAY) {
            boolean isPaused = stageView.togglePause();
            Toast.makeText(this, isPaused ? "Paused" : "Resumed", Toast.LENGTH_SHORT).show();
            return true;
        }
        return super.onKeyDown(keyCode, event);
    }
}

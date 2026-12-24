package com.firth.frame;

import android.content.Context;

import com.firth.frame.data.FramePrefs;
import com.firth.frame.model.RemoteConfig;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class FramePrefsTest {

    @Test
    public void appliesRemoteDefaultsOnlyOncePerRevision() {
        Context ctx = RuntimeEnvironment.getApplication();
        FramePrefs prefs = new FramePrefs(ctx);

        RemoteConfig.DefaultSettings rev1 = new RemoteConfig.DefaultSettings(
                1, "family", FramePrefs.STYLE_FULL, FramePrefs.CLOCK_OFF, 300, false, false);
        prefs.applyRemoteDefaultsIfNewRevision(rev1);

        assertEquals("family", prefs.getSelectedCollectionId());
        assertEquals(FramePrefs.STYLE_FULL, prefs.getFrameStyle());
        assertEquals(FramePrefs.CLOCK_OFF, prefs.getClockMode());
        assertEquals(300, prefs.getIntervalSec());
        assertFalse(prefs.isMotionEnabled());

        // User changes style back to MATTE; re-applying same revision must not overwrite it
        prefs.setFrameStyle(FramePrefs.STYLE_MATTE);
        prefs.applyRemoteDefaultsIfNewRevision(rev1);
        assertEquals(FramePrefs.STYLE_MATTE, prefs.getFrameStyle());
    }
}

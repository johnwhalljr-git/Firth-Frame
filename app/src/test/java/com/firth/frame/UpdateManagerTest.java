package com.firth.frame;

import android.content.Context;

import com.firth.frame.model.RemoteConfig;
import com.firth.frame.update.UpdateManager;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class UpdateManagerTest {

    @Test
    public void isUpdateAvailableChecksVersionAndUrl() {
        Context ctx = RuntimeEnvironment.getApplication();
        UpdateManager mgr = new UpdateManager(ctx);
        try {
            RemoteConfig.UpdateInfo older = new RemoteConfig.UpdateInfo(
                    1, "1.0.0", "https://example.com/a.apk", "abc", false, "");
            assertFalse(mgr.isUpdateAvailable(older));

            RemoteConfig.UpdateInfo newerNoUrl = new RemoteConfig.UpdateInfo(
                    999, "9.9.9", "", "abc", false, "");
            assertFalse(mgr.isUpdateAvailable(newerNoUrl));

            RemoteConfig.UpdateInfo newer = new RemoteConfig.UpdateInfo(
                    999, "9.9.9", "https://example.com/a.apk", "abc", true, "");
            assertTrue(mgr.isUpdateAvailable(newer));
        } finally {
            mgr.shutdown();
        }
    }

    @Test
    public void missingUrlReportsErrorPromptly() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        UpdateManager mgr = new UpdateManager(ctx);
        try {
            CountDownLatch latch = new CountDownLatch(1);
            AtomicReference<String> errorRef = new AtomicReference<>();
            RemoteConfig.UpdateInfo bad = new RemoteConfig.UpdateInfo(
                    999, "9.9.9", "", null, true, "");
            mgr.downloadUpdateAsync(bad, new UpdateManager.DownloadCallback() {
                @Override
                public void onReady(File apkFile) {
                    latch.countDown();
                }

                @Override
                public void onError(String message) {
                    errorRef.set(message);
                    latch.countDown();
                }
            });
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            latch.await(2, TimeUnit.SECONDS);
            org.robolectric.Shadows.shadowOf(android.os.Looper.getMainLooper()).idle();
            assertNotNull(errorRef.get());
        } finally {
            mgr.shutdown();
        }
    }
}

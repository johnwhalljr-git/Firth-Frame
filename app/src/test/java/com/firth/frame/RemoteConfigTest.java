package com.firth.frame;

import com.firth.frame.model.RemoteConfig;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class RemoteConfigTest {

    @Test
    public void parsesCollectionsFlagsAndForceUpdate() throws Exception {
        String json = "{\n" +
                "  \"appSubtitle\": \"Living Room Gallery\",\n" +
                "  \"announcementBanner\": \"New Christmas photos added!\",\n" +
                "  \"featureFlags\": {\n" +
                "    \"allowStyleChoice\": true,\n" +
                "    \"allowClockChoice\": false\n" +
                "  },\n" +
                "  \"defaults\": {\n" +
                "    \"configRevision\": 3,\n" +
                "    \"collectionId\": \"family\",\n" +
                "    \"frameStyle\": \"FULL\",\n" +
                "    \"clockMode\": \"OFF\",\n" +
                "    \"intervalSec\": 300,\n" +
                "    \"motionEnabled\": false\n" +
                "  },\n" +
                "  \"collections\": [\n" +
                "    {\n" +
                "      \"id\": \"family\",\n" +
                "      \"title\": \"Family Photos\",\n" +
                "      \"description\": \"Recent trips\",\n" +
                "      \"enabled\": true,\n" +
                "      \"items\": [\n" +
                "        { \"id\": \"p1\", \"title\": \"Beach\", \"subtitle\": \"Summer 2026\", \"imageUrl\": \"https://example.com/1.jpg\" }\n" +
                "      ]\n" +
                "    },\n" +
                "    {\n" +
                "      \"id\": \"hidden\",\n" +
                "      \"title\": \"Disabled\",\n" +
                "      \"enabled\": false,\n" +
                "      \"items\": [\n" +
                "        { \"id\": \"p2\", \"title\": \"Hidden\", \"imageUrl\": \"https://example.com/2.jpg\" }\n" +
                "      ]\n" +
                "    }\n" +
                "  ],\n" +
                "  \"appUpdate\": {\n" +
                "    \"latestVersionCode\": 2,\n" +
                "    \"latestVersionName\": \"1.1.0\",\n" +
                "    \"apkUrl\": \"https://example.com/app.apk\",\n" +
                "    \"sha256\": \"abc123\",\n" +
                "    \"forceUpdate\": true,\n" +
                "    \"releaseNotes\": \"Added smoother fades\"\n" +
                "  }\n" +
                "}";

        RemoteConfig cfg = RemoteConfig.fromJson(json);
        assertEquals("Living Room Gallery", cfg.appSubtitle);
        assertEquals("New Christmas photos added!", cfg.announcementBanner);
        assertTrue(cfg.featureFlags.allowStyleChoice);
        assertFalse(cfg.featureFlags.allowClockChoice);
        assertEquals(3, cfg.defaults.configRevision);
        assertEquals("family", cfg.defaults.collectionId);
        assertEquals(1, cfg.collections.size());
        assertEquals("https://example.com/1.jpg", cfg.collections.get(0).coverUrl);
        assertNotNull(cfg.updateInfo);
        assertTrue(cfg.updateInfo.forceUpdate);
        assertTrue(cfg.updateInfo.hasUpdate(1));
        assertFalse(cfg.updateInfo.hasUpdate(2));
    }
}

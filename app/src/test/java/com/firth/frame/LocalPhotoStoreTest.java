package com.firth.frame;

import android.content.Context;

import com.firth.frame.data.LocalPhotoStore;

import org.json.JSONArray;
import org.json.JSONObject;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

import java.io.File;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 34)
public class LocalPhotoStoreTest {

    @Test
    public void albumCrudAndSanitizationWorkSafely() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        LocalPhotoStore store = new LocalPhotoStore(ctx);

        // Sanitization strips HTML quotes, newlines, backticks, and template dollars
        String id = store.createAlbum("  Grandkids `\"<$test>\n  ");
        assertNotNull(id);
        JSONArray albums = new JSONObject(store.getAlbumsJson()).getJSONArray("albums");
        assertEquals(1, albums.length());
        String name = albums.getJSONObject(0).getString("name");
        assertFalse(name.contains("`"));
        assertFalse(name.contains("$"));
        assertFalse(name.contains("<"));
        assertFalse(name.contains("\""));

        // Path traversal rejected
        assertNull(store.getPhotoFile("../secret.jpg"));
        assertNull(store.getPhotoFile("sub/photo.jpg"));

        // Rename & delete album
        assertTrue(store.renameAlbum(id, "Summer 2026"));
        albums = new JSONObject(store.getAlbumsJson()).getJSONArray("albums");
        assertEquals("Summer 2026", albums.getJSONObject(0).getString("name"));

        assertTrue(store.deleteAlbum(id));
        albums = new JSONObject(store.getAlbumsJson()).getJSONArray("albums");
        assertEquals(0, albums.length());
    }

    @Test
    public void moveAndDeletePruneStaleAlbumReferences() throws Exception {
        Context ctx = RuntimeEnvironment.getApplication();
        LocalPhotoStore store = new LocalPhotoStore(ctx);
        String a1 = store.createAlbum("One");
        String a2 = store.createAlbum("Two");

        File dir = new File(ctx.getFilesDir(), "family_photos");
        File p = new File(dir, "photo_test_move.jpg");
        assertTrue(p.createNewFile());

        assertTrue(store.addPhotoToAlbum(a1, p.getName()));
        assertTrue(store.movePhoto(a1, a2, p.getName()));

        JSONArray albums = new JSONObject(store.getAlbumsJson()).getJSONArray("albums");
        assertEquals(0, albums.getJSONObject(0).getJSONArray("photos").length());
        assertEquals(1, albums.getJSONObject(1).getJSONArray("photos").length());

        assertTrue(store.deletePhoto(p.getName()));
        albums = new JSONObject(store.getAlbumsJson()).getJSONArray("albums");
        assertEquals(0, albums.getJSONObject(1).getJSONArray("photos").length());
    }
}

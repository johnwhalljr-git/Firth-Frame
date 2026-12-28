package com.firth.frame.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import com.firth.frame.model.ArtCollection;
import com.firth.frame.model.ArtItem;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Stores phone-uploaded family photos locally on the TV (app internal storage),
 * resizing and applying EXIF rotation on ingest, plus lightweight albums.json metadata.
 */
public final class LocalPhotoStore {

    public static final String COLLECTION_ID = "family_local";
    public static final String ALBUM_PREFIX = "family_album_";
    private static final int MAX_DIM_W = 1920;
    private static final int MAX_DIM_H = 1080;
    private static final int JPEG_QUALITY = 85;
    private static final int MAX_PHOTOS = 200;
    private static final int MAX_ALBUMS = 30;
    private static final int MAX_ALBUM_NAME_LEN = 32;
    private static final Object IO_LOCK = new Object();

    private final File photosDir;
    private final File albumsFile;

    public static int getMaxPhotos() {
        return MAX_PHOTOS;
    }

    public LocalPhotoStore(Context context) {
        this.photosDir = new File(context.getApplicationContext().getFilesDir(), "family_photos");
        if (!photosDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            photosDir.mkdirs();
        }
        this.albumsFile = new File(photosDir, "albums.json");
    }

    public File saveUploadedImage(InputStream in) throws Exception {
        return saveUploadedImage(in, null);
    }

    public File saveUploadedImage(InputStream in, String albumId) throws Exception {
        synchronized (IO_LOCK) {
        File rawTmp = new File(photosDir, "upload_" + System.nanoTime() + ".tmp");
        try {
            try (FileOutputStream out = new FileOutputStream(rawTmp)) {
                byte[] buf = new byte[16384];
                int len;
                long total = 0;
                long maxBytes = 100L * 1024L * 1024L;
                while ((len = in.read(buf)) != -1) {
                    total += len;
                    if (total > maxBytes) {
                        throw new IllegalStateException("File too large (max 100 MB).");
                    }
                    out.write(buf, 0, len);
                }
            }

            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(rawTmp.getAbsolutePath(), bounds);
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
                throw new IllegalArgumentException("Not a valid image file.");
            }

            int sample = 1;
            // Allow ~2040x1530 (e.g. 200 MP at sample=8 -> ~6 MB RGB_565) for crisp 65" quality
            while ((bounds.outWidth / sample) > (MAX_DIM_W * 1.2)
                    || (bounds.outHeight / sample) > (MAX_DIM_H * 1.5)) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap decoded = BitmapFactory.decodeFile(rawTmp.getAbsolutePath(), opts);
            if (decoded == null) {
                throw new IllegalArgumentException("Could not decode image.");
            }

            Bitmap rotated = applyExifOrientation(rawTmp.getAbsolutePath(), decoded);
            String filename = String.format(Locale.US, "photo_%d.jpg", System.currentTimeMillis());
            File target = new File(photosDir, filename);
            int suffix = 1;
            while (target.exists()) {
                filename = String.format(Locale.US, "photo_%d_%d.jpg", System.currentTimeMillis(), suffix++);
                target = new File(photosDir, filename);
            }

            try (FileOutputStream out = new FileOutputStream(target)) {
                rotated.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
            }
            if (rotated != decoded) {
                rotated.recycle();
            }
            decoded.recycle();

            if (albumId != null && !albumId.isEmpty()) {
                addPhotoToAlbumInternal(albumId, target.getName());
            }
            enforceLimit();
            return target;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            rawTmp.delete();
        }
        }
    }

    public List<File> listPhotoFiles() {
        synchronized (IO_LOCK) {
            File[] files = photosDir.listFiles((dir, name) ->
                    name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png"));
            if (files == null || files.length == 0) return new ArrayList<>();
            Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
            return new ArrayList<>(Arrays.asList(files));
        }
    }

    public int count() {
        return listPhotoFiles().size();
    }

    public long getTotalStorageBytes() {
        synchronized (IO_LOCK) {
            long total = 0;
            for (File f : listPhotoFiles()) {
                total += f.length();
            }
            return total;
        }
    }

    public File getPhotoFile(String name) {
        if (name == null || name.contains("/") || name.contains("\\") || name.contains("..")) {
            return null;
        }
        File f = new File(photosDir, name);
        return f.exists() && f.isFile() ? f : null;
    }

    public boolean deletePhoto(String name) {
        synchronized (IO_LOCK) {
            File f = getPhotoFile(name);
            if (f == null || !f.delete()) return false;
            removePhotoFromAllAlbums(name);
            return true;
        }
    }

    public boolean rotatePhoto90(String name) {
        synchronized (IO_LOCK) {
        File f = getPhotoFile(name);
        if (f == null) return false;
        try {
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            Bitmap src = BitmapFactory.decodeFile(f.getAbsolutePath(), opts);
            if (src == null) return false;
            Matrix matrix = new Matrix();
            matrix.postRotate(90);
            Bitmap rotated = Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), matrix, true);
            try (FileOutputStream out = new FileOutputStream(f)) {
                rotated.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out);
            }
            if (rotated != src) rotated.recycle();
            src.recycle();
            return true;
        } catch (Exception ignored) {
            return false;
        }
        }
    }

    // --- Album Management (albums.json) ---

    public String getAlbumsJson() {
        synchronized (IO_LOCK) {
        try {
            JSONArray albums = readAlbumsArray();
            // Filter out stale filenames that no longer exist on disk
            JSONArray clean = new JSONArray();
            for (int i = 0; i < albums.length(); i++) {
                JSONObject a = albums.optJSONObject(i);
                if (a == null) continue;
                JSONArray photos = a.optJSONArray("photos");
                JSONArray validPhotos = new JSONArray();
                if (photos != null) {
                    for (int j = 0; j < photos.length(); j++) {
                        String fn = photos.optString(j, "");
                        if (getPhotoFile(fn) != null) {
                            validPhotos.put(fn);
                        }
                    }
                }
                JSONObject out = new JSONObject();
                out.put("id", a.optString("id"));
                out.put("name", a.optString("name"));
                out.put("photos", validPhotos);
                clean.put(out);
            }
            return new JSONObject().put("albums", clean).toString();
        } catch (Exception e) {
            return "{\"albums\":[]}";
        }
        }
    }

    public String createAlbum(String rawName) {
        synchronized (IO_LOCK) {
        String name = sanitizeAlbumName(rawName);
        if (name.isEmpty()) return null;
        try {
            JSONArray albums = readAlbumsArray();
            if (albums.length() >= MAX_ALBUMS) return null;
            String id = "a" + System.currentTimeMillis();
            JSONObject obj = new JSONObject();
            obj.put("id", id);
            obj.put("name", name);
            obj.put("photos", new JSONArray());
            albums.put(obj);
            writeAlbumsArray(albums);
            return id;
        } catch (Exception ignored) {
            return null;
        }
        }
    }

    public boolean renameAlbum(String albumId, String rawName) {
        synchronized (IO_LOCK) {
        String name = sanitizeAlbumName(rawName);
        if (!isValidAlbumId(albumId) || name.isEmpty()) return false;
        try {
            JSONArray albums = readAlbumsArray();
            for (int i = 0; i < albums.length(); i++) {
                JSONObject a = albums.optJSONObject(i);
                if (a != null && albumId.equals(a.optString("id"))) {
                    a.put("name", name);
                    writeAlbumsArray(albums);
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
        }
    }

    public boolean deleteAlbum(String albumId) {
        synchronized (IO_LOCK) {
        if (!isValidAlbumId(albumId)) return false;
        try {
            JSONArray albums = readAlbumsArray();
            JSONArray next = new JSONArray();
            boolean removed = false;
            for (int i = 0; i < albums.length(); i++) {
                JSONObject a = albums.optJSONObject(i);
                if (a != null && albumId.equals(a.optString("id"))) {
                    removed = true;
                } else if (a != null) {
                    next.put(a);
                }
            }
            if (removed) writeAlbumsArray(next);
            return removed;
        } catch (Exception ignored) {
            return false;
        }
        }
    }

    public boolean addPhotoToAlbum(String albumId, String filename) {
        synchronized (IO_LOCK) {
            return addPhotoToAlbumInternal(albumId, filename);
        }
    }

    private boolean addPhotoToAlbumInternal(String albumId, String filename) {
        if (!isValidAlbumId(albumId) || getPhotoFile(filename) == null) return false;
        try {
            JSONArray albums = readAlbumsArray();
            for (int i = 0; i < albums.length(); i++) {
                JSONObject a = albums.optJSONObject(i);
                if (a != null && albumId.equals(a.optString("id"))) {
                    JSONArray photos = a.optJSONArray("photos");
                    if (photos == null) {
                        photos = new JSONArray();
                        a.put("photos", photos);
                    }
                    for (int j = 0; j < photos.length(); j++) {
                        if (filename.equals(photos.optString(j))) {
                            return true; // already present
                        }
                    }
                    photos.put(filename);
                    writeAlbumsArray(albums);
                    return true;
                }
            }
        } catch (Exception ignored) {}
        return false;
    }

    public boolean removePhotoFromAlbum(String albumId, String filename) {
        synchronized (IO_LOCK) {
        if (!isValidAlbumId(albumId) || filename == null) return false;
        try {
            JSONArray albums = readAlbumsArray();
            for (int i = 0; i < albums.length(); i++) {
                JSONObject a = albums.optJSONObject(i);
                if (a != null && albumId.equals(a.optString("id"))) {
                    JSONArray photos = a.optJSONArray("photos");
                    if (photos == null) return false;
                    JSONArray next = new JSONArray();
                    boolean removed = false;
                    for (int j = 0; j < photos.length(); j++) {
                        String fn = photos.optString(j, "");
                        if (filename.equals(fn)) {
                            removed = true;
                        } else if (!fn.isEmpty()) {
                            next.put(fn);
                        }
                    }
                    if (removed) {
                        a.put("photos", next);
                        writeAlbumsArray(albums);
                    }
                    return removed;
                }
            }
        } catch (Exception ignored) {}
        return false;
        }
    }

    /**
     * Moves a photo from one album (or unassigned) into another album (or unassigned if toAlbumId is empty).
     */
    public boolean movePhoto(String fromAlbumId, String toAlbumId, String filename) {
        synchronized (IO_LOCK) {
        if (getPhotoFile(filename) == null) return false;
        boolean changed = false;
        if (fromAlbumId != null && !fromAlbumId.isEmpty() && isValidAlbumId(fromAlbumId)) {
            changed = removePhotoFromAlbum(fromAlbumId, filename);
        } else {
            // Moving from All/Unassigned into a specific album leaves it in target
            changed = true;
        }
        if (toAlbumId != null && !toAlbumId.isEmpty() && isValidAlbumId(toAlbumId)) {
            return addPhotoToAlbumInternal(toAlbumId, filename);
        }
        return changed;
        }
    }

    private void removePhotoFromAllAlbums(String filename) {
        try {
            JSONArray albums = readAlbumsArray();
            boolean changed = false;
            for (int i = 0; i < albums.length(); i++) {
                JSONObject a = albums.optJSONObject(i);
                if (a == null) continue;
                JSONArray photos = a.optJSONArray("photos");
                if (photos == null) continue;
                JSONArray next = new JSONArray();
                for (int j = 0; j < photos.length(); j++) {
                    String fn = photos.optString(j, "");
                    if (filename.equals(fn)) {
                        changed = true;
                    } else if (!fn.isEmpty()) {
                        next.put(fn);
                    }
                }
                a.put("photos", next);
            }
            if (changed) writeAlbumsArray(albums);
        } catch (Exception ignored) {}
    }

    public List<ArtCollection> buildCollections() {
        synchronized (IO_LOCK) {
        List<ArtCollection> result = new ArrayList<>();
        ArtCollection all = buildCollection();
        if (all != null) {
            result.add(all);
        }
        try {
            JSONArray albums = readAlbumsArray();
            for (int i = 0; i < albums.length(); i++) {
                JSONObject a = albums.optJSONObject(i);
                if (a == null) continue;
                String id = a.optString("id", "");
                String name = a.optString("name", "Album");
                JSONArray photos = a.optJSONArray("photos");
                if (photos == null || photos.length() == 0) continue;
                List<ArtItem> items = new ArrayList<>();
                for (int j = 0; j < photos.length(); j++) {
                    File f = getPhotoFile(photos.optString(j, ""));
                    if (f != null) {
                        items.add(new ArtItem(
                                "local_" + f.getName(),
                                "Family Photo",
                                "",
                                "file://" + f.getAbsolutePath(),
                                0xFF232220
                        ));
                    }
                }
                if (!items.isEmpty()) {
                    result.add(new ArtCollection(
                            ALBUM_PREFIX + id,
                            name,
                            "Family Album",
                            "Album",
                            items.get(0).imageUrl,
                            true,
                            items
                    ));
                }
            }
        } catch (Exception ignored) {}
        return result;
        }
    }

    public ArtCollection buildCollectionById(String collectionId) {
        synchronized (IO_LOCK) {
        if (COLLECTION_ID.equals(collectionId)) {
            return buildCollection();
        }
        if (collectionId != null && collectionId.startsWith(ALBUM_PREFIX)) {
            for (ArtCollection col : buildCollections()) {
                if (collectionId.equals(col.id)) return col;
            }
        }
        return null;
        }
    }

    public ArtCollection buildCollection() {
        List<File> files = listPhotoFiles();
        if (files.isEmpty()) return null;
        List<ArtItem> items = new ArrayList<>(files.size());
        for (File f : files) {
            items.add(new ArtItem(
                    "local_" + f.getName(),
                    "Family Photo",
                    "",
                    "file://" + f.getAbsolutePath(),
                    0xFF232220
            ));
        }
        return new ArtCollection(
                COLLECTION_ID,
                "Family Photos",
                "All uploaded photos",
                "Local",
                items.get(0).imageUrl,
                true,
                items
        );
    }

    private JSONArray readAlbumsArray() {
        if (!albumsFile.exists()) return new JSONArray();
        try (BufferedReader r = new BufferedReader(
                new InputStreamReader(new FileInputStream(albumsFile), StandardCharsets.UTF_8))) {
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            JSONObject obj = new JSONObject(sb.toString());
            JSONArray arr = obj.optJSONArray("albums");
            return arr != null ? arr : new JSONArray();
        } catch (Exception ignored) {
            return new JSONArray();
        }
    }

    private void writeAlbumsArray(JSONArray albums) throws Exception {
        JSONObject root = new JSONObject().put("albums", albums);
        File tmp = new File(photosDir, "albums.json.tmp");
        try (FileOutputStream out = new FileOutputStream(tmp)) {
            out.write(root.toString().getBytes(StandardCharsets.UTF_8));
        }
        if (albumsFile.exists()) {
            //noinspection ResultOfMethodCallIgnored
            albumsFile.delete();
        }
        //noinspection ResultOfMethodCallIgnored
        tmp.renameTo(albumsFile);
    }

    private static String sanitizeAlbumName(String raw) {
        if (raw == null) return "";
        String cleaned = raw.replaceAll("[\\r\\n\"<>`$]", "").trim();
        if (cleaned.length() > MAX_ALBUM_NAME_LEN) {
            cleaned = cleaned.substring(0, MAX_ALBUM_NAME_LEN).trim();
        }
        return cleaned;
    }

    private static boolean isValidAlbumId(String id) {
        return id != null && id.matches("[a-zA-Z0-9_]+");
    }

    private void enforceLimit() {
        List<File> files = listPhotoFiles();
        for (int i = MAX_PHOTOS; i < files.size(); i++) {
            File old = files.get(i);
            String name = old.getName();
            if (old.delete()) {
                removePhotoFromAllAlbums(name);
            }
        }
    }

    private static Bitmap applyExifOrientation(String path, Bitmap src) {
        try {
            ExifInterface exif = new ExifInterface(path);
            int orientation = exif.getAttributeInt(
                    ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL);
            Matrix matrix = new Matrix();
            if (orientation == ExifInterface.ORIENTATION_ROTATE_90) matrix.postRotate(90);
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_180) matrix.postRotate(180);
            else if (orientation == ExifInterface.ORIENTATION_ROTATE_270) matrix.postRotate(270);
            else return src;
            return Bitmap.createBitmap(src, 0, 0, src.getWidth(), src.getHeight(), matrix, true);
        } catch (Exception ignored) {
            return src;
        }
    }
}

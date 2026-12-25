package com.firth.frame.data;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Matrix;
import android.media.ExifInterface;

import com.firth.frame.model.ArtCollection;
import com.firth.frame.model.ArtItem;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

/**
 * Stores phone-uploaded family photos locally on the TV (app internal storage),
 * resizing and applying EXIF rotation on ingest so photos stay crisp and memory-safe.
 */
public final class LocalPhotoStore {

    public static final String COLLECTION_ID = "family_local";
    private static final int MAX_DIM_W = 1920;
    private static final int MAX_DIM_H = 1080;
    private static final int JPEG_QUALITY = 85;
    private static final int MAX_PHOTOS = 200;

    public static int getMaxPhotos() {
        return MAX_PHOTOS;
    }

    private final File photosDir;

    public LocalPhotoStore(Context context) {
        this.photosDir = new File(context.getApplicationContext().getFilesDir(), "family_photos");
        if (!photosDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            photosDir.mkdirs();
        }
    }

    public synchronized File saveUploadedImage(InputStream in) throws Exception {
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
            enforceLimit();
            return target;
        } finally {
            //noinspection ResultOfMethodCallIgnored
            rawTmp.delete();
        }
    }

    public List<File> listPhotoFiles() {
        File[] files = photosDir.listFiles((dir, name) ->
                name.endsWith(".jpg") || name.endsWith(".jpeg") || name.endsWith(".png"));
        if (files == null || files.length == 0) return new ArrayList<>();
        Arrays.sort(files, Comparator.comparingLong(File::lastModified).reversed());
        return new ArrayList<>(Arrays.asList(files));
    }

    public int count() {
        return listPhotoFiles().size();
    }

    public long getTotalStorageBytes() {
        long total = 0;
        for (File f : listPhotoFiles()) {
            total += f.length();
        }
        return total;
    }

    public File getPhotoFile(String name) {
        if (name == null || name.contains("/") || name.contains("\\") || name.contains("..")) {
            return null;
        }
        File f = new File(photosDir, name);
        return f.exists() && f.isFile() ? f : null;
    }

    public boolean deletePhoto(String name) {
        File f = getPhotoFile(name);
        return f != null && f.delete();
    }

    public synchronized boolean rotatePhoto90(String name) {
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

    public ArtCollection buildCollection() {
        List<File> files = listPhotoFiles();
        if (files.isEmpty()) return null;
        List<ArtItem> items = new ArrayList<>(files.size());
        for (int i = 0; i < files.size(); i++) {
            File f = files.get(i);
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
                "Uploaded from phones",
                "Local",
                items.get(0).imageUrl,
                true,
                items
        );
    }

    private void enforceLimit() {
        List<File> files = listPhotoFiles();
        for (int i = MAX_PHOTOS; i < files.size(); i++) {
            //noinspection ResultOfMethodCallIgnored
            files.get(i).delete();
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

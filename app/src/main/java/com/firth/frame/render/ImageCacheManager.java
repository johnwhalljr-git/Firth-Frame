package com.firth.frame.render;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Disk-backed image loader that downsamples artwork to TV display bounds
 * to keep memory usage low and transitions instantaneous.
 */
public final class ImageCacheManager {

    public interface BitmapCallback {
        void onResult(Bitmap bitmap);
    }

    private static final int MAX_WIDTH = 1920;
    private static final int MAX_HEIGHT = 1080;

    private final File cacheDir;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public ImageCacheManager(Context context) {
        this.cacheDir = new File(context.getApplicationContext().getCacheDir(), "art_cache");
        if (!cacheDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cacheDir.mkdirs();
        }
    }

    public void loadBitmap(String imageUrl, BitmapCallback callback) {
        if (imageUrl == null || imageUrl.isEmpty()) {
            mainHandler.post(() -> callback.onResult(null));
            return;
        }
        executor.execute(() -> {
            Bitmap bmp = fetchAndDecode(imageUrl);
            mainHandler.post(() -> callback.onResult(bmp));
        });
    }

    public void prefetch(String imageUrl) {
        if (imageUrl == null || imageUrl.isEmpty()) return;
        executor.execute(() -> {
            File target = cacheFileFor(imageUrl);
            if (!target.exists()) {
                downloadToFile(imageUrl, target);
            }
        });
    }

    private Bitmap fetchAndDecode(String imageUrl) {
        File target = cacheFileFor(imageUrl);
        if (!target.exists() || target.length() == 0) {
            if (!downloadToFile(imageUrl, target)) {
                return null;
            }
        }
        return decodeSampled(target);
    }

    private boolean downloadToFile(String urlString, File target) {
        File tmp = new File(cacheDir, target.getName() + ".tmp");
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) new URL(urlString).openConnection();
            conn.setConnectTimeout(10000);
            conn.setReadTimeout(15000);
            conn.setRequestProperty("User-Agent", "FirthFrame/1.0");
            if (conn.getResponseCode() < 200 || conn.getResponseCode() >= 300) {
                return false;
            }
            try (InputStream in = conn.getInputStream();
                 FileOutputStream out = new FileOutputStream(tmp)) {
                byte[] buf = new byte[8192];
                int len;
                while ((len = in.read(buf)) != -1) {
                    out.write(buf, 0, len);
                }
            }
            if (target.exists()) {
                //noinspection ResultOfMethodCallIgnored
                target.delete();
            }
            return tmp.renameTo(target);
        } catch (Exception ignored) {
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return false;
        } finally {
            if (conn != null) conn.disconnect();
        }
    }

    private static Bitmap decodeSampled(File file) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        while ((bounds.outWidth / sample) > MAX_WIDTH * 2 || (bounds.outHeight / sample) > MAX_HEIGHT * 2) {
            sample *= 2;
        }
        BitmapFactory.Options opts = new BitmapFactory.Options();
        opts.inSampleSize = sample;
        opts.inPreferredConfig = Bitmap.Config.RGB_565;
        return BitmapFactory.decodeFile(file.getAbsolutePath(), opts);
    }

    private File cacheFileFor(String url) {
        return new File(cacheDir, sha256(url) + ".img");
    }

    private static String sha256(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format("%02x", b));
            }
            return sb.toString();
        } catch (Exception e) {
            return String.valueOf(input.hashCode());
        }
    }
}

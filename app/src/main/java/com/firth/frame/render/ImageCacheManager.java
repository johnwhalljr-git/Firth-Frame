package com.firth.frame.render;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.Comparator;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Shared disk-backed image loader that downsamples artwork to target bounds
 * to keep TV memory usage low and bounds disk cache size.
 */
public final class ImageCacheManager {

    public interface BitmapCallback {
        void onResult(Bitmap bitmap);
    }

    public static final int FULL_MAX_WIDTH = 1920;
    public static final int FULL_MAX_HEIGHT = 1080;
    private static final long MAX_DISK_CACHE_BYTES = 100L * 1024L * 1024L;

    private static volatile ImageCacheManager instance;

    private final Context appContext;
    private final File cacheDir;
    private final LruCache<String, Bitmap> memoryCache;
    private final ExecutorService executor = Executors.newFixedThreadPool(2);
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public static ImageCacheManager getInstance(Context context) {
        if (instance == null) {
            synchronized (ImageCacheManager.class) {
                if (instance == null) {
                    instance = new ImageCacheManager(context.getApplicationContext());
                }
            }
        }
        return instance;
    }

    private ImageCacheManager(Context context) {
        this.appContext = context.getApplicationContext();
        this.cacheDir = new File(this.appContext.getCacheDir(), "art_cache");
        if (!cacheDir.exists()) {
            //noinspection ResultOfMethodCallIgnored
            cacheDir.mkdirs();
        }
        // 16 MB in-memory LRU cache for instant thumbnail & recent-art display
        this.memoryCache = new LruCache<String, Bitmap>(16 * 1024 * 1024) {
            @Override
            protected int sizeOf(String key, Bitmap value) {
                return value.getByteCount();
            }
        };
    }

    public void trimMemory() {
        memoryCache.evictAll();
    }

    public void evictUrl(String url) {
        if (url == null) return;
        for (String key : memoryCache.snapshot().keySet()) {
            if (key.startsWith(url + "@")) {
                memoryCache.remove(key);
            }
        }
    }

    public long getDiskCacheBytes() {
        File[] files = cacheDir.listFiles();
        if (files == null) return 0;
        long total = 0;
        for (File f : files) {
            total += f.length();
        }
        return total;
    }

    public void loadBitmap(String imageUrl, BitmapCallback callback) {
        loadBitmap(imageUrl, FULL_MAX_WIDTH, FULL_MAX_HEIGHT, callback);
    }

    public void loadBitmap(String imageUrl, int maxWidth, int maxHeight, BitmapCallback callback) {
        if (imageUrl == null || imageUrl.isEmpty()) {
            mainHandler.post(() -> callback.onResult(null));
            return;
        }
        final String memKey = imageUrl + "@" + maxWidth + "x" + maxHeight;
        Bitmap cached = memoryCache.get(memKey);
        if (cached != null && !cached.isRecycled()) {
            mainHandler.post(() -> callback.onResult(cached));
            return;
        }
        executor.execute(() -> {
            Bitmap bmp = fetchAndDecode(imageUrl, maxWidth, maxHeight);
            if (bmp != null) {
                memoryCache.put(memKey, bmp);
            }
            mainHandler.post(() -> callback.onResult(bmp));
        });
    }

    public void prefetch(String imageUrl) {
        if (imageUrl == null || imageUrl.isEmpty()
                || imageUrl.startsWith("asset://")
                || imageUrl.startsWith("file://")
                || imageUrl.startsWith("live://")) {
            return;
        }
        String lower = imageUrl.toLowerCase(java.util.Locale.US);
        if (lower.endsWith(".mp4") || lower.endsWith(".webm")) {
            return;
        }
        executor.execute(() -> {
            File target = cacheFileFor(imageUrl);
            if (!target.exists()) {
                downloadToFile(imageUrl, target);
                pruneCacheIfNeeded();
            }
        });
    }

    private Bitmap fetchAndDecode(String imageUrl, int maxWidth, int maxHeight) {
        if (imageUrl.startsWith("asset://")) {
            return decodeAsset(imageUrl.substring("asset://".length()), maxWidth, maxHeight);
        }
        if (imageUrl.startsWith("file://")) {
            File localFile = new File(imageUrl.substring("file://".length()));
            return localFile.exists() ? decodeSampled(localFile, maxWidth, maxHeight) : null;
        }
        File target = cacheFileFor(imageUrl);
        if (!target.exists() || target.length() == 0) {
            if (!downloadToFile(imageUrl, target)) {
                return null;
            }
            pruneCacheIfNeeded();
        } else {
            //noinspection ResultOfMethodCallIgnored
            target.setLastModified(System.currentTimeMillis());
        }
        return decodeSampled(target, maxWidth, maxHeight);
    }

    private Bitmap decodeAsset(String assetPath, int maxWidth, int maxHeight) {
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            try (InputStream in = appContext.getAssets().open(assetPath)) {
                BitmapFactory.decodeStream(in, null, bounds);
            }
            int sample = 1;
            while ((bounds.outWidth / sample) > maxWidth || (bounds.outHeight / sample) > maxHeight) {
                sample *= 2;
            }
            BitmapFactory.Options opts = new BitmapFactory.Options();
            opts.inSampleSize = sample;
            opts.inPreferredConfig = Bitmap.Config.RGB_565;
            try (InputStream in = appContext.getAssets().open(assetPath)) {
                return BitmapFactory.decodeStream(in, null, opts);
            }
        } catch (Exception ignored) {
            return null;
        }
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

    private void pruneCacheIfNeeded() {
        File[] files = cacheDir.listFiles();
        if (files == null || files.length == 0) return;
        long total = 0;
        for (File f : files) {
            total += f.length();
        }
        if (total <= MAX_DISK_CACHE_BYTES) return;
        Arrays.sort(files, Comparator.comparingLong(File::lastModified));
        for (File f : files) {
            if (total <= MAX_DISK_CACHE_BYTES) break;
            long len = f.length();
            if (f.delete()) {
                total -= len;
            }
        }
    }

    private static Bitmap decodeSampled(File file, int maxWidth, int maxHeight) {
        BitmapFactory.Options bounds = new BitmapFactory.Options();
        bounds.inJustDecodeBounds = true;
        BitmapFactory.decodeFile(file.getAbsolutePath(), bounds);
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
            return null;
        }
        int sample = 1;
        while ((bounds.outWidth / sample) > maxWidth || (bounds.outHeight / sample) > maxHeight) {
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

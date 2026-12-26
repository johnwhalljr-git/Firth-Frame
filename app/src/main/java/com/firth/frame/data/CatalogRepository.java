package com.firth.frame.data;

import android.os.Handler;
import android.os.Looper;

import com.firth.frame.BuildConfig;
import com.firth.frame.model.RemoteConfig;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Loads the remote catalog.json from GitHub, caches it locally,
 * and falls back gracefully to cached or built-in galleries.
 */
public final class CatalogRepository {

    public interface Callback {
        void onLoaded(RemoteConfig config, boolean fromNetwork);
    }

    private final FramePrefs prefs;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public CatalogRepository(FramePrefs prefs) {
        this.prefs = prefs;
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    public RemoteConfig loadCachedOrFallback() {
        String cached = prefs.getCachedCatalogJson();
        if (cached != null) {
            try {
                RemoteConfig cfg = RemoteConfig.fromJson(cached);
                if (!cfg.collections.isEmpty()) {
                    return cfg;
                }
            } catch (Exception ignored) {
                // Fall back to built-in catalog if cache is corrupt
            }
        }
        return BuiltinCatalog.createFallback();
    }

    public void refreshAsync(Callback callback) {
        executor.execute(() -> {
            RemoteConfig result = null;
            boolean fromNetwork = false;
            try {
                // Cache-bust GitHub's 5-minute Fastly CDN cache on raw.githubusercontent.com
                String freshUrl = BuildConfig.CATALOG_URL
                        + (BuildConfig.CATALOG_URL.contains("?") ? "&" : "?")
                        + "t=" + System.currentTimeMillis();
                String json = fetchUrl(freshUrl);
                RemoteConfig parsed = RemoteConfig.fromJson(json);
                if (!parsed.collections.isEmpty()) {
                    prefs.setCachedCatalogJson(json);
                    prefs.applyRemoteDefaultsIfNewRevision(parsed.defaults);
                    result = parsed;
                    fromNetwork = true;
                }
            } catch (Exception ignored) {
                // Network offline or repo not yet configured; keep cached/fallback
            }
            if (result == null) {
                result = loadCachedOrFallback();
            }
            final RemoteConfig finalResult = result;
            final boolean finalFromNetwork = fromNetwork;
            mainHandler.post(() -> callback.onLoaded(finalResult, finalFromNetwork));
        });
    }

    private static String fetchUrl(String urlString) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(urlString).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(10000);
        conn.setUseCaches(false);
        conn.setRequestProperty("Cache-Control", "no-cache");
        conn.setRequestProperty("User-Agent", "FirthFrame/" + BuildConfig.VERSION_NAME);
        try {
            int code = conn.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("HTTP " + code);
            }
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    sb.append(line).append('\n');
                }
            }
            return sb.toString();
        } finally {
            conn.disconnect();
        }
    }
}

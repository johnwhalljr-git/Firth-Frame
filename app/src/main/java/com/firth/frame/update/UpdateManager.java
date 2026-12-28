package com.firth.frame.update;

import android.content.Context;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import com.firth.frame.BuildConfig;
import com.firth.frame.model.RemoteConfig;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Downloads signed APK updates from GitHub Releases, verifies SHA-256,
 * and launches the system package installer with one-click confirmation.
 */
public final class UpdateManager {

    public interface DownloadCallback {
        void onReady(File apkFile);
        void onError(String message);
    }

    private final Context context;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public UpdateManager(Context context) {
        this.context = context.getApplicationContext();
    }

    public boolean isUpdateAvailable(RemoteConfig.UpdateInfo info) {
        return info != null && info.hasUpdate(BuildConfig.VERSION_CODE);
    }

    public void cleanupStaleApks() {
        File dir = new File(context.getCacheDir(), "updates");
        File[] files = dir.listFiles();
        if (files == null) return;
        for (File f : files) {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        }
    }

    public void shutdown() {
        executor.shutdownNow();
    }

    public void downloadUpdateAsync(RemoteConfig.UpdateInfo info, DownloadCallback callback) {
        if (info == null || info.apkUrl == null || info.apkUrl.isEmpty()) {
            mainHandler.post(() -> callback.onError("No update URL configured."));
            return;
        }
        executor.execute(() -> {
            File dir = new File(context.getCacheDir(), "updates");
            if (!dir.exists()) {
                //noinspection ResultOfMethodCallIgnored
                dir.mkdirs();
            }
            File target = new File(dir, "firth-frame-update.apk");
            File tmp = new File(dir, "firth-frame-update.apk.tmp");
            HttpURLConnection conn = null;
            try {
                conn = (HttpURLConnection) new URL(info.apkUrl).openConnection();
                conn.setConnectTimeout(15000);
                conn.setReadTimeout(30000);
                conn.setInstanceFollowRedirects(true);
                conn.setRequestProperty("User-Agent", "FirthFrame/" + BuildConfig.VERSION_NAME);
                int code = conn.getResponseCode();
                if (code < 200 || code >= 300) {
                    throw new IllegalStateException("Download failed (HTTP " + code + ")");
                }
                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(tmp)) {
                    byte[] buf = new byte[16384];
                    int len;
                    while ((len = in.read(buf)) != -1) {
                        out.write(buf, 0, len);
                    }
                }
                if (info.sha256 != null && !info.sha256.trim().isEmpty()) {
                    String actual = computeSha256(tmp);
                    if (!actual.equalsIgnoreCase(info.sha256.trim())) {
                        throw new SecurityException("Update checksum mismatch.");
                    }
                } else if (info.forceUpdate) {
                    throw new SecurityException("Update missing required checksum.");
                }
                if (target.exists()) {
                    //noinspection ResultOfMethodCallIgnored
                    target.delete();
                }
                if (!tmp.renameTo(target)) {
                    throw new IllegalStateException("Could not stage update APK.");
                }
                mainHandler.post(() -> callback.onReady(target));
            } catch (Exception e) {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
                String msg = e.getMessage() != null ? e.getMessage() : "Update download failed.";
                mainHandler.post(() -> callback.onError(msg));
            } finally {
                if (conn != null) conn.disconnect();
            }
        });
    }

    public void launchInstaller(Context activityContext, File apkFile) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activityContext.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(
                    activityContext,
                    "Please allow Firth Frame to install updates, then press Back.",
                    Toast.LENGTH_LONG
            ).show();
            Intent permIntent = new Intent(
                    Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + BuildConfig.APPLICATION_ID)
            );
            permIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            activityContext.startActivity(permIntent);
            return;
        }
        Uri uri = FileProvider.getUriForFile(
                activityContext,
                BuildConfig.APPLICATION_ID + ".fileprovider",
                apkFile
        );
        Intent intent = new Intent(Intent.ACTION_VIEW);
        intent.setDataAndType(uri, "application/vnd.android.package-archive");
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_GRANT_READ_URI_PERMISSION);
        activityContext.startActivity(intent);
    }

    private static String computeSha256(File file) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        try (FileInputStream in = new FileInputStream(file)) {
            byte[] buf = new byte[16384];
            int len;
            while ((len = in.read(buf)) != -1) {
                md.update(buf, 0, len);
            }
        }
        byte[] hash = md.digest();
        StringBuilder sb = new StringBuilder(hash.length * 2);
        for (byte b : hash) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }
}

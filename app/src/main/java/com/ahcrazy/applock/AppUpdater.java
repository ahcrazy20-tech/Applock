package com.ahcrazy.applock;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.content.FileProvider;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Checks GitHub Releases for a newer AppLock APK, downloads it to app-private cache, and opens
 * the Android system installer to perform an in-place update without uninstalling.
 */
public final class AppUpdater {

    private static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/ahcrazy20-tech/Applock/releases/latest";
    private static final ExecutorService EXECUTOR = Executors.newSingleThreadExecutor();
    private static Handler mainHandler;

    public static final class ReleaseInfo {
        public final String tagName;
        public final String notes;
        public final String apkDownloadUrl;

        public ReleaseInfo(String tagName, String notes, String apkDownloadUrl) {
            this.tagName = tagName;
            this.notes = notes;
            this.apkDownloadUrl = apkDownloadUrl;
        }
    }

    private AppUpdater() {
    }

    /** Strips a leading 'v'/'V' and whitespace from a version string. */
    public static String normalizeVersion(String raw) {
        if (raw == null) {
            return "";
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("v") || trimmed.startsWith("V")) {
            trimmed = trimmed.substring(1).trim();
        }
        return trimmed;
    }

    /**
     * Pure-JVM semantic/numeric version comparison.
     * Returns true when {@code latestVersion} is strictly newer than {@code currentVersion}.
     */
    public static boolean isNewerVersion(String latestVersion, String currentVersion) {
        String latest = normalizeVersion(latestVersion);
        String current = normalizeVersion(currentVersion);
        if (latest.isEmpty() || current.isEmpty()) {
            return false;
        }
        String[] latestParts = latest.split("[^0-9]+");
        String[] currentParts = current.split("[^0-9]+");
        int maxLen = Math.max(latestParts.length, currentParts.length);
        for (int i = 0; i < maxLen; i++) {
            int l = parsePart(latestParts, i);
            int c = parsePart(currentParts, i);
            if (l != c) {
                return l > c;
            }
        }
        return false;
    }

    private static int parsePart(String[] parts, int index) {
        if (index >= parts.length || parts[index].isEmpty()) {
            return 0;
        }
        try {
            return Integer.parseInt(parts[index]);
        } catch (NumberFormatException ignored) {
            return 0;
        }
    }

    public static String getCurrentVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "0.0";
        } catch (Exception ignored) {
            return "0.0";
        }
    }

    public static void checkForUpdates(Activity activity) {
        Toast.makeText(activity, R.string.update_checking, Toast.LENGTH_SHORT).show();
        final String currentVersion = getCurrentVersionName(activity);

        EXECUTOR.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(LATEST_RELEASE_API);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setConnectTimeout(10_000);
                conn.setReadTimeout(10_000);
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "AppLock-Android/" + currentVersion);

                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    post(() -> {
                        if (!activity.isFinishing()) {
                            Toast.makeText(activity, R.string.update_no_releases, Toast.LENGTH_LONG).show();
                        }
                    });
                    return;
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("HTTP " + code);
                }

                StringBuilder body = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream(), StandardCharsets.UTF_8))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        body.append(line);
                    }
                }

                JSONObject json = new JSONObject(body.toString());
                String tagName = json.optString("tag_name", "");
                String notes = json.optString("body", "");
                String apkUrl = extractApkUrl(json.optJSONArray("assets"));

                ReleaseInfo release = new ReleaseInfo(tagName, notes, apkUrl);
                post(() -> onReleaseChecked(activity, release, currentVersion));
            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                post(() -> {
                    if (!activity.isFinishing()) {
                        Toast.makeText(activity,
                                activity.getString(R.string.update_failed_fmt, msg),
                                Toast.LENGTH_LONG).show();
                    }
                });
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    private static String extractApkUrl(JSONArray assets) {
        if (assets == null) {
            return null;
        }
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.optJSONObject(i);
            if (asset == null) {
                continue;
            }
            String name = asset.optString("name", "");
            if (name.toLowerCase(java.util.Locale.ROOT).endsWith(".apk")) {
                return asset.optString("browser_download_url", null);
            }
        }
        return null;
    }

    private static void onReleaseChecked(Activity activity, ReleaseInfo release, String currentVersion) {
        if (activity.isFinishing()) {
            return;
        }
        if (!isNewerVersion(release.tagName, currentVersion)) {
            Toast.makeText(activity,
                    activity.getString(R.string.update_up_to_date, currentVersion),
                    Toast.LENGTH_SHORT).show();
            return;
        }
        if (release.apkDownloadUrl == null || release.apkDownloadUrl.isEmpty()) {
            Toast.makeText(activity, R.string.update_no_apk, Toast.LENGTH_LONG).show();
            return;
        }
        String message = release.notes != null && !release.notes.trim().isEmpty()
                ? release.notes.trim()
                : activity.getString(R.string.update_available_default_notes);

        new MaterialAlertDialogBuilder(activity)
                .setTitle(activity.getString(R.string.update_available_title, release.tagName))
                .setMessage(message)
                .setPositiveButton(R.string.update_download_install,
                        (dialog, which) -> downloadAndInstall(activity, release.apkDownloadUrl))
                .setNegativeButton(android.R.string.cancel, null)
                .show();
    }

    private static void downloadAndInstall(Activity activity, String apkUrl) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity, R.string.update_install_permission, Toast.LENGTH_LONG).show();
            try {
                Intent permIntent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                        Uri.parse("package:" + activity.getPackageName()));
                activity.startActivity(permIntent);
            } catch (Exception ignored) {
            }
            return;
        }

        AlertDialog progressDialog = new MaterialAlertDialogBuilder(activity)
                .setTitle(R.string.check_updates)
                .setMessage(activity.getString(R.string.update_downloading, 0))
                .setCancelable(false)
                .show();

        EXECUTOR.execute(() -> {
            HttpURLConnection conn = null;
            try {
                File updatesDir = new File(activity.getCacheDir(), "updates");
                if (!updatesDir.exists() && !updatesDir.mkdirs()) {
                    throw new IllegalStateException("Cannot create updates directory");
                }
                File apkFile = new File(updatesDir, "applock-update.apk");

                URL url = new URL(apkUrl);
                conn = (HttpURLConnection) url.openConnection();
                conn.setInstanceFollowRedirects(true);
                conn.setConnectTimeout(15_000);
                conn.setReadTimeout(30_000);

                int code = conn.getResponseCode();
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("HTTP " + code);
                }

                long total = conn.getContentLengthLong();
                long downloaded = 0L;
                int lastPercent = -1;

                try (InputStream in = conn.getInputStream();
                     FileOutputStream out = new FileOutputStream(apkFile)) {
                    byte[] buffer = new byte[8192];
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                        downloaded += read;
                        if (total > 0) {
                            int percent = (int) ((downloaded * 100L) / total);
                            if (percent != lastPercent && (percent % 5 == 0 || percent == 100)) {
                                lastPercent = percent;
                                final int p = percent;
                                post(() -> {
                                    if (progressDialog.isShowing()) {
                                        progressDialog.setMessage(
                                                activity.getString(R.string.update_downloading, p));
                                    }
                                });
                            }
                        }
                    }
                    out.flush();
                }

                post(() -> {
                    if (progressDialog.isShowing()) {
                        progressDialog.dismiss();
                    }
                    launchInstaller(activity, apkFile);
                });
            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                post(() -> {
                    if (progressDialog.isShowing()) {
                        progressDialog.dismiss();
                    }
                    if (!activity.isFinishing()) {
                        Toast.makeText(activity,
                                activity.getString(R.string.update_failed_fmt, msg),
                                Toast.LENGTH_LONG).show();
                    }
                });
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    private static void launchInstaller(Activity activity, File apkFile) {
        if (activity.isFinishing()) {
            return;
        }
        try {
            Uri apkUri = FileProvider.getUriForFile(
                    activity,
                    activity.getPackageName() + ".fileprovider",
                    apkFile
            );
            Intent installIntent = new Intent(Intent.ACTION_VIEW);
            installIntent.setDataAndType(apkUri, "application/vnd.android.package-archive");
            installIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(installIntent);
        } catch (Exception e) {
            Toast.makeText(activity,
                    activity.getString(R.string.update_failed_fmt, e.getMessage()),
                    Toast.LENGTH_LONG).show();
        }
    }

    private static void post(Runnable r) {
        if (mainHandler == null) {
            mainHandler = new Handler(Looper.getMainLooper());
        }
        mainHandler.post(r);
    }
}

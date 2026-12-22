package com.ahcrazy.applock;

import android.app.Activity;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.Signature;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.widget.Toast;

import androidx.appcompat.app.AlertDialog;
import androidx.core.app.NotificationCompat;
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
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Checks GitHub Releases for a newer AppLock APK, downloads it to app-private cache, and opens
 * the Android system installer to perform an in-place update without uninstalling.
 */
public final class AppUpdater {

    private static final String TAG = "AppUpdater";
    private static final long CHECK_INTERVAL_MS = 24 * 60 * 60 * 1000L;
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

    /** Null when nothing has been released yet. */
    private static ReleaseInfo fetchLatest(String currentVersion) throws Exception {
        HttpURLConnection conn = (HttpURLConnection) new URL(LATEST_RELEASE_API).openConnection();
        try {
            conn.setConnectTimeout(10_000);
            conn.setReadTimeout(10_000);
            conn.setRequestProperty("Accept", "application/vnd.github+json");
            conn.setRequestProperty("User-Agent", "AppLock-Android/" + currentVersion);
            int code = conn.getResponseCode();
            if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                return null;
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
            return new ReleaseInfo(json.optString("tag_name", ""), json.optString("body", ""),
                    extractApkUrl(json.optJSONArray("assets")));
        } finally {
            conn.disconnect();
        }
    }

    public static void checkForUpdates(Activity activity) {
        Toast.makeText(activity, R.string.update_checking, Toast.LENGTH_SHORT).show();
        final String currentVersion = getCurrentVersionName(activity);
        EXECUTOR.execute(() -> {
            try {
                ReleaseInfo release = fetchLatest(currentVersion);
                post(() -> {
                    if (release != null) {
                        onReleaseChecked(activity, release, currentVersion);
                    } else if (!activity.isFinishing()) {
                        Toast.makeText(activity, R.string.update_no_releases, Toast.LENGTH_LONG).show();
                    }
                });
            } catch (Exception e) {
                final String msg = e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName();
                post(() -> {
                    if (!activity.isFinishing()) {
                        Toast.makeText(activity,
                                activity.getString(R.string.update_failed_fmt, msg),
                                Toast.LENGTH_LONG).show();
                    }
                });
            }
        });
    }

    static boolean isCheckDue(long nowMs, long lastCheckMs) {
        // A clock that was set back must not stop the checks.
        return nowMs - lastCheckMs >= CHECK_INTERVAL_MS || nowMs < lastCheckMs;
    }

    /** Once a day: tells the owner about a new version. Downloads nothing. Always runs {@code done}. */
    static void checkInBackground(Context context, Runnable done) {
        Context app = context.getApplicationContext();
        long now = System.currentTimeMillis();
        if (!AppLockSettings.isAutoUpdateCheckEnabled(app)
                || !isCheckDue(now, AppLockSettings.getLastUpdateCheckMs(app))) {
            done.run();
            return;
        }
        EXECUTOR.execute(() -> {
            try {
                String currentVersion = getCurrentVersionName(app);
                ReleaseInfo release = fetchLatest(currentVersion);
                AppLockSettings.setLastUpdateCheckMs(app, now);
                if (release != null && release.apkDownloadUrl != null
                        && isNewerVersion(release.tagName, currentVersion)) {
                    notifyUpdate(app, release.tagName);
                }
            } catch (Exception e) {
                Log.i(TAG, "Background update check failed; trying again later", e);
            } finally {
                done.run();
            }
        });
    }

    private static void notifyUpdate(Context context, String version) {
        PendingIntent open = PendingIntent.getActivity(context, 2,
                new Intent(context, MainActivity.class).putExtra(MainActivity.EXTRA_CHECK_UPDATES, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE);
        context.getSystemService(NotificationManager.class).notify(Notifications.ID_UPDATE,
                new NotificationCompat.Builder(context, Notifications.updateChannel(context))
                        .setSmallIcon(R.drawable.ic_lock)
                        .setContentTitle(context.getString(R.string.update_available_title, version))
                        .setContentText(context.getString(R.string.update_tap))
                        .setContentIntent(open)
                        .setAutoCancel(true)
                        .setOnlyAlertOnce(true)
                        .build());
    }

    /**
     * Why Android would refuse {@code apk}, as a message to show, or 0. Android checks the signature
     * itself; this only replaces its vague error with a clear one.
     */
    @SuppressWarnings("deprecation") // GET_SIGNATURES is the only choice before API 28.
    private static int findInstallProblem(Context context, File apk) throws PackageManager.NameNotFoundException {
        PackageManager packages = context.getPackageManager();
        int flags = Build.VERSION.SDK_INT >= Build.VERSION_CODES.P
                ? PackageManager.GET_SIGNING_CERTIFICATES : PackageManager.GET_SIGNATURES;
        PackageInfo update = packages.getPackageArchiveInfo(apk.getPath(), flags);
        if (update == null || !context.getPackageName().equals(update.packageName)) {
            return R.string.update_damaged;
        }
        Set<Signature> theirs = signers(update);
        Set<Signature> ours = signers(packages.getPackageInfo(context.getPackageName(), flags));
        return !theirs.isEmpty() && !ours.isEmpty() && !theirs.equals(ours)
                ? R.string.update_other_key : 0;
    }

    @SuppressWarnings("deprecation")
    private static Set<Signature> signers(PackageInfo info) {
        Signature[] signatures = Build.VERSION.SDK_INT < Build.VERSION_CODES.P ? info.signatures
                : info.signingInfo == null ? null : info.signingInfo.getApkContentsSigners();
        return signatures == null ? Collections.emptySet() : new HashSet<>(Arrays.asList(signatures));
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

                int problem = findInstallProblem(activity, apkFile);
                post(() -> {
                    if (progressDialog.isShowing()) {
                        progressDialog.dismiss();
                    }
                    if (problem == 0) {
                        launchInstaller(activity, apkFile);
                    } else if (!activity.isFinishing()) {
                        new MaterialAlertDialogBuilder(activity)
                                .setTitle(R.string.check_updates)
                                .setMessage(problem)
                                .setPositiveButton(R.string.done, null)
                                .show();
                    }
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

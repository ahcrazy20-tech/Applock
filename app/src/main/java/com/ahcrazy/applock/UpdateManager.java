package com.ahcrazy.applock;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.content.FileProvider;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class UpdateManager {

    private static final String LATEST_RELEASE_API =
            "https://api.github.com/repos/ahcrazy20-tech/Applock/releases/latest";

    private final Activity activity;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler mainHandler = new Handler(Looper.getMainLooper());

    public UpdateManager(Activity activity) {
        this.activity = activity;
    }

    public static String getCurrentVersionName(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            return info.versionName != null ? info.versionName : "1.0";
        } catch (PackageManager.NameNotFoundException e) {
            return "1.0";
        }
    }

    public static long getCurrentVersionCode(Context context) {
        try {
            PackageInfo info = context.getPackageManager().getPackageInfo(context.getPackageName(), 0);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                return info.getLongVersionCode();
            } else {
                return info.versionCode;
            }
        } catch (PackageManager.NameNotFoundException e) {
            return 1L;
        }
    }

    public void checkForUpdates(boolean manualCheck) {
        cleanupOldUpdates();
        if (manualCheck) {
            Toast.makeText(activity, "جاري فحص التحديثات...", Toast.LENGTH_SHORT).show();
        }

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                URL url = new URL(LATEST_RELEASE_API);
                conn = (HttpURLConnection) url.openConnection();
                conn.setRequestMethod("GET");
                conn.setRequestProperty("Accept", "application/vnd.github+json");
                conn.setRequestProperty("User-Agent", "AppLock-Android-Updater");
                conn.setConnectTimeout(10000);
                conn.setReadTimeout(10000);

                int code = conn.getResponseCode();
                if (code == HttpURLConnection.HTTP_NOT_FOUND) {
                    if (manualCheck) {
                        postToUi(() -> Toast.makeText(activity,
                                "لا توجد إصدارات منشورة على GitHub Releases بعد.",
                                Toast.LENGTH_LONG).show());
                    }
                    return;
                }
                if (code != HttpURLConnection.HTTP_OK) {
                    if (manualCheck) {
                        postToUi(() -> Toast.makeText(activity,
                                "تعذر فحص التحديثات (HTTP " + code + ")",
                                Toast.LENGTH_SHORT).show());
                    }
                    return;
                }

                StringBuilder sb = new StringBuilder();
                try (BufferedReader reader = new BufferedReader(
                        new InputStreamReader(conn.getInputStream()))) {
                    String line;
                    while ((line = reader.readLine()) != null) {
                        sb.append(line);
                    }
                }

                JSONObject release = new JSONObject(sb.toString());
                String tagName = release.optString("tag_name", "").trim();
                String body = release.optString("body", "");
                JSONArray assets = release.optJSONArray("assets");

                String apkUrl = null;
                String apkName = "applock-update.apk";
                if (assets != null) {
                    for (int i = 0; i < assets.length(); i++) {
                        JSONObject asset = assets.getJSONObject(i);
                        String name = asset.optString("name", "");
                        if (name.toLowerCase().endsWith(".apk")) {
                            apkUrl = asset.optString("browser_download_url", null);
                            apkName = name;
                            break;
                        }
                    }
                }

                String currentVersion = getCurrentVersionName(activity);
                if (!isNewerVersion(tagName, currentVersion)) {
                    if (manualCheck) {
                        postToUi(() -> Toast.makeText(activity,
                                "لديك أحدث إصدار (" + currentVersion + ")",
                                Toast.LENGTH_SHORT).show());
                    }
                    return;
                }

                if (apkUrl == null || apkUrl.isEmpty()) {
                    if (manualCheck) {
                        postToUi(() -> Toast.makeText(activity,
                                "تم العثور على إصدار " + tagName + " لكن لا يوجد ملف APK مرفق.",
                                Toast.LENGTH_LONG).show());
                    }
                    return;
                }

                final String finalUrl = apkUrl;
                final String finalName = apkName;
                postToUi(() -> showUpdateDialog(tagName, currentVersion, body, finalUrl, finalName));

            } catch (Exception e) {
                if (manualCheck) {
                    postToUi(() -> Toast.makeText(activity,
                            "فشل فحص التحديثات: " + e.getMessage(),
                            Toast.LENGTH_SHORT).show());
                }
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    private void showUpdateDialog(String newVersion, String currentVersion, String notes,
                                  String apkUrl, String apkName) {
        if (activity.isFinishing() || activity.isDestroyed()) {
            return;
        }
        String message = "إصدار جديد متاح: " + newVersion
                + "\nالإصدار الحالي: " + currentVersion
                + "\n\nسيتم التحديث مباشرة فوق النسخة الحالية بدون حذف التطبيق أو إعداداتك.";
        if (notes != null && !notes.trim().isEmpty()) {
            message += "\n\nالتغييرات:\n" + notes.trim();
        }

        new AlertDialog.Builder(activity)
                .setTitle("تحديث متاح")
                .setMessage(message)
                .setPositiveButton("تنزيل وتثبيت", (d, w) -> startDownloadAndInstall(apkUrl, apkName))
                .setNegativeButton("لاحقاً", null)
                .show();
    }

    private void startDownloadAndInstall(String apkUrl, String apkName) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                && !activity.getPackageManager().canRequestPackageInstalls()) {
            Toast.makeText(activity,
                    "اسمح بتثبيت التطبيقات من AppLock ثم اضغط تنزيل وتثبيت مرة أخرى",
                    Toast.LENGTH_LONG).show();
            Intent intent = new Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                    Uri.parse("package:" + activity.getPackageName()));
            activity.startActivity(intent);
            return;
        }

        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (24 * activity.getResources().getDisplayMetrics().density);
        layout.setPadding(pad, pad, pad, pad);

        TextView label = new TextView(activity);
        label.setText("جاري تنزيل التحديث...");
        ProgressBar progressBar = new ProgressBar(activity, null,
                android.R.attr.progressBarStyleHorizontal);
        progressBar.setMax(100);
        progressBar.setProgress(0);

        layout.addView(label);
        layout.addView(progressBar);

        AlertDialog dialog = new AlertDialog.Builder(activity)
                .setTitle("تنزيل التحديث")
                .setView(layout)
                .setCancelable(false)
                .show();

        executor.execute(() -> {
            HttpURLConnection conn = null;
            try {
                File updatesDir = new File(activity.getCacheDir(), "updates");
                if (!updatesDir.exists() && !updatesDir.mkdirs()) {
                    throw new IllegalStateException("تعذر إنشاء مجلد التحديث");
                }
                String safeName = apkName.replaceAll("[^a-zA-Z0-9._-]", "_");
                if (!safeName.endsWith(".apk")) {
                    safeName += ".apk";
                }
                File outputFile = new File(updatesDir, safeName);

                URL url = new URL(apkUrl);
                int redirects = 0;
                while (redirects < 5) {
                    conn = (HttpURLConnection) url.openConnection();
                    conn.setInstanceFollowRedirects(true);
                    conn.setRequestProperty("User-Agent", "AppLock-Android-Updater");
                    conn.setConnectTimeout(15000);
                    conn.setReadTimeout(30000);
                    int status = conn.getResponseCode();
                    if (status == HttpURLConnection.HTTP_MOVED_TEMP
                            || status == HttpURLConnection.HTTP_MOVED_PERM
                            || status == HttpURLConnection.HTTP_SEE_OTHER
                            || status == 307 || status == 308) {
                        String location = conn.getHeaderField("Location");
                        conn.disconnect();
                        url = new URL(url, location);
                        redirects++;
                        continue;
                    }
                    if (status != HttpURLConnection.HTTP_OK) {
                        throw new IllegalStateException("HTTP " + status);
                    }
                    break;
                }

                long total = conn.getContentLengthLong();
                try (InputStream in = new BufferedInputStream(conn.getInputStream());
                     FileOutputStream out = new FileOutputStream(outputFile)) {
                    byte[] buffer = new byte[8192];
                    long downloaded = 0;
                    int read;
                    while ((read = in.read(buffer)) != -1) {
                        out.write(buffer, 0, read);
                        downloaded += read;
                        if (total > 0) {
                            int pct = (int) ((downloaded * 100L) / total);
                            postToUi(() -> {
                                progressBar.setProgress(pct);
                                label.setText("جاري تنزيل التحديث... " + pct + "%");
                            });
                        }
                    }
                    out.flush();
                }

                if (outputFile.length() == 0) {
                    throw new IllegalStateException("ملف التحديث فارغ");
                }

                postToUi(() -> {
                    dialog.dismiss();
                    installApk(outputFile);
                });
            } catch (Exception e) {
                postToUi(() -> {
                    dialog.dismiss();
                    Toast.makeText(activity,
                            "فشل تنزيل التحديث: " + e.getMessage(),
                            Toast.LENGTH_LONG).show();
                });
            } finally {
                if (conn != null) {
                    conn.disconnect();
                }
            }
        });
    }

    private void installApk(File apkFile) {
        try {
            Uri apkUri = FileProvider.getUriForFile(
                    activity,
                    activity.getPackageName() + ".fileprovider",
                    apkFile);
            Intent intent = new Intent(Intent.ACTION_VIEW);
            intent.setDataAndType(apkUri, "application/vnd.android.package-archive");
            intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            activity.startActivity(intent);
        } catch (Exception e) {
            Toast.makeText(activity,
                    "تعذر فتح مثبت الحزم: " + e.getMessage(),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void cleanupOldUpdates() {
        executor.execute(() -> {
            File updatesDir = new File(activity.getCacheDir(), "updates");
            if (updatesDir.exists()) {
                File[] files = updatesDir.listFiles();
                if (files != null) {
                    for (File file : files) {
                        //noinspection ResultOfMethodCallIgnored
                        file.delete();
                    }
                }
            }
        });
    }

    static boolean isNewerVersion(String remoteTag, String localVersion) {
        if (remoteTag == null || remoteTag.trim().isEmpty()) {
            return false;
        }
        String r = remoteTag.trim().replaceFirst("^[vV]", "");
        String l = (localVersion == null ? "0" : localVersion.trim().replaceFirst("^[vV]", ""));

        // Strip any pre-release suffix for numeric comparison
        String[] rParts = r.split("-")[0].split("\\.");
        String[] lParts = l.split("-")[0].split("\\.");
        int len = Math.max(rParts.length, lParts.length);

        for (int i = 0; i < len; i++) {
            int rv = i < rParts.length ? parseIntSafe(rParts[i]) : 0;
            int lv = i < lParts.length ? parseIntSafe(lParts[i]) : 0;
            if (rv != lv) {
                return rv > lv;
            }
        }
        return false;
    }

    private static int parseIntSafe(String part) {
        try {
            return Integer.parseInt(part.replaceAll("[^0-9]", ""));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private void postToUi(Runnable runnable) {
        mainHandler.post(() -> {
            if (!activity.isFinishing() && !activity.isDestroyed()) {
                runnable.run();
            }
        });
    }
}

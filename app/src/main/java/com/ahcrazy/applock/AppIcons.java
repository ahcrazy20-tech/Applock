package com.ahcrazy.applock;

import android.content.Context;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;
import android.widget.ImageView;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Loads app icons off the main thread, already at the size of the list. Main thread only. */
final class AppIcons {

    private static final int MAX_CACHED = 200;
    private static final long FADE_MS = 120L;

    private final PackageManager packages;
    private final int size;
    private final LruCache<String, Bitmap> loaded = new LruCache<>(MAX_CACHED);
    private final ExecutorService loader = Executors.newFixedThreadPool(2);
    private final Handler main = new Handler(Looper.getMainLooper());

    AppIcons(Context context, int size) {
        this.packages = context.getApplicationContext().getPackageManager();
        this.size = size;
    }

    void show(ImageView view, ApplicationInfo app) {
        view.animate().cancel();
        view.setAlpha(1f);
        view.setTag(app.packageName);
        Bitmap ready = loaded.get(app.packageName);
        view.setImageBitmap(ready);
        if (ready != null) {
            return;
        }
        loader.execute(() -> {
            // The row may have moved on to another app while this one was waiting.
            if (!app.packageName.equals(view.getTag())) {
                return;
            }
            Bitmap icon = draw(app.loadIcon(packages));
            main.post(() -> {
                loaded.put(app.packageName, icon);
                if (app.packageName.equals(view.getTag())) {
                    view.setImageBitmap(icon);
                    view.setAlpha(0f);
                    view.animate().alpha(1f).setDuration(FADE_MS);
                }
            });
        });
    }

    void close() {
        loader.shutdownNow();
        main.removeCallbacksAndMessages(null);
    }

    private Bitmap draw(Drawable icon) {
        Bitmap bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        icon.setBounds(0, 0, size, size);
        icon.draw(new Canvas(bitmap));
        return bitmap;
    }
}

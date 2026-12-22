package com.ahcrazy.applock;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.text.format.DateUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

import java.io.File;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Lists failed unlock attempts, with the photo when one was taken. */
public class AttemptsActivity extends SecureActivity {

    private static final int THUMBNAIL_SAMPLE = 8;
    private static final int FULL_SAMPLE = 2;

    private final ExecutorService loader = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (isFinishing()) {
            return;
        }
        setContentView(R.layout.activity_attempts);
        findViewById(R.id.btnClearAttempts).setOnClickListener(v -> {
            AttemptLog.clear(this);
            show();
        });
        show();
    }

    private void show() {
        List<AttemptLog.Entry> entries = AttemptLog.read(this);
        findViewById(R.id.noAttempts).setVisibility(entries.isEmpty() ? View.VISIBLE : View.GONE);
        findViewById(R.id.attemptCard).setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
        findViewById(R.id.btnClearAttempts).setVisibility(entries.isEmpty() ? View.GONE : View.VISIBLE);
        ViewGroup list = findViewById(R.id.attemptList);
        list.removeAllViews();
        for (AttemptLog.Entry entry : entries) {
            View row = LayoutInflater.from(this).inflate(R.layout.item_attempt, list, false);
            ((TextView) row.findViewById(R.id.attemptApp)).setText(entry.packageName == null
                    ? getString(R.string.app_name) : AppNames.label(this, entry.packageName));
            ((TextView) row.findViewById(R.id.attemptTime)).setText(DateUtils.formatDateTime(this,
                    entry.timeMs, DateUtils.FORMAT_SHOW_DATE | DateUtils.FORMAT_SHOW_TIME));
            ImageView photo = row.findViewById(R.id.attemptPhoto);
            list.addView(row);
            if (entry.photo != null) {
                loader.execute(() -> {
                    Bitmap thumbnail = load(entry, THUMBNAIL_SAMPLE);
                    runOnUiThread(() -> showThumbnail(photo, thumbnail, entry));
                });
            }
        }
    }

    private void showThumbnail(ImageView photo, Bitmap thumbnail, AttemptLog.Entry entry) {
        if (thumbnail == null || isDestroyed()) {
            return;
        }
        photo.setVisibility(View.VISIBLE);
        photo.setImageBitmap(thumbnail);
        photo.setContentDescription(getString(R.string.attempt_photo));
        photo.setOnClickListener(v -> showPhoto(entry));
    }

    @Override
    protected void onDestroy() {
        loader.shutdown();
        super.onDestroy();
    }

    private Bitmap load(AttemptLog.Entry entry, int sample) {
        if (entry.photo == null) {
            return null;
        }
        BitmapFactory.Options options = new BitmapFactory.Options();
        options.inSampleSize = sample;
        return BitmapFactory.decodeFile(
                new File(AttemptLog.photoDirectory(this), entry.photo).getPath(), options);
    }

    private void showPhoto(AttemptLog.Entry entry) {
        ImageView view = new ImageView(this);
        view.setAdjustViewBounds(true);
        view.setImageBitmap(load(entry, FULL_SAMPLE));
        new MaterialAlertDialogBuilder(this).setView(view)
                .setPositiveButton(R.string.done, null).show();
    }
}

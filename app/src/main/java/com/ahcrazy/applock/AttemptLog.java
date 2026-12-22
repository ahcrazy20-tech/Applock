package com.ahcrazy.applock;

import android.content.Context;
import android.util.AtomicFile;
import android.util.Log;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Failed unlock attempts, newest first, kept in app-private storage on this phone only. */
final class AttemptLog {

    static final int MAX_ENTRIES = 50;
    private static final String TAG = "AttemptLog";

    static final class Entry {
        final long timeMs;
        /** App that was being opened, or null for AppLock's own screens. */
        final String packageName;
        /** File name inside {@link #photoDirectory}, or null. */
        String photo;

        Entry(long timeMs, String packageName, String photo) {
            this.timeMs = timeMs;
            this.packageName = packageName;
            this.photo = photo;
        }
    }

    private AttemptLog() {
    }

    static File photoDirectory(Context context) {
        return new File(context.getFilesDir(), "attempts");
    }

    static synchronized void add(Context context, long timeMs, String packageName) {
        List<Entry> entries = read(context);
        entries.add(0, new Entry(timeMs, packageName, null));
        while (entries.size() > MAX_ENTRIES) {
            deletePhoto(context, entries.remove(entries.size() - 1));
        }
        write(context, entries);
    }

    /** Links a photo to the attempt made at {@code timeMs}; deletes it when that entry is gone. */
    static synchronized void attachPhoto(Context context, long timeMs, String photo) {
        List<Entry> entries = read(context);
        for (Entry entry : entries) {
            if (entry.timeMs == timeMs) {
                entry.photo = photo;
                write(context, entries);
                return;
            }
        }
        deletePhoto(context, new Entry(timeMs, null, photo));
    }

    static synchronized List<Entry> read(Context context) {
        List<Entry> entries = new ArrayList<>();
        AtomicFile file = file(context);
        if (!file.getBaseFile().exists()) {
            return entries;
        }
        try {
            JSONArray array = new JSONArray(new String(file.readFully(), StandardCharsets.UTF_8));
            for (int i = 0; i < array.length(); i++) {
                JSONObject item = array.getJSONObject(i);
                entries.add(new Entry(item.getLong("time"),
                        item.has("app") ? item.getString("app") : null,
                        item.has("photo") ? item.getString("photo") : null));
            }
        } catch (IOException | JSONException e) {
            Log.w(TAG, "The attempt log is unreadable", e);
        }
        return entries;
    }

    static synchronized void clear(Context context) {
        for (Entry entry : read(context)) {
            deletePhoto(context, entry);
        }
        file(context).delete();
    }

    private static void deletePhoto(Context context, Entry entry) {
        if (entry.photo != null && !new File(photoDirectory(context), entry.photo).delete()) {
            Log.w(TAG, "Photo was already gone");
        }
    }

    private static AtomicFile file(Context context) {
        return new AtomicFile(new File(context.getFilesDir(), "attempts.json"));
    }

    private static void write(Context context, List<Entry> entries) {
        AtomicFile file = file(context);
        FileOutputStream out = null;
        try {
            JSONArray array = new JSONArray();
            for (Entry entry : entries) {
                array.put(new JSONObject().put("time", entry.timeMs)
                        .putOpt("app", entry.packageName).putOpt("photo", entry.photo));
            }
            out = file.startWrite();
            out.write(array.toString().getBytes(StandardCharsets.UTF_8));
            file.finishWrite(out);
        } catch (IOException | JSONException e) {
            file.failWrite(out);
            Log.w(TAG, "Could not save the attempt log", e);
        }
    }
}

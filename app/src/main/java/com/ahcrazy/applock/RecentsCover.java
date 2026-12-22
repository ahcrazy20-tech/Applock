package com.ahcrazy.applock;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.res.Configuration;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.RectF;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextPaint;
import android.text.TextUtils;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import androidx.annotation.VisibleForTesting;
import androidx.appcompat.app.AppCompatDelegate;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Draws cards of its own over previews in the open-apps screen. They move with the previews at the
 * full rate of the display. Touches pass through, so the cards can still be opened, moved and swiped
 * away. Main thread only, except {@link #prepare}.
 */
final class RecentsCover {

    static final class Box {
        final Rect bounds;
        /** The locked app, or null when it is not known. */
        final String packageName;
        /** Stays the same while the preview is on screen. */
        final Object key;
        final long sampledAtMs;
        /** The app icon sits on the upper edge, inside {@link #bounds} but above the preview. */
        final boolean iconOnTop;
        /** Previews of other apps that lie on top of this one. */
        final List<Box> above = new ArrayList<>();

        Box(Rect bounds, String packageName, Object key, long sampledAtMs, boolean iconOnTop) {
            this.bounds = bounds;
            this.packageName = packageName;
            this.key = key;
            this.sampledAtMs = sampledAtMs;
            this.iconOnTop = iconOnTop;
        }

        private float[] corners() {
            return new float[]{bounds.left, bounds.top, bounds.right, bounds.bottom};
        }
    }

    private static final String TAG = "RecentsCover";
    /** One UI 8: the preview starts this far down its card, and the icon is twice as high. */
    private static final float ICON_INSET = 0.05f;
    private static final float ICON_CARD_RATIO = 2.14f;

    private final AccessibilityService service;
    private final Map<String, CoverStyle> styles = new ConcurrentHashMap<>();
    private BoxView view;

    RecentsCover(AccessibilityService service) {
        this.service = service;
    }

    @VisibleForTesting
    View view() {
        return view;
    }

    /** Only the card shape seen on One UI; any other layout is covered completely. */
    static boolean hasIconOnTop(Rect card, Rect screen) {
        return screen.height() > screen.width() && card.width() > 0
                && Math.abs(card.height() / (float) card.width() - ICON_CARD_RATIO) < 0.1f;
    }

    /** Loads what the covers of these apps show. Slow the first time, so not for the main thread. */
    void prepare(Set<String> packageNames) {
        styles.keySet().retainAll(packageNames);
        for (String packageName : packageNames) {
            if (!styles.containsKey(packageName)) {
                CoverStyle style = CoverStyle.load(service, packageName);
                if (style != null) {
                    styles.put(packageName, style);
                }
            }
        }
    }

    /** Colour of the cover of an app, away from its icon and name. Read by tests. */
    int background(String packageName) {
        return CoverStyle.background(packageName == null ? null : styles.get(packageName), isNight(service));
    }

    private static boolean isNight(Context context) {
        int chosen = AppLockSettings.getNightMode(context);
        if (chosen == AppCompatDelegate.MODE_NIGHT_YES || chosen == AppCompatDelegate.MODE_NIGHT_NO) {
            return chosen == AppCompatDelegate.MODE_NIGHT_YES;
        }
        return (context.getResources().getConfiguration().uiMode & Configuration.UI_MODE_NIGHT_MASK)
                == Configuration.UI_MODE_NIGHT_YES;
    }

    /** Shows exactly these boxes; without any, the window stays ready but empty. */
    void show(List<Box> boxes) {
        if (view == null) {
            BoxView added = new BoxView(service);
            try {
                service.getSystemService(WindowManager.class).addView(added, layoutParams());
            } catch (RuntimeException e) {
                Log.w(TAG, "The cover was refused", e);
                return;
            }
            view = added;
        }
        view.setBoxes(boxes);
    }

    void remove() {
        if (view != null) {
            try {
                service.getSystemService(WindowManager.class).removeViewImmediate(view);
            } catch (RuntimeException e) {
                Log.w(TAG, "The cover was already gone", e);
            }
            view = null;
        }
    }

    private static WindowManager.LayoutParams layoutParams() {
        WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                        | WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
                        | WindowManager.LayoutParams.FLAG_HARDWARE_ACCELERATED,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.LEFT;
        params.windowAnimations = 0;
        params.setTitle("AppLock recents cover");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS;
            params.setFitInsetsTypes(0);
        } else if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            params.layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }
        return params;
    }

    /** One preview between two updates. */
    private static final class Track {
        Box box;
        final MotionTrack motion;
        float alpha;
        boolean gone;

        Track(Box box) {
            this.box = box;
            motion = new MotionTrack(box.corners(), box.sampledAtMs);
        }

        void update(Box next) {
            box = next;
            motion.sample(next.corners(), next.sampledAtMs);
            gone = false;
        }

        /** The preview itself, without the space that its icon needs above it. */
        void preview(RectF into) {
            into.set(motion.shown[0], motion.shown[1], motion.shown[2], motion.shown[3]);
            if (box.iconOnTop) {
                into.top += into.height() * ICON_INSET;
            }
        }
    }

    private final class BoxView extends View {

        private static final float FADE_IN_MS = 60f;
        private static final float FADE_OUT_MS = 120f;

        private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint picture = new Paint(Paint.ANTI_ALIAS_FLAG | Paint.FILTER_BITMAP_FLAG);
        private final TextPaint text = new TextPaint(Paint.ANTI_ALIAS_FLAG);
        private final Drawable lock;
        private final int[] origin = new int[2];
        private final RectF area = new RectF();
        private final RectF part = new RectF();
        private final Path clip = new Path();
        private final Map<Object, Track> covers = new HashMap<>();
        private final Map<Object, Track> above = new HashMap<>();
        private long drawnAtMs;

        BoxView(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            text.setTextAlign(Paint.Align.CENTER);
            lock = context.getDrawable(R.drawable.ic_lock).mutate();
        }

        void setBoxes(List<Box> next) {
            if (next.isEmpty() && covers.isEmpty()) {
                return;
            }
            for (Track track : covers.values()) {
                track.gone = true;
            }
            for (Track track : above.values()) {
                track.gone = true;
            }
            for (Box box : next) {
                put(covers, box);
                for (Box other : box.above) {
                    put(above, other);
                }
            }
            above.values().removeIf(track -> track.gone);
            invalidate();
        }

        private void put(Map<Object, Track> tracks, Box box) {
            Track track = tracks.get(box.key);
            if (track == null) {
                tracks.put(box.key, new Track(box));
            } else {
                track.update(box);
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            long now = SystemClock.uptimeMillis();
            // After a pause the first frame counts as one frame, not as the whole pause.
            float passed = Math.min(16f, now - drawnAtMs);
            drawnAtMs = now;
            boolean again = false;
            for (Track track : above.values()) {
                again |= track.motion.advance(now);
            }
            getLocationOnScreen(origin);
            canvas.translate(-origin[0], -origin[1]);
            boolean night = isNight(getContext());
            for (Iterator<Track> all = covers.values().iterator(); all.hasNext(); ) {
                Track track = all.next();
                again |= track.motion.advance(now);
                track.alpha = track.gone ? track.alpha - passed / FADE_OUT_MS
                        : Math.min(1f, track.alpha + passed / FADE_IN_MS);
                if (track.alpha <= 0f) {
                    all.remove();
                    continue;
                }
                again |= track.alpha < 1f;
                draw(canvas, track, night);
            }
            if (again) {
                postInvalidateOnAnimation();
            }
        }

        private void draw(Canvas canvas, Track track, boolean night) {
            Box box = track.box;
            CoverStyle style = box.packageName == null ? null : styles.get(box.packageName);
            int alpha = Math.round(255 * track.alpha);
            canvas.save();
            for (Box other : box.above) {
                Track front = above.get(other.key);
                if (front != null) {
                    front.preview(part);
                    clip.rewind();
                    clip.addRoundRect(part, radius(part, other), radius(part, other), Path.Direction.CW);
                    canvas.clipOutPath(clip);
                }
            }
            track.preview(area);
            fill.setColor(CoverStyle.background(style, night));
            fill.setAlpha(alpha);
            canvas.drawRoundRect(area, radius(area, box), radius(area, box), fill);
            drawContent(canvas, box, style, alpha, night);
            android.util.Log.i("RecentsCoverTest", "TIME draw " + SystemClock.uptimeMillis() + " " + area.left + ".." + area.right);
            canvas.restore();
        }

        /** Less than the rounding of the previews, so no corner sticks out. */
        private float radius(RectF card, Box box) {
            return card.width() * (box.iconOnTop ? 0.07f : 0.045f);
        }

        private void drawContent(Canvas canvas, Box box, CoverStyle style, int alpha, boolean night) {
            float unit = Math.min(area.width(), getWidth() * 0.7f) / 100f;
            float x = area.centerX();
            float y = area.centerY() - 6 * unit;
            int ink = night ? 0xFFE2E5E3 : 0xFF2A312F;
            picture.setAlpha(alpha);
            boolean iconInMiddle = style != null && !box.iconOnTop;
            if (iconInMiddle) {
                drawIcon(canvas, style.icon, x, y, 24 * unit);
            }
            float badge = (iconInMiddle ? 6 : 13) * unit;
            float badgeX = iconInMiddle ? x + 10 * unit : x;
            float badgeY = iconInMiddle ? y + 10 * unit : y;
            fill.setColor(night ? 0xFF323A38 : 0xFFFFFFFF);
            fill.setAlpha(alpha);
            canvas.drawCircle(badgeX, badgeY, badge, fill);
            lock.setTint(ink);
            lock.setAlpha(alpha);
            float half = badge * 0.55f;
            lock.setBounds(Math.round(badgeX - half), Math.round(badgeY - half),
                    Math.round(badgeX + half), Math.round(badgeY + half));
            lock.draw(canvas);
            if (style != null) {
                text.setColor(ink);
                text.setAlpha(alpha);
                text.setTextSize(6.5f * unit);
                CharSequence name = TextUtils.ellipsize(style.name, text, 80 * unit, TextUtils.TruncateAt.END);
                canvas.drawText(name, 0, name.length(), x, y + 25 * unit, text);
            }
            if (style != null && box.iconOnTop) {
                // The launcher's own icon is half hidden by the cover and fades out at the sides.
                float away = Math.abs(x - getWidth() / 2f) / (getWidth() / 3f);
                picture.setAlpha(Math.round(alpha * Math.max(0f, 1f - away)));
                float size = area.height() / (1f - ICON_INSET) * ICON_INSET * 2f;
                drawIcon(canvas, style.icon, x, area.top, size);
            }
        }

        private void drawIcon(Canvas canvas, Bitmap icon, float x, float y, float size) {
            part.set(x - size / 2, y - size / 2, x + size / 2, y + size / 2);
            canvas.drawBitmap(icon, null, part, picture);
        }
    }
}

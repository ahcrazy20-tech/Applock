package com.ahcrazy.applock;

import android.accessibilityservice.AccessibilityService;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Rect;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Draws opaque boxes over previews in the open-apps screen. Touches pass through, so the cards can
 * still be opened, moved and swiped away. Main thread only.
 */
final class RecentsCover {

    static final class Box {
        final Rect bounds;
        final String packageName;

        Box(Rect bounds, String packageName) {
            this.bounds = bounds;
            this.packageName = packageName;
        }
    }

    static final int COLOR = 0xFF1F2A28;
    private static final String TAG = "RecentsCover";

    private final AccessibilityService service;
    private BoxView view;

    RecentsCover(AccessibilityService service) {
        this.service = service;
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

    private static final class BoxView extends View {

        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Map<String, Drawable> icons = new HashMap<>();
        private final Drawable lock;
        private final float density;
        private final int[] origin = new int[2];
        private List<Box> boxes = Collections.emptyList();

        BoxView(Context context) {
            super(context);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
            density = getResources().getDisplayMetrics().density;
            paint.setColor(COLOR);
            lock = context.getDrawable(R.drawable.ic_lock).mutate();
            lock.setTint(0xFFFFFFFF);
        }

        void setBoxes(List<Box> next) {
            if (!next.isEmpty() || !boxes.isEmpty()) {
                boxes = new ArrayList<>(next);
                invalidate();
            }
        }

        @Override
        protected void onDraw(Canvas canvas) {
            getLocationOnScreen(origin);
            canvas.translate(-origin[0], -origin[1]);
            // Smaller than the rounding of the previews, so no corner sticks out.
            float radius = 8 * density;
            for (Box box : boxes) {
                Rect area = box.bounds;
                canvas.drawRoundRect(area.left, area.top, area.right, area.bottom, radius, radius, paint);
                canvas.save();
                canvas.clipRect(area);
                Drawable icon = icon(box.packageName);
                int gap = (int) (8 * density);
                if (icon != null) {
                    drawCentered(canvas, icon, area.centerX(), area.centerY() - (int) (28 * density) - gap,
                            (int) (56 * density));
                    drawCentered(canvas, lock, area.centerX(), area.centerY() + (int) (14 * density) + gap,
                            (int) (28 * density));
                } else {
                    drawCentered(canvas, lock, area.centerX(), area.centerY(), (int) (40 * density));
                }
                canvas.restore();
            }
        }

        private static void drawCentered(Canvas canvas, Drawable drawable, int x, int y, int size) {
            drawable.setBounds(x - size / 2, y - size / 2, x + size / 2, y + size / 2);
            drawable.draw(canvas);
        }

        private Drawable icon(String packageName) {
            if (packageName == null) {
                return null;
            }
            if (!icons.containsKey(packageName)) {
                Drawable icon = null;
                try {
                    icon = getContext().getPackageManager().getApplicationIcon(packageName);
                } catch (PackageManager.NameNotFoundException e) {
                    // Uninstalled a moment ago: the lock alone is enough.
                }
                icons.put(packageName, icon);
            }
            return icons.get(packageName);
        }
    }
}

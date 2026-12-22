package com.ahcrazy.applock;

import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.drawable.Drawable;

import androidx.core.graphics.ColorUtils;

/** Icon, name and tint of one locked app, made ahead of time because loading icons is slow. */
final class CoverStyle {

    private static final int LIGHT = 0xFFF3F5F4;
    private static final int DARK = 0xFF1B2120;
    private static final int SAMPLE = 16;
    private static final float TINT = 0.18f;

    final Bitmap icon;
    final String name;
    private final int tint;

    private CoverStyle(Bitmap icon, String name, int tint) {
        this.icon = icon;
        this.name = name;
        this.tint = tint;
    }

    /** @return null when the app is no longer installed or has no icon */
    static CoverStyle load(Context context, String packageName) {
        Drawable drawable;
        try {
            drawable = context.getPackageManager().getApplicationIcon(packageName);
        } catch (PackageManager.NameNotFoundException e) {
            return null;
        }
        if (drawable == null) {
            return null;
        }
        int size = Math.round(72 * context.getResources().getDisplayMetrics().density);
        Bitmap icon = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        drawable.setBounds(0, 0, size, size);
        drawable.draw(new Canvas(icon));
        return new CoverStyle(icon, AppNames.label(context, packageName).toString(), averageColor(icon));
    }

    /** Background of a cover; without a style it is the plain surface. */
    static int background(CoverStyle style, boolean night) {
        int surface = night ? DARK : LIGHT;
        return style == null ? surface : ColorUtils.blendARGB(surface, style.tint, TINT);
    }

    private static int averageColor(Bitmap icon) {
        Bitmap small = Bitmap.createScaledBitmap(icon, SAMPLE, SAMPLE, true);
        long red = 0;
        long green = 0;
        long blue = 0;
        long weight = 1;
        for (int y = 0; y < SAMPLE; y++) {
            for (int x = 0; x < SAMPLE; x++) {
                int color = small.getPixel(x, y);
                int alpha = Color.alpha(color);
                red += (long) Color.red(color) * alpha;
                green += (long) Color.green(color) * alpha;
                blue += (long) Color.blue(color) * alpha;
                weight += alpha;
            }
        }
        return Color.rgb((int) (red / weight), (int) (green / weight), (int) (blue / weight));
    }
}

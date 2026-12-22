package com.ahcrazy.applock;

import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;

import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

/** Shows how many digits were typed. Dots grow in one by one, and shake after a wrong PIN. */
public class PinDotsView extends View {

    /** Empty places shown before anything is typed: the shortest PIN there can be. */
    private static final int MIN_PLACES = PinHasher.MIN_LENGTH;
    private static final long GROW_MS = 120L;
    private static final long SHAKE_MS = 320L;

    private final Paint filled = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint empty = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final float density;
    private ValueAnimator growing;
    private int count;
    /** Follows {@link #count}; the part after the point is how far the newest dot has grown. */
    private float progress;

    public PinDotsView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        filled.setColor(MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary));
        empty.setColor(MaterialColors.getColor(this, com.google.android.material.R.attr.colorOutlineVariant));
    }

    void setCount(int next) {
        if (next == count) {
            return;
        }
        count = next;
        if (growing != null) {
            growing.cancel();
        }
        growing = ValueAnimator.ofFloat(progress, next);
        growing.setDuration(GROW_MS);
        growing.addUpdateListener(animator -> {
            progress = (float) animator.getAnimatedValue();
            invalidate();
        });
        growing.start();
    }

    void shake() {
        float step = 10 * density;
        ObjectAnimator.ofFloat(this, TRANSLATION_X, 0f, -step, step, -step, step, -step / 2, 0f)
                .setDuration(SHAKE_MS).start();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        setMeasuredDimension(resolveSize(Math.round(PinHasher.MAX_LENGTH * 22 * density), widthSpec),
                resolveSize(Math.round(40 * density), heightSpec));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float gap = Math.min(28 * density, getWidth() / (float) PinHasher.MAX_LENGTH);
        float places = Math.max(MIN_PLACES, progress);
        float x = (getWidth() - (places - 1) * gap) / 2f;
        float y = getHeight() / 2f;
        for (int i = 0; i < Math.ceil(places); i++, x += gap) {
            if (i < MIN_PLACES) {
                canvas.drawCircle(x, y, 6 * density, empty);
            }
            float size = Math.max(0f, Math.min(1f, progress - i));
            canvas.drawCircle(x, y, 8 * density * size, filled);
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        if (growing != null) {
            growing.cancel();
        }
        super.onDetachedFromWindow();
    }
}

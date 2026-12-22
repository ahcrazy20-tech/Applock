package com.ahcrazy.applock;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.HapticFeedbackConstants;
import android.view.MotionEvent;
import android.view.View;

import androidx.annotation.Nullable;

import com.google.android.material.color.MaterialColors;

/**
 * A 3 by 3 pattern pad. A pattern is reported as the digits 1 to 9 of the dots it visits, so it is
 * stored and checked exactly like a PIN.
 */
public class PatternView extends View {

    public interface Listener {
        void onPattern(String digits);
    }

    private static final int SIZE = 3;

    private final Paint dotPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint linePaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final StringBuilder visited = new StringBuilder();
    private final float density;
    private final int activeColor;
    private final int idleColor;
    private Listener listener;
    private float fingerX;
    private float fingerY;
    private boolean drawing;

    public PatternView(Context context, @Nullable AttributeSet attrs) {
        super(context, attrs);
        density = getResources().getDisplayMetrics().density;
        activeColor = MaterialColors.getColor(this, androidx.appcompat.R.attr.colorPrimary);
        idleColor = MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurfaceVariant);
        linePaint.setStrokeWidth(6 * density);
        linePaint.setStrokeCap(Paint.Cap.ROUND);
        linePaint.setColor(activeColor);
        setContentDescription(context.getString(R.string.pattern_desc));
    }

    public void setListener(Listener listener) {
        this.listener = listener;
    }

    public void clear() {
        visited.setLength(0);
        drawing = false;
        invalidate();
    }

    @Override
    protected void onMeasure(int widthSpec, int heightSpec) {
        int wanted = Math.round(280 * getResources().getDisplayMetrics().density);
        int side = Math.min(resolveSize(wanted, widthSpec), resolveSize(wanted, heightSpec));
        setMeasuredDimension(side, side);
    }

    private float center(int index) {
        return getWidth() * (2 * index + 1) / (2f * SIZE);
    }

    private float dotX(char digit) {
        return center((digit - '1') % SIZE);
    }

    private float dotY(char digit) {
        return center((digit - '1') / SIZE);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        for (int i = 1; i < visited.length(); i++) {
            canvas.drawLine(dotX(visited.charAt(i - 1)), dotY(visited.charAt(i - 1)),
                    dotX(visited.charAt(i)), dotY(visited.charAt(i)), linePaint);
        }
        if (drawing && visited.length() > 0) {
            char last = visited.charAt(visited.length() - 1);
            canvas.drawLine(dotX(last), dotY(last), fingerX, fingerY, linePaint);
        }
        for (char digit = '1'; digit <= '9'; digit++) {
            boolean on = isVisited(digit);
            dotPaint.setColor(on ? activeColor : idleColor);
            if (on) {
                dotPaint.setAlpha(50);
                canvas.drawCircle(dotX(digit), dotY(digit), 26 * density, dotPaint);
                dotPaint.setAlpha(255);
            }
            canvas.drawCircle(dotX(digit), dotY(digit), (on ? 13 : 8) * density, dotPaint);
        }
    }

    @SuppressLint("ClickableViewAccessibility") // Drawing has no click equivalent; a PIN is the accessible choice.
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        if (!isEnabled()) {
            return false;
        }
        fingerX = event.getX();
        fingerY = event.getY();
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                getParent().requestDisallowInterceptTouchEvent(true);
                visited.setLength(0);
                drawing = true;
                visitDotAt(fingerX, fingerY);
                break;
            case MotionEvent.ACTION_MOVE:
                for (int i = 0; i < event.getHistorySize(); i++) {
                    visitDotAt(event.getHistoricalX(i), event.getHistoricalY(i));
                }
                visitDotAt(fingerX, fingerY);
                break;
            case MotionEvent.ACTION_UP:
                drawing = false;
                if (visited.length() > 0 && listener != null) {
                    listener.onPattern(visited.toString());
                }
                break;
            default:
                clear();
                break;
        }
        invalidate();
        return true;
    }

    private boolean isVisited(char digit) {
        for (int i = 0; i < visited.length(); i++) {
            if (visited.charAt(i) == digit) {
                return true;
            }
        }
        return false;
    }

    private void visitDotAt(float x, float y) {
        float reach = getWidth() / (SIZE * 3f);
        for (char digit = '1'; digit <= '9'; digit++) {
            if (Math.hypot(x - dotX(digit), y - dotY(digit)) < reach && append(visited, digit)) {
                performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY);
            }
        }
    }

    /** Adds a dot, and first the unvisited dot that lies exactly between it and the last one. */
    static boolean append(StringBuilder pattern, char digit) {
        if (pattern.indexOf(String.valueOf(digit)) >= 0) {
            return false;
        }
        if (pattern.length() > 0) {
            int last = pattern.charAt(pattern.length() - 1) - '1';
            int next = digit - '1';
            int rows = last / SIZE + next / SIZE;
            int columns = last % SIZE + next % SIZE;
            if (rows % 2 == 0 && columns % 2 == 0) {
                char middle = (char) ('1' + rows / 2 * SIZE + columns / 2);
                if (pattern.indexOf(String.valueOf(middle)) < 0) {
                    pattern.append(middle);
                }
            }
        }
        pattern.append(digit);
        return true;
    }
}

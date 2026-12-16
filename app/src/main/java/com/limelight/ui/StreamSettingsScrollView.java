package com.limelight.ui;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.util.AttributeSet;
import android.view.MotionEvent;
import android.view.ViewConfiguration;
import android.widget.ScrollView;

import androidx.core.content.ContextCompat;

import com.limelight.R;

/** Keeps a downward cue visible while any settings remain below the viewport. */
public final class StreamSettingsScrollView extends ScrollView {
    private final Drawable chevron;
    private final GradientDrawable cueSurface = new GradientDrawable();
    private final int touchSlop;
    private boolean cuePressed;
    private float downX;
    private float downY;

    public StreamSettingsScrollView(Context context) {
        this(context, null);
    }

    public StreamSettingsScrollView(Context context, AttributeSet attrs) {
        super(context, attrs);
        chevron = ContextCompat.getDrawable(context, R.drawable.ic_stream_menu_chevron).mutate();
        touchSlop = ViewConfiguration.get(context).getScaledTouchSlop();
        chevron.setTint(ContextCompat.getColor(context, R.color.velvet_on_surface));
        cueSurface.setColor(ContextCompat.getColor(context, R.color.velvet_surface_container_highest));
        cueSurface.setCornerRadius(dp(8));
        setVerticalScrollBarEnabled(true);
        setScrollbarFadingEnabled(false);
        setVerticalFadingEdgeEnabled(true);
        setFadingEdgeLength(dp(12));
    }

    @Override
    public boolean dispatchTouchEvent(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                downX = event.getX();
                downY = event.getY();
                cuePressed = showsCue() && downX >= getWidth() - dp(48) && downY >= getHeight() - dp(48);
                break;
            case MotionEvent.ACTION_MOVE:
                if (Math.abs(event.getX() - downX) > touchSlop || Math.abs(event.getY() - downY) > touchSlop) {
                    cuePressed = false;
                }
                break;
            case MotionEvent.ACTION_UP:
                if (cuePressed) {
                    cuePressed = false;
                    MotionEvent cancel = MotionEvent.obtain(event);
                    cancel.setAction(MotionEvent.ACTION_CANCEL);
                    super.dispatchTouchEvent(cancel);
                    cancel.recycle();
                    smoothScrollBy(0, getHeight() - dp(32));
                    return true;
                }
                break;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_CANCEL:
                cuePressed = false;
                break;
        }
        return super.dispatchTouchEvent(event) || cuePressed;
    }

    @Override
    public void draw(Canvas canvas) {
        super.draw(canvas);
        if (!showsCue()) {
            return;
        }
        final int height = dp(22);
        final int right = getScrollX() + getWidth() - dp(9);
        final int bottom = getScrollY() + getHeight() - dp(4);
        final int left = right - dp(26);
        cueSurface.setBounds(left, bottom - height, right, bottom);
        cueSurface.draw(canvas);

        int saved = canvas.save();
        int centerX = (left + right) / 2;
        int centerY = bottom - height / 2;
        int radius = dp(8);
        canvas.rotate(90, centerX, centerY);
        chevron.setBounds(centerX - radius, centerY - radius, centerX + radius, centerY + radius);
        chevron.draw(canvas);
        canvas.restoreToCount(saved);
    }

    private boolean showsCue() {
        return getHeight() >= dp(48) && canScrollVertically(1);
    }

    private int dp(int value) {
        return Math.round(value * getResources().getDisplayMetrics().density);
    }
}

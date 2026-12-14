package com.limelight.ui;

import android.content.Context;
import android.util.AttributeSet;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * ScrollView that caps its height at three rendered lines of its child TextView while remaining scrollable.
 */
public final class ThreeLineScrollView extends ScrollView {
    public ThreeLineScrollView(Context context) {
        super(context);
    }

    public ThreeLineScrollView(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    public ThreeLineScrollView(Context context, AttributeSet attrs, int defStyleAttr) {
        super(context, attrs, defStyleAttr);
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int maxHeight = Math.round(78 * getResources().getDisplayMetrics().density);
        if (getChildCount() > 0 && getChildAt(0) instanceof TextView) {
            TextView tv = (TextView) getChildAt(0);
            int lineHeight = tv.getLineHeight();
            if (lineHeight > 0) {
                maxHeight = (lineHeight * 3) + tv.getPaddingTop() + tv.getPaddingBottom();
            }
        }
        int cappedSpec = MeasureSpec.makeMeasureSpec(maxHeight, MeasureSpec.AT_MOST);
        super.onMeasure(widthMeasureSpec, cappedSpec);
    }
}

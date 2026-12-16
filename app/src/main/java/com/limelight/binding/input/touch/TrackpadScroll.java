package com.limelight.binding.input.touch;

/** Keeps two-finger scrolling on the axis selected when the gesture was confirmed. */
final class TrackpadScroll {
    private static final int SCROLL_SPEED_FACTOR = 5;
    private static final double HORIZONTAL_DOMINANCE = 1.25;

    private enum Axis { NONE, VERTICAL, HORIZONTAL }

    private Axis axis = Axis.NONE;
    private double remainder;

    boolean isActive() {
        return axis != Axis.NONE;
    }

    boolean isHorizontal() {
        return axis == Axis.HORIZONTAL;
    }

    void lockAxis(int dx, int dy) {
        if (!isActive()) {
            axis = Math.abs(dx) > Math.abs(dy) * HORIZONTAL_DOMINANCE
                    ? Axis.HORIZONTAL : Axis.VERTICAL;
        }
    }

    short wheelDelta(int dx, int dy, int viewHeight) {
        if (!isActive()) {
            return 0;
        }

        double scale = (viewHeight > 0 ? 720.0 / viewHeight : 1.0) * SCROLL_SPEED_FACTOR;
        // Horizontal wheel direction is relative to the viewport. Move the content with the fingers.
        remainder += (isHorizontal() ? -dx : dy) * scale;
        long amount = Math.round(remainder);
        remainder -= amount;
        return (short) Math.max(Short.MIN_VALUE, Math.min(Short.MAX_VALUE, amount));
    }

    void reset() {
        axis = Axis.NONE;
        remainder = 0.0;
    }
}

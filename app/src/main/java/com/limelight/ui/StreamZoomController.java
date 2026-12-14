package com.limelight.ui;

import android.content.Context;
import android.graphics.Rect;
import android.view.GestureDetector;
import android.view.MotionEvent;
import android.view.ScaleGestureDetector;
import android.view.View;

/**
 * Handles pinch-to-zoom, single-finger pan when zoomed in, double-tap zoom toggle,
 * and free cursor-centered pinch-to-zoom on the stream surface.
 */
public final class StreamZoomController {
    private static final float MIN_SCALE = 1.0f;
    private static final float MAX_SCALE = 4.0f;
    private static final float DOUBLE_TAP_SCALE = 2.2f;

    public enum FreePinchResult {
        NOT_HANDLED,
        STARTED,
        CONSUMED
    }

    public interface TransformListener {
        void onTransformChanged();
    }

    private final View viewport;
    private final View target;
    private final ScaleGestureDetector scaleDetector;
    private final GestureDetector gestureDetector;
    private final Rect clipRect = new Rect();
    private final float pinchSpanSlop;
    private final float minPinchSpan;
    private TransformListener transformListener;

    private float scale = 1.0f;
    private float tx = 0.0f;
    private float ty = 0.0f;
    private float lastPanX;
    private float lastPanY;
    private int activePointerId = MotionEvent.INVALID_POINTER_ID;

    private boolean freePinchTracking = false;
    private boolean freePinchActive = false;
    private float initialPinchSpan = 0.0f;
    private float initialPinchFocusX = 0.0f;
    private float initialPinchFocusY = 0.0f;
    private float lastPinchSpan = 0.0f;
    private float lastPinchFocusX = 0.0f;
    private float lastPinchFocusY = 0.0f;

    public StreamZoomController(Context context, View viewport, View target) {
        this.viewport = viewport;
        this.target = target;
        float density = Math.max(0.75f, context.getResources().getDisplayMetrics().density);
        this.pinchSpanSlop = Math.max(28.0f, Math.round(16.0f * density));
        this.minPinchSpan = Math.max(24.0f, Math.round(12.0f * density));

        this.scaleDetector = new ScaleGestureDetector(context, new ScaleGestureDetector.SimpleOnScaleGestureListener() {
            @Override
            public boolean onScale(ScaleGestureDetector detector) {
                float previousScale = scale;
                float nextScale = clamp(scale * detector.getScaleFactor(), MIN_SCALE, MAX_SCALE);
                if (Math.abs(nextScale - previousScale) < 0.0001f) {
                    return false;
                }
                applyScaleAroundPoint(nextScale, detector.getFocusX(), detector.getFocusY());
                return true;
            }

            @Override
            public void onScaleEnd(ScaleGestureDetector detector) {
                if (scale < 1.03f) {
                    reset();
                }
            }
        });
        this.scaleDetector.setQuickScaleEnabled(false);

        this.gestureDetector = new GestureDetector(context, new GestureDetector.SimpleOnGestureListener() {
            @Override
            public boolean onDoubleTap(MotionEvent e) {
                if (scale > 1.05f) {
                    reset();
                } else {
                    applyScaleAroundPoint(DOUBLE_TAP_SCALE, e.getX(), e.getY());
                }
                return true;
            }
        });
    }

    public boolean onTouchEvent(MotionEvent event) {
        scaleDetector.onTouchEvent(event);
        gestureDetector.onTouchEvent(event);

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                activePointerId = event.getPointerId(0);
                lastPanX = event.getX(0);
                lastPanY = event.getY(0);
                break;

            case MotionEvent.ACTION_POINTER_DOWN:
                int newIdx = event.getActionIndex();
                activePointerId = event.getPointerId(newIdx);
                lastPanX = event.getX(newIdx);
                lastPanY = event.getY(newIdx);
                break;

            case MotionEvent.ACTION_MOVE:
                if (!scaleDetector.isInProgress() && isZoomed() && activePointerId != MotionEvent.INVALID_POINTER_ID) {
                    int idx = event.findPointerIndex(activePointerId);
                    if (idx >= 0) {
                        float x = event.getX(idx);
                        float y = event.getY(idx);
                        tx += x - lastPanX;
                        ty += y - lastPanY;
                        lastPanX = x;
                        lastPanY = y;
                        clampAndApply();
                    }
                }
                break;

            case MotionEvent.ACTION_POINTER_UP:
                int upIdx = event.getActionIndex();
                int upId = event.getPointerId(upIdx);
                if (upId == activePointerId) {
                    int nextIdx = upIdx == 0 ? 1 : 0;
                    if (nextIdx < event.getPointerCount()) {
                        activePointerId = event.getPointerId(nextIdx);
                        lastPanX = event.getX(nextIdx);
                        lastPanY = event.getY(nextIdx);
                    } else {
                        activePointerId = MotionEvent.INVALID_POINTER_ID;
                    }
                }
                break;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                activePointerId = MotionEvent.INVALID_POINTER_ID;
                break;
        }
        return true;
    }

    public void setTransformListener(TransformListener listener) {
        this.transformListener = listener;
    }

    public float getScale() {
        return scale;
    }

    public boolean isZoomed() {
        return scale > 1.005f;
    }

    public void cancelFreePinch() {
        freePinchTracking = false;
        freePinchActive = false;
        lastPinchSpan = 0.0f;
    }

    public FreePinchResult onFreePinchTouchEvent(
            MotionEvent event,
            boolean allowStartPinch,
            boolean centerOnCursor,
            float cursorNormX,
            float cursorNormY) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                cancelFreePinch();
                return FreePinchResult.NOT_HANDLED;

            case MotionEvent.ACTION_POINTER_DOWN:
                if (event.getPointerCount() == 2) {
                    float span = computeSpan(event);
                    float focusX = (event.getX(0) + event.getX(1)) * 0.5f;
                    float focusY = (event.getY(0) + event.getY(1)) * 0.5f;
                    if (freePinchActive) {
                        lastPinchSpan = span;
                        lastPinchFocusX = focusX;
                        lastPinchFocusY = focusY;
                        return FreePinchResult.CONSUMED;
                    } else if (allowStartPinch) {
                        freePinchTracking = true;
                        initialPinchSpan = lastPinchSpan = span;
                        initialPinchFocusX = lastPinchFocusX = focusX;
                        initialPinchFocusY = lastPinchFocusY = focusY;
                        return FreePinchResult.NOT_HANDLED;
                    }
                    return FreePinchResult.NOT_HANDLED;
                } else {
                    freePinchTracking = false;
                    lastPinchSpan = 0.0f;
                    return freePinchActive ? FreePinchResult.CONSUMED : FreePinchResult.NOT_HANDLED;
                }

            case MotionEvent.ACTION_MOVE:
                if (event.getPointerCount() == 2) {
                    float currSpan = computeSpan(event);
                    float currFocusX = (event.getX(0) + event.getX(1)) * 0.5f;
                    float currFocusY = (event.getY(0) + event.getY(1)) * 0.5f;

                    if (!freePinchActive) {
                        if (!allowStartPinch) {
                            freePinchTracking = false;
                            return FreePinchResult.NOT_HANDLED;
                        }
                        if (!freePinchTracking) {
                            freePinchTracking = true;
                            initialPinchSpan = lastPinchSpan = currSpan;
                            initialPinchFocusX = lastPinchFocusX = currFocusX;
                            initialPinchFocusY = lastPinchFocusY = currFocusY;
                            return FreePinchResult.NOT_HANDLED;
                        }
                        float spanDelta = Math.abs(currSpan - initialPinchSpan);
                        float focusDist = (float) Math.hypot(currFocusX - initialPinchFocusX, currFocusY - initialPinchFocusY);
                        if (Math.max(currSpan, initialPinchSpan) >= minPinchSpan &&
                                spanDelta >= pinchSpanSlop &&
                                spanDelta >= focusDist * 0.85f) {
                            freePinchActive = true;
                            lastPinchSpan = currSpan;
                            lastPinchFocusX = currFocusX;
                            lastPinchFocusY = currFocusY;
                            return FreePinchResult.STARTED;
                        }
                        return FreePinchResult.NOT_HANDLED;
                    } else {
                        if (lastPinchSpan >= minPinchSpan && currSpan >= minPinchSpan) {
                            float nextScale = clamp(scale * (currSpan / lastPinchSpan), MIN_SCALE, MAX_SCALE);
                            if (centerOnCursor) {
                                setScaleCenteredOnNormalizedPoint(nextScale, cursorNormX, cursorNormY);
                            } else {
                                tx += currFocusX - lastPinchFocusX;
                                ty += currFocusY - lastPinchFocusY;
                                applyScaleAroundPoint(nextScale, currFocusX, currFocusY);
                            }
                        }
                        lastPinchSpan = currSpan;
                        lastPinchFocusX = currFocusX;
                        lastPinchFocusY = currFocusY;
                        return FreePinchResult.CONSUMED;
                    }
                } else {
                    if (freePinchActive) {
                        lastPinchSpan = 0.0f;
                        return FreePinchResult.CONSUMED;
                    }
                    return FreePinchResult.NOT_HANDLED;
                }

            case MotionEvent.ACTION_POINTER_UP:
                freePinchTracking = false;
                lastPinchSpan = 0.0f;
                return freePinchActive ? FreePinchResult.CONSUMED : FreePinchResult.NOT_HANDLED;

            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL:
                boolean wasActive = freePinchActive;
                cancelFreePinch();
                if (wasActive && scale < 1.03f) {
                    reset();
                }
                return wasActive ? FreePinchResult.CONSUMED : FreePinchResult.NOT_HANDLED;

            default:
                return freePinchActive ? FreePinchResult.CONSUMED : FreePinchResult.NOT_HANDLED;
        }
    }

    private static float computeSpan(MotionEvent event) {
        return (float) Math.hypot(event.getX(1) - event.getX(0), event.getY(1) - event.getY(0));
    }

    public void centerOnNormalizedPoint(float normX, float normY) {
        int pw = viewport.getWidth();
        int ph = viewport.getHeight();
        int vw = target.getWidth();
        int vh = target.getHeight();
        if (pw <= 0 || ph <= 0 || vw <= 0 || vh <= 0 || !isZoomed()) {
            return;
        }
        float pivotX = target.getPivotX();
        float pivotY = target.getPivotY();
        tx = pw * 0.5f - target.getLeft() - pivotX - (normX * vw - pivotX) * scale;
        ty = ph * 0.5f - target.getTop() - pivotY - (normY * vh - pivotY) * scale;
        clampAndApply();
    }

    public void setScaleCenteredOnNormalizedPoint(float nextScale, float normX, float normY) {
        scale = clamp(nextScale, MIN_SCALE, MAX_SCALE);
        int pw = viewport.getWidth();
        int ph = viewport.getHeight();
        int vw = target.getWidth();
        int vh = target.getHeight();
        if (pw > 0 && ph > 0 && vw > 0 && vh > 0 && scale > 1.0005f) {
            float pivotX = target.getPivotX();
            float pivotY = target.getPivotY();
            tx = pw * 0.5f - target.getLeft() - pivotX - (normX * vw - pivotX) * scale;
            ty = ph * 0.5f - target.getTop() - pivotY - (normY * vh - pivotY) * scale;
        }
        clampAndApply();
    }

    public void reset() {
        scale = 1.0f;
        tx = 0.0f;
        ty = 0.0f;
        activePointerId = MotionEvent.INVALID_POINTER_ID;
        cancelFreePinch();
        clampAndApply();
    }

    public void reclamp() {
        clampAndApply();
    }

    private void applyScaleAroundPoint(float nextScale, float focusX, float focusY) {
        int vl = target.getLeft();
        int vt = target.getTop();
        int vw = target.getWidth();
        int vh = target.getHeight();
        if (vw <= 0 || vh <= 0) {
            scale = nextScale;
            return;
        }

        float centerX = vl + vw * 0.5f;
        float centerY = vt + vh * 0.5f;
        float ratio = nextScale / scale;
        tx = (focusX - centerX) - (focusX - centerX - tx) * ratio;
        ty = (focusY - centerY) - (focusY - centerY - ty) * ratio;
        scale = nextScale;
        clampAndApply();
    }

    private void clampAndApply() {
        int pw = viewport.getWidth();
        int ph = viewport.getHeight();
        int vw = target.getWidth();
        int vh = target.getHeight();

        if (pw <= 0 || ph <= 0 || vw <= 0 || vh <= 0) {
            target.setScaleX(scale);
            target.setScaleY(scale);
            target.setTranslationX(0f);
            target.setTranslationY(0f);
            target.setClipBounds(null);
            notifyTransformChanged();
            return;
        }

        if (scale <= 1.0005f) {
            scale = 1.0f;
            tx = 0.0f;
            ty = 0.0f;
            target.setScaleX(1.0f);
            target.setScaleY(1.0f);
            target.setTranslationX(0.0f);
            target.setTranslationY(0.0f);
            target.setClipBounds(null);
            notifyTransformChanged();
            return;
        }

        float maxTx = Math.max(0.0f, (vw * scale - pw) * 0.5f);
        float maxTy = Math.max(0.0f, (vh * scale - ph) * 0.5f);
        tx = clamp(tx, -maxTx, maxTx);
        ty = clamp(ty, -maxTy, maxTy);

        target.setScaleX(scale);
        target.setScaleY(scale);
        target.setTranslationX(tx);
        target.setTranslationY(ty);

        float centerX = target.getLeft() + vw * 0.5f + tx;
        float centerY = target.getTop() + vh * 0.5f + ty;
        int left = clampInt((int) Math.floor((0.0f - centerX) / scale + vw * 0.5f), 0, vw);
        int top = clampInt((int) Math.floor((0.0f - centerY) / scale + vh * 0.5f), 0, vh);
        int right = clampInt((int) Math.ceil((pw - centerX) / scale + vw * 0.5f), 0, vw);
        int bottom = clampInt((int) Math.ceil((ph - centerY) / scale + vh * 0.5f), 0, vh);
        clipRect.set(left, top, right, bottom);
        target.setClipBounds(clipRect);
        notifyTransformChanged();
    }

    private void notifyTransformChanged() {
        if (transformListener != null) {
            transformListener.onTransformChanged();
        }
    }

    private static float clamp(float value, float min, float max) {
        return Math.max(min, Math.min(value, max));
    }

    private static int clampInt(int value, int min, int max) {
        return Math.max(min, Math.min(value, max));
    }
}

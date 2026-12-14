package com.limelight.binding.input.touch;

import android.view.MotionEvent;

/**
 * Pure-Java touch coordinate context for Native Multi-Touch mode.
 *
 * Separates raw stream-normalized coordinates from transmitted coordinates,
 * computes zoom- and video-rect-aware boundaries via {@link SurfaceGeometry},
 * and applies a continuous, monotonic enhanced-touch mapping curve.
 */
public class NativeTouchContext {
    /**
     * Radial jitter flat region around initial contact in viewport pixels.
     * Configured from prefConfig in Game.
     */
    public static float INTIAL_ZONE_PIXELS = 0f;

    /**
     * Enable enhanced touch remapping in the configured side of the video.
     */
    public static boolean ENABLE_ENHANCED_TOUCH = true;

    /**
     * 1 means enhanced-touch zone on the right side of the visible video, -1 on the left side.
     */
    public static int ENHANCED_TOUCH_ON_RIGHT = 1;

    /**
     * Fraction [0, 1] dividing normal and enhanced touch zones across the visible video width.
     */
    public static float ENHANCED_TOUCH_ZONE_DIVIDER = 0.5f;

    /**
     * Gain factor (> 1.0 applies continuous non-saturating boost; 1.0 is direct 1:1).
     */
    public static float POINTER_VELOCITY_FACTOR = 1.0f;

    /**
     * Snapshot of StreamView and StreamZoomController geometry for pure coordinate transforms.
     */
    public static final class SurfaceGeometry {
        public final float streamWidth;
        public final float streamHeight;
        public final boolean viewIsStreamView;
        public final float streamLeft;
        public final float streamTop;
        public final float pivotX;
        public final float pivotY;
        public final float scaleX;
        public final float scaleY;
        public final float translationX;
        public final float translationY;
        public final float viewportWidth;
        public final float viewportHeight;

        public SurfaceGeometry(float streamWidth, float streamHeight) {
            this(streamWidth, streamHeight, true, 0f, 0f,
                    streamWidth * 0.5f, streamHeight * 0.5f,
                    1f, 1f, 0f, 0f, streamWidth, streamHeight);
        }

        public SurfaceGeometry(float streamWidth, float streamHeight, boolean viewIsStreamView,
                               float streamLeft, float streamTop, float pivotX, float pivotY,
                               float scaleX, float scaleY, float translationX, float translationY,
                               float viewportWidth, float viewportHeight) {
            this.streamWidth = streamWidth;
            this.streamHeight = streamHeight;
            this.viewIsStreamView = viewIsStreamView;
            this.streamLeft = streamLeft;
            this.streamTop = streamTop;
            this.pivotX = pivotX;
            this.pivotY = pivotY;
            this.scaleX = Math.max(0.01f, scaleX);
            this.scaleY = Math.max(0.01f, scaleY);
            this.translationX = translationX;
            this.translationY = translationY;
            this.viewportWidth = viewportWidth;
            this.viewportHeight = viewportHeight;
        }

        public void mapRawToStreamNormalized(float rawX, float rawY, float[] outXY) {
            if (streamWidth <= 0f || streamHeight <= 0f) {
                outXY[0] = 0f;
                outXY[1] = 0f;
                return;
            }
            float localX = rawX;
            float localY = rawY;
            if (!viewIsStreamView) {
                localX = (rawX - streamLeft - translationX - pivotX) / scaleX + pivotX;
                localY = (rawY - streamTop - translationY - pivotY) / scaleY + pivotY;
            }
            outXY[0] = clamp01(localX / streamWidth);
            outXY[1] = clamp01(localY / streamHeight);
        }

        public float rawDeltaToViewportPixels(float dxRaw, float dyRaw) {
            if (viewIsStreamView) {
                return (float) Math.hypot(dxRaw * scaleX, dyRaw * scaleY);
            }
            return (float) Math.hypot(dxRaw, dyRaw);
        }

        public void getVisibleNormalizedBounds(float[] outBounds4) {
            outBounds4[0] = 0f;
            outBounds4[1] = 0f;
            outBounds4[2] = 1f;
            outBounds4[3] = 1f;
            if (viewportWidth <= 0f || viewportHeight <= 0f || streamWidth <= 0f || streamHeight <= 0f) {
                return;
            }
            float left = (-streamLeft - translationX - pivotX) / scaleX + pivotX;
            float right = (viewportWidth - streamLeft - translationX - pivotX) / scaleX + pivotX;
            float top = (-streamTop - translationY - pivotY) / scaleY + pivotY;
            float bottom = (viewportHeight - streamTop - translationY - pivotY) / scaleY + pivotY;

            float minX = clamp01(left / streamWidth);
            float maxX = clamp01(right / streamWidth);
            float minY = clamp01(top / streamHeight);
            float maxY = clamp01(bottom / streamHeight);

            if (maxX > minX + 1e-4f) {
                outBounds4[0] = minX;
                outBounds4[2] = maxX;
            }
            if (maxY > minY + 1e-4f) {
                outBounds4[1] = minY;
                outBounds4[3] = maxY;
            }
        }
    }

    public static class Pointer {
        private final int pointerId;

        private float initialRawViewX;
        private float initialRawViewY;
        private float latestRawViewX;
        private float latestRawViewY;

        private float initialRawNormX;
        private float initialRawNormY;
        private float latestRawNormX;
        private float latestRawNormY;

        private float exitRawNormX;
        private float exitRawNormY;

        private float transmittedNormX;
        private float transmittedNormY;

        private final boolean inEnhancedZone;
        private boolean pointerLeftInitialZone;

        private final float[] tmpNorm = new float[2];
        private final float[] tmpVisBounds = new float[4];

        public Pointer(MotionEvent event, int pointerIndex, SurfaceGeometry geometry) {
            this(event.getPointerId(pointerIndex),
                    event.getX(pointerIndex),
                    event.getY(pointerIndex),
                    geometry);
        }

        public Pointer(int pointerId, float rawViewX, float rawViewY, SurfaceGeometry geometry) {
            this.pointerId = pointerId;
            this.initialRawViewX = rawViewX;
            this.initialRawViewY = rawViewY;
            this.latestRawViewX = rawViewX;
            this.latestRawViewY = rawViewY;

            geometry.mapRawToStreamNormalized(rawViewX, rawViewY, tmpNorm);
            this.initialRawNormX = tmpNorm[0];
            this.initialRawNormY = tmpNorm[1];
            this.latestRawNormX = tmpNorm[0];
            this.latestRawNormY = tmpNorm[1];
            this.exitRawNormX = tmpNorm[0];
            this.exitRawNormY = tmpNorm[1];
            this.transmittedNormX = tmpNorm[0];
            this.transmittedNormY = tmpNorm[1];

            geometry.getVisibleNormalizedBounds(tmpVisBounds);
            float visWidth = Math.max(1e-5f, tmpVisBounds[2] - tmpVisBounds[0]);
            float visFracX = clamp01((this.initialRawNormX - tmpVisBounds[0]) / visWidth);
            this.inEnhancedZone = (visFracX - ENHANCED_TOUCH_ZONE_DIVIDER) * ENHANCED_TOUCH_ON_RIGHT > 0f;
            this.pointerLeftInitialZone = (INTIAL_ZONE_PIXELS <= 0f);
        }

        public int getPointerId() {
            return pointerId;
        }

        public float getInitialRawNormX() {
            return initialRawNormX;
        }

        public float getInitialRawNormY() {
            return initialRawNormY;
        }

        public float getLatestRawNormX() {
            return latestRawNormX;
        }

        public float getLatestRawNormY() {
            return latestRawNormY;
        }

        public float getTransmittedNormX() {
            return transmittedNormX;
        }

        public float getTransmittedNormY() {
            return transmittedNormY;
        }

        public boolean isInEnhancedZone() {
            return inEnhancedZone;
        }

        public boolean hasLeftInitialZone() {
            return pointerLeftInitialZone;
        }

        public void updateCoords(float rawViewX, float rawViewY, SurfaceGeometry geometry) {
            this.latestRawViewX = rawViewX;
            this.latestRawViewY = rawViewY;

            geometry.mapRawToStreamNormalized(rawViewX, rawViewY, tmpNorm);
            this.latestRawNormX = tmpNorm[0];
            this.latestRawNormY = tmpNorm[1];

            if (!pointerLeftInitialZone) {
                float distPx = geometry.rawDeltaToViewportPixels(
                        rawViewX - initialRawViewX,
                        rawViewY - initialRawViewY);
                if (INTIAL_ZONE_PIXELS <= 0f || distPx > INTIAL_ZONE_PIXELS) {
                    pointerLeftInitialZone = true;
                    if (INTIAL_ZONE_PIXELS > 0f && distPx > 1e-6f) {
                        float frac = INTIAL_ZONE_PIXELS / distPx;
                        float exitViewX = initialRawViewX + (rawViewX - initialRawViewX) * frac;
                        float exitViewY = initialRawViewY + (rawViewY - initialRawViewY) * frac;
                        geometry.mapRawToStreamNormalized(exitViewX, exitViewY, tmpNorm);
                        exitRawNormX = tmpNorm[0];
                        exitRawNormY = tmpNorm[1];
                    } else {
                        exitRawNormX = initialRawNormX;
                        exitRawNormY = initialRawNormY;
                    }
                } else {
                    transmittedNormX = initialRawNormX;
                    transmittedNormY = initialRawNormY;
                    return;
                }
            }

            if (!ENABLE_ENHANCED_TOUCH || !inEnhancedZone || Math.abs(POINTER_VELOCITY_FACTOR - 1.0f) < 1e-4f) {
                // Direct 1:1 mapping for 100% gain or touches outside enhanced zone
                transmittedNormX = latestRawNormX;
                transmittedNormY = latestRawNormY;
                return;
            }

            if (POINTER_VELOCITY_FACTOR < 1.0f) {
                float gain = Math.max(0.05f, POINTER_VELOCITY_FACTOR);
                transmittedNormX = clamp01(initialRawNormX + (latestRawNormX - exitRawNormX) * gain);
                transmittedNormY = clamp01(initialRawNormY + (latestRawNormY - exitRawNormY) * gain);
                return;
            }

            // Continuous, monotonic boosted mapping from gesture origin inside visible video bounds:
            // f(t) = (g * t) / (1 + (g - 1) * t), with f(0)=0, f'(0)=g, f(1)=1.
            geometry.getVisibleNormalizedBounds(tmpVisBounds);
            float minX = tmpVisBounds[0];
            float minY = tmpVisBounds[1];
            float maxX = tmpVisBounds[2];
            float maxY = tmpVisBounds[3];

            float ox = clamp(exitRawNormX, minX, maxX);
            float oy = clamp(exitRawNormY, minY, maxY);
            float ax = clamp(initialRawNormX, minX, maxX);
            float ay = clamp(initialRawNormY, minY, maxY);
            float rx = clamp(latestRawNormX, minX, maxX);
            float ry = clamp(latestRawNormY, minY, maxY);

            float dx = rx - ox;
            float dy = ry - oy;
            float dist = (float) Math.hypot(dx, dy);
            if (dist <= 1e-6f) {
                transmittedNormX = ax;
                transmittedNormY = ay;
                return;
            }

            float ux = dx / dist;
            float uy = dy / dist;
            float rRaw = rayDistanceToBox(ox, oy, ux, uy, minX, minY, maxX, maxY);
            float rOut = rayDistanceToBox(ax, ay, ux, uy, minX, minY, maxX, maxY);
            if (rRaw <= 1e-6f || rOut <= 1e-6f) {
                transmittedNormX = rx;
                transmittedNormY = ry;
                return;
            }

            float t = clamp01(dist / rRaw);
            float gain = POINTER_VELOCITY_FACTOR;
            float f = (gain * t) / (1.0f + (gain - 1.0f) * t);
            transmittedNormX = clamp01(ax + ux * (f * rOut));
            transmittedNormY = clamp01(ay + uy * (f * rOut));
        }

        public void getTransmittedNormalizedXY(float[] outXY) {
            outXY[0] = transmittedNormX;
            outXY[1] = transmittedNormY;
        }
    }

    static float rayDistanceToBox(float ox, float oy, float ux, float uy,
                                float minX, float minY, float maxX, float maxY) {
        float tMax = Float.POSITIVE_INFINITY;
        if (ux > 1e-6f) {
            tMax = Math.min(tMax, (maxX - ox) / ux);
        } else if (ux < -1e-6f) {
            tMax = Math.min(tMax, (minX - ox) / ux);
        }
        if (uy > 1e-6f) {
            tMax = Math.min(tMax, (maxY - oy) / uy);
        } else if (uy < -1e-6f) {
            tMax = Math.min(tMax, (minY - oy) / uy);
        }
        if (!Float.isFinite(tMax) || tMax < 0f) {
            return 0f;
        }
        return tMax;
    }

    static float clamp01(float value) {
        if (!Float.isFinite(value)) {
            return 0f;
        }
        return Math.max(0f, Math.min(1f, value));
    }

    static float clamp(float value, float min, float max) {
        if (!Float.isFinite(value)) {
            return min;
        }
        return Math.max(min, Math.min(max, value));
    }
}

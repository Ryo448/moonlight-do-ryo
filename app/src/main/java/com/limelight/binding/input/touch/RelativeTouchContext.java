package com.limelight.binding.input.touch;

import android.os.Handler;
import android.os.Looper;
import android.view.View;

import com.limelight.nvstream.NvConnection;
import com.limelight.nvstream.input.MouseButtonPacket;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.ui.LocalCursorView;

public class RelativeTouchContext implements TouchContext {
    private int lastTouchX = 0;
    private int lastTouchY = 0;
    private int originalTouchX = 0;
    private int originalTouchY = 0;
    private int twoFingerStartX = 0;
    private int twoFingerStartY = 0;
    private long originalTouchTime = 0;
    private long lastMoveTime = 0;
    private long lastSingleTapUpTime = 0;
    private int lastSingleTapX = 0;
    private int lastSingleTapY = 0;
    private boolean cancelled;
    private boolean confirmedMove;
    private boolean confirmedDrag;
    private boolean confirmedScroll;
    private boolean movedDuringDrag;
    private boolean leftButtonUpPending;
    private double distanceMoved;
    private double twoFingerDistanceMoved;
    private double smoothedSpeedDpPerMs;
    private double accumX;
    private double accumY;
    private double scrollAccumY;
    private int pointerCount;
    private int maxPointerCountInGesture;

    private final NvConnection conn;
    private final int actionIndex;
    private final View targetView;
    private final PreferenceConfiguration prefConfig;
    private final LocalCursorView localCursorView;
    private final Handler handler;
    private final float density;
    private boolean localCursorEnabled;

    private final int tapMovementThreshold;
    private final int tapDistanceThreshold;
    private final int twoFingerTapMovementThreshold;
    private final int twoFingerTapDistanceThreshold;
    private final int doubleTapDragRadius;

    private final Runnable dragTimerRunnable = new Runnable() {
        @Override
        public void run() {
            // Do not engage drag if cancelled, already moving, scrolling, multi-finger, or not primary finger
            if (cancelled || confirmedMove || confirmedScroll || pointerCount > 1 || actionIndex != 0) {
                return;
            }

            // We haven't been cancelled before the timer expired so begin dragging
            confirmedDrag = true;
            movedDuringDrag = false;
            syncLocalCursorPositionToHost();
            conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
        }
    };

    // Indexed by MouseButtonPacket.BUTTON_XXX - 1
    private final Runnable[] buttonUpRunnables = new Runnable[] {
            new Runnable() {
                @Override
                public void run() {
                    leftButtonUpPending = false;
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                }
            },
            new Runnable() {
                @Override
                public void run() {
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_MIDDLE);
                }
            },
            new Runnable() {
                @Override
                public void run() {
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_RIGHT);
                }
            },
            new Runnable() {
                @Override
                public void run() {
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X1);
                }
            },
            new Runnable() {
                @Override
                public void run() {
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_X2);
                }
            }
    };

    private static final int TAP_TIME_THRESHOLD = 250;
    private static final int TWO_FINGER_TAP_TIME_THRESHOLD = 350;
    private static final int DOUBLE_TAP_DRAG_WINDOW_MS = 300;
    private static final int DRAG_TIME_THRESHOLD = 650;

    private static final int SCROLL_SPEED_FACTOR = 5;

    // Chrome Remote Desktop-style pointer acceleration curve in dp/ms:
    // slow finger = steady sub-pixel precision, fast flick = effortless full-desktop glide.
    private static final double MIN_GAIN = 0.85;
    private static final double MAX_GAIN = 3.20;
    private static final double ACCEL_KNEE_DP_PER_MS = 0.12;
    private static final double ACCEL_SLOPE = 1.25;
    private static final double ACCEL_EXPONENT = 1.15;
    private static final double MIN_DT_MS = 2.0;
    private static final double MAX_DT_MS = 50.0;
    private static final double DEFAULT_DT_MS = 8.0;

    public RelativeTouchContext(NvConnection conn, int actionIndex,
                                int referenceWidth, int referenceHeight,
                                View view, PreferenceConfiguration prefConfig)
    {
        this(conn, actionIndex, referenceWidth, referenceHeight, view, prefConfig, null);
    }

    public RelativeTouchContext(NvConnection conn, int actionIndex,
                                int referenceWidth, int referenceHeight,
                                View view, PreferenceConfiguration prefConfig,
                                LocalCursorView localCursorView)
    {
        this.conn = conn;
        this.actionIndex = actionIndex;
        this.targetView = view;
        this.prefConfig = prefConfig;
        this.localCursorView = localCursorView;
        this.handler = new Handler(Looper.getMainLooper());

        this.density = Math.max(0.75f, view.getResources().getDisplayMetrics().density);
        this.tapMovementThreshold = Math.max(20, Math.round(12 * density));
        this.tapDistanceThreshold = Math.max(25, Math.round(16 * density));
        this.twoFingerTapMovementThreshold = Math.max(30, Math.round(18 * density));
        this.twoFingerTapDistanceThreshold = Math.max(36, Math.round(22 * density));
        this.doubleTapDragRadius = Math.max(120, Math.round(72 * density));
    }

    public void setLocalCursorEnabled(boolean enabled)
    {
        this.localCursorEnabled = enabled && localCursorView != null;
    }

    public boolean isConfirmedScroll()
    {
        return confirmedScroll;
    }

    @Override
    public int getActionIndex()
    {
        return actionIndex;
    }

    private boolean isWithinBounds(int touchX, int touchY, int threshold)
    {
        int xDelta = Math.abs(touchX - originalTouchX);
        int yDelta = Math.abs(touchY - originalTouchY);
        return xDelta <= threshold && yDelta <= threshold;
    }

    private void scheduleButtonUp(byte buttonIndex, long delayMs)
    {
        Runnable runnable = buttonUpRunnables[buttonIndex - 1];
        handler.removeCallbacks(runnable);
        if (buttonIndex == MouseButtonPacket.BUTTON_LEFT) {
            leftButtonUpPending = true;
        }
        handler.postDelayed(runnable, delayMs);
    }

    private void flushPendingLeftButtonUp()
    {
        if (leftButtonUpPending) {
            Runnable runnable = buttonUpRunnables[MouseButtonPacket.BUTTON_LEFT - 1];
            handler.removeCallbacks(runnable);
            leftButtonUpPending = false;
            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
        }
    }

    private void syncLocalCursorPositionToHost()
    {
        if (!localCursorEnabled || localCursorView == null) {
            return;
        }
        int refW = prefConfig.width > 0 ? prefConfig.width : targetView.getWidth();
        int refH = prefConfig.height > 0 ? prefConfig.height : targetView.getHeight();
        if (refW <= 0 || refH <= 0) {
            return;
        }
        refW = Math.min(refW, Short.MAX_VALUE);
        refH = Math.min(refH, Short.MAX_VALUE);
        short hostX = (short) Math.max(0, Math.min(refW, Math.round(localCursorView.getNormalizedX() * refW)));
        short hostY = (short) Math.max(0, Math.min(refH, Math.round(localCursorView.getNormalizedY() * refH)));
        conn.sendMousePosition(hostX, hostY, (short) refW, (short) refH);
    }

    private double computeAccelerationGain(double rawDx, double rawDy, long eventTime)
    {
        double dtMs;
        if (lastMoveTime > 0 && eventTime > lastMoveTime) {
            dtMs = Math.max(MIN_DT_MS, Math.min(MAX_DT_MS, (double) (eventTime - lastMoveTime)));
        } else {
            dtMs = DEFAULT_DT_MS;
        }

        double dpDist = Math.hypot(rawDx, rawDy) / density;
        double instantSpeed = dpDist / dtMs;
        if (smoothedSpeedDpPerMs == 0.0) {
            smoothedSpeedDpPerMs = instantSpeed;
        } else {
            smoothedSpeedDpPerMs = 0.65 * instantSpeed + 0.35 * smoothedSpeedDpPerMs;
        }

        double excess = Math.max(0.0, smoothedSpeedDpPerMs - ACCEL_KNEE_DP_PER_MS);
        return Math.min(MAX_GAIN, MIN_GAIN + ACCEL_SLOPE * Math.pow(excess, ACCEL_EXPONENT));
    }

    private static short clampShort(int value)
    {
        if (value > Short.MAX_VALUE) {
            return Short.MAX_VALUE;
        }
        if (value < Short.MIN_VALUE) {
            return Short.MIN_VALUE;
        }
        return (short) value;
    }

    @Override
    public boolean touchDownEvent(int eventX, int eventY, long eventTime, boolean isNewFinger)
    {
        originalTouchX = lastTouchX = eventX;
        originalTouchY = lastTouchY = eventY;
        lastMoveTime = eventTime;
        smoothedSpeedDpPerMs = 0.0;
        accumX = 0.0;
        accumY = 0.0;
        scrollAccumY = 0.0;

        if (isNewFinger) {
            maxPointerCountInGesture = pointerCount;
            originalTouchTime = eventTime;
            cancelled = confirmedDrag = confirmedMove = confirmedScroll = movedDuringDrag = false;
            distanceMoved = 0;
            twoFingerStartX = eventX;
            twoFingerStartY = eventY;
            twoFingerDistanceMoved = 0.0;

            if (actionIndex == 0 && pointerCount == 1) {
                boolean isDoubleTapDrag = lastSingleTapUpTime > 0 &&
                        (eventTime - lastSingleTapUpTime) <= DOUBLE_TAP_DRAG_WINDOW_MS &&
                        Math.hypot(eventX - lastSingleTapX, eventY - lastSingleTapY) <= doubleTapDragRadius;
                lastSingleTapUpTime = 0;

                if (isDoubleTapDrag) {
                    // Complete any pending left click release before pressing down again so
                    // double-clicks preserve clean DOWN -> UP -> DOWN boundaries while drag starts immediately.
                    flushPendingLeftButtonUp();
                    cancelDragTimer();
                    confirmedDrag = true;
                    syncLocalCursorPositionToHost();
                    conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                } else {
                    startDragTimer();
                }
            }
        }

        return true;
    }

    @Override
    public void touchUpEvent(int eventX, int eventY, long eventTime)
    {
        if (cancelled) {
            return;
        }

        // Cancel the drag timer
        cancelDragTimer();

        // Since Game transitions secondary finger 1 to actionIndex 0 whenever finger 0 lifts
        // first, actionIndex 0 always sees the final finger lift (pointerCount == 1) regardless of
        // which finger was lifted first.
        if (actionIndex != 0) {
            return;
        }

        if (confirmedDrag) {
            long heldDuration = eventTime - originalTouchTime;
            confirmedDrag = false;
            if (!movedDuringDrag && heldDuration <= TAP_TIME_THRESHOLD) {
                // Treat quick double-tap without movement as a clean double-click and allow triple-click
                lastSingleTapUpTime = eventTime;
                lastSingleTapX = eventX;
                lastSingleTapY = eventY;
                if (heldDuration < 50) {
                    scheduleButtonUp(MouseButtonPacket.BUTTON_LEFT, 50);
                } else {
                    conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
                }
            } else {
                conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
            }
            return;
        }

        if (pointerCount != 1) {
            // Wait until the last finger of the gesture lifts
            return;
        }

        if (confirmedMove || confirmedScroll) {
            confirmedScroll = false;
            scrollAccumY = 0.0;
            return;
        }

        long timeDelta = eventTime - originalTouchTime;
        if (maxPointerCountInGesture == 2) {
            if (timeDelta <= TWO_FINGER_TAP_TIME_THRESHOLD &&
                    isWithinBounds(eventX, eventY, twoFingerTapMovementThreshold)) {
                syncLocalCursorPositionToHost();
                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_RIGHT);
                scheduleButtonUp(MouseButtonPacket.BUTTON_RIGHT, 100);
            }
        } else if (maxPointerCountInGesture == 1) {
            if (timeDelta <= TAP_TIME_THRESHOLD &&
                    isWithinBounds(eventX, eventY, tapMovementThreshold)) {
                flushPendingLeftButtonUp();
                syncLocalCursorPositionToHost();
                conn.sendMouseButtonDown(MouseButtonPacket.BUTTON_LEFT);
                scheduleButtonUp(MouseButtonPacket.BUTTON_LEFT, 100);
                lastSingleTapUpTime = eventTime;
                lastSingleTapX = eventX;
                lastSingleTapY = eventY;
            }
        }
    }

    private void startDragTimer() {
        cancelDragTimer();
        handler.postDelayed(dragTimerRunnable, DRAG_TIME_THRESHOLD);
    }

    private void cancelDragTimer() {
        handler.removeCallbacks(dragTimerRunnable);
    }

    private void checkForConfirmedMove(int eventX, int eventY) {
        // If we've already confirmed something, get out now
        if (confirmedMove || confirmedDrag) {
            return;
        }

        int moveBounds = maxPointerCountInGesture >= 2
                ? twoFingerTapMovementThreshold
                : tapMovementThreshold;
        int distThreshold = maxPointerCountInGesture >= 2
                ? twoFingerTapDistanceThreshold
                : tapDistanceThreshold;

        // If it leaves the tap bounds before the drag time expires, it's a move.
        if (!isWithinBounds(eventX, eventY, moveBounds)) {
            confirmedMove = true;
            cancelDragTimer();
            return;
        }

        // Check if we've exceeded the maximum distance moved
        distanceMoved += Math.hypot(eventX - lastTouchX, eventY - lastTouchY);
        if (distanceMoved >= distThreshold) {
            confirmedMove = true;
            cancelDragTimer();
        }
    }

    private void checkForConfirmedScroll(int eventX, int eventY) {
        // Enter scrolling mode if we've already left the tap zone with 2 fingers on screen
        // (and aren't already dragging). Keep scroll mode active until all fingers are lifted,
        // matching Chrome Remote Desktop behavior.
        if (!confirmedScroll && actionIndex == 0 && pointerCount == 2 && confirmedMove && !confirmedDrag) {
            boolean movedEnoughWithTwoFingers =
                    Math.abs(eventX - twoFingerStartX) > twoFingerTapMovementThreshold ||
                    Math.abs(eventY - twoFingerStartY) > twoFingerTapMovementThreshold ||
                    twoFingerDistanceMoved >= twoFingerTapDistanceThreshold;
            if (movedEnoughWithTwoFingers) {
                confirmedScroll = true;
            }
        }
    }

    @Override
    public boolean touchMoveEvent(int eventX, int eventY, long eventTime)
    {
        if (cancelled) {
            return true;
        }

        if (eventX != lastTouchX || eventY != lastTouchY)
        {
            checkForConfirmedMove(eventX, eventY);
            if (actionIndex == 0 && pointerCount == 2 && !confirmedScroll) {
                twoFingerDistanceMoved += Math.hypot(eventX - lastTouchX, eventY - lastTouchY);
            }
            checkForConfirmedScroll(eventX, eventY);

            // We only send moves and drags for the primary touch point
            if (actionIndex == 0) {
                int rawDx = eventX - lastTouchX;
                int rawDy = eventY - lastTouchY;

                if (confirmedScroll) {
                    int viewH = targetView.getHeight();
                    double scrollScale = (viewH > 0 ? (720.0 / viewH) : 1.0) * SCROLL_SPEED_FACTOR;
                    scrollAccumY += rawDy * scrollScale;
                    int scrollAmount = (int) Math.round(scrollAccumY);
                    scrollAccumY -= scrollAmount;
                    if (scrollAmount != 0) {
                        conn.sendMouseHighResScroll(clampShort(scrollAmount));
                    }
                } else if (pointerCount >= 2) {
                    // Two fingers down, still within tap threshold: do not move cursor before scroll confirms
                } else if (maxPointerCountInGesture == 2 && !confirmedMove) {
                    // Prevent micro cursor drift while lifting two fingers sequentially
                    lastTouchX = eventX;
                    lastTouchY = eventY;
                    lastMoveTime = eventTime;
                    return true;
                } else {
                    double gain = computeAccelerationGain(rawDx, rawDy, eventTime);

                    if (localCursorEnabled && localCursorView != null) {
                        double viewW = targetView.getWidth() * Math.max(0.01f, targetView.getScaleX());
                        double viewH = targetView.getHeight() * Math.max(0.01f, targetView.getScaleY());
                        if (viewW > 0.0 && viewH > 0.0) {
                            double normDx = (rawDx * gain) / viewW;
                            double normDy = (rawDy * gain) / viewH;
                            localCursorView.moveNormalizedBy(normDx, normDy);
                            if (confirmedDrag) {
                                movedDuringDrag = true;
                            }
                            syncLocalCursorPositionToHost();
                        }
                    } else if (prefConfig.absoluteMouseMode) {
                        // Scale directly in view pixels without double-scaling
                        float scaleX = Math.max(0.01f, targetView.getScaleX());
                        float scaleY = Math.max(0.01f, targetView.getScaleY());
                        accumX += (rawDx * gain) / scaleX;
                        accumY += (rawDy * gain) / scaleY;
                        int sendDx = (int) Math.round(accumX);
                        int sendDy = (int) Math.round(accumY);
                        accumX -= sendDx;
                        accumY -= sendDy;

                        if (sendDx != 0 || sendDy != 0) {
                            if (confirmedDrag) {
                                movedDuringDrag = true;
                            }
                            short refW = (short) Math.max(1, Math.min(Short.MAX_VALUE, targetView.getWidth()));
                            short refH = (short) Math.max(1, Math.min(Short.MAX_VALUE, targetView.getHeight()));
                            conn.sendMouseMoveAsMousePosition(
                                    clampShort(sendDx),
                                    clampShort(sendDy),
                                    refW,
                                    refH);
                            if (localCursorView != null) {
                                localCursorView.moveNormalizedBy((double) sendDx / refW, (double) sendDy / refH);
                            }
                        }
                    } else {
                        double viewW = Math.max(1.0, targetView.getWidth());
                        double viewH = Math.max(1.0, targetView.getHeight());
                        double hostW = prefConfig.width > 0 ? prefConfig.width : viewW;
                        double hostH = prefConfig.height > 0 ? prefConfig.height : viewH;
                        float scaleX = Math.max(0.01f, targetView.getScaleX());
                        float scaleY = Math.max(0.01f, targetView.getScaleY());
                        accumX += (rawDx * (hostW / viewW) * gain) / scaleX;
                        accumY += (rawDy * (hostH / viewH) * gain) / scaleY;
                        int sendDx = (int) Math.round(accumX);
                        int sendDy = (int) Math.round(accumY);
                        accumX -= sendDx;
                        accumY -= sendDy;

                        if (sendDx != 0 || sendDy != 0) {
                            if (confirmedDrag) {
                                movedDuringDrag = true;
                            }
                            conn.sendMouseMove(clampShort(sendDx), clampShort(sendDy));
                            if (localCursorView != null) {
                                localCursorView.moveNormalizedBy(sendDx / hostW, sendDy / hostH);
                            }
                        }
                    }
                }
            }

            lastTouchX = eventX;
            lastTouchY = eventY;
            lastMoveTime = eventTime;
        }

        return true;
    }

    @Override
    public void cancelTouch() {
        cancelled = true;
        confirmedScroll = false;
        lastSingleTapUpTime = 0;
        smoothedSpeedDpPerMs = 0.0;
        accumX = 0.0;
        accumY = 0.0;
        scrollAccumY = 0.0;

        // Cancel the drag timer
        cancelDragTimer();

        // If it was a confirmed drag, raise the left button now
        if (confirmedDrag) {
            confirmedDrag = false;
            conn.sendMouseButtonUp(MouseButtonPacket.BUTTON_LEFT);
        }
    }

    @Override
    public boolean isCancelled() {
        return cancelled;
    }

    @Override
    public void setPointerCount(int pointerCount) {
        int previousPointerCount = this.pointerCount;
        this.pointerCount = pointerCount;

        if (pointerCount > maxPointerCountInGesture) {
            maxPointerCountInGesture = pointerCount;
        }
        if (previousPointerCount < 2 && pointerCount == 2 && !confirmedScroll) {
            twoFingerStartX = lastTouchX;
            twoFingerStartY = lastTouchY;
            twoFingerDistanceMoved = 0.0;
        }
        if (pointerCount == 0) {
            confirmedScroll = false;
            scrollAccumY = 0.0;
        } else if (pointerCount > 1) {
            cancelDragTimer();
            lastSingleTapUpTime = 0;
        }
    }
}

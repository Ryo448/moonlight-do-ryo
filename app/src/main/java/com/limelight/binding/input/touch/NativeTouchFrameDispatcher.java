package com.limelight.binding.input.touch;

import android.os.Build;
import android.view.InputDevice;
import android.view.MotionEvent;

import com.limelight.nvstream.jni.MoonBridge;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Captures chronological MotionEvent history and dispatches atomic multi-touch
 * frames (or legacy per-pointer packets when the host does not advertise
 * {@link MoonBridge#LI_FF_VELVET_MULTI_TOUCH}).
 */
public class NativeTouchFrameDispatcher {
    public static final int MAX_CONTACTS = MoonBridge.LI_TOUCH_FRAME_MAX_CONTACTS;

    // Matches MotionEvent constants so dispatchSample() stays testable on JVM without Android framework stubs.
    public static final int ACTION_DOWN = 0;
    public static final int ACTION_UP = 1;
    public static final int ACTION_MOVE = 2;
    public static final int ACTION_CANCEL = 3;
    public static final int ACTION_POINTER_DOWN = 5;
    public static final int ACTION_POINTER_UP = 6;
    public static final int FLAG_CANCELED = 0x20;

    public interface TouchSink {
        boolean isMultiTouchFrameSupported();

        int sendTouchFrame(byte frameKind, int generation, int timestampUs, int contactCount,
                           int[] pointerIds, byte[] states, short[] rotations,
                           float[] xs, float[] ys, float[] pressures,
                           float[] areaMajors, float[] areaMinors);

        int sendLegacyTouchEvent(byte eventType, int pointerId, float x, float y,
                                 float pressureOrDistance, float contactAreaMajor,
                                 float contactAreaMinor, short rotation);
    }

    private final TouchSink sink;
    private final Map<Integer, NativeTouchContext.Pointer> activePointers = new LinkedHashMap<>();

    private int generation = 1;
    private boolean hasSessionBaseTime = false;
    private long sessionBaseTimeMs = 0L;
    private long lastTimestampUs = 0L;

    // Pre-allocated scratch buffers for Android MotionEvent extraction and frame emission
    private final int[] inPointerIds = new int[MAX_CONTACTS];
    private final float[] inRawXs = new float[MAX_CONTACTS];
    private final float[] inRawYs = new float[MAX_CONTACTS];
    private final float[] inPressures = new float[MAX_CONTACTS];
    private final float[] inAreaMajors = new float[MAX_CONTACTS];
    private final float[] inAreaMinors = new float[MAX_CONTACTS];
    private final short[] inRotations = new short[MAX_CONTACTS];

    private final int[] outPointerIds = new int[MAX_CONTACTS];
    private final byte[] outStates = new byte[MAX_CONTACTS];
    private final short[] outRotations = new short[MAX_CONTACTS];
    private final float[] outXs = new float[MAX_CONTACTS];
    private final float[] outYs = new float[MAX_CONTACTS];
    private final float[] outPressures = new float[MAX_CONTACTS];
    private final float[] outAreaMajors = new float[MAX_CONTACTS];
    private final float[] outAreaMinors = new float[MAX_CONTACTS];
    private final float[] tmpXY = new float[2];
    private final float[] tmpArea = new float[2];

    public NativeTouchFrameDispatcher(TouchSink sink) {
        this.sink = sink;
    }

    public int getGeneration() {
        return generation;
    }

    public int getActivePointerCount() {
        return activePointers.size();
    }

    public boolean hasActivePointers() {
        return !activePointers.isEmpty();
    }

    public void resetLocalState() {
        activePointers.clear();
        nextGeneration();
        hasSessionBaseTime = false;
        sessionBaseTimeMs = 0L;
        lastTimestampUs = 0L;
    }

    public boolean cancelAll(long eventTimeMs) {
        boolean hadActive = !activePointers.isEmpty();
        activePointers.clear();
        if (!hadActive) {
            return true;
        }
        nextGeneration();
        int tsUs = computeMonotonicTimestampUs(eventTimeMs);
        if (sink.isMultiTouchFrameSupported()) {
            return sink.sendTouchFrame(
                    MoonBridge.LI_TOUCH_FRAME_KIND_CANCEL_ALL,
                    generation,
                    tsUs,
                    0,
                    outPointerIds, outStates, outRotations,
                    outXs, outYs, outPressures, outAreaMajors, outAreaMinors) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        return sink.sendLegacyTouchEvent(
                MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                0f, 0f, 0f, 0f, 0f,
                MoonBridge.LI_ROT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    public boolean dispatchMotionEvent(MotionEvent event, NativeTouchContext.SurfaceGeometry geometry) {
        int actionMasked = event.getActionMasked();
        int pointerCount = Math.min(event.getPointerCount(), MAX_CONTACTS);
        boolean hasOrientation = event.getDevice() != null &&
                event.getDevice().getMotionRange(MotionEvent.AXIS_ORIENTATION, event.getSource()) != null;

        if (actionMasked == MotionEvent.ACTION_MOVE) {
            int historySize = event.getHistorySize();
            for (int h = 0; h < historySize; h++) {
                for (int i = 0; i < pointerCount; i++) {
                    inPointerIds[i] = event.getPointerId(i);
                    inRawXs[i] = event.getHistoricalX(i, h);
                    inRawYs[i] = event.getHistoricalY(i, h);
                    inPressures[i] = event.getHistoricalPressure(i, h);
                    float major = event.getHistoricalTouchMajor(i, h);
                    float minor = event.getHistoricalTouchMinor(i, h);
                    float orientRad = hasOrientation ? event.getHistoricalOrientation(i, h) : (float) (Math.PI / 4);
                    short rotDeg = hasOrientation ? normalizeDegrees(Math.toDegrees(orientRad)) : MoonBridge.LI_ROT_UNKNOWN;
                    inRotations[i] = rotDeg;
                    normalizeContactArea(major, minor, orientRad, geometry, tmpArea);
                    inAreaMajors[i] = tmpArea[0];
                    inAreaMinors[i] = tmpArea[1];
                }
                dispatchSample(ACTION_MOVE, 0, 0, event.getHistoricalEventTime(h), pointerCount,
                        inPointerIds, inRawXs, inRawYs, inPressures, inAreaMajors, inAreaMinors, inRotations, geometry);
            }

            for (int i = 0; i < pointerCount; i++) {
                extractCurrentPointer(event, i, hasOrientation, geometry);
            }
            return dispatchSample(ACTION_MOVE, 0, 0, event.getEventTime(), pointerCount,
                    inPointerIds, inRawXs, inRawYs, inPressures, inAreaMajors, inAreaMinors, inRotations, geometry);
        }

        if (actionMasked == MotionEvent.ACTION_CANCEL) {
            return dispatchSample(ACTION_CANCEL, 0, 0, event.getEventTime(), 0,
                    inPointerIds, inRawXs, inRawYs, inPressures, inAreaMajors, inAreaMinors, inRotations, geometry);
        }

        if (actionMasked == MotionEvent.ACTION_DOWN ||
                actionMasked == MotionEvent.ACTION_POINTER_DOWN ||
                actionMasked == MotionEvent.ACTION_UP ||
                actionMasked == MotionEvent.ACTION_POINTER_UP) {
            for (int i = 0; i < pointerCount; i++) {
                extractCurrentPointer(event, i, hasOrientation, geometry);
            }
            int flags = 0;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    (event.getFlags() & MotionEvent.FLAG_CANCELED) != 0) {
                flags |= FLAG_CANCELED;
            } else if ((event.getFlags() & FLAG_CANCELED) != 0) {
                flags |= FLAG_CANCELED;
            }
            return dispatchSample(actionMasked, event.getActionIndex(), flags, event.getEventTime(), pointerCount,
                    inPointerIds, inRawXs, inRawYs, inPressures, inAreaMajors, inAreaMinors, inRotations, geometry);
        }

        // Hover / button-only edge events (rare for finger touch) pass through legacy handler cleanly.
        byte legacyType = mapOtherActionToLegacyType(actionMasked);
        if (legacyType < 0 || pointerCount <= 0) {
            return false;
        }
        int actionIndex = Math.min(event.getActionIndex(), pointerCount - 1);
        extractCurrentPointer(event, actionIndex, hasOrientation, geometry);
        geometry.mapRawToStreamNormalized(inRawXs[actionIndex], inRawYs[actionIndex], tmpXY);
        return sink.sendLegacyTouchEvent(
                legacyType,
                inPointerIds[actionIndex],
                tmpXY[0], tmpXY[1],
                inPressures[actionIndex],
                inAreaMajors[actionIndex], inAreaMinors[actionIndex],
                inRotations[actionIndex]) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    public boolean dispatchMoveWithHistory(int historyCount, long[] histTimesMs,
                                           int pointerCount, int[] pointerIds,
                                           float[][] histXs, float[][] histYs,
                                           long currentTimeMs, float[] currentXs, float[] currentYs,
                                           float[] pressures, float[] areaMajors, float[] areaMinors,
                                           short[] rotations, NativeTouchContext.SurfaceGeometry geometry) {
        for (int h = 0; h < historyCount; h++) {
            dispatchSample(ACTION_MOVE, 0, 0, histTimesMs[h], pointerCount,
                    pointerIds, histXs[h], histYs[h],
                    pressures, areaMajors, areaMinors, rotations, geometry);
        }
        return dispatchSample(ACTION_MOVE, 0, 0, currentTimeMs, pointerCount,
                pointerIds, currentXs, currentYs,
                pressures, areaMajors, areaMinors, rotations, geometry);
    }

    /**
     * Pure-Java entry point usable directly in JVM unit tests without Android MotionEvent construction.
     */
    public boolean dispatchSample(int actionMasked, int actionIndex, int eventFlags, long eventTimeMs,
                                  int pointerCount, int[] pointerIds, float[] rawXs, float[] rawYs,
                                  float[] pressures, float[] areaMajors, float[] areaMinors,
                                  short[] rotations, NativeTouchContext.SurfaceGeometry geometry) {
        int clampedCount = Math.max(0, Math.min(pointerCount, MAX_CONTACTS));
        int tsUs = computeMonotonicTimestampUs(eventTimeMs);

        if (actionMasked == ACTION_CANCEL) {
            activePointers.clear();
            nextGeneration();
            return emitCancelAll(tsUs);
        }

        if (actionMasked == ACTION_MOVE) {
            if (clampedCount == 0 || activePointers.isEmpty()) {
                return false;
            }
            int outCount = 0;
            for (int i = 0; i < clampedCount; i++) {
                int id = pointerIds[i];
                NativeTouchContext.Pointer pointer = activePointers.get(id);
                if (pointer == null) {
                    continue;
                }
                pointer.updateCoords(rawXs[i], rawYs[i], geometry);
                pointer.getTransmittedNormalizedXY(tmpXY);
                writeOutputContact(outCount, id, MoonBridge.LI_TOUCH_CONTACT_STATE_MOVE,
                        rotations[i], tmpXY[0], tmpXY[1], pressures[i], areaMajors[i], areaMinors[i]);
                outCount++;
            }
            if (outCount == 0) {
                return false;
            }
            return emitFrame(MoonBridge.LI_TOUCH_FRAME_KIND_MOVE, tsUs, outCount);
        }

        if (actionMasked == ACTION_DOWN || actionMasked == ACTION_POINTER_DOWN) {
            if (clampedCount == 0) {
                return false;
            }
            if (actionMasked == ACTION_DOWN) {
                activePointers.clear();
            }
            nextGeneration();

            int downPointerId = (actionIndex >= 0 && actionIndex < clampedCount) ? pointerIds[actionIndex] : -1;
            int outCount = 0;
            for (int i = 0; i < clampedCount; i++) {
                int id = pointerIds[i];
                NativeTouchContext.Pointer pointer = activePointers.get(id);
                byte state;
                if (pointer == null || id == downPointerId) {
                    pointer = new NativeTouchContext.Pointer(id, rawXs[i], rawYs[i], geometry);
                    activePointers.put(id, pointer);
                    state = MoonBridge.LI_TOUCH_CONTACT_STATE_DOWN;
                } else {
                    pointer.updateCoords(rawXs[i], rawYs[i], geometry);
                    state = MoonBridge.LI_TOUCH_CONTACT_STATE_MOVE;
                }
                pointer.getTransmittedNormalizedXY(tmpXY);
                writeOutputContact(outCount, id, state,
                        rotations[i], tmpXY[0], tmpXY[1], pressures[i], areaMajors[i], areaMinors[i]);
                outCount++;
            }
            return emitFrame(MoonBridge.LI_TOUCH_FRAME_KIND_TRANSITION, tsUs, outCount);
        }

        if (actionMasked == ACTION_UP || actionMasked == ACTION_POINTER_UP) {
            if (clampedCount == 0) {
                activePointers.clear();
                nextGeneration();
                return false;
            }
            nextGeneration();

            int safeIndex = Math.max(0, Math.min(actionIndex, clampedCount - 1));
            int upPointerId = pointerIds[safeIndex];
            boolean isCanceled = (eventFlags & FLAG_CANCELED) != 0;

            int outCount = 0;
            for (int i = 0; i < clampedCount; i++) {
                int id = pointerIds[i];
                NativeTouchContext.Pointer pointer = activePointers.get(id);
                if (pointer != null) {
                    pointer.updateCoords(rawXs[i], rawYs[i], geometry);
                    pointer.getTransmittedNormalizedXY(tmpXY);
                } else if (id == upPointerId) {
                    NativeTouchContext.Pointer temp = new NativeTouchContext.Pointer(id, rawXs[i], rawYs[i], geometry);
                    temp.getTransmittedNormalizedXY(tmpXY);
                } else {
                    continue;
                }

                byte state = (id == upPointerId)
                        ? (isCanceled ? MoonBridge.LI_TOUCH_CONTACT_STATE_CANCEL : MoonBridge.LI_TOUCH_CONTACT_STATE_UP)
                        : MoonBridge.LI_TOUCH_CONTACT_STATE_MOVE;
                writeOutputContact(outCount, id, state,
                        rotations[i], tmpXY[0], tmpXY[1], pressures[i], areaMajors[i], areaMinors[i]);
                outCount++;
            }

            boolean sent = outCount > 0 && emitFrame(MoonBridge.LI_TOUCH_FRAME_KIND_TRANSITION, tsUs, outCount);
            if (actionMasked == ACTION_UP) {
                activePointers.clear();
            } else {
                activePointers.remove(upPointerId);
            }
            return sent;
        }

        return false;
    }

    private void extractCurrentPointer(MotionEvent event, int pointerIndex, boolean hasOrientation,
                                       NativeTouchContext.SurfaceGeometry geometry) {
        inPointerIds[pointerIndex] = event.getPointerId(pointerIndex);
        inRawXs[pointerIndex] = event.getX(pointerIndex);
        inRawYs[pointerIndex] = event.getY(pointerIndex);

        int actionMasked = event.getActionMasked();
        if (actionMasked == MotionEvent.ACTION_HOVER_ENTER ||
                actionMasked == MotionEvent.ACTION_HOVER_MOVE ||
                actionMasked == MotionEvent.ACTION_HOVER_EXIT) {
            InputDevice dev = event.getDevice();
            float dist = 0f;
            if (dev != null) {
                InputDevice.MotionRange range = dev.getMotionRange(MotionEvent.AXIS_DISTANCE, event.getSource());
                if (range != null && range.getRange() > 0f) {
                    dist = (event.getAxisValue(MotionEvent.AXIS_DISTANCE, pointerIndex) - range.getMin()) / range.getRange();
                }
            }
            inPressures[pointerIndex] = NativeTouchContext.clamp01(dist);
            float major = event.getToolMajor(pointerIndex);
            float minor = event.getToolMinor(pointerIndex);
            float orientRad = hasOrientation ? event.getOrientation(pointerIndex) : (float) (Math.PI / 4);
            inRotations[pointerIndex] = hasOrientation ? normalizeDegrees(Math.toDegrees(orientRad)) : MoonBridge.LI_ROT_UNKNOWN;
            normalizeContactArea(major, minor, orientRad, geometry, tmpArea);
            inAreaMajors[pointerIndex] = tmpArea[0];
            inAreaMinors[pointerIndex] = tmpArea[1];
        } else {
            inPressures[pointerIndex] = NativeTouchContext.clamp01(event.getPressure(pointerIndex));
            float major = event.getTouchMajor(pointerIndex);
            float minor = event.getTouchMinor(pointerIndex);
            float orientRad = hasOrientation ? event.getOrientation(pointerIndex) : (float) (Math.PI / 4);
            inRotations[pointerIndex] = hasOrientation ? normalizeDegrees(Math.toDegrees(orientRad)) : MoonBridge.LI_ROT_UNKNOWN;
            normalizeContactArea(major, minor, orientRad, geometry, tmpArea);
            inAreaMajors[pointerIndex] = tmpArea[0];
            inAreaMinors[pointerIndex] = tmpArea[1];
        }
    }

    private void writeOutputContact(int index, int pointerId, byte baseState, short rotation,
                                    float x, float y, float pressure, float areaMajor, float areaMinor) {
        byte flags = baseState;
        float clampedPressure = NativeTouchContext.clamp01(pressure);
        float clampedMajor = NativeTouchContext.clamp01(areaMajor);
        float clampedMinor = NativeTouchContext.clamp01(areaMinor);
        if (clampedPressure > 0f) {
            flags |= MoonBridge.LI_TOUCH_CONTACT_FLAG_HAS_PRESSURE;
        }
        if (clampedMajor > 0f || clampedMinor > 0f) {
            flags |= MoonBridge.LI_TOUCH_CONTACT_FLAG_HAS_AREA;
        }
        outPointerIds[index] = pointerId;
        outStates[index] = flags;
        outRotations[index] = normalizeWireRotation(rotation);
        outXs[index] = NativeTouchContext.clamp01(x);
        outYs[index] = NativeTouchContext.clamp01(y);
        outPressures[index] = clampedPressure;
        outAreaMajors[index] = clampedMajor;
        outAreaMinors[index] = clampedMinor;
    }

    private boolean emitFrame(byte frameKind, int tsUs, int count) {
        if (sink.isMultiTouchFrameSupported()) {
            return sink.sendTouchFrame(
                    frameKind, generation, tsUs, count,
                    outPointerIds, outStates, outRotations,
                    outXs, outYs, outPressures, outAreaMajors, outAreaMinors) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        for (int i = 0; i < count; i++) {
            byte legacyEvent = stateBitToLegacyEvent((byte) (outStates[i] & 0x3F));
            if (sink.sendLegacyTouchEvent(
                    legacyEvent, outPointerIds[i], outXs[i], outYs[i],
                    outPressures[i], outAreaMajors[i], outAreaMinors[i], outRotations[i]) == MoonBridge.LI_ERR_UNSUPPORTED) {
                return false;
            }
        }
        return true;
    }

    private boolean emitCancelAll(int tsUs) {
        if (sink.isMultiTouchFrameSupported()) {
            return sink.sendTouchFrame(
                    MoonBridge.LI_TOUCH_FRAME_KIND_CANCEL_ALL, generation, tsUs, 0,
                    outPointerIds, outStates, outRotations,
                    outXs, outYs, outPressures, outAreaMajors, outAreaMinors) != MoonBridge.LI_ERR_UNSUPPORTED;
        }
        return sink.sendLegacyTouchEvent(
                MoonBridge.LI_TOUCH_EVENT_CANCEL_ALL, 0,
                0f, 0f, 0f, 0f, 0f,
                MoonBridge.LI_ROT_UNKNOWN) != MoonBridge.LI_ERR_UNSUPPORTED;
    }

    private void nextGeneration() {
        generation++;
        if (generation == 0) {
            generation = 1;
        }
    }

    private int computeMonotonicTimestampUs(long eventTimeMs) {
        if (!hasSessionBaseTime) {
            hasSessionBaseTime = true;
            sessionBaseTimeMs = eventTimeMs;
            lastTimestampUs = 0L;
            return 0;
        }
        long us = Math.max(0L, (eventTimeMs - sessionBaseTimeMs) * 1000L);
        if (us <= lastTimestampUs) {
            us = lastTimestampUs + 1L;
        }
        lastTimestampUs = us;
        return (int) (us & 0xFFFFFFFFL);
    }

    private static byte stateBitToLegacyEvent(byte stateBit) {
        switch (stateBit) {
            case MoonBridge.LI_TOUCH_CONTACT_STATE_DOWN:
                return MoonBridge.LI_TOUCH_EVENT_DOWN;
            case MoonBridge.LI_TOUCH_CONTACT_STATE_UP:
                return MoonBridge.LI_TOUCH_EVENT_UP;
            case MoonBridge.LI_TOUCH_CONTACT_STATE_CANCEL:
                return MoonBridge.LI_TOUCH_EVENT_CANCEL;
            case MoonBridge.LI_TOUCH_CONTACT_STATE_HOVER:
                return MoonBridge.LI_TOUCH_EVENT_HOVER;
            case MoonBridge.LI_TOUCH_CONTACT_STATE_HOVER_LEAVE:
                return MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE;
            case MoonBridge.LI_TOUCH_CONTACT_STATE_MOVE:
            default:
                return MoonBridge.LI_TOUCH_EVENT_MOVE;
        }
    }

    private static byte mapOtherActionToLegacyType(int actionMasked) {
        switch (actionMasked) {
            case MotionEvent.ACTION_HOVER_ENTER:
            case MotionEvent.ACTION_HOVER_MOVE:
                return MoonBridge.LI_TOUCH_EVENT_HOVER;
            case MotionEvent.ACTION_HOVER_EXIT:
                return MoonBridge.LI_TOUCH_EVENT_HOVER_LEAVE;
            case MotionEvent.ACTION_BUTTON_PRESS:
            case MotionEvent.ACTION_BUTTON_RELEASE:
                return MoonBridge.LI_TOUCH_EVENT_BUTTON_ONLY;
            default:
                return -1;
        }
    }

    private static short normalizeDegrees(double deg) {
        int rounded = (int) Math.round(deg) % 360;
        if (rounded < 0) {
            rounded += 360;
        }
        return (short) rounded;
    }

    private static short normalizeWireRotation(short rotation) {
        if (rotation == MoonBridge.LI_ROT_UNKNOWN) {
            return MoonBridge.LI_ROT_UNKNOWN;
        }
        int r = rotation & 0xFFFF;
        if (r == 0xFFFF) {
            return MoonBridge.LI_ROT_UNKNOWN;
        }
        return (short) (r % 360);
    }

    static void normalizeContactArea(float major, float minor, float orientationRad,
                                     NativeTouchContext.SurfaceGeometry geometry, float[] out2) {
        if (geometry.streamWidth <= 0f || geometry.streamHeight <= 0f || (major <= 0f && minor <= 0f)) {
            out2[0] = 0f;
            out2[1] = 0f;
            return;
        }
        float denomX = geometry.viewIsStreamView
                ? geometry.streamWidth
                : (geometry.streamWidth * geometry.scaleX);
        float denomY = geometry.viewIsStreamView
                ? geometry.streamHeight
                : (geometry.streamHeight * geometry.scaleY);
        denomX = Math.max(1f, denomX);
        denomY = Math.max(1f, denomY);

        double majX = Math.min(Math.abs(major * Math.cos(orientationRad)), denomX) / denomX;
        double majY = Math.min(Math.abs(major * Math.sin(orientationRad)), denomY) / denomY;
        double minX = Math.min(Math.abs(minor * Math.cos(orientationRad + Math.PI * 0.5)), denomX) / denomX;
        double minY = Math.min(Math.abs(minor * Math.sin(orientationRad + Math.PI * 0.5)), denomY) / denomY;

        out2[0] = NativeTouchContext.clamp01((float) Math.hypot(majX, majY));
        out2[1] = NativeTouchContext.clamp01((float) Math.hypot(minX, minY));
    }
}

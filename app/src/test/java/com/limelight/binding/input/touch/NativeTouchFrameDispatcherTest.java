package com.limelight.binding.input.touch;

import com.limelight.nvstream.jni.MoonBridge;

import org.junit.Before;
import org.junit.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeTouchFrameDispatcherTest {
    private static final class RecordedFrame {
        final byte kind;
        final int generation;
        final int timestampUs;
        final int[] ids;
        final byte[] states;
        final float[] xs;
        final float[] ys;

        RecordedFrame(byte kind, int generation, int timestampUs, int count,
                      int[] ids, byte[] states, float[] xs, float[] ys) {
            this.kind = kind;
            this.generation = generation;
            this.timestampUs = timestampUs;
            this.ids = new int[count];
            this.states = new byte[count];
            this.xs = new float[count];
            this.ys = new float[count];
            System.arraycopy(ids, 0, this.ids, 0, count);
            System.arraycopy(states, 0, this.states, 0, count);
            System.arraycopy(xs, 0, this.xs, 0, count);
            System.arraycopy(ys, 0, this.ys, 0, count);
        }
    }

    private static final class RecordedLegacy {
        final byte eventType;
        final int pointerId;
        final float x;
        final float y;

        RecordedLegacy(byte eventType, int pointerId, float x, float y) {
            this.eventType = eventType;
            this.pointerId = pointerId;
            this.x = x;
            this.y = y;
        }
    }

    private static final class FakeSink implements NativeTouchFrameDispatcher.TouchSink {
        boolean supported = true;
        final List<RecordedFrame> frames = new ArrayList<>();
        final List<RecordedLegacy> legacyEvents = new ArrayList<>();

        @Override
        public boolean isMultiTouchFrameSupported() {
            return supported;
        }

        @Override
        public int sendTouchFrame(byte frameKind, int generation, int timestampUs, int contactCount,
                                  int[] pointerIds, byte[] states, short[] rotations,
                                  float[] xs, float[] ys, float[] pressures,
                                  float[] areaMajors, float[] areaMinors) {
            frames.add(new RecordedFrame(frameKind, generation, timestampUs, contactCount, pointerIds, states, xs, ys));
            return 0;
        }

        @Override
        public int sendLegacyTouchEvent(byte eventType, int pointerId, float x, float y,
                                        float pressureOrDistance, float contactAreaMajor,
                                        float contactAreaMinor, short rotation) {
            legacyEvents.add(new RecordedLegacy(eventType, pointerId, x, y));
            return 0;
        }
    }

    private NativeTouchContext.SurfaceGeometry geometry;
    private FakeSink sink;
    private NativeTouchFrameDispatcher dispatcher;

    @Before
    public void setUp() {
        NativeTouchContext.INTIAL_ZONE_PIXELS = 0f;
        NativeTouchContext.ENABLE_ENHANCED_TOUCH = false;
        geometry = new NativeTouchContext.SurfaceGeometry(1000f, 500f);
        sink = new FakeSink();
        dispatcher = new NativeTouchFrameDispatcher(sink);
    }

    @Test
    public void twoFingersDownMoveAndFinalUpPositionInAtomicFrames() {
        // Finger 1 (id=10) down on left walk pad
        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_DOWN, 0, 0, 1000L,
                1, new int[]{10}, new float[]{150f}, new float[]{400f},
                new float[]{0.8f}, new float[]{0.02f}, new float[]{0.02f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));

        // Finger 2 (id=20) pointer-down on camera while finger 1 moves slightly -> single atomic TRANSITION frame
        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_POINTER_DOWN, 1, 0, 1008L,
                2, new int[]{10, 20}, new float[]{160f, 700f}, new float[]{390f, 250f},
                new float[]{0.8f, 0.9f}, new float[]{0.02f, 0.02f}, new float[]{0.02f, 0.02f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN, 45}, geometry));

        // Synchronized MOVE with both contacts at same instant
        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_MOVE, 0, 0, 1016L,
                2, new int[]{10, 20}, new float[]{170f, 760f}, new float[]{380f, 260f},
                new float[]{0.8f, 0.9f}, new float[]{0.02f, 0.02f}, new float[]{0.02f, 0.02f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN, 45}, geometry));

        // Finger 2 lifts with its final coordinate ONLY reported on POINTER_UP!
        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_POINTER_UP, 1, 0, 1024L,
                2, new int[]{10, 20}, new float[]{175f, 810f}, new float[]{375f, 265f},
                new float[]{0.8f, 0.0f}, new float[]{0.02f, 0.0f}, new float[]{0.02f, 0.0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN, 45}, geometry));

        assertEquals(4, sink.frames.size());

        RecordedFrame f1 = sink.frames.get(1);
        assertEquals(MoonBridge.LI_TOUCH_FRAME_KIND_TRANSITION, f1.kind);
        assertEquals(2, f1.ids.length);
        assertEquals(MoonBridge.LI_TOUCH_CONTACT_STATE_MOVE, f1.states[0] & 0x3F);
        assertEquals(MoonBridge.LI_TOUCH_CONTACT_STATE_DOWN, f1.states[1] & 0x3F);

        RecordedFrame f2 = sink.frames.get(2);
        assertEquals(MoonBridge.LI_TOUCH_FRAME_KIND_MOVE, f2.kind);
        assertEquals(f1.generation, f2.generation);
        assertTrue(f2.timestampUs > f1.timestampUs);
        assertEquals(0.76f, f2.xs[1], 1e-5f);

        RecordedFrame f3 = sink.frames.get(3);
        assertEquals(MoonBridge.LI_TOUCH_FRAME_KIND_TRANSITION, f3.kind);
        assertTrue(f3.generation != f2.generation);
        assertEquals(MoonBridge.LI_TOUCH_CONTACT_STATE_MOVE, f3.states[0] & 0x3F);
        assertEquals(MoonBridge.LI_TOUCH_CONTACT_STATE_UP, f3.states[1] & 0x3F);
        assertEquals(0.81f, f3.xs[1], 1e-5f);
        assertEquals(1, dispatcher.getActivePointerCount());

        // Last finger UP (all fingers lifted) with final coord change
        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_UP, 0, 0, 1032L,
                1, new int[]{10}, new float[]{185f}, new float[]{370f},
                new float[]{0.0f}, new float[]{0.0f}, new float[]{0.0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));
        assertEquals(0, dispatcher.getActivePointerCount());
        assertEquals(0.185f, sink.frames.get(4).xs[0], 1e-5f);
    }

    @Test
    public void cancelAndLifecycleCleanupNeverLeaveStuckContacts() {
        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_DOWN, 0, 0, 100L,
                1, new int[]{5}, new float[]{200f}, new float[]{200f},
                new float[]{1.0f}, new float[]{0f}, new float[]{0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));
        assertTrue(dispatcher.hasActivePointers());

        assertTrue(dispatcher.cancelAll(120L));
        assertFalse(dispatcher.hasActivePointers());
        assertEquals(2, sink.frames.size());
        assertEquals(MoonBridge.LI_TOUCH_FRAME_KIND_CANCEL_ALL, sink.frames.get(1).kind);

        // Subsequent MOVE without active contacts must be ignored
        assertFalse(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_MOVE, 0, 0, 130L,
                1, new int[]{5}, new float[]{220f}, new float[]{220f},
                new float[]{1.0f}, new float[]{0f}, new float[]{0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));
        assertEquals(2, sink.frames.size());
    }

    @Test
    public void fallsBackToLegacyTouchEventsWhenHostLacksMultiTouchFlag() {
        sink.supported = false;

        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_DOWN, 0, 0, 50L,
                1, new int[]{7}, new float[]{400f}, new float[]{250f},
                new float[]{1.0f}, new float[]{0f}, new float[]{0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));

        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_UP, 0, 0, 70L,
                1, new int[]{7}, new float[]{450f}, new float[]{250f},
                new float[]{0.0f}, new float[]{0f}, new float[]{0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));

        assertEquals(0, sink.frames.size());
        assertEquals(2, sink.legacyEvents.size());
        assertEquals(MoonBridge.LI_TOUCH_EVENT_DOWN, sink.legacyEvents.get(0).eventType);
        assertEquals(MoonBridge.LI_TOUCH_EVENT_UP, sink.legacyEvents.get(1).eventType);
        assertEquals(0.45f, sink.legacyEvents.get(1).x, 1e-5f);
    }

    @Test
    public void processesHistoricalMoveSamplesChronologicallyBeforeCurrentSampleAndReusesPointerIdSafely() {
        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_DOWN, 0, 0, 100L,
                1, new int[]{0}, new float[]{100f}, new float[]{200f},
                new float[]{1.0f}, new float[]{0f}, new float[]{0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));

        assertTrue(dispatcher.dispatchMoveWithHistory(
                2,
                new long[]{104L, 108L},
                1,
                new int[]{0},
                new float[][]{new float[]{120f}, new float[]{140f}},
                new float[][]{new float[]{210f}, new float[]{220f}},
                112L,
                new float[]{160f},
                new float[]{230f},
                new float[]{1.0f},
                new float[]{0f},
                new float[]{0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN},
                geometry));

        assertEquals(4, sink.frames.size());
        // Chronological order: 120 -> 140 -> 160 with strictly increasing timestamps
        assertEquals(0.12f, sink.frames.get(1).xs[0], 1e-5f);
        assertEquals(0.14f, sink.frames.get(2).xs[0], 1e-5f);
        assertEquals(0.16f, sink.frames.get(3).xs[0], 1e-5f);
        assertTrue(sink.frames.get(1).timestampUs < sink.frames.get(2).timestampUs);
        assertTrue(sink.frames.get(2).timestampUs < sink.frames.get(3).timestampUs);

        int genBeforeRelease = sink.frames.get(3).generation;

        // Release pointerId 0, then reuse pointerId 0 at a new position -> must bump generation
        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_UP, 0, 0, 120L,
                1, new int[]{0}, new float[]{165f}, new float[]{235f},
                new float[]{0.0f}, new float[]{0f}, new float[]{0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));

        assertTrue(dispatcher.dispatchSample(
                NativeTouchFrameDispatcher.ACTION_DOWN, 0, 0, 150L,
                1, new int[]{0}, new float[]{800f}, new float[]{100f},
                new float[]{1.0f}, new float[]{0f}, new float[]{0f},
                new short[]{MoonBridge.LI_ROT_UNKNOWN}, geometry));

        int genRelease = sink.frames.get(4).generation;
        int genReused = sink.frames.get(5).generation;
        assertTrue(genRelease != genBeforeRelease);
        assertTrue(genReused != genRelease);
        assertEquals(0.80f, sink.frames.get(5).xs[0], 1e-5f);
    }
}

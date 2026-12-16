package com.limelight.binding.input.touch;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class TrackpadScrollTest {
    @Test
    public void horizontalScrollFollowsFingerAndIgnoresVerticalDrift() {
        TrackpadScroll scroll = new TrackpadScroll();
        scroll.lockAxis(50, 5);
        assertTrue(scroll.isHorizontal());
        assertEquals(-100, scroll.wheelDelta(20, 15, 720));
        assertEquals(50, scroll.wheelDelta(-10, 20, 720));
        assertEquals(0, scroll.wheelDelta(0, 100, 720));
    }

    @Test
    public void nearDiagonalGestureKeepsExistingVerticalDirectionAndSpeed() {
        TrackpadScroll scroll = new TrackpadScroll();
        scroll.lockAxis(39, 36);
        assertFalse(scroll.isHorizontal());
        assertEquals(50, scroll.wheelDelta(40, 5, 360));
        assertEquals(-30, scroll.wheelDelta(20, -3, 360));
        assertEquals(0, scroll.wheelDelta(40, 0, 360));
    }

    @Test
    public void axisStaysLockedUntilTheGestureResets() {
        TrackpadScroll scroll = new TrackpadScroll();
        assertEquals(0, scroll.wheelDelta(10, 0, 720));
        scroll.lockAxis(-50, 2);
        scroll.lockAxis(1, 100);
        assertTrue(scroll.isHorizontal());
        scroll.reset();
        assertFalse(scroll.isActive());
        scroll.lockAxis(3, -50);
        assertTrue(scroll.isActive());
        assertFalse(scroll.isHorizontal());
    }

    @Test
    public void partialWheelDeltaIsKeptOnlyForTheCurrentGesture() {
        TrackpadScroll scroll = new TrackpadScroll();
        scroll.lockAxis(0, 50);
        assertEquals(0, scroll.wheelDelta(0, 1, 14400));
        assertEquals(1, scroll.wheelDelta(0, 1, 14400));
        scroll.reset();
        scroll.lockAxis(0, 50);
        assertEquals(0, scroll.wheelDelta(0, 1, 14400));
    }
}

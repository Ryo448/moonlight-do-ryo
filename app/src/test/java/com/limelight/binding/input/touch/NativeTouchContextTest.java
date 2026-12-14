package com.limelight.binding.input.touch;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class NativeTouchContextTest {
    @Before
    public void setUp() {
        NativeTouchContext.INTIAL_ZONE_PIXELS = 0f;
        NativeTouchContext.ENABLE_ENHANCED_TOUCH = true;
        NativeTouchContext.ENHANCED_TOUCH_ON_RIGHT = 1;
        NativeTouchContext.ENHANCED_TOUCH_ZONE_DIVIDER = 0.5f;
        NativeTouchContext.POINTER_VELOCITY_FACTOR = 1.0f;
    }

    @After
    public void tearDown() {
        NativeTouchContext.INTIAL_ZONE_PIXELS = 0f;
        NativeTouchContext.ENABLE_ENHANCED_TOUCH = true;
        NativeTouchContext.ENHANCED_TOUCH_ON_RIGHT = 1;
        NativeTouchContext.ENHANCED_TOUCH_ZONE_DIVIDER = 0.5f;
        NativeTouchContext.POINTER_VELOCITY_FACTOR = 1.0f;
    }

    @Test
    public void gain100PercentIsExactDirectMappingUsingRealVideoArea() {
        NativeTouchContext.POINTER_VELOCITY_FACTOR = 1.0f;
        NativeTouchContext.SurfaceGeometry geometry = new NativeTouchContext.SurfaceGeometry(1000f, 500f);

        NativeTouchContext.Pointer p = new NativeTouchContext.Pointer(0, 750f, 250f, geometry);
        assertEquals(0.75f, p.getInitialRawNormX(), 1e-5f);
        assertEquals(0.75f, p.getTransmittedNormX(), 1e-5f);
        assertTrue(p.isInEnhancedZone());

        p.updateCoords(820f, 300f, geometry);
        assertEquals(0.82f, p.getLatestRawNormX(), 1e-5f);
        assertEquals(0.60f, p.getLatestRawNormY(), 1e-5f);
        assertEquals(0.82f, p.getTransmittedNormX(), 1e-5f);
        assertEquals(0.60f, p.getTransmittedNormY(), 1e-5f);
    }

    @Test
    public void outsideEnhancedZonePreservesAbsolutePositioning() {
        NativeTouchContext.POINTER_VELOCITY_FACTOR = 2.5f;
        NativeTouchContext.SurfaceGeometry geometry = new NativeTouchContext.SurfaceGeometry(1000f, 500f);

        // Left half (0.20 < 0.50 divider) is outside enhanced zone when ENHANCED_TOUCH_ON_RIGHT == 1
        NativeTouchContext.Pointer leftThumb = new NativeTouchContext.Pointer(1, 200f, 250f, geometry);
        assertFalse(leftThumb.isInEnhancedZone());

        leftThumb.updateCoords(350f, 400f, geometry);
        assertEquals(0.35f, leftThumb.getLatestRawNormX(), 1e-5f);
        assertEquals(0.80f, leftThumb.getLatestRawNormY(), 1e-5f);
        assertEquals(0.35f, leftThumb.getTransmittedNormX(), 1e-5f);
        assertEquals(0.80f, leftThumb.getTransmittedNormY(), 1e-5f);
    }

    @Test
    public void boostedCurveIsMonotonicPreservesDirectionAndReachesEdgeAtUsefulBorder() {
        NativeTouchContext.POINTER_VELOCITY_FACTOR = 2.5f;
        NativeTouchContext.SurfaceGeometry geometry = new NativeTouchContext.SurfaceGeometry(1000f, 500f);

        NativeTouchContext.Pointer cam = new NativeTouchContext.Pointer(0, 700f, 250f, geometry);
        float prevX = cam.getTransmittedNormX();
        assertEquals(0.70f, prevX, 1e-5f);

        // Sweeping diagonally up-right toward top-right corner (1000, 0) from (700, 250) -> dx=300, dy=-250
        for (int step = 1; step <= 9; step++) {
            float frac = step / 10f;
            float rx = 700f + 300f * frac;
            float ry = 250f - 250f * frac;
            cam.updateCoords(rx, ry, geometry);

            float tx = cam.getTransmittedNormX();
            float ty = cam.getTransmittedNormY();
            // Strictly monotonic and never hits 1.0 before finger reaches the border
            assertTrue("Step " + step + " did not increase monotonically", tx > prevX);
            assertTrue("Step " + step + " saturated early at edge", tx < 0.9999f);
            assertTrue("Step " + step + " Y saturated early at edge", ty > 0.0001f);

            // Direction preserved along (+300, -250) ray -> (tx - 0.7) / (0.5 - ty) == 0.3 / 0.5 == 0.6
            float dx = tx - 0.70f;
            float dy = 0.50f - ty;
            assertEquals(0.6f, dx / dy, 1e-3f);
            prevX = tx;
        }

        // At exact useful border (1000, 0) -> reaches (1.0, 0.0)
        cam.updateCoords(1000f, 0f, geometry);
        assertEquals(1.0f, cam.getTransmittedNormX(), 1e-4f);
        assertEquals(0.0f, cam.getTransmittedNormY(), 1e-4f);
    }

    @Test
    public void reversingDirectionImmediatelyProducesOppositeDeltaAndRawCoordsStaySeparate() {
        NativeTouchContext.POINTER_VELOCITY_FACTOR = 2.0f;
        NativeTouchContext.SurfaceGeometry geometry = new NativeTouchContext.SurfaceGeometry(1000f, 500f);

        NativeTouchContext.Pointer cam = new NativeTouchContext.Pointer(0, 700f, 250f, geometry);
        cam.updateCoords(900f, 250f, geometry);
        float forwardX = cam.getTransmittedNormX();
        assertTrue(forwardX > 0.90f);
        assertEquals(0.90f, cam.getLatestRawNormX(), 1e-5f);

        // Immediate tiny reversal from 900 -> 890
        cam.updateCoords(890f, 250f, geometry);
        float reversedX = cam.getTransmittedNormX();
        assertTrue("Expected immediate reverse response without dead motion", reversedX < forwardX);
        assertEquals(0.89f, cam.getLatestRawNormX(), 1e-5f);

        // Reverse all the way back past gesture origin -> crosses cleanly with zero flat spot
        cam.updateCoords(650f, 250f, geometry);
        assertTrue(cam.getTransmittedNormX() < 0.70f);
    }

    @Test
    public void exitingDeadzoneHasZeroJumpAndMaintainsMonotonicity() {
        NativeTouchContext.INTIAL_ZONE_PIXELS = 10f;
        NativeTouchContext.POINTER_VELOCITY_FACTOR = 2.0f;
        NativeTouchContext.SurfaceGeometry geometry = new NativeTouchContext.SurfaceGeometry(1000f, 500f);

        NativeTouchContext.Pointer cam = new NativeTouchContext.Pointer(0, 700f, 250f, geometry);
        // Inside 10px deadzone -> held flat at 0.70, raw still updated separately
        cam.updateCoords(708f, 250f, geometry);
        assertFalse(cam.hasLeftInitialZone());
        assertEquals(0.708f, cam.getLatestRawNormX(), 1e-5f);
        assertEquals(0.70f, cam.getTransmittedNormX(), 1e-5f);

        // Just barely past 10px deadzone -> zero sudden jump!
        cam.updateCoords(710.5f, 250f, geometry);
        assertTrue(cam.hasLeftInitialZone());
        assertTrue(cam.getTransmittedNormX() >= 0.70f);
        assertTrue("Jump detected leaving deadzone: " + cam.getTransmittedNormX(),
                cam.getTransmittedNormX() < 0.703f);
    }

    @Test
    public void zoomTransformDefinesVisibleZoneDividerAndMapsCoordinates() {
        NativeTouchContext.POINTER_VELOCITY_FACTOR = 2.0f;
        // 1000x500 target scaled 2x centered at pivot (500, 250), visible region in norm is [0.25..0.75] x [0.25..0.75]
        NativeTouchContext.SurfaceGeometry zoomedViewport = new NativeTouchContext.SurfaceGeometry(
                1000f, 500f,
                false,
                0f, 0f,
                500f, 250f,
                2.0f, 2.0f,
                0f, 0f,
                1000f, 500f);

        // Viewport x=600 when zoomed 2x around center maps to local 550 (norm 0.55) and visFracX = 0.60 > 0.5
        NativeTouchContext.Pointer pRight = new NativeTouchContext.Pointer(0, 600f, 250f, zoomedViewport);
        assertTrue(pRight.isInEnhancedZone());
        assertEquals(0.55f, pRight.getInitialRawNormX(), 1e-5f);

        // Dragging to right edge of viewport (viewport x=1000 -> local 750 -> visible maxX 0.75)
        pRight.updateCoords(1000f, 250f, zoomedViewport);
        assertEquals(0.75f, pRight.getLatestRawNormX(), 1e-4f);
        assertEquals(0.75f, pRight.getTransmittedNormX(), 1e-4f);
    }
}

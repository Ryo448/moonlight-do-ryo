package com.limelight;

import com.limelight.nvstream.NvConnection;
import com.limelight.preferences.PreferenceConfiguration.TouchMode;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

public class LocalCursorPolicyTest {

    @Test
    public void localCursorEnabledOnlyForActiveTrackpadWithoutHostCursorOverride() {
        assertTrue(Game.shouldEnableLocalCursor(
                true, false, true, false, TouchMode.TRACKPAD, false));
    }

    @Test
    public void localCursorDisabledWhenShowHostCursorEnabled() {
        assertFalse(Game.shouldEnableLocalCursor(
                true, false, true, true, TouchMode.TRACKPAD, false));
    }

    @Test
    public void localCursorDisabledInSpectatorMode() {
        assertFalse(Game.shouldEnableLocalCursor(
                true, true, true, false, TouchMode.TRACKPAD, false));
        assertFalse(Game.shouldEnableLocalCursor(
                true, true, true, true, TouchMode.TRACKPAD, false));
    }

    @Test
    public void localCursorDisabledForOtherModesOrUnavailableState() {
        assertFalse(Game.shouldEnableLocalCursor(
                true, false, true, false, TouchMode.DIRECT_TOUCH, false));
        assertFalse(Game.shouldEnableLocalCursor(
                true, false, true, false, TouchMode.NATIVE_TOUCH, false));
        assertFalse(Game.shouldEnableLocalCursor(
                true, false, true, false, TouchMode.TRACKPAD, true));
        assertFalse(Game.shouldEnableLocalCursor(
                false, false, true, false, TouchMode.TRACKPAD, false));
        assertFalse(Game.shouldEnableLocalCursor(
                true, false, false, false, TouchMode.TRACKPAD, false));
    }

    @Test
    public void canSendLocalCursorModeAllowsDisablingInSpectatorModeOnly() {
        assertTrue(NvConnection.canSendLocalCursorMode(false, false, false));
        assertFalse(NvConnection.canSendLocalCursorMode(true, false, false));
        assertTrue(NvConnection.canSendLocalCursorMode(false, true, false));
        assertTrue(NvConnection.canSendLocalCursorMode(true, true, false));
        assertFalse(NvConnection.canSendLocalCursorMode(false, false, true));
        assertFalse(NvConnection.canSendLocalCursorMode(true, true, true));
    }
}

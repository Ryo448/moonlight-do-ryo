package com.limelight.binding.input;

import android.view.KeyEvent;

import org.junit.Test;

import static org.junit.Assert.assertEquals;

public class KeyboardTranslatorTest {

    @Test
    public void translatesPrintScreenToWindowsVkSnapshot() {
        assertEquals(0x2C, KeyboardTranslator.VK_PRINTSCREEN);
        assertEquals((short) 0x802C, KeyboardTranslator.translateKeyCode(KeyEvent.KEYCODE_SYSRQ));
    }

    @Test
    public void translatesSpecialKeys() {
        assertEquals((short) 0x8009, KeyboardTranslator.translateKeyCode(KeyEvent.KEYCODE_TAB));
        assertEquals((short) 0x801B, KeyboardTranslator.translateKeyCode(KeyEvent.KEYCODE_ESCAPE));
        assertEquals((short) 0x802E, KeyboardTranslator.translateKeyCode(KeyEvent.KEYCODE_FORWARD_DEL));
    }

    @Test
    public void translatesFunctionKeysF1ToF12() {
        for (int i = 0; i < 12; i++) {
            assertEquals((short) (0x8070 + i),
                    KeyboardTranslator.translateKeyCode(KeyEvent.KEYCODE_F1 + i));
        }
    }
}

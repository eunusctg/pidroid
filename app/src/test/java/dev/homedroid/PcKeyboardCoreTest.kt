package dev.homedroid

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PcKeyboardCoreTest {

    private fun findKey(mode: PcKeyboardMode, id: PcKeyId): PcKey =
        PcKeyboardCore.rows(mode).flatten().first { it.id == id }

    @Test
    fun fullLayoutContainsCompleteFunctionNavAndModifierKeys() {
        val ids = PcKeyboardCore.rows(PcKeyboardMode.FULL).flatten().map { it.id }.toSet()
        val expected = listOf(
            PcKeyId.ESC,
            PcKeyId.F1, PcKeyId.F2, PcKeyId.F3, PcKeyId.F4,
            PcKeyId.F5, PcKeyId.F6, PcKeyId.F7, PcKeyId.F8,
            PcKeyId.F9, PcKeyId.F10, PcKeyId.F11, PcKeyId.F12,
            PcKeyId.PRINT_SCREEN, PcKeyId.SCROLL_LOCK, PcKeyId.PAUSE_BREAK,
            PcKeyId.TAB, PcKeyId.CAPS_LOCK, PcKeyId.ENTER, PcKeyId.BACKSPACE,
            PcKeyId.INSERT, PcKeyId.DELETE, PcKeyId.HOME, PcKeyId.END,
            PcKeyId.PAGE_UP, PcKeyId.PAGE_DOWN,
            PcKeyId.ARROW_UP, PcKeyId.ARROW_DOWN, PcKeyId.ARROW_LEFT, PcKeyId.ARROW_RIGHT,
            PcKeyId.CTRL_LEFT, PcKeyId.CTRL_RIGHT, PcKeyId.ALT_LEFT, PcKeyId.ALT_GR,
            PcKeyId.SHIFT_LEFT, PcKeyId.SHIFT_RIGHT, PcKeyId.META_LEFT, PcKeyId.MENU,
            PcKeyId.SPACE,
        )
        for (id in expected) {
            assertTrue("Missing key $id in FULL layout", id in ids)
        }
        for (ch in 'A'..'Z') {
            assertTrue("Missing letter $ch", PcKeyId.valueOf(ch.toString()) in ids)
        }
    }

    @Test
    fun modifierCycleOneShotLockOffAndConsumeOneShots() {
        val ctrl = findKey(PcKeyboardMode.FULL, PcKeyId.CTRL_LEFT)
        val keyC = findKey(PcKeyboardMode.FULL, PcKeyId.C)

        val (a1, s1) = PcKeyboardCore.press(ctrl, PcKeyboardState())
        assertEquals(PcKeyAction.None, a1)
        assertEquals(ModState.ONESHOT, s1.ctrl)

        // Pressing 'c' under one-shot Ctrl produces Key(C, ctrl=true) and clears Ctrl.
        val (ac, sAfterC) = PcKeyboardCore.press(keyC, s1)
        assertEquals(PcKeyAction.Key(PcKeyId.C, ctrl = true), ac)
        assertEquals(ModState.OFF, sAfterC.ctrl)

        // Second tap locks Ctrl; pressing 'c' keeps Ctrl locked.
        val (_, sLocked) = PcKeyboardCore.press(ctrl, s1)
        assertEquals(ModState.LOCKED, sLocked.ctrl)
        val (ac2, sStillLocked) = PcKeyboardCore.press(keyC, sLocked)
        assertEquals(PcKeyAction.Key(PcKeyId.C, ctrl = true), ac2)
        assertEquals(ModState.LOCKED, sStillLocked.ctrl)

        // Third tap turns locked Ctrl off.
        val (_, sOff) = PcKeyboardCore.press(ctrl, sStillLocked)
        assertEquals(ModState.OFF, sOff.ctrl)

        // Long-press locks immediately and second long-press unlocks.
        val lpLock = PcKeyboardCore.longPress(ctrl, PcKeyboardState())
        assertEquals(ModState.LOCKED, lpLock.ctrl)
        val lpOff = PcKeyboardCore.longPress(ctrl, lpLock)
        assertEquals(ModState.OFF, lpOff.ctrl)
    }

    @Test
    fun shiftAndCapsLockXorForLettersOnly() {
        val caps = findKey(PcKeyboardMode.FULL, PcKeyId.CAPS_LOCK)
        val shift = findKey(PcKeyboardMode.FULL, PcKeyId.SHIFT_LEFT)
        val keyA = findKey(PcKeyboardMode.FULL, PcKeyId.A)
        val key1 = findKey(PcKeyboardMode.FULL, PcKeyId.DIGIT_1)

        // Plain typing
        assertEquals(PcKeyAction.Text("a"), PcKeyboardCore.press(keyA, PcKeyboardState()).first)
        assertEquals(PcKeyAction.Text("1"), PcKeyboardCore.press(key1, PcKeyboardState()).first)

        // CapsLock on -> uppercase letter, digit unchanged
        val (_, sCaps) = PcKeyboardCore.press(caps, PcKeyboardState())
        assertTrue(sCaps.capsLock)
        assertEquals(PcKeyAction.Text("A"), PcKeyboardCore.press(keyA, sCaps).first)
        assertEquals(PcKeyAction.Text("1"), PcKeyboardCore.press(key1, sCaps).first)
        assertEquals("A", PcKeyboardCore.displayLabel(keyA, sCaps))
        assertEquals("1", PcKeyboardCore.displayLabel(key1, sCaps))

        // CapsLock + Shift -> lowercase letter, shifted symbol '!'
        val (_, sCapsShift) = PcKeyboardCore.press(shift, sCaps)
        assertEquals(PcKeyAction.Text("a"), PcKeyboardCore.press(keyA, sCapsShift).first)
        assertEquals(PcKeyAction.Text("!"), PcKeyboardCore.press(key1, sCapsShift).first)
        assertEquals("!", PcKeyboardCore.displayLabel(key1, sCapsShift))
        assertEquals("1", PcKeyboardCore.displaySubLabel(key1, sCapsShift))
    }

    @Test
    fun numpadRespectsNumLock() {
        val numLock = findKey(PcKeyboardMode.NUMPAD, PcKeyId.NUM_LOCK)
        val np7 = findKey(PcKeyboardMode.NUMPAD, PcKeyId.NUMPAD_7)
        val npDot = findKey(PcKeyboardMode.NUMPAD, PcKeyId.NUMPAD_DOT)
        val np5 = findKey(PcKeyboardMode.NUMPAD, PcKeyId.NUMPAD_5)

        // Default NumLock ON -> digits
        assertEquals(PcKeyAction.Text("7"), PcKeyboardCore.press(np7, PcKeyboardState()).first)
        assertEquals(PcKeyAction.Text("."), PcKeyboardCore.press(npDot, PcKeyboardState()).first)
        assertEquals("7", PcKeyboardCore.displayLabel(np7, PcKeyboardState()))

        // NumLock OFF -> nav keys
        val (_, sNav) = PcKeyboardCore.press(numLock, PcKeyboardState())
        assertFalse(sNav.numLock)
        assertEquals(PcKeyAction.Key(PcKeyId.HOME), PcKeyboardCore.press(np7, sNav).first)
        assertEquals(PcKeyAction.Key(PcKeyId.DELETE), PcKeyboardCore.press(npDot, sNav).first)
        assertEquals(PcKeyAction.None, PcKeyboardCore.press(np5, sNav).first)
        assertEquals("Home", PcKeyboardCore.displayLabel(np7, sNav))
        assertEquals("7", PcKeyboardCore.displaySubLabel(np7, sNav))
    }

    @Test
    fun navFnCombosAndPasteWorkAndConsumeOneShots() {
        val ctrlC = findKey(PcKeyboardMode.NAV_FN, PcKeyId.COMBO_CTRL_C)
        val paste = findKey(PcKeyboardMode.NAV_FN, PcKeyId.PASTE)
        val sShift = PcKeyboardState(shift = ModState.ONESHOT)

        val (cAction, afterC) = PcKeyboardCore.press(ctrlC, sShift)
        assertEquals(PcKeyAction.Key(PcKeyId.C, ctrl = true, shift = true), cAction)
        assertEquals(ModState.OFF, afterC.shift)

        val (pAction, afterP) = PcKeyboardCore.press(paste, sShift)
        assertEquals(PcKeyAction.Paste, pAction)
        assertEquals(ModState.OFF, afterP.shift)
    }

    @Test
    fun controlCharAndEscapeSequencesAreAccurate() {
        assertEquals(0x03.toChar(), PcKeyboardCore.controlChar('c'))
        assertEquals(0x04.toChar(), PcKeyboardCore.controlChar('D'))
        assertEquals(0x1B.toChar(), PcKeyboardCore.controlChar('['))
        assertNull(PcKeyboardCore.controlChar('!'))

        assertEquals("\u001B[A", PcKeyboardCore.escapeSequence(PcKeyId.ARROW_UP))
        assertEquals("\u001B[3~", PcKeyboardCore.escapeSequence(PcKeyId.DELETE))
        assertEquals("\u001BOP", PcKeyboardCore.escapeSequence(PcKeyId.F1))
        assertEquals("\u001B[24~", PcKeyboardCore.escapeSequence(PcKeyId.F12))
        assertNotNull(PcKeyboardCore.escapeSequence(PcKeyId.ESC))
    }

    @Test
    fun sanitizePasteNormalizesNewlinesAndCapsLength() {
        assertEquals("a\nb\nc", PcKeyboardCore.sanitizePaste("a\r\nb\rc"))
        val big = "x".repeat(5000)
        assertEquals(4096, PcKeyboardCore.sanitizePaste(big).length)
    }
}

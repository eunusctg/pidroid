package dev.homedroid

import org.junit.Assert.*
import org.junit.Test

class VirtualMouseCoreTest {

    @Test fun initializesCursorCenteredAndClampsMovement() {
        val start = VirtualMouseState().ensureInside(400f, 800f)
        assertTrue(start.initialized)
        assertEquals(200f, start.x, 0.01f)
        assertEquals(400f, start.y, 0.01f)

        val moved = start.moveBy(100f, -50f, 400f, 800f) // NORMAL = 1.4x
        assertEquals(340f, moved.x, 0.01f)
        assertEquals(330f, moved.y, 0.01f)

        val clampedHigh = moved.moveBy(500f, 900f, 400f, 800f)
        assertEquals(400f, clampedHigh.x, 0.01f)
        assertEquals(800f, clampedHigh.y, 0.01f)

        val clampedLow = clampedHigh.moveBy(-1000f, -1500f, 400f, 800f)
        assertEquals(0f, clampedLow.x, 0.01f)
        assertEquals(0f, clampedLow.y, 0.01f)
    }

    @Test fun cyclesSpeedAndAppliesMultiplier() {
        val s0 = VirtualMouseState(speed = MouseSpeed.SLOW).ensureInside(500f, 500f)
        val slowMove = s0.moveBy(10f, 0f, 500f, 500f)
        assertEquals(258f, slowMove.x, 0.01f)

        val s1 = s0.cycleSpeed()
        assertEquals(MouseSpeed.NORMAL, s1.speed)
        val s2 = s1.cycleSpeed()
        assertEquals(MouseSpeed.FAST, s2.speed)
        val fastMove = s2.moveBy(10f, 0f, 500f, 500f)
        assertEquals(272f, fastMove.x, 0.01f)

        assertEquals(MouseSpeed.SLOW, s2.cycleSpeed().speed)
    }

    @Test fun togglesAndReleasesDragLock() {
        val s0 = VirtualMouseState()
        assertFalse(s0.dragLocked)
        val s1 = s0.toggleDragLock()
        assertTrue(s1.dragLocked)
        assertFalse(s1.releaseDrag().dragLocked)
        assertFalse(s1.toggleDragLock().dragLocked)
    }

    @Test fun classifiesTapsAndComputesScrollTicks() {
        assertTrue(VirtualMouseCore.isTap(120L, 4f, 12f))
        assertFalse(VirtualMouseCore.isTap(350L, 2f, 12f))
        assertFalse(VirtualMouseCore.isTap(100L, 20f, 12f))
        assertTrue(VirtualMouseCore.isTap(240L, 14f, 18f, VirtualMouseCore.TWO_FINGER_TAP_MAX_MS))

        assertEquals(0f, VirtualMouseCore.scrollTicks(0.2f), 0.001f)
        assertEquals(2f, VirtualMouseCore.scrollTicks(48f, 24f), 0.001f)
        assertEquals(-6f, VirtualMouseCore.scrollTicks(-500f, 24f), 0.001f)
    }
}

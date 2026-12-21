package dev.homedroid

import kotlin.math.abs

/**
 * Pure Kotlin state, geometry, sensitivity, and gesture logic for piDroid's built-in
 * virtual mouse / trackpad. Zero Android imports so it is directly JVM unit-tested.
 */
enum class MouseSpeed(val label: String, val multiplier: Float) {
    SLOW("0.8×", 0.8f),
    NORMAL("1.4×", 1.4f),
    FAST("2.2×", 2.2f);

    fun next(): MouseSpeed = when (this) {
        SLOW -> NORMAL
        NORMAL -> FAST
        FAST -> SLOW
    }
}

enum class MouseButton { LEFT, MIDDLE, RIGHT }

data class VirtualMouseState(
    val x: Float = 0f,
    val y: Float = 0f,
    val speed: MouseSpeed = MouseSpeed.NORMAL,
    val dragLocked: Boolean = false,
    val initialized: Boolean = false,
) {
    /** Ensures the cursor starts centered inside the viewport on first display. */
    fun ensureInside(width: Float, height: Float): VirtualMouseState {
        if (width <= 0f || height <= 0f) return this
        val nx = if (initialized) x.coerceIn(0f, width) else width * 0.5f
        val ny = if (initialized) y.coerceIn(0f, height) else height * 0.5f
        return copy(x = nx, y = ny, initialized = true)
    }

    /** Moves the cursor by raw finger delta scaled by [speed], clamped to [width] x [height]. */
    fun moveBy(dx: Float, dy: Float, width: Float, height: Float): VirtualMouseState {
        val base = ensureInside(width, height)
        val maxX = width.coerceAtLeast(1f)
        val maxY = height.coerceAtLeast(1f)
        return base.copy(
            x = (base.x + dx * speed.multiplier).coerceIn(0f, maxX),
            y = (base.y + dy * speed.multiplier).coerceIn(0f, maxY),
            initialized = true,
        )
    }

    fun toggleDragLock(): VirtualMouseState = copy(dragLocked = !dragLocked)

    fun cycleSpeed(): VirtualMouseState = copy(speed = speed.next())

    fun releaseDrag(): VirtualMouseState = if (dragLocked) copy(dragLocked = false) else this
}

object VirtualMouseCore {
    const val TAP_MAX_DURATION_MS = 230L
    const val TWO_FINGER_TAP_MAX_MS = 260L
    const val SCROLL_STEP_PX = 24f

    /** Returns true when a gesture was short enough and moved less than [slopPx] to count as a tap. */
    fun isTap(durationMs: Long, totalDistancePx: Float, slopPx: Float, maxDurationMs: Long = TAP_MAX_DURATION_MS): Boolean =
        durationMs in 0..maxDurationMs && totalDistancePx <= slopPx

    /** Converts vertical/horizontal drag delta into normalized mouse wheel scroll ticks. */
    fun scrollTicks(deltaPx: Float, stepPx: Float = SCROLL_STEP_PX): Float {
        if (stepPx <= 0f || abs(deltaPx) < 0.5f) return 0f
        return (deltaPx / stepPx).coerceIn(-6f, 6f)
    }
}

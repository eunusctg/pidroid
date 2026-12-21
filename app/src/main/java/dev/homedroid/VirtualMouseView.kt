package dev.homedroid

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.InputDevice
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.hypot

/**
 * Lightweight non-interactive overlay drawn above the WebView to show the exact
 * virtual mouse cursor position when [VirtualMouseView] is open.
 */
class VirtualCursorOverlay(ctx: Context, private val design: MobileUi) : View(ctx) {
    private var cursorX = -1f
    private var cursorY = -1f
    private var clicking = false
    private var dragging = false

    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeJoin = Paint.Join.ROUND
        strokeCap = Paint.Cap.ROUND
    }
    private val ringPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = design.dpf(2f)
    }
    private val arrowPath = Path()

    init {
        isClickable = false
        isFocusable = false
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
        visibility = GONE
    }

    fun updateCursor(x: Float, y: Float, isDragging: Boolean = false) {
        cursorX = x
        cursorY = y
        dragging = isDragging
        invalidate()
    }

    fun flashClick() {
        clicking = true
        invalidate()
        postDelayed({
            clicking = false
            invalidate()
        }, 160L)
    }

    override fun onDraw(canvas: Canvas) {
        if (cursorX < 0f || cursorY < 0f) return
        val s = design.dpf(1f)
        val p = design.p

        if (clicking || dragging) {
            ringPaint.color = p.alpha(p.primary, if (clicking) 0.9f else 0.65f)
            canvas.drawCircle(cursorX, cursorY, (if (clicking) 13f else 10f) * s, ringPaint)
        }

        // Crisp classic arrow pointer anchored at tip (cursorX, cursorY).
        arrowPath.reset()
        arrowPath.moveTo(cursorX, cursorY)
        arrowPath.lineTo(cursorX, cursorY + 19f * s)
        arrowPath.lineTo(cursorX + 4.8f * s, cursorY + 14.8f * s)
        arrowPath.lineTo(cursorX + 8.5f * s, cursorY + 21.5f * s)
        arrowPath.lineTo(cursorX + 11.2f * s, cursorY + 20.1f * s)
        arrowPath.lineTo(cursorX + 7.5f * s, cursorY + 13.5f * s)
        arrowPath.lineTo(cursorX + 13.2f * s, cursorY + 13.5f * s)
        arrowPath.close()

        // Subtle dark shadow offset for visibility on both light and dark pages.
        canvas.save()
        canvas.translate(1.2f * s, 1.5f * s)
        fillPaint.color = Color.argb(110, 0, 0, 0)
        canvas.drawPath(arrowPath, fillPaint)
        canvas.restore()

        fillPaint.color = if (dragging) p.primary else Color.WHITE
        strokePaint.color = if (dragging) Color.WHITE else Color.rgb(20, 24, 31)
        strokePaint.strokeWidth = 1.6f * s
        canvas.drawPath(arrowPath, fillPaint)
        canvas.drawPath(arrowPath, strokePaint)
    }
}

/**
 * Tactile virtual mouse & multi-touch trackpad matching [PcKeyboardView]'s 3D keycap style
 * and [Palette]. Dispatches real Android mouse [MotionEvent]s into the target viewport.
 */
@SuppressLint("ViewConstructor")
class VirtualMouseView(
    ctx: Context,
    private val design: MobileUi,
    private val viewportSize: () -> Pair<Int, Int>,
    private val onCursorChanged: (x: Float, y: Float, dragging: Boolean) -> Unit,
    private val onClickFlash: () -> Unit,
    private val onDispatchMotion: (MotionEvent) -> Unit,
    private val onSwitchToKeyboard: () -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(ctx) {

    private val p = design.p
    private var state = VirtualMouseState()
    private var dragDownTime = 0L

    private lateinit var speedBtn: TextView
    private lateinit var statusBadge: TextView
    private lateinit var dragBtn: FrameLayout
    private lateinit var dragLabel: TextView
    private lateinit var dragLed: View
    private lateinit var trackpadView: TrackpadSurface

    init {
        orientation = VERTICAL
        val bgTop = if (p.dark) Palette.mix(p.surfaceContainer, Color.BLACK, 0.25f) else p.surfaceHigh
        val bgBot = if (p.dark) Palette.mix(p.surfaceLowest, Color.BLACK, 0.25f) else p.surfaceHighest
        background = LayerDrawable(arrayOf(
            GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(bgTop, bgBot)),
            GradientDrawable().apply { setColor(p.outlineVariant) },
        )).apply {
            setLayerInset(1, 0, 0, 0, 0)
            setLayerGravity(1, Gravity.TOP or Gravity.FILL_HORIZONTAL)
            setLayerHeight(1, design.dp(1))
        }
        elevation = design.dpf(10f)
        setPadding(design.dp(4), design.dp(3), design.dp(4), design.dp(6))

        addView(buildToolbar())
        addView(buildPadRow(), LayoutParams(LayoutParams.MATCH_PARENT, design.dp(148)).apply {
            topMargin = design.dp(2)
            bottomMargin = design.dp(4)
        })
        addView(buildButtonsRow(), LayoutParams(LayoutParams.MATCH_PARENT, design.dp(46)))
        updateVisuals()
    }

    fun ensureCursorReady() {
        val (w, h) = viewportSize()
        if (w > 0 && h > 0) {
            state = state.ensureInside(w.toFloat(), h.toFloat())
            onCursorChanged(state.x, state.y, state.dragLocked)
            emitHover()
        }
    }

    fun releaseActiveDrag() {
        if (!state.dragLocked) return
        val now = SystemClock.uptimeMillis()
        dispatchMouseEvent(dragDownTime.takeIf { it > 0L } ?: now, now, MotionEvent.ACTION_UP, 0, 0f, 0f)
        dragDownTime = 0L
        state = state.releaseDrag()
        onCursorChanged(state.x, state.y, false)
        updateVisuals()
    }

    private fun buildToolbar(): View {
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = design.dp(48)
            setPadding(design.dp(4), 0, design.dp(2), design.dp(2))
        }
        val title = TextView(context).apply {
            text = context.getString(R.string.mouse_panel_title)
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(p.onSurface)
            maxLines = 1
        }
        bar.addView(title, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        statusBadge = TextView(context).apply {
            text = context.getString(R.string.mouse_drag_active)
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(p.onPrimaryContainer)
            background = design.shape(p.primaryContainer, Shape.XS)
            setPadding(design.dp(6), design.dp(2), design.dp(6), design.dp(2))
            visibility = View.GONE
            maxLines = 1
        }
        bar.addView(statusBadge, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = design.dp(6)
        })

        speedBtn = TextView(context).apply {
            textSize = 11.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            gravity = Gravity.CENTER
            minHeight = design.dp(36)
            setPadding(design.dp(10), design.dp(4), design.dp(10), design.dp(4))
            isClickable = true
            isFocusable = true
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                state = state.cycleSpeed()
                updateVisuals()
            }
        }
        bar.addView(speedBtn, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginEnd = design.dp(2)
        })

        val kbSwitchBtn = FrameLayout(context).apply {
            minimumWidth = design.dp(48)
            minimumHeight = design.dp(48)
            contentDescription = context.getString(R.string.mouse_switch_keyboard)
            isClickable = true
            isFocusable = true
            background = design.ripple(null, design.oval(Color.WHITE))
            addView(IconView(context, Icon.Keyboard, p.onSurfaceVariant),
                FrameLayout.LayoutParams(design.dp(20), design.dp(20), Gravity.CENTER))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onSwitchToKeyboard()
            }
        }
        bar.addView(kbSwitchBtn, LayoutParams(design.dp(48), design.dp(48)))

        val closeBtn = FrameLayout(context).apply {
            minimumWidth = design.dp(48)
            minimumHeight = design.dp(48)
            contentDescription = context.getString(R.string.mouse_close)
            isClickable = true
            isFocusable = true
            background = design.ripple(null, design.oval(Color.WHITE))
            addView(IconView(context, Icon.ChevronDown, p.onSurfaceVariant),
                FrameLayout.LayoutParams(design.dp(20), design.dp(20), Gravity.CENTER))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onClose()
            }
        }
        bar.addView(closeBtn, LayoutParams(design.dp(48), design.dp(48)))
        return bar
    }

    private fun buildPadRow(): View {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        trackpadView = TrackpadSurface(context)
        row.addView(trackpadView, LayoutParams(0, LayoutParams.MATCH_PARENT, 1f).apply {
            marginEnd = design.dp(6)
        })
        row.addView(ScrollStripView(context), LayoutParams(design.dp(48), LayoutParams.MATCH_PARENT))
        return row
    }

    private fun buildButtonsRow(): View {
        val row = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val left = buildMouseButton(context.getString(R.string.mouse_btn_left), 1.35f, accent = true) {
            performClick(MouseButton.LEFT)
        }
        val middle = buildMouseButton(context.getString(R.string.mouse_btn_middle), 0.85f) {
            performClick(MouseButton.MIDDLE)
        }
        val right = buildMouseButton(context.getString(R.string.mouse_btn_right), 1.15f) {
            performClick(MouseButton.RIGHT)
        }
        val dbl = buildMouseButton(context.getString(R.string.mouse_btn_double), 0.85f) {
            performDoubleClick()
        }
        val drag = buildDragToggleButton(1.0f)

        listOf(left, middle, right, drag, dbl).forEachIndexed { i, v ->
            val lp = v.layoutParams as LayoutParams
            if (i > 0) lp.marginStart = design.dp(4)
            row.addView(v, lp)
        }
        return row
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildMouseButton(label: String, weight: Float, accent: Boolean = false, onTap: () -> Unit): FrameLayout {
        val frame = FrameLayout(context).apply {
            isClickable = true
            isFocusable = false
            contentDescription = label
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
            background = keycapDrawable(active = false, accent = accent)
        }
        val tv = TextView(context).apply {
            text = label
            textSize = 12f
            maxLines = 1
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(if (accent) p.onPrimaryContainer else p.onSurface)
            gravity = Gravity.CENTER
        }
        frame.addView(tv, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        frame.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().translationY(design.dpf(1.8f)).scaleX(0.97f).scaleY(0.97f).setDuration(45).start()
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    onTap()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(90).start()
                    true
                }
                else -> false
            }
        }
        return frame
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun buildDragToggleButton(weight: Float): FrameLayout {
        dragBtn = FrameLayout(context).apply {
            isClickable = true
            isFocusable = false
            contentDescription = context.getString(R.string.mouse_btn_drag)
            layoutParams = LayoutParams(0, LayoutParams.MATCH_PARENT, weight)
        }
        dragLabel = TextView(context).apply {
            text = context.getString(R.string.mouse_btn_drag)
            textSize = 11.5f
            maxLines = 1
            includeFontPadding = false
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            gravity = Gravity.CENTER
        }
        dragLed = View(context)
        dragBtn.addView(dragLabel, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        dragBtn.addView(dragLed, FrameLayout.LayoutParams(design.dp(6), design.dp(6), Gravity.TOP or Gravity.END).apply {
            topMargin = design.dp(6)
            marginEnd = design.dp(6)
        })
        dragBtn.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    v.animate().translationY(design.dpf(1.8f)).scaleX(0.97f).scaleY(0.97f).setDuration(45).start()
                    v.performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    toggleDragLock()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    v.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(90).start()
                    true
                }
                else -> false
            }
        }
        return dragBtn
    }

    private fun toggleDragLock() {
        ensureCursorReady()
        val now = SystemClock.uptimeMillis()
        if (!state.dragLocked) {
            state = state.toggleDragLock()
            dragDownTime = now
            dispatchMouseEvent(now, now, MotionEvent.ACTION_DOWN, MotionEvent.BUTTON_PRIMARY, 0f, 0f)
        } else {
            dispatchMouseEvent(dragDownTime.takeIf { it > 0L } ?: now, now, MotionEvent.ACTION_UP, 0, 0f, 0f)
            dragDownTime = 0L
            state = state.toggleDragLock()
        }
        onCursorChanged(state.x, state.y, state.dragLocked)
        updateVisuals()
    }

    private fun performClick(button: MouseButton) {
        ensureCursorReady()
        if (button == MouseButton.LEFT && state.dragLocked) {
            toggleDragLock()
            return
        }
        val btnState = when (button) {
            MouseButton.LEFT -> MotionEvent.BUTTON_PRIMARY
            MouseButton.MIDDLE -> MotionEvent.BUTTON_TERTIARY
            MouseButton.RIGHT -> MotionEvent.BUTTON_SECONDARY
        }
        val now = SystemClock.uptimeMillis()
        onClickFlash()
        dispatchMouseEvent(now, now, MotionEvent.ACTION_DOWN, btnState, 0f, 0f)
        if (button == MouseButton.LEFT) {
            dispatchMouseEvent(now, now + 18L, MotionEvent.ACTION_UP, 0, 0f, 0f)
        } else {
            dispatchMouseEvent(now, now + 18L, MotionEvent.ACTION_BUTTON_PRESS, btnState, 0f, 0f)
            dispatchMouseEvent(now, now + 24L, MotionEvent.ACTION_BUTTON_RELEASE, btnState, 0f, 0f)
            dispatchMouseEvent(now, now + 30L, MotionEvent.ACTION_UP, 0, 0f, 0f)
        }
    }

    private fun performDoubleClick() {
        performClick(MouseButton.LEFT)
        postDelayed({ performClick(MouseButton.LEFT) }, 65L)
    }

    private fun moveCursor(dx: Float, dy: Float) {
        val (w, h) = viewportSize()
        if (w <= 0 || h <= 0) return
        state = state.moveBy(dx, dy, w.toFloat(), h.toFloat())
        onCursorChanged(state.x, state.y, state.dragLocked)
        if (state.dragLocked) {
            val now = SystemClock.uptimeMillis()
            dispatchMouseEvent(dragDownTime.takeIf { it > 0L } ?: now, now, MotionEvent.ACTION_MOVE, MotionEvent.BUTTON_PRIMARY, 0f, 0f)
        } else {
            emitHover()
        }
    }

    private fun emitHover() {
        val now = SystemClock.uptimeMillis()
        dispatchMouseEvent(now, now, MotionEvent.ACTION_HOVER_MOVE, 0, 0f, 0f)
    }

    private fun emitScroll(vScroll: Float, hScroll: Float = 0f) {
        ensureCursorReady()
        val now = SystemClock.uptimeMillis()
        dispatchMouseEvent(now, now, MotionEvent.ACTION_SCROLL, 0, vScroll, hScroll)
    }

    private fun dispatchMouseEvent(
        downTime: Long,
        eventTime: Long,
        action: Int,
        buttonState: Int,
        vScroll: Float,
        hScroll: Float,
    ) {
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_MOUSE
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            x = state.x
            y = state.y
            pressure = if (action == MotionEvent.ACTION_DOWN || action == MotionEvent.ACTION_MOVE) 1f else 0f
            size = 1f
            setAxisValue(MotionEvent.AXIS_VSCROLL, vScroll)
            setAxisValue(MotionEvent.AXIS_HSCROLL, hScroll)
        })
        val ev = MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            1,
            props,
            coords,
            0,
            buttonState,
            1f,
            1f,
            0,
            0,
            InputDevice.SOURCE_MOUSE,
            0,
        )
        onDispatchMotion(ev)
        ev.recycle()
    }

    private fun updateVisuals() {
        speedBtn.text = state.speed.label
        speedBtn.setTextColor(p.onSurface)
        speedBtn.contentDescription = context.getString(R.string.mouse_speed_cd, state.speed.label)
        speedBtn.background = design.ripple(design.shape(p.alpha(p.onSurface, 0.08f), Shape.SM), design.shape(Color.WHITE, Shape.SM))

        val locked = state.dragLocked
        statusBadge.visibility = if (locked) View.VISIBLE else View.GONE
        dragBtn.background = keycapDrawable(active = locked, accent = false)
        dragLabel.setTextColor(if (locked) p.onPrimary else p.onSurface)
        dragLed.background = if (locked) design.oval(if (p.dark) p.onPrimary else Color.WHITE) else design.oval(p.alpha(p.outline, 0.35f))
    }

    private fun keycapDrawable(active: Boolean, accent: Boolean): Drawable {
        val baseColor = when {
            active -> p.primary
            accent -> if (p.dark) Palette.mix(p.primaryContainer, p.surfaceHigh, 0.35f) else p.primaryContainer
            else -> if (p.dark) p.surfaceHighest else p.surfaceLowest
        }
        val topTint = if (p.dark) Palette.mix(baseColor, Color.WHITE, 0.08f) else Palette.mix(baseColor, Color.WHITE, 0.35f)
        val botTint = Palette.mix(baseColor, Color.BLACK, if (p.dark) 0.14f else 0.04f)
        val skirtColor = Palette.mix(baseColor, Color.BLACK, if (p.dark) 0.55f else 0.24f)
        val strokeColor = if (active || accent) p.primary else p.alpha(p.outlineVariant, 0.9f)
        val r = design.dpf(7f)
        val skirt = GradientDrawable().apply {
            setColor(skirtColor)
            cornerRadius = r
        }
        val face = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(topTint, botTint)).apply {
            cornerRadius = r
            setStroke(design.dp(1).coerceAtLeast(1), strokeColor)
        }
        return LayerDrawable(arrayOf(skirt, face)).apply {
            setLayerInset(1, 0, 0, 0, design.dp(2).coerceAtLeast(2))
        }
    }

    override fun onDetachedFromWindow() {
        releaseActiveDrag()
        super.onDetachedFromWindow()
    }

    /** Multi-touch trackpad surface with dot matrix aesthetic and glowing touch feedback. */
    @SuppressLint("ClickableViewAccessibility")
    private inner class TrackpadSurface(ctx: Context) : View(ctx) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = design.dpf(11f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        private val touchPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

        private var touchX = -1f
        private var touchY = -1f
        private var downTime = 0L
        private var lastX = 0f
        private var lastY = 0f
        private var totalMove = 0f
        private var maxPointers = 0
        private var lastTapMs = 0L
        private val tapSlop = design.dpf(10f)
        private val hint = ctx.getString(R.string.mouse_trackpad_hint)

        init {
            isClickable = true
            isFocusable = false
            contentDescription = ctx.getString(R.string.mouse_trackpad_cd)
        }

        override fun onDraw(canvas: Canvas) {
            val r = design.dpf(10f)
            val padColor = if (p.dark) Palette.mix(p.surfaceLow, Color.BLACK, 0.2f) else Palette.mix(p.surfaceLowest, p.surfaceContainer, 0.35f)
            bgPaint.color = padColor
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, bgPaint)

            strokePaint.color = p.alpha(if (state.dragLocked) p.primary else p.outlineVariant, if (state.dragLocked) 0.9f else 0.7f)
            strokePaint.strokeWidth = design.dpf(if (state.dragLocked) 1.5f else 1f)
            canvas.drawRoundRect(strokePaint.strokeWidth, strokePaint.strokeWidth, width - strokePaint.strokeWidth, height - strokePaint.strokeWidth, r, r, strokePaint)

            dotPaint.color = p.alpha(p.onSurface, if (p.dark) 0.11f else 0.09f)
            val step = design.dpf(18f)
            var y = step
            while (y < height - step * 0.5f) {
                var x = step
                while (x < width - step * 0.5f) {
                    canvas.drawCircle(x, y, design.dpf(1.2f), dotPaint)
                    x += step
                }
                y += step
            }

            textPaint.color = p.alpha(p.onSurfaceVariant, 0.65f)
            canvas.drawText(hint, width * 0.5f, height - design.dpf(10f), textPaint)

            if (touchX >= 0f && touchY >= 0f) {
                touchPaint.color = p.alpha(p.primary, 0.22f)
                canvas.drawCircle(touchX, touchY, design.dpf(26f), touchPaint)
                touchPaint.color = p.alpha(p.primary, 0.6f)
                canvas.drawCircle(touchX, touchY, design.dpf(7f), touchPaint)
            }
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    ensureCursorReady()
                    downTime = SystemClock.uptimeMillis()
                    lastX = ev.x
                    lastY = ev.y
                    touchX = ev.x
                    touchY = ev.y
                    totalMove = 0f
                    maxPointers = 1
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_POINTER_DOWN -> {
                    if (ev.pointerCount > maxPointers) maxPointers = ev.pointerCount
                    lastX = avgX(ev)
                    lastY = avgY(ev)
                    touchX = lastX
                    touchY = lastY
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val cx = avgX(ev)
                    val cy = avgY(ev)
                    val dx = cx - lastX
                    val dy = cy - lastY
                    lastX = cx
                    lastY = cy
                    touchX = cx
                    touchY = cy
                    totalMove += hypot(dx, dy)
                    if (ev.pointerCount >= 2) {
                        val vs = VirtualMouseCore.scrollTicks(dy)
                        val hs = VirtualMouseCore.scrollTicks(-dx)
                        if (vs != 0f || hs != 0f) emitScroll(vs, hs)
                    } else {
                        moveCursor(dx, dy)
                    }
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_UP -> {
                    val dur = SystemClock.uptimeMillis() - downTime
                    touchX = -1f
                    touchY = -1f
                    invalidate()
                    if (maxPointers >= 2 && VirtualMouseCore.isTap(dur, totalMove, tapSlop * 1.6f, VirtualMouseCore.TWO_FINGER_TAP_MAX_MS)) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        performClick(MouseButton.RIGHT)
                    } else if (maxPointers == 1 && VirtualMouseCore.isTap(dur, totalMove, tapSlop)) {
                        val now = SystemClock.uptimeMillis()
                        performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                        if (now - lastTapMs <= 280L) {
                            lastTapMs = 0L
                            performDoubleClick()
                        } else {
                            lastTapMs = now
                            performClick(MouseButton.LEFT)
                        }
                    }
                    return true
                }
                MotionEvent.ACTION_CANCEL -> {
                    touchX = -1f
                    touchY = -1f
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }

        private fun avgX(ev: MotionEvent): Float {
            var sum = 0f
            for (i in 0 until ev.pointerCount) sum += ev.getX(i)
            return sum / ev.pointerCount.coerceAtLeast(1)
        }

        private fun avgY(ev: MotionEvent): Float {
            var sum = 0f
            for (i in 0 until ev.pointerCount) sum += ev.getY(i)
            return sum / ev.pointerCount.coerceAtLeast(1)
        }
    }

    /** Dedicated vertical scroll strip on the right edge for effortless 1-finger scrolling. */
    @SuppressLint("ClickableViewAccessibility")
    private inner class ScrollStripView(ctx: Context) : View(ctx) {
        private val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        private val tickPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            strokeWidth = design.dpf(1.5f)
            strokeCap = Paint.Cap.ROUND
        }
        private val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            textSize = design.dpf(12f)
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        }
        private var lastY = 0f
        private var active = false

        init {
            isClickable = true
            isFocusable = false
            contentDescription = ctx.getString(R.string.mouse_scroll_strip_cd)
        }

        override fun onDraw(canvas: Canvas) {
            val r = design.dpf(10f)
            bgPaint.color = if (active) p.alpha(p.primaryContainer, 0.7f) else if (p.dark) p.surfaceLow else p.surfaceContainer
            canvas.drawRoundRect(0f, 0f, width.toFloat(), height.toFloat(), r, r, bgPaint)
            strokePaint.color = p.alpha(if (active) p.primary else p.outlineVariant, 0.75f)
            strokePaint.strokeWidth = design.dpf(1f)
            canvas.drawRoundRect(1f, 1f, width - 1f, height - 1f, r, r, strokePaint)

            textPaint.color = if (active) p.primary else p.onSurfaceVariant
            canvas.drawText("↑", width * 0.5f, design.dpf(18f), textPaint)
            canvas.drawText("↓", width * 0.5f, height - design.dpf(9f), textPaint)

            tickPaint.color = p.alpha(if (active) p.primary else p.onSurfaceVariant, 0.55f)
            val cx = width * 0.5f
            val mid = height * 0.5f
            for (k in -3..3) {
                val yy = mid + k * design.dpf(11f)
                val half = if (k == 0) design.dpf(9f) else design.dpf(6f)
                canvas.drawLine(cx - half, yy, cx + half, yy, tickPaint)
            }
        }

        override fun onTouchEvent(ev: MotionEvent): Boolean {
            parent?.requestDisallowInterceptTouchEvent(true)
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    ensureCursorReady()
                    lastY = ev.y
                    active = true
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    invalidate()
                    return true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dy = ev.y - lastY
                    lastY = ev.y
                    val ticks = VirtualMouseCore.scrollTicks(dy, stepPx = design.dpf(16f))
                    if (ticks != 0f) emitScroll(ticks)
                    return true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    active = false
                    invalidate()
                    return true
                }
            }
            return super.onTouchEvent(ev)
        }
    }
}

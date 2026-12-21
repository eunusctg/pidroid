package dev.homedroid

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Tactile native 104-key computer keyboard panel styled with piDroid's [Palette].
 * Dispatches real Android [KeyEvent]s (and [KeyCharacterMap] events for text/paste),
 * so it works seamlessly with xterm.js SSH terminals and HTML form inputs without any JS bridge.
 */
@SuppressLint("ViewConstructor")
class PcKeyboardView(
    ctx: Context,
    private val design: MobileUi,
    private val onDispatchEvent: (KeyEvent) -> Unit,
    private val onPasteRequested: () -> String?,
    private val onClose: () -> Unit,
    private val onSwitchToMouse: (() -> Unit)? = null,
) : LinearLayout(ctx) {

    private val p = design.p
    private val handler = Handler(Looper.getMainLooper())
    private val charMap: KeyCharacterMap by lazy { KeyCharacterMap.load(KeyCharacterMap.VIRTUAL_KEYBOARD) }

    private var mode: PcKeyboardMode =
        if (ctx.resources.configuration.screenWidthDp >= 600) PcKeyboardMode.FULL else PcKeyboardMode.COMPACT
    private var state = PcKeyboardState()

    private val tabViews = linkedMapOf<PcKeyboardMode, TextView>()
    private val keyHolders = mutableListOf<KeyHolder>()
    private lateinit var badgeView: TextView
    private val bodyContainer = FrameLayout(ctx)

    private data class KeyHolder(
        val key: PcKey,
        val frame: FrameLayout,
        val main: TextView,
        val sub: TextView?,
        val led: View?,
    )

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
        setPadding(design.dp(3), design.dp(3), design.dp(3), design.dp(5))

        addView(buildToolbar())
        addView(bodyContainer, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        renderKeys()
    }

    private fun buildToolbar(): View {
        val bar = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = design.dp(48)
            setPadding(design.dp(2), 0, design.dp(2), design.dp(2))
        }
        val tabScroll = HorizontalScrollView(context).apply {
            isHorizontalScrollBarEnabled = false
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        val tabsRow = LinearLayout(context).apply {
            orientation = HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val modes = listOf(
            PcKeyboardMode.COMPACT to context.getString(R.string.kb_tab_compact),
            PcKeyboardMode.FULL to context.getString(R.string.kb_tab_full),
            PcKeyboardMode.NAV_FN to context.getString(R.string.kb_tab_nav_fn),
            PcKeyboardMode.NUMPAD to context.getString(R.string.kb_tab_numpad),
        )
        for ((m, label) in modes) {
            val tv = TextView(context).apply {
                text = label
                textSize = 11.5f
                typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
                gravity = Gravity.CENTER
                minHeight = design.dp(36)
                setPadding(design.dp(10), design.dp(4), design.dp(10), design.dp(4))
                contentDescription = label
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    if (mode != m) {
                        performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                        mode = m
                        renderTabs()
                        renderKeys()
                    }
                }
            }
            tabViews[m] = tv
            tabsRow.addView(tv, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
                marginEnd = design.dp(4)
            })
        }
        tabScroll.addView(tabsRow)
        bar.addView(tabScroll, LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f))

        badgeView = TextView(context).apply {
            textSize = 10f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(p.onPrimaryContainer)
            background = design.shape(p.primaryContainer, Shape.XS)
            setPadding(design.dp(6), design.dp(2), design.dp(6), design.dp(2))
            visibility = View.GONE
            maxLines = 1
        }
        bar.addView(badgeView, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT).apply {
            marginStart = design.dp(4)
            marginEnd = design.dp(2)
        })

        if (onSwitchToMouse != null) {
            val mouseSwitchBtn = FrameLayout(context).apply {
                minimumWidth = design.dp(48)
                minimumHeight = design.dp(48)
                contentDescription = context.getString(R.string.kb_switch_mouse)
                isClickable = true
                isFocusable = true
                background = design.ripple(null, design.oval(Color.WHITE))
                addView(IconView(context, Icon.Mouse, p.onSurfaceVariant),
                    FrameLayout.LayoutParams(design.dp(20), design.dp(20), Gravity.CENTER))
                setOnClickListener {
                    performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                    onSwitchToMouse.invoke()
                }
            }
            bar.addView(mouseSwitchBtn, LayoutParams(design.dp(48), design.dp(48)))
        }

        val closeBtn = FrameLayout(context).apply {
            minimumWidth = design.dp(48)
            minimumHeight = design.dp(48)
            contentDescription = context.getString(R.string.kb_close)
            isClickable = true
            isFocusable = true
            background = design.ripple(null, design.oval(Color.WHITE))
            val icon = IconView(context, Icon.ChevronDown, p.onSurfaceVariant)
            addView(icon, FrameLayout.LayoutParams(design.dp(20), design.dp(20), Gravity.CENTER))
            setOnClickListener {
                performHapticFeedback(HapticFeedbackConstants.CLOCK_TICK)
                onClose()
            }
        }
        bar.addView(closeBtn, LayoutParams(design.dp(48), design.dp(48)))
        renderTabs()
        return bar
    }

    private fun renderTabs() {
        for ((m, tv) in tabViews) {
            val active = m == mode
            tv.setTextColor(if (active) p.onPrimary else p.onSurfaceVariant)
            val fill = if (active) p.primary else p.alpha(p.onSurface, 0.06f)
            val cap = design.shape(fill, Shape.SM)
            tv.background = design.ripple(cap, design.shape(Color.WHITE, Shape.SM))
        }
    }

    private fun renderKeys() {
        keyHolders.clear()
        bodyContainer.removeAllViews()
        val rows = PcKeyboardCore.rows(mode)
        val column = LinearLayout(context).apply {
            orientation = VERTICAL
        }
        val rowHeightDp = when (mode) {
            PcKeyboardMode.FULL -> 36
            PcKeyboardMode.COMPACT -> 38
            PcKeyboardMode.NAV_FN -> 38
            PcKeyboardMode.NUMPAD -> 44
        }
        val needsScroll = mode == PcKeyboardMode.FULL && context.resources.configuration.screenWidthDp < 760
        val minRowWidth = if (needsScroll) design.dp(740) else LayoutParams.MATCH_PARENT

        for (row in rows) {
            val rowView = LinearLayout(context).apply {
                orientation = HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }
            for (key in row) {
                val holder = createKeyView(key, rowHeightDp)
                keyHolders += holder
                val lp = if (needsScroll) {
                    val unitPx = design.dpf(39f)
                    LayoutParams((unitPx * key.weight).toInt().coerceAtLeast(design.dp(34)), design.dp(rowHeightDp))
                } else {
                    LayoutParams(0, design.dp(rowHeightDp), key.weight)
                }
                lp.setMargins(design.dp(1), design.dp(2), design.dp(1), design.dp(2))
                rowView.addView(holder.frame, lp)
            }
            column.addView(rowView, LayoutParams(minRowWidth, LayoutParams.WRAP_CONTENT))
        }

        if (needsScroll) {
            val hScroll = HorizontalScrollView(context).apply {
                isHorizontalScrollBarEnabled = true
                isFillViewport = true
                overScrollMode = View.OVER_SCROLL_IF_CONTENT_SCROLLS
                addView(column, LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT))
            }
            bodyContainer.addView(hScroll, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        } else {
            bodyContainer.addView(column, FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
        updateKeyVisuals()
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun createKeyView(key: PcKey, rowHeightDp: Int): KeyHolder {
        val frame = FrameLayout(context).apply {
            isClickable = true
            isFocusable = false // Never steal focus away from the WebView terminal/input!
            contentDescription = accessibleName(key)
        }
        val main = TextView(context).apply {
            gravity = Gravity.CENTER
            includeFontPadding = false
            maxLines = 1
            textSize = when {
                mode == PcKeyboardMode.FULL && key.label.length >= 4 -> 9.5f
                mode == PcKeyboardMode.FULL -> 12f
                key.label.length >= 5 -> 10.5f
                key.role == PcKeyRole.SPACE -> 11f
                else -> 13f
            }
            typeface = when {
                key.role == PcKeyRole.COMBO -> Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                key.role in setOf(PcKeyRole.MODIFIER, PcKeyRole.LOCK, PcKeyRole.ACTION, PcKeyRole.FN, PcKeyRole.NAV) ->
                    Typeface.create("sans-serif-medium", Typeface.NORMAL)
                else -> Typeface.create("sans-serif", Typeface.NORMAL)
            }
        }
        val sub: TextView? = if (key.subLabel != null) {
            TextView(context).apply {
                includeFontPadding = false
                maxLines = 1
                textSize = if (mode == PcKeyboardMode.NUMPAD) 8.5f else 8f
                gravity = if (key.role == PcKeyRole.COMBO) Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL else Gravity.TOP or Gravity.END
                if (key.role != PcKeyRole.COMBO) {
                    setPadding(0, design.dp(2), design.dp(3), 0)
                } else {
                    setPadding(0, 0, 0, design.dp(2))
                }
            }
        } else null

        val hasLed = key.modifier != null || key.id == PcKeyId.CAPS_LOCK || key.id == PcKeyId.NUM_LOCK
        val led: View? = if (hasLed) {
            View(context).apply {
                background = design.oval(Color.TRANSPARENT)
            }
        } else null

        val mainLp = FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER)
        if (key.role == PcKeyRole.COMBO) mainLp.bottomMargin = design.dp(8)
        else if (sub != null && mode == PcKeyboardMode.NUMPAD) mainLp.bottomMargin = design.dp(7)
        else if (sub != null && rowHeightDp >= 36) mainLp.topMargin = design.dp(4)
        frame.addView(main, mainLp)
        if (sub != null) {
            val lp = if (key.role == PcKeyRole.COMBO || mode == PcKeyboardMode.NUMPAD) {
                FrameLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = design.dp(2)
                }
            } else {
                FrameLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT, Gravity.TOP or Gravity.END)
            }
            frame.addView(sub, lp)
        }
        if (led != null) {
            frame.addView(led, FrameLayout.LayoutParams(design.dp(5), design.dp(5), Gravity.TOP or Gravity.END).apply {
                topMargin = design.dp(4)
                marginEnd = design.dp(4)
            })
        }

        // Tactile press dip, auto-repeat (arrows/backspace/del/space), and long-press lock (modifiers).
        var repeating = false
        var longPressed = false
        val repeatTask = object : Runnable {
            override fun run() {
                if (!repeating) return
                triggerKey(key)
                handler.postDelayed(this, 55L)
            }
        }
        val longPressTask = Runnable {
            if (key.modifier != null) {
                longPressed = true
                frame.performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
                state = PcKeyboardCore.longPress(key, state)
                updateKeyVisuals()
            }
        }

        frame.setOnTouchListener { v, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    longPressed = false
                    repeating = false
                    v.parent?.let { if (key.repeatable) it.requestDisallowInterceptTouchEvent(true) }
                    v.animate().translationY(design.dpf(1.8f)).scaleX(0.96f).scaleY(0.96f).setDuration(45).start()
                    v.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
                    if (key.modifier != null) {
                        handler.postDelayed(longPressTask, 420L)
                    } else {
                        triggerKey(key)
                        if (key.repeatable) {
                            repeating = true
                            handler.postDelayed(repeatTask, 400L)
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    handler.removeCallbacks(repeatTask)
                    handler.removeCallbacks(longPressTask)
                    repeating = false
                    v.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(90).start()
                    if (key.modifier != null && !longPressed) {
                        triggerKey(key)
                    }
                    true
                }
                MotionEvent.ACTION_CANCEL -> {
                    handler.removeCallbacks(repeatTask)
                    handler.removeCallbacks(longPressTask)
                    repeating = false
                    v.animate().translationY(0f).scaleX(1f).scaleY(1f).setDuration(90).start()
                    true
                }
                else -> false
            }
        }

        return KeyHolder(key, frame, main, sub, led)
    }

    private fun triggerKey(key: PcKey) {
        val (action, nextState) = PcKeyboardCore.press(key, state)
        state = nextState
        when (action) {
            is PcKeyAction.Text -> emitText(action.text)
            is PcKeyAction.Key -> emitKey(action)
            PcKeyAction.Paste -> {
                val raw = onPasteRequested().orEmpty()
                if (raw.isNotEmpty()) emitText(PcKeyboardCore.sanitizePaste(raw))
            }
            PcKeyAction.None -> Unit
        }
        updateKeyVisuals()
    }

    private fun emitText(text: String) {
        val chunk = StringBuilder()
        fun flushChunk() {
            if (chunk.isEmpty()) return
            val chars = chunk.toString().toCharArray()
            chunk.setLength(0)
            val events = charMap.getEvents(chars)
            if (events != null) {
                for (ev in events) onDispatchEvent(ev)
            } else {
                // Fallback for non-ASCII / Unicode characters not in VIRTUAL_KEYBOARD map.
                val now = SystemClock.uptimeMillis()
                onDispatchEvent(KeyEvent(now, String(chars), KeyCharacterMap.VIRTUAL_KEYBOARD, 0))
            }
        }
        for (c in text) {
            when (c) {
                '\n' -> {
                    flushChunk()
                    emitKey(PcKeyAction.Key(PcKeyId.ENTER))
                }
                '\t' -> {
                    flushChunk()
                    emitKey(PcKeyAction.Key(PcKeyId.TAB))
                }
                else -> chunk.append(c)
            }
        }
        flushChunk()
    }

    private fun emitKey(action: PcKeyAction.Key) {
        val code = androidKeyCode(action.keyId) ?: return
        var meta = 0
        if (action.ctrl) meta = meta or KeyEvent.META_CTRL_ON or KeyEvent.META_CTRL_LEFT_ON
        if (action.alt) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_LEFT_ON
        if (action.shift) meta = meta or KeyEvent.META_SHIFT_ON or KeyEvent.META_SHIFT_LEFT_ON
        if (action.meta) meta = meta or KeyEvent.META_META_ON or KeyEvent.META_META_LEFT_ON
        if (action.altGr) meta = meta or KeyEvent.META_ALT_ON or KeyEvent.META_ALT_RIGHT_ON
        if (state.capsLock) meta = meta or KeyEvent.META_CAPS_LOCK_ON
        if (state.numLock) meta = meta or KeyEvent.META_NUM_LOCK_ON
        val now = SystemClock.uptimeMillis()
        onDispatchEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0))
        onDispatchEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, code, 0, meta, KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0))
    }

    private fun updateKeyVisuals() {
        val badges = state.activeBadges
        if (badges.isEmpty()) {
            badgeView.visibility = View.GONE
        } else {
            badgeView.text = badges.joinToString(" ")
            badgeView.visibility = View.VISIBLE
        }
        for (h in keyHolders) {
            val k = h.key
            h.main.text = PcKeyboardCore.displayLabel(k, state)
            h.sub?.text = PcKeyboardCore.displaySubLabel(k, state).orEmpty()

            val modState = k.modifier?.let { state.stateOf(it) }
            val lockedToggle = (k.id == PcKeyId.CAPS_LOCK && state.capsLock) ||
                (k.id == PcKeyId.NUM_LOCK && state.numLock)
            val isLocked = modState == ModState.LOCKED || lockedToggle
            val isOneShot = modState == ModState.ONESHOT

            h.frame.background = keycapDrawable(k.role, isOneShot, isLocked)
            val fg = when {
                isLocked -> p.onPrimary
                isOneShot -> p.onPrimaryContainer
                k.id == PcKeyId.ENTER || k.id == PcKeyId.NUMPAD_ENTER -> p.onPrimaryContainer
                k.role == PcKeyRole.COMBO -> p.primary
                k.role in setOf(PcKeyRole.MODIFIER, PcKeyRole.LOCK, PcKeyRole.ACTION, PcKeyRole.FN, PcKeyRole.NAV) ->
                    p.onSurface
                else -> p.onSurface
            }
            h.main.setTextColor(fg)
            h.sub?.setTextColor(when {
                isLocked -> p.alpha(p.onPrimary, 0.85f)
                isOneShot -> p.alpha(p.onPrimaryContainer, 0.8f)
                k.role == PcKeyRole.COMBO -> p.onSurfaceVariant
                else -> p.alpha(p.onSurfaceVariant, 0.8f)
            })
            h.led?.background = when {
                isLocked -> design.oval(if (p.dark) p.onPrimary else Color.WHITE)
                isOneShot -> design.oval(p.primary)
                else -> design.oval(p.alpha(p.outline, 0.35f))
            }
        }
    }

    /** Builds a 3D mechanical keycap with a bottom shadow skirt and subtle top sheen gradient. */
    private fun keycapDrawable(role: PcKeyRole, oneShot: Boolean, locked: Boolean): Drawable {
        val baseColor = when {
            locked -> p.primary
            oneShot -> p.primaryContainer
            role == PcKeyRole.COMBO -> if (p.dark) Palette.mix(p.primaryContainer, p.surfaceHigh, 0.55f) else Palette.mix(p.primaryContainer, p.surfaceLowest, 0.55f)
            role in setOf(PcKeyRole.MODIFIER, PcKeyRole.LOCK, PcKeyRole.ACTION, PcKeyRole.FN, PcKeyRole.NAV) ->
                if (p.dark) p.surfaceLow else Palette.mix(p.surfaceContainer, p.surfaceHigh, 0.5f)
            else -> if (p.dark) p.surfaceHighest else p.surfaceLowest
        }
        val topTint = if (p.dark) Palette.mix(baseColor, Color.WHITE, 0.08f) else Palette.mix(baseColor, Color.WHITE, 0.35f)
        val botTint = Palette.mix(baseColor, Color.BLACK, if (p.dark) 0.14f else 0.04f)
        val skirtColor = Palette.mix(baseColor, Color.BLACK, if (p.dark) 0.55f else 0.24f)
        val strokeColor = when {
            locked -> p.primary
            oneShot -> p.primary
            else -> p.alpha(p.outlineVariant, if (p.dark) 0.85f else 0.9f)
        }
        val r = design.dpf(6f)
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

    private fun accessibleName(key: PcKey): String = when (key.id) {
        PcKeyId.BACKSPACE -> context.getString(R.string.kb_key_backspace)
        PcKeyId.ENTER, PcKeyId.NUMPAD_ENTER -> context.getString(R.string.kb_key_enter)
        PcKeyId.SPACE -> context.getString(R.string.kb_key_space)
        PcKeyId.ARROW_UP -> context.getString(R.string.kb_key_up)
        PcKeyId.ARROW_DOWN -> context.getString(R.string.kb_key_down)
        PcKeyId.ARROW_LEFT -> context.getString(R.string.kb_key_left)
        PcKeyId.ARROW_RIGHT -> context.getString(R.string.kb_key_right)
        PcKeyId.SHIFT_LEFT, PcKeyId.SHIFT_RIGHT -> context.getString(R.string.kb_key_shift)
        PcKeyId.PASTE -> context.getString(R.string.kb_key_paste)
        else -> key.subLabel?.let { "${key.label} $it" } ?: key.label
    }

    override fun onDetachedFromWindow() {
        handler.removeCallbacksAndMessages(null)
        super.onDetachedFromWindow()
    }

    private fun androidKeyCode(id: PcKeyId): Int? = when (id) {
        PcKeyId.ESC -> KeyEvent.KEYCODE_ESCAPE
        PcKeyId.F1 -> KeyEvent.KEYCODE_F1
        PcKeyId.F2 -> KeyEvent.KEYCODE_F2
        PcKeyId.F3 -> KeyEvent.KEYCODE_F3
        PcKeyId.F4 -> KeyEvent.KEYCODE_F4
        PcKeyId.F5 -> KeyEvent.KEYCODE_F5
        PcKeyId.F6 -> KeyEvent.KEYCODE_F6
        PcKeyId.F7 -> KeyEvent.KEYCODE_F7
        PcKeyId.F8 -> KeyEvent.KEYCODE_F8
        PcKeyId.F9 -> KeyEvent.KEYCODE_F9
        PcKeyId.F10 -> KeyEvent.KEYCODE_F10
        PcKeyId.F11 -> KeyEvent.KEYCODE_F11
        PcKeyId.F12 -> KeyEvent.KEYCODE_F12
        PcKeyId.PRINT_SCREEN -> KeyEvent.KEYCODE_SYSRQ
        PcKeyId.SCROLL_LOCK -> KeyEvent.KEYCODE_SCROLL_LOCK
        PcKeyId.PAUSE_BREAK -> KeyEvent.KEYCODE_BREAK
        PcKeyId.GRAVE -> KeyEvent.KEYCODE_GRAVE
        PcKeyId.DIGIT_1 -> KeyEvent.KEYCODE_1
        PcKeyId.DIGIT_2 -> KeyEvent.KEYCODE_2
        PcKeyId.DIGIT_3 -> KeyEvent.KEYCODE_3
        PcKeyId.DIGIT_4 -> KeyEvent.KEYCODE_4
        PcKeyId.DIGIT_5 -> KeyEvent.KEYCODE_5
        PcKeyId.DIGIT_6 -> KeyEvent.KEYCODE_6
        PcKeyId.DIGIT_7 -> KeyEvent.KEYCODE_7
        PcKeyId.DIGIT_8 -> KeyEvent.KEYCODE_8
        PcKeyId.DIGIT_9 -> KeyEvent.KEYCODE_9
        PcKeyId.DIGIT_0 -> KeyEvent.KEYCODE_0
        PcKeyId.MINUS -> KeyEvent.KEYCODE_MINUS
        PcKeyId.EQUALS -> KeyEvent.KEYCODE_EQUALS
        PcKeyId.BACKSPACE -> KeyEvent.KEYCODE_DEL
        PcKeyId.LEFT_BRACKET -> KeyEvent.KEYCODE_LEFT_BRACKET
        PcKeyId.RIGHT_BRACKET -> KeyEvent.KEYCODE_RIGHT_BRACKET
        PcKeyId.BACKSLASH -> KeyEvent.KEYCODE_BACKSLASH
        PcKeyId.SEMICOLON -> KeyEvent.KEYCODE_SEMICOLON
        PcKeyId.APOSTROPHE -> KeyEvent.KEYCODE_APOSTROPHE
        PcKeyId.COMMA -> KeyEvent.KEYCODE_COMMA
        PcKeyId.PERIOD -> KeyEvent.KEYCODE_PERIOD
        PcKeyId.SLASH -> KeyEvent.KEYCODE_SLASH
        PcKeyId.A -> KeyEvent.KEYCODE_A
        PcKeyId.B -> KeyEvent.KEYCODE_B
        PcKeyId.C -> KeyEvent.KEYCODE_C
        PcKeyId.D -> KeyEvent.KEYCODE_D
        PcKeyId.E -> KeyEvent.KEYCODE_E
        PcKeyId.F -> KeyEvent.KEYCODE_F
        PcKeyId.G -> KeyEvent.KEYCODE_G
        PcKeyId.H -> KeyEvent.KEYCODE_H
        PcKeyId.I -> KeyEvent.KEYCODE_I
        PcKeyId.J -> KeyEvent.KEYCODE_J
        PcKeyId.K -> KeyEvent.KEYCODE_K
        PcKeyId.L -> KeyEvent.KEYCODE_L
        PcKeyId.M -> KeyEvent.KEYCODE_M
        PcKeyId.N -> KeyEvent.KEYCODE_N
        PcKeyId.O -> KeyEvent.KEYCODE_O
        PcKeyId.P -> KeyEvent.KEYCODE_P
        PcKeyId.Q -> KeyEvent.KEYCODE_Q
        PcKeyId.R -> KeyEvent.KEYCODE_R
        PcKeyId.S -> KeyEvent.KEYCODE_S
        PcKeyId.T -> KeyEvent.KEYCODE_T
        PcKeyId.U -> KeyEvent.KEYCODE_U
        PcKeyId.V -> KeyEvent.KEYCODE_V
        PcKeyId.W -> KeyEvent.KEYCODE_W
        PcKeyId.X -> KeyEvent.KEYCODE_X
        PcKeyId.Y -> KeyEvent.KEYCODE_Y
        PcKeyId.Z -> KeyEvent.KEYCODE_Z
        PcKeyId.TAB -> KeyEvent.KEYCODE_TAB
        PcKeyId.CAPS_LOCK -> KeyEvent.KEYCODE_CAPS_LOCK
        PcKeyId.ENTER -> KeyEvent.KEYCODE_ENTER
        PcKeyId.SPACE -> KeyEvent.KEYCODE_SPACE
        PcKeyId.INSERT -> KeyEvent.KEYCODE_INSERT
        PcKeyId.DELETE -> KeyEvent.KEYCODE_FORWARD_DEL
        PcKeyId.HOME -> KeyEvent.KEYCODE_MOVE_HOME
        PcKeyId.END -> KeyEvent.KEYCODE_MOVE_END
        PcKeyId.PAGE_UP -> KeyEvent.KEYCODE_PAGE_UP
        PcKeyId.PAGE_DOWN -> KeyEvent.KEYCODE_PAGE_DOWN
        PcKeyId.ARROW_UP -> KeyEvent.KEYCODE_DPAD_UP
        PcKeyId.ARROW_DOWN -> KeyEvent.KEYCODE_DPAD_DOWN
        PcKeyId.ARROW_LEFT -> KeyEvent.KEYCODE_DPAD_LEFT
        PcKeyId.ARROW_RIGHT -> KeyEvent.KEYCODE_DPAD_RIGHT
        PcKeyId.CTRL_LEFT -> KeyEvent.KEYCODE_CTRL_LEFT
        PcKeyId.CTRL_RIGHT -> KeyEvent.KEYCODE_CTRL_RIGHT
        PcKeyId.ALT_LEFT -> KeyEvent.KEYCODE_ALT_LEFT
        PcKeyId.ALT_GR -> KeyEvent.KEYCODE_ALT_RIGHT
        PcKeyId.SHIFT_LEFT -> KeyEvent.KEYCODE_SHIFT_LEFT
        PcKeyId.SHIFT_RIGHT -> KeyEvent.KEYCODE_SHIFT_RIGHT
        PcKeyId.META_LEFT -> KeyEvent.KEYCODE_META_LEFT
        PcKeyId.MENU -> KeyEvent.KEYCODE_MENU
        PcKeyId.NUM_LOCK -> KeyEvent.KEYCODE_NUM_LOCK
        PcKeyId.NUMPAD_DIV -> KeyEvent.KEYCODE_NUMPAD_DIVIDE
        PcKeyId.NUMPAD_MUL -> KeyEvent.KEYCODE_NUMPAD_MULTIPLY
        PcKeyId.NUMPAD_SUB -> KeyEvent.KEYCODE_NUMPAD_SUBTRACT
        PcKeyId.NUMPAD_ADD -> KeyEvent.KEYCODE_NUMPAD_ADD
        PcKeyId.NUMPAD_ENTER -> KeyEvent.KEYCODE_NUMPAD_ENTER
        PcKeyId.NUMPAD_DOT -> KeyEvent.KEYCODE_NUMPAD_DOT
        PcKeyId.NUMPAD_0 -> KeyEvent.KEYCODE_NUMPAD_0
        PcKeyId.NUMPAD_1 -> KeyEvent.KEYCODE_NUMPAD_1
        PcKeyId.NUMPAD_2 -> KeyEvent.KEYCODE_NUMPAD_2
        PcKeyId.NUMPAD_3 -> KeyEvent.KEYCODE_NUMPAD_3
        PcKeyId.NUMPAD_4 -> KeyEvent.KEYCODE_NUMPAD_4
        PcKeyId.NUMPAD_5 -> KeyEvent.KEYCODE_NUMPAD_5
        PcKeyId.NUMPAD_6 -> KeyEvent.KEYCODE_NUMPAD_6
        PcKeyId.NUMPAD_7 -> KeyEvent.KEYCODE_NUMPAD_7
        PcKeyId.NUMPAD_8 -> KeyEvent.KEYCODE_NUMPAD_8
        PcKeyId.NUMPAD_9 -> KeyEvent.KEYCODE_NUMPAD_9
        else -> null
    }
}

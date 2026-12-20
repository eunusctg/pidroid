package dev.homedroid

/**
 * Pure Kotlin state machine, layouts, and key resolution logic for piDroid's built-in
 * 104-key computer keyboard. Zero Android imports so it is directly JVM unit-tested.
 */
enum class PcKeyboardMode { FULL, COMPACT, NAV_FN, NUMPAD }

enum class ModState {
    OFF,
    ONESHOT,
    LOCKED;

    val active: Boolean get() = this != OFF

    fun nextTap(): ModState = when (this) {
        OFF -> ONESHOT
        ONESHOT -> LOCKED
        LOCKED -> OFF
    }

    fun nextLongPress(): ModState = if (this == LOCKED) OFF else LOCKED

    fun afterKey(): ModState = if (this == ONESHOT) OFF else this
}

enum class PcModifier { CTRL, ALT, SHIFT, META, ALT_GR }

enum class PcKeyRole { NORMAL, MODIFIER, LOCK, ACTION, NAV, FN, COMBO, SPACE }

enum class PcKeyId {
    // Function & system row
    ESC, F1, F2, F3, F4, F5, F6, F7, F8, F9, F10, F11, F12,
    PRINT_SCREEN, SCROLL_LOCK, PAUSE_BREAK,

    // Numbers & symbols
    GRAVE, DIGIT_1, DIGIT_2, DIGIT_3, DIGIT_4, DIGIT_5, DIGIT_6, DIGIT_7, DIGIT_8, DIGIT_9, DIGIT_0,
    MINUS, EQUALS, BACKSPACE,
    LEFT_BRACKET, RIGHT_BRACKET, BACKSLASH,
    SEMICOLON, APOSTROPHE, COMMA, PERIOD, SLASH,

    // Letters
    A, B, C, D, E, F, G, H, I, J, K, L, M,
    N, O, P, Q, R, S, T, U, V, W, X, Y, Z,

    // Control & editing
    TAB, CAPS_LOCK, ENTER, SPACE,
    INSERT, DELETE, HOME, END, PAGE_UP, PAGE_DOWN,
    ARROW_UP, ARROW_DOWN, ARROW_LEFT, ARROW_RIGHT,

    // Modifiers & system keys
    CTRL_LEFT, CTRL_RIGHT, ALT_LEFT, ALT_GR, SHIFT_LEFT, SHIFT_RIGHT, META_LEFT, MENU,

    // Numpad
    NUM_LOCK, NUMPAD_DIV, NUMPAD_MUL, NUMPAD_SUB, NUMPAD_ADD, NUMPAD_ENTER, NUMPAD_DOT,
    NUMPAD_0, NUMPAD_1, NUMPAD_2, NUMPAD_3, NUMPAD_4, NUMPAD_5, NUMPAD_6, NUMPAD_7, NUMPAD_8, NUMPAD_9,

    // 1-tap terminal shortcuts & clipboard
    COMBO_CTRL_C, COMBO_CTRL_D, COMBO_CTRL_Z, COMBO_CTRL_L,
    COMBO_CTRL_A, COMBO_CTRL_E, COMBO_CTRL_R, COMBO_CTRL_W,
    COMBO_CTRL_U, COMBO_CTRL_K, COMBO_CTRL_X,
    PASTE,
}

data class PcKey(
    val id: PcKeyId,
    val label: String,
    val subLabel: String? = null,
    val weight: Float = 1f,
    val role: PcKeyRole = PcKeyRole.NORMAL,
    val primaryChar: Char? = null,
    val shiftedChar: Char? = null,
    val modifier: PcModifier? = null,
    val comboChar: Char? = null,
    val numpadDigit: Char? = null,
    val numpadNavId: PcKeyId? = null,
    val repeatable: Boolean = false,
) {
    val isLetter: Boolean get() = primaryChar != null && primaryChar in 'a'..'z'
    val isCombo: Boolean get() = comboChar != null
    val isNumpadDual: Boolean get() = numpadDigit != null
}

data class PcKeyboardState(
    val ctrl: ModState = ModState.OFF,
    val alt: ModState = ModState.OFF,
    val shift: ModState = ModState.OFF,
    val meta: ModState = ModState.OFF,
    val altGr: ModState = ModState.OFF,
    val capsLock: Boolean = false,
    val numLock: Boolean = true,
) {
    fun stateOf(mod: PcModifier): ModState = when (mod) {
        PcModifier.CTRL -> ctrl
        PcModifier.ALT -> alt
        PcModifier.SHIFT -> shift
        PcModifier.META -> meta
        PcModifier.ALT_GR -> altGr
    }

    fun tapModifier(mod: PcModifier): PcKeyboardState = updateModifier(mod, stateOf(mod).nextTap())

    fun longPressModifier(mod: PcModifier): PcKeyboardState = updateModifier(mod, stateOf(mod).nextLongPress())

    private fun updateModifier(mod: PcModifier, next: ModState): PcKeyboardState = when (mod) {
        PcModifier.CTRL -> copy(ctrl = next)
        PcModifier.ALT -> copy(alt = next)
        PcModifier.SHIFT -> copy(shift = next)
        PcModifier.META -> copy(meta = next)
        PcModifier.ALT_GR -> copy(altGr = next)
    }

    fun toggleCapsLock(): PcKeyboardState = copy(capsLock = !capsLock)

    fun toggleNumLock(): PcKeyboardState = copy(numLock = !numLock)

    fun consumeOneShots(): PcKeyboardState = copy(
        ctrl = ctrl.afterKey(),
        alt = alt.afterKey(),
        shift = shift.afterKey(),
        meta = meta.afterKey(),
        altGr = altGr.afterKey(),
    )

    val hasChordModifier: Boolean
        get() = ctrl.active || alt.active || meta.active || altGr.active

    val activeBadges: List<String>
        get() = buildList {
            if (ctrl.active) add(if (ctrl == ModState.LOCKED) "CTRL●" else "CTRL")
            if (alt.active) add(if (alt == ModState.LOCKED) "ALT●" else "ALT")
            if (shift.active) add(if (shift == ModState.LOCKED) "SHIFT●" else "SHIFT")
            if (meta.active) add(if (meta == ModState.LOCKED) "WIN●" else "WIN")
            if (altGr.active) add(if (altGr == ModState.LOCKED) "ALTGR●" else "ALTGR")
            if (capsLock) add("CAPS")
            if (!numLock) add("NAV")
        }

    fun effectiveShiftFor(key: PcKey): Boolean =
        if (key.isLetter) shift.active xor capsLock else shift.active
}

sealed interface PcKeyAction {
    data class Text(val text: String) : PcKeyAction
    data class Key(
        val keyId: PcKeyId,
        val ctrl: Boolean = false,
        val alt: Boolean = false,
        val shift: Boolean = false,
        val meta: Boolean = false,
        val altGr: Boolean = false,
    ) : PcKeyAction
    data object Paste : PcKeyAction
    data object None : PcKeyAction
}

object PcKeyboardCore {
    /** Resolves what pressing [key] should emit under [state], returning the action and next state. */
    fun press(key: PcKey, state: PcKeyboardState): Pair<PcKeyAction, PcKeyboardState> {
        if (key.modifier != null) {
            return PcKeyAction.None to state.tapModifier(key.modifier)
        }
        return when (key.id) {
            PcKeyId.CAPS_LOCK -> PcKeyAction.None to state.toggleCapsLock()
            PcKeyId.NUM_LOCK -> PcKeyAction.None to state.toggleNumLock()
            PcKeyId.PASTE -> PcKeyAction.Paste to state.consumeOneShots()
            else -> {
                val action = resolveAction(key, state)
                action to state.consumeOneShots()
            }
        }
    }

    /** Long-pressing a modifier locks/unlocks it; other keys return [PcKeyAction.None]. */
    fun longPress(key: PcKey, state: PcKeyboardState): PcKeyboardState =
        if (key.modifier != null) state.longPressModifier(key.modifier) else state

    private fun resolveAction(key: PcKey, state: PcKeyboardState): PcKeyAction {
        if (key.isCombo) {
            val targetId = letterKeyId(key.comboChar!!) ?: return PcKeyAction.None
            return PcKeyAction.Key(
                keyId = targetId,
                ctrl = true,
                alt = state.alt.active,
                shift = state.shift.active,
                meta = state.meta.active,
                altGr = state.altGr.active,
            )
        }
        if (key.isNumpadDual) {
            return if (state.numLock) {
                if (state.hasChordModifier) {
                    PcKeyAction.Key(
                        keyId = key.id,
                        ctrl = state.ctrl.active,
                        alt = state.alt.active,
                        shift = state.shift.active,
                        meta = state.meta.active,
                        altGr = state.altGr.active,
                    )
                } else {
                    PcKeyAction.Text(key.numpadDigit.toString())
                }
            } else {
                val navId = key.numpadNavId ?: return PcKeyAction.None
                PcKeyAction.Key(
                    keyId = navId,
                    ctrl = state.ctrl.active,
                    alt = state.alt.active,
                    shift = state.shift.active,
                    meta = state.meta.active,
                    altGr = state.altGr.active,
                )
            }
        }
        val ch = key.primaryChar
        if (ch != null) {
            if (state.hasChordModifier) {
                return PcKeyAction.Key(
                    keyId = key.id,
                    ctrl = state.ctrl.active,
                    alt = state.alt.active,
                    shift = state.effectiveShiftFor(key),
                    meta = state.meta.active,
                    altGr = state.altGr.active,
                )
            }
            val emitted = if (state.effectiveShiftFor(key)) (key.shiftedChar ?: ch.uppercaseChar()) else ch
            return PcKeyAction.Text(emitted.toString())
        }
        return PcKeyAction.Key(
            keyId = key.id,
            ctrl = state.ctrl.active,
            alt = state.alt.active,
            shift = state.shift.active,
            meta = state.meta.active,
            altGr = state.altGr.active,
        )
    }

    /** Computes display caption for a key cap based on active Shift, Caps Lock, and Num Lock. */
    fun displayLabel(key: PcKey, state: PcKeyboardState): String = when {
        key.isLetter -> {
            val upper = state.effectiveShiftFor(key)
            if (upper) key.primaryChar!!.uppercaseChar().toString() else key.primaryChar!!.toString()
        }
        key.primaryChar != null && key.shiftedChar != null && key.role == PcKeyRole.NORMAL -> {
            if (state.shift.active) key.shiftedChar.toString() else key.primaryChar.toString()
        }
        key.isNumpadDual -> {
            if (state.numLock) key.numpadDigit.toString() else (key.subLabel ?: key.label)
        }
        else -> key.label
    }

    /** Secondary legend shown in the corner of dual-legend keycaps. */
    fun displaySubLabel(key: PcKey, state: PcKeyboardState): String? = when {
        key.primaryChar != null && key.shiftedChar != null && !key.isLetter && key.role == PcKeyRole.NORMAL -> {
            if (state.shift.active) key.primaryChar.toString() else key.shiftedChar.toString()
        }
        key.isNumpadDual -> {
            if (state.numLock) key.subLabel else key.numpadDigit.toString()
        }
        else -> key.subLabel
    }

    /** Returns the ASCII control byte for Ctrl+<letter>, or null if not an ASCII control letter. */
    fun controlChar(ch: Char): Char? {
        val u = ch.uppercaseChar()
        return when (u) {
            in 'A'..'Z' -> (u.code - 64).toChar()
            '@' -> 0x00.toChar()
            '[' -> 0x1B.toChar()
            '\\' -> 0x1C.toChar()
            ']' -> 0x1D.toChar()
            '^' -> 0x1E.toChar()
            '_' -> 0x1F.toChar()
            else -> null
        }
    }

    /** Returns standard VT/xterm ANSI escape sequences for special keys (useful for tests/reference). */
    fun escapeSequence(keyId: PcKeyId): String? = when (keyId) {
        PcKeyId.ESC -> "\u001B"
        PcKeyId.TAB -> "\t"
        PcKeyId.ENTER, PcKeyId.NUMPAD_ENTER -> "\r"
        PcKeyId.BACKSPACE -> "\u007F"
        PcKeyId.ARROW_UP -> "\u001B[A"
        PcKeyId.ARROW_DOWN -> "\u001B[B"
        PcKeyId.ARROW_RIGHT -> "\u001B[C"
        PcKeyId.ARROW_LEFT -> "\u001B[D"
        PcKeyId.HOME -> "\u001B[H"
        PcKeyId.END -> "\u001B[F"
        PcKeyId.INSERT -> "\u001B[2~"
        PcKeyId.DELETE -> "\u001B[3~"
        PcKeyId.PAGE_UP -> "\u001B[5~"
        PcKeyId.PAGE_DOWN -> "\u001B[6~"
        PcKeyId.F1 -> "\u001BOP"
        PcKeyId.F2 -> "\u001BOQ"
        PcKeyId.F3 -> "\u001BOR"
        PcKeyId.F4 -> "\u001BOS"
        PcKeyId.F5 -> "\u001B[15~"
        PcKeyId.F6 -> "\u001B[17~"
        PcKeyId.F7 -> "\u001B[18~"
        PcKeyId.F8 -> "\u001B[19~"
        PcKeyId.F9 -> "\u001B[20~"
        PcKeyId.F10 -> "\u001B[21~"
        PcKeyId.F11 -> "\u001B[23~"
        PcKeyId.F12 -> "\u001B[24~"
        else -> null
    }

    /** Caps clipboard text so accidental multi-megabyte pastes don't freeze the terminal UI. */
    fun sanitizePaste(text: String, maxChars: Int = 4096): String {
        val normalized = text.replace("\r\n", "\n").replace("\r", "\n")
        return if (normalized.length > maxChars) normalized.substring(0, maxChars) else normalized
    }

    private fun letterKeyId(c: Char): PcKeyId? = when (c.lowercaseChar()) {
        'a' -> PcKeyId.A; 'b' -> PcKeyId.B; 'c' -> PcKeyId.C; 'd' -> PcKeyId.D
        'e' -> PcKeyId.E; 'f' -> PcKeyId.F; 'g' -> PcKeyId.G; 'h' -> PcKeyId.H
        'i' -> PcKeyId.I; 'j' -> PcKeyId.J; 'k' -> PcKeyId.K; 'l' -> PcKeyId.L
        'm' -> PcKeyId.M; 'n' -> PcKeyId.N; 'o' -> PcKeyId.O; 'p' -> PcKeyId.P
        'q' -> PcKeyId.Q; 'r' -> PcKeyId.R; 's' -> PcKeyId.S; 't' -> PcKeyId.T
        'u' -> PcKeyId.U; 'v' -> PcKeyId.V; 'w' -> PcKeyId.W; 'x' -> PcKeyId.X
        'y' -> PcKeyId.Y; 'z' -> PcKeyId.Z
        else -> null
    }

    private fun letter(id: PcKeyId, c: Char) =
        PcKey(id, c.uppercaseChar().toString(), primaryChar = c.lowercaseChar(), shiftedChar = c.uppercaseChar())

    private fun sym(id: PcKeyId, normal: Char, shifted: Char, weight: Float = 1f) =
        PcKey(id, normal.toString(), subLabel = shifted.toString(), weight = weight, primaryChar = normal, shiftedChar = shifted)

    private fun mod(id: PcKeyId, label: String, modifier: PcModifier, weight: Float = 1.25f) =
        PcKey(id, label, weight = weight, role = PcKeyRole.MODIFIER, modifier = modifier)

    private fun fn(id: PcKeyId, label: String, weight: Float = 1f) =
        PcKey(id, label, weight = weight, role = PcKeyRole.FN)

    private fun nav(id: PcKeyId, label: String, weight: Float = 1f, repeatable: Boolean = false) =
        PcKey(id, label, weight = weight, role = PcKeyRole.NAV, repeatable = repeatable)

    private fun action(id: PcKeyId, label: String, weight: Float = 1.25f, repeatable: Boolean = false) =
        PcKey(id, label, weight = weight, role = PcKeyRole.ACTION, repeatable = repeatable)

    private fun combo(id: PcKeyId, label: String, sub: String, ch: Char, weight: Float = 1f) =
        PcKey(id, label, subLabel = sub, weight = weight, role = PcKeyRole.COMBO, comboChar = ch)

    fun rows(mode: PcKeyboardMode): List<List<PcKey>> = when (mode) {
        PcKeyboardMode.FULL -> fullRows
        PcKeyboardMode.COMPACT -> compactRows
        PcKeyboardMode.NAV_FN -> navFnRows
        PcKeyboardMode.NUMPAD -> numpadRows
    }

    private val fullRows: List<List<PcKey>> = listOf(
        listOf(
            action(PcKeyId.ESC, "Esc", 1.1f),
            fn(PcKeyId.F1, "F1"), fn(PcKeyId.F2, "F2"), fn(PcKeyId.F3, "F3"), fn(PcKeyId.F4, "F4"),
            fn(PcKeyId.F5, "F5"), fn(PcKeyId.F6, "F6"), fn(PcKeyId.F7, "F7"), fn(PcKeyId.F8, "F8"),
            fn(PcKeyId.F9, "F9"), fn(PcKeyId.F10, "F10"), fn(PcKeyId.F11, "F11"), fn(PcKeyId.F12, "F12"),
            nav(PcKeyId.PRINT_SCREEN, "PrtSc", 1.15f),
            nav(PcKeyId.SCROLL_LOCK, "ScrLk", 1.15f),
            nav(PcKeyId.PAUSE_BREAK, "Pause", 1.15f),
        ),
        listOf(
            sym(PcKeyId.GRAVE, '`', '~'),
            sym(PcKeyId.DIGIT_1, '1', '!'), sym(PcKeyId.DIGIT_2, '2', '@'), sym(PcKeyId.DIGIT_3, '3', '#'),
            sym(PcKeyId.DIGIT_4, '4', '$'), sym(PcKeyId.DIGIT_5, '5', '%'), sym(PcKeyId.DIGIT_6, '6', '^'),
            sym(PcKeyId.DIGIT_7, '7', '&'), sym(PcKeyId.DIGIT_8, '8', '*'), sym(PcKeyId.DIGIT_9, '9', '('),
            sym(PcKeyId.DIGIT_0, '0', ')'),
            sym(PcKeyId.MINUS, '-', '_'), sym(PcKeyId.EQUALS, '=', '+'),
            action(PcKeyId.BACKSPACE, "⌫", 1.7f, repeatable = true),
            nav(PcKeyId.INSERT, "Ins", 1.05f), nav(PcKeyId.HOME, "Home", 1.15f), nav(PcKeyId.PAGE_UP, "PgUp", 1.15f),
        ),
        listOf(
            action(PcKeyId.TAB, "Tab", 1.4f),
            letter(PcKeyId.Q, 'q'), letter(PcKeyId.W, 'w'), letter(PcKeyId.E, 'e'), letter(PcKeyId.R, 'r'),
            letter(PcKeyId.T, 't'), letter(PcKeyId.Y, 'y'), letter(PcKeyId.U, 'u'), letter(PcKeyId.I, 'i'),
            letter(PcKeyId.O, 'o'), letter(PcKeyId.P, 'p'),
            sym(PcKeyId.LEFT_BRACKET, '[', '{'), sym(PcKeyId.RIGHT_BRACKET, ']', '}'),
            sym(PcKeyId.BACKSLASH, '\\', '|', 1.3f),
            nav(PcKeyId.DELETE, "Del", 1.05f, repeatable = true), nav(PcKeyId.END, "End", 1.15f), nav(PcKeyId.PAGE_DOWN, "PgDn", 1.15f),
        ),
        listOf(
            PcKey(PcKeyId.CAPS_LOCK, "Caps", weight = 1.65f, role = PcKeyRole.LOCK),
            letter(PcKeyId.A, 'a'), letter(PcKeyId.S, 's'), letter(PcKeyId.D, 'd'), letter(PcKeyId.F, 'f'),
            letter(PcKeyId.G, 'g'), letter(PcKeyId.H, 'h'), letter(PcKeyId.J, 'j'), letter(PcKeyId.K, 'k'),
            letter(PcKeyId.L, 'l'),
            sym(PcKeyId.SEMICOLON, ';', ':'), sym(PcKeyId.APOSTROPHE, '\'', '"'),
            action(PcKeyId.ENTER, "Enter ↵", 2.05f),
        ),
        listOf(
            mod(PcKeyId.SHIFT_LEFT, "⇧ Shift", PcModifier.SHIFT, 2.05f),
            letter(PcKeyId.Z, 'z'), letter(PcKeyId.X, 'x'), letter(PcKeyId.C, 'c'), letter(PcKeyId.V, 'v'),
            letter(PcKeyId.B, 'b'), letter(PcKeyId.N, 'n'), letter(PcKeyId.M, 'm'),
            sym(PcKeyId.COMMA, ',', '<'), sym(PcKeyId.PERIOD, '.', '>'), sym(PcKeyId.SLASH, '/', '?'),
            mod(PcKeyId.SHIFT_RIGHT, "⇧ Shift", PcModifier.SHIFT, 2.05f),
            nav(PcKeyId.ARROW_UP, "↑", 1.1f, repeatable = true),
        ),
        listOf(
            mod(PcKeyId.CTRL_LEFT, "Ctrl", PcModifier.CTRL, 1.35f),
            mod(PcKeyId.META_LEFT, "Win", PcModifier.META, 1.2f),
            mod(PcKeyId.ALT_LEFT, "Alt", PcModifier.ALT, 1.2f),
            PcKey(PcKeyId.SPACE, "Space", weight = 5.4f, role = PcKeyRole.SPACE, primaryChar = ' ', shiftedChar = ' ', repeatable = true),
            mod(PcKeyId.ALT_GR, "AltGr", PcModifier.ALT_GR, 1.25f),
            nav(PcKeyId.MENU, "Menu", 1.2f),
            mod(PcKeyId.CTRL_RIGHT, "Ctrl", PcModifier.CTRL, 1.35f),
            nav(PcKeyId.ARROW_LEFT, "←", 1.1f, repeatable = true),
            nav(PcKeyId.ARROW_DOWN, "↓", 1.1f, repeatable = true),
            nav(PcKeyId.ARROW_RIGHT, "→", 1.1f, repeatable = true),
        ),
    )

    private val compactRows: List<List<PcKey>> = listOf(
        listOf(
            action(PcKeyId.ESC, "Esc", 1.1f),
            action(PcKeyId.TAB, "Tab", 1.05f),
            mod(PcKeyId.CTRL_LEFT, "Ctrl", PcModifier.CTRL, 1.15f),
            mod(PcKeyId.ALT_LEFT, "Alt", PcModifier.ALT, 1.0f),
            mod(PcKeyId.META_LEFT, "Win", PcModifier.META, 1.0f),
            nav(PcKeyId.ARROW_LEFT, "←", 0.9f, repeatable = true),
            nav(PcKeyId.ARROW_DOWN, "↓", 0.9f, repeatable = true),
            nav(PcKeyId.ARROW_UP, "↑", 0.9f, repeatable = true),
            nav(PcKeyId.ARROW_RIGHT, "→", 0.9f, repeatable = true),
        ),
        listOf(
            sym(PcKeyId.DIGIT_1, '1', '!'), sym(PcKeyId.DIGIT_2, '2', '@'), sym(PcKeyId.DIGIT_3, '3', '#'),
            sym(PcKeyId.DIGIT_4, '4', '$'), sym(PcKeyId.DIGIT_5, '5', '%'), sym(PcKeyId.DIGIT_6, '6', '^'),
            sym(PcKeyId.DIGIT_7, '7', '&'), sym(PcKeyId.DIGIT_8, '8', '*'), sym(PcKeyId.DIGIT_9, '9', '('),
            sym(PcKeyId.DIGIT_0, '0', ')'),
            sym(PcKeyId.MINUS, '-', '_'),
            action(PcKeyId.BACKSPACE, "⌫", 1.3f, repeatable = true),
        ),
        listOf(
            letter(PcKeyId.Q, 'q'), letter(PcKeyId.W, 'w'), letter(PcKeyId.E, 'e'), letter(PcKeyId.R, 'r'),
            letter(PcKeyId.T, 't'), letter(PcKeyId.Y, 'y'), letter(PcKeyId.U, 'u'), letter(PcKeyId.I, 'i'),
            letter(PcKeyId.O, 'o'), letter(PcKeyId.P, 'p'),
        ),
        listOf(
            letter(PcKeyId.A, 'a'), letter(PcKeyId.S, 's'), letter(PcKeyId.D, 'd'), letter(PcKeyId.F, 'f'),
            letter(PcKeyId.G, 'g'), letter(PcKeyId.H, 'h'), letter(PcKeyId.J, 'j'), letter(PcKeyId.K, 'k'),
            letter(PcKeyId.L, 'l'), sym(PcKeyId.SEMICOLON, ';', ':'),
        ),
        listOf(
            mod(PcKeyId.SHIFT_LEFT, "⇧", PcModifier.SHIFT, 1.35f),
            letter(PcKeyId.Z, 'z'), letter(PcKeyId.X, 'x'), letter(PcKeyId.C, 'c'), letter(PcKeyId.V, 'v'),
            letter(PcKeyId.B, 'b'), letter(PcKeyId.N, 'n'), letter(PcKeyId.M, 'm'),
            sym(PcKeyId.SLASH, '/', '?'),
            action(PcKeyId.ENTER, "↵", 1.45f),
        ),
        listOf(
            PcKey(PcKeyId.CAPS_LOCK, "Caps", weight = 1.15f, role = PcKeyRole.LOCK),
            sym(PcKeyId.GRAVE, '`', '~', 0.85f),
            sym(PcKeyId.LEFT_BRACKET, '[', '{', 0.85f),
            sym(PcKeyId.RIGHT_BRACKET, ']', '}', 0.85f),
            sym(PcKeyId.EQUALS, '=', '+', 0.85f),
            PcKey(PcKeyId.SPACE, "Space", weight = 2.6f, role = PcKeyRole.SPACE, primaryChar = ' ', shiftedChar = ' ', repeatable = true),
            sym(PcKeyId.COMMA, ',', '<', 0.85f),
            sym(PcKeyId.PERIOD, '.', '>', 0.85f),
            sym(PcKeyId.BACKSLASH, '\\', '|', 0.85f),
            nav(PcKeyId.DELETE, "Del", 1.0f, repeatable = true),
        ),
    )

    private val navFnRows: List<List<PcKey>> = listOf(
        listOf(
            fn(PcKeyId.F1, "F1"), fn(PcKeyId.F2, "F2"), fn(PcKeyId.F3, "F3"),
            fn(PcKeyId.F4, "F4"), fn(PcKeyId.F5, "F5"), fn(PcKeyId.F6, "F6"),
        ),
        listOf(
            fn(PcKeyId.F7, "F7"), fn(PcKeyId.F8, "F8"), fn(PcKeyId.F9, "F9"),
            fn(PcKeyId.F10, "F10"), fn(PcKeyId.F11, "F11"), fn(PcKeyId.F12, "F12"),
        ),
        listOf(
            nav(PcKeyId.INSERT, "Ins"), nav(PcKeyId.HOME, "Home"), nav(PcKeyId.PAGE_UP, "PgUp"),
            nav(PcKeyId.PRINT_SCREEN, "PrtSc"), nav(PcKeyId.SCROLL_LOCK, "ScrLk"), nav(PcKeyId.PAUSE_BREAK, "Pause"),
        ),
        listOf(
            nav(PcKeyId.DELETE, "Del", repeatable = true), nav(PcKeyId.END, "End"), nav(PcKeyId.PAGE_DOWN, "PgDn"),
            nav(PcKeyId.MENU, "Menu"), nav(PcKeyId.ARROW_UP, "↑", repeatable = true), action(PcKeyId.ENTER, "Enter ↵", 1f),
        ),
        listOf(
            action(PcKeyId.ESC, "Esc", 1f), action(PcKeyId.TAB, "Tab", 1f), action(PcKeyId.BACKSPACE, "⌫", 1f, repeatable = true),
            nav(PcKeyId.ARROW_LEFT, "←", repeatable = true), nav(PcKeyId.ARROW_DOWN, "↓", repeatable = true), nav(PcKeyId.ARROW_RIGHT, "→", repeatable = true),
        ),
        listOf(
            combo(PcKeyId.COMBO_CTRL_C, "^C", "Cancel", 'c'),
            combo(PcKeyId.COMBO_CTRL_D, "^D", "EOF", 'd'),
            combo(PcKeyId.COMBO_CTRL_Z, "^Z", "Pause", 'z'),
            combo(PcKeyId.COMBO_CTRL_L, "^L", "Clear", 'l'),
            combo(PcKeyId.COMBO_CTRL_A, "^A", "Start", 'a'),
            combo(PcKeyId.COMBO_CTRL_E, "^E", "End", 'e'),
        ),
        listOf(
            combo(PcKeyId.COMBO_CTRL_R, "^R", "Search", 'r'),
            combo(PcKeyId.COMBO_CTRL_W, "^W", "Word⌫", 'w'),
            combo(PcKeyId.COMBO_CTRL_U, "^U", "Line⌫", 'u'),
            combo(PcKeyId.COMBO_CTRL_K, "^K", "Cut→", 'k'),
            combo(PcKeyId.COMBO_CTRL_X, "^X", "Exit", 'x'),
            action(PcKeyId.PASTE, "Paste", 1f),
        ),
    )

    private fun numOp(id: PcKeyId, ch: Char) =
        PcKey(id, ch.toString(), weight = 1f, role = PcKeyRole.ACTION, primaryChar = ch, shiftedChar = ch)

    private val numpadRows: List<List<PcKey>> = listOf(
        listOf(
            PcKey(PcKeyId.NUM_LOCK, "NumLk", weight = 1f, role = PcKeyRole.LOCK),
            numOp(PcKeyId.NUMPAD_DIV, '/'),
            numOp(PcKeyId.NUMPAD_MUL, '*'),
            numOp(PcKeyId.NUMPAD_SUB, '-'),
        ),
        listOf(
            PcKey(PcKeyId.NUMPAD_7, "7", subLabel = "Home", numpadDigit = '7', numpadNavId = PcKeyId.HOME),
            PcKey(PcKeyId.NUMPAD_8, "8", subLabel = "↑", numpadDigit = '8', numpadNavId = PcKeyId.ARROW_UP, repeatable = true),
            PcKey(PcKeyId.NUMPAD_9, "9", subLabel = "PgUp", numpadDigit = '9', numpadNavId = PcKeyId.PAGE_UP),
            numOp(PcKeyId.NUMPAD_ADD, '+'),
        ),
        listOf(
            PcKey(PcKeyId.NUMPAD_4, "4", subLabel = "←", numpadDigit = '4', numpadNavId = PcKeyId.ARROW_LEFT, repeatable = true),
            PcKey(PcKeyId.NUMPAD_5, "5", subLabel = "•", numpadDigit = '5', numpadNavId = null),
            PcKey(PcKeyId.NUMPAD_6, "6", subLabel = "→", numpadDigit = '6', numpadNavId = PcKeyId.ARROW_RIGHT, repeatable = true),
            action(PcKeyId.BACKSPACE, "⌫", 1f, repeatable = true),
        ),
        listOf(
            PcKey(PcKeyId.NUMPAD_1, "1", subLabel = "End", numpadDigit = '1', numpadNavId = PcKeyId.END),
            PcKey(PcKeyId.NUMPAD_2, "2", subLabel = "↓", numpadDigit = '2', numpadNavId = PcKeyId.ARROW_DOWN, repeatable = true),
            PcKey(PcKeyId.NUMPAD_3, "3", subLabel = "PgDn", numpadDigit = '3', numpadNavId = PcKeyId.PAGE_DOWN),
            action(PcKeyId.NUMPAD_ENTER, "Enter ↵", 1f),
        ),
        listOf(
            PcKey(PcKeyId.NUMPAD_0, "0", subLabel = "Ins", weight = 2f, numpadDigit = '0', numpadNavId = PcKeyId.INSERT),
            PcKey(PcKeyId.NUMPAD_DOT, ".", subLabel = "Del", numpadDigit = '.', numpadNavId = PcKeyId.DELETE),
            action(PcKeyId.TAB, "Tab", 1f),
        ),
    )
}

package com.kozhara.klik

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Layer { LETTERS, SYMBOLS, SYMBOLS2 }

enum class Shift { OFF, ONCE, LOCK }

/** What the Enter key does in the current field, which decides its icon. */
enum class EnterKind { RETURN, SEND, SEARCH, GO, DONE }

enum class ToolbarAction { VOICE, FIX, CLIPBOARD, NOTE, SETTINGS, HIDE }

interface KeyboardListener {
    /** Finger went down on any key: haptic click. */
    fun onPress()

    /** A key was typed. [long] is true when it was a long press. */
    fun onKey(key: Key, long: Boolean)

    fun onToolbar(action: ToolbarAction)
}

class KeyboardState(
    letters: Layout,
    val symbols: Layout,
    val symbols2: Layout,
) {
    var letters by mutableStateOf(letters)
    var layer by mutableStateOf(Layer.LETTERS)
    var shift by mutableStateOf(Shift.OFF)
    var enter by mutableStateOf(EnterKind.RETURN)

    /** Height of the system navigation bar under the keyboard, in pixels. */
    var navBarInset by mutableIntStateOf(0)

    /** Short line shown in the toolbar, e.g. "coming in a later version". */
    var message by mutableStateOf<String?>(null)

    val visible: Layout
        get() = when (layer) {
            Layer.LETTERS -> letters
            Layer.SYMBOLS -> symbols
            Layer.SYMBOLS2 -> symbols2
        }
}

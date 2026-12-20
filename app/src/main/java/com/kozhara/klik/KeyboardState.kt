package com.kozhara.klik

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

enum class Layer { LETTERS, SYMBOLS, SYMBOLS2 }

enum class Shift { OFF, ONCE, LOCK }

/** What the Enter key does in the current field, which decides its icon. */
enum class EnterKind { RETURN, SEND, SEARCH, GO, DONE }

enum class ToolbarAction { VOICE, FIX, CLIPBOARD, NOTE, SETTINGS, HIDE, KEYBOARD, SAVED, BACK, DELETE, FIX_ACCEPT, FIX_CLOSE, FIX_DEEP, FIX_TRANSLATE, STICKER_PACKS, CLAUDE }

/** The Claude app, opened by the toolbar button when it is installed. */
const val CLAUDE_PACKAGE = "com.anthropic.claude"

/** What fills the area under the toolbar. */
enum class ReplyAction { OPEN, CLOSE, SPEAK, TYPE, TYPED, QUICK, TONE, INSERT }

enum class Panel { KEYS, CLIPBOARD, SAVED, EMOJI, FIX, REPLY }

/**
 * The ✦ fix: [original] is the selection (or the whole field when [whole]); [result] is null
 * while Gemma works; [error] says why there is nothing to show.
 */
data class FixState(
    val original: String,
    val whole: Boolean,
    val result: String? = null,
    val error: String? = null,
    /** What the dictionary and Gemma did, shown when nothing changed. */
    val details: String? = null,
    /** The dictionary's result is shown; Gemma is still working on a better one. */
    val refining: Boolean = false,
    /** Gemma is downloaded, so "Deeper" can be offered. */
    val deepAvailable: Boolean = false,
    /** Translation instead of fixing: the panel shows the result plainly, titled with the pair. */
    val pair: String? = null,
)

enum class ClipAction { PIN, UNPIN, SAVE, DELETE, RENAME, CANCEL, RENAME_DONE, RENAME_CANCEL }

interface KeyboardListener {
    /** Finger went down on any key: haptic click. */
    fun onPress()

    /** A key was typed. [long] is true when it was a long press. */
    fun onKey(key: Key, long: Boolean)

    fun onToolbar(action: ToolbarAction)

    /** Tap on a clipboard item: paste it. */
    fun onClipTap(id: Long)

    /** Long press on a clipboard item: show its actions. */
    fun onClipLongPress(id: Long)

    fun onClipAction(action: ClipAction)

    /** Tap on the "just copied" chip in the toolbar. */
    fun onFreshTap()
    /** The reply to a copied WhatsApp message: open, how to say it, tone, insert, close. */
    fun onReply(action: ReplyAction, intent: ReplyIntent? = null, tone: ReplyTone? = null)

    fun onEmoji(emoji: String)
    /** A sticker by reference, "pack/file". */
    fun onSticker(ref: String)

    fun onDictation(action: DictationAction)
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

    var panel by mutableStateOf(Panel.KEYS)

    val dictation = DictationState()

    /** Emoji panel: category to scroll to (set by the tabs), and the one currently in view. */
    var emojiJump by mutableStateOf<Int?>(null)
    var emojiGroup by mutableIntStateOf(0)
    /** The emoji panel shows the sticker pack instead of emoji. */
    var stickers by mutableStateOf(false)
    /** Sticker page: visible packs and recent stickers (loaded by the page), the section to jump to and the one in view. */
    var stickerPacks by mutableStateOf<List<StickerPack>>(emptyList())
    var stickerRecent by mutableStateOf<List<String>>(emptyList())
    var stickerJump by mutableStateOf<String?>(null)
    var stickerGroup by mutableStateOf<String?>(null)

    /** Clipboard item whose actions are shown in the toolbar. */
    var selectedClip by mutableStateOf<Long?>(null)

    /** Saved item being renamed; while set, typing goes into [editingText], not the app. */
    var editingClip by mutableStateOf<Long?>(null)
    var editingText by mutableStateOf("")

    /** The clip copied in the last few minutes, offered as a one-tap paste in the toolbar. */
    var freshClip by mutableStateOf<Long?>(null)
    /** In WhatsApp: the copied message the ↩ part of the chip replies to (until something else is copied). */
    var replyClip by mutableStateOf<Long?>(null)
    var inReplyApp by mutableStateOf(false)
    var reply by mutableStateOf<ReplyState?>(null)
    /** A one-time code just copied (from an SMS or email): shown as its own chip, never kept. */
    var freshCode by mutableStateOf<String?>(null)

    var fix by mutableStateOf<FixState?>(null)

    /** Short line shown in the toolbar, e.g. "coming in a later version". */
    var message by mutableStateOf<String?>(null)

    val visible: Layout
        get() = when (layer) {
            Layer.LETTERS -> letters
            Layer.SYMBOLS -> symbols
            Layer.SYMBOLS2 -> symbols2
        }
}

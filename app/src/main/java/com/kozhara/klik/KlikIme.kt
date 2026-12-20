package com.kozhara.klik

import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputConnection
import android.view.inputmethod.InputContentInfo
import android.view.inputmethod.InputMethodSubtype
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import androidx.compose.ui.platform.ComposeView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.LifecycleRegistry
import androidx.lifecycle.ViewModelStore
import androidx.lifecycle.ViewModelStoreOwner
import androidx.lifecycle.setViewTreeLifecycleOwner
import androidx.lifecycle.setViewTreeViewModelStoreOwner
import androidx.savedstate.SavedStateRegistry
import androidx.savedstate.SavedStateRegistryController
import androidx.savedstate.SavedStateRegistryOwner
import androidx.savedstate.setViewTreeSavedStateRegistryOwner
import java.util.Locale

class KlikIme : InputMethodService(), LifecycleOwner, ViewModelStoreOwner, SavedStateRegistryOwner,
    KeyboardListener {

    // Compose needs a lifecycle; an input method service doesn't have one, so we provide it.
    private val lifecycleRegistry = LifecycleRegistry(this)
    private val savedStateController = SavedStateRegistryController.create(this)
    private val store = ViewModelStore()

    override val lifecycle: Lifecycle get() = lifecycleRegistry
    override val viewModelStore: ViewModelStore get() = store
    override val savedStateRegistry: SavedStateRegistry get() = savedStateController.savedStateRegistry

    private lateinit var prefs: Prefs
    private lateinit var haptics: Haptics
    private lateinit var state: KeyboardState
    private lateinit var languages: List<String>
    private lateinit var clips: ClipStore
    private lateinit var clipboard: ClipboardManager
    private lateinit var dictation: Dictation

    /** When the "just copied" clip was copied; the chip is offered for [FRESH_MS]. */
    private var freshAt = 0L
    private val clipListener = ClipboardManager.OnPrimaryClipChangedListener { readClipboard() }

    private var lastShiftTap = 0L

    override fun onCreate() {
        super.onCreate()
        Diagnostics.catchCrashes(this)
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        prefs = Prefs(this)
        haptics = Haptics(this)
        languages = orderedLanguages()
        // Until it's chosen, the main language is the first keyboard language, not the phone's.
        if (!prefs.hasSpeakLanguage) prefs.speakLanguage = languages.first()
        val lang = prefs.language?.takeIf { it in languages } ?: languages.first()
        state = KeyboardState(
            letters = Layouts.load(this, lang),
            symbols = Layouts.load(this, Layouts.SYMBOLS),
            symbols2 = Layouts.load(this, Layouts.SYMBOLS2),
        )
        clips = ClipStore(this)
        // As the active keyboard, Klik may read the clipboard; it keeps history only on the phone.
        clipboard = getSystemService(ClipboardManager::class.java)
        clipboard.addPrimaryClipChangedListener(clipListener)
        dictation = Dictation(this, lifecycleScope, prefs, state.dictation) { currentInputConnection }
        screenshots = Screenshots(this) { shot ->
            if (clips.hasSource(shot.source) != null) return@Screenshots
            lifecycleScope.launch {
                val copied = withContext(Dispatchers.IO) { clips.copyImage(shot.uri, shot.mime) } ?: return@launch
                if (clips.hasSource(shot.source) == null) markFresh(clips.addImage(copied.first, copied.second, shot.source).id)
            }
        }
        screenshots.start()
        // The dictionary for the ✦ fix loads in the background too.
        lifecycleScope.launch { runCatching { Spell.get(this@KlikIme, spellLanguages()) } }
        // Load the speech model in the background, so the first dictation starts writing at once.
        lifecycleScope.launch {
            delay(1500)
            dictation.preload()
        }
        EmojiData.recent(this)
    }

    /**
     * The languages the user turned on for Klik in Android's settings, in Klik's order.
     * Falls back to Ukrainian and English if Android reports none.
     */
    private fun orderedLanguages(): List<String> {
        val all = Layouts.available(this)
        val imm = getSystemService(InputMethodManager::class.java)
        val imi = imm.inputMethodList.firstOrNull { it.packageName == packageName }
        val enabled = imi?.let { imm.getEnabledInputMethodSubtypeList(it, true) }.orEmpty()
            .mapNotNull { it.getExtraValueOf("layout") }
            .filter { it in all }
            .distinct()
        // With fewer than two languages turned on in Android, still offer Ukrainian and English,
        // so a long press on space always has somewhere to go.
        return if (enabled.size >= 2) enabled else (enabled + listOf("uk", "en")).distinct().filter { it in all }
    }

    override fun onCreateInputView(): View {
        window.window?.decorView?.let { decor ->
            decor.setViewTreeLifecycleOwner(this)
            decor.setViewTreeViewModelStoreOwner(this)
            decor.setViewTreeSavedStateRegistryOwner(this)
        }
        return ComposeView(this).apply {
            setViewTreeLifecycleOwner(this@KlikIme)
            setViewTreeViewModelStoreOwner(this@KlikIme)
            setViewTreeSavedStateRegistryOwner(this@KlikIme)
            // The system draws its navigation bar (back, keyboard switcher) over the keyboard window;
            // remember its height so the last row of keys sits above it.
            setOnApplyWindowInsetsListener { _, insets ->
                state.navBarInset = insets.getInsets(WindowInsets.Type.navigationBars()).bottom
                insets
            }
            setContent {
                KlikTheme {
                    Keyboard(state, clips, this@KlikIme)
                }
            }
        }
    }

    /** Each time the keyboard appears it starts in the main language (the one you speak). */
    override fun onWindowShown() {
        super.onWindowShown()
        if (!prefs.openWithMainLanguage) return
        val main = prefs.speakLanguage.takeIf { it in languages } ?: languages.firstOrNull() ?: return
        setLanguage(main)
        // Android must know too, or its language button starts from the language it last saw.
        tellSystem(main)
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        clips.reloadIfChanged()
        haptics.enabled = prefs.haptics
        languages = orderedLanguages()
        state.enter = enterKind(info)
        state.layer = when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> Layer.SYMBOLS
            else -> Layer.LETTERS
        }
        state.shift = Shift.OFF
        // A dictation in progress or waiting to be inserted stays on screen.
        state.panel = Panel.KEYS
        state.fix = null
        state.selectedClip = null
        state.editingClip = null
        if (System.currentTimeMillis() - freshAt > FRESH_MS) state.freshClip = null
        state.inReplyApp = info.packageName in Reply.APPS
        // A reply belongs to the chat it was started in.
        if (state.reply != null && (!state.inReplyApp || !restarting)) closeReply()
        state.reply?.let { if (it.stage != ReplyStage.TYPING) state.panel = Panel.REPLY }
        screenshots.scan()
        updateAutoShift()
    }

    /** The system language button (bottom right) switched Klik's language. */
    override fun onCurrentInputMethodSubtypeChanged(newSubtype: InputMethodSubtype) {
        super.onCurrentInputMethodSubtypeChanged(newSubtype)
        applySubtype(newSubtype)
    }

    private fun applySubtype(subtype: InputMethodSubtype?) {
        val id = subtype?.getExtraValueOf("layout") ?: return
        setLanguage(id)
    }

    /** Switching language always lands on the letters, even from digits or symbols. */
    private fun setLanguage(id: String) {
        if (state.layer != Layer.LETTERS) {
            state.layer = Layer.LETTERS
            state.shift = Shift.OFF
            updateAutoShift()
        }
        if (id !in languages || id == state.letters.id) return
        state.letters = Layouts.load(this, id)
        prefs.language = id
    }

    override fun onUpdateSelection(
        oldSelStart: Int, oldSelEnd: Int, newSelStart: Int, newSelEnd: Int,
        candidatesStart: Int, candidatesEnd: Int,
    ) {
        super.onUpdateSelection(oldSelStart, oldSelEnd, newSelStart, newSelEnd, candidatesStart, candidatesEnd)
        updateAutoShift()
    }

    override fun onFinishInputView(finishingInput: Boolean) {
        super.onFinishInputView(finishingInput)
        // Keyboard hidden while listening: stop and process; the result waits for the next field.
        if (state.dictation.phase == DictationPhase.RECORDING) dictation.finish()
    }

    override fun onDestroy() {
        dictation.release()
        clipboard.removePrimaryClipChangedListener(clipListener)
        screenshots.stop()
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        super.onDestroy()
    }

    // ---- KeyboardListener ----

    override fun onPress() = haptics.tap()

    override fun onKey(key: Key, long: Boolean) {
        if (state.editingClip != null && editKey(key, long)) return
        val ic = currentInputConnection ?: return
        when (key.type) {
            KeyType.CHAR -> {
                val raw = if (long && key.alt != null) key.alt else key.label
                val text = if (state.layer == Layer.LETTERS && state.shift != Shift.OFF) {
                    raw.uppercase(Locale.forLanguageTag(state.letters.id))
                } else {
                    raw
                }
                ic.commitText(text, 1)
                if (state.shift == Shift.ONCE) state.shift = Shift.OFF
            }
            // Long press on space: next language (same as the system language button).
            KeyType.SPACE -> if (long) nextLanguage() else ic.commitText(" ", 1)
            KeyType.BKSP -> ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                .also { ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL)) }
            KeyType.ENTER -> enter()
            KeyType.SHIFT -> toggleShift()
            KeyType.SYM -> state.layer = Layer.SYMBOLS
            KeyType.SYM2 -> state.layer = Layer.SYMBOLS2
            KeyType.ABC -> {
                state.layer = Layer.LETTERS
                updateAutoShift()
            }
            KeyType.LANG -> if (long) {
                // Long press on the globe: the system keyboard picker, e.g. to switch back to Gboard.
                getSystemService(InputMethodManager::class.java).showInputMethodPicker()
            } else {
                nextLanguage()
            }
            KeyType.EMOJI -> state.panel = Panel.EMOJI
            KeyType.GAP -> Unit
        }
    }

    /** While renaming a saved clip, letters go into the name instead of the app. */
    private fun editKey(key: Key, long: Boolean): Boolean {
        when (key.type) {
            KeyType.CHAR -> {
                val raw = if (long && key.alt != null) key.alt else key.label
                val upper = state.layer == Layer.LETTERS && state.shift != Shift.OFF
                val typed = if (upper) raw.uppercase(Locale.forLanguageTag(state.letters.id)) else raw
                state.editingText = state.editingText + typed
                if (state.shift == Shift.ONCE) state.shift = Shift.OFF
            }
            KeyType.SPACE -> {
                if (long) {
                    nextLanguage()
                } else {
                    state.editingText = state.editingText + " "
                }
            }
            KeyType.BKSP -> state.editingText = state.editingText.dropLast(1)
            KeyType.ENTER -> onClipAction(ClipAction.RENAME_DONE)
            KeyType.EMOJI -> Unit
            else -> return false
        }
        return true
    }

    override fun onToolbar(action: ToolbarAction) {
        haptics.tap()
        when (action) {
            ToolbarAction.SETTINGS -> startActivity(
                Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            ToolbarAction.STICKER_PACKS -> startActivity(
                Intent(this, SettingsActivity::class.java)
                    .putExtra(SettingsActivity.EXTRA_SCREEN, SettingsActivity.SCREEN_STICKERS)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
            )
            ToolbarAction.HIDE -> requestHideSelf(0)
            ToolbarAction.CLIPBOARD -> {
                state.selectedClip = null
                state.panel = if (state.panel == Panel.CLIPBOARD) Panel.KEYS else Panel.CLIPBOARD
            }
            ToolbarAction.KEYBOARD -> {
                state.selectedClip = null
                state.panel = Panel.KEYS
            }
            ToolbarAction.SAVED -> {
                state.selectedClip = null
                state.panel = Panel.SAVED
            }
            ToolbarAction.BACK -> {
                state.selectedClip = null
                state.panel = Panel.CLIPBOARD
            }
            ToolbarAction.DELETE -> currentInputConnection?.let { ic ->
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_DEL))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_DEL))
            }
            // Stage 1 stubs: voice, fix, clipboard and notes come in the next versions.
            ToolbarAction.VOICE -> startDictation()
            ToolbarAction.FIX -> startFix()
            ToolbarAction.FIX_ACCEPT -> acceptFix()
            ToolbarAction.FIX_CLOSE -> closeFix()
            ToolbarAction.FIX_DEEP -> deepFix()
            ToolbarAction.FIX_TRANSLATE -> startTranslateText()
            // Like tapping its icon on the home screen: brings the running app back as it was,
            // on the chat you left, instead of starting a new one.
            ToolbarAction.CLAUDE -> packageManager.getLaunchIntentForPackage(CLAUDE_PACKAGE)
                ?.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_RESET_TASK_IF_NEEDED)
                ?.let { startActivity(it) }
            ToolbarAction.NOTE ->
                state.message = getString(R.string.toolbar_coming_soon)
        }
    }

    // ---------------- ✦ fix ----------------

    private var fixJob: kotlinx.coroutines.Job? = null
    private lateinit var screenshots: Screenshots

    /** Fixes the selection, or the whole field if nothing is selected, and shows the changes. */
    private fun startFix() {
        val ic = currentInputConnection ?: return
        val selected = ic.getSelectedText(0)?.toString()
        val whole = selected.isNullOrEmpty()
        val text = if (whole) {
            ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.text?.toString().orEmpty()
        } else selected!!
        if (text.isBlank()) {
            state.message = getString(R.string.fix_nothing)
            return
        }
        if (text.length > FIX_MAX_CHARS) {
            state.message = getString(R.string.fix_too_long)
            return
        }
        state.selectedClip = null
        state.fix = FixState(text, whole)
        state.panel = Panel.FIX
        fixJob?.cancel()
        fixJob = lifecycleScope.launch {
            val f = state.fix ?: return@launch
            try {
                // The dictionary's best guess for every unknown word, the most common one first.
                val spell = Spell.get(this@KlikIme, spellLanguages())
                val quick = TextAi.quickFix(spell, text)
                state.fix = f.copy(result = quick.text, details = foundText(quick.found, null), deepAvailable = dictation.hasTextModel())
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                val now = state.fix ?: f
                state.fix = if (now.result != null) now.copy(refining = false)
                else now.copy(error = getString(R.string.dict_failed, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    /** Dictionaries for ✦: the spoken language, the keyboard's languages and English. */
    private fun spellLanguages(): List<String> =
        (listOf(prefs.speakLanguage) + languages + "en").distinct()

    private fun foundText(found: List<Misspelling>, gemma: String?): String {
        val list = found.distinctBy { it.word }.joinToString("; ") { m ->
            m.word + " → " + (m.candidates.take(3).joinToString(", ") { it.first }.ifEmpty { "?" })
        }
        return listOfNotNull(
            getString(R.string.fix_dict, list.ifEmpty { getString(R.string.fix_dict_none) }),
            when {
                gemma == null || gemma == "used" -> null
                gemma == "none" -> getString(R.string.fix_gemma_none)
                gemma.startsWith("too_much") -> getString(R.string.fix_gemma_rejected) + "\n" + gemma.removePrefix("too_much:")
                else -> getString(R.string.fix_gemma_rejected)
            },
        ).joinToString("\n")
    }

    /**
     * "Deeper": Gemma checks the sentences with typos by meaning (and real words used wrongly,
     * commas). Loaded for this only, and let go a minute later.
     */
    private fun deepFix() {
        val f = state.fix ?: return
        if (f.refining) return
        haptics.tap()
        state.fix = f.copy(refining = true, deepAvailable = false)
        fixJob?.cancel()
        fixJob = lifecycleScope.launch {
            try {
                val spell = Spell.get(this@KlikIme, spellLanguages())
                val t0 = System.currentTimeMillis()
                val gemma = dictation.textModel() ?: run { state.fix = state.fix?.copy(refining = false); return@launch }
                val loaded = System.currentTimeMillis()
                val r = TextAi.fix(gemma, spell, f.original) { partial -> state.fix = state.fix?.copy(result = partial) }
                val done = System.currentTimeMillis()
                val timing = "Gemma: ${gemma.backend}" + (gemma.gpuError?.let { " ($it)" } ?: "") +
                    ", loaded in %.1f s".format((loaded - t0) / 1000.0) +
                    ", checked in %.1f s".format((done - loaded) / 1000.0)
                state.fix = state.fix?.copy(result = r.text, refining = false, details = foundText(r.found, r.gemma) + "\n" + timing)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                state.fix = state.fix?.copy(refining = false, details = getString(R.string.dict_failed, e.message ?: e.javaClass.simpleName))
            } finally {
                dictation.releaseTextModelSoon()
            }
        }
    }

    /**
     * ✦ held: translates the selection (or the whole field) between your two languages: from
     * whichever the text is in, into the other one. Google's offline translator; Gemma if chosen.
     */
    private fun startTranslateText() {
        val ic = currentInputConnection ?: return
        haptics.double()
        val selected = ic.getSelectedText(0)?.toString()
        val whole = selected.isNullOrEmpty()
        val text = if (whole) ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.text?.toString().orEmpty() else selected!!
        if (text.isBlank()) {
            state.message = getString(R.string.fix_nothing)
            return
        }
        state.selectedClip = null
        state.fix = FixState(text, whole, pair = "…")
        state.panel = Panel.FIX
        fixJob?.cancel()
        fixJob = lifecycleScope.launch {
            val f = state.fix ?: return@launch
            try {
                val from = LanguageGuess.of(text, prefs.speakLanguage, prefs.translateTo, state.letters.id)
                val to = if (from == prefs.translateTo) prefs.speakLanguage.takeIf { it != from } ?: (if (from == "en") "uk" else "en")
                else prefs.translateTo
                val badge = { c: String -> Languages.of(c)?.badge ?: c.uppercase() }
                state.fix = f.copy(pair = "${badge(from)} → ${badge(to)}")
                val fast = prefs.translateEngine != "gemma" && FastTranslate.supports(from) && FastTranslate.supports(to)
                val out = if (fast) FastTranslate.translate(text, from, to) else {
                    val gemma = dictation.textModel() ?: error(getString(R.string.fix_need_gemma))
                    try {
                        TextAi.translate(gemma, listOf(text), Languages.of(from)?.english ?: from, Languages.of(to)?.english ?: to)
                    } finally {
                        dictation.releaseTextModelSoon()
                    }
                }
                state.fix = state.fix?.copy(result = out)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                state.fix = state.fix?.copy(error = getString(R.string.dict_failed, e.message ?: e.javaClass.simpleName))
            }
        }
    }

    private fun acceptFix() {
        val f = state.fix ?: return
        val result = f.result ?: return
        val ic = currentInputConnection ?: return
        haptics.tap()
        // Only if the text is still what was fixed: never overwrite something typed meanwhile.
        if (f.whole) {
            val now = ic.getExtractedText(android.view.inputmethod.ExtractedTextRequest(), 0)?.text?.toString()
            if (now != f.original) {
                state.message = getString(R.string.dict_text_changed)
            } else {
                ic.beginBatchEdit()
                ic.finishComposingText()
                ic.setSelection(0, now.length)
                ic.commitText(result, 1)
                ic.endBatchEdit()
            }
        } else {
            if (ic.getSelectedText(0)?.toString() != f.original) {
                state.message = getString(R.string.dict_text_changed)
            } else {
                ic.commitText(result, 1)
            }
        }
        closeFix()
    }

    private fun closeFix() {
        fixJob?.cancel()
        state.fix = null
        if (state.panel == Panel.FIX) state.panel = Panel.KEYS
    }

    override fun onClipTap(id: Long) {
        haptics.tap()
        if (state.selectedClip != null) {
            state.selectedClip = null
            return
        }
        val clip = clips.find(id) ?: return
        if (paste(clip)) state.panel = Panel.KEYS
    }

    override fun onClipLongPress(id: Long) {
        haptics.tap()
        state.selectedClip = id
    }

    override fun onFreshTap() {
        haptics.tap()
        state.freshCode?.let { code ->
            currentInputConnection?.commitText(code, 1)
            state.freshCode = null
            return
        }
        val clip = clips.find(state.freshClip) ?: clips.find(state.replyClip).takeIf { state.inReplyApp } ?: return
        if (paste(clip)) state.freshClip = null
    }

    // ---- reply to a copied WhatsApp message ----

    private var replyJob: kotlinx.coroutines.Job? = null

    override fun onReply(action: ReplyAction, intent: ReplyIntent?, tone: ReplyTone?) {
        haptics.tap()
        when (action) {
            ReplyAction.OPEN -> openReply()
            ReplyAction.CLOSE -> closeReply()
            ReplyAction.SPEAK -> {
                val r = state.reply ?: return
                if (r.stage == ReplyStage.LISTENING) { dictation.finish(); return }
                if (dictation.isBusy) return
                if (dictation.problem() != null) { startDictation(); return }
                r.error = null
                r.stage = ReplyStage.LISTENING
                state.panel = Panel.REPLY
                dictation.startIntent { said ->
                    val now = state.reply
                    if (now !== r) return@startIntent
                    if (said.isBlank()) {
                        r.error = getString(R.string.reply_heard_nothing)
                        r.stage = if (r.draft.isEmpty()) ReplyStage.PANEL else ReplyStage.DRAFT
                    } else {
                        r.typed = null
                        writeReply(r, said, said)
                    }
                }
            }
            ReplyAction.TYPE -> {
                val r = state.reply ?: return
                r.error = null
                r.stage = ReplyStage.TYPING
                state.panel = Panel.KEYS
            }
            ReplyAction.TYPED -> {
                val r = state.reply ?: return
                val typed = fieldText()
                if (typed.isBlank()) { r.error = getString(R.string.reply_type_first); state.message = r.error; return }
                r.typed = typed
                writeReply(r, typed, typed)
            }
            ReplyAction.QUICK -> {
                val r = state.reply ?: return
                val i = intent ?: return
                r.typed = null
                writeReply(r, getString(i.label), i.instruction)
            }
            ReplyAction.TONE -> {
                val r = state.reply ?: return
                val t = tone ?: return
                if (r.stage != ReplyStage.DRAFT) return
                val next = if (r.tone == t) null else t
                r.tone = next
                val cached = r.drafts[next]
                if (cached != null) { r.draft = cached.first; r.back = cached.second } else writeReply(r, r.intent, r.instruction, keepTone = true)
            }
            ReplyAction.INSERT -> {
                val r = state.reply ?: return
                val ic = currentInputConnection ?: return
                val typed = r.typed
                ic.beginBatchEdit()
                if (typed != null) {
                    // The typed intent is replaced by the reply (if it is still all that's in the field).
                    val before = ic.getTextBeforeCursor(10_000, 0)?.toString().orEmpty()
                    val after = ic.getTextAfterCursor(10_000, 0)?.toString().orEmpty()
                    if ((before + after).trim() == typed.trim()) ic.deleteSurroundingText(before.length, after.length)
                }
                ic.commitText(r.draft, 1)
                ic.endBatchEdit()
                // Answered: the ↩ goes away until the next copied message.
                if (state.freshClip == state.replyClip) state.freshClip = null
                state.replyClip = null
                closeReply()
            }
        }
    }

    private fun openReply() {
        val message = clips.find(state.replyClip)?.text ?: return
        if (dictation.isBusy) return
        val r = ReplyState(message)
        state.reply = r
        state.panel = Panel.REPLY
        if (!dictation.hasTextModel()) {
            r.error = getString(R.string.reply_no_model)
            return
        }
        // Gemma starts loading now, while the person chooses or speaks.
        lifecycleScope.launch { runCatching { dictation.textModel() } }
        // Already typed something: that is what to reply.
        val typed = fieldText()
        if (typed.isNotBlank()) {
            r.typed = typed
            writeReply(r, typed, typed)
        }
    }

    private fun closeReply() {
        replyJob?.cancel()
        replyJob = null
        if (state.reply?.stage == ReplyStage.LISTENING) dictation.cancel()
        if (state.reply != null) dictation.releaseTextModelSoon()
        state.reply = null
        if (state.panel == Panel.REPLY) state.panel = Panel.KEYS
    }

    /** Everything in the field (WhatsApp's message box is short). */
    private fun fieldText(): String {
        val ic = currentInputConnection ?: return ""
        val before = ic.getTextBeforeCursor(10_000, 0)?.toString().orEmpty()
        val after = ic.getTextAfterCursor(10_000, 0)?.toString().orEmpty()
        return (before + after).trim()
    }

    private fun writeReply(r: ReplyState, shown: String, instruction: String, keepTone: Boolean = false) {
        if (!keepTone) {
            r.drafts.clear()
            r.tone = null
        }
        r.intent = shown
        r.instruction = instruction
        r.error = null
        r.stage = ReplyStage.WRITING
        state.panel = Panel.REPLY
        replyJob?.cancel()
        replyJob = lifecycleScope.launch {
            try {
                val gemma = dictation.textModel()
                if (gemma == null) {
                    r.error = getString(R.string.reply_no_model)
                    r.stage = ReplyStage.PANEL
                    return@launch
                }
                val tone = r.tone
                val draft = Reply.write(gemma, r.message, instruction, tone)
                if (draft.isBlank()) error("empty")
                val back = Reply.backTranslation(draft, prefs.speakLanguage)
                r.drafts[tone] = draft to back
                if (state.reply !== r) return@launch
                r.draft = draft
                r.back = back
                r.stage = ReplyStage.DRAFT
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Throwable) {
                r.error = getString(R.string.reply_failed, e.message ?: e.javaClass.simpleName)
                Diagnostics.note(this@KlikIme, "reply: ${e.javaClass.simpleName}: ${e.message}")
                r.stage = if (r.draft.isEmpty()) ReplyStage.PANEL else ReplyStage.DRAFT
            } finally {
                dictation.releaseTextModelSoon()
            }
        }
    }

    override fun onSticker(ref: String) {
        haptics.tap()
        val ic = currentInputConnection ?: return
        val mime = Stickers.mimeFor(currentInputEditorInfo)
        if (mime == null) {
            state.message = getString(R.string.clip_image_not_supported)
            return
        }
        val file = Stickers.file(this, ref, mime)
        val uri = FileProvider.getUriForFile(this, "$packageName.clips", file)
        val content = InputContentInfo(uri, ClipDescription(getString(R.string.stickers), arrayOf(mime)))
        if (ic.commitContent(content, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)) {
            Stickers.addRecent(this, ref)
        } else {
            state.message = getString(R.string.clip_image_not_supported)
        }
    }

    override fun onEmoji(emoji: String) {
        haptics.tap()
        currentInputConnection?.commitText(emoji, 1)
        EmojiData.addRecent(this, emoji)
    }

    /** Finger down on the mic. Returns false if dictation can't start (and says why). */
    private fun startDictation(): Boolean {
        if (dictation.isBusy) return false
        when (dictation.problem()) {
            DictationProblem.MIC_PERMISSION -> {
                state.message = getString(R.string.dict_need_mic)
                startActivity(
                    Intent(this, SettingsActivity::class.java)
                        .putExtra(SettingsActivity.EXTRA_ASK_MIC, true)
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                )
                return false
            }
            DictationProblem.MODEL_MISSING, DictationProblem.CLOUD_KEY_MISSING -> {
                Diagnostics.note(this, "dictation: ${dictation.problem()} (${Dictation.speechModel(prefs)?.title ?: "cloud"})")
                state.message = getString(R.string.dict_need_model)
                startActivity(Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return false
            }
            null -> {
                state.panel = Panel.KEYS
                dictation.start()
                return true
            }
        }
    }

    override fun onDictation(action: DictationAction) {
        when (action) {
            DictationAction.START -> if (startDictation()) {
                state.dictation.pressing = true
                haptics.tap()
            }
            DictationAction.RELEASE -> state.dictation.pressing = false
            DictationAction.TRANSLATE -> {
                if (state.dictation.phase == DictationPhase.RECORDING && !state.dictation.translate) {
                    dictation.switchToTranslate()
                    haptics.double()
                }
                state.dictation.pressing = false
            }
            DictationAction.FINISH -> {
                haptics.tap()
                dictation.finish()
            }
            DictationAction.CANCEL -> {
                haptics.tap()
                dictation.cancel()
            }
            DictationAction.UNDO -> {
                haptics.tap()
                dictation.undo()
            }
        }
    }

    override fun onClipAction(action: ClipAction) {
        haptics.tap()
        val id = state.selectedClip
        when (action) {
            ClipAction.PIN -> id?.let { clips.pin(it) }
            ClipAction.UNPIN -> id?.let { clips.unpin(it) }
            ClipAction.SAVE -> id?.let { clips.save(it) }
            ClipAction.DELETE -> id?.let {
                clips.delete(it)
                if (state.freshClip == it) state.freshClip = null
            }
            ClipAction.RENAME -> {
                val clip = clips.find(id) ?: return
                state.editingClip = clip.id
                state.editingText = clip.name.orEmpty()
                state.layer = Layer.LETTERS
                state.panel = Panel.KEYS
            }
            ClipAction.CANCEL -> Unit
            ClipAction.RENAME_DONE -> {
                state.editingClip?.let { clips.rename(it, state.editingText) }
                state.editingClip = null
                state.panel = Panel.SAVED
            }
            ClipAction.RENAME_CANCEL -> {
                state.editingClip = null
                state.panel = Panel.SAVED
            }
        }
        state.selectedClip = null
    }

    // ---- clipboard ----

    private fun readClipboard() {
        val clip = try {
            clipboard.primaryClip
        } catch (e: SecurityException) {
            null
        } ?: return
        val desc = clip.description
        // Passwords and other hidden values are marked sensitive by the app that copied them.
        if (desc.extras?.getBoolean(EXTRA_IS_SENSITIVE) == true) return
        if (clip.itemCount == 0) return
        val item = clip.getItemAt(0)
        val uri = item.uri
        val imageMime = (0 until desc.mimeTypeCount).map { desc.getMimeType(it) }.firstOrNull { it.startsWith("image/") }
        if (uri != null && imageMime != null) {
            val source = uri.toString()
            state.replyClip = null
            clips.hasSource(source)?.let { markFresh(it.id); return }
            lifecycleScope.launch {
                val copied = withContext(Dispatchers.IO) { clips.copyImage(uri, imageMime) } ?: return@launch
                markFresh(clips.addImage(copied.first, copied.second, source).id)
            }
        } else {
            val text = item.text?.toString() ?: return
            if (text.isBlank()) return
            // A one-time code: its own chip, never kept in the history.
            OneTimeCode.find(text)?.let { code -> state.replyClip = null; showCode(code, text); return }
            val id = clips.addText(text).id
            markFresh(id)
            state.replyClip = if (Reply.canReplyTo(text)) id else null
        }
    }

    private var codeJob: kotlinx.coroutines.Job? = null

    /** Shows [code] for 5 minutes, then forgets it (and clears it from the clipboard if it's still there). */
    private fun showCode(code: String, copied: String) {
        state.freshCode = code
        state.freshClip = null
        codeJob?.cancel()
        codeJob = lifecycleScope.launch {
            kotlinx.coroutines.delay(OneTimeCode.LIFETIME_MS)
            if (state.freshCode == code) state.freshCode = null
            runCatching {
                if (clipboard.primaryClip?.getItemAt(0)?.text?.toString() == copied) clipboard.clearPrimaryClip()
            }
        }
    }

    private fun markFresh(id: Long) {
        state.freshClip = id
        freshAt = System.currentTimeMillis()
    }

    /** Pastes a clip into the current field. Returns false if the app can't take it. */
    private fun paste(clip: Clip): Boolean {
        val ic = currentInputConnection ?: return false
        if (!clip.isImage) {
            ic.commitText(clip.text.orEmpty(), 1)
            clips.markUsed(clip.id)
            return true
        }
        val file = clips.fileOf(clip)
        val mime = clip.mime ?: "image/png"
        val accepted = currentInputEditorInfo?.contentMimeTypes
            ?.any { ClipDescription.compareMimeTypes(mime, it) } == true
        if (file == null || !accepted) {
            state.message = getString(R.string.clip_image_not_supported)
            return false
        }
        val uri = FileProvider.getUriForFile(this, "$packageName.clips", file)
        val content = InputContentInfo(uri, ClipDescription(getString(R.string.clip_image), arrayOf(mime)))
        val ok = ic.commitContent(content, InputConnection.INPUT_CONTENT_GRANT_READ_URI_PERMISSION, null)
        if (!ok) {
            state.message = getString(R.string.clip_image_not_supported)
            return false
        }
        clips.markUsed(clip.id)
        return true
    }

    // ---- helpers ----

    private fun toggleShift() {
        val now = System.currentTimeMillis()
        state.shift = when (state.shift) {
            Shift.OFF -> Shift.ONCE
            Shift.ONCE -> if (now - lastShiftTap < DOUBLE_TAP_MS) Shift.LOCK else Shift.OFF
            Shift.LOCK -> Shift.OFF
        }
        lastShiftTap = now
    }

    private fun nextLanguage() {
        val i = languages.indexOf(state.letters.id)
        val next = languages[(i + 1) % languages.size]
        setLanguage(next)
        // Tell the system too, so its language button continues from the right place.
        tellSystem(next)
    }

    /** Makes Android's current keyboard language match Klik's. */
    private fun tellSystem(id: String) {
        val imm = getSystemService(InputMethodManager::class.java)
        if (imm.currentInputMethodSubtype?.getExtraValueOf("layout") == id) return
        val imi = imm.inputMethodList.firstOrNull { it.packageName == packageName } ?: return
        val subtype = (0 until imi.subtypeCount).map { imi.getSubtypeAt(it) }
            .firstOrNull { it.getExtraValueOf("layout") == id } ?: return
        runCatching { switchInputMethod(imi.id, subtype) }
    }

    /** Only switches Shift on at the start of a sentence, and only if the user turned it on. */
    private fun updateAutoShift() {
        if (!prefs.autoCapitalize || state.shift == Shift.LOCK || state.layer != Layer.LETTERS) return
        val info = currentInputEditorInfo ?: return
        val ic = currentInputConnection ?: return
        val caps = info.inputType != InputType.TYPE_NULL && ic.getCursorCapsMode(info.inputType) != 0
        state.shift = if (caps) Shift.ONCE else Shift.OFF
    }

    private fun enter() {
        val ic = currentInputConnection ?: return
        val info = currentInputEditorInfo
        val action = info?.imeOptions?.and(EditorInfo.IME_MASK_ACTION) ?: EditorInfo.IME_ACTION_NONE
        val noEnterAction = info != null && info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0
        val multiLine = info != null && info.inputType and InputType.TYPE_TEXT_FLAG_MULTI_LINE != 0
        when {
            !noEnterAction && action != EditorInfo.IME_ACTION_NONE && action != EditorInfo.IME_ACTION_UNSPECIFIED ->
                ic.performEditorAction(action)
            multiLine -> ic.commitText("\n", 1)
            else -> {
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_ENTER))
                ic.sendKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_ENTER))
            }
        }
    }

    private fun enterKind(info: EditorInfo): EnterKind {
        if (info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION != 0) return EnterKind.RETURN
        return when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEND -> EnterKind.SEND
            EditorInfo.IME_ACTION_SEARCH -> EnterKind.SEARCH
            EditorInfo.IME_ACTION_GO, EditorInfo.IME_ACTION_NEXT -> EnterKind.GO
            EditorInfo.IME_ACTION_DONE -> EnterKind.DONE
            else -> EnterKind.RETURN
        }
    }

    companion object {
        private const val DOUBLE_TAP_MS = 350L

        /** Longer texts take Gemma too long; select a part instead. */
        private const val FIX_MAX_CHARS = 4000
        private const val FRESH_MS = 3 * 60 * 1000L
        private const val EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE"
    }
}

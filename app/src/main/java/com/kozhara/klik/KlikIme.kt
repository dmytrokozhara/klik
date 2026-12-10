package com.kozhara.klik

import android.content.Intent
import android.inputmethodservice.InputMethodService
import android.text.InputType
import android.view.KeyEvent
import android.view.View
import android.view.WindowInsets
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.view.inputmethod.InputMethodSubtype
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

    private var lastShiftTap = 0L

    override fun onCreate() {
        super.onCreate()
        savedStateController.performRestore(null)
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_RESUME)

        prefs = Prefs(this)
        haptics = Haptics(this)
        languages = orderedLanguages()
        val lang = prefs.language?.takeIf { it in languages } ?: languages.first()
        state = KeyboardState(
            letters = Layouts.load(this, lang),
            symbols = Layouts.load(this, Layouts.SYMBOLS),
            symbols2 = Layouts.load(this, Layouts.SYMBOLS2),
        )
    }

    /** Ukrainian first, then English, then any other layout files, alphabetically. */
    private fun orderedLanguages(): List<String> {
        val all = Layouts.available(this)
        val preferred = listOf("uk", "en").filter { it in all }
        return preferred + (all - preferred.toSet())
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
                    Keyboard(state, this@KlikIme)
                }
            }
        }
    }

    override fun onStartInputView(info: EditorInfo, restarting: Boolean) {
        super.onStartInputView(info, restarting)
        haptics.enabled = prefs.haptics
        state.enter = enterKind(info)
        state.layer = when (info.inputType and InputType.TYPE_MASK_CLASS) {
            InputType.TYPE_CLASS_NUMBER, InputType.TYPE_CLASS_PHONE, InputType.TYPE_CLASS_DATETIME -> Layer.SYMBOLS
            else -> Layer.LETTERS
        }
        state.shift = Shift.OFF
        applySubtype(getSystemService(InputMethodManager::class.java).currentInputMethodSubtype)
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

    private fun setLanguage(id: String) {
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

    override fun onDestroy() {
        lifecycleRegistry.handleLifecycleEvent(Lifecycle.Event.ON_DESTROY)
        store.clear()
        super.onDestroy()
    }

    // ---- KeyboardListener ----

    override fun onPress() = haptics.tap()

    override fun onKey(key: Key, long: Boolean) {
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
            KeyType.GAP -> Unit
        }
    }

    override fun onToolbar(action: ToolbarAction) {
        haptics.tap()
        when (action) {
            ToolbarAction.SETTINGS -> startActivity(
                Intent(this, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            ToolbarAction.HIDE -> requestHideSelf(0)
            // Stage 1 stubs: voice, fix, clipboard and notes come in the next versions.
            ToolbarAction.VOICE, ToolbarAction.FIX, ToolbarAction.CLIPBOARD, ToolbarAction.NOTE ->
                state.message = getString(R.string.toolbar_coming_soon)
        }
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
        val imm = getSystemService(InputMethodManager::class.java)
        val imi = imm.inputMethodList.firstOrNull { it.packageName == packageName } ?: return
        val subtype = (0 until imi.subtypeCount).map { imi.getSubtypeAt(it) }
            .firstOrNull { it.getExtraValueOf("layout") == next } ?: return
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
    }
}

package com.kozhara.klik

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.view.inputmethod.InputConnection
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/** Which recogniser dictation uses. Offline ones need their model downloaded once. */
enum class SpeechChoice(val key: String, val model: SpeechModel?) {
    WHISPER("whisper", SpeechModel.WHISPER_TURBO),
    GEMMA_E2B("gemma_e2b", SpeechModel.GEMMA_E2B),
    GEMMA_E4B("gemma_e4b", SpeechModel.GEMMA_E4B),
    GEMINI("gemini", null);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: GEMMA_E2B
    }
}

enum class DictationPhase { IDLE, RECORDING, PROCESSING }

/** START = finger down on the mic; TRANSLATE = the mic was held, switch this dictation to UA → EN. */
enum class DictationAction { START, TRANSLATE, FINISH, CANCEL, UNDO }

/** "Put back what was there before": replaces [inserted] (just before the cursor) with [original]. */
data class DictationUndo(val label: Int, val shown: String, val inserted: String, val original: String)

/** What the toolbar and the strip above it show while dictating. */
class DictationState {
    var phase by mutableStateOf(DictationPhase.IDLE)
    var translate by mutableStateOf(false)
    var seconds by mutableStateOf(0.0)
    var levels by mutableStateOf(List(16) { 0f })
    var preview by mutableStateOf("")
    var status by mutableStateOf("")
    var undo by mutableStateOf<DictationUndo?>(null)
}

enum class DictationProblem { MIC_PERMISSION, MODEL_MISSING, CLOUD_KEY_MISSING }

/**
 * Dictation that writes straight into the text field.
 *
 * Recording starts the moment the mic is touched; the recogniser loads in parallel. About once a
 * second the current stretch of speech is recognised again and shown in the field as an
 * underlined draft; after ~6–12 s it is cut at a pause, recognised once more in full and
 * committed. When you finish, Gemini Nano tidies the text up in place (or, in translate mode,
 * turns the Ukrainian into English), and a strip offers to put back what you said.
 */
class Dictation(
    private val context: Context,
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    val ui: DictationState,
    private val input: () -> InputConnection?,
) {
    private val recorder = PcmRecorder()
    private val files = ModelFiles(context)
    private var engine: SpeechEngine? = null
    private var engineKey: String? = null
    private var session: Job? = null
    private var stop = CompletableDeferred<Unit>()

    /** Exactly what this session committed into the field, so it can be found and replaced. */
    private val inserted = StringBuilder()

    val isBusy: Boolean get() = ui.phase != DictationPhase.IDLE

    fun problem(): DictationProblem? {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return DictationProblem.MIC_PERMISSION
        }
        val model = SpeechChoice.of(prefs.speechEngine).model
        if (model != null && !files.isReady(model)) return DictationProblem.MODEL_MISSING
        if (model == null && prefs.geminiKey.isBlank()) return DictationProblem.CLOUD_KEY_MISSING
        return null
    }

    fun start() {
        if (isBusy) return
        recorder.start()
        ui.phase = DictationPhase.RECORDING
        ui.translate = false
        ui.seconds = 0.0
        ui.preview = ""
        ui.status = ""
        ui.undo = null
        inserted.clear()
        val signal = CompletableDeferred<Unit>()
        stop = signal
        session = scope.launch {
            try {
                runSession(signal)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (recorder.isRecording) recorder.stop()
                input()?.finishComposingText()
                ui.status = context.getString(R.string.dict_failed, e.message ?: e.javaClass.simpleName)
                ui.phase = DictationPhase.IDLE
            }
        }
    }

    /** The mic was held: this dictation becomes Ukrainian → English. Nothing has been typed yet. */
    fun switchToTranslate() {
        if (ui.phase != DictationPhase.RECORDING || ui.translate) return
        input()?.setComposingText("", 1)
        ui.translate = true
    }

    fun finish() {
        stop.complete(Unit)
    }

    /** Stop and remove whatever this dictation typed. */
    fun cancel() {
        session?.cancel()
        if (recorder.isRecording) recorder.stop()
        input()?.let { ic ->
            ic.setComposingText("", 1)
            ic.finishComposingText()
            replaceBeforeCursor(ic, inserted.toString(), "")
        }
        inserted.clear()
        ui.phase = DictationPhase.IDLE
        ui.preview = ""
        ui.status = ""
    }

    fun undo() {
        val u = ui.undo ?: return
        val ic = input() ?: return
        if (!replaceBeforeCursor(ic, u.inserted, u.original)) {
            ui.status = context.getString(R.string.dict_text_changed)
        }
        ui.undo = null
    }

    fun release() {
        cancel()
        engine?.close()
        engine = null
        engineKey = null
    }

    // ---------------- session ----------------

    private suspend fun runSession(signal: CompletableDeferred<Unit>) = coroutineScope {
        val loading = async { loadEngine() }
        val finals = mutableListOf<String>()
        var segStart = 0
        var lastInterim = 0L

        val meter = launch {
            while (isActive) {
                ui.seconds = recorder.seconds
                ui.levels = ui.levels.drop(1) + recorder.level
                if (!loading.isCompleted) ui.status = context.getString(R.string.dict_loading_model)
                else if (ui.status == context.getString(R.string.dict_loading_model)) ui.status = ""
                delay(80)
            }
        }

        while (!signal.isCompleted) {
            delay(120)
            if (!loading.isCompleted) continue
            val e = loading.await()
            val window = recorder.slice(segStart)
            val sec = window.size / SAMPLE_RATE.toDouble()
            if (sec >= FINAL_AFTER_SEC) {
                // Commit a finished stretch, cut at the quietest moment so no word is split.
                val cut = withContext(Dispatchers.Default) { Audio.quietCut(window, 6.0, FINAL_AFTER_SEC) }
                val text = e.transcribe(window.copyOf(cut))
                segStart += cut
                addFinal(finals, text)
            } else if (sec >= 1.0 && System.currentTimeMillis() - lastInterim > INTERIM_EVERY_MS) {
                val text = e.transcribe(window)
                lastInterim = System.currentTimeMillis()
                if (!signal.isCompleted) showInterim(finals, text)
            }
        }

        meter.cancel()
        val all = recorder.stop()
        ui.phase = DictationPhase.PROCESSING
        ui.status = context.getString(R.string.dict_finishing)
        val e = loading.await()
        val rest = all.copyOfRange(segStart.coerceAtMost(all.size), all.size)
        if (rest.size > SAMPLE_RATE / 3) {
            // If recognition fell behind, the rest can be long: keep pieces under the 30 s limit.
            for (piece in withContext(Dispatchers.Default) { Audio.split(rest) }) addFinal(finals, e.transcribe(piece))
        }
        input()?.finishComposingText()

        if (ui.translate) finishTranslate(finals) else finishPlain(finals)
        ui.preview = ""
        if (ui.status == context.getString(R.string.dict_finishing) ||
            ui.status == context.getString(R.string.dict_cleaning) ||
            ui.status == context.getString(R.string.dict_translating)
        ) ui.status = ""
        ui.phase = DictationPhase.IDLE
    }

    private fun showInterim(finals: List<String>, text: String) {
        if (ui.translate) {
            ui.preview = (finals + text).joinToString(" ").trim()
        } else {
            input()?.setComposingText(text, 1)
        }
    }

    private fun addFinal(finals: MutableList<String>, text: String) {
        val t = text.trim()
        if (t.isEmpty()) {
            if (!ui.translate) input()?.setComposingText("", 1)
            return
        }
        finals += t
        if (ui.translate) {
            ui.preview = finals.joinToString(" ")
        } else {
            val piece = "$t "
            input()?.commitText(piece, 1)
            inserted.append(piece)
        }
    }

    private suspend fun finishPlain(finals: List<String>) {
        val raw = inserted.toString()
        if (raw.isBlank()) {
            ui.status = context.getString(R.string.dict_empty)
            return
        }
        val mode = prefs.cleanup
        if (mode == "off") return
        ui.status = context.getString(R.string.dict_cleaning)
        val cleaned = try {
            Nano.cleanup(finals, useFull = mode != "fast").trim()
        } catch (e: Throwable) {
            ui.status = context.getString(R.string.dict_nano_unavailable)
            return
        }
        if (cleaned.isEmpty() || "$cleaned " == raw) return
        val ic = input() ?: return
        if (replaceBeforeCursor(ic, raw, "$cleaned ")) {
            ui.undo = DictationUndo(R.string.dict_undo_spoken, raw.trim(), "$cleaned ", raw)
        } else {
            ui.status = context.getString(R.string.dict_text_changed)
        }
    }

    private suspend fun finishTranslate(finals: List<String>) {
        val ua = finals.joinToString(" ").trim()
        if (ua.isEmpty()) {
            ui.status = context.getString(R.string.dict_empty)
            return
        }
        ui.status = context.getString(R.string.dict_translating)
        val english = try {
            Nano.translateToEnglish(finals, useFull = prefs.cleanup != "fast").trim()
        } catch (e: Throwable) {
            ""
        }
        val ic = input() ?: return
        if (english.isEmpty()) {
            // Translation failed: never lose what was said.
            ic.commitText("$ua ", 1)
            ui.status = context.getString(R.string.dict_nano_unavailable)
            return
        }
        ic.commitText("$english ", 1)
        ui.undo = DictationUndo(R.string.dict_undo_original, "UA: $ua", "$english ", "$ua ")
    }

    /** Replaces [old] right before the cursor with [new]; false if the field no longer ends with it. */
    private fun replaceBeforeCursor(ic: InputConnection, old: String, new: String): Boolean {
        if (old.isEmpty()) return false
        val before = ic.getTextBeforeCursor(old.length, 0)?.toString() ?: return false
        if (before != old) return false
        ic.beginBatchEdit()
        ic.deleteSurroundingText(old.length, 0)
        if (new.isNotEmpty()) ic.commitText(new, 1)
        ic.endBatchEdit()
        return true
    }

    /** Loads the recogniser ahead of time (when the keyboard starts), if its model is there. */
    fun preload() {
        if (problem() != null) return
        scope.launch { runCatching { loadEngine() } }
    }

    private val loadLock = Mutex()

    /** Keeps the recogniser loaded between dictations, so the next one starts at once. */
    private suspend fun loadEngine(): SpeechEngine = loadLock.withLock {
        val choice = SpeechChoice.of(prefs.speechEngine)
        val key = choice.key + "|" + prefs.geminiModel
        engine?.let { if (engineKey == key) return@withLock it }
        withContext(Dispatchers.Default) { engine?.close() }
        engine = null
        val model = choice.model
        val e = when {
            model == null -> GeminiCloudEngine(prefs.geminiKey.trim(), prefs.geminiModel.trim())
            model == SpeechModel.WHISPER_TURBO -> WhisperEngine.load(files.file(model).path, prefs)
            else -> GemmaEngine.load(files.file(model).path)
        }
        engine = e
        engineKey = key
        e
    }

    companion object {
        /** A stretch longer than this is cut at a pause and committed. */
        private const val FINAL_AFTER_SEC = 12.0

        /** How often the draft in the field is refreshed. */
        private const val INTERIM_EVERY_MS = 900L
    }
}

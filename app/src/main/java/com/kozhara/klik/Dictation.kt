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

/**
 * Where dictation is recognised: on the phone (Parakeet for its 25 languages, Whisper for the
 * rest; see [Dictation.speechModel]) or in Gemini's cloud.
 */
enum class SpeechChoice(val key: String, val model: SpeechModel?) {
    PARAKEET("parakeet", SpeechModel.PARAKEET),
    GEMINI("gemini", null);

    companion object {
        /** Older choices (Whisper, Gemma, the hybrid) are gone: they all become Parakeet. */
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: PARAKEET
    }
}

enum class DictationPhase { IDLE, RECORDING, PROCESSING }

/**
 * START = finger down on the mic (recording starts at once); RELEASE = it was a tap;
 * TRANSLATE = the mic was held, switch this dictation to translation (spoken → chosen language).
 */
enum class DictationAction { START, RELEASE, TRANSLATE, FINISH, CANCEL, UNDO }

/** "Put back what was there before": replaces [inserted] (just before the cursor) with [original]. */
data class DictationUndo(val label: Int, val shown: String, val inserted: String, val original: String)

/** What the toolbar and the strip above it show while dictating. */
class DictationState {
    var phase by mutableStateOf(DictationPhase.IDLE)
    var translate by mutableStateOf(false)
    /** Short names of the spoken and target languages, e.g. "UA" and "EN". */
    var fromBadge by mutableStateOf("")
    var toBadge by mutableStateOf("")
    var seconds by mutableStateOf(0.0)
    var levels by mutableStateOf(List(16) { 0f })
    var preview by mutableStateOf("")
    var status by mutableStateOf("")
    var undo by mutableStateOf<DictationUndo?>(null)
    /**
     * The finger is still on the mic. The toolbar keeps the mic button until it is released or
     * held long enough: swapping it out mid-press would cancel the hold and lose the release.
     */
    var pressing by mutableStateOf(false)
}

/** A stretch of speech [from, to) in samples and the text it became. */
private class Piece(val from: Int, val to: Int, val text: String)

enum class DictationProblem { MIC_PERMISSION, MODEL_MISSING, CLOUD_KEY_MISSING }

/**
 * Dictation that writes straight into the text field.
 *
 * Recording starts the moment the mic is touched; Parakeet loads in parallel (it is usually
 * loaded already). Twice a second the current stretch of speech is recognised again and shown
 * in the field as an underlined draft; after ~6–12 s it is cut at a pause, recognised once more
 * in full and committed. In translate mode Gemma translates into the chosen language at the end;
 * a tidy-up by Gemma is optional (Parakeet punctuates by itself). A strip offers to undo either.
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
    /** The loaded recogniser and its key, kept between dictations so the next one starts at once. */
    private var engine: SpeechEngine? = null
    private var engineKey: String? = null
    /** Gemma for text work, loaded the first time it's needed. */
    private var gemma: GemmaEngine? = null
    private var session: Job? = null
    private var stop = CompletableDeferred<Unit>()

    /** Exactly what this session committed into the field, so it can be found and replaced. */
    private val inserted = StringBuilder()

    /**
     * Set while the person says what to reply (see [startIntent]): nothing goes into the field,
     * the words go to [DictationState.preview] and, at the end, to this.
     */
    private var intentSink: ((String) -> Unit)? = null

    /**
     * Listens for what to reply: stops by itself after ~2 s of quiet once something was said
     * (or on [finish]), then hands the words to [onDone] ("" if nothing was heard).
     */
    fun startIntent(onDone: (String) -> Unit) {
        if (isBusy) return
        intentSink = onDone
        start()
    }

    private val inIntent get() = intentSink != null

    val isBusy: Boolean get() = ui.phase != DictationPhase.IDLE

    fun problem(): DictationProblem? {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return DictationProblem.MIC_PERMISSION
        }
        val model = speechModel(prefs)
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
        draft = ""
        val signal = CompletableDeferred<Unit>()
        stop = signal
        session = scope.launch {
            try {
                runSession(signal)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (recorder.isRecording) recorder.stop()
                Diagnostics.note(context, "dictation: ${e.javaClass.simpleName}: ${e.message}")
                intentSink?.let { sink -> intentSink = null; sink("") }
                input()?.finishComposingText()
                ui.status = context.getString(R.string.dict_failed, e.message ?: e.javaClass.simpleName)
                ui.phase = DictationPhase.IDLE
            }
        }
    }

    /** The mic was held: this dictation becomes a translation. Nothing has been typed yet. */
    fun switchToTranslate() {
        if (ui.phase != DictationPhase.RECORDING || ui.translate) return
        input()?.setComposingText("", 1)
        ui.fromBadge = (Languages.of(prefs.speakLanguage) ?: Languages.default()).badge
        ui.toBadge = (Languages.of(prefs.translateTo) ?: Languages.of("en")!!).badge
        ui.translate = true
    }

    fun finish() {
        ui.pressing = false
        stop.complete(Unit)
    }

    /** Stop and remove whatever this dictation typed. */
    fun cancel() {
        intentSink = null
        session?.cancel()
        if (recorder.isRecording) recorder.stop()
        input()?.let { ic ->
            ic.setComposingText("", 1)
            ic.finishComposingText()
            replaceBeforeCursor(ic, inserted.toString(), "")
        }
        inserted.clear()
        draft = ""
        ui.pressing = false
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
        gemma?.close()
        gemma = null
    }

    // ---------------- session ----------------

    /** The underlined draft currently shown after the committed text. */
    private var draft = ""

    private suspend fun runSession(signal: CompletableDeferred<Unit>) = coroutineScope {
        val loading = async { loadEngine() }
        // Parakeet redoes a few seconds in ~0.1 s; Whisper and the cloud need longer.
        val interimEvery = when (speechModel(prefs)) {
            SpeechModel.PARAKEET -> INTERIM_EVERY_MS
            SpeechModel.WHISPER_TURBO -> 1200L
            else -> 1500L
        }
        val pieces = mutableListOf<Piece>()
        var segStart = 0
        var lastInterim = 0L

        var spoke = false
        var lastLoud = System.currentTimeMillis()
        val meter = launch {
            while (isActive) {
                ui.seconds = recorder.seconds
                ui.levels = ui.levels.drop(1) + recorder.level
                if (inIntent) {
                    // Saying what to reply is short: stop after a pause, or at a minute.
                    val now = System.currentTimeMillis()
                    if (recorder.level > LOUD) { spoke = true; lastLoud = now }
                    if ((spoke && now - lastLoud > INTENT_PAUSE_MS) || recorder.seconds > 60) signal.complete(Unit)
                }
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
                val chunk = window.copyOf(cut)
                val text = if (Audio.hasSpeech(chunk)) e.transcribe(chunk) else ""
                addFinal(pieces, text, segStart, segStart + cut)
                segStart += cut
            } else if (sec >= 1.0 && System.currentTimeMillis() - lastInterim > interimEvery) {
                val text = if (Audio.hasSpeech(window)) e.transcribe(window) else ""
                lastInterim = System.currentTimeMillis()
                if (!signal.isCompleted) showInterim(pieces, text)
            }
        }

        meter.cancel()
        val all = recorder.stop()
        ui.phase = DictationPhase.PROCESSING
        ui.status = context.getString(R.string.dict_finishing)
        val e = loading.await()
        if (all.size - segStart > SAMPLE_RATE / 3) {
            // If recognition fell behind, the rest can be long: keep pieces under the 30 s limit.
            var at = segStart
            for (piece in withContext(Dispatchers.Default) { Audio.split(all.copyOfRange(segStart, all.size)) }) {
                addFinal(pieces, if (Audio.hasSpeech(piece)) e.transcribe(piece) else "", at, at + piece.size)
                at += piece.size
            }
        }
        draft = ""
        input()?.finishComposingText()

        val finals = pieces.map { it.text }.filter { it.isNotBlank() }
        val sink = intentSink
        intentSink = null
        when {
            sink != null -> sink(finals.joinToString(" ").trim())
            ui.translate -> finishTranslate(finals)
            else -> finishPlain(finals)
        }
        ui.preview = ""
        if (ui.status in listOf(R.string.dict_finishing, R.string.dict_cleaning, R.string.dict_translating)
                .map { context.getString(it) }
        ) ui.status = ""
        ui.phase = DictationPhase.IDLE
    }

    private fun committedText(pieces: List<Piece>) =
        pieces.filter { it.text.isNotBlank() }.joinToString("") { it.text.trim() + " " }

    private fun showInterim(pieces: List<Piece>, raw: String) {
        val text = Replacements.apply(prefs.replacements, raw)
        draft = text
        if (ui.translate || inIntent) {
            ui.preview = (committedText(pieces) + text).trim()
        } else {
            input()?.setComposingText(text, 1)
        }
    }

    private fun addFinal(pieces: MutableList<Piece>, text: String, from: Int, to: Int) {
        val t = Replacements.apply(prefs.replacements, text.trim())
        pieces += Piece(from, to, t)
        draft = ""
        if (t.isEmpty()) {
            if (!ui.translate && !inIntent) input()?.setComposingText("", 1)
            return
        }
        if (ui.translate || inIntent) {
            ui.preview = committedText(pieces).trim()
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
            val gemma = textModel() ?: run {
                ui.status = context.getString(R.string.dict_nano_unavailable)
                return
            }
            TextAi.cleanup(gemma, finals).trim().also { releaseTextModelSoon() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            ui.status = context.getString(R.string.dict_failed, e.message ?: e.javaClass.simpleName)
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
        val from = Languages.of(prefs.speakLanguage) ?: Languages.default()
        val to = Languages.of(prefs.translateTo) ?: Languages.of("en")!!
        val english = try {
            val fast = prefs.translateEngine != "gemma" && FastTranslate.supports(from.code) && FastTranslate.supports(to.code)
            if (fast) FastTranslate.translate(ua, from.code, to.code).trim()
            else textModel()?.let { TextAi.translate(it, finals, from.english, to.english).trim().also { releaseTextModelSoon() } }.orEmpty()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Diagnostics.note(context, "translate: ${e.javaClass.simpleName}: ${e.message}")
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
        ui.undo = DictationUndo(R.string.dict_undo_original, "${from.badge}: $ua", "$english ", "$ua ")
    }

    /** Replaces [old] right before the cursor with [new]; false if the field no longer ends with it. */
    private fun replaceBeforeCursor(ic: InputConnection, old: String, new: String, batch: Boolean = true): Boolean {
        if (old.isEmpty()) return false
        val before = ic.getTextBeforeCursor(old.length, 0)?.toString() ?: return false
        if (before != old) return false
        if (batch) ic.beginBatchEdit()
        ic.deleteSurroundingText(old.length, 0)
        if (new.isNotEmpty()) ic.commitText(new, 1)
        if (batch) ic.endBatchEdit()
        return true
    }

    /** Loads the recogniser ahead of time (when the keyboard starts), if its model is there. */
    fun preload() {
        if (problem() != null) return
        scope.launch { runCatching { loadEngine() } }
    }

    private val loadLock = Mutex()
    private val gemmaLock = Mutex()

    fun hasTextModel(): Boolean = files.isReady(SpeechModel.GEMMA_E4B)

    private var gemmaRelease: Job? = null

    /**
     * Gemma E4B for the deep ✦ check, the precise translation and the tidy-up; null if it isn't
     * downloaded. It takes ~3.7 GB of memory, so it is loaded only when asked for and let go a
     * minute after its last use ([releaseTextModelSoon]).
     */
    suspend fun textModel(): GemmaEngine? = gemmaLock.withLock {
        gemmaRelease?.cancel()
        if (!hasTextModel()) return@withLock null
        gemma ?: GemmaEngine.load(files.file(SpeechModel.GEMMA_E4B).path).also { gemma = it }
    }

    /** Frees Gemma's memory a minute from now, unless it's needed again before then. */
    fun releaseTextModelSoon() {
        gemmaRelease?.cancel()
        gemmaRelease = scope.launch {
            delay(60_000)
            gemmaLock.withLock {
                val g = gemma ?: return@withLock
                gemma = null
                withContext(Dispatchers.Default) { g.close() }
            }
        }
    }

    /** Loads (or reuses) the chosen recogniser; a different one loaded earlier is closed. */
    private suspend fun loadEngine(): SpeechEngine = loadLock.withLock {
        val model = speechModel(prefs)
        val lang = Languages.of(prefs.speakLanguage) ?: Languages.default()
        val key = when (model) {
            null -> "gemini|" + prefs.geminiModel + "|" + prefs.geminiKey.hashCode() + "|" + lang.code
            SpeechModel.WHISPER_TURBO -> "whisper|" + lang.code
            else -> model.name
        }
        engine?.takeIf { engineKey == key }?.let { return@withLock it }
        engine?.let { old -> withContext(Dispatchers.Default) { old.close() } }
        engine = null
        val e = when (model) {
            null -> GeminiCloudEngine(prefs.geminiKey.trim(), prefs.geminiModel.trim(), lang.english)
            SpeechModel.WHISPER_TURBO -> WhisperEngine.load(files.file(model).path, lang.code)
            else -> ParakeetEngine.load(files)
        }
        engine = e
        engineKey = key
        e
    }

    companion object {
        /**
         * The model that will hear the person: Parakeet for its 25 languages, Whisper for the
         * others; null = Gemini in the cloud.
         */
        fun speechModel(prefs: Prefs): SpeechModel? {
            if (SpeechChoice.of(prefs.speechEngine).model == null) return null
            val lang = Languages.of(prefs.speakLanguage) ?: Languages.default()
            return if (lang.parakeet) SpeechModel.PARAKEET else SpeechModel.WHISPER_TURBO
        }

        /** Saying what to reply: a level above this is speech; this much quiet after it ends it. */
        private const val LOUD = 0.05f
        private const val INTENT_PAUSE_MS = 2000L

        /** A stretch longer than this is cut at a pause and committed. */
        private const val FINAL_AFTER_SEC = 12.0

        /** How often the draft in the field is refreshed (Parakeet takes ~0.1 s for a few seconds). */
        private const val INTERIM_EVERY_MS = 500L
    }
}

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
 * Which recogniser dictation uses. Offline ones need their model downloaded once.
 * HYBRID: Gemma E2B on the GPU types a fast draft, Whisper on the CPU then quietly replaces it
 * with its more accurate text, a stretch at a time.
 */
enum class SpeechChoice(val key: String, val model: SpeechModel?, val refiner: SpeechModel? = null) {
    HYBRID("hybrid", SpeechModel.GEMMA_E2B, SpeechModel.WHISPER_TURBO),
    WHISPER("whisper", SpeechModel.WHISPER_TURBO),
    PARAKEET("parakeet", SpeechModel.PARAKEET),
    GEMMA_E2B("gemma_e2b", SpeechModel.GEMMA_E2B),
    GEMMA_E4B("gemma_e4b", SpeechModel.GEMMA_E4B),
    GEMINI("gemini", null);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: GEMMA_E2B
    }
}

enum class DictationPhase { IDLE, RECORDING, PROCESSING }

/**
 * START = finger down on the mic (recording starts at once); RELEASE = it was a tap;
 * TRANSLATE = the mic was held, switch this dictation to UA → EN.
 */
enum class DictationAction { START, RELEASE, TRANSLATE, FINISH, CANCEL, UNDO }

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
    /** Hybrid: how many seconds of speech Whisper still has to check (0 = caught up). */
    var refining by mutableStateOf(0)
    /**
     * The finger is still on the mic. The toolbar keeps the mic button until it is released or
     * held long enough: swapping it out mid-press would cancel the hold and lose the release.
     */
    var pressing by mutableStateOf(false)
}

/** A stretch of speech [from, to) in samples and the text it became. */
private class Piece(val from: Int, val to: Int, var text: String, var refined: Boolean)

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
    /** Loaded recognisers by key, kept between dictations so the next one starts at once. */
    private val engines = mutableMapOf<String, SpeechEngine>()
    private var session: Job? = null
    private var stop = CompletableDeferred<Unit>()

    /** Exactly what this session committed into the field, so it can be found and replaced. */
    private val inserted = StringBuilder()

    val isBusy: Boolean get() = ui.phase != DictationPhase.IDLE

    fun problem(): DictationProblem? {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return DictationProblem.MIC_PERMISSION
        }
        val choice = SpeechChoice.of(prefs.speechEngine)
        val model = choice.model
        if (model != null && !files.isReady(model)) return DictationProblem.MODEL_MISSING
        if (choice.refiner != null && !files.isReady(choice.refiner)) return DictationProblem.MODEL_MISSING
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
        ui.refining = 0
        inserted.clear()
        draft = ""
        refineBroken = false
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
        ui.pressing = false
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
        draft = ""
        ui.pressing = false
        ui.phase = DictationPhase.IDLE
        ui.preview = ""
        ui.status = ""
        ui.refining = 0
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
        engines.values.forEach { it.close() }
        engines.clear()
    }

    // ---------------- session ----------------

    /** The underlined draft currently shown after the committed text. */
    private var draft = ""

    private suspend fun runSession(signal: CompletableDeferred<Unit>) = coroutineScope {
        val choice = SpeechChoice.of(prefs.speechEngine)
        val loading = async { loadEngine(choice.key, choice.model) }
        val refining = choice.refiner?.let { r -> async { loadEngine(r.name, r) } }
        val pieces = mutableListOf<Piece>()
        var segStart = 0
        var lastInterim = 0L
        var recorded = false

        val meter = launch {
            while (isActive) {
                ui.seconds = recorder.seconds
                ui.levels = ui.levels.drop(1) + recorder.level
                if (!loading.isCompleted) ui.status = context.getString(R.string.dict_loading_model)
                else if (ui.status == context.getString(R.string.dict_loading_model)) ui.status = ""
                delay(80)
            }
        }

        // Hybrid: Whisper goes over the committed stretches behind the draft engine. It always
        // looks at ~30 s at once, so it waits for ~20 s of speech and does them together.
        val refiner = refining?.let { launch { refineLoop(pieces, it, { recorded }) } }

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
            } else if (sec >= 1.0 && System.currentTimeMillis() - lastInterim > INTERIM_EVERY_MS) {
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
        recorded = true

        if (refiner != null) {
            ui.status = context.getString(R.string.dict_refining)
            refiner.join()
        }
        ui.refining = 0

        val finals = pieces.map { it.text }.filter { it.isNotBlank() }
        if (ui.translate) finishTranslate(finals) else finishPlain(finals)
        ui.preview = ""
        if (ui.status in listOf(R.string.dict_finishing, R.string.dict_cleaning, R.string.dict_translating, R.string.dict_refining)
                .map { context.getString(it) }
        ) ui.status = ""
        ui.phase = DictationPhase.IDLE
    }

    private suspend fun refineLoop(pieces: MutableList<Piece>, loading: kotlinx.coroutines.Deferred<SpeechEngine>, recorded: () -> Boolean) {
        val whisper = try {
            loading.await()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            return // no Whisper: the draft simply stays
        }
        while (true) {
            val first = pieces.indexOfFirst { !it.refined }
            val done = recorded()
            if (first < 0) {
                ui.refining = 0
                if (done) return
                delay(200)
                continue
            }
            ui.refining = ((pieces.last().to - pieces[first].from) / SAMPLE_RATE)
            // Group pieces up to ~28 s (Whisper's window is 30 s).
            var last = first
            while (last + 1 < pieces.size && pieces[last + 1].to - pieces[first].from <= REFINE_MAX_SEC * SAMPLE_RATE) last++
            val span = (pieces[last].to - pieces[first].from) / SAMPLE_RATE.toDouble()
            val full = last + 1 < pieces.size || span >= REFINE_AFTER_SEC
            if (!full && !done) {
                delay(200)
                continue
            }
            val group = pieces.subList(first, last + 1).toList()
            val draftText = group.joinToString(" ") { it.text }.trim()
            val better = if (draftText.isEmpty()) "" else {
                // Nothing was heard by the draft engine: don't let Whisper invent words in silence.
                whisper.transcribe(recorder.range(group.first().from, group.last().to)).trim()
            }
            // The list may have grown meanwhile, but never shrinks before [first]: replace in place.
            val merged = Piece(group.first().from, group.last().to, better.ifEmpty { draftText }, true)
            val before = committedText(pieces)
            repeat(group.size) { pieces.removeAt(first) }
            pieces.add(first, merged)
            applyRefined(pieces, before)
        }
    }

    private fun committedText(pieces: List<Piece>) =
        pieces.filter { it.text.isNotBlank() }.joinToString("") { it.text.trim() + " " }

    /** Puts the refined text into the field (or the translate preview) in place of the draft. */
    private fun applyRefined(pieces: List<Piece>, before: String) {
        val after = committedText(pieces)
        if (ui.translate) {
            ui.preview = (after + draft).trim()
            return
        }
        if (after == before || refineBroken) return
        val ic = input() ?: return
        val same = before.commonPrefixWith(after).length
        val old = before.substring(same)
        val new = after.substring(same)
        ic.beginBatchEdit()
        if (draft.isNotEmpty()) ic.setComposingText("", 1)
        val ok = replaceBeforeCursor(ic, old, new, batch = false) || (old.isEmpty() && run { ic.commitText(new, 1); true })
        if (draft.isNotEmpty()) ic.setComposingText(draft, 1)
        ic.endBatchEdit()
        if (ok) {
            inserted.setLength(0)
            inserted.append(after)
        } else {
            // The person edited the text meanwhile: leave the field alone from now on.
            refineBroken = true
        }
    }

    private var refineBroken = false

    private fun showInterim(pieces: List<Piece>, text: String) {
        draft = text
        if (ui.translate) {
            ui.preview = (committedText(pieces) + text).trim()
        } else {
            input()?.setComposingText(text, 1)
        }
    }

    private fun addFinal(pieces: MutableList<Piece>, text: String, from: Int, to: Int) {
        val t = text.trim()
        pieces += Piece(from, to, t, refined = false)
        draft = ""
        if (t.isEmpty()) {
            if (!ui.translate) input()?.setComposingText("", 1)
            return
        }
        if (ui.translate) {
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
            TextAi.cleanup(gemma, finals).trim()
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
        val english = try {
            textModel()?.let { TextAi.translateToEnglish(it, finals).trim() }.orEmpty()
        } catch (e: CancellationException) {
            throw e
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

    /** Loads the recognisers ahead of time (when the keyboard starts), if their models are there. */
    fun preload() {
        if (problem() != null) return
        val choice = SpeechChoice.of(prefs.speechEngine)
        scope.launch {
            runCatching { loadEngine(choice.key, choice.model) }
            choice.refiner?.let { r -> runCatching { loadEngine(r.name, r) } }
        }
    }

    private val loadLock = Mutex()

    /** Gemma for text work: the one chosen in settings, else whichever is downloaded. */
    private fun textModelChoice(): SpeechModel? {
        val order = if (prefs.textModel == "e4b") listOf(SpeechModel.GEMMA_E4B, SpeechModel.GEMMA_E2B)
        else listOf(SpeechModel.GEMMA_E2B, SpeechModel.GEMMA_E4B)
        return order.firstOrNull { files.isReady(it) }
    }

    fun hasTextModel(): Boolean = textModelChoice() != null

    /** The Gemma used for clean-up, translation and the ✦ fix button; null if none is downloaded. */
    suspend fun textModel(): GemmaEngine? {
        val m = textModelChoice() ?: return null
        return loadEngine(m.name, m) as? GemmaEngine
    }

    /** Loads (or reuses) a recogniser; ones the current choice no longer needs are closed. */
    private suspend fun loadEngine(key: String, model: SpeechModel?): SpeechEngine = loadLock.withLock {
        val choice = SpeechChoice.of(prefs.speechEngine)
        val fullKey = if (model == null) key + "|" + prefs.geminiModel else model.name
        val wanted = setOfNotNull(choice.model?.name ?: (choice.key + "|" + prefs.geminiModel), choice.refiner?.name, textModelChoice()?.name, fullKey)
        for (k in engines.keys.toList()) if (k !in wanted) withContext(Dispatchers.Default) { engines.remove(k)?.close() }
        engines[fullKey]?.let { return@withLock it }
        val e = when {
            model == null -> GeminiCloudEngine(prefs.geminiKey.trim(), prefs.geminiModel.trim())
            model == SpeechModel.WHISPER_TURBO -> WhisperEngine.load(files.file(model).path, prefs)
            model == SpeechModel.PARAKEET -> ParakeetEngine.load(files)
            else -> GemmaEngine.load(files.file(model).path)
        }
        engines[fullKey] = e
        e
    }

    companion object {
        /** A stretch longer than this is cut at a pause and committed. */
        private const val FINAL_AFTER_SEC = 12.0

        /** How often the draft in the field is refreshed. */
        private const val INTERIM_EVERY_MS = 900L

        /** Hybrid: Whisper checks the text every ~8 s of speech, so little is left when you finish. */
        private const val REFINE_AFTER_SEC = 8.0
        private const val REFINE_MAX_SEC = 28
    }
}

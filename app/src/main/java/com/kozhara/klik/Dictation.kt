package com.kozhara.klik

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Which recogniser dictation uses. Offline ones need their model downloaded once. */
enum class SpeechChoice(val key: String, val model: SpeechModel?) {
    WHISPER("whisper", SpeechModel.WHISPER_TURBO),
    GEMMA_E2B("gemma_e2b", SpeechModel.GEMMA_E2B),
    GEMMA_E4B("gemma_e4b", SpeechModel.GEMMA_E4B),
    GEMINI("gemini", null);

    companion object {
        fun of(key: String) = entries.firstOrNull { it.key == key } ?: WHISPER
    }
}

enum class DictationPhase { IDLE, RECORDING, PROCESSING, RESULT }

enum class DictationAction { FINISH, CANCEL, INSERT, INSERT_RAW }

/** What the dictation panel shows. */
class DictationState {
    var phase by mutableStateOf(DictationPhase.IDLE)
    var seconds by mutableStateOf(0.0)
    var level by mutableStateOf(0f)
    var status by mutableStateOf("")
    var raw by mutableStateOf("")
    var cleaned by mutableStateOf<String?>(null)
}

enum class DictationProblem { MIC_PERMISSION, MODEL_MISSING, CLOUD_KEY_MISSING }

/**
 * Dictation: recording starts the instant the mic is tapped; the recogniser loads in parallel;
 * every ~15–28 s of speech (cut at a pause) is recognised while you keep talking; when you stop,
 * only the last piece is left, then Gemini Nano cleans the text up on the phone.
 */
class Dictation(
    private val context: Context,
    private val scope: CoroutineScope,
    private val prefs: Prefs,
    val ui: DictationState,
) {
    private val recorder = PcmRecorder()
    private val files = ModelFiles(context)
    private var engine: SpeechEngine? = null
    private var engineKey: String? = null
    private var session: Job? = null
    private var stop = CompletableDeferred<Unit>()

    val isRecording: Boolean get() = ui.phase == DictationPhase.RECORDING

    fun problem(): DictationProblem? {
        if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            return DictationProblem.MIC_PERMISSION
        }
        val choice = SpeechChoice.of(prefs.speechEngine)
        val model = choice.model
        if (model != null && !files.isReady(model)) return DictationProblem.MODEL_MISSING
        if (model == null && prefs.geminiKey.isBlank()) return DictationProblem.CLOUD_KEY_MISSING
        return null
    }

    fun start() {
        if (ui.phase == DictationPhase.RECORDING || ui.phase == DictationPhase.PROCESSING) return
        recorder.start()
        ui.phase = DictationPhase.RECORDING
        ui.seconds = 0.0
        ui.raw = ""
        ui.cleaned = null
        ui.status = ""
        val signal = CompletableDeferred<Unit>()
        stop = signal
        session = scope.launch {
            try {
                runSession(signal)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (recorder.isRecording) recorder.stop()
                ui.status = context.getString(R.string.dict_failed, e.message ?: e.javaClass.simpleName)
                ui.phase = DictationPhase.RESULT
            }
        }
    }

    /** Stop listening and process what was said. */
    fun finish() {
        stop.complete(Unit)
    }

    fun cancel() {
        session?.cancel()
        if (recorder.isRecording) recorder.stop()
        reset()
    }

    fun reset() {
        ui.phase = DictationPhase.IDLE
        ui.raw = ""
        ui.cleaned = null
        ui.status = ""
    }

    fun release() {
        cancel()
        engine?.close()
        engine = null
        engineKey = null
    }

    private suspend fun runSession(signal: CompletableDeferred<Unit>) = coroutineScope {
        val chunks = Channel<ShortArray>(Channel.UNLIMITED)
        val loading = async { loadEngine() }
        val pieces = mutableListOf<String>()
        var total = 0
        var done = 0

        // Recognises pieces as they arrive, while the user keeps talking.
        val worker = launch {
            val e = loading.await()
            for (c in chunks) {
                pieces += e.transcribe(c)
                done++
                if (ui.phase == DictationPhase.PROCESSING) {
                    ui.status = context.getString(R.string.dict_recognising, done, total)
                }
            }
        }

        var cut = 0
        while (!signal.isCompleted && isActive) {
            ui.seconds = recorder.seconds
            ui.level = recorder.level
            ui.status = if (loading.isCompleted) "" else context.getString(R.string.dict_loading_model)
            val pending = recorder.slice(cut)
            if (pending.size > 28 * SAMPLE_RATE) {
                val first = withContext(Dispatchers.Default) { Audio.split(pending).first() }
                cut += first.size
                total++
                chunks.send(first)
            }
            delay(100)
        }

        val all = recorder.stop()
        val tail = all.copyOfRange(cut.coerceAtMost(all.size), all.size)
        withContext(Dispatchers.Default) { Audio.split(tail) }.forEach {
            total++
            chunks.send(it)
        }
        chunks.close()
        ui.phase = DictationPhase.PROCESSING
        ui.status = context.getString(R.string.dict_recognising, done, total)
        worker.join()

        val raw = pieces.filter { it.isNotBlank() }.joinToString(" ").trim()
        ui.raw = raw
        if (raw.isEmpty()) {
            ui.status = context.getString(R.string.dict_empty)
            ui.phase = DictationPhase.RESULT
            return@coroutineScope
        }
        val mode = prefs.cleanup
        ui.cleaned = if (mode == "off") {
            raw
        } else {
            ui.status = context.getString(R.string.dict_cleaning)
            try {
                Nano.cleanup(pieces, useFull = mode != "fast").ifBlank { raw }
            } catch (e: Throwable) {
                ui.status = context.getString(R.string.dict_nano_unavailable)
                raw
            }
        }
        if (ui.status == context.getString(R.string.dict_cleaning)) ui.status = ""
        ui.phase = DictationPhase.RESULT
    }

    /** Keeps the recogniser loaded between dictations, so the next one starts processing at once. */
    private suspend fun loadEngine(): SpeechEngine {
        val choice = SpeechChoice.of(prefs.speechEngine)
        val key = choice.key + "|" + prefs.geminiModel
        engine?.let { if (engineKey == key) return it }
        withContext(Dispatchers.Default) { engine?.close() }
        engine = null
        val model = choice.model
        val e = when {
            model == null -> GeminiCloudEngine(prefs.geminiKey.trim(), prefs.geminiModel.trim())
            model == SpeechModel.WHISPER_TURBO -> WhisperEngine.load(files.file(model).path)
            else -> GemmaEngine.load(files.file(model).path)
        }
        engine = e
        engineKey = key
        return e
    }
}

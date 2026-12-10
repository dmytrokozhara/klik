package com.kozhara.klik

import android.annotation.SuppressLint
import android.app.DownloadManager
import android.content.Context
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.util.Base64
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Content
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.sqrt

const val SAMPLE_RATE = 16_000

// ---------------- Recording ----------------

/**
 * Records 16 kHz mono PCM from the moment [start] is called, so no words are lost at the start.
 * Keeps the whole recording in memory (10 minutes ≈ 19 MB); [slice] reads parts of it while
 * recording continues.
 */
class PcmRecorder {
    private var record: AudioRecord? = null
    private var thread: Thread? = null
    private val lock = Any()
    private var data = ShortArray(SAMPLE_RATE * 60)
    private var size = 0

    @Volatile var level = 0f
        private set

    val isRecording: Boolean get() = record != null

    val sampleCount: Int get() = synchronized(lock) { size }

    val seconds: Double get() = sampleCount / SAMPLE_RATE.toDouble()

    @SuppressLint("MissingPermission")
    fun start() {
        synchronized(lock) { size = 0 }
        val min = AudioRecord.getMinBufferSize(SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(
            MediaRecorder.AudioSource.VOICE_RECOGNITION, SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, maxOf(min, SAMPLE_RATE),
        )
        rec.startRecording()
        record = rec
        thread = Thread {
            val buf = ShortArray(SAMPLE_RATE / 10)
            while (record != null) {
                val n = rec.read(buf, 0, buf.size)
                if (n <= 0) continue
                var sum = 0.0
                for (i in 0 until n) sum += buf[i] * buf[i].toDouble()
                level = (sqrt(sum / n) / 8000.0).toFloat().coerceIn(0f, 1f)
                synchronized(lock) {
                    if (size + n > data.size) data = data.copyOf(maxOf(data.size * 2, size + n))
                    System.arraycopy(buf, 0, data, size, n)
                    size += n
                }
            }
        }.apply { start() }
    }

    /** Samples from [from] up to what has been recorded so far. */
    fun slice(from: Int): ShortArray = synchronized(lock) { data.copyOfRange(from.coerceAtMost(size), size) }

    /** Samples [from, to) of the current (or last) recording. */
    fun range(from: Int, to: Int): ShortArray = synchronized(lock) {
        data.copyOfRange(from.coerceIn(0, size), to.coerceIn(0, size))
    }

    /** Stops and returns the whole recording. */
    fun stop(): ShortArray {
        val rec = record ?: return ShortArray(0)
        record = null
        thread?.join(500)
        rec.stop()
        rec.release()
        level = 0f
        return synchronized(lock) { data.copyOf(size) }
    }
}

/**
 * Recognisers sometimes "say" things nobody said: Gemma (a chat model) can echo its own
 * instruction or label its answer, and Whisper invents stock phrases from video subtitles on
 * silence ("Дякую за перегляд", "Субтитри…"). These are removed sentence by sentence.
 */
object Transcript {
    private val leaks = listOf(
        // our own instructions to the models
        "transcribe", "transcription", "speech segment", "only output", "no newlines", "ukrainian text",
        "dictated text", "reply with", "corrected text", "the following", "output only",
        "ось транскрипц", "ось розшифров", "speech in ukrainian",
        // Whisper's subtitle hallucinations
        "дякую за перегляд", "дякуємо за перегляд", "субтитри зроб", "субтитри створ", "субтитрував",
        "редактор субтитрів", "підписуйтесь на канал", "підписуйтеся на канал", "ставте лайк",
        "продовження наступн", "amara.org", "dimatorzok",
        "thanks for watching", "thank you for watching", "subtitles by",
    )

    fun clean(raw: String): String {
        var t = raw.replace('\n', ' ').replace(Regex("\\s+"), " ").trim()
        // Labels and wrapping quotes: "Transcription: «…»", "Текст: …"
        t = t.replace(Regex("^(?i)(transcription|transcript|text|текст|транскрипція)\\s*:\\s*"), "")
        t = t.trim().removeSurrounding("\"").removeSurrounding("«", "»").trim()
        // Bracketed sound notes: [музика], (тиша), *noise*
        t = t.replace(Regex("[\\[(*][^\\])*]{0,40}[\\])*]"), " ").replace(Regex("\\s+"), " ").trim()
        val sentences = t.split(Regex("(?<=[.!?…])\\s+"))
        return sentences.filterNot { s -> val l = s.lowercase(); leaks.any { it in l } }.joinToString(" ").trim()
    }
}

object Audio {
    /**
     * True if [pcm] has at least ~0.3 s of something louder than its own background noise.
     * Silence and room noise are never sent to a recogniser, which is when they invent text.
     */
    fun hasSpeech(pcm: ShortArray): Boolean {
        val frame = SAMPLE_RATE * 30 / 1000
        val n = pcm.size / frame
        if (n < 10) return false
        val rms = DoubleArray(n) { f ->
            var sum = 0.0
            for (i in f * frame until (f + 1) * frame) sum += pcm[i] * pcm[i].toDouble()
            sqrt(sum / frame)
        }
        val floor = rms.sorted()[n / 5]
        val threshold = maxOf(350.0, floor * 2.5)
        return rms.count { it > threshold } >= 10
    }

    /**
     * Splits a long recording into pieces of at most [maxSec], cutting at the quietest
     * moment (a breath or pause) between [minSec] and [maxSec], so words are not cut in half.
     */
    fun split(pcm: ShortArray, minSec: Int = 15, maxSec: Int = 28): List<ShortArray> {
        val frame = SAMPLE_RATE * 30 / 1000
        val energy = DoubleArray(pcm.size / frame) { f ->
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) s += pcm[i] * pcm[i].toDouble()
            s / frame
        }
        val window = 10 // 300 ms
        val pieces = mutableListOf<ShortArray>()
        var start = 0
        while (pcm.size - start > maxSec * SAMPLE_RATE) {
            val from = (start + minSec * SAMPLE_RATE) / frame
            val to = minOf((start + maxSec * SAMPLE_RATE) / frame - window, energy.size - window)
            var best = to
            var bestE = Double.MAX_VALUE
            for (f in from..to) {
                var e = 0.0
                for (k in 0 until window) e += energy[f + k]
                if (e < bestE) { bestE = e; best = f }
            }
            val cut = (best + window / 2) * frame
            pieces += pcm.copyOfRange(start, cut)
            start = cut
        }
        if (pcm.size - start > SAMPLE_RATE / 2) pieces += pcm.copyOfRange(start, pcm.size)
        return pieces
    }

    /**
     * Sample index of the quietest 300 ms between [fromSec] and [toSec] (clamped to [pcm]), to cut
     * a running recording at a breath or pause.
     */
    fun quietCut(pcm: ShortArray, fromSec: Double, toSec: Double): Int {
        val frame = SAMPLE_RATE * 30 / 1000
        val frames = pcm.size / frame
        val window = 10
        val from = (fromSec * SAMPLE_RATE / frame).toInt().coerceIn(0, maxOf(0, frames - window))
        val to = (toSec * SAMPLE_RATE / frame).toInt().coerceIn(from, maxOf(from, frames - window))
        val energy = DoubleArray(frames) { f ->
            var s = 0.0
            for (i in f * frame until (f + 1) * frame) s += pcm[i] * pcm[i].toDouble()
            s
        }
        var best = to
        var bestE = Double.MAX_VALUE
        for (f in from..to) {
            var e = 0.0
            for (k in 0 until window) if (f + k < frames) e += energy[f + k]
            if (e < bestE) { bestE = e; best = f }
        }
        return ((best + window / 2) * frame).coerceIn(SAMPLE_RATE / 2, pcm.size)
    }

    fun toFloat(pcm: ShortArray) = FloatArray(pcm.size) { pcm[it] / 32768f }

    fun wav(pcm: ShortArray): ByteArray {
        val data = pcm.size * 2
        val b = ByteBuffer.allocate(44 + data).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()); b.putInt(36 + data); b.put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()); b.putInt(16); b.putShort(1); b.putShort(1)
        b.putInt(SAMPLE_RATE); b.putInt(SAMPLE_RATE * 2); b.putShort(2); b.putShort(16)
        b.put("data".toByteArray()); b.putInt(data)
        pcm.forEach { b.putShort(it) }
        return b.array()
    }
}

// ---------------- Engines ----------------

interface SpeechEngine : AutoCloseable {
    suspend fun transcribe(pcm: ShortArray): String
}

object WhisperNative {
    init {
        System.loadLibrary("klikwhisper")
    }

    external fun init(modelPath: String, useGpu: Boolean): Long
    external fun gpus(): ByteArray
    external fun transcribe(handle: Long, samples: FloatArray, language: String, threads: Int): ByteArray
    external fun free(handle: Long)
}

/** OpenAI Whisper through whisper.cpp, fully offline; on the GPU (Vulkan) when it can be. */
class WhisperEngine private constructor(private val handle: Long, val backend: String) : SpeechEngine {
    private val threads = (Runtime.getRuntime().availableProcessors() - 2).coerceIn(4, 8)

    override suspend fun transcribe(pcm: ShortArray): String = withContext(Dispatchers.Default) {
        Transcript.clean(String(WhisperNative.transcribe(handle, Audio.toFloat(pcm), "uk", threads), Charsets.UTF_8))
    }

    override fun close() = WhisperNative.free(handle)

    companion object {
        /**
         * Loads on the GPU if allowed, and proves it with a short warm-up. A GPU driver crash would
         * kill the keyboard, so a marker is set during the attempt: if the app died with it set,
         * the next load goes straight to the CPU and turns the GPU option off.
         */
        suspend fun load(path: String, prefs: Prefs): WhisperEngine = withContext(Dispatchers.Default) {
            if (prefs.whisperGpuAttempt) {
                prefs.whisperGpuAttempt = false
                prefs.whisperGpu = false
            }
            val gpus = String(WhisperNative.gpus(), Charsets.UTF_8)
            if (prefs.whisperGpu && gpus.isNotEmpty()) {
                prefs.whisperGpuAttempt = true
                val h = WhisperNative.init(path, true)
                if (h != 0L) {
                    val warm = WhisperNative.transcribe(h, FloatArray(SAMPLE_RATE), "uk", 4)
                    prefs.whisperGpuAttempt = false
                    return@withContext WhisperEngine(h, "GPU (Vulkan: $gpus)").also { warm.size }
                }
                prefs.whisperGpuAttempt = false
            }
            val h = WhisperNative.init(path, false)
            check(h != 0L) { "Whisper model failed to load" }
            WhisperEngine(h, if (gpus.isEmpty()) "CPU (no GPU found)" else "CPU")
        }
    }
}

/**
 * Gemma 4 with audio input through LiteRT-LM, fully offline.
 * [backend] says where it actually runs; [gpuError] says why the GPU was not used, if it wasn't.
 */
class GemmaEngine private constructor(
    private val engine: Engine,
    val backend: String,
    val gpuError: String?,
) : SpeechEngine {
    override suspend fun transcribe(pcm: ShortArray): String = withContext(Dispatchers.Default) {
        engine.createConversation().use { conversation ->
            conversation.sendMessage(
                Contents.of(
                    Content.AudioBytes(Audio.wav(pcm)),
                    Content.Text(
                        "Transcribe the following speech segment in Ukrainian into Ukrainian text. " +
                            "Only output the transcription, with no newlines."
                    ),
                )
            ).toString().let(Transcript::clean)
        }
    }

    override fun close() = engine.close()

    companion object {
        /** Tries the GPU first, then the CPU, and remembers which one worked. */
        suspend fun load(path: String): GemmaEngine = withContext(Dispatchers.Default) {
            val gpu = runCatching {
                Engine(EngineConfig(modelPath = path, backend = Backend.GPU(), audioBackend = Backend.CPU()))
                    .also { it.initialize() }
            }
            gpu.getOrNull()?.let { return@withContext GemmaEngine(it, "GPU", null) }
            val why = gpu.exceptionOrNull()?.let { it.message ?: it.javaClass.simpleName }
            android.util.Log.w("Klik", "Gemma: GPU backend failed, using CPU: $why")
            val cpu = Engine(EngineConfig(modelPath = path, backend = Backend.CPU(), audioBackend = Backend.CPU()))
                .also { it.initialize() }
            GemmaEngine(cpu, "CPU", why)
        }
    }
}

/** Google Gemini in the cloud, with the user's own API key. Needs internet. */
class GeminiCloudEngine(private val apiKey: String, private val model: String) : SpeechEngine {
    override suspend fun transcribe(pcm: ShortArray): String = withContext(Dispatchers.IO) {
        val body = JSONObject().put(
            "contents", JSONArray().put(
                JSONObject().put(
                    "parts", JSONArray()
                        .put(
                            JSONObject().put(
                                "inline_data", JSONObject()
                                    .put("mime_type", "audio/wav")
                                    .put("data", Base64.encodeToString(Audio.wav(pcm), Base64.NO_WRAP))
                            )
                        )
                        .put(
                            JSONObject().put(
                                "text",
                                "Transcribe this Ukrainian speech exactly as spoken, in Ukrainian. Output only the transcription."
                            )
                        )
                )
            )
        )
        val conn = URL("https://generativelanguage.googleapis.com/v1beta/models/$model:generateContent")
            .openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 15_000
            conn.readTimeout = 120_000
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("x-goog-api-key", apiKey)
            conn.outputStream.use { it.write(body.toString().toByteArray()) }
            val code = conn.responseCode
            val text = (if (code in 200..299) conn.inputStream else conn.errorStream)
                ?.bufferedReader()?.use { it.readText() }.orEmpty()
            check(code in 200..299) { "Gemini HTTP $code: ${text.take(300)}" }
            val parts = JSONObject(text).getJSONArray("candidates").getJSONObject(0)
                .getJSONObject("content").getJSONArray("parts")
            Transcript.clean((0 until parts.length()).joinToString("") { parts.getJSONObject(it).optString("text") })
        } finally {
            conn.disconnect()
        }
    }

    override fun close() = Unit
}

// ---------------- Model files ----------------

enum class SpeechModel(val title: String, val url: String, val file: String, val sizeMb: Int) {
    WHISPER_TURBO(
        "Whisper large-v3-turbo",
        "https://huggingface.co/ggerganov/whisper.cpp/resolve/main/ggml-large-v3-turbo-q5_0.bin",
        "ggml-large-v3-turbo-q5_0.bin", 547,
    ),
    GEMMA_E2B(
        "Gemma 4 E2B",
        "https://huggingface.co/litert-community/gemma-4-E2B-it-litert-lm/resolve/main/gemma-4-E2B-it.litertlm",
        "gemma-4-E2B-it.litertlm", 2583,
    ),
    GEMMA_E4B(
        "Gemma 4 E4B",
        "https://huggingface.co/litert-community/gemma-4-E4B-it-litert-lm/resolve/main/gemma-4-E4B-it.litertlm",
        "gemma-4-E4B-it.litertlm", 3654,
    ),
}

/** Downloads big model files with Android's download manager (resumable, shows a notification). */
class ModelFiles(val context: Context) {
    private val dm = context.getSystemService(DownloadManager::class.java)
    private val sp = context.getSharedPreferences("klik_models", Context.MODE_PRIVATE)

    init {
        // Files Klik used before and no longer needs (the GPU-only E4B build ignored audio).
        OBSOLETE.forEach { File(context.getExternalFilesDir("models"), it).delete() }
    }

    companion object {
        private val OBSOLETE = listOf("gemma-4-E4B-it-gpu.litertlm")
    }

    fun file(m: SpeechModel): File = File(context.getExternalFilesDir("models"), m.file)

    fun isReady(m: SpeechModel): Boolean = downloadId(m) == null && file(m).let { it.exists() && it.length() > 0 }

    private fun downloadId(m: SpeechModel): Long? = sp.getLong(m.name, -1).takeIf { it >= 0 }

    fun download(m: SpeechModel) {
        file(m).delete()
        val request = DownloadManager.Request(Uri.parse(m.url))
            .setTitle("Klik: ${m.title}")
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            .setDestinationInExternalFilesDir(context, "models", m.file)
        sp.edit().putLong(m.name, dm.enqueue(request)).apply()
    }

    fun delete(m: SpeechModel) {
        downloadId(m)?.let { dm.remove(it) }
        sp.edit().remove(m.name).apply()
        file(m).delete()
    }

    /** Human-readable state; also notices when a download has finished or failed. */
    fun status(m: SpeechModel): String {
        val id = downloadId(m) ?: return if (isReady(m)) "ready" else "not downloaded"
        dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (c == null || !c.moveToFirst()) {
                sp.edit().remove(m.name).apply()
                return if (isReady(m)) "ready" else "not downloaded"
            }
            val state = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return when (state) {
                DownloadManager.STATUS_SUCCESSFUL -> {
                    sp.edit().remove(m.name).apply()
                    "ready"
                }
                DownloadManager.STATUS_FAILED -> {
                    sp.edit().remove(m.name).apply()
                    "download failed"
                }
                DownloadManager.STATUS_PAUSED -> "paused (waiting for Wi-Fi or network)"
                else -> if (total > 0) "downloading ${done * 100 / total}%" else "downloading…"
            }
        }
    }
}

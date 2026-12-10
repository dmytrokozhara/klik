package com.kozhara.klik

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.Alignment
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Test bench for offline speech recognition: record once, then run the same recording
 * through Whisper, Gemma 4 and (optionally) Gemini in the cloud, and clean each result
 * with Gemma on the phone, as the keyboard does.
 */
class SpeechLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KlikTheme { SpeechLab(onBack = ::finish) } }
    }
}

private class EngineRun(val label: String, val model: SpeechModel?) {
    var status by mutableStateOf("")
    var text by mutableStateOf("")
    var pieces: List<String> = emptyList()
    var cleaned by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
}

private fun lastRecording(context: Context) = File(context.filesDir, "speech_lab_last.wav")

private fun loadLast(context: Context): ShortArray? {
    val f = lastRecording(context)
    if (!f.exists() || f.length() <= 44) return null
    val bytes = f.readBytes()
    val out = ShortArray((bytes.size - 44) / 2)
    ByteBuffer.wrap(bytes, 44, bytes.size - 44).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(out)
    return out
}

private fun fmt(seconds: Double) = "%d:%02d".format(seconds.toInt() / 60, seconds.toInt() % 60)

@Composable
private fun SpeechLab(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val prefs = remember { Prefs(context) }
    val files = remember { ModelFiles(context) }
    val recorder = remember { PcmRecorder() }

    var hasMic by remember {
        mutableStateOf(context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED)
    }
    val askMic = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { hasMic = it }

    var recording by remember { mutableStateOf(false) }
    var elapsed by remember { mutableStateOf(0.0) }
    var level by remember { mutableStateOf(0f) }
    var pcm by remember { mutableStateOf(loadLast(context)) }
    val statuses = remember { mutableStateMapOf<SpeechModel, String>() }

    val runs = remember {
        listOf(
            EngineRun("Whisper large-v3-turbo · offline", SpeechModel.WHISPER_TURBO),
            EngineRun("Parakeet v3 (NVIDIA) · offline", SpeechModel.PARAKEET),
            EngineRun("Gemma 4 E2B · offline", SpeechModel.GEMMA_E2B),
            EngineRun("Gemma 4 E4B · offline", SpeechModel.GEMMA_E4B),
            EngineRun("Gemini · cloud", null),
        )
    }

    LaunchedEffect(Unit) {
        while (true) {
            SpeechModel.entries.forEach { statuses[it] = files.status(it) }
            delay(1000)
        }
    }
    LaunchedEffect(recording) {
        while (recording) {
            elapsed = recorder.seconds
            level = recorder.level
            delay(100)
        }
    }

    SettingsPage("Speech test bench", onBack) {
        Text(
            "Record once, then compare how each recogniser handles the same recording. " +
                "Download models and add a Gemini key in Voice input.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp),
        )

        GroupLabel("Recording")
        Group({ shape ->
            SettingsBlock(shape) {
                if (!hasMic) {
                    Button(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow microphone") }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                        Button(onClick = {
                            if (!recording) {
                                recorder.start()
                                recording = true
                            } else {
                                val result = recorder.stop()
                                recording = false
                                pcm = result
                                runs.forEach { it.text = ""; it.cleaned = null; it.status = "" }
                                scope.launch(Dispatchers.IO) { lastRecording(context).writeBytes(Audio.wav(result)) }
                            }
                        }) { Text(if (recording) "Stop" else "Record") }
                        Text(
                            if (recording) "● ${fmt(elapsed)}"
                            else pcm?.let { "Last recording: ${fmt(it.size / SAMPLE_RATE.toDouble())}" } ?: "No recording yet",
                            style = MaterialTheme.typography.titleMedium,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                    if (recording) {
                        Box(
                            Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp))
                                .background(MaterialTheme.colorScheme.surfaceContainer)
                        ) {
                            Box(Modifier.fillMaxWidth(level).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                        }
                    }
                    Text(
                        "Speak as you normally dictate, 1 to 10 minutes. Recording starts the moment you tap.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        })

        GroupLabel("Recognisers")
        val audio = pcm
        runs.forEach { r ->
            val rm = r.model
            val ready = if (rm == null) prefs.geminiKey.isNotBlank() else statuses[rm] == "ready"
            val subtitle = r.status.ifEmpty {
                when {
                    rm == null && !ready -> "Add your key in Voice input"
                    rm != null && !ready -> (statuses[rm] ?: "…") + " · download in Voice input"
                    audio == null -> "Record something first"
                    else -> "Ready"
                }
            }
            val rows = mutableListOf<@Composable (Shape) -> Unit>()
            rows += { shape ->
                SettingsRow(
                    shape, r.label, subtitle = subtitle,
                    trailing = {
                        if (!r.busy && audio != null && ready && !recording) {
                            FilledTonalButton(onClick = { scope.launch { recognise(r, audio, files, prefs.geminiKey, prefs.geminiModel) } }) {
                                Text("Run")
                            }
                        }
                    },
                )
            }
            if (r.text.isNotEmpty()) {
                rows += { shape ->
                    SettingsBlock(shape) {
                        SelectionContainer {
                            Text(r.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                        }
                        if (!r.busy && r.cleaned == null) {
                            FilledTonalButton(onClick = { scope.launch { clean(r, files) } }) { Text("Tidy up with Gemma") }
                        }
                        r.cleaned?.let {
                            Text("After Gemma", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                            SelectionContainer {
                                Text(it, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
                            }
                        }
                    }
                }
            }
            Group(*rows.toTypedArray())
        }
    }
}

private suspend fun recognise(r: EngineRun, pcm: ShortArray, files: ModelFiles, key: String, model: String) {
    r.busy = true
    r.text = ""
    r.cleaned = null
    val audioSec = pcm.size / SAMPLE_RATE.toDouble()
    val chunks = withContext(Dispatchers.Default) { Audio.split(pcm) }
    val t0 = System.currentTimeMillis()
    r.status = "loading model…"
    val engine: SpeechEngine = try {
        val m = r.model
        if (m == null) {
            GeminiCloudEngine(key.trim(), model.trim())
        } else if (m == SpeechModel.WHISPER_TURBO) {
            WhisperEngine.load(files.file(m).path, Prefs(files.context))
        } else if (m == SpeechModel.PARAKEET) {
            ParakeetEngine.load(files)
        } else {
            GemmaEngine.load(files.file(m).path)
        }
    } catch (e: Throwable) {
        r.status = "could not load: ${e.message}"
        r.busy = false
        return
    }
    val loadSec = (System.currentTimeMillis() - t0) / 1000.0
    // Where did it run? For Gemma: GPU, or CPU with the reason the GPU failed. Whisper runs on the CPU.
    val where = when (engine) {
        is GemmaEngine -> if (engine.gpuError == null) "on GPU" else "on CPU (GPU failed: ${engine.gpuError.take(120)})"
        is WhisperEngine -> "on ${engine.backend}"
        is ParakeetEngine -> "on CPU"
        else -> "in the cloud"
    }
    val t1 = System.currentTimeMillis()
    val pieces = mutableListOf<String>()
    try {
        chunks.forEachIndexed { i, c ->
            r.status = "part ${i + 1} of ${chunks.size}…"
            pieces += engine.transcribe(c)
            r.text = pieces.joinToString(" ")
        }
        val workSec = (System.currentTimeMillis() - t1) / 1000.0
        val factor = workSec / audioSec
        r.status = "Ran %s. Loaded in %.1f s. Recognised %s of speech in %.1f s (×%.2f: %s). %d parts.".format(
            where, loadSec, fmt(audioSec), workSec, factor,
            if (factor < 1) "faster than you speak" else "slower than you speak",
            chunks.size,
        )
    } catch (e: Throwable) {
        r.status = "error: ${e.message}"
    } finally {
        withContext(Dispatchers.Default) { runCatching { engine.close() } }
    }
    r.pieces = pieces
    r.busy = false
}

private suspend fun clean(r: EngineRun, files: ModelFiles) {
    r.busy = true
    val t0 = System.currentTimeMillis()
    r.cleaned = try {
        // The same Gemma clean-up the keyboard does after dictation.
        val m = listOf(SpeechModel.GEMMA_E2B, SpeechModel.GEMMA_E4B).firstOrNull { files.isReady(it) }
            ?: error("download Gemma E2B first")
        val gemma = GemmaEngine.load(files.file(m).path)
        val text = try { TextAi.cleanup(gemma, r.pieces) } finally { withContext(Dispatchers.Default) { gemma.close() } }
        text + "\n\n(" + "%.1f".format((System.currentTimeMillis() - t0) / 1000.0) + " s)"
    } catch (e: Throwable) {
        "Error: ${e.message}"
    }
    r.busy = false
}


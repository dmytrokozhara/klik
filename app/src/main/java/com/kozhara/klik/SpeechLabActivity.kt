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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
 * with the on-device Gemini Nano.
 */
class SpeechLabActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { KlikTheme { SpeechLab() } }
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
private fun SpeechLab() {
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
    var geminiKey by remember { mutableStateOf(prefs.geminiKey) }
    var geminiModel by remember { mutableStateOf(prefs.geminiModel) }
    val statuses = remember { mutableStateMapOf<SpeechModel, String>() }

    val runs = remember {
        listOf(
            EngineRun("Whisper large-v3-turbo (offline)", SpeechModel.WHISPER_TURBO),
            EngineRun("Gemma 4 E2B (offline)", SpeechModel.GEMMA_E2B),
            EngineRun("Gemma 4 E4B (offline)", SpeechModel.GEMMA_E4B),
            EngineRun("Gemini (cloud, your key)", null),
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

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .safeDrawingPadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("Speech test bench", style = MaterialTheme.typography.headlineMedium, color = MaterialTheme.colorScheme.onSurface)
        Small("Record once, then compare how each model recognises the same recording. Offline models run on the phone.")

        // 1. Models
        Title("1. Models")
        SpeechModel.entries.forEach { m ->
            Card {
                Text("${m.title} · ${m.sizeMb} MB", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                Small(statuses[m] ?: "…")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    val st = statuses[m].orEmpty()
                    if (st == "not downloaded" || st == "download failed") {
                        OutlinedButton(onClick = { files.download(m) }) { Text("Download") }
                    } else {
                        OutlinedButton(onClick = { files.delete(m) }) { Text("Delete") }
                    }
                }
            }
        }
        Card {
            Text("Gemini in the cloud (optional)", fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
            Small("Your own key from aistudio.google.com. Used only when you run it here.")
            OutlinedTextField(
                value = geminiKey, onValueChange = { geminiKey = it; prefs.geminiKey = it },
                label = { Text("API key") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
                value = geminiModel, onValueChange = { geminiModel = it; prefs.geminiModel = it },
                label = { Text("Model") }, singleLine = true, modifier = Modifier.fillMaxWidth(),
            )
        }

        // 2. Record
        Title("2. Record")
        Small("Speak as you normally dictate, 1 to 10 minutes. Recording starts the moment you tap.")
        if (!hasMic) {
            Button(onClick = { askMic.launch(Manifest.permission.RECORD_AUDIO) }) { Text("Allow microphone") }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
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
                    if (recording) "● ${fmt(elapsed)}" else pcm?.let { "Recording: ${fmt(it.size / SAMPLE_RATE.toDouble())}" } ?: "No recording yet",
                    fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(top = 10.dp),
                )
            }
            if (recording) {
                Box(Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)).background(MaterialTheme.colorScheme.surfaceContainerHigh)) {
                    Box(Modifier.fillMaxWidth(level).fillMaxHeight().background(MaterialTheme.colorScheme.primary))
                }
            }
        }

        // 3. Recognise
        Title("3. Recognise")
        val audio = pcm
        runs.forEach { r ->
            Card {
                Text(r.label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                if (r.status.isNotEmpty()) Small(r.status)
                val rm = r.model
                val ready = if (rm == null) geminiKey.isNotBlank() else statuses[rm] == "ready"
                if (!r.busy && audio != null && ready && !recording) {
                    Button(onClick = { scope.launch { recognise(r, audio, files, geminiKey, geminiModel) } }) { Text("Run") }
                }
                if (r.text.isNotEmpty()) {
                    SelectionContainer { Text(r.text, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface) }
                    if (!r.busy && r.cleaned == null) {
                        OutlinedButton(onClick = { scope.launch { clean(r) } }) { Text("Clean up with Nano 4 Full") }
                    }
                }
                r.cleaned?.let {
                    Small("After Nano 4 Full:")
                    SelectionContainer { Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface) }
                }
            }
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
            WhisperEngine.load(files.file(m).path)
        } else {
            GemmaEngine.load(files.file(m).path)
        }
    } catch (e: Throwable) {
        r.status = "could not load: ${e.message}"
        r.busy = false
        return
    }
    val loadSec = (System.currentTimeMillis() - t0) / 1000.0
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
        r.status = "Loaded in %.1f s. Recognised %s of speech in %.1f s (×%.2f: %s). %d parts.".format(
            loadSec, fmt(audioSec), workSec, factor,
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

private suspend fun clean(r: EngineRun) {
    r.busy = true
    val t0 = System.currentTimeMillis()
    r.cleaned = try {
        val text = Nano.cleanup(r.pieces, useFull = true)
        text + "\n\n(" + "%.1f".format((System.currentTimeMillis() - t0) / 1000.0) + " s)"
    } catch (e: Throwable) {
        "Error: ${e.message}"
    }
    r.busy = false
}

@Composable
private fun Title(text: String) =
    Text(text, style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface)

@Composable
private fun Small(text: String) =
    Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Card(content: @Composable () -> Unit) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) { content() }
}

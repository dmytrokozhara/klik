package com.kozhara.klik

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.google.mlkit.genai.common.DownloadStatus
import com.google.mlkit.genai.common.FeatureStatus
import com.google.mlkit.genai.prompt.Generation
import com.google.mlkit.genai.prompt.GenerativeModel
import com.google.mlkit.genai.prompt.ModelPreference
import com.google.mlkit.genai.prompt.ModelReleaseStage
import com.google.mlkit.genai.prompt.generationConfig
import com.google.mlkit.genai.prompt.modelConfig
import kotlinx.coroutines.launch

/** One way to ask for the built-in model: stable or preview release, full or fast variant. */
private class ModelSlot(val label: String, val model: GenerativeModel) {
    var status by mutableStateOf("…")
    var name by mutableStateOf<String?>(null)
    var available by mutableStateOf(false)
    var downloadable by mutableStateOf(false)
    var output by mutableStateOf<String?>(null)
    var busy by mutableStateOf(false)
}

private const val SAMPLE =
    "привіт слухай я хотів тобі сказати що завтра зустріч переноситься на четвер бо в мене не " +
        "виходить а ще треба буде підготувати презентацію для клієнта там де про реформери і ціни " +
        "ну ти зрозумів і скинь мені будь ласка останню версію кп"

internal fun cleanupPrompt(text: String) =
    "Fix spelling, grammar and punctuation in the dictated text below, and split it into sentences " +
        "and paragraphs where natural. Keep the original words, style and language. Do not add, remove " +
        "or rephrase anything else. Reply with the corrected text only.\n\nText:\n$text"

/**
 * Developer check of the on-device model (Gemini Nano through ML Kit's Prompt API):
 * which variant this phone has, and how it handles a dictated text. Nothing leaves the phone.
 */
@Composable
fun AiLabSection() {
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf(SAMPLE) }
    val slots = remember {
        mutableStateListOf(
            ModelSlot("Stable · Full", Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.STABLE
                    preference = ModelPreference.FULL
                }
            })),
            ModelSlot("Stable · Fast", Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.STABLE
                    preference = ModelPreference.FAST
                }
            })),
            ModelSlot("Preview · Full", Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.PREVIEW
                    preference = ModelPreference.FULL
                }
            })),
            ModelSlot("Preview · Fast", Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.PREVIEW
                    preference = ModelPreference.FAST
                }
            })),
        )
    }

    LaunchedEffect(Unit) { slots.forEach { refresh(it) } }

    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text(
            "Built-in AI check",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            "Runs on the phone only. Shows which on-device model Android gives Klik and how it fixes dictated text.",
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Text to fix") },
            modifier = Modifier.fillMaxWidth(),
            minLines = 3,
        )
        slots.forEach { s ->
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Text(s.label, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(
                    "Status: ${s.status}" + (s.name?.let { "  ·  model: $it" } ?: ""),
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (s.downloadable && !s.busy) {
                        OutlinedButton(onClick = { scope.launch { download(s) } }) { Text("Download") }
                    }
                    if (s.available && !s.busy) {
                        Button(onClick = { scope.launch { test(s, input) } }) { Text("Fix the text") }
                    }
                }
                s.output?.let {
                    Text(it, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurface)
                }
            }
        }
    }
}

private suspend fun refresh(s: ModelSlot) {
    try {
        val status = s.model.checkStatus()
        s.available = status == FeatureStatus.AVAILABLE
        s.downloadable = status == FeatureStatus.DOWNLOADABLE
        s.status = when (status) {
            FeatureStatus.AVAILABLE -> "available"
            FeatureStatus.DOWNLOADABLE -> "can be downloaded"
            FeatureStatus.DOWNLOADING -> "downloading"
            FeatureStatus.UNAVAILABLE -> "not available on this phone"
            else -> "unknown ($status)"
        }
        if (s.available) s.name = runCatching { s.model.getBaseModelName() }.getOrNull()
    } catch (e: Exception) {
        s.status = "error: ${e.message}"
    }
}

private suspend fun download(s: ModelSlot) {
    s.busy = true
    try {
        s.model.download().collect { d ->
            s.status = when (d) {
                is DownloadStatus.DownloadCompleted -> "downloaded"
                is DownloadStatus.DownloadFailed -> "download failed"
                else -> "downloading…"
            }
        }
    } catch (e: Exception) {
        s.status = "download error: ${e.message}"
    }
    s.busy = false
    refresh(s)
}

private suspend fun test(s: ModelSlot, text: String) {
    s.busy = true
    s.output = "Working…"
    val started = System.currentTimeMillis()
    s.output = try {
        val response = s.model.generateContent(cleanupPrompt(text))
        val result = response.candidates.firstOrNull()?.text.orEmpty()
        val seconds = (System.currentTimeMillis() - started) / 1000.0
        "$result\n\n(${"%.1f".format(seconds)} s)"
    } catch (e: Exception) {
        "Error: ${e.message}"
    }
    s.busy = false
}

/** Light clean-up of dictated text with the on-device Gemini Nano (Full or Fast). */
object Nano {
    private var full: GenerativeModel? = null
    private var fast: GenerativeModel? = null

    private fun model(useFull: Boolean): GenerativeModel =
        if (useFull) {
            full ?: Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.STABLE
                    preference = ModelPreference.FULL
                }
            }).also { full = it }
        } else {
            fast ?: Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.STABLE
                    preference = ModelPreference.FAST
                }
            }).also { fast = it }
        }

    /**
     * Cleans [pieces] (e.g. one per recorded chunk) in groups that stay well under the model's
     * input limit, and joins them back into one text.
     */
    suspend fun cleanup(pieces: List<String>, useFull: Boolean = true): String {
        val groups = mutableListOf<StringBuilder>()
        pieces.filter { it.isNotBlank() }.forEach { p ->
            val last = groups.lastOrNull()
            if (last == null || last.length + p.length > 1200) groups += StringBuilder(p) else last.append(' ').append(p)
        }
        val m = model(useFull)
        val cleaned = mutableListOf<String>()
        for (g in groups) {
            cleaned += m.generateContent(cleanupPrompt(g.toString())).candidates.firstOrNull()?.text.orEmpty().trim()
        }
        return cleaned.joinToString("\n\n")
    }
}

package com.kozhara.klik

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.FilledTonalButton
import androidx.compose.ui.graphics.Shape
import androidx.compose.material3.MaterialTheme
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
            ModelSlot("Full · stable", Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.STABLE
                    preference = ModelPreference.FULL
                }
            })),
            ModelSlot("Fast · stable", Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.STABLE
                    preference = ModelPreference.FAST
                }
            })),
            ModelSlot("Full · preview", Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.PREVIEW
                    preference = ModelPreference.FULL
                }
            })),
            ModelSlot("Fast · preview", Generation.getClient(generationConfig {
                modelConfig = modelConfig {
                    releaseStage = ModelReleaseStage.PREVIEW
                    preference = ModelPreference.FAST
                }
            })),
        )
    }

    LaunchedEffect(Unit) { slots.forEach { refresh(it) } }

    Text(
        "Runs on the phone only. Shows which on-device model Android gives Klik and how it tidies up dictated text.",
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp),
    )
    Group({ shape ->
        SettingsBlock(shape) {
            KlikTextField(value = input, onValueChange = { input = it }, label = "Text to fix", minLines = 3)
        }
    })
    GroupLabel("Gemini Nano on this phone")
    val rows: List<@Composable (Shape) -> Unit> = slots.map { s ->
        val row: @Composable (Shape) -> Unit = { shape ->
            SettingsRow(
                shape, s.label,
                subtitle = s.status + (s.name?.let { " · $it" } ?: ""),
                trailing = {
                    if (s.downloadable && !s.busy) {
                        FilledTonalButton(onClick = { scope.launch { download(s) } }) { Text("Download") }
                    }
                    if (s.available && !s.busy) {
                        FilledTonalButton(onClick = { scope.launch { test(s, input) } }) { Text("Fix") }
                    }
                },
            )
        }
        row
    }
    Group(*rows.toTypedArray())
    slots.filter { it.output != null }.forEach { s ->
        Group({ shape ->
            SettingsBlock(shape) {
                Text(s.label, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                Text(s.output.orEmpty(), style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurface)
            }
        })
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
    private val PROMPT_ECHO = listOf(
        "dictated text", "reply with", "corrected text", "do not add", "fix spelling", "keep the original",
        "split it into", "keep the meaning", "here is", "here's",
    )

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

    /** Ukrainian (or mixed) dictation → clean English, in one step. */
    suspend fun translateToEnglish(pieces: List<String>, useFull: Boolean = true): String =
        run(pieces, useFull) { text ->
            "Translate the dictated text below into natural English. It may be in Ukrainian, English or a mix. " +
                "Fix spelling and punctuation. Keep the meaning exactly; do not add, remove or explain anything. " +
                "Reply with the English text only.\n\nText:\n$text"
        }

    /**
     * Cleans [pieces] (e.g. one per recorded chunk) in groups that stay well under the model's
     * input limit, and joins them back into one text.
     */
    suspend fun cleanup(pieces: List<String>, useFull: Boolean = true): String =
        run(pieces, useFull) { cleanupPrompt(it) }

    private suspend fun run(pieces: List<String>, useFull: Boolean, prompt: (String) -> String): String {
        val groups = mutableListOf<StringBuilder>()
        pieces.filter { it.isNotBlank() }.forEach { p ->
            val last = groups.lastOrNull()
            if (last == null || last.length + p.length > 1200) groups += StringBuilder(p) else last.append(' ').append(p)
        }
        val m = model(useFull)
        val cleaned = mutableListOf<String>()
        for (g in groups) {
            val out = m.generateContent(prompt(g.toString())).candidates.firstOrNull()?.text.orEmpty().trim()
                .replace(Regex("^(?i)(text|corrected text|translation|english|текст)\\s*:\\s*"), "").trim()
            // If the model echoed its instruction or answered something else, keep the input as is.
            val echoed = PROMPT_ECHO.any { it in out.lowercase() && it !in g.toString().lowercase() }
            cleaned += if (out.isEmpty() || echoed) g.toString() else out
        }
        return cleaned.joinToString("\n\n")
    }
}

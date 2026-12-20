package com.kozhara.klik

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

class SettingsActivity : ComponentActivity() {

    /** Bumped whenever we come back from system settings or a permission dialog, so states re-check. */
    private var refresh by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Diagnostics.catchCrashes(this)
        enableEdgeToEdge()
        if (intent.getBooleanExtra(EXTRA_ASK_MIC, false)) askMic()
        setContent {
            KlikTheme {
                SettingsApp(
                    start = if (intent.getStringExtra(EXTRA_SCREEN) == SCREEN_STICKERS) Screen.STICKERS else Screen.MAIN,
                    refresh = refresh,
                    isEnabled = ::isEnabled,
                    isSelected = ::isSelected,
                    askMic = ::askMic,
                    close = ::finish,
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        refresh++
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // The keyboard picker and permission prompts are dialogs: we only get focus back.
        if (hasFocus) refresh++
    }

    private fun askMic() = requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)

    private fun isEnabled(): Boolean =
        getSystemService(InputMethodManager::class.java)
            .enabledInputMethodList.any { it.packageName == packageName }

    private fun isSelected(): Boolean {
        val current = try {
            Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
        } catch (e: SecurityException) {
            null
        }
        return current?.startsWith("$packageName/") == true
    }

    companion object {
        const val EXTRA_ASK_MIC = "ask_mic"
        const val EXTRA_SCREEN = "screen"
        const val SCREEN_STICKERS = "stickers"
    }
}

private enum class Screen { MAIN, PREFERENCES, VOICE, AI, ABOUT, STICKERS }

private typealias RowFn = @Composable (Shape) -> Unit

@Composable
private fun SettingsApp(
    start: Screen,
    refresh: Int,
    isEnabled: () -> Boolean,
    isSelected: () -> Boolean,
    askMic: () -> Unit,
    close: () -> Unit,
) {
    var screen by rememberSaveable { mutableStateOf(start) }
    BackHandler(enabled = screen != Screen.MAIN) { screen = Screen.MAIN }
    val back = { screen = Screen.MAIN }
    when (screen) {
        Screen.MAIN -> MainScreen(refresh, isEnabled, isSelected, close) { screen = it }
        Screen.PREFERENCES -> PreferencesScreen(back)
        Screen.VOICE -> VoiceScreen(refresh, askMic, back)
        Screen.AI -> SettingsPage(stringResource(R.string.settings_ai), back) { AiScreen() }
        Screen.ABOUT -> AboutScreen(back)
        Screen.STICKERS -> StickersScreen(back)
    }
}

@Composable
private fun MainScreen(
    refresh: Int,
    isEnabled: () -> Boolean,
    isSelected: () -> Boolean,
    close: () -> Unit,
    open: (Screen) -> Unit,
) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val enabled = remember(refresh) { isEnabled() }
    val selected = remember(refresh) { isSelected() }
    var test by remember { mutableStateOf("") }

    SettingsPage(stringResource(R.string.settings_main_title), onBack = close) {
        UpdateSection()
        if (!enabled || !selected) {
            GroupLabel(stringResource(R.string.setup_label))
            Group(
                { shape ->
                    SettingsRow(
                        shape, stringResource(if (enabled) R.string.setup_step_enable_done else R.string.setup_step_enable),
                        icon = if (enabled) R.drawable.ic_check_circle else R.drawable.ic_keyboard,
                        onClick = { context.startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)) },
                    )
                },
                { shape ->
                    SettingsRow(
                        shape, stringResource(if (selected) R.string.setup_step_select_done else R.string.setup_step_select),
                        icon = if (selected) R.drawable.ic_check_circle else R.drawable.ic_radio_button_unchecked,
                        onClick = { context.getSystemService(InputMethodManager::class.java).showInputMethodPicker() },
                    )
                },
            )
            // A new install: bring back the settings and clips from a copy.
            BackupSection(restoreOnly = true)
        }

        Group(
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.settings_languages), icon = R.drawable.ic_language,
                    subtitle = "Українська, English",
                    onClick = { openLanguageSettings(context) },
                )
            },
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.settings_preferences), icon = R.drawable.ic_tune,
                    onClick = { open(Screen.PREFERENCES) },
                )
            },
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.stickers), icon = R.drawable.ic_sticker,
                    subtitle = stringResource(R.string.stickers_settings_summary),
                    onClick = { open(Screen.STICKERS) },
                )
            },
        )
        Group(
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.voice_title), icon = R.drawable.ic_mic,
                    subtitle = speechLabel(SpeechChoice.of(prefs.speechEngine)),
                    onClick = { open(Screen.VOICE) },
                )
            },
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.settings_ai), icon = R.drawable.ic_auto_awesome,
                    subtitle = stringResource(R.string.settings_ai_summary),
                    onClick = { open(Screen.AI) },
                )
            },
        )
        Group(
            { shape ->
                SettingsBlock(shape) {
                    KlikTextField(
                        value = test,
                        onValueChange = { test = it },
                        label = stringResource(R.string.setup_test_hint),
                        minLines = 2,
                    )
                }
            },
            { shape ->
                SettingsRow(shape, stringResource(R.string.settings_about), icon = R.drawable.ic_info, onClick = { open(Screen.ABOUT) })
            },
        )
    }
}

private fun openLanguageSettings(context: android.content.Context) {
    val imm = context.getSystemService(InputMethodManager::class.java)
    val id = imm.inputMethodList.firstOrNull { it.packageName == context.packageName }?.id
    val intent = Intent(Settings.ACTION_INPUT_METHOD_SUBTYPE_SETTINGS)
    if (id != null) intent.putExtra(Settings.EXTRA_INPUT_METHOD_ID, id)
    context.startActivity(intent)
}

private fun speechLabel(choice: SpeechChoice) = when (choice) {
    SpeechChoice.PARAKEET -> "Parakeet v3 (NVIDIA) · offline"
    SpeechChoice.GEMINI -> "Gemini · cloud"
}

@Composable
private fun PreferencesScreen(back: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    var haptics by remember { mutableStateOf(prefs.haptics) }
    var autoCap by remember { mutableStateOf(prefs.autoCapitalize) }
    var openMain by remember { mutableStateOf(prefs.openWithMainLanguage) }
    fun shotsAllowed() = context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED
    var shots by remember { mutableStateOf(shotsAllowed()) }
    val askShots = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { shots = shotsAllowed() }
    val toggleShots = {
        if (shotsAllowed()) {
            // Android doesn't let an app drop a permission itself: open its settings.
            context.startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, android.net.Uri.fromParts("package", context.packageName, null))
            )
        } else askShots.launch(Manifest.permission.READ_MEDIA_IMAGES)
    }
    SettingsPage(stringResource(R.string.settings_preferences), back) {
        Group(
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.settings_haptics),
                    onClick = { haptics = !haptics; prefs.haptics = haptics },
                    trailing = { Switch(checked = haptics, onCheckedChange = { haptics = it; prefs.haptics = it }) },
                )
            },
            { shape ->
                val main = (Languages.of(prefs.speakLanguage) ?: Languages.default()).native
                SettingsRow(
                    shape, stringResource(R.string.settings_open_main),
                    subtitle = stringResource(R.string.settings_open_main_summary, main),
                    onClick = { openMain = !openMain; prefs.openWithMainLanguage = openMain },
                    trailing = { Switch(checked = openMain, onCheckedChange = { openMain = it; prefs.openWithMainLanguage = it }) },
                )
            },
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.settings_autocap),
                    subtitle = stringResource(R.string.settings_autocap_summary),
                    onClick = { autoCap = !autoCap; prefs.autoCapitalize = autoCap },
                    trailing = { Switch(checked = autoCap, onCheckedChange = { autoCap = it; prefs.autoCapitalize = it }) },
                )
            },
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.settings_screenshots),
                    subtitle = stringResource(R.string.settings_screenshots_summary),
                    onClick = toggleShots,
                    trailing = { Switch(checked = shots, onCheckedChange = { toggleShots() }) },
                )
            },
        )
        BackupSection()
    }
}

@Composable
private fun VoiceScreen(refresh: Int, askMic: () -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val files = remember { ModelFiles(context) }
    var engine by remember { mutableStateOf(prefs.speechEngine) }
    var cleanup by remember { mutableStateOf(prefs.cleanup) }
    var geminiKey by remember { mutableStateOf(prefs.geminiKey) }
    var geminiModel by remember { mutableStateOf(prefs.geminiModel) }
    var speak by remember { mutableStateOf(prefs.speakLanguage) }
    var translateTo by remember { mutableStateOf(prefs.translateTo) }
    var picking by remember { mutableStateOf<String?>(null) }
    var translateEngine by remember { mutableStateOf(prefs.translateEngine) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    // The fast translator's language packs download in the background once the pair is known.
    fun prepareTranslation() {
        if (prefs.translateEngine == "gemma") return
        scope.launch { runCatching { FastTranslate.prepare(prefs.speakLanguage, prefs.translateTo) } }
    }
    val statuses = remember { mutableStateMapOf<SpeechModel, String>() }
    val micAllowed = remember(refresh) {
        context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    }
    LaunchedEffect(Unit) {
        while (true) {
            SpeechModel.entries.forEach { statuses[it] = files.status(it) }
            delay(1000)
        }
    }
    val keyMissing = stringResource(R.string.voice_key_missing)
    val keySaved = stringResource(R.string.voice_key_saved)
    val downloadLabel = stringResource(R.string.voice_download)

    SettingsPage(stringResource(R.string.voice_title), back) {
        if (!micAllowed) {
            Group({ shape ->
                SettingsRow(shape, stringResource(R.string.voice_mic), icon = R.drawable.ic_mic, onClick = askMic)
            })
        }

        GroupLabel(stringResource(R.string.voice_languages))
        val speakLang = Languages.of(speak) ?: Languages.default()
        val toLang = Languages.of(translateTo) ?: Languages.of("en")!!
        Group(
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.voice_speak),
                    subtitle = speakLang.native + if (speakLang.parakeet) "" else " · " + stringResource(R.string.voice_whisper_note),
                    onClick = { picking = "speak" },
                )
            },
            { shape ->
                SettingsRow(shape, stringResource(R.string.voice_translate_to), subtitle = toLang.native, onClick = { picking = "to" })
            },
        )
        picking?.let { which ->
            LanguageDialog(
                current = if (which == "speak") speak else translateTo,
                onPick = { code ->
                    if (which == "speak") { speak = code; prefs.speakLanguage = code } else { translateTo = code; prefs.translateTo = code }
                    picking = null
                    prepareTranslation()
                },
                onDismiss = { picking = null },
            )
        }

        GroupLabel(stringResource(R.string.voice_translate_engine))
        val translateRows: List<RowFn> = listOf(
            Triple("fast", R.string.voice_translate_fast, R.string.voice_translate_fast_note),
            Triple("gemma", R.string.voice_translate_gemma, R.string.voice_translate_gemma_note),
        ).map { (key, title, note) ->
            val choose = { translateEngine = key; prefs.translateEngine = key; prepareTranslation() }
            val r: RowFn = { shape ->
                SettingsRow(
                    shape, stringResource(title), subtitle = stringResource(note), onClick = choose,
                    trailing = { RadioButton(selected = translateEngine == key, onClick = choose) },
                )
            }
            r
        }
        Group(*translateRows.toTypedArray())

        GroupLabel(stringResource(R.string.voice_engine))
        val engineRows: List<RowFn> = SpeechChoice.entries.map { choice ->
            val r: RowFn = { shape ->
                // On the phone: Parakeet for its 25 languages, Whisper for the rest.
                val onDevice = if (speakLang.parakeet) SpeechModel.PARAKEET else SpeechModel.WHISPER_TURBO
                val models = if (choice.model == null) emptyList() else listOf(onDevice)
                val missing = models.firstOrNull { statuses[it] == "not downloaded" || statuses[it] == "download failed" }
                val status = if (models.isEmpty()) {
                    if (geminiKey.isBlank()) keyMissing else keySaved
                } else {
                    val size = "${models.sumOf { it.sizeMb }} MB · "
                    val states = models.map { statuses[it] ?: "…" }.distinct()
                    size + (states.singleOrNull() ?: models.joinToString(", ") { it.title + ": " + (statuses[it] ?: "…") })
                }
                SettingsRow(
                    shape, if (choice.model == null) speechLabel(choice) else onDevice.title + " · offline",
                    subtitle = status,
                    onClick = { engine = choice.key; prefs.speechEngine = choice.key },
                    trailing = {
                        if (missing != null) {
                            IconButton(onClick = { models.forEach { m -> if (statuses[m] == "not downloaded" || statuses[m] == "download failed") files.download(m) } }) {
                                Icon(painterResource(R.drawable.ic_download), downloadLabel, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
                            }
                        }
                        RadioButton(selected = engine == choice.key, onClick = { engine = choice.key; prefs.speechEngine = choice.key })
                    },
                )
            }
            r
        }
        Group(*engineRows.toTypedArray())
        GroupLabel(stringResource(R.string.voice_cleanup))
        val off = stringResource(R.string.voice_cleanup_off)
        val gemma = SpeechModel.GEMMA_E4B
        val gemmaStatus = statuses[gemma] ?: "…"
        val gemmaMissing = gemmaStatus == "not downloaded" || gemmaStatus == "download failed"
        val cleanupRows: List<RowFn> = listOf("full" to "Gemma 4 E4B · offline", "off" to off)
            .map { (key, label) ->
                val choose = {
                    cleanup = key
                    prefs.cleanup = key
                    // Choosing Gemma starts its download if it isn't on the phone yet.
                    if (key == "full" && gemmaMissing) files.download(gemma)
                }
                val r: RowFn = { shape ->
                    SettingsRow(
                        shape, label,
                        subtitle = if (key == "full") "${gemma.sizeMb} MB · $gemmaStatus" else null,
                        onClick = choose,
                        trailing = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                if (key == "full" && gemmaMissing) {
                                    IconButton(onClick = { files.download(gemma) }) {
                                        Icon(painterResource(R.drawable.ic_download), stringResource(R.string.voice_download), tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
                                    }
                                }
                                RadioButton(selected = (if (cleanup == "fast") "full" else cleanup) == key, onClick = choose)
                            }
                        },
                    )
                }
                r
            }
        Group(*cleanupRows.toTypedArray())

        GroupLabel(stringResource(R.string.voice_replacements))
        var replacements by remember { mutableStateOf(prefs.replacements) }
        Group({ shape ->
            SettingsBlock(shape) {
                Text(
                    stringResource(R.string.voice_replacements_note),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                KlikTextField(
                    value = replacements, onValueChange = { replacements = it; prefs.replacements = it },
                    label = stringResource(R.string.voice_replacements_label), minLines = 3,
                )
            }
        })

        GroupLabel("Gemini · cloud")
        Group(
            { shape ->
                SettingsBlock(shape) {
                    Text(
                        stringResource(R.string.voice_gemini_note),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    KlikTextField(
                        value = geminiKey, onValueChange = { geminiKey = it; prefs.geminiKey = it },
                        label = "API key", singleLine = true,
                    )
                    KlikTextField(
                        value = geminiModel, onValueChange = { geminiModel = it; prefs.geminiModel = it },
                        label = "Model", singleLine = true,
                    )
                }
            },
        )

        Group({ shape ->
            SettingsRow(
                shape, stringResource(R.string.voice_bench), icon = R.drawable.ic_science,
                subtitle = stringResource(R.string.voice_bench_summary),
                onClick = { context.startActivity(Intent(context, SpeechLabActivity::class.java)) },
            )
        })
    }
}

@Composable
private fun AboutScreen(back: () -> Unit) {
    val context = LocalContext.current
    val version = remember {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()
    }
    var diag by remember { mutableStateOf<String?>(null) }
    SettingsPage(stringResource(R.string.settings_about), back) {
        Group(
            { shape -> SettingsRow(shape, "Klik $version", subtitle = stringResource(R.string.setup_subtitle)) },
            { shape ->
                SettingsRow(
                    shape, "GitHub", icon = R.drawable.ic_open_in_new,
                    subtitle = "github.com/dmytrokozhara/klik",
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://github.com/dmytrokozhara/klik")))
                    },
                )
            },
            { shape -> SettingsRow(shape, stringResource(R.string.settings_license), subtitle = "Apache-2.0") },
            { shape ->
                SettingsRow(
                    shape, stringResource(R.string.diag_title), icon = R.drawable.ic_tune,
                    subtitle = stringResource(R.string.diag_summary),
                    onClick = { diag = Diagnostics.report(context) },
                )
            },
        )
        diag?.let { text ->
            androidx.compose.material3.AlertDialog(
                onDismissRequest = { diag = null },
                title = { Text(stringResource(R.string.diag_title)) },
                text = {
                    Text(
                        text,
                        fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.verticalScroll(rememberScrollState()),
                    )
                },
                confirmButton = {
                    TextButton(onClick = {
                        context.getSystemService(android.content.ClipboardManager::class.java)
                            .setPrimaryClip(android.content.ClipData.newPlainText("Klik diagnostics", text))
                        diag = null
                    }) { Text(stringResource(R.string.diag_copy)) }
                },
                dismissButton = { TextButton(onClick = { diag = null }) { Text(stringResource(R.string.cancel)) } },
            )
        }
        GroupLabel(stringResource(R.string.about_credits))
        val credits = listOf(
            "NVIDIA Parakeet TDT 0.6B v3" to "CC-BY-4.0 · speech recognition",
            "sherpa-onnx (k2-fsa)" to "Apache-2.0 · runs Parakeet",
            "OpenAI Whisper, whisper.cpp" to "MIT · speech in other languages",
            "Gemma 4 E4B (Google)" to "Gemma Terms of Use · translation, ✦ fix",
            "LiteRT-LM (Google)" to "Apache-2.0 · runs Gemma",
            "Hunspell" to "MPL-1.1 / GPL-2.0 / LGPL-2.1 · spell checking",
            "dict_uk (brown-uk)" to "MPL-1.1 / GPL / LGPL · Ukrainian dictionary",
            "LibreOffice dictionaries" to "each under its own licence · other languages",
            "Google ML Kit Translation" to "ML Kit Terms · fast offline translation",
            "FrequencyWords (Hermit Dave)" to "CC-BY-SA-4.0 · word frequencies",
            "Material Symbols" to "Apache-2.0 · icons",
            "Emoji metadata (Google Fonts)" to "Apache-2.0 · emoji order",
        )
        val creditRows: List<RowFn> = credits.map { (name, what) ->
            val r: RowFn = { shape -> SettingsRow(shape, name, subtitle = what) }
            r
        }
        Group(*creditRows.toTypedArray())
        UpdateSection(alwaysShow = true)
    }
}

/**
 * "Update available → Update": downloads the newest build from GitHub and opens Android's
 * installer as soon as it's downloaded. With [alwaysShow], also says when Klik is up to date.
 */
@Composable
private fun UpdateSection(alwaysShow: Boolean = false) {
    val context = LocalContext.current
    val updater = remember { Updater(context) }
    var latest by remember { mutableStateOf<Updater.Release?>(null) }
    var checked by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf(updater.progress()) }
    var installStarted by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        latest = updater.latest()
        checked = true
    }
    LaunchedEffect(Unit) {
        while (true) {
            progress = updater.progress()
            if (progress == 100 && !installStarted) {
                installStarted = true
                updater.install()
            }
            delay(700)
        }
    }

    val release = latest
    val available = release != null && release.build > updater.currentBuild
    if (!available && progress == null && !alwaysShow) return

    val p = progress
    val title = when {
        p == 100 -> stringResource(R.string.update_ready)
        p != null && p >= 0 -> stringResource(R.string.update_downloading, p)
        p == -1 -> stringResource(R.string.update_failed)
        available -> stringResource(R.string.update_available, release!!.name)
        !checked -> stringResource(R.string.update_checking)
        release == null -> stringResource(R.string.update_offline)
        else -> stringResource(R.string.update_latest)
    }
    Group({ shape ->
        SettingsRow(
            shape, title, icon = R.drawable.ic_download,
            subtitle = stringResource(R.string.update_current, updater.currentName),
            trailing = {
                when {
                    p == 100 -> FilledTonalButton(onClick = { updater.install() }) { Text(stringResource(R.string.update_install)) }
                    available && (p == null || p == -1) -> FilledTonalButton(onClick = {
                        installStarted = false
                        updater.download(release!!)
                        progress = 0
                    }) { Text(stringResource(R.string.update_button)) }
                }
            },
        )
    })
}

/** Gemma E4B: what it does, and downloading or removing it. */
@Composable
private fun AiScreen() {
    val context = LocalContext.current
    val files = remember { ModelFiles(context) }
    val m = SpeechModel.GEMMA_E4B
    var status by remember { mutableStateOf(files.status(m)) }
    LaunchedEffect(Unit) {
        while (true) {
            status = files.status(m)
            delay(1000)
        }
    }
    Group(
        { shape ->
            SettingsRow(
                shape, m.title,
                subtitle = stringResource(R.string.ai_gemma_summary) + "\n${m.sizeMb} MB · " + status,
                trailing = {
                    if (status == "not downloaded" || status == "download failed") {
                        IconButton(onClick = { files.download(m); status = files.status(m) }) {
                            Icon(painterResource(R.drawable.ic_download), stringResource(R.string.voice_download), tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
                        }
                    } else if (status == "ready") {
                        IconButton(onClick = { files.delete(m); status = files.status(m) }) {
                            Icon(painterResource(R.drawable.ic_delete), stringResource(R.string.ai_delete), tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(24.dp))
                        }
                    }
                },
            )
        },
    )
}

/** A list of languages to choose one from. */
@Composable
private fun LanguageDialog(current: String, onPick: (String) -> Unit, onDismiss: () -> Unit) {
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) }
        },
        text = {
            androidx.compose.foundation.lazy.LazyColumn {
                items(Languages.all.size) { i ->
                    val lang = Languages.all[i]
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPick(lang.code) }
                            .padding(vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = lang.code == current, onClick = { onPick(lang.code) })
                        Column(Modifier.padding(start = 4.dp)) {
                            Text(lang.native, style = MaterialTheme.typography.bodyLarge)
                            if (lang.native != lang.english) {
                                Text(lang.english, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        },
    )
}

/**
 * Backup: an encrypted copy of settings and Pinned/Saved clips in a file the person picks
 * (Google Drive works), refreshed weekly if they want, and restored from it with the password.
 */
@Composable
private fun BackupSection(restoreOnly: Boolean = false) {
    val context = LocalContext.current
    val prefs = remember { Prefs(context) }
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var weekly by remember { mutableStateOf(prefs.backupUri != null) }
    var note by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    // What the password dialog is for: "weekly", "once" (save a copy now) or "restore".
    var asking by remember { mutableStateOf<String?>(null) }
    var pendingPassword by remember { mutableStateOf("") }
    var restoreUri by remember { mutableStateOf<Uri?>(null) }

    val savedText = stringResource(R.string.backup_saved)
    val restoredText = stringResource(R.string.backup_restored)
    val failedText = stringResource(R.string.backup_failed)
    val wrongText = stringResource(R.string.backup_wrong_password)
    fun io(block: () -> String) {
        busy = true
        scope.launch {
            note = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching(block).getOrElse { e ->
                    if (e is Backup.WrongPassword) wrongText else failedText.format(e.message ?: e.javaClass.simpleName)
                }
            }
            busy = false
            weekly = prefs.backupUri != null
        }
    }

    val createWeekly = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> if (uri != null) io { Backup.enableWeekly(context, uri, pendingPassword); savedText } }
    val createOnce = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.CreateDocument("application/octet-stream")
    ) { uri -> if (uri != null) io { Backup.write(context, uri, pendingPassword); savedText } }
    val open = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        restoreUri = uri
        if (Backup.isEncrypted(context, uri)) asking = "restore"
        else io { restoredText.format(Backup.read(context, uri, null)) }
    }
    val fileName = "klik-backup.klik"

    asking?.let { purpose ->
        PasswordDialog(
            confirm = purpose != "restore",
            onDone = { pw ->
                asking = null
                pendingPassword = pw
                when (purpose) {
                    "weekly" -> createWeekly.launch(fileName)
                    "once" -> createOnce.launch(fileName)
                    "restore" -> restoreUri?.let { u -> io { restoredText.format(Backup.read(context, u, pw)) } }
                }
            },
            onDismiss = { asking = null },
        )
    }

    val last = prefs.lastBackupAt.takeIf { it > 0 }?.let {
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(it))
    }
    GroupLabel(stringResource(R.string.backup_title))
    val rows = mutableListOf<RowFn>()
    if (!restoreOnly) {
        val weeklyRow: RowFn = { shape ->
            SettingsRow(
                shape, stringResource(R.string.backup_weekly),
                subtitle = if (weekly) stringResource(R.string.backup_weekly_on, last ?: "—") else stringResource(R.string.backup_weekly_summary),
                onClick = { if (weekly) { Backup.disableWeekly(context); weekly = false } else asking = "weekly" },
                trailing = {
                    Switch(checked = weekly, onCheckedChange = { on ->
                        if (on) asking = "weekly" else { Backup.disableWeekly(context); weekly = false }
                    })
                },
            )
        }
        val saveRow: RowFn = { shape ->
            SettingsRow(
                shape, stringResource(R.string.backup_save), icon = R.drawable.ic_download,
                subtitle = stringResource(R.string.backup_save_summary),
                onClick = {
                    if (!busy) {
                        if (weekly) io { if (Backup.writeWeeklyNow(context)) savedText else failedText.format("") } else asking = "once"
                    }
                },
            )
        }
        rows.add(weeklyRow)
        rows.add(saveRow)
    }
    val restoreRow: RowFn = { shape ->
        SettingsRow(
            shape, stringResource(R.string.backup_restore), icon = R.drawable.ic_open_in_new,
            subtitle = if (busy) "…" else note ?: stringResource(R.string.backup_restore_summary),
            onClick = { if (!busy) open.launch(arrayOf("*/*")) },
        )
    }
    rows.add(restoreRow)
    Group(*rows.toTypedArray())
}

/** Asks for the backup password (twice when setting it). */
@Composable
private fun PasswordDialog(confirm: Boolean, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var a by remember { mutableStateOf("") }
    var b by remember { mutableStateOf("") }
    val ok = a.length >= 8 && (!confirm || a == b)
    androidx.compose.material3.AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(if (confirm) R.string.backup_password_new else R.string.backup_password_enter)) },
        text = {
            Column {
                if (confirm) {
                    Text(stringResource(R.string.backup_password_note), style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                androidx.compose.material3.TextField(
                    value = a, onValueChange = { a = it }, singleLine = true,
                    label = { Text(stringResource(R.string.backup_password)) },
                    visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth().padding(top = 12.dp),
                )
                if (confirm) {
                    androidx.compose.material3.TextField(
                        value = b, onValueChange = { b = it }, singleLine = true,
                        label = { Text(stringResource(R.string.backup_password_again)) },
                        visualTransformation = androidx.compose.ui.text.input.PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp),
                    )
                }
            }
        },
        confirmButton = { androidx.compose.material3.TextButton(onClick = { onDone(a) }, enabled = ok) { Text("OK") } },
        dismissButton = { androidx.compose.material3.TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

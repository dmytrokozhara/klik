package com.kozhara.klik

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.inputmethod.InputMethodManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

class SettingsActivity : ComponentActivity() {

    /** Bumped whenever we come back from system settings, so the setup steps re-check. */
    private var refresh by mutableIntStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val prefs = Prefs(this)
        if (intent.getBooleanExtra(EXTRA_ASK_MIC, false)) {
            requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 1)
        }
        setContent {
            KlikTheme {
                SettingsScreen(
                    refresh = refresh,
                    prefs = prefs,
                    isEnabled = ::isEnabled,
                    isSelected = ::isSelected,
                    openKeyboardSettings = {
                        startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                    },
                    showPicker = {
                        getSystemService(InputMethodManager::class.java).showInputMethodPicker()
                    },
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
        // The keyboard picker is a dialog, so we only get focus back, not onResume.
        if (hasFocus) refresh++
    }

    companion object {
        const val EXTRA_ASK_MIC = "ask_mic"
    }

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
}

@Composable
private fun SettingsScreen(
    refresh: Int,
    prefs: Prefs,
    isEnabled: () -> Boolean,
    isSelected: () -> Boolean,
    openKeyboardSettings: () -> Unit,
    showPicker: () -> Unit,
) {
    // Reading `refresh` makes these re-check after returning from system settings.
    val enabled = remember(refresh) { isEnabled() }
    val selected = remember(refresh) { isSelected() }
    var haptics by remember { mutableStateOf(prefs.haptics) }
    var autoCap by remember { mutableStateOf(prefs.autoCapitalize) }
    var test by remember { mutableStateOf("") }

    Column(
        Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface)
            .safeDrawingPadding()
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text(
            stringResource(R.string.setup_title),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
            stringResource(R.string.setup_subtitle),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(if (enabled) R.string.setup_step_enable_done else R.string.setup_step_enable),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (!enabled) {
            Button(onClick = openKeyboardSettings) { Text(stringResource(R.string.setup_step_enable_button)) }
        }

        Text(
            stringResource(if (selected) R.string.setup_step_select_done else R.string.setup_step_select),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
        )
        if (enabled && !selected) {
            Button(onClick = showPicker) { Text(stringResource(R.string.setup_step_select_button)) }
        } else if (selected) {
            OutlinedButton(onClick = showPicker) { Text(stringResource(R.string.setup_step_select_button)) }
        }

        OutlinedTextField(
            value = test,
            onValueChange = { test = it },
            label = { Text(stringResource(R.string.setup_test_hint)) },
            modifier = Modifier.fillMaxWidth(),
            minLines = 2,
        )

        Spacer(Modifier.height(8.dp))
        Text(
            stringResource(R.string.settings_title),
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurface,
        )
        SwitchRow(
            title = stringResource(R.string.settings_haptics),
            summary = null,
            checked = haptics,
            onChange = { haptics = it; prefs.haptics = it },
        )
        SwitchRow(
            title = stringResource(R.string.settings_autocap),
            summary = stringResource(R.string.settings_autocap_summary),
            checked = autoCap,
            onChange = { autoCap = it; prefs.autoCapitalize = it },
        )

        Spacer(Modifier.height(16.dp))
        VoiceSettings(prefs, refresh)
        Spacer(Modifier.height(16.dp))
        AiLabSection()
    }
}

@Composable
private fun SwitchRow(title: String, summary: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 16.sp, color = MaterialTheme.colorScheme.onSurface)
            if (summary != null) {
                Text(summary, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun VoiceSettings(prefs: Prefs, refresh: Int) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val files = remember { ModelFiles(context) }
    var engine by remember { mutableStateOf(prefs.speechEngine) }
    var cleanup by remember { mutableStateOf(prefs.cleanup) }
    val micAllowed = remember(refresh) {
        context.checkSelfPermission(android.Manifest.permission.RECORD_AUDIO) ==
            android.content.pm.PackageManager.PERMISSION_GRANTED
    }

    Text(
        stringResource(R.string.voice_title),
        style = MaterialTheme.typography.titleLarge,
        color = MaterialTheme.colorScheme.onSurface,
    )
    if (!micAllowed) {
        Button(onClick = {
            (context as? ComponentActivity)?.requestPermissions(arrayOf(android.Manifest.permission.RECORD_AUDIO), 1)
        }) { Text(stringResource(R.string.voice_mic)) }
    }
    Text(stringResource(R.string.voice_engine), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
    SpeechChoice.entries.forEach { choice ->
        val model = choice.model
        val label = when (choice) {
            SpeechChoice.WHISPER -> "Whisper large-v3-turbo · offline"
            SpeechChoice.GEMMA_E2B -> "Gemma 4 E2B · offline"
            SpeechChoice.GEMMA_E4B -> "Gemma 4 E4B · offline"
            SpeechChoice.GEMINI -> "Gemini · cloud, your key"
        }
        val note = remember(refresh) {
            if (model == null) (if (prefs.geminiKey.isBlank()) "no key yet" else "key saved")
            else if (files.isReady(model)) "downloaded" else "not downloaded"
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = engine == choice.key, onClick = { engine = choice.key; prefs.speechEngine = choice.key })
            Column {
                Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
                Text(note, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
    OutlinedButton(onClick = {
        context.startActivity(Intent(context, SpeechLabActivity::class.java))
    }) { Text(stringResource(R.string.voice_models)) }

    Text(stringResource(R.string.voice_cleanup), fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
    listOf("full" to "Gemini Nano 4 Full", "fast" to "Gemini Nano 4 Fast", "off" to "Off").forEach { (key, label) ->
        Row(verticalAlignment = Alignment.CenterVertically) {
            RadioButton(selected = cleanup == key, onClick = { cleanup = key; prefs.cleanup = key })
            Text(label, fontSize = 15.sp, color = MaterialTheme.colorScheme.onSurface)
        }
    }
}

package com.kozhara.klik

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import android.graphics.Typeface
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

internal val ROW_HEIGHT = 60.dp
internal val PANEL_HEIGHT = ROW_HEIGHT * 4
internal val TOOLBAR_HEIGHT = 44.dp
private val SYSTEM_BAR_HEIGHT = 48.dp
private const val LONG_PRESS_MS = 350L
/** Shorter hold on space to switch language: fast typists should not have to wait. */
private const val SPACE_LONG_PRESS_MS = 250L
private const val REPEAT_DELAY_MS = 400L
private const val REPEAT_INTERVAL_MS = 50L

@Composable
fun KlikTheme(content: @Composable () -> Unit) {
    val context = LocalContext.current
    val scheme = if (isSystemInDarkTheme()) {
        dynamicDarkColorScheme(context)
    } else {
        dynamicLightColorScheme(context)
    }
    MaterialTheme(colorScheme = scheme, typography = klikTypography, content = content)
}

/** Pixel's own fonts (Google Sans for headings, Google Sans Text for body); default font elsewhere. */
private val googleSans = FontFamily(Typeface.create("google-sans", Typeface.NORMAL))
private val googleSansText = FontFamily(Typeface.create("google-sans-text", Typeface.NORMAL))

private val klikTypography: Typography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontFamily = googleSans),
        displayMedium = t.displayMedium.copy(fontFamily = googleSans),
        displaySmall = t.displaySmall.copy(fontFamily = googleSans),
        headlineLarge = t.headlineLarge.copy(fontFamily = googleSans),
        headlineMedium = t.headlineMedium.copy(fontFamily = googleSans),
        headlineSmall = t.headlineSmall.copy(fontFamily = googleSans),
        titleLarge = t.titleLarge.copy(fontFamily = googleSans),
        titleMedium = t.titleMedium.copy(fontFamily = googleSans),
        titleSmall = t.titleSmall.copy(fontFamily = googleSans),
        bodyLarge = t.bodyLarge.copy(fontFamily = googleSans),
        bodyMedium = t.bodyMedium.copy(fontFamily = googleSansText),
        bodySmall = t.bodySmall.copy(fontFamily = googleSansText),
        labelLarge = t.labelLarge.copy(fontFamily = googleSans),
        labelMedium = t.labelMedium.copy(fontFamily = googleSansText),
        labelSmall = t.labelSmall.copy(fontFamily = googleSansText),
    )
}

@Composable
fun Keyboard(state: KeyboardState, store: ClipStore, listener: KeyboardListener) {
    Column(
        Modifier
            .fillMaxWidth()
            .background(MaterialTheme.colorScheme.surfaceContainer)
            .padding(horizontal = 3.dp, vertical = 2.dp)
    ) {
        Toolbar(state, store, listener)
        when (state.panel) {
            Panel.KEYS -> KeyRows(state, listener)
            Panel.CLIPBOARD -> ClipboardPanel(state, store, listener, Modifier.height(PANEL_HEIGHT))
            Panel.SAVED -> SavedPanel(state, store, listener, Modifier.height(PANEL_HEIGHT))
            Panel.EMOJI -> EmojiPanel(state, listener, Modifier.height(PANEL_HEIGHT))
            Panel.DICTATION -> DictationPanel(state.dictation, listener, Modifier.height(PANEL_HEIGHT))
        }
        // Android draws its own bar here: hide keyboard on the left, language on the right.
        // The reported inset only covers the gesture handle, so keep the bar's full height free.
        val navBar = with(LocalDensity.current) { state.navBarInset.toDp() }
        Spacer(Modifier.height(maxOf(navBar, SYSTEM_BAR_HEIGHT)))
    }
}

@Composable
private fun KeyRows(state: KeyboardState, listener: KeyboardListener) {
    state.visible.rows.forEach { row ->
        Row(
            Modifier
                .fillMaxWidth()
                .height(ROW_HEIGHT)
        ) {
            row.forEach { key ->
                KeyCell(
                    key = key,
                    state = state,
                    listener = listener,
                    modifier = Modifier.weight(key.width),
                )
            }
        }
    }
}

@Composable
private fun Toolbar(state: KeyboardState, store: ClipStore, listener: KeyboardListener) {
    val message = state.message
    LaunchedEffect(message) {
        if (message != null) {
            delay(1800)
            state.message = null
        }
    }
    Row(
        Modifier
            .fillMaxWidth()
            .height(TOOLBAR_HEIGHT),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val editing = state.editingClip
        val selected = store.find(state.selectedClip)
        when {
            editing != null -> RenameBar(state, listener)
            selected != null -> ClipActionBar(selected, listener)
            else -> {
                when (state.panel) {
                    Panel.KEYS, Panel.CLIPBOARD, Panel.DICTATION -> {
                        ToolbarButton(
                            R.drawable.ic_mic, R.string.toolbar_voice,
                            active = state.panel == Panel.DICTATION,
                        ) { listener.onToolbar(ToolbarAction.VOICE) }
                        ToolbarButton(R.drawable.ic_auto_awesome, R.string.toolbar_fix) { listener.onToolbar(ToolbarAction.FIX) }
                        ToolbarButton(
                            R.drawable.ic_content_paste, R.string.toolbar_clipboard,
                            active = state.panel == Panel.CLIPBOARD,
                        ) { listener.onToolbar(ToolbarAction.CLIPBOARD) }
                        ToolbarButton(R.drawable.ic_edit_note, R.string.toolbar_note) { listener.onToolbar(ToolbarAction.NOTE) }
                    }
                    Panel.SAVED -> {
                        ToolbarButton(R.drawable.ic_arrow_back, R.string.toolbar_back) { listener.onToolbar(ToolbarAction.BACK) }
                        Text(
                            stringResource(R.string.saved_title),
                            color = MaterialTheme.colorScheme.onSurface,
                            fontSize = 16.sp,
                        )
                    }
                    Panel.EMOJI -> EmojiTabs(state)
                }
                if (state.panel != Panel.EMOJI) Box(Modifier.weight(1f).padding(horizontal = 4.dp), contentAlignment = Alignment.Center) {
                    val fresh = store.find(state.freshClip)
                    when {
                        message != null -> Text(
                            text = message,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        fresh != null && state.panel == Panel.KEYS -> FreshChip(fresh, store) { listener.onFreshTap() }
                    }
                }
                when (state.panel) {
                    Panel.KEYS -> ToolbarButton(R.drawable.ic_settings, R.string.toolbar_settings) {
                        listener.onToolbar(ToolbarAction.SETTINGS)
                    }
                    Panel.CLIPBOARD, Panel.SAVED -> ToolbarButton(R.drawable.ic_keyboard, R.string.toolbar_keyboard) {
                        listener.onToolbar(ToolbarAction.KEYBOARD)
                    }
                    Panel.EMOJI, Panel.DICTATION -> Unit
                }
            }
        }
    }
}

@Composable
internal fun ToolbarButton(
    @DrawableRes icon: Int,
    description: Int,
    active: Boolean = false,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(TOOLBAR_HEIGHT)
            .clip(CircleShape)
            .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(icon),
            contentDescription = stringResource(description),
            tint = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
    }
}

private fun hasLongAction(key: Key): Boolean =
    (key.type == KeyType.CHAR && key.alt != null) || key.type == KeyType.LANG || key.type == KeyType.SPACE

@Composable
private fun KeyCell(
    key: Key,
    state: KeyboardState,
    listener: KeyboardListener,
    modifier: Modifier,
) {
    if (key.type == KeyType.GAP) {
        Spacer(modifier)
        return
    }

    val colors = MaterialTheme.colorScheme
    var pressed by remember { mutableStateOf(false) }
    val currentKey by rememberUpdatedState(key)

    val active = (key.type == KeyType.SHIFT && state.shift != Shift.OFF) || key.type == KeyType.ENTER
    val background: Color = when {
        pressed -> colors.outlineVariant
        active -> colors.secondaryContainer
        key.type == KeyType.CHAR || key.type == KeyType.SPACE -> colors.surfaceContainerHighest
        else -> colors.surfaceContainerHigh
    }
    val contentColor = if (active) colors.onSecondaryContainer else colors.onSurface

    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 3.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(background)
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                        pressed = true
                        val k = currentKey
                        listener.onPress()
                        var longFired = false
                        val job: Job? = when {
                            k.type == KeyType.BKSP -> launch {
                                listener.onKey(k, false)
                                delay(REPEAT_DELAY_MS)
                                while (true) {
                                    listener.onKey(k, false)
                                    delay(REPEAT_INTERVAL_MS)
                                }
                            }
                            hasLongAction(k) -> launch {
                                delay(if (k.type == KeyType.SPACE) SPACE_LONG_PRESS_MS else LONG_PRESS_MS)
                                longFired = true
                                listener.onKey(k, true)
                            }
                            else -> null
                        }
                        // Wait until the finger lifts, wherever it slid to.
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        job?.cancel()
                        pressed = false
                        if (!longFired && k.type != KeyType.BKSP) listener.onKey(k, false)
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        KeyContent(key, state, contentColor)
    }
}

@Composable
private fun KeyContent(key: Key, state: KeyboardState, contentColor: Color) {
    val hintColor = MaterialTheme.colorScheme.onSurfaceVariant
    when (key.type) {
        KeyType.CHAR -> {
            val upper = state.layer == Layer.LETTERS && state.shift != Shift.OFF
            Text(
                text = if (upper) key.label.uppercase() else key.label,
                color = contentColor,
                fontSize = 26.sp,
            )
        }
        KeyType.SPACE -> if (state.layer == Layer.LETTERS) {
            Text(text = state.letters.name, color = hintColor, fontSize = 14.sp, maxLines = 1)
        }
        KeyType.SYM -> Text("?123", color = contentColor, fontSize = 17.sp)
        KeyType.SYM2 -> Text("=\\<", color = contentColor, fontSize = 17.sp)
        KeyType.ABC -> Text(state.letters.abcLabel, color = contentColor, fontSize = 17.sp)
        KeyType.SHIFT -> KeyIcon(
            when (state.shift) {
                Shift.OFF -> R.drawable.ic_shift
                Shift.ONCE -> R.drawable.ic_shift_fill1
                Shift.LOCK -> R.drawable.ic_shift_lock
            },
            R.string.key_shift, contentColor,
        )
        KeyType.BKSP -> KeyIcon(R.drawable.ic_backspace, R.string.key_delete, contentColor)
        KeyType.LANG -> KeyIcon(R.drawable.ic_language, R.string.key_language, contentColor)
        KeyType.EMOJI -> KeyIcon(R.drawable.ic_mood, R.string.key_emoji, contentColor)
        KeyType.ENTER -> KeyIcon(
            when (state.enter) {
                EnterKind.RETURN -> R.drawable.ic_keyboard_return
                EnterKind.SEND -> R.drawable.ic_send
                EnterKind.SEARCH -> R.drawable.ic_search
                EnterKind.GO -> R.drawable.ic_arrow_forward
                EnterKind.DONE -> R.drawable.ic_check
            },
            R.string.key_enter, contentColor,
        )
        KeyType.GAP -> Unit
    }
}

@Composable
private fun KeyIcon(@DrawableRes icon: Int, description: Int, tint: Color) {
    Icon(
        painter = painterResource(icon),
        contentDescription = stringResource(description),
        tint = tint,
        modifier = Modifier.size(26.dp),
    )
}

package com.kozhara.klik

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.CircularProgressIndicator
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
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Typeface
import android.graphics.drawable.AdaptiveIconDrawable
import androidx.compose.foundation.Image
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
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
private const val MIC_HOLD_MS = 500L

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
            Panel.EMOJI -> if (state.stickers) StickerPanel(state, listener, Modifier.height(PANEL_HEIGHT + ROW_HEIGHT / 2))
            else EmojiPanel(state, listener, Modifier.height(PANEL_HEIGHT + ROW_HEIGHT / 2))
            Panel.FIX -> FixPanel(state, Modifier.height(PANEL_HEIGHT))
            Panel.REPLY -> state.reply?.let { ReplyPanel(it, state.dictation, listener, Modifier.height(PANEL_HEIGHT)) }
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
    val message = state.message ?: state.dictation.status.ifEmpty { null }
    LaunchedEffect(state.message) {
        if (state.message != null) {
            delay(1800)
            state.message = null
        }
    }
    val d = state.dictation
    // Live speech while translating, or the "put it back" offer after dictation.
    DictationStrip(d, listener)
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
            state.reply != null -> ReplyBar(state.reply!!, listener)
            d.phase != DictationPhase.IDLE && !d.pressing -> DictationBar(d, listener)
            state.panel == Panel.FIX -> FixBar(state, listener)
            state.panel == Panel.EMOJI -> EmojiTabs(state, listener)
            state.panel == Panel.SAVED -> {
                ToolbarButton(R.drawable.ic_arrow_back, R.string.toolbar_back) { listener.onToolbar(ToolbarAction.BACK) }
                Text(stringResource(R.string.saved_title), color = MaterialTheme.colorScheme.onSurface, fontSize = 16.sp)
                Spacer(Modifier.weight(1f))
                ToolbarButton(R.drawable.ic_keyboard, R.string.toolbar_keyboard) { listener.onToolbar(ToolbarAction.KEYBOARD) }
            }
            else -> {
                // Left (hardest to reach): the occasional "paste what you just copied", else settings.
                val fresh = store.find(state.freshClip)
                val code = state.freshCode
                // In WhatsApp a copied message can be answered (it stays until something else is copied).
                val replyText = if (state.inReplyApp) store.find(state.replyClip)?.text else null
                if (code != null && state.panel == Panel.KEYS) {
                    Box(Modifier.padding(start = 4.dp)) { CodeChip(code) { listener.onFreshTap() } }
                } else if (replyText != null && state.panel == Panel.KEYS) {
                    Box(Modifier.padding(start = 4.dp)) {
                        ReplyChip(replyText, { listener.onReply(ReplyAction.OPEN) }, { listener.onFreshTap() })
                    }
                } else if (fresh != null && state.panel == Panel.KEYS) {
                    // Capped so a long copied text never pushes the buttons off the toolbar.
                    Box(Modifier.padding(start = 4.dp).widthIn(max = 170.dp)) { FreshChip(fresh, store) { listener.onFreshTap() } }
                } else {
                    ToolbarButton(R.drawable.ic_settings, R.string.toolbar_settings) { listener.onToolbar(ToolbarAction.SETTINGS) }
                }
                Box(Modifier.weight(1f).padding(horizontal = 6.dp), contentAlignment = Alignment.Center) {
                    if (message != null) {
                        Text(
                            text = message,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 13.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                // Right, under the thumb: from least to most used.
                // The 📝 note-to-wiki button comes back when it is built (ToolbarAction.NOTE).
                ToolbarButton(
                    R.drawable.ic_content_paste, R.string.toolbar_clipboard,
                    active = state.panel == Panel.CLIPBOARD,
                ) { listener.onToolbar(ToolbarAction.CLIPBOARD) }
                FixButton(listener)
                MicButton(listener)
            }
        }
    }
}

/**
 * ✦ Tap: fix the selection or the whole field. Hold ~0.5 s: a double tick, and it translates
 * instead (into the other of your two languages).
 */
@Composable
private fun FixButton(listener: KeyboardListener) {
    var held by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .size(TOOLBAR_HEIGHT)
            .clip(CircleShape)
            .background(if (held) colors.tertiaryContainer else Color.Transparent)
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                        held = false
                        val hold = launch {
                            delay(MIC_HOLD_MS)
                            held = true
                            listener.onToolbar(ToolbarAction.FIX_TRANSLATE)
                        }
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        hold.cancel()
                        if (!held) listener.onToolbar(ToolbarAction.FIX)
                        held = false
                    }
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_auto_awesome),
            contentDescription = stringResource(R.string.toolbar_fix),
            tint = if (held) colors.onTertiaryContainer else colors.onSurfaceVariant,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** A one-time code from the clipboard: tap to type just the code. */
@Composable
private fun CodeChip(code: String, onClick: () -> Unit) {
    Row(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(MaterialTheme.colorScheme.tertiaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("🔑 $code", color = MaterialTheme.colorScheme.onTertiaryContainer, fontSize = 15.sp, letterSpacing = 1.sp)
    }
}

/**
 * Tap: dictation in the language you speak. Hold ~0.5 s: a double tick, and the same dictation
 * becomes a translation. Recording starts the moment the finger touches the button.
 */
@Composable
private fun MicButton(listener: KeyboardListener) {
    var held by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box(
        Modifier
            .padding(start = 2.dp, end = 4.dp)
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(if (held) colors.tertiaryContainer else colors.secondaryContainer)
            .pointerInput(Unit) {
                coroutineScope {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false).consume()
                        listener.onDictation(DictationAction.START)
                        val hold = launch {
                            delay(MIC_HOLD_MS)
                            held = true
                            listener.onDictation(DictationAction.TRANSLATE)
                        }
                        do {
                            val event = awaitPointerEvent()
                            event.changes.forEach { it.consume() }
                        } while (event.changes.any { it.pressed })
                        hold.cancel()
                        if (!held) listener.onDictation(DictationAction.RELEASE)
                        held = false
                    }
                }
            }
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            painter = painterResource(R.drawable.ic_mic),
            contentDescription = stringResource(R.string.toolbar_voice),
            tint = if (held) colors.onTertiaryContainer else colors.onSecondaryContainer,
            modifier = Modifier.size(22.dp),
        )
    }
}

/** While dictating: cancel, the language pair when translating, time, a live sound wave, and Done / Translate. */
@Composable
private fun RowScope.DictationBar(d: DictationState, listener: KeyboardListener) {
    val colors = MaterialTheme.colorScheme
    val accent = if (d.translate) colors.tertiary else colors.primary
    ToolbarButton(R.drawable.ic_close, R.string.cancel) { listener.onDictation(DictationAction.CANCEL) }
    if (d.translate) {
        Box(
            Modifier
                .clip(RoundedCornerShape(10.dp))
                .background(colors.tertiaryContainer)
                .padding(horizontal = 8.dp, vertical = 2.dp),
        ) { Text("${d.fromBadge} → ${d.toBadge}", fontSize = 12.sp, color = colors.onTertiaryContainer) }
        Spacer(Modifier.width(6.dp))
    }
    val s = d.seconds.toInt()
    Text("%d:%02d".format(s / 60, s % 60), fontSize = 13.sp, color = colors.onSurfaceVariant)
    Row(
        Modifier.weight(1f).height(32.dp).padding(horizontal = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(3.dp, Alignment.CenterHorizontally),
    ) {
        if (d.phase == DictationPhase.PROCESSING || d.status.isNotEmpty()) {
            // Loading the model, finishing, tidying up: say so instead of just showing a wave.
            CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = accent)
            if (d.status.isNotEmpty()) {
                Text(
                    d.status, fontSize = 12.sp, color = colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 6.dp),
                )
            }
        } else {
            d.levels.forEach { l ->
                Box(
                    Modifier
                        .width(3.dp)
                        .height((4 + 24 * l).dp)
                        .clip(RoundedCornerShape(2.dp))
                        .background(accent)
                )
            }
        }
    }
    if (d.phase == DictationPhase.RECORDING) {
        Box(
            Modifier
                .padding(end = 4.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(if (d.translate) colors.tertiaryContainer else colors.secondaryContainer)
                .clickable { listener.onDictation(DictationAction.FINISH) }
                .padding(horizontal = 16.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                stringResource(if (d.translate) R.string.dict_translate else R.string.dict_done),
                fontSize = 14.sp,
                color = if (d.translate) colors.onTertiaryContainer else colors.onSecondaryContainer,
            )
        }
    }
}

/** ✦ fix: close, title, and Accept once there are changes. */
@Composable
private fun RowScope.FixBar(state: KeyboardState, listener: KeyboardListener) {
    val colors = MaterialTheme.colorScheme
    val f = state.fix
    ToolbarButton(R.drawable.ic_close, R.string.cancel) { listener.onToolbar(ToolbarAction.FIX_CLOSE) }
    Text(f?.pair ?: stringResource(R.string.fix_title), color = colors.onSurface, fontSize = 16.sp, modifier = Modifier.padding(start = 4.dp))
    Spacer(Modifier.weight(1f))
    if (f != null && f.deepAvailable && f.result != null && !f.refining) {
        Box(
            Modifier
                .padding(end = 6.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.secondaryContainer)
                .clickable { listener.onToolbar(ToolbarAction.FIX_DEEP) }
                .padding(horizontal = 14.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.fix_deep), fontSize = 14.sp, color = colors.onSecondaryContainer)
        }
    }
    if (f?.result != null && f.result != f.original) {
        Box(
            Modifier
                .padding(end = 4.dp)
                .height(36.dp)
                .clip(RoundedCornerShape(18.dp))
                .background(colors.primary)
                .clickable { listener.onToolbar(ToolbarAction.FIX_ACCEPT) }
                .padding(horizontal = 18.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(stringResource(R.string.fix_accept), fontSize = 14.sp, color = colors.onPrimary)
        }
    }
}

/** Above the toolbar: live speech while translating, then "↩ original / as spoken" for a while. */
@Composable
private fun DictationStrip(d: DictationState, listener: KeyboardListener) {
    val undo = d.undo
    LaunchedEffect(undo) {
        if (undo != null) {
            delay(10_000)
            if (d.undo == undo) d.undo = null
        }
    }
    val text = when {
        d.translate && d.phase != DictationPhase.IDLE -> d.fromBadge + ": " + d.preview.ifEmpty { "…" }
        undo != null -> undo.shown
        else -> return
    }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 2.dp)
            .height(34.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(start = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            // Show the end of a long text: that is what was just said.
            if (text.length > 90) "…" + text.takeLast(90) else text,
            fontSize = 13.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        if (undo != null && d.phase == DictationPhase.IDLE) {
            Box(
                Modifier
                    .fillMaxHeight()
                    .clickable { listener.onDictation(DictationAction.UNDO) }
                    .padding(horizontal = 12.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(stringResource(undo.label), fontSize = 13.sp, color = MaterialTheme.colorScheme.primary)
            }
        }
    }
}

/** An installed app's icon: its single-colour (themed) layer when it has one, else the full icon. */
internal class AppIcon(val bitmap: ImageBitmap, val monochrome: Boolean)

internal fun loadAppIcon(context: Context, pkg: String): AppIcon? {
    val pm = context.packageManager
    if (pm.getLaunchIntentForPackage(pkg) == null) return null
    val icon = runCatching { pm.getApplicationIcon(pkg) }.getOrNull() ?: return null
    val mono = (icon as? AdaptiveIconDrawable)?.monochrome
    val px = 96
    val bitmap = Bitmap.createBitmap(px, px, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    if (mono != null) {
        // The themed layer is drawn on a 108-unit canvas with the mark in the middle 72; crop to that.
        val pad = px / 4
        mono.setBounds(-pad, -pad, px + pad, px + pad)
        mono.draw(canvas)
    } else {
        icon.setBounds(0, 0, px, px)
        icon.draw(canvas)
    }
    return AppIcon(bitmap.asImageBitmap(), mono != null)
}

@Composable
internal fun AppIconButton(icon: AppIcon, description: Int, onClick: () -> Unit) {
    Box(
        Modifier
            .size(TOOLBAR_HEIGHT)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(
            bitmap = icon.bitmap,
            contentDescription = stringResource(description),
            // Tinted like the other toolbar icons when the app ships a single-colour layer.
            colorFilter = if (icon.monochrome) ColorFilter.tint(MaterialTheme.colorScheme.onSurfaceVariant) else null,
            modifier = Modifier.size(if (icon.monochrome) 24.dp else 22.dp),
        )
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

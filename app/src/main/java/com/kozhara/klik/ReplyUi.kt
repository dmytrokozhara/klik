package com.kozhara.klik

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * In WhatsApp, the chip of a just-copied message has two parts: "↩ Reply" (tinted) and the text
 * itself, which pastes as before.
 */
@Composable
fun ReplyChip(text: String, onReply: () -> Unit, onPaste: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .height(34.dp)
            .widthIn(max = 250.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(c.surfaceContainerHighest),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            Modifier
                .fillMaxHeight()
                .background(c.primaryContainer)
                .clickable(onClick = onReply)
                .padding(start = 10.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(painterResource(R.drawable.ic_reply), null, tint = c.onPrimaryContainer, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text(stringResource(R.string.reply_action), color = c.onPrimaryContainer, fontSize = 13.sp, maxLines = 1)
        }
        Box(
            Modifier
                .fillMaxHeight()
                .clickable(onClick = onPaste)
                .padding(horizontal = 10.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            Text(
                text.replace('\n', ' '),
                color = c.onSurfaceVariant, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The toolbar while replying: ✕ in the same place at every step. */
@Composable
fun RowScope.ReplyBar(reply: ReplyState, listener: KeyboardListener) {
    ToolbarButton(R.drawable.ic_close, R.string.cancel) { listener.onReply(ReplyAction.CLOSE) }
    if (reply.stage == ReplyStage.TYPING) {
        Text(
            stringResource(R.string.reply_typing_hint),
            color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
            modifier = Modifier.weight(1f),
        )
        Pill(stringResource(R.string.reply_done), accent = true, modifier = Modifier.padding(end = 8.dp)) {
            listener.onReply(ReplyAction.TYPED)
        }
        return
    }
    val title = when (reply.stage) {
        ReplyStage.LISTENING -> R.string.reply_listening
        ReplyStage.WRITING -> R.string.reply_writing
        else -> R.string.reply_title
    }
    Text(
        stringResource(title),
        color = if (reply.stage == ReplyStage.LISTENING) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
        fontSize = 16.sp,
        modifier = Modifier.weight(1f),
    )
    OfflineTag()
}

@Composable
private fun OfflineTag() {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .padding(end = 10.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(c.surfaceContainerHighest)
            .padding(horizontal = 8.dp, vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(R.drawable.ic_wifi_off), null, tint = c.onSurfaceVariant, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(4.dp))
        Text(stringResource(R.string.reply_offline), color = c.onSurfaceVariant, fontSize = 12.sp)
    }
}

/** The reply panel in place of the keys: what you're answering, then the step you're at. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ReplyPanel(reply: ReplyState, dictation: DictationState, listener: KeyboardListener, modifier: Modifier) {
    val c = MaterialTheme.colorScheme
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Quote(reply.message.trim().lines().filter { it.isNotBlank() }.takeLast(2).joinToString(" "))

        reply.error?.let { Text(it, color = c.error, fontSize = 13.sp) }

        when (reply.stage) {
            ReplyStage.PANEL, ReplyStage.TYPING -> {
                BigButton(R.drawable.ic_mic, stringResource(R.string.reply_speak)) { listener.onReply(ReplyAction.SPEAK) }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ReplyIntent.entries.forEach { i ->
                        Pill(stringResource(i.label)) { listener.onReply(ReplyAction.QUICK, intent = i) }
                    }
                    Pill(stringResource(R.string.reply_type), icon = R.drawable.ic_keyboard) { listener.onReply(ReplyAction.TYPE) }
                }
            }
            ReplyStage.LISTENING -> {
                Waveform(dictation.levels)
                if (dictation.preview.isNotBlank()) {
                    Text(dictation.preview.takeLast(160), color = c.onSurface, fontSize = 15.sp)
                }
                BigButton(R.drawable.ic_check, stringResource(R.string.reply_done)) { listener.onReply(ReplyAction.SPEAK) }
            }
            ReplyStage.WRITING -> {
                if (reply.intent.isNotBlank()) Text("«${reply.intent}»", color = c.onSurface, fontSize = 15.sp)
                LinearProgressIndicator(Modifier.fillMaxWidth().padding(top = 4.dp))
            }
            ReplyStage.DRAFT -> {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .background(c.surfaceContainerHighest)
                        .padding(12.dp),
                ) {
                    Text(reply.draft, color = c.onSurface, fontSize = 16.sp)
                    reply.back?.let {
                        Spacer(Modifier.height(8.dp))
                        Text(it, color = c.onSurfaceVariant, fontSize = 13.sp)
                    }
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(stringResource(R.string.reply_tone), color = c.onSurfaceVariant, fontSize = 12.sp)
                    ReplyTone.entries.forEach { t ->
                        Pill(stringResource(t.label), selected = reply.tone == t) { listener.onReply(ReplyAction.TONE, tone = t) }
                    }
                }
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Pill(stringResource(R.string.reply_resay), icon = R.drawable.ic_mic) { listener.onReply(ReplyAction.SPEAK) }
                    Spacer(Modifier.weight(1f))
                    Pill(stringResource(R.string.reply_insert), icon = R.drawable.ic_check, accent = true, big = true) {
                        listener.onReply(ReplyAction.INSERT)
                    }
                }
            }
        }
    }
}

@Composable
private fun Quote(text: String) {
    Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
        Box(Modifier.width(3.dp).fillMaxHeight().background(MaterialTheme.colorScheme.outlineVariant))
        Spacer(Modifier.width(10.dp))
        Text(
            text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp,
            maxLines = 2, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun BigButton(icon: Int, label: String, onClick: () -> Unit) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier
            .fillMaxWidth()
            .height(52.dp)
            .clip(RoundedCornerShape(26.dp))
            .background(c.primaryContainer)
            .clickable(onClick = onClick),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(painterResource(icon), null, tint = c.onPrimaryContainer, modifier = Modifier.size(22.dp))
        Spacer(Modifier.width(8.dp))
        Text(label, color = c.onPrimaryContainer, fontSize = 15.sp)
    }
}

/** A rounded choice: neutral, tinted when it is the main action, outlined in the accent when on. */
@Composable
private fun Pill(
    label: String,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    accent: Boolean = false,
    selected: Boolean = false,
    big: Boolean = false,
    onClick: () -> Unit,
) {
    val c = MaterialTheme.colorScheme
    val bg = when {
        accent -> c.primaryContainer
        selected -> c.secondaryContainer
        else -> c.surfaceContainerHighest
    }
    val fg = when {
        accent -> c.onPrimaryContainer
        selected -> c.onSecondaryContainer
        else -> c.onSurface
    }
    Row(
        modifier
            .height(if (big) 44.dp else 36.dp)
            .clip(RoundedCornerShape(22.dp))
            .background(bg)
            .clickable(onClick = onClick)
            .padding(horizontal = if (big) 18.dp else 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(painterResource(icon), null, tint = fg, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
        }
        Text(label, color = fg, fontSize = if (big) 15.sp else 14.sp, maxLines = 1)
    }
}

@Composable
private fun Waveform(levels: List<Float>) {
    val c = MaterialTheme.colorScheme
    Row(
        Modifier.fillMaxWidth().height(40.dp),
        horizontalArrangement = Arrangement.spacedBy(4.dp, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        levels.forEach { l ->
            Box(
                Modifier
                    .width(5.dp)
                    .height((6 + 34 * (l * 3f).coerceIn(0f, 1f)).dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(c.primary),
            )
        }
    }
}

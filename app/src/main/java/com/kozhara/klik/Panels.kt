package com.kozhara.klik

import android.graphics.BitmapFactory
import android.view.ContextThemeWrapper
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.emoji2.emojipicker.EmojiPickerView
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

private val CARD_HEIGHT = 56.dp

// ---------------- Clipboard ----------------

@Composable
fun ClipboardPanel(state: KeyboardState, store: ClipStore, listener: KeyboardListener, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 3.dp, vertical = 2.dp)
    ) {
        SectionTitle(R.drawable.ic_keep, R.string.pinned_title)
        // Pinned clips, then the "Saved" tile (null) in the last cell.
        val pinnedCells: List<Clip?> = store.pinned + listOf(null)
        TwoColumns(pinnedCells) { clip, cellModifier ->
            if (clip == null) {
                SavedTile(store.saved.size, cellModifier) { listener.onToolbar(ToolbarAction.SAVED) }
            } else {
                ClipCard(clip, store, state.selectedClip == clip.id, listener, cellModifier)
            }
        }

        SectionTitle(null, R.string.recent_title)
        val recent = store.recent
        if (recent.isEmpty()) {
            Hint(R.string.clipboard_empty)
        } else {
            TwoColumns(recent) { clip, cellModifier ->
                ClipCard(clip!!, store, state.selectedClip == clip.id, listener, cellModifier)
            }
        }
    }
}

@Composable
fun SavedPanel(state: KeyboardState, store: ClipStore, listener: KeyboardListener, modifier: Modifier) {
    Column(
        modifier
            .fillMaxWidth()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 6.dp, vertical = 2.dp)
    ) {
        val saved = store.saved
        if (saved.isEmpty()) Hint(R.string.saved_empty)
        saved.forEach { clip ->
            val selected = state.selectedClip == clip.id
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(vertical = 3.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(cardColor(selected))
                    .clipGestures(clip, listener)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (clip.isImage) {
                    ClipThumbnail(store.fileOf(clip), Modifier.size(40.dp).clip(RoundedCornerShape(6.dp)))
                } else {
                    Icon(
                        painterResource(R.drawable.ic_bookmark), null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        clip.name ?: store.defaultName(clip),
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    )
                    if (clip.text != null) {
                        Text(
                            clip.text.replace('\n', ' '),
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun cardColor(selected: Boolean) =
    if (selected) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceContainerHighest

@OptIn(ExperimentalFoundationApi::class)
private fun Modifier.clipGestures(clip: Clip, listener: KeyboardListener): Modifier =
    combinedClickable(
        onClick = { listener.onClipTap(clip.id) },
        onLongClick = { listener.onClipLongPress(clip.id) },
    )

@Composable
private fun ClipCard(clip: Clip, store: ClipStore, selected: Boolean, listener: KeyboardListener, modifier: Modifier) {
    Box(
        modifier
            .height(CARD_HEIGHT)
            .clip(RoundedCornerShape(10.dp))
            .background(cardColor(selected))
            .clipGestures(clip, listener),
    ) {
        if (clip.isImage) {
            ClipThumbnail(store.fileOf(clip), Modifier.fillMaxSize())
        } else {
            Text(
                clip.text.orEmpty(),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp,
                lineHeight = 17.sp,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            )
        }
    }
}

@Composable
private fun SavedTile(count: Int, modifier: Modifier, onClick: () -> Unit) {
    Row(
        modifier
            .height(CARD_HEIGHT)
            .clip(RoundedCornerShape(10.dp))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(R.drawable.ic_bookmark), null,
            tint = MaterialTheme.colorScheme.onSecondaryContainer,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(8.dp))
        Text(
            stringResource(R.string.saved_title) + " · " + count,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            fontSize = 14.sp,
        )
    }
}

@Composable
private fun TwoColumns(items: List<Clip?>, cell: @Composable (Clip?, Modifier) -> Unit) {
    items.chunked(2).forEach { row ->
        Row(Modifier.fillMaxWidth().padding(vertical = 3.dp)) {
            row.forEach { item -> cell(item, Modifier.weight(1f).padding(horizontal = 3.dp)) }
            if (row.size == 1) Spacer(Modifier.weight(1f).padding(horizontal = 3.dp))
        }
    }
}

@Composable
private fun SectionTitle(@DrawableRes icon: Int?, title: Int) {
    Row(
        Modifier.padding(start = 6.dp, top = 6.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (icon != null) {
            Icon(
                painterResource(icon), null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(14.dp),
            )
            Spacer(Modifier.width(4.dp))
        }
        Text(stringResource(title), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 12.sp)
    }
}

@Composable
private fun Hint(text: Int) {
    Text(
        stringResource(text),
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        fontSize = 13.sp,
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
    )
}

@Composable
private fun ClipThumbnail(file: File?, modifier: Modifier) {
    val bitmap by produceState<ImageBitmap?>(null, file) {
        value = withContext(Dispatchers.IO) { file?.let { decodeThumbnail(it) } }
    }
    bitmap?.let { Image(it, contentDescription = null, contentScale = ContentScale.Crop, modifier = modifier) }
}

private fun decodeThumbnail(file: File, target: Int = 240): ImageBitmap? = try {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.path, bounds)
    var sample = 1
    while (minOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= target) sample *= 2
    BitmapFactory.decodeFile(file.path, BitmapFactory.Options().apply { inSampleSize = sample })?.asImageBitmap()
} catch (e: Exception) {
    null
}

// ---------------- Toolbar pieces ----------------

/** "Just copied" chip: a thumbnail or the start of the text, tap to paste. */
@Composable
fun FreshChip(clip: Clip, store: ClipStore, onClick: () -> Unit) {
    Row(
        Modifier
            .height(34.dp)
            .clip(RoundedCornerShape(17.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .clickable(onClick = onClick)
            .padding(start = 3.dp, end = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (clip.isImage) {
            ClipThumbnail(store.fileOf(clip), Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)))
            Spacer(Modifier.width(6.dp))
            Text(stringResource(R.string.clip_paste), color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
        } else {
            Icon(
                painterResource(R.drawable.ic_content_paste), null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 6.dp).size(16.dp),
            )
            Spacer(Modifier.width(6.dp))
            Text(
                clip.text.orEmpty().replace('\n', ' '),
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Actions for the long-pressed clip, shown in place of the toolbar. */
@Composable
fun RowScope.ClipActionBar(clip: Clip, listener: KeyboardListener) {
    when (clip.state) {
        ClipState.RECENT -> {
            ActionButton(R.drawable.ic_keep, R.string.clip_pin) { listener.onClipAction(ClipAction.PIN) }
            ActionButton(R.drawable.ic_bookmark, R.string.clip_save) { listener.onClipAction(ClipAction.SAVE) }
        }
        ClipState.PINNED -> {
            ActionButton(R.drawable.ic_keep_off, R.string.clip_unpin) { listener.onClipAction(ClipAction.UNPIN) }
            ActionButton(R.drawable.ic_bookmark, R.string.clip_save) { listener.onClipAction(ClipAction.SAVE) }
        }
        ClipState.SAVED -> {
            ActionButton(R.drawable.ic_keep, R.string.clip_pin) { listener.onClipAction(ClipAction.PIN) }
            ActionButton(R.drawable.ic_edit, R.string.clip_rename) { listener.onClipAction(ClipAction.RENAME) }
        }
    }
    ActionButton(R.drawable.ic_delete, R.string.clip_delete) { listener.onClipAction(ClipAction.DELETE) }
    Spacer(Modifier.weight(1f))
    ToolbarButton(R.drawable.ic_close, R.string.cancel) { listener.onClipAction(ClipAction.CANCEL) }
}

@Composable
private fun ActionButton(@DrawableRes icon: Int, label: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            painterResource(icon), null,
            tint = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.size(20.dp),
        )
        Spacer(Modifier.width(6.dp))
        Text(stringResource(label), color = MaterialTheme.colorScheme.onSurface, fontSize = 13.sp)
    }
}

/** Renaming a saved clip: the keys type into this field instead of the app. */
@Composable
fun RowScope.RenameBar(state: KeyboardState, listener: KeyboardListener) {
    ToolbarButton(R.drawable.ic_close, R.string.cancel) { listener.onClipAction(ClipAction.RENAME_CANCEL) }
    Box(
        Modifier
            .weight(1f)
            .height(36.dp)
            .clip(RoundedCornerShape(18.dp))
            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
            .padding(horizontal = 14.dp),
        contentAlignment = Alignment.CenterStart,
    ) {
        if (state.editingText.isEmpty()) {
            Text(stringResource(R.string.rename_hint), color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
        } else {
            Text(
                state.editingText + "|",
                color = MaterialTheme.colorScheme.onSurface,
                fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Clip,
            )
        }
    }
    ToolbarButton(R.drawable.ic_check, R.string.rename_done) { listener.onClipAction(ClipAction.RENAME_DONE) }
}

// ---------------- Emoji ----------------

/** Google's standard emoji picker: recent emoji, categories, skin tones. */
@Composable
fun EmojiPanel(listener: KeyboardListener, modifier: Modifier) {
    AndroidView(
        factory = { context ->
            EmojiPickerView(ContextThemeWrapper(context, android.R.style.Theme_DeviceDefault_DayNight)).apply {
                emojiGridColumns = 9
                setOnEmojiPickedListener { item -> listener.onEmoji(item.emoji) }
            }
        },
        modifier = modifier.fillMaxWidth(),
    )
}

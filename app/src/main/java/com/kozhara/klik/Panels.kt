package com.kozhara.klik

import android.graphics.BitmapFactory
import androidx.annotation.DrawableRes
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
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

/** Emoji panel like Gboard's: big emoji, 8 per row, section titles, ABC and delete at the bottom. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun EmojiPanel(state: KeyboardState, listener: KeyboardListener, modifier: Modifier) {
    val context = LocalContext.current
    val groups by produceState<List<EmojiGroup>>(emptyList()) {
        value = withContext(Dispatchers.Default) { EmojiData.groups(context) }
    }
    // Two rows of recent emoji, frozen while the panel is open: tapping one doesn't move it,
    // so the same emoji can be tapped again and again. The new order shows next time.
    val recent = remember { EmojiData.recent(context).take(RECENT_SHOWN) }
    val grid = rememberLazyGridState()
    var alternates by remember { mutableStateOf<List<String>?>(null) }

    // Index of each section title in the grid, for the tabs.
    val sections = remember(groups, recent) {
        val list = mutableListOf<Pair<Int, Int>>() // tab index -> grid index
        var index = 0
        if (recent.isNotEmpty()) { list += 0 to index; index += 1 + recent.size }
        groups.forEachIndexed { i, g -> list += (i + 1) to index; index += 1 + g.items.size }
        list
    }
    LaunchedEffect(state.emojiJump, sections) {
        val tab = state.emojiJump ?: return@LaunchedEffect
        sections.firstOrNull { it.first == tab }?.let { grid.scrollToItem(it.second) }
        state.emojiJump = null
    }
    LaunchedEffect(grid, sections) {
        snapshotFlow { grid.firstVisibleItemIndex }.collect { first ->
            state.emojiGroup = sections.lastOrNull { it.second <= first }?.first ?: 0
        }
    }

    Column(modifier.fillMaxWidth()) {
        alternates?.let { alts ->
            Row(
                Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .padding(horizontal = 6.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceContainerHighest),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState())) {
                    alts.forEach { e ->
                        Box(
                            Modifier.size(48.dp).clickable {
                                listener.onEmoji(e)
                                alternates = null
                            },
                            contentAlignment = Alignment.Center,
                        ) { Text(e, fontSize = 28.sp) }
                    }
                }
                ToolbarButton(R.drawable.ic_close, R.string.cancel) { alternates = null }
            }
        }
        LazyVerticalGrid(
            columns = GridCells.Fixed(8),
            state = grid,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        ) {
            if (recent.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }) { EmojiTitle(R.string.emoji_recent) }
                items(recent) { e -> EmojiCell(e, null, listener) { alternates = it } }
            }
            groups.forEach { g ->
                item(span = { GridItemSpan(maxLineSpan) }) { EmojiTitle(g.title) }
                items(g.items) { variants -> EmojiCell(variants.first(), variants.drop(1), listener) { alternates = it } }
            }
        }
        // Lined up with the keyboard's bottom row: ABC covers "?123 , ☺" (the thumb returns to
        // where it opened the emoji), space sits where space is, ⌫ covers ". ↵".
        EmojiBottomBar(state, listener)
    }
}

private const val RECENT_SHOWN = 16

/**
 * Bottom row of the emoji and sticker pages, lined up with the keyboard's bottom row: ABC where
 * "?123 ," is, the emoji/sticker switch where ☺ is, then space and ⌫.
 */
@Composable
private fun EmojiBottomBar(state: KeyboardState, listener: KeyboardListener) {
    val colors = MaterialTheme.colorScheme
    Row(Modifier.fillMaxWidth().height(ROW_HEIGHT)) {
        EmojiBarKey(Modifier.weight(2.5f), colors.surfaceContainerHigh, { listener.onToolbar(ToolbarAction.KEYBOARD) }) {
            Text(state.letters.abcLabel, fontSize = 18.sp, fontWeight = FontWeight.Medium, color = colors.onSurface)
        }
        Row(
            Modifier
                .weight(3.5f)
                .fillMaxHeight()
                .padding(horizontal = 3.dp, vertical = 4.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(colors.surfaceContainerHigh)
                .padding(3.dp),
        ) {
            listOf(false to R.drawable.ic_mood, true to R.drawable.ic_sticker).forEach { (stickers, icon) ->
                val on = state.stickers == stickers
                Box(
                    Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(8.dp))
                        .background(if (on) colors.secondaryContainer else Color.Transparent)
                        .clickable { listener.onPress(); state.stickers = stickers },
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        painterResource(icon),
                        stringResource(if (stickers) R.string.stickers else R.string.key_emoji),
                        tint = if (on) colors.onSecondaryContainer else colors.onSurfaceVariant,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        }
        EmojiBarKey(Modifier.weight(3.5f), colors.surfaceContainerHighest, {
            listener.onPress()
            listener.onKey(Key(KeyType.SPACE), false)
        }) {}
        EmojiBarKey(Modifier.weight(2.5f), colors.surfaceContainerHigh, { listener.onToolbar(ToolbarAction.DELETE) }) {
            Icon(painterResource(R.drawable.ic_backspace), stringResource(R.string.key_delete), tint = colors.onSurface, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun EmojiBarKey(modifier: Modifier, color: Color, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier
            .fillMaxHeight()
            .padding(horizontal = 3.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(color)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun EmojiCell(emoji: String, alternates: List<String>?, listener: KeyboardListener, onAlternates: (List<String>) -> Unit) {
    val hasAlts = !alternates.isNullOrEmpty()
    Box(
        Modifier
            .height(48.dp)
            .combinedClickable(
                onClick = { listener.onEmoji(emoji) },
                onLongClick = if (hasAlts) ({ onAlternates(listOf(emoji) + alternates!!) }) else null,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Text(emoji, fontSize = 30.sp)
        if (hasAlts) {
            Box(Modifier.fillMaxSize().padding(end = 4.dp, bottom = 4.dp), contentAlignment = Alignment.BottomEnd) {
                Text("◢", fontSize = 7.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun EmojiTitle(title: Int) {
    Text(
        stringResource(title),
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 6.dp),
    )
}

/** Category icons in place of the toolbar while the emoji panel is open; a title on the sticker page. */
@Composable
fun RowScope.EmojiTabs(state: KeyboardState) {
    if (state.stickers) {
        Text(
            stringResource(R.string.stickers),
            fontSize = 16.sp, fontWeight = FontWeight.Medium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f).padding(start = 8.dp),
        )
        return
    }
    val icons = listOf(R.drawable.ic_schedule) + EmojiData.ICONS
    Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
        icons.forEachIndexed { i, icon ->
            val active = state.emojiGroup == i
            Box(
                Modifier
                    .weight(1f)
                    .height(40.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                    .clickable { state.emojiJump = i },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    painterResource(icon), null,
                    tint = if (active) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(24.dp),
                )
            }
        }
    }
}

/** The sticker pack: three per row across the panel, tap to send. Same bottom row as the emoji page. */
@Composable
fun StickerPanel(state: KeyboardState, listener: KeyboardListener, modifier: Modifier) {
    val context = LocalContext.current
    val stickers by produceState<List<Pair<String, androidx.compose.ui.graphics.ImageBitmap>>>(emptyList()) {
        value = withContext(Dispatchers.IO) { Stickers.load(context) }
    }
    Column(modifier.fillMaxWidth()) {
        androidx.compose.foundation.lazy.grid.LazyVerticalGrid(
            columns = androidx.compose.foundation.lazy.grid.GridCells.Fixed(3),
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp),
        ) {
            items(stickers.size) { i ->
                val (name, image) = stickers[i]
                Box(
                    Modifier
                        .aspectRatio(1f)
                        .padding(3.dp)
                        .clip(RoundedCornerShape(16.dp))
                        .clickable { listener.onSticker(name) }
                        .padding(5.dp),
                    contentAlignment = Alignment.Center,
                ) {
                    androidx.compose.foundation.Image(image, contentDescription = name, modifier = Modifier.fillMaxSize())
                }
            }
        }
        EmojiBottomBar(state, listener)
    }
}


/** ✦ fix: the text with what Gemma changed marked: added in colour, removed struck through. */
@Composable
fun FixPanel(state: KeyboardState, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    val f = state.fix
    Box(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 4.dp, vertical = 4.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.surfaceContainerHigh),
    ) {
        when {
            f == null -> Unit
            f.error != null -> FixMessage(f.error)
            f.result == null -> Row(Modifier.align(Alignment.Center), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                Text(stringResource(R.string.fix_working), color = colors.onSurfaceVariant, fontSize = 15.sp, modifier = Modifier.padding(start = 12.dp))
            }
            f.pair != null -> Text(
                f.result.orEmpty(),
                color = colors.onSurface,
                fontSize = 16.sp,
                lineHeight = 24.sp,
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(14.dp),
            )
            f.result == f.original && !f.refining -> FixMessage(stringResource(R.string.fix_no_changes) + (f.details?.let { "\n\n$it" } ?: ""))
            else -> {
                val text = remember(f.original, f.result) {
                    androidx.compose.ui.text.buildAnnotatedString {
                        for (p in Diff.of(f.original, f.result!!)) {
                            when (p.kind) {
                                Diff.Kind.SAME -> append(p.text)
                                Diff.Kind.ADDED -> {
                                    pushStyle(androidx.compose.ui.text.SpanStyle(color = colors.onPrimaryContainer, background = colors.primaryContainer))
                                    append(p.text)
                                    pop()
                                }
                                Diff.Kind.REMOVED -> if (p.text.isNotBlank()) {
                                    pushStyle(
                                        androidx.compose.ui.text.SpanStyle(
                                            color = colors.error,
                                            textDecoration = androidx.compose.ui.text.style.TextDecoration.LineThrough,
                                        )
                                    )
                                    append(p.text)
                                    pop()
                                }
                            }
                        }
                    }
                }
                Column(Modifier.fillMaxSize()) {
                    Text(
                        text,
                        color = colors.onSurface,
                        fontSize = 16.sp,
                        lineHeight = 24.sp,
                        modifier = Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(14.dp),
                    )
                    if (f.refining) {
                        Row(Modifier.padding(start = 14.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(14.dp), strokeWidth = 2.dp)
                            Text(stringResource(R.string.fix_refining), color = colors.onSurfaceVariant, fontSize = 13.sp, modifier = Modifier.padding(start = 8.dp))
                        }
                    }
                    else f.details?.lines()?.lastOrNull()?.takeIf { it.startsWith("Gemma:") }?.let { line ->
                        // Where Gemma ran and how long it took.
                        Text(line, color = colors.onSurfaceVariant, fontSize = 12.sp, modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 8.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun FixMessage(text: String) {
    Box(Modifier.fillMaxSize().padding(16.dp), contentAlignment = Alignment.Center) {
        Text(
            text, color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 15.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.verticalScroll(rememberScrollState()),
        )
    }
}

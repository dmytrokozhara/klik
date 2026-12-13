package com.kozhara.klik

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.runtime.toMutableStateList
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Key of the "recent" section on the sticker page. */
const val STICKERS_RECENT = "\u0000recent"
private const val RECENT_SHOWN = 9
private val TAB_W = 44.dp
private val TAB_GAP = 4.dp

/**
 * Sticker page: packs one after another with titles, three stickers per row; recent ones first.
 * Packs are loaded when the page opens and again whenever they change in settings.
 */
@Composable
fun StickerPanel(state: KeyboardState, listener: KeyboardListener, modifier: Modifier) {
    val context = LocalContext.current
    val version by Stickers.version
    LaunchedEffect(version) {
        val (packs, recent) = withContext(Dispatchers.IO) {
            Stickers.visiblePacks(context) to Stickers.recent(context).take(RECENT_SHOWN)
        }
        state.stickerPacks = packs
        // Read when the page opens, then frozen like recent emoji: what you tap doesn't jump around.
        state.stickerRecent = recent
    }
    val packs = state.stickerPacks
    val recent = state.stickerRecent
    val grid = rememberLazyGridState()

    // Grid index of each section title, for the tabs.
    val sections = remember(packs, recent) {
        val list = mutableListOf<Pair<String, Int>>()
        var index = 0
        if (recent.isNotEmpty()) { list += STICKERS_RECENT to index; index += 1 + recent.size }
        packs.forEach { p -> list += p.id to index; index += 1 + p.items.size }
        list
    }
    LaunchedEffect(state.stickerJump, sections) {
        val tab = state.stickerJump ?: return@LaunchedEffect
        sections.firstOrNull { it.first == tab }?.let { grid.scrollToItem(it.second) }
        state.stickerJump = null
    }
    LaunchedEffect(grid, sections) {
        snapshotFlow { grid.firstVisibleItemIndex }.collect { first ->
            state.stickerGroup = sections.lastOrNull { it.second <= first }?.first
        }
    }

    Column(modifier.fillMaxWidth()) {
        if (packs.isEmpty() && recent.isEmpty()) {
            Column(
                Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.Center,
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(stringResource(R.string.stickers_empty), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { listener.onToolbar(ToolbarAction.STICKER_PACKS) }) {
                    Text(stringResource(R.string.stickers_add_pack))
                }
            }
        } else {
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                state = grid,
                modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 6.dp),
            ) {
                if (recent.isNotEmpty()) {
                    item(key = "t:recent", span = { GridItemSpan(maxLineSpan) }) { StickerTitle(stringResource(R.string.stickers_recent)) }
                    items(recent, key = { "r:$it" }) { ref -> StickerCell(ref, listener) }
                }
                packs.forEach { p ->
                    item(key = "t:${p.id}", span = { GridItemSpan(maxLineSpan) }) { StickerTitle(p.title) }
                    items(p.refs, key = { it }) { ref -> StickerCell(ref, listener) }
                }
            }
        }
        EmojiBottomBar(state, listener)
    }
}

@Composable
private fun StickerTitle(title: String) {
    Text(
        title,
        fontSize = 14.sp,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 10.dp, top = 12.dp, bottom = 4.dp),
    )
}

@Composable
private fun StickerCell(ref: String, listener: KeyboardListener) {
    Box(
        Modifier
            .aspectRatio(1f)
            .padding(3.dp)
            .clip(RoundedCornerShape(16.dp))
            .clickable { listener.onSticker(ref) }
            .padding(5.dp),
        contentAlignment = Alignment.Center,
    ) { StickerImage(ref, Modifier.fillMaxSize()) }
}

/** A sticker's picture, loaded off the main thread (also used in settings). */
@Composable
fun StickerImage(ref: String, modifier: Modifier) {
    val context = LocalContext.current
    val image by produceState<ImageBitmap?>(null, ref) {
        value = withContext(Dispatchers.IO) { Stickers.thumb(context, ref) }
    }
    image?.let { Image(it, contentDescription = null, modifier = modifier) }
}

/**
 * Pack tabs in place of the toolbar on the sticker page: recent, the packs (their first sticker
 * as the cover), and + for managing packs. Hold a pack's tab and drag it left or right to move it.
 */
@Composable
fun RowScope.StickerTabs(state: KeyboardState, listener: KeyboardListener) {
    val context = LocalContext.current
    val packs = state.stickerPacks
    val byId = remember(packs) { packs.associateBy { it.id } }
    val order = remember(packs) { packs.map { it.id }.toMutableStateList() }
    var dragging by remember { mutableStateOf<String?>(null) }
    var offset by remember { mutableFloatStateOf(0f) }
    val step = with(LocalDensity.current) { (TAB_W + TAB_GAP).toPx() }

    Row(
        Modifier.weight(1f).horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(TAB_GAP),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (state.stickerRecent.isNotEmpty()) {
            StickerTab(state.stickerGroup == STICKERS_RECENT, Modifier, { state.stickerJump = STICKERS_RECENT }) {
                Icon(painterResource(R.drawable.ic_schedule), stringResource(R.string.stickers_recent), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
            }
        }
        order.forEach { id ->
            key(id) {
                val pack = byId[id] ?: return@key
                val lifted = dragging == id
                StickerTab(
                    active = state.stickerGroup == id,
                    modifier = Modifier
                        .zIndex(if (lifted) 1f else 0f)
                        .graphicsLayer {
                            translationX = if (lifted) offset else 0f
                            val s = if (lifted) 1.15f else 1f
                            scaleX = s
                            scaleY = s
                        }
                        .pointerInput(id) {
                            detectDragGesturesAfterLongPress(
                                onDragStart = { dragging = id; offset = 0f; listener.onPress() },
                                onDrag = { change, amount ->
                                    change.consume()
                                    offset += amount.x
                                    val i = order.indexOf(id)
                                    if (offset > step / 2 && i < order.lastIndex) {
                                        order.removeAt(i); order.add(i + 1, id); offset -= step; listener.onPress()
                                    } else if (offset < -step / 2 && i > 0) {
                                        order.removeAt(i); order.add(i - 1, id); offset += step; listener.onPress()
                                    }
                                },
                                onDragEnd = { dragging = null; offset = 0f; Stickers.setOrder(context, order.toList()) },
                                onDragCancel = { dragging = null; offset = 0f; Stickers.setOrder(context, order.toList()) },
                            )
                        },
                    onClick = { state.stickerJump = id },
                ) {
                    pack.refs.firstOrNull()?.let { StickerImage(it, Modifier.size(30.dp)) }
                }
            }
        }
        StickerTab(false, Modifier, { listener.onToolbar(ToolbarAction.STICKER_PACKS) }) {
            Icon(painterResource(R.drawable.ic_add), stringResource(R.string.stickers_add_pack), tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(24.dp))
        }
    }
}

@Composable
private fun StickerTab(active: Boolean, modifier: Modifier, onClick: () -> Unit, content: @Composable () -> Unit) {
    Box(
        modifier
            .width(TAB_W)
            .height(40.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { content() }
}

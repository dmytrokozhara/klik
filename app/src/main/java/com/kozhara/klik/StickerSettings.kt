package com.kozhara.klik

import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Settings → Stickers: the packs in their order, show or hide each, make your own from pictures. */
@Composable
fun StickersScreen(back: () -> Unit) {
    val context = LocalContext.current
    val version by Stickers.version
    val packs = remember(version) { Stickers.packs(context) }
    val hidden = remember(version) { Stickers.hidden(context) }
    var open by rememberSaveable { mutableStateOf<String?>(null) }
    var pickOnOpen by remember { mutableStateOf(false) }
    var naming by remember { mutableStateOf(false) }

    val current = packs.firstOrNull { it.id == open }
    if (current != null) {
        BackHandler { open = null }
        PackScreen(current, current.id in hidden, pickOnOpen, onPicked = { pickOnOpen = false }) { open = null }
        return
    }

    SettingsPage(stringResource(R.string.stickers), back) {
        Text(
            stringResource(R.string.stickers_hint),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 8.dp, end = 8.dp, bottom = 16.dp),
        )
        val rows: List<@Composable (Shape) -> Unit> = packs.mapIndexed { i, p ->
            { shape: Shape ->
                val kind = stringResource(if (p.builtIn) R.string.stickers_builtin else R.string.stickers_own)
                val count = stringResource(R.string.stickers_count, p.items.size)
                val hide = if (p.id in hidden) " · " + stringResource(R.string.stickers_hidden) else ""
                SettingsRow(
                    shape, p.title,
                    subtitle = "$count · $kind$hide",
                    onClick = { open = p.id },
                    trailing = {
                        Row {
                            TextButton(onClick = { Stickers.move(context, p.id, -1) }, enabled = i > 0) { Text("↑") }
                            TextButton(onClick = { Stickers.move(context, p.id, +1) }, enabled = i < packs.lastIndex) { Text("↓") }
                        }
                    },
                )
            }
        }
        if (rows.isNotEmpty()) Group(*rows.toTypedArray())
        Group({ shape ->
            SettingsRow(
                shape, stringResource(R.string.stickers_new_pack), icon = R.drawable.ic_add,
                subtitle = stringResource(R.string.stickers_new_pack_summary),
                onClick = { naming = true },
            )
        })
    }

    if (naming) {
        NameDialog("", onDone = { title ->
            naming = false
            open = Stickers.createPack(context, title.ifBlank { context.getString(R.string.stickers_own) })
            pickOnOpen = true
        }) { naming = false }
    }
}

@Composable
private fun PackScreen(pack: StickerPack, isHidden: Boolean, pickNow: Boolean, onPicked: () -> Unit, back: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var renaming by remember { mutableStateOf(false) }
    var deleting by remember { mutableStateOf(false) }
    var deletingSticker by remember { mutableStateOf<String?>(null) }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(50)) { uris ->
        if (uris.isEmpty()) return@rememberLauncherForActivityResult
        busy = true
        scope.launch {
            val n = withContext(Dispatchers.IO) { Stickers.addImages(context, pack.id, uris) }
            busy = false
            Toast.makeText(context, context.getString(R.string.stickers_added, n), Toast.LENGTH_SHORT).show()
        }
    }
    val pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
    if (pickNow) {
        androidx.compose.runtime.LaunchedEffect(pack.id) { onPicked(); pick() }
    }

    SettingsPage(pack.title, back) {
        val rows = mutableListOf<@Composable (Shape) -> Unit>()
        if (!pack.builtIn) {
            rows += { shape ->
                SettingsRow(
                    shape, stringResource(R.string.stickers_add_pictures), icon = R.drawable.ic_add,
                    subtitle = stringResource(if (busy) R.string.stickers_adding else R.string.stickers_add_pictures_summary),
                    onClick = { if (!busy) pick() },
                )
            }
        }
        rows += { shape ->
            SettingsRow(
                shape, stringResource(R.string.stickers_show),
                icon = R.drawable.ic_sticker,
                onClick = { Stickers.setHidden(context, pack.id, !isHidden) },
                trailing = { Switch(checked = !isHidden, onCheckedChange = { Stickers.setHidden(context, pack.id, !it) }) },
            )
        }
        if (!pack.builtIn) {
            rows += { shape -> SettingsRow(shape, stringResource(R.string.stickers_rename), icon = R.drawable.ic_edit, onClick = { renaming = true }) }
            rows += { shape -> SettingsRow(shape, stringResource(R.string.stickers_delete_pack), icon = R.drawable.ic_delete, onClick = { deleting = true }) }
        }
        Group(*rows.toTypedArray())

        if (pack.items.isEmpty()) {
            Text(
                stringResource(R.string.stickers_pack_empty),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp),
            )
        }
        pack.refs.chunked(3).forEach { line ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                line.forEach { ref ->
                    Box(
                        Modifier
                            .weight(1f)
                            .aspectRatio(1f)
                            .padding(vertical = 4.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                            .then(if (pack.builtIn) Modifier else Modifier.clickable { deletingSticker = ref })
                            .padding(10.dp),
                    ) { StickerImage(ref, Modifier.fillMaxSize()) }
                }
                repeat(3 - line.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (!pack.builtIn && pack.items.isNotEmpty()) {
            Text(
                stringResource(R.string.stickers_tap_to_delete),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(start = 8.dp, top = 8.dp),
            )
        }
    }

    if (renaming) {
        NameDialog(pack.title, onDone = { Stickers.rename(context, pack.id, it); renaming = false }) { renaming = false }
    }
    if (deleting) {
        Confirm(stringResource(R.string.stickers_delete_pack_confirm, pack.title), {
            deleting = false
            Stickers.deletePack(context, pack.id)
            back()
        }) { deleting = false }
    }
    deletingSticker?.let { ref ->
        Confirm(stringResource(R.string.stickers_delete_sticker), {
            deletingSticker = null
            Stickers.deleteSticker(context, ref)
        }) { deletingSticker = null }
    }
}

@Composable
private fun NameDialog(initial: String, onDone: (String) -> Unit, onDismiss: () -> Unit) {
    var name by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.stickers_pack_name)) },
        text = { Column { KlikTextField(name, { name = it }, stringResource(R.string.rename_hint), singleLine = true, inCard = false) } },
        confirmButton = { TextButton(onClick = { onDone(name) }) { Text(stringResource(R.string.rename_done)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

@Composable
private fun Confirm(text: String, onYes: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onYes) { Text(stringResource(R.string.clip_delete)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.cancel)) } },
    )
}

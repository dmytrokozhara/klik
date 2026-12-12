package com.kozhara.klik

import android.content.ClipDescription
import android.content.Context
import android.graphics.BitmapFactory
import android.view.inputmethod.EditorInfo
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File

/**
 * Klik's own sticker pack (Ukrainian, original art; see tools/stickers). The stickers live in
 * assets/stickers as 512×512 WebP and are sent with commitContent: as a real sticker where the
 * app takes them (WhatsApp: "image/webp.wasticker"), else as a picture.
 */
object Stickers {
    private const val DIR = "stickers"
    private const val THUMB = 320

    fun names(context: Context): List<String> =
        context.assets.list(DIR).orEmpty().filter { it.endsWith(".webp") }.sorted()

    /** Thumbnails for the panel. */
    fun load(context: Context): List<Pair<String, ImageBitmap>> = names(context).mapNotNull { n ->
        runCatching {
            // Three across the panel is ~120 dp; 320 px is sharp on a Pixel and keeps memory small.
            val full = context.assets.open("$DIR/$n").use { BitmapFactory.decodeStream(it) }!!
            val thumb = android.graphics.Bitmap.createScaledBitmap(full, THUMB, THUMB, true)
            if (thumb !== full) full.recycle()
            thumb.asImageBitmap()
        }.getOrNull()?.let { n to it }
    }

    /** The best type the field accepts for a sticker, or null if it takes no pictures. */
    fun mimeFor(info: EditorInfo?): String? {
        val accepted = info?.contentMimeTypes ?: return null
        fun ok(m: String) = accepted.any { ClipDescription.compareMimeTypes(m, it) }
        return listOf("image/webp.wasticker", "image/webp", "image/png").firstOrNull { ok(it) }
    }

    /** The sticker as a file the receiving app can read (PNG if the field only takes PNG). */
    fun file(context: Context, name: String, mime: String): File {
        val dir = File(context.filesDir, "clips/stickers").apply { mkdirs() }
        if (mime == "image/png") {
            val out = File(dir, name.removeSuffix(".webp") + ".png")
            if (!out.exists()) {
                val bmp = context.assets.open("$DIR/$name").use { BitmapFactory.decodeStream(it) }
                out.outputStream().use { bmp.compress(android.graphics.Bitmap.CompressFormat.PNG, 100, it) }
            }
            return out
        }
        val out = File(dir, name)
        if (!out.exists()) context.assets.open("$DIR/$name").use { i -> out.outputStream().use { i.copyTo(it) } }
        return out
    }
}

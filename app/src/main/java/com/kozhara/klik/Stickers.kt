package com.kozhara.klik

import android.content.ClipDescription
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.net.Uri
import android.util.LruCache
import android.view.inputmethod.EditorInfo
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream

/** A sticker pack: built in (assets/stickers/<id>) or the user's own (files/stickers/packs/<id>). */
data class StickerPack(val id: String, val title: String, val builtIn: Boolean, val items: List<String>) {
    /** References of its stickers, "pack/file". */
    val refs: List<String> get() = items.map { "$id/$it" }
}

/**
 * Sticker packs: Klik's own (original art, see tools/stickers) and packs the user makes from
 * pictures on the phone. Stickers are 512×512 WebP and are sent with commitContent: as real
 * stickers where the app takes them (WhatsApp: "image/webp.wasticker"), else as pictures.
 *
 * The user decides the order of packs and can hide any; that lives in prefs. Keyboard and
 * settings run in one process, so [version] tells the keyboard when packs change.
 */
object Stickers {
    private const val ASSETS = "stickers"
    private const val THUMB = 256
    private const val RECENT_MAX = 24
    private const val SP = "stickers"
    private const val KEY_ORDER = "order"
    private const val KEY_HIDDEN = "hidden"
    private const val KEY_RECENT = "recent"

    /** Bumped on every change to packs, their order or what is hidden. */
    val version = mutableIntStateOf(0)

    private fun sp(context: Context) = context.getSharedPreferences(SP, Context.MODE_PRIVATE)
    private fun userRoot(context: Context) = File(context.filesDir, "stickers/packs")
    private fun sentDir(context: Context) = File(context.filesDir, "stickers/sent").apply { mkdirs() }
    private fun isImage(name: String) = name.endsWith(".webp") || name.endsWith(".png")

    // ---------------------------------------------------------------- packs

    /** All packs in the user's order (hidden ones included). */
    fun packs(context: Context): List<StickerPack> {
        val all = mutableListOf<StickerPack>()
        context.assets.list(ASSETS).orEmpty().sorted().forEach { id ->
            val items = context.assets.list("$ASSETS/$id").orEmpty().filter(::isImage).sorted()
            if (items.isEmpty()) return@forEach
            val title = runCatching { context.assets.open("$ASSETS/$id/title.txt").bufferedReader().readText().trim() }
                .getOrDefault(id)
            all += StickerPack(id, title, true, items)
        }
        userRoot(context).listFiles().orEmpty().filter { it.isDirectory }.sortedBy { it.name }.forEach { dir ->
            val items = dir.list().orEmpty().filter(::isImage).sorted()
            val title = File(dir, "title.txt").takeIf { it.exists() }?.readText()?.trim().orEmpty().ifEmpty { dir.name }
            all += StickerPack(dir.name, title, false, items)
        }
        val order = order(context)
        return all.sortedBy { p -> order.indexOf(p.id).let { if (it < 0) Int.MAX_VALUE else it } }
    }

    /** Packs shown in the keyboard: not hidden and not empty. */
    fun visiblePacks(context: Context): List<StickerPack> {
        val hidden = hidden(context)
        return packs(context).filter { it.id !in hidden && it.items.isNotEmpty() }
    }

    private fun order(context: Context): List<String> =
        sp(context).getString(KEY_ORDER, "").orEmpty().split(',').filter { it.isNotEmpty() }

    /** Saves the order of packs (ids not listed keep their place after these). */
    fun setOrder(context: Context, ids: List<String>) {
        val rest = packs(context).map { it.id }.filter { it !in ids }
        sp(context).edit().putString(KEY_ORDER, (ids + rest).joinToString(",")).apply()
        version.intValue++
    }

    /** Moves a pack one place up (-1) or down (+1) among all packs. */
    fun move(context: Context, id: String, by: Int) {
        val ids = packs(context).map { it.id }.toMutableList()
        val i = ids.indexOf(id)
        val j = i + by
        if (i < 0 || j !in ids.indices) return
        ids.removeAt(i)
        ids.add(j, id)
        setOrder(context, ids)
    }

    fun hidden(context: Context): Set<String> =
        sp(context).getString(KEY_HIDDEN, "").orEmpty().split(',').filter { it.isNotEmpty() }.toSet()

    fun setHidden(context: Context, id: String, hide: Boolean) {
        val set = hidden(context).toMutableSet().apply { if (hide) add(id) else remove(id) }
        sp(context).edit().putString(KEY_HIDDEN, set.joinToString(",")).apply()
        version.intValue++
    }

    /** A new pack of the user's own, placed first. Returns its id. */
    fun createPack(context: Context, title: String): String {
        val id = "u" + System.currentTimeMillis()
        File(userRoot(context), id).apply { mkdirs() }.resolve("title.txt").writeText(title.trim())
        setOrder(context, listOf(id) + order(context))
        return id
    }

    fun rename(context: Context, id: String, title: String) {
        val dir = File(userRoot(context), id)
        if (dir.isDirectory) dir.resolve("title.txt").writeText(title.trim())
        version.intValue++
    }

    fun deletePack(context: Context, id: String) {
        File(userRoot(context), id).deleteRecursively()
        forgetRecent(context) { it.startsWith("$id/") }
        version.intValue++
    }

    fun deleteSticker(context: Context, ref: String) {
        val (pack, name) = ref.split('/', limit = 2).let { it[0] to it.getOrElse(1) { "" } }
        File(userRoot(context), "$pack/$name").delete()
        forgetRecent(context) { it == ref }
        thumbs.remove(ref)
        version.intValue++
    }

    /**
     * Turns pictures into stickers of a user's pack: fitted into 512×512 with transparent margins,
     * WebP under 100 KB (WhatsApp's limit). Returns how many were added.
     */
    fun addImages(context: Context, id: String, uris: List<Uri>): Int {
        val dir = File(userRoot(context), id).apply { mkdirs() }
        var added = 0
        uris.forEach { uri ->
            runCatching {
                val src = ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val big = maxOf(info.size.width, info.size.height)
                    if (big > 1024) d.setTargetSampleSize(big / 1024)
                }
                val out = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
                val k = 496f / maxOf(src.width, src.height)
                val w = src.width * k
                val h = src.height * k
                Canvas(out).drawBitmap(
                    src, null,
                    android.graphics.RectF((512 - w) / 2, (512 - h) / 2, (512 + w) / 2, (512 + h) / 2),
                    Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG),
                )
                src.recycle()
                var quality = 90
                var bytes: ByteArray
                do {
                    bytes = ByteArrayOutputStream().also { out.compress(Bitmap.CompressFormat.WEBP_LOSSY, quality, it) }.toByteArray()
                    quality -= 10
                } while (bytes.size > 100_000 && quality >= 30)
                out.recycle()
                File(dir, "%d_%02d.webp".format(System.currentTimeMillis(), added)).writeBytes(bytes)
                added++
            }
        }
        version.intValue++
        return added
    }

    // ---------------------------------------------------------------- recent

    fun recent(context: Context): List<String> {
        val hidden = hidden(context)
        return sp(context).getString(KEY_RECENT, "").orEmpty().split('\n')
            .filter { it.isNotEmpty() && it.substringBefore('/') !in hidden && exists(context, it) }
    }

    fun addRecent(context: Context, ref: String) {
        val list = (listOf(ref) + recent(context).filter { it != ref }).take(RECENT_MAX)
        sp(context).edit().putString(KEY_RECENT, list.joinToString("\n")).apply()
    }

    private fun forgetRecent(context: Context, drop: (String) -> Boolean) {
        val list = sp(context).getString(KEY_RECENT, "").orEmpty().split('\n').filter { it.isNotEmpty() && !drop(it) }
        sp(context).edit().putString(KEY_RECENT, list.joinToString("\n")).apply()
    }

    // ---------------------------------------------------------------- images

    private fun userFile(context: Context, ref: String) = File(userRoot(context), ref)

    private fun exists(context: Context, ref: String): Boolean =
        userFile(context, ref).exists() || runCatching { context.assets.open("$ASSETS/$ref").close() }.isSuccess

    private fun open(context: Context, ref: String): InputStream =
        userFile(context, ref).takeIf { it.exists() }?.inputStream() ?: context.assets.open("$ASSETS/$ref")

    private val thumbs = object : LruCache<String, ImageBitmap>(48 * THUMB * THUMB * 4) {
        override fun sizeOf(key: String, value: ImageBitmap) = value.width * value.height * 4
    }

    /** A small copy for the keyboard and settings (cached; call off the main thread). */
    fun thumb(context: Context, ref: String): ImageBitmap? {
        thumbs.get(ref)?.let { return it }
        return runCatching {
            val opts = BitmapFactory.Options().apply { inSampleSize = 2 }
            open(context, ref).use { BitmapFactory.decodeStream(it, null, opts) }!!.asImageBitmap()
        }.getOrNull()?.also { thumbs.put(ref, it) }
    }

    /** The best type the field accepts for a sticker, or null if it takes no pictures. */
    fun mimeFor(info: EditorInfo?): String? {
        val accepted = info?.contentMimeTypes ?: return null
        fun ok(m: String) = accepted.any { ClipDescription.compareMimeTypes(m, it) }
        return listOf("image/webp.wasticker", "image/webp", "image/png").firstOrNull { ok(it) }
    }

    /** The sticker as a file the receiving app can read (PNG if the field only takes PNG). */
    fun file(context: Context, ref: String, mime: String): File {
        val base = ref.replace('/', '_').substringBeforeLast('.')
        if (mime == "image/png") {
            val out = File(sentDir(context), "$base.png")
            if (!out.exists()) {
                val bmp = open(context, ref).use { BitmapFactory.decodeStream(it) }
                out.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            }
            return out
        }
        userFile(context, ref).takeIf { it.exists() }?.let { return it }
        val out = File(sentDir(context), "$base.webp")
        if (!out.exists()) open(context, ref).use { i -> out.outputStream().use { i.copyTo(it) } }
        return out
    }
}

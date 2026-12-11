package com.kozhara.klik

import android.content.Context
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

enum class ClipState { RECENT, PINNED, SAVED }

data class Clip(
    val id: Long,
    /** Text of a text clip; null for an image. */
    val text: String?,
    /** File name inside filesDir/clips for an image clip. */
    val file: String?,
    val mime: String?,
    /** Where an image came from, to avoid storing the same copy twice. */
    val source: String?,
    val created: Long,
    val used: Long,
    val state: ClipState,
    val pinnedAt: Long,
    /** Only saved clips have a name. */
    val name: String?,
) {
    val isImage: Boolean get() = file != null
}

/**
 * Clipboard history, kept only on the phone (a JSON file plus copied images).
 *
 * - Recent: the last [MAX_RECENT] copies.
 * - Pinned: at most [MAX_PINNED]; pinning one more moves the oldest pin to Saved.
 * - Saved: no limit, each with a name.
 */
class ClipStore(private val context: Context) {
    private val dir = File(context.filesDir, "clips").apply { mkdirs() }
    private val index = File(dir, "clips.json")

    var clips by mutableStateOf(load())
        private set

    private var loadedAt = index.lastModified()

    /** Picks up changes written by another copy of the store (a restore in settings). */
    fun reloadIfChanged() {
        if (index.lastModified() != loadedAt) {
            clips = load()
            loadedAt = index.lastModified()
        }
    }

    /** Pinned and Saved clips, for a backup copy. Images come as base64. */
    fun exportKept(): JSONArray {
        val arr = JSONArray()
        clips.filter { it.state != ClipState.RECENT }.forEach { c ->
            val o = JSONObject()
                .put("text", c.text ?: JSONObject.NULL)
                .put("mime", c.mime ?: JSONObject.NULL)
                .put("state", c.state.name)
                .put("name", c.name ?: JSONObject.NULL)
            fileOf(c)?.let { o.put("image", android.util.Base64.encodeToString(it.readBytes(), android.util.Base64.NO_WRAP)) }
            if (c.text != null || o.has("image")) arr.put(o)
        }
        return arr
    }

    /** Adds clips from a backup copy; ones already here (same text) are skipped. Returns how many were added. */
    fun importKept(arr: JSONArray): Int {
        var added = 0
        val now = System.currentTimeMillis()
        val list = clips.toMutableList()
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val text = o.optStringOrNull("text")
            if (text != null && list.any { it.text == text }) continue
            val state = runCatching { ClipState.valueOf(o.getString("state")) }.getOrDefault(ClipState.SAVED)
            var file: String? = null
            o.optStringOrNull("image")?.let { b64 ->
                file = "restored-${now}-$i"
                File(dir, file!!).writeBytes(android.util.Base64.decode(b64, android.util.Base64.NO_WRAP))
            }
            if (text == null && file == null) continue
            val id = (list.maxOfOrNull { it.id } ?: now).coerceAtLeast(now) + 1
            list += Clip(id, text, file, o.optStringOrNull("mime"), null, now, now, state, if (state == ClipState.PINNED) now + i else 0, o.optStringOrNull("name"))
            added++
        }
        clips = list
        // Never more pins than allowed: the oldest extra ones become Saved.
        val extra = pinned.dropLast(MAX_PINNED)
        if (extra.isNotEmpty()) {
            val ids = extra.map { it.id }.toSet()
            clips = clips.map { if (it.id in ids) it.copy(state = ClipState.SAVED, name = it.name ?: defaultName(it)) else it }
        }
        persist()
        loadedAt = index.lastModified()
        return added
    }

    val pinned: List<Clip> get() = clips.filter { it.state == ClipState.PINNED }.sortedBy { it.pinnedAt }
    val saved: List<Clip> get() = clips.filter { it.state == ClipState.SAVED }.sortedByDescending { maxOf(it.used, it.created) }
    val recent: List<Clip> get() = clips.filter { it.state == ClipState.RECENT }.sortedByDescending { it.created }

    fun find(id: Long?): Clip? = id?.let { i -> clips.firstOrNull { it.id == i } }

    fun fileOf(clip: Clip): File? = clip.file?.let { File(dir, it) }?.takeIf { it.exists() }

    /** A new text copy. Returns the clip that now represents it. */
    fun addText(text: String): Clip {
        val now = System.currentTimeMillis()
        val existing = clips.firstOrNull { it.text == text }
        if (existing != null) {
            val updated = if (existing.state == ClipState.RECENT) existing.copy(created = now) else existing
            replace(updated)
            return updated
        }
        val clip = Clip(newId(), text, null, null, null, now, 0, ClipState.RECENT, 0, null)
        clips = clips + clip
        trimRecent()
        return clip
    }

    /** Copies the image behind [uri] into Klik's own folder. Runs off the main thread. */
    fun copyImage(uri: Uri, mime: String): Pair<String, String>? = try {
        val ext = when {
            mime.contains("png") -> "png"
            mime.contains("gif") -> "gif"
            mime.contains("webp") -> "webp"
            else -> "jpg"
        }
        val name = "img_${System.currentTimeMillis()}.$ext"
        context.contentResolver.openInputStream(uri)?.use { input ->
            File(dir, name).outputStream().use { input.copyTo(it) }
        } ?: throw IllegalStateException("no stream")
        name to mime
    } catch (e: Exception) {
        null
    }

    fun hasSource(source: String): Clip? = clips.firstOrNull { it.source == source }

    fun addImage(file: String, mime: String, source: String): Clip {
        val clip = Clip(newId(), null, file, mime, source, System.currentTimeMillis(), 0, ClipState.RECENT, 0, null)
        clips = clips + clip
        trimRecent()
        return clip
    }

    fun pin(id: Long) {
        val clip = find(id) ?: return
        replace(clip.copy(state = ClipState.PINNED, pinnedAt = System.currentTimeMillis()))
        val pins = pinned
        if (pins.size > MAX_PINNED) {
            val oldest = pins.first()
            replace(oldest.copy(state = ClipState.SAVED, name = oldest.name ?: defaultName(oldest)))
        }
    }

    fun unpin(id: Long) {
        val clip = find(id) ?: return
        replace(clip.copy(state = ClipState.RECENT, created = System.currentTimeMillis()))
        trimRecent()
    }

    fun save(id: Long) {
        val clip = find(id) ?: return
        replace(clip.copy(state = ClipState.SAVED, name = clip.name ?: defaultName(clip)))
    }

    fun rename(id: Long, name: String) {
        val clip = find(id) ?: return
        replace(clip.copy(name = name.trim().ifEmpty { defaultName(clip) }))
    }

    fun delete(id: Long) {
        val clip = find(id) ?: return
        fileOf(clip)?.delete()
        clips = clips.filter { it.id != id }
        persist()
    }

    fun markUsed(id: Long) {
        val clip = find(id) ?: return
        replace(clip.copy(used = System.currentTimeMillis()))
    }

    fun defaultName(clip: Clip): String =
        clip.text?.trim()?.lineSequence()?.firstOrNull()?.take(40)?.trim()?.ifEmpty { null }
            ?: context.getString(R.string.clip_image)

    // ---- internals ----

    private fun replace(clip: Clip) {
        clips = clips.map { if (it.id == clip.id) clip else it }
        persist()
    }

    private fun trimRecent() {
        val drop = recent.drop(MAX_RECENT)
        drop.forEach { c -> fileOf(c)?.delete() }
        val ids = drop.map { it.id }.toSet()
        clips = clips.filter { it.id !in ids }
        persist()
    }

    private fun newId(): Long {
        val now = System.currentTimeMillis()
        val max = clips.maxOfOrNull { it.id } ?: 0
        return if (now > max) now else max + 1
    }

    private fun persist() {
        val arr = JSONArray()
        clips.forEach { c ->
            arr.put(
                JSONObject()
                    .put("id", c.id)
                    .put("text", c.text ?: JSONObject.NULL)
                    .put("file", c.file ?: JSONObject.NULL)
                    .put("mime", c.mime ?: JSONObject.NULL)
                    .put("source", c.source ?: JSONObject.NULL)
                    .put("created", c.created)
                    .put("used", c.used)
                    .put("state", c.state.name)
                    .put("pinnedAt", c.pinnedAt)
                    .put("name", c.name ?: JSONObject.NULL)
            )
        }
        val tmp = File(dir, "clips.json.tmp")
        tmp.writeText(arr.toString())
        tmp.renameTo(index)
        loadedAt = index.lastModified()
    }

    private fun load(): List<Clip> = try {
        if (!index.exists()) emptyList() else {
            val arr = JSONArray(index.readText())
            (0 until arr.length()).map { i ->
                val o = arr.getJSONObject(i)
                Clip(
                    id = o.getLong("id"),
                    text = o.optStringOrNull("text"),
                    file = o.optStringOrNull("file"),
                    mime = o.optStringOrNull("mime"),
                    source = o.optStringOrNull("source"),
                    created = o.optLong("created"),
                    used = o.optLong("used"),
                    state = runCatching { ClipState.valueOf(o.getString("state")) }.getOrDefault(ClipState.RECENT),
                    pinnedAt = o.optLong("pinnedAt"),
                    name = o.optStringOrNull("name"),
                )
            }
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun JSONObject.optStringOrNull(key: String): String? =
        if (isNull(key)) null else optString(key, "").ifEmpty { null }

    companion object {
        const val MAX_RECENT = 30
        const val MAX_PINNED = 3
    }
}

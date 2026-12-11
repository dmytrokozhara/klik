package com.kozhara.klik

import android.Manifest
import android.content.ContentUris
import android.content.Context
import android.content.pm.PackageManager
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore

/**
 * New screenshots go into the clipboard history like copied pictures, and show up as the
 * "just copied" chip: take a screenshot, open a chat, tap to paste.
 * Needs the "Photos and videos" permission; nothing is read until it is given.
 */
class Screenshots(private val context: Context, private val onNew: (Shot) -> Unit) {
    data class Shot(val uri: Uri, val mime: String, val source: String)

    private val prefs = context.getSharedPreferences("klik_screenshots", Context.MODE_PRIVATE)
    private val handler = Handler(Looper.getMainLooper())
    private val observer = object : ContentObserver(handler) {
        override fun onChange(selfChange: Boolean) {
            // A screenshot is written in steps; look once it has settled.
            handler.removeCallbacks(scanTask)
            handler.postDelayed(scanTask, 700)
        }
    }
    private val scanTask = Runnable { scan() }
    private var watching = false

    fun allowed(): Boolean =
        context.checkSelfPermission(Manifest.permission.READ_MEDIA_IMAGES) == PackageManager.PERMISSION_GRANTED

    fun start() {
        if (watching || !allowed()) return
        context.contentResolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, observer)
        watching = true
        // From now on only: older screenshots are not pulled in.
        if (!prefs.contains(KEY_SEEN)) prefs.edit().putLong(KEY_SEEN, System.currentTimeMillis() / 1000).apply()
    }

    fun stop() {
        if (!watching) return
        context.contentResolver.unregisterContentObserver(observer)
        watching = false
    }

    /** Picks up screenshots taken since the last look (also when the keyboard opens). */
    fun scan() {
        if (!allowed()) return
        start()
        val seen = prefs.getLong(KEY_SEEN, System.currentTimeMillis() / 1000)
        val found = mutableListOf<Pair<Long, Shot>>()
        runCatching {
            context.contentResolver.query(
                MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
                arrayOf(MediaStore.Images.Media._ID, MediaStore.Images.Media.MIME_TYPE, MediaStore.Images.Media.DATE_ADDED),
                "${MediaStore.Images.Media.DATE_ADDED} >= ? AND ${MediaStore.Images.Media.IS_PENDING} = 0 AND " +
                    "(${MediaStore.Images.Media.RELATIVE_PATH} LIKE ? OR ${MediaStore.Images.Media.BUCKET_DISPLAY_NAME} LIKE ?)",
                arrayOf(seen.toString(), "%Screenshots%", "%Screenshots%"),
                "${MediaStore.Images.Media.DATE_ADDED} DESC",
            )?.use { c ->
                while (c.moveToNext() && found.size < 5) {
                    val id = c.getLong(0)
                    val uri = ContentUris.withAppendedId(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id)
                    found += c.getLong(2) to Shot(uri, c.getString(1) ?: "image/png", "screenshot:$id")
                }
            }
        }
        if (found.isEmpty()) return
        // Oldest first, so the newest ends up as the "just copied" one.
        found.sortedBy { it.first }.forEach { onNew(it.second) }
        prefs.edit().putLong(KEY_SEEN, found.maxOf { it.first }).apply()
    }

    companion object {
        private const val KEY_SEEN = "seen_until"
    }
}

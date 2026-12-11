package com.kozhara.klik

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Updates Klik from its own GitHub releases: every build of `main` is published as the release
 * "latest" titled "Klik <major>.<minor>.<build>", and the build number is the app's versionCode.
 */
class Updater(private val context: Context) {
    data class Release(val build: Int, val name: String, val apkUrl: String)

    private val dm = context.getSystemService(DownloadManager::class.java)
    private val sp = context.getSharedPreferences("klik_update", Context.MODE_PRIVATE)
    private val file: File get() = File(context.getExternalFilesDir("updates"), "klik.apk")

    val currentBuild: Int
        get() = context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode.toInt()

    val currentName: String
        get() = context.packageManager.getPackageInfo(context.packageName, 0).versionName.orEmpty()

    /** The newest published build, or null if GitHub can't be reached. */
    suspend fun latest(): Release? = withContext(Dispatchers.IO) {
        runCatching {
            val conn = URL(API).openConnection() as HttpURLConnection
            conn.connectTimeout = 10_000
            conn.readTimeout = 15_000
            conn.setRequestProperty("Accept", "application/vnd.github+json")
            val body = conn.inputStream.bufferedReader().use { it.readText() }
            conn.disconnect()
            val json = JSONObject(body)
            val name = json.getString("name")
            val version = Regex("""(\d+)\.(\d+)\.(\d+)""").find(name) ?: return@runCatching null
            val build = version.groupValues[3].toInt()
            val assets = json.getJSONArray("assets")
            val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
                .firstOrNull { it.getString("name").endsWith(".apk") } ?: return@runCatching null
            Release(build, version.value, apk.getString("browser_download_url"))
        }.getOrNull()
    }

    fun download(release: Release) {
        downloadId()?.let { dm.remove(it) }
        file.delete()
        val request = DownloadManager.Request(Uri.parse(release.apkUrl))
            .setTitle("Klik ${release.name}")
            .setMimeType(APK_MIME)
            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE)
            .setDestinationInExternalFilesDir(context, "updates", "klik.apk")
        sp.edit().putLong(KEY_ID, dm.enqueue(request)).apply()
    }

    private fun downloadId(): Long? = sp.getLong(KEY_ID, -1).takeIf { it >= 0 }

    /** null = nothing downloading; 0..99 = percent; 100 = downloaded and ready; -1 = failed. */
    fun progress(): Int? {
        val id = downloadId() ?: return null
        dm.query(DownloadManager.Query().setFilterById(id)).use { c ->
            if (c == null || !c.moveToFirst()) return null
            val state = c.getInt(c.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS))
            val done = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR))
            val total = c.getLong(c.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
            return when (state) {
                DownloadManager.STATUS_SUCCESSFUL -> 100
                DownloadManager.STATUS_FAILED -> {
                    sp.edit().remove(KEY_ID).apply()
                    -1
                }
                else -> if (total > 0) (done * 99 / total).toInt() else 0
            }
        }
    }

    /**
     * Opens Android's installer for the downloaded APK. The first time, Android asks to allow Klik
     * to install apps; then the installer shows a single "Update" button.
     */
    fun install(): Boolean {
        if (!context.packageManager.canRequestPackageInstalls()) {
            context.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${context.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
            return false
        }
        if (!file.exists()) return false
        val uri = FileProvider.getUriForFile(context, "${context.packageName}.clips", file)
        context.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, APK_MIME)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        sp.edit().remove(KEY_ID).apply()
        return true
    }

    companion object {
        private const val API = "https://api.github.com/repos/dmytrokozhara/klik/releases/tags/latest"
        private const val APK_MIME = "application/vnd.android.package-archive"
        private const val KEY_ID = "download_id"
    }
}

package com.kozhara.klik

import android.Manifest
import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * What Klik can tell about itself when something stops working: Android version, where the
 * models are and whether their files are there, why Klik's process ended recently (Android 17
 * kills apps over its memory limit without a crash report) and the last errors. Shown in
 * Settings → About → Diagnostics, to copy and send. Nothing here leaves the phone by itself.
 */
object Diagnostics {
    private const val SP = "klik_diag"
    private const val KEY_LOG = "log"
    private const val MAX_LINES = 30
    private val time = SimpleDateFormat("dd.MM HH:mm:ss", Locale.ROOT)

    /** Remembers one line (the last [MAX_LINES] are kept). */
    fun note(context: Context, what: String) {
        runCatching {
            val sp = context.getSharedPreferences(SP, Context.MODE_PRIVATE)
            val lines = sp.getString(KEY_LOG, "").orEmpty().split('\n').filter { it.isNotBlank() }
            val line = time.format(Date()) + "  " + what.replace('\n', ' ').take(300)
            sp.edit().putString(KEY_LOG, (lines + line).takeLast(MAX_LINES).joinToString("\n")).apply()
        }
    }

    /** Uncaught exceptions are noted before Android ends the process as usual. */
    fun catchCrashes(context: Context) {
        val app = context.applicationContext
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, e ->
            note(app, "CRASH ${e.javaClass.simpleName}: ${e.message} @ ${e.stackTrace.take(3).joinToString(" < ")}")
            previous?.uncaughtException(thread, e)
        }
    }

    fun report(context: Context): String = buildString {
        val pm = context.packageManager
        val info = runCatching { pm.getPackageInfo(context.packageName, 0) }.getOrNull()
        appendLine("Klik ${info?.versionName} (${info?.longVersionCode})")
        appendLine("Android ${Build.VERSION.RELEASE} (API ${Build.VERSION.SDK_INT}), ${Build.MANUFACTURER} ${Build.MODEL}")
        val am = context.getSystemService(ActivityManager::class.java)
        val mem = ActivityManager.MemoryInfo().also { am.getMemoryInfo(it) }
        appendLine("RAM ${mem.totalMem / MB} MB, free ${mem.availMem / MB} MB, low=${mem.lowMemory}")
        val mic = context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        appendLine("Microphone: ${if (mic) "allowed" else "NOT allowed"}")
        val prefs = Prefs(context)
        appendLine("Speak: ${prefs.speakLanguage}, translate to: ${prefs.translateTo}, engine: ${prefs.translateEngine}")

        appendLine()
        val dir = context.getExternalFilesDir("models")
        appendLine("Models: ${dir?.absolutePath ?: "NO external files dir"}")
        if (dir != null) {
            appendLine("  exists=${dir.exists()}, readable=${dir.canRead()}, free ${dir.usableSpace / MB} MB")
            val files = dir.listFiles().orEmpty().sortedBy { it.name }
            if (files.isEmpty()) appendLine("  (folder is empty)")
            files.forEach { appendLine("  ${it.name}  ${it.length() / MB} MB") }
        }
        val models = ModelFiles(context)
        SpeechModel.entries.forEach { m ->
            val missing = m.parts.map { File(dir, it.file) }.filter { !it.exists() || it.length() == 0L }.map { it.name }
            append("  ${m.title}: ${runCatching { models.status(m) }.getOrElse { "status error: ${it.message}" }}")
            if (missing.isNotEmpty() && missing.size < m.parts.size) append(" (missing: ${missing.joinToString()})")
            appendLine()
        }

        appendLine()
        appendLine("Recent exits:")
        runCatching { am.getHistoricalProcessExitReasons(context.packageName, 0, 8) }.getOrNull().orEmpty().forEach { e ->
            appendLine(
                "  ${time.format(Date(e.timestamp))} ${reason(e.reason)} " +
                    "pss=${e.pss / 1024} MB rss=${e.rss / 1024} MB imp=${e.importance}" +
                    (e.description?.let { " — $it" } ?: ""),
            )
        }

        appendLine()
        appendLine("Last errors:")
        val log = context.getSharedPreferences(SP, Context.MODE_PRIVATE).getString(KEY_LOG, "").orEmpty()
        if (log.isBlank()) appendLine("  (none)") else log.lines().takeLast(15).forEach { appendLine("  $it") }
    }

    private const val MB = 1024L * 1024L

    private fun reason(r: Int) = when (r) {
        ApplicationExitInfo.REASON_EXIT_SELF -> "exit-self"
        ApplicationExitInfo.REASON_SIGNALED -> "signaled"
        ApplicationExitInfo.REASON_LOW_MEMORY -> "LOW-MEMORY"
        ApplicationExitInfo.REASON_CRASH -> "CRASH"
        ApplicationExitInfo.REASON_CRASH_NATIVE -> "CRASH-NATIVE"
        ApplicationExitInfo.REASON_ANR -> "ANR"
        ApplicationExitInfo.REASON_INITIALIZATION_FAILURE -> "init-failure"
        ApplicationExitInfo.REASON_PERMISSION_CHANGE -> "permission-change"
        ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE -> "EXCESSIVE-RESOURCES"
        ApplicationExitInfo.REASON_USER_REQUESTED -> "user-requested"
        ApplicationExitInfo.REASON_USER_STOPPED -> "user-stopped"
        ApplicationExitInfo.REASON_DEPENDENCY_DIED -> "dependency-died"
        ApplicationExitInfo.REASON_OTHER -> "other"
        ApplicationExitInfo.REASON_FREEZER -> "freezer"
        ApplicationExitInfo.REASON_PACKAGE_STATE_CHANGE -> "package-state"
        ApplicationExitInfo.REASON_PACKAGE_UPDATED -> "package-updated"
        else -> "reason-$r"
    }
}

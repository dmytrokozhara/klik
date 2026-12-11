package com.kozhara.klik

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.security.KeyStore
import java.security.SecureRandom
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec
import org.json.JSONArray
import org.json.JSONObject

/**
 * A copy of what's worth keeping across a reinstall or a new phone: settings (languages,
 * replacements, choices) and the Pinned and Saved clips. Encrypted with a password the person
 * chooses (AES-256-GCM, key from PBKDF2), written to a file they pick (Google Drive, Downloads…),
 * and, if they turn it on, refreshed there once a week. Recent clips and models are not included.
 */
object Backup {
    private const val PREFS = "klik"
    private const val ITERATIONS = 210_000

    /** Wrong password, or not a Klik backup. */
    class WrongPassword : Exception("wrong password")

    /** The file is encrypted and no password was given. */
    class NeedsPassword : Exception("password needed")

    // ---------------------------------------------------------------- write / read

    fun write(context: Context, uri: Uri, password: String) {
        val prefs = JSONObject()
        for ((k, v) in context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all) {
            if (k in LOCAL_ONLY) continue
            when (v) {
                is String -> prefs.put(k, JSONObject().put("s", v))
                is Boolean -> prefs.put(k, JSONObject().put("b", v))
                is Int -> prefs.put(k, JSONObject().put("i", v))
                is Long -> prefs.put(k, JSONObject().put("l", v))
                is Float -> prefs.put(k, JSONObject().put("f", v.toDouble()))
            }
        }
        val plain = JSONObject()
            .put("created", System.currentTimeMillis())
            .put("prefs", prefs)
            .put("clips", ClipStore(context).exportKept())
            .toString().toByteArray()
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val iv = ByteArray(12).also { SecureRandom().nextBytes(it) }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply {
            init(Cipher.ENCRYPT_MODE, passwordKey(password, salt, ITERATIONS), GCMParameterSpec(128, iv))
        }
        val file = JSONObject()
            .put("klik_backup", 2)
            .put("kdf", "PBKDF2WithHmacSHA256")
            .put("iterations", ITERATIONS)
            .put("salt", b64(salt))
            .put("iv", b64(iv))
            .put("data", b64(cipher.doFinal(plain)))
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(file.toString().toByteArray()) }
        Prefs(context).lastBackupAt = System.currentTimeMillis()
    }

    fun isEncrypted(context: Context, uri: Uri): Boolean = runCatching { JSONObject(readText(context, uri)).has("data") }.getOrDefault(false)

    /** Restores the copy; returns how many clips were added. */
    fun read(context: Context, uri: Uri, password: String?): Int {
        val root = JSONObject(readText(context, uri))
        val content = when {
            root.has("data") -> {
                password ?: throw NeedsPassword()
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                val key = passwordKey(password, unb64(root.getString("salt")), root.optInt("iterations", ITERATIONS))
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(128, unb64(root.getString("iv"))))
                val plain = runCatching { cipher.doFinal(unb64(root.getString("data"))) }.getOrElse { throw WrongPassword() }
                JSONObject(String(plain))
            }
            root.has("klik_backup") -> root // older, unencrypted copies
            else -> throw IllegalArgumentException("not a Klik backup")
        }
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        val prefs = content.optJSONObject("prefs") ?: JSONObject()
        for (k in prefs.keys()) {
            if (k in LOCAL_ONLY) continue
            val o = prefs.getJSONObject(k)
            when {
                o.has("s") -> edit.putString(k, o.getString("s"))
                o.has("b") -> edit.putBoolean(k, o.getBoolean("b"))
                o.has("i") -> edit.putInt(k, o.getInt("i"))
                o.has("l") -> edit.putLong(k, o.getLong("l"))
                o.has("f") -> edit.putFloat(k, o.getDouble("f").toFloat())
            }
        }
        edit.apply()
        return ClipStore(context).importKept(content.optJSONArray("clips") ?: JSONArray())
    }

    private fun readText(context: Context, uri: Uri) =
        context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }

    // ---------------------------------------------------------------- weekly copy

    /**
     * Turns on the weekly copy into [uri] (a file the person just created), protected by [password].
     * The password is kept on this phone only, sealed by the Android Keystore.
     */
    fun enableWeekly(context: Context, uri: Uri, password: String) {
        context.contentResolver.takePersistableUriPermission(
            uri, Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
        val prefs = Prefs(context)
        prefs.backupUri = uri.toString()
        prefs.backupSecret = Sealed.seal(password)
        write(context, uri, password)
        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            WORK, ExistingPeriodicWorkPolicy.UPDATE,
            PeriodicWorkRequestBuilder<BackupWorker>(7, TimeUnit.DAYS).build(),
        )
    }

    fun disableWeekly(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(WORK)
        val prefs = Prefs(context)
        prefs.backupUri?.let { u ->
            runCatching {
                context.contentResolver.releasePersistableUriPermission(
                    Uri.parse(u), Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
                )
            }
        }
        prefs.backupUri = null
        prefs.backupSecret = null
    }

    /** The saved password for the weekly copy, if it is on. */
    fun savedPassword(context: Context): String? = Prefs(context).backupSecret?.let { runCatching { Sealed.open(it) }.getOrNull() }

    /** Writes the weekly copy now (also what the weekly job does). */
    fun writeWeeklyNow(context: Context): Boolean {
        val prefs = Prefs(context)
        val uri = prefs.backupUri ?: return false
        val password = savedPassword(context) ?: return false
        write(context, Uri.parse(uri), password)
        return true
    }

    class BackupWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
        override suspend fun doWork(): Result =
            if (runCatching { writeWeeklyNow(applicationContext) }.getOrDefault(false)) Result.success() else Result.retry()
    }

    private const val WORK = "klik-weekly-backup"

    /** Not copied: where this phone's copy goes and its sealed password only work on this phone. */
    private val LOCAL_ONLY = setOf("backup_uri", "backup_secret", "last_backup_at")

    // ---------------------------------------------------------------- crypto helpers

    private fun passwordKey(password: String, salt: ByteArray, iterations: Int): SecretKey {
        val spec = PBEKeySpec(password.toCharArray(), salt, iterations, 256)
        val bytes = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
        return SecretKeySpec(bytes, "AES")
    }

    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    /** Seals small secrets with a key that never leaves the phone's Keystore. */
    private object Sealed {
        private const val ALIAS = "klik-backup-password"

        private fun key(): SecretKey {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getKey(ALIAS, null) as? SecretKey)?.let { return it }
            return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
                init(
                    KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                        .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                        .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                        .setKeySize(256)
                        .build()
                )
            }.generateKey()
        }

        fun seal(secret: String): String {
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
            return b64(c.iv) + ":" + b64(c.doFinal(secret.toByteArray()))
        }

        fun open(sealed: String): String {
            val (iv, data) = sealed.split(':')
            val c = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, unb64(iv))) }
            return String(c.doFinal(unb64(data)))
        }
    }
}

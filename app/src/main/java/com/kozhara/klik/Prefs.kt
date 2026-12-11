package com.kozhara.klik

import android.content.Context
import android.content.SharedPreferences

class Prefs(context: Context) {
    private val sp: SharedPreferences =
        context.getSharedPreferences("klik", Context.MODE_PRIVATE)

    var haptics: Boolean
        get() = sp.getBoolean(KEY_HAPTICS, true)
        set(value) = sp.edit().putBoolean(KEY_HAPTICS, value).apply()

    /** Off by default: Klik types exactly what you press. */
    var autoCapitalize: Boolean
        get() = sp.getBoolean(KEY_AUTOCAP, false)
        set(value) = sp.edit().putBoolean(KEY_AUTOCAP, value).apply()

    var language: String?
        get() = sp.getString(KEY_LANGUAGE, null)
        set(value) = sp.edit().putString(KEY_LANGUAGE, value).apply()

    /** The user's own Gemini API key, only for the speech test bench (cloud is opt-in). */
    var geminiKey: String
        get() = sp.getString(KEY_GEMINI_KEY, "").orEmpty()
        set(value) = sp.edit().putString(KEY_GEMINI_KEY, value).apply()

    var geminiModel: String
        get() = sp.getString(KEY_GEMINI_MODEL, "gemini-flash-latest").orEmpty()
        set(value) = sp.edit().putString(KEY_GEMINI_MODEL, value).apply()

    /** Recogniser for dictation, see [SpeechChoice]. */
    var speechEngine: String
        get() = sp.getString(KEY_SPEECH, SpeechChoice.PARAKEET.key).orEmpty()
        set(value) = sp.edit().putString(KEY_SPEECH, value).apply()

    /** Gemma tidy-up after dictation: "full" or "off" (default: Parakeet already punctuates). */
    var cleanup: String
        get() = sp.getString(KEY_CLEANUP, "off").orEmpty()
        set(value) = sp.edit().putString(KEY_CLEANUP, value).apply()

    val hasSpeakLanguage: Boolean get() = sp.contains("speak_language")

    /** The language the person dictates in (a [Lang] code). */
    var speakLanguage: String
        get() = sp.getString("speak_language", null) ?: Languages.default().code
        set(value) = sp.edit().putString("speak_language", value).apply()

    /** Holding the mic translates into this language (a [Lang] code). */
    var translateTo: String
        get() = sp.getString("translate_to", null) ?: if (speakLanguage == "en") "uk" else "en"
        set(value) = sp.edit().putString("translate_to", value).apply()

    /** Translation: "fast" (ML Kit, offline, small) or "gemma" (more precise, slower, 3.7 GB while working). */
    var translateEngine: String
        get() = sp.getString("translate_engine", "fast").orEmpty()
        set(value) = sp.edit().putString("translate_engine", value).apply()

    /** Every time the keyboard opens, start with the main language (the one you speak). */
    var openWithMainLanguage: Boolean
        get() = sp.getBoolean("open_main_language", true)
        set(value) = sp.edit().putBoolean("open_main_language", value).apply()

    /** The file the weekly backup goes to (a document Uri), or null if it's off. */
    var backupUri: String?
        get() = sp.getString("backup_uri", null)
        set(value) = sp.edit().putString("backup_uri", value).apply()

    /** The backup password, sealed by the Android Keystore (works on this phone only). */
    var backupSecret: String?
        get() = sp.getString("backup_secret", null)
        set(value) = sp.edit().putString("backup_secret", value).apply()

    var lastBackupAt: Long
        get() = sp.getLong("last_backup_at", 0)
        set(value) = sp.edit().putLong("last_backup_at", value).apply()

    /** "Heard → written" pairs for dictation, one per line, e.g. "Клод = Claude". */
    var replacements: String
        get() = sp.getString(KEY_REPLACEMENTS, DEFAULT_REPLACEMENTS).orEmpty()
        set(value) = sp.edit().putString(KEY_REPLACEMENTS, value).apply()

    companion object {
        private const val KEY_SPEECH = "speech_engine"
        private const val KEY_CLEANUP = "cleanup_v2"
        private const val KEY_REPLACEMENTS = "replacements"
        const val DEFAULT_REPLACEMENTS = "Клод = Claude\nДжимнай = Gemini\nДжеміні = Gemini"
        private const val KEY_GEMINI_KEY = "gemini_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_AUTOCAP = "autocap"
        private const val KEY_LANGUAGE = "language"
    }
}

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
        get() = sp.getString(KEY_SPEECH, SpeechChoice.HYBRID.key).orEmpty()
        set(value) = sp.edit().putString(KEY_SPEECH, value).apply()

    /** Clean-up after dictation: "full", "fast" (Gemini Nano variants) or "off". */
    var cleanup: String
        get() = sp.getString(KEY_CLEANUP, "full").orEmpty()
        set(value) = sp.edit().putString(KEY_CLEANUP, value).apply()

    /** Gemma for text work (clean-up, translation, ✦ fix): "e2b" (faster) or "e4b" (more accurate). */
    var textModel: String
        get() = sp.getString("text_model", "e2b").orEmpty()
        set(value) = sp.edit().putString("text_model", value).apply()

    /** Run Whisper on the GPU (Vulkan) when possible. Turned off automatically after a GPU crash. */
    var whisperGpu: Boolean
        get() = sp.getBoolean(KEY_WHISPER_GPU_V2, false)
        set(value) = sp.edit().putBoolean(KEY_WHISPER_GPU_V2, value).commit().let { }

    /** Set while a GPU load is being tried; still set on the next start = it crashed. */
    var whisperGpuAttempt: Boolean
        get() = sp.getBoolean(KEY_WHISPER_GPU_ATTEMPT, false)
        set(value) = sp.edit().putBoolean(KEY_WHISPER_GPU_ATTEMPT, value).commit().let { }

    companion object {
        private const val KEY_WHISPER_GPU_V2 = "whisper_gpu_v2"
        private const val KEY_WHISPER_GPU_ATTEMPT = "whisper_gpu_attempt"
        private const val KEY_SPEECH = "speech_engine"
        private const val KEY_CLEANUP = "cleanup"
        private const val KEY_GEMINI_KEY = "gemini_key"
        private const val KEY_GEMINI_MODEL = "gemini_model"
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_AUTOCAP = "autocap"
        private const val KEY_LANGUAGE = "language"
    }
}

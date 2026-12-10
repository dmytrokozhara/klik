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

    companion object {
        private const val KEY_HAPTICS = "haptics"
        private const val KEY_AUTOCAP = "autocap"
        private const val KEY_LANGUAGE = "language"
    }
}

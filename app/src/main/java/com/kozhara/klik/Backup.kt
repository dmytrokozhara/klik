package com.kozhara.klik

import android.content.Context
import android.net.Uri
import org.json.JSONObject

/**
 * A copy of what's worth keeping across a reinstall or a new phone: settings (languages,
 * replacements, choices) and the Pinned and Saved clips. Written to a file the person picks
 * (Google Drive, Downloads...) and read back from it. Recent clips and models are not included.
 */
object Backup {
    private const val PREFS = "klik"

    fun write(context: Context, uri: Uri) {
        val prefs = JSONObject()
        for ((k, v) in context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).all) {
            when (v) {
                is String -> prefs.put(k, JSONObject().put("s", v))
                is Boolean -> prefs.put(k, JSONObject().put("b", v))
                is Int -> prefs.put(k, JSONObject().put("i", v))
                is Long -> prefs.put(k, JSONObject().put("l", v))
                is Float -> prefs.put(k, JSONObject().put("f", v.toDouble()))
            }
        }
        val root = JSONObject()
            .put("klik_backup", 1)
            .put("created", System.currentTimeMillis())
            .put("prefs", prefs)
            .put("clips", ClipStore(context).exportKept())
        context.contentResolver.openOutputStream(uri, "wt")!!.use { it.write(root.toString(1).toByteArray()) }
    }

    /** Returns how many clips were added. */
    fun read(context: Context, uri: Uri): Int {
        val text = context.contentResolver.openInputStream(uri)!!.use { it.readBytes().toString(Charsets.UTF_8) }
        val root = JSONObject(text)
        require(root.has("klik_backup")) { "not a Klik backup" }
        val edit = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        val prefs = root.optJSONObject("prefs") ?: JSONObject()
        for (k in prefs.keys()) {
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
        return ClipStore(context).importKept(root.optJSONArray("clips") ?: org.json.JSONArray())
    }
}

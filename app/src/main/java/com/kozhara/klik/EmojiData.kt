package com.kozhara.klik

import android.content.Context
import android.graphics.Paint
import androidx.compose.runtime.mutableStateOf
import org.json.JSONArray

/** One emoji category; each item is the base emoji followed by its skin-tone/gender variants. */
class EmojiGroup(val id: String, val title: Int, val items: List<List<String>>)

/**
 * Emoji in Google's own order (googlefonts/emoji-metadata, the order Gboard uses),
 * keeping only those this phone's font can draw. Recent emoji are kept on the phone.
 */
object EmojiData {
    val ICONS = listOf(
        R.drawable.ic_mood, R.drawable.ic_emoji_people, R.drawable.ic_emoji_nature,
        R.drawable.ic_emoji_food_beverage, R.drawable.ic_emoji_transportation, R.drawable.ic_emoji_events,
        R.drawable.ic_emoji_objects, R.drawable.ic_emoji_symbols, R.drawable.ic_flag,
    )

    private val TITLES = mapOf(
        "smileys" to R.string.emoji_smileys, "people" to R.string.emoji_people,
        "nature" to R.string.emoji_nature, "food" to R.string.emoji_food,
        "travel" to R.string.emoji_travel, "activities" to R.string.emoji_activities,
        "objects" to R.string.emoji_objects, "symbols" to R.string.emoji_symbols,
        "flags" to R.string.emoji_flags,
    )

    private const val MAX_RECENT = 32
    private const val SEPARATOR = "\u0001"

    @Volatile private var cache: List<EmojiGroup>? = null
    private val recentState = mutableStateOf<List<String>?>(null)

    fun groups(context: Context): List<EmojiGroup> {
        cache?.let { return it }
        val paint = Paint()
        val arr = JSONArray(context.assets.open("emoji.json").bufferedReader().use { it.readText() })
        val result = (0 until arr.length()).map { i ->
            val g = arr.getJSONObject(i)
            val list = g.getJSONArray("emoji")
            val items = (0 until list.length()).mapNotNull { j ->
                val v = list.get(j)
                val variants = if (v is JSONArray) (0 until v.length()).map { v.getString(it) } else listOf(v.toString())
                val drawable = variants.filter { paint.hasGlyph(it) }
                drawable.takeIf { it.isNotEmpty() }
            }
            val id = g.getString("id")
            EmojiGroup(id, TITLES[id] ?: R.string.emoji_symbols, items)
        }
        cache = result
        return result
    }

    fun recent(context: Context): List<String> {
        recentState.value?.let { return it }
        val saved = prefs(context).getString("recent", "").orEmpty()
            .split(SEPARATOR).filter { it.isNotEmpty() }
        recentState.value = saved
        return saved
    }

    fun addRecent(context: Context, emoji: String) {
        val list = (listOf(emoji) + recent(context).filter { it != emoji }).take(MAX_RECENT)
        recentState.value = list
        prefs(context).edit().putString("recent", list.joinToString(SEPARATOR)).apply()
    }

    private fun prefs(context: Context) = context.getSharedPreferences("klik_emoji", Context.MODE_PRIVATE)
}

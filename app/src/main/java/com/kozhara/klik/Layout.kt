package com.kozhara.klik

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

enum class KeyType { CHAR, SHIFT, BKSP, SYM, SYM2, ABC, LANG, EMOJI, SPACE, ENTER, GAP }

/**
 * One key. [label] is the character a CHAR key types; [alt] is what a long press types.
 * [width] is relative: a normal letter key is 1.
 */
data class Key(
    val type: KeyType,
    val label: String = "",
    val alt: String? = null,
    val width: Float = 1f,
)

data class Layout(
    val id: String,
    val name: String,
    /** Label of the key that returns from symbols to this layout, e.g. "ABC" or "АБВ". */
    val abcLabel: String,
    val rows: List<List<Key>>,
)

/**
 * Layouts are plain JSON files in assets/layouts — adding a language means adding a file,
 * no code. See README → "Add a language".
 *
 * A key is either a string or an object:
 *  - "q"          → types q
 *  - "q:1"        → types q, long press types 1
 *  - "{shift}"    → special key; "{space:4}" sets its width. Specials: shift, bksp, sym, sym2,
 *                   abc, lang, emoji, space, enter, gap
 *  - {"k": ":", "alt": ";", "w": 1.5} → object form for anything the string form can't say
 */
object Layouts {
    const val SYMBOLS = "symbols"
    const val SYMBOLS2 = "symbols2"

    fun available(context: Context): List<String> =
        context.assets.list("layouts").orEmpty()
            .filter { it.endsWith(".json") }
            .map { it.removeSuffix(".json") }
            .filter { it != SYMBOLS && it != SYMBOLS2 }
            .sorted()

    fun load(context: Context, id: String): Layout {
        val text = context.assets.open("layouts/$id.json").bufferedReader().use { it.readText() }
        return parse(text)
    }

    fun parse(json: String): Layout {
        val obj = JSONObject(json)
        val rowsJson = obj.getJSONArray("rows")
        val rows = (0 until rowsJson.length()).map { r -> parseRow(rowsJson.getJSONArray(r)) }
        return Layout(
            id = obj.getString("id"),
            name = obj.optString("name", obj.getString("id")),
            abcLabel = obj.optString("abc", "ABC"),
            rows = rows,
        )
    }

    private fun parseRow(row: JSONArray): List<Key> =
        (0 until row.length()).map { i ->
            when (val v = row.get(i)) {
                is JSONObject -> Key(
                    type = KeyType.CHAR,
                    label = v.getString("k"),
                    alt = v.optString("alt", "").ifEmpty { null },
                    width = v.optDouble("w", 1.0).toFloat(),
                )
                else -> parseKey(v.toString())
            }
        }

    fun parseKey(s: String): Key {
        if (s.length > 2 && s.startsWith("{") && s.endsWith("}")) {
            val parts = s.substring(1, s.length - 1).split(":")
            val type = when (parts[0]) {
                "shift" -> KeyType.SHIFT
                "bksp" -> KeyType.BKSP
                "sym" -> KeyType.SYM
                "sym2" -> KeyType.SYM2
                "abc" -> KeyType.ABC
                "lang" -> KeyType.LANG
                "emoji" -> KeyType.EMOJI
                "space" -> KeyType.SPACE
                "enter" -> KeyType.ENTER
                "gap" -> KeyType.GAP
                else -> throw IllegalArgumentException("Unknown special key: $s")
            }
            val defaultWidth = when (type) {
                KeyType.SHIFT, KeyType.BKSP, KeyType.SYM, KeyType.SYM2,
                KeyType.ABC, KeyType.ENTER -> 1.5f
                KeyType.SPACE -> 4f
                else -> 1f
            }
            return Key(type, width = parts.getOrNull(1)?.toFloatOrNull() ?: defaultWidth)
        }
        if (s.length > 2 && s[1] == ':') {
            return Key(KeyType.CHAR, label = s.substring(0, 1), alt = s.substring(2))
        }
        return Key(KeyType.CHAR, label = s)
    }
}

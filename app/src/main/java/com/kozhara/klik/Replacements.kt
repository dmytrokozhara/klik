package com.kozhara.klik

/**
 * The user's own "heard → written" list for dictation (names, brands, terms a recogniser can't
 * know): "Клод = Claude". Whole words only, any letter case; the first letter keeps the case
 * of what was heard at the start of a sentence.
 */
object Replacements {
    private var cachedSource: String? = null
    private var cached: List<Pair<Regex, String>> = emptyList()

    fun parse(source: String): List<Pair<String, String>> = source.lines().mapNotNull { line ->
        val parts = line.split('=', '→', limit = 2).map { it.trim() }
        if (parts.size == 2 && parts[0].isNotEmpty() && parts[1].isNotEmpty()) parts[0] to parts[1] else null
    }

    fun apply(source: String, text: String): String {
        if (text.isEmpty()) return text
        if (source != cachedSource) {
            cached = parse(source).map { (from, to) ->
                Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(from) + "(?![\\p{L}\\p{N}])", RegexOption.IGNORE_CASE) to to
            }
            cachedSource = source
        }
        var out = text
        for ((re, to) in cached) out = re.replace(out) { to }
        return out
    }
}

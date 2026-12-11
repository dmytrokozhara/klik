package com.kozhara.klik

/**
 * Which of the person's languages a text is in, without another model: by alphabet first,
 * then by the keyboard language it was typed with. Good enough to pick the direction between
 * two languages; ties go to the main language.
 */
object LanguageGuess {
    fun of(text: String, main: String, other: String, keyboard: String): String {
        val letters = text.filter { it.isLetter() }
        if (letters.isEmpty()) return main
        val script = letters.groupingBy { Character.UnicodeScript.of(it.code) }.eachCount().maxBy { it.value }.key
        val candidates = listOf(main, other, keyboard).distinct().filter { scriptOf(it) == script }
        return when {
            candidates.size == 1 -> candidates.first()
            keyboard in candidates -> keyboard
            candidates.isNotEmpty() -> candidates.first()
            else -> main
        }
    }

    private fun scriptOf(code: String): Character.UnicodeScript = when (code) {
        "uk", "ru", "bg", "be", "sr", "kk" -> Character.UnicodeScript.CYRILLIC
        "el" -> Character.UnicodeScript.GREEK
        "ar", "fa" -> Character.UnicodeScript.ARABIC
        "he" -> Character.UnicodeScript.HEBREW
        "hi" -> Character.UnicodeScript.DEVANAGARI
        "ko" -> Character.UnicodeScript.HANGUL
        "ja" -> Character.UnicodeScript.HIRAGANA
        "zh" -> Character.UnicodeScript.HAN
        "th" -> Character.UnicodeScript.THAI
        "ka" -> Character.UnicodeScript.GEORGIAN
        else -> Character.UnicodeScript.LATIN
    }
}

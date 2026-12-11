package com.kozhara.klik

/**
 * Spots a one-time code in copied text: the bare code ("482913", "482 913") or a short
 * message with a code word next to a 4–8 digit number ("Your code is 482913").
 */
object OneTimeCode {
    const val LIFETIME_MS = 5 * 60 * 1000L

    private val BARE = Regex("^\\s*(\\d{3})[ -]?(\\d{3})\\s*$|^\\s*(\\d{4,8})\\s*$")
    private val NUMBER = Regex("(?<![\\d.,:/+])(\\d{4,8})(?!\\d|[.,:/-]\\d)|(?<!\\d)(\\d{3})[ -](\\d{3})(?!\\d)")
    private val WORDS = Regex(
        "code|код|otp|verif|підтвердж|подтвержд|pass|пароль|pin|kod|código|codice|tan\\b|一次|인증|验证码",
        RegexOption.IGNORE_CASE,
    )

    fun find(text: String): String? {
        BARE.find(text)?.let { m -> return m.groupValues.drop(1).joinToString("") }
        if (text.length > 400 || !WORDS.containsMatchIn(text)) return null
        val numbers = NUMBER.findAll(text).map { m -> m.groupValues.drop(1).joinToString("") }
            .filterNot { it.length == 4 && it.toInt() in 1900..2100 } // years
            .distinct().toList()
        return numbers.singleOrNull()
    }
}

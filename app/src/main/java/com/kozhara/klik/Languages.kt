package com.kozhara.klik

import java.util.Locale

/**
 * A language Klik can listen to, translate into and spell-check.
 *
 * @param code ISO 639-1, as Whisper and the prompts use it.
 * @param badge What the keyboard shows (Ukrainian is "UA", not "UK").
 * @param parakeet Parakeet v3 recognises it (fast). Otherwise Whisper is used (99 languages, slower).
 * @param dict Hunspell dictionary in the LibreOffice dictionaries repository, without .aff/.dic.
 */
data class Lang(
    val code: String,
    val native: String,
    val english: String,
    val parakeet: Boolean,
    val dict: String?,
    val badge: String = code.uppercase(),
)

object Languages {
    val all: List<Lang> = listOf(
        Lang("uk", "Українська", "Ukrainian", true, "uk_UA/uk_UA", badge = "UA"),
        Lang("en", "English", "English", true, "en/en_GB"),
        Lang("de", "Deutsch", "German", true, "de/de_DE_frami"),
        Lang("fr", "Français", "French", true, "fr_FR/dictionaries/fr"),
        Lang("es", "Español", "Spanish", true, "es/es_ES"),
        Lang("it", "Italiano", "Italian", true, "it_IT/it_IT"),
        Lang("pt", "Português", "Portuguese", true, "pt_PT/pt_PT"),
        Lang("pl", "Polski", "Polish", true, "pl_PL/pl_PL"),
        Lang("nl", "Nederlands", "Dutch", true, "nl_NL/nl_NL"),
        Lang("cs", "Čeština", "Czech", true, "cs_CZ/cs_CZ"),
        Lang("sk", "Slovenčina", "Slovak", true, "sk_SK/sk_SK"),
        Lang("sl", "Slovenščina", "Slovenian", true, "sl_SI/sl_SI"),
        Lang("hr", "Hrvatski", "Croatian", true, "hr_HR/hr_HR"),
        Lang("bg", "Български", "Bulgarian", true, "bg_BG/bg_BG"),
        Lang("ro", "Română", "Romanian", true, "ro/ro_RO"),
        Lang("hu", "Magyar", "Hungarian", true, "hu_HU/hu_HU"),
        Lang("el", "Ελληνικά", "Greek", true, "el_GR/el_GR"),
        Lang("sv", "Svenska", "Swedish", true, "sv_SE/dictionaries/sv_SE"),
        Lang("da", "Dansk", "Danish", true, "da_DK/da_DK"),
        Lang("fi", "Suomi", "Finnish", true, null),
        Lang("et", "Eesti", "Estonian", true, "et_EE/et_EE"),
        Lang("lv", "Latviešu", "Latvian", true, "lv_LV/lv_LV"),
        Lang("lt", "Lietuvių", "Lithuanian", true, "lt_LT/lt"),
        Lang("mt", "Malti", "Maltese", true, null),
        Lang("ru", "Русский", "Russian", true, "ru_RU/ru_RU"),
        Lang("be", "Беларуская", "Belarusian", false, "be_BY/be-official"),
        Lang("sr", "Српски", "Serbian", false, "sr/sr"),
        Lang("no", "Norsk", "Norwegian", false, "no/nb_NO"),
        Lang("ca", "Català", "Catalan", false, "ca/dictionaries/ca"),
        Lang("tr", "Türkçe", "Turkish", false, "tr_TR/tr_TR"),
        Lang("ar", "العربية", "Arabic", false, "ar/ar"),
        Lang("he", "עברית", "Hebrew", false, "he_IL/he_IL"),
        Lang("fa", "فارسی", "Persian", false, "fa_IR/fa-IR"),
        Lang("hi", "हिन्दी", "Hindi", false, "hi_IN/hi_IN"),
        Lang("zh", "中文", "Chinese", false, null),
        Lang("ja", "日本語", "Japanese", false, null),
        Lang("ko", "한국어", "Korean", false, "ko_KR/ko_KR"),
        Lang("vi", "Tiếng Việt", "Vietnamese", false, "vi/vi_VN"),
        Lang("id", "Bahasa Indonesia", "Indonesian", false, "id/id_ID"),
        Lang("th", "ไทย", "Thai", false, null),
        Lang("ka", "ქართული", "Georgian", false, null),
        Lang("kk", "Қазақ тілі", "Kazakh", false, null),
    )

    fun of(code: String?): Lang? = all.firstOrNull { it.code == code }

    /** The phone's own language if Klik knows it, else English. */
    fun default(): Lang = of(Locale.getDefault().language) ?: of("en")!!

    /** Klik's layout ids are language codes; "uk" layout = Ukrainian. */
    fun ofLayout(layoutId: String): Lang? = of(layoutId)
}

package com.kozhara.klik

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object SpellNative {
    init {
        System.loadLibrary("klikspell")
    }

    external fun open(aff: String, dic: String): Long
    external fun check(handle: Long, word: String): Boolean
    external fun candidates(handle: Long, word: String, rows: String): ByteArray
    external fun close(handle: Long)
}

/** A word not in any dictionary: where it is and what it probably should be (best first). */
data class Misspelling(val word: String, val start: Int, val end: Int, val candidates: List<Pair<String, Double>>)

/**
 * Offline spell checking with Hunspell, in the languages the person uses: the one they speak, the
 * keyboard's languages and English. Ukrainian (dict_uk) and English come with the app; the others
 * are downloaded once from the LibreOffice dictionaries (1–10 MB each) the first time they're needed.
 * Candidates know the language's keyboard: a neighbouring key costs less than any other slip.
 */
class Spell private constructor(private val context: Context) {

    private class Dict(
        val lang: String,
        val handles: List<Long>,
        val rows: String,
        val script: Character.UnicodeScript,
        /** How common each word is (subtitles corpus, top 50 000), to prefer "можна" over "поєна". */
        val freq: Map<String, Int>,
    )

    private val dicts = mutableMapOf<String, Dict>()
    private val lock = Mutex()

    /** Loads the dictionaries for [codes] (downloading those not on the phone); missing ones are skipped. */
    suspend fun use(codes: Collection<String>) = lock.withLock {
        withContext(Dispatchers.IO) {
            for (code in codes.distinct()) {
                if (code in dicts) continue
                val lang = Languages.of(code) ?: continue
                val files = filesFor(lang) ?: continue
                val handles = files.map { (aff, dic) -> SpellNative.open(aff.path, dic.path) }
                dicts[code] = Dict(code, handles, keyboardRows(code), scriptOf(code), frequencies(lang))
            }
        }
    }

    fun misspellings(text: String): List<Misspelling> {
        val loaded = dicts.values.toList()
        if (loaded.isEmpty()) return emptyList()
        val skip = SKIP.findAll(text).map { it.range }.toList()
        return WORD.findAll(text).mapNotNull { m ->
            val w = m.value.trim('-', '\'', '’', 'ʼ')
            if (w.length < 2 || skip.any { m.range.first in it }) return@mapNotNull null
            val script = Character.UnicodeScript.of(w.first { it.isLetter() }.code)
            // Mixed scripts and abbreviations (ЗСУ, NASA) are left alone.
            if (w.any { it.isLetter() && Character.UnicodeScript.of(it.code) != script }) return@mapNotNull null
            if (w.length <= 5 && w.all { !it.isLetter() || it.isUpperCase() }) return@mapNotNull null
            val same = loaded.filter { it.script == script }
            if (same.isEmpty()) return@mapNotNull null // no dictionary for this alphabet
            if (loaded.any { d -> d.handles.any { SpellNative.check(it, w) } }) return@mapNotNull null
            val start = m.range.first + m.value.indexOf(w)
            val cands = same.flatMap { d ->
                String(SpellNative.candidates(d.handles.first(), w, d.rows), Charsets.UTF_8).lines().mapNotNull { line ->
                    val parts = line.split('\t')
                    if (parts.size != 2) return@mapNotNull null
                    // A common word beats a rare one that is just as close: each 10× more
                    // frequent is worth a third of a slip.
                    val count = d.freq[parts[0].lowercase()] ?: 0
                    val cost = parts[1].toDoubleOrNull() ?: 9.0
                    Triple(parts[0], cost, cost - 0.33 * kotlin.math.log10(count + 1.0))
                }
            }.groupBy { it.first }
                .map { (c, l) -> l.minBy { it.third }.let { Triple(matchCase(w, c), it.second, it.third) } }
                .sortedBy { it.third }.take(6).map { it.first to it.second }
            Misspelling(w, start, start + w.length, cands)
        }.toList()
    }

    /** "Моєна" → "Можна", not "можна". */
    private fun matchCase(original: String, candidate: String): String =
        if (original.first().isUpperCase() && candidate.first().isLowerCase()) candidate.replaceFirstChar { it.uppercase() }
        else candidate

    // ---------------------------------------------------------------------------------------

    private fun filesFor(lang: Lang): List<Pair<File, File>>? {
        val dir = File(context.filesDir, "dicts/v$VERSION/${lang.code}").apply { mkdirs() }
        // English: British and American spellings are both correct.
        val bundled = when (lang.code) {
            "uk" -> listOf("uk_UA")
            "en" -> listOf("en_GB", "en_US")
            else -> null
        }
        if (bundled != null) {
            return bundled.map { base ->
                val aff = File(dir, "$base.aff")
                val dic = File(dir, "$base.dic")
                for ((f, asset) in listOf(aff to "dicts/$base.aff", dic to "dicts/$base.dic")) {
                    if (!f.exists() || f.length() == 0L) context.assets.open(asset).use { i -> f.outputStream().use { i.copyTo(it) } }
                }
                aff to dic
            }
        }
        val path = lang.dict ?: return null
        val aff = File(dir, "dict.aff")
        val dic = File(dir, "dict.dic")
        if (!aff.exists() || !dic.exists()) {
            if (!download("$BASE/$path.aff", aff) || !download("$BASE/$path.dic", dic)) return null
        }
        return listOf(aff to dic)
    }

    /** Word frequencies from the FrequencyWords lists (OpenSubtitles 2018), downloaded once. */
    private fun frequencies(lang: Lang): Map<String, Int> {
        val name = when (lang.code) { "zh" -> "zh_cn"; else -> lang.code }
        val f = File(context.filesDir, "freq/v1/${lang.code}.txt").apply { parentFile?.mkdirs() }
        if (!f.exists() && !download("$FREQ/$name/${name}_50k.txt", f)) return emptyMap()
        return runCatching {
            val map = HashMap<String, Int>(60000)
            f.forEachLine { line ->
                val sp = line.lastIndexOf(' ')
                if (sp > 0) line.substring(sp + 1).toIntOrNull()?.let { map[line.substring(0, sp)] = it }
            }
            map
        }.getOrDefault(emptyMap())
    }

    private fun download(url: String, to: File): Boolean = runCatching {
        val tmp = File(to.path + ".part")
        (URL(url).openConnection() as HttpURLConnection).run {
            connectTimeout = 15000
            readTimeout = 30000
            if (responseCode != 200) return@runCatching false
            inputStream.use { i -> tmp.outputStream().use { i.copyTo(it) } }
        }
        tmp.renameTo(to)
    }.getOrDefault(false)

    /** Letter rows of the language's keyboard, from its layout (or a related one). */
    private fun keyboardRows(code: String): String {
        val id = when {
            code in Layouts.available(context) -> code
            scriptOf(code) == Character.UnicodeScript.CYRILLIC -> "uk"
            else -> "en"
        }
        return runCatching {
            Layouts.load(context, id).rows.map { row ->
                row.filter { it.type == KeyType.CHAR && it.label.length == 1 && it.label[0].isLetter() }
                    .joinToString("") { it.label.lowercase() }
            }.filter { it.isNotEmpty() }.joinToString("\n")
        }.getOrDefault("")
    }

    private fun scriptOf(code: String): Character.UnicodeScript = when (code) {
        "uk", "ru", "bg", "be", "sr", "kk" -> Character.UnicodeScript.CYRILLIC
        "el" -> Character.UnicodeScript.GREEK
        "ar", "fa" -> Character.UnicodeScript.ARABIC
        "he" -> Character.UnicodeScript.HEBREW
        "hi" -> Character.UnicodeScript.DEVANAGARI
        "ko" -> Character.UnicodeScript.HANGUL
        else -> Character.UnicodeScript.LATIN
    }

    companion object {
        private val WORD = Regex("[\\p{L}][\\p{L}\\p{M}'’ʼ\\-]*")
        private val SKIP = Regex("\\S+@\\S+|https?://\\S+|www\\.\\S+|[@#]\\S+")
        private const val BASE = "https://raw.githubusercontent.com/LibreOffice/dictionaries/master"
        private const val FREQ = "https://raw.githubusercontent.com/hermitdave/FrequencyWords/master/content/2018"
        private const val VERSION = 2
        private val instanceLock = Mutex()
        @Volatile private var instance: Spell? = null

        /** The checker with the dictionaries for [codes] loaded. */
        suspend fun get(context: Context, codes: Collection<String> = listOf("uk", "en")): Spell {
            val s = instance ?: instanceLock.withLock { instance ?: Spell(context.applicationContext).also { instance = it } }
            s.use(codes)
            return s
        }
    }
}

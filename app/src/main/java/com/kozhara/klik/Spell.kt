package com.kozhara.klik

import android.content.Context
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

object SpellNative {
    init {
        System.loadLibrary("klikspell")
    }

    external fun init(ukAff: String, ukDic: String, gbAff: String, gbDic: String, usAff: String, usDic: String): Long
    external fun check(handle: Long, word: String, ua: Boolean): Boolean
    external fun candidates(handle: Long, word: String, ua: Boolean): ByteArray
    external fun free(handle: Long)
}

/** A word not in the dictionary: where it is and what it probably should be (best first). */
data class Misspelling(val word: String, val start: Int, val end: Int, val candidates: List<Pair<String, Double>>)

/**
 * Offline spell checking with Hunspell: Ukrainian (dict_uk, the dictionary behind LibreOffice's
 * and Firefox's Ukrainian checking) and English (British and American spellings both accepted).
 * The dictionaries ship inside the app and are unpacked on first use.
 */
class Spell private constructor(private val handle: Long) {

    fun misspellings(text: String): List<Misspelling> {
        val skip = SKIP.findAll(text).map { it.range }.toList()
        return WORD.findAll(text).mapNotNull { m ->
            val w = m.value.trim('-', '\'', '’', 'ʼ')
            if (w.length < 2 || skip.any { m.range.first in it }) return@mapNotNull null
            val cyr = w.any { it in 'Ѐ'..'ӿ' }
            val lat = w.any { it in 'a'..'z' || it in 'A'..'Z' }
            // Mixed scripts, abbreviations (ЗСУ, NASA) and digits are left alone.
            if (cyr == lat || (w.length <= 5 && w.all { !it.isLetter() || it.isUpperCase() })) return@mapNotNull null
            if (SpellNative.check(handle, w, cyr)) return@mapNotNull null
            val start = m.range.first + m.value.indexOf(w)
            val cands = String(SpellNative.candidates(handle, w, cyr), Charsets.UTF_8).lines().mapNotNull { line ->
                val parts = line.split('\t')
                if (parts.size == 2) parts[0] to (parts[1].toDoubleOrNull() ?: 9.0) else null
            }.map { (c, cost) -> matchCase(w, c) to cost }
            Misspelling(w, start, start + w.length, cands)
        }.toList()
    }

    /** "Моєна" → "Можна", not "можна". */
    private fun matchCase(original: String, candidate: String): String =
        if (original.first().isUpperCase() && candidate.first().isLowerCase()) candidate.replaceFirstChar { it.uppercase() }
        else candidate

    companion object {
        private val WORD = Regex("[\\p{L}][\\p{L}'’ʼ\\-]*")
        private val SKIP = Regex("\\S+@\\S+|https?://\\S+|www\\.\\S+|[@#]\\S+")
        private const val VERSION = 1
        private val lock = Mutex()
        @Volatile private var instance: Spell? = null

        suspend fun get(context: Context): Spell = instance ?: lock.withLock {
            instance ?: withContext(Dispatchers.IO) {
                val dir = File(context.filesDir, "dicts/v$VERSION").apply { mkdirs() }
                val names = listOf("uk_UA.aff", "uk_UA.dic", "en_GB.aff", "en_GB.dic", "en_US.aff", "en_US.dic")
                for (n in names) {
                    val f = File(dir, n)
                    if (!f.exists() || f.length() == 0L) {
                        context.assets.open("dicts/$n").use { input -> f.outputStream().use { input.copyTo(it) } }
                    }
                }
                val p = names.map { File(dir, it).path }
                Spell(SpellNative.init(p[0], p[1], p[2], p[3], p[4], p[5])).also { instance = it }
            }
        }
    }
}

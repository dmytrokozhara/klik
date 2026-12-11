package com.kozhara.klik

import com.google.android.gms.tasks.Task
import com.google.mlkit.common.model.DownloadConditions
import com.google.mlkit.nl.translate.TranslateLanguage
import com.google.mlkit.nl.translate.Translation
import com.google.mlkit.nl.translate.TranslatorOptions
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine

/**
 * Offline translation with Google ML Kit: the same models as Google Translate's offline mode,
 * ~30 MB per language, downloaded once; translating takes a fraction of a second and little memory.
 * Pairs without English go through English inside ML Kit.
 */
object FastTranslate {
    fun supports(code: String): Boolean = TranslateLanguage.fromLanguageTag(code) != null

    private fun options(from: String, to: String): TranslatorOptions? {
        val src = TranslateLanguage.fromLanguageTag(from) ?: return null
        val dst = TranslateLanguage.fromLanguageTag(to) ?: return null
        return TranslatorOptions.Builder().setSourceLanguage(src).setTargetLanguage(dst).build()
    }

    /** Downloads the two language packs if needed (in settings, when the languages are chosen). */
    suspend fun prepare(from: String, to: String) {
        val o = options(from, to) ?: return
        val t = Translation.getClient(o)
        try { t.downloadModelIfNeeded(DownloadConditions.Builder().build()).await() } finally { t.close() }
    }

    suspend fun translate(text: String, from: String, to: String): String {
        val o = options(from, to) ?: error("$from → $to isn't available offline")
        val t = Translation.getClient(o)
        try {
            t.downloadModelIfNeeded(DownloadConditions.Builder().build()).await()
            return t.translate(text).await()
        } finally {
            t.close()
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
        addOnCanceledListener { c.cancel() }
    }
}

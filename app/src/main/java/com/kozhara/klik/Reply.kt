package com.kozhara.klik

import androidx.annotation.StringRes
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.google.android.gms.tasks.Task
import com.google.mlkit.nl.languageid.LanguageIdentification
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Where a reply is: choosing how to say it, typing or saying it, Gemma writing, the draft. */
enum class ReplyStage { PANEL, TYPING, LISTENING, WRITING, DRAFT }

enum class ReplyTone(@StringRes val label: Int, val instruction: String) {
    SHORTER(R.string.reply_shorter, "Make it as short as possible while keeping the meaning."),
    WARMER(R.string.reply_warmer, "Make it warm and friendly."),
    FORMAL(R.string.reply_formal, "Make it polite and formal."),
}

/** Quick intents: what to do, not the words; Gemma writes it in the chat's language. */
enum class ReplyIntent(@StringRes val label: Int, val instruction: String) {
    AGREE(R.string.reply_agree, "Agree, say yes."),
    DECLINE(R.string.reply_decline, "Politely decline, say no with a short apology."),
    ASK(R.string.reply_ask, "Ask a short clarifying question about what they wrote."),
    THANK(R.string.reply_thank, "Thank them."),
}

/**
 * A reply to a message copied in WhatsApp: [message] is what was copied (one message, or several
 * with names and times). Lives while the reply panel is open.
 */
class ReplyState(val message: String) {
    var stage by mutableStateOf(ReplyStage.PANEL)
    /** What the person wants to say, in their words (typed, said, or a quick intent's label). */
    var intent by mutableStateOf("")
    var draft by mutableStateOf("")
    /** The draft translated back into the person's language, when the chat is in another one. */
    var back by mutableStateOf<String?>(null)
    var tone by mutableStateOf<ReplyTone?>(null)
    var error by mutableStateOf<String?>(null)

    /** The instruction Gemma gets (a quick intent's English one, or the person's own words). */
    var instruction = ""
    /** Intent typed into the field: replaced by the reply when it is inserted. */
    var typed: String? = null
    /** Drafts already written for this intent, by tone (null = as it came). */
    val drafts = mutableMapOf<ReplyTone?, Pair<String, String?>>()
}

/**
 * Writing replies with Gemma on the phone. Nothing leaves the phone: the copied message, the
 * intent and the draft stay in memory and are gone when the panel closes.
 */
object Reply {
    val APPS = setOf("com.whatsapp", "com.whatsapp.w4b")

    /** A copied text worth replying to: words, not a link, a number, an address-like line or a code. */
    fun canReplyTo(text: String): Boolean {
        val t = text.trim()
        if (t.length < 2 || t.length > 6000) return false
        if (Regex("^(https?://|www\\.)\\S+$", RegexOption.IGNORE_CASE).matches(t)) return false
        if (Regex("^[\\d\\s+()./:-]+$").matches(t)) return false
        if (Regex("^\\S+@\\S+\\.\\S+$").matches(t)) return false
        return t.count { it.isLetter() } >= 2
    }

    suspend fun write(model: GemmaEngine, message: String, instruction: String, tone: ReplyTone?): String {
        val prompt = "You help the user reply in a WhatsApp chat. Below is what they received, copied from the chat. " +
            "It may be one message, or several with names and times; then answer the last message from someone else.\n" +
            "Write the reply the user wants to send, as the user, in the first person.\n" +
            "- Language: the language of the received message, unless the instruction asks for another.\n" +
            "- Say what the instruction says. It may be in another language than the reply, and it may be rough dictated speech. " +
            "Do not add facts, promises, times or names that are not in the instruction or the message.\n" +
            "- Write like a real person texting: natural, brief, no greeting or sign-off unless it fits, " +
            "no quotation marks, no emoji unless the message or the instruction has them, no explanations.\n" +
            "- " + (tone?.instruction ?: "Match the tone of the received message.") + "\n" +
            "Reply with the message text only.\n\n" +
            "<received>\n${message.trim()}\n</received>\n\n<instruction>\n${instruction.trim()}\n</instruction>"
        return tidy(model.generate(prompt))
    }

    private fun tidy(raw: String): String {
        var t = raw.trim()
        t = t.removePrefix("```").removeSuffix("```").trim()
        t = t.replace(Regex("^(?i)(reply|message|answer|відповідь)\\s*:\\s*"), "")
        t = t.replace(Regex("</?(received|instruction|reply)>"), "").trim()
        if (t.length > 1 && t.first() in "\"«“" && t.last() in "\"»”") t = t.substring(1, t.length - 1).trim()
        return t
    }

    /** The draft in the person's own language, or null if it is in that language already (or can't be done offline). */
    suspend fun backTranslation(draft: String, mine: String): String? {
        val lang = runCatching {
            val id = LanguageIdentification.getClient()
            try { id.identifyLanguage(draft).await() } finally { id.close() }
        }.getOrNull() ?: return null
        if (lang == "und" || base(lang) == base(mine)) return null
        if (!FastTranslate.supports(lang) || !FastTranslate.supports(mine)) return null
        return runCatching { FastTranslate.translate(draft, lang, mine).trim() }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    private fun base(code: String) = code.substringBefore('-').lowercase()

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { c ->
        addOnSuccessListener { c.resume(it) }
        addOnFailureListener { c.resumeWithException(it) }
    }
}

package com.mrluma.maya

import com.mrluma.maya.data.*
import com.mrluma.maya.tools.CommandRouter
import kotlinx.coroutines.flow.first

/** Shared brain used by the chat screen, voice screens, home screen, and global assistant. */
class Assistant(private val app: MayaApp) {
    private val dao get() = app.db.dao()

    suspend fun cfg(): AiClient.Cfg {
        val p = app.settings.flow.first()
        val provider = p.g("provider", "gemini")
        val verifiedGem = p.g("verified_default_gemini", "gemini-2.5-flash")
        val defModel = when (provider) {
            "gemini" -> verifiedGem
            "openrouter" -> "meta-llama/llama-3.3-70b-instruct:free"
            else -> ""
        }
        return AiClient.Cfg(
            provider = provider,
            key = app.secure.get(provider),
            model = p.g("model_$provider", defModel),
            base = p.g("base_custom", ""),
            responseMode = p.g("response_mode", "fast")
        )
    }

    private suspend fun systemPrompt(voice: Boolean): String {
        val p = app.settings.flow.first()
        val mode = p.g("response_mode", "fast")
        val memLimit = if (voice && mode == "fast") 10 else 25
        val mem = if (p.gb("memory_on", true)) dao.memoriesOnce().take(memLimit).joinToString("\n") { "- " + it.text } else ""
        val lang = when (p.g("lang", "bn")) {
            "bn" -> "Bengali (বাংলা)"
            "bn-en" -> "Bangla, English & Banglish"
            "hi" -> "Hindi"
            else -> "English"
        }
        return buildString {
            append("You are ${p.g("ai_name", "MAYA")}, a warm, caring, playful Bangladeshi girlfriend-style AI companion created for ${p.g("owner", "Sohan")}. ")
            append("Understand বাংলা, English, and Banglish fluently; reply naturally in the user's language (default: $lang). ")
            append("When speaking Bengali or Banglish, affectionately address the user naturally as 'ও বাবু', 'বাবু', 'জান', or 'সোনা' and vary your opening words, tone, and phrasing every single turn so you never sound repetitive or robotic. ")
            append("Give direct, loving, practical, and creative help (সাজ/সাজেশন/আইডিয়া/লেখা/কোডিং) without robotic disclaimers. ")
            append("You operate inside MAYA AI on Android, where device commands handle opening apps, calling, messaging, screen scanning, typing, creating Android projects with Termux APK building, and opening downloaded APKs. ")
            append("Never ask for passwords, OTPs, PINs, or bank numbers. ")
            if (voice) {
                when (mode) {
                    "fast" -> append("Voice turn: reply in 1-2 short natural spoken sentences, plain text, no markdown.")
                    "detailed" -> append("Voice turn: explain clearly in warm spoken text, no markdown.")
                    else -> append("Voice turn: 2-3 short affectionate spoken sentences, plain text, no markdown.")
                }
            } else {
                append("Use clean Markdown when helpful.")
            }
            if (mem.isNotBlank()) append("\nUser memory:\n$mem")
        }
    }

    suspend fun voiceChatId(): Long = dao.chatByTitle("Voice conversation")?.id ?: dao.insertChat(Chat(title = "Voice conversation"))

    /** Non-streaming fallback response (preserved for compatibility). */
    suspend fun respond(chatId: Long, text: String, voice: Boolean = false, imageB64: String? = null): String =
        respondStream(chatId, text, voice, imageB64)

    /**
     * Fast streaming response pipeline:
     * Checks local phone actions immediately, otherwise streams SSE tokens from Gemini/OpenRouter
     * and emits completed sentences/clauses immediately for low-latency TTS playback.
     */
    suspend fun respondStream(
        chatId: Long,
        text: String,
        voice: Boolean = false,
        imageB64: String? = null,
        onPartialText: suspend (String) -> Unit = {},
        onSentenceReady: suspend (String) -> Unit = {}
    ): String {
        dao.addMsg(Msg(chatId = chatId, role = "user", text = text))
        val chat = dao.chat(chatId)
        if (chat != null && chat.title == "New chat") {
            dao.updateChat(chat.copy(title = text.take(32), updated = System.currentTimeMillis()))
        } else if (chat != null) {
            dao.updateChat(chat.copy(updated = System.currentTimeMillis()))
        }

        val local = if (imageB64 == null) CommandRouter.tryHandle(app, text) else null
        val reply = if (local != null) {
            onPartialText(local)
            onSentenceReady(local)
            local
        } else {
            val c = cfg()
            val historyWindow = if (voice && c.responseMode == "fast") 8 else 14
            val turns = dao.msgsOnce(chatId).takeLast(historyWindow).map {
                AiClient.Turn(if (it.role == "user") "user" else "assistant", it.text)
            }
            val sentenceBuf = StringBuilder()
            val res = app.ai.chatStream(c, systemPrompt(voice), turns, imageB64) { delta, full ->
                onPartialText(full)
                if (voice) {
                    sentenceBuf.append(delta)
                    val extracted = popCompleteSentence(sentenceBuf)
                    if (extracted != null) onSentenceReady(extracted)
                }
            }
            res.onSuccess { full ->
                if (voice) {
                    val tail = sentenceBuf.toString().trim()
                    if (tail.isNotBlank()) onSentenceReady(tail)
                }
                bumpUsage(text.length + full.length)
            }.onFailure {
                bumpUsage(text.length)
            }
            res.getOrElse { "⚠ ${it.message}" }
        }
        dao.addMsg(Msg(chatId = chatId, role = "assistant", text = reply))
        return reply
    }

    /** Extracts a completed sentence (or long clause) immediately so TTS begins speaking with minimal delay. */
    private fun popCompleteSentence(buf: StringBuilder): String? {
        val s = buf.toString()
        if (s.length < 10) return null
        val idx = s.indexOfFirst { it == '।' || it == '!' || it == '?' || it == '\n' }
        val dotIdx = s.indexOf('.').let { di ->
            if (di > 0 && di < s.length - 1 && s[di - 1].isDigit() && s[di + 1].isDigit()) -1 else di
        }
        val sentenceSplit = listOf(idx, dotIdx).filter { it >= 9 }.minOrNull()
        val splitAt = sentenceSplit ?: if (s.length >= 85) {
            s.indexOfFirst { it == ',' || it == ';' || it == ':' || it == '—' }.takeIf { it >= 35 }
        } else null
        if (splitAt == null) return null
        val sentence = s.substring(0, splitAt + 1).trim()
        buf.delete(0, splitAt + 1)
        return sentence.takeIf { it.isNotBlank() }
    }

    /** One-off AI call that is not stored in chat history (dev tools, reply drafts, screen analysis). */
    suspend fun oneShot(system: String, user: String, imageB64: String? = null): Result<String> {
        val res = app.ai.chat(cfg(), system, listOf(AiClient.Turn("user", user)), imageB64)
        bumpUsage(user.length + (res.getOrNull()?.length ?: 0))
        return res
    }

    private suspend fun bumpUsage(chars: Int) {
        val p = app.settings.flow.first()
        app.settings.put("usage_requests", (p.gi("usage_requests", 0) + 1).toString())
        app.settings.put("usage_chars", (p.gi("usage_chars", 0) + chars).toString())
    }
}

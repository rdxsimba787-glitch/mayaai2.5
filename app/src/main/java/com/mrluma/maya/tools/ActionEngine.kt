package com.mrluma.maya.tools

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.app.DownloadManager
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Environment
import android.provider.ContactsContract
import android.provider.MediaStore
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.mrluma.maya.MayaApp
import com.mrluma.maya.data.Memory
import com.mrluma.maya.data.Project
import com.mrluma.maya.data.Reminder
import com.mrluma.maya.data.WeatherClient
import com.mrluma.maya.service.AccessibilityHelper
import com.mrluma.maya.service.MayaAccessibilityService
import com.mrluma.maya.service.ScreenCapturePermissionActivity
import com.mrluma.maya.ui.launchApkInstall
import com.mrluma.maya.ui.toJpegB64
import java.io.File
import java.util.Locale
import kotlin.random.Random

sealed class PendingAction {
    abstract val summary: String
    data class Call(val name: String, val phone: String) : PendingAction() {
        override val summary: String get() = "Call $name ($phone)"
    }
    data class Message(val name: String, val phone: String?, val pkg: String, val appLabel: String, val text: String) : PendingAction() {
        override val summary: String get() = "Prepare $appLabel message to $name: \"$text\""
    }
    data class ClickButton(val label: String) : PendingAction() {
        override val summary: String get() = "Tap screen button \"$label\""
    }
}

data class ContactMatch(val name: String, val phone: String, val preferredApp: String = "com.whatsapp")

data class MessageCommand(
    val who: String,
    val text: String?,
    val pkg: String,
    val appLabel: String
)

/**
 * Smart Action Execution Engine:
 * Voice/Text Input -> Intent Detection -> Permission Check -> Varied Girlfriend ("ও বাবু / জান / সোনা") Reply -> Post-Speech Launch / Execution.
 */
object ActionEngine {

    private val lastReplyIndices = mutableMapOf<String, Int>()

    /** Picks a natural reply variant, guaranteeing two consecutive calls with the same key never repeat verbatim. */
    internal fun pickReply(key: String, options: List<String>): String {
        if (options.isEmpty()) return ""
        if (options.size == 1) return options[0]
        synchronized(lastReplyIndices) {
            val prev = lastReplyIndices[key] ?: -1
            val candidates = options.indices.filter { it != prev }
            val chosen = candidates[Random.nextInt(candidates.size)]
            lastReplyIndices[key] = chosen
            return options[chosen]
        }
    }

    private fun openAppReply(label: String): String = pickReply(
        "open_app",
        listOf(
            "ও বাবু, আমি এখনি $label ওপেন করে দিচ্ছি।",
            "আচ্ছা জান, এক্ষুনি $label খুলে দিচ্ছি তোমার জন্য।",
            "ঠিক আছে বাবু, এই নাও $label চালু করে দিচ্ছি।",
            "জি সোনা, আমি এখনি $label ওপেন করছি।",
            "এক সেকেন্ড বাবু, $label খুলে দিচ্ছি।",
            "হুম বাবু, তোমার জন্য এখনি $label খুলে দিলাম।"
        )
    )

    private val APP_ALIASES = mapOf(
        "ইউটিউব" to "youtube",
        "ইউটিউবে" to "youtube",
        "ইউটিউব মিউজিক" to "youtube music",
        "হোয়াটসঅ্যাপ" to "whatsapp",
        "হোয়াটসঅ্যাপ" to "whatsapp",
        "ওয়াটসঅ্যাপ" to "whatsapp",
        "ওয়াটসঅ্যাপ" to "whatsapp",
        "হোয়াটসঅ্যাপ বিজনেস" to "whatsapp business",
        "ফেসবুক" to "facebook",
        "ফেজবুক" to "facebook",
        "মেসেঞ্জার" to "messenger",
        "ম্যাসেঞ্জার" to "messenger",
        "টেলিগ্রাম" to "telegram",
        "ইনস্টাগ্রাম" to "instagram",
        "ইন্সটাগ্রাম" to "instagram",
        "টিকটক" to "tiktok",
        "ক্রোম" to "chrome",
        "ব্রাউজার" to "chrome",
        "ক্যামেরা" to "camera",
        "সেটিংস" to "settings",
        "সেটিং" to "settings",
        "ম্যাপস" to "maps",
        "ম্যাপ" to "maps",
        "গুগল ম্যাপ" to "maps",
        "জিমেইল" to "gmail",
        "প্লে স্টোর" to "play store",
        "প্লেস্টোর" to "play store",
        "ক্যালকুলেটর" to "calculator",
        "গ্যালারি" to "gallery",
        "গ্যালারী" to "gallery",
        "ফোন" to "phone",
        "ডায়ালার" to "phone",
        "ডায়ালার" to "phone",
        "মেসেজ" to "messages",
        "এসএমএস" to "messages",
        "স্পটিফাই" to "spotify",
        "নেটফ্লিক্স" to "netflix",
        "টার্মাক্স" to "termux"
    )

    private val LEADING_FILLER_REGEX = Regex(
        "^(?:(?:ও\\s+|এই\\s+|হেই\\s+|hey\\s+|ok\\s+)?(?:মায়া|মায়া|maya)[,!?\\s]+)?(?:(?:আমাকে|আমার\\s+জন্য|আমার|একটু|দয়া\\s+করে|দয়া\\s+করে|প্লিজ|please)[,\\s]+)*",
        RegexOption.IGNORE_CASE
    )

    private val CREATIVE_WRITING_KEYWORDS = listOf(
        "কবিতা", "গল্প", "রচনা", "দরখাস্ত", "অ্যাপ্লিকেশন", "চিঠি", "ইমেইল", "মেইল",
        "সাজ", "সাজেশন", "আইডিয়া", "আইডিয়া", "ক্যাপশন", "স্ট্যাটাস", "বায়ো", "বায়ো",
        "উত্তর", "রিপ্লাই", "জবাব", "ড্রাফট", "poem", "story", "essay", "letter",
        "email", "caption", "status", "suggestion", "advice", "reply", "bio"
    )

    internal fun stripFillers(raw: String): String {
        var s = raw.trim().trimEnd('.', '।', '!', '?').trim()
        var prev: String
        do {
            prev = s
            s = LEADING_FILLER_REGEX.replaceFirst(s, "").trim()
        } while (s != prev && s.isNotBlank())
        return s
    }

    internal fun isBuildAppIntent(raw: String): Boolean {
        val low = raw.lowercase().trim()
        val mentionsApp = low.contains("অ্যাপ") || low.contains("app") || low.contains("এপ") || low.contains("application")
        val wantsBuild = low.contains("বানিয়ে") || low.contains("বানায়ে") || low.contains("বানিয়ে") ||
            low.contains("বানাও") || low.contains("বানাব") || low.contains("বানাতে") ||
            low.contains("তৈরি") || low.contains("তৈরী") ||
            low.contains("build") || low.contains("create") || low.contains("make") || low.contains("develop")
        val isOpenApk = low.contains("apk") || low.contains("এপিকে")
        return mentionsApp && wantsBuild && !isOpenApk
    }

    internal fun extractInlineAppDescription(raw: String): String? {
        val low = raw.lowercase().trim()
        val genericPhrases = setOf(
            "একটি অ্যাপ বানিয়ে দাও", "একটি অ্যাপ বানিয়ে দাও", "আমাকে একটি অ্যাপ বানিয়ে দাও",
            "আমাকে একটি অ্যাপ বানিয়ে দাও", "আমাকে একটা অ্যাপ বানিয়ে দাও", "আমাকে একটা অ্যাপ বানিয়ে দাও",
            "একটা অ্যাপ বানাও", "অ্যাপ বানিয়ে দাও", "অ্যাপ বানিয়ে দাও", "অ্যাপ তৈরি করে দাও",
            "একটি অ্যাপ তৈরি করো", "একটা অ্যাপ তৈরি করো", "অ্যাপ তৈরি করো", "অ্যাপ বানাতে চাই",
            "make me an app", "build me an app", "create an app", "build an android app", "make an android app"
        )
        val stripped = stripFillers(raw).trimEnd('.', '।', '!', '?').trim()
        if (low in genericPhrases || stripped.lowercase() in genericPhrases) return null
        val words = stripped.split(Regex("\\s+")).filter { it.isNotBlank() }
        // Only treat as inline specification if user gave concrete details beyond generic request words
        val genericTokens = setOf(
            "একটি", "একটা", "অ্যাপ", "এপ", "বানিয়ে", "বানিয়ে", "বানাও", "তৈরি", "করে",
            "দাও", "দেও", "দিন", "করো", "জন্য", "আমাকে", "আমার", "make", "build", "create", "me", "an", "app", "android"
        )
        val meaningful = words.filter { it.lowercase() !in genericTokens }
        return if (meaningful.size >= 3) raw.trim() else null
    }

    internal fun isOpenBuiltApkIntent(raw: String): Boolean {
        val low = raw.lowercase().trim()
        val mentionsApk = low.contains("apk") || low.contains("এপিকে") || low.contains("এপি কে")
        val wantsOpenOrInstall = low.contains("খুলে") || low.contains("খোলো") || low.contains("খোল") ||
            low.contains("ওপেন") || low.contains("open") || low.contains("ইনস্টল") || low.contains("install") ||
            low.contains("ডাউনলোড") || low.contains("download") || low.contains("চালাও")
        if (mentionsApk && wantsOpenOrInstall) return true
        return (low.contains("ডাউনলোড বাটন") || low.contains("download button")) &&
            (low.contains("অ্যাপ") || low.contains("app") || mentionsApk)
    }

    internal fun isScreenScanIntent(raw: String): Boolean {
        val low = raw.lowercase().trim()
        if (listOf(
                "what is on my screen", "what's on my screen", "explain this page",
                "explain this screen", "read this text", "explain this error",
                "scan my screen", "scan screen", "read my screen", "check my screen",
                "screen scan", "scan দেখো", "scan দেখ", "scan দেখাও", "scan করো",
                "স্ক্যান দেখো", "স্ক্যান দেখাও", "স্ক্যান করো", "স্ক্যান কর",
                "স্ক্রিন দেখো", "স্ক্রিন দেখাও", "স্ক্রিন স্ক্যান", "স্ক্রিন পড়ো", "স্ক্রিন পড়ো",
                "স্কিন দেখো", "স্কিন দেখাও", "স্কিন স্ক্যান", "স্ক্রিনে কি", "স্ক্রিনে কী",
                "স্কিনে কি", "স্কিনে কী", "স্ক্রিন চেক"
            ).any { low.contains(it) }
        ) return true

        val mentionsScreen = low.contains("স্ক্রিন") || low.contains("স্কিন") || low.contains("screen") || low.contains("scan") || low.contains("স্ক্যান")
        val wantsInspect = low.contains("দেখ") || low.contains("বলো") || low.contains("পড়") || low.contains("পড়") ||
            low.contains("চেক") || low.contains("scan") || low.contains("explain") || low.contains("read")
        return mentionsScreen && wantsInspect && !low.contains("লিখে") && !low.contains("লেখে") && !low.contains("টাইপ")
    }

    internal fun extractWriteOnScreenText(raw: String): String? {
        val cleaned = stripFillers(raw)
        val low = cleaned.lowercase()
        if (CREATIVE_WRITING_KEYWORDS.any { low.contains(it) }) return null

        val match = Regex(
            "^(?:(?:স্ক্রিনে|স্কিনে|বক্সে|টেক্সট\\s*বক্সে|এখানে|ইনপুটে|ওখানে)\\s+)?(?:লিখে\\s*(?:দাও|দেও|দিন)|লেখে\\s*(?:দাও|দেও|দিন)|লিখ\\s*(?:দাও|দেও)|টাইপ\\s*(?:করে\\s*(?:দাও|দেও)|করো|কর)|write\\s+on\\s+screen|type\\s+(?:on\\s+screen)?|input)\\s*(?:যে|:)?\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(cleaned)
            ?: Regex(
                "^(?:স্ক্রিনে|বক্সে|এখানে)\\s+(.+?)\\s+(?:লিখে\\s*(?:দাও|দেও)|লেখে\\s*(?:দাও|দেও)|টাইপ\\s*করো)$",
                RegexOption.IGNORE_CASE
            ).find(cleaned)

        val candidate = match?.groupValues?.getOrNull(1)?.trim()?.trim('"', '“', '”', '\'') ?: return null
        if (candidate.isBlank()) return null
        if (Regex("^.+?(?:-?কে|\\s+ke)\\s+", RegexOption.IGNORE_CASE).containsMatchIn(cleaned) &&
            !low.startsWith("স্ক্রিনে") && !low.startsWith("বক্সে") && !low.startsWith("এখানে")
        ) {
            return null
        }
        return candidate
    }

    internal fun extractCallQuery(raw: String): String? {
        val cleaned = stripFillers(raw)
        Regex("^(?:call|phone|dial)\\s+(.+)$", RegexOption.IGNORE_CASE).find(cleaned)?.let { m ->
            val q = m.groupValues[1]
                .replace(Regex("(?:\\s+(?:please|plz|কে|ke|দাও|দেও|করো|কর))$", RegexOption.IGNORE_CASE), "")
                .trim()
            if (q.isNotBlank() && !q.lowercase().startsWith("dao") && !q.lowercase().startsWith("koro")) {
                return q
            }
        }
        Regex(
            "^(.+?)(?:-?\\s*কে|\\s+ke)\\s+(?:একটা\\s+)?(?:কল|ফোন|call|phone)\\s*(?:করে\\s*(?:দাও|দেও|দিন)|দিয়ে\\s*(?:দাও|দেও)|দিয়ে\\s*(?:দাও|দেও)|করো|কর|দাও|দেও|দিন|koro|dao|deo)?$",
            RegexOption.IGNORE_CASE
        ).find(cleaned)?.let { m ->
            val q = m.groupValues[1].trim()
            if (q.isNotBlank()) return q
        }
        Regex(
            "^(?:কল|ফোন|call|phone)\\s*(?:দাও|দেও|করো|কর|dao|deo|koro)\\s+(.+?)(?:-?\\s*কে|\\s+ke)?$",
            RegexOption.IGNORE_CASE
        ).find(cleaned)?.let { m ->
            val q = m.groupValues[1].trim()
            if (q.isNotBlank()) return q
        }
        return null
    }

    internal fun extractMessageCommand(raw: String): MessageCommand? {
        val cleaned = stripFillers(raw)

        Regex(
            "^(?:send\\s+)?(?:a\\s+)?(whatsapp|wa|messenger|telegram|tg|sms)\\s+(?:message\\s+)?to\\s+(.+?)\\s+(?:saying|that|:)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(cleaned)?.let { m ->
            val (pkg, label) = resolvePlatform(m.groupValues[1])
            return MessageCommand(m.groupValues[2].trim(), m.groupValues[3].trim(), pkg, label)
        }
        Regex(
            "^(?:send\\s+)?(?:a\\s+)?message\\s+(?:to\\s+)?(.+?)\\s+(?:on\\s+(whatsapp|wa|messenger|telegram|tg|sms)\\s+)?(?:saying|that|:)\\s+(.+)$",
            RegexOption.IGNORE_CASE
        ).find(cleaned)?.let { m ->
            val (pkg, label) = resolvePlatform(m.groupValues[2].ifBlank { "whatsapp" })
            return MessageCommand(m.groupValues[1].trim(), m.groupValues[3].trim(), pkg, label)
        }

        Regex(
            "^(.+?)(?:-?\\s*কে|\\s+ke)\\s+(?:(হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপ|হোয়াটসঅ্যাপ|whatsapp|wa|মেসেঞ্জারে|মেসেঞ্জার|messenger|টেলিগ্রামে|টেলিগ্রাম|telegram|এসএমএসে|এসএমএস|sms)\\s*(?:এ|তে|e|te)?\\s*)?(?:একটা\\s+)?(?:মেসেজ|ম্যাসেজ|message|msg|এসএমএস|sms)\\s*(?:করে\\s*(?:দাও|দেও|দিন)|দিয়ে\\s*(?:দাও|দেও)|দিয়ে\\s*(?:দাও|দেও)|পাঠিয়ে\\s*(?:দাও|দেও)|পাঠিয়ে\\s*(?:দাও|দেও)|লিখে\\s*(?:দাও|দেও)|লেখে\\s*(?:দাও|দেও)|দাও|দেও|করো|কর|লেখো|লিখ|পাঠাও|পাঠা|dao|deo|koro|pathao)?(?:\\s+(?:যে|:))?(?:\\s+(.+))?$",
            RegexOption.IGNORE_CASE
        ).find(cleaned)?.let { m ->
            val who = m.groupValues[1].trim()
            val platRaw = m.groupValues[2]
            val body = m.groupValues[3].trim().takeIf { it.isNotBlank() }
            if (who.isNotBlank()) {
                val (pkg, label) = resolvePlatform(platRaw.ifBlank { "whatsapp" })
                return MessageCommand(who, body, pkg, label)
            }
        }

        Regex(
            "^(.+?)(?:-?\\s*কে|\\s+ke)\\s+(হোয়াটসঅ্যাপে|হোয়াটসঅ্যাপে|মেসেঞ্জারে|টেলিগ্রামে|এসএমএস|sms)\\s+(?:দাও|দেও|লিখে\\s*(?:দাও|দেও)|লেখে\\s*(?:দাও|দেও)|পাঠাও|পাঠিয়ে\\s*(?:দাও|দেও)|পাঠিয়ে\\s*(?:দাও|দেও)|করো)(?:\\s+(.+))?$",
            RegexOption.IGNORE_CASE
        ).find(cleaned)?.let { m ->
            val who = m.groupValues[1].trim()
            val (pkg, label) = resolvePlatform(m.groupValues[2])
            val body = m.groupValues[3].trim().takeIf { it.isNotBlank() }
            if (who.isNotBlank()) return MessageCommand(who, body, pkg, label)
        }

        Regex(
            "^(?:মেসেজ|ম্যাসেজ|message)\\s*(?:দাও|দেও|পাঠাও|করো|dao|koro)\\s+(.+?)(?:-?\\s*কে|\\s+ke)(?:\\s+(.+))?$",
            RegexOption.IGNORE_CASE
        ).find(cleaned)?.let { m ->
            val who = m.groupValues[1].trim()
            val body = m.groupValues[2].trim().takeIf { it.isNotBlank() }
            if (who.isNotBlank()) return MessageCommand(who, body, "com.whatsapp", "WhatsApp")
        }

        return null
    }

    internal fun extractOpenAppQuery(raw: String): String? {
        val cleaned = stripFillers(raw)
        val low = cleaned.lowercase()
        if (low.contains("কল") || low.contains("ফোন দি") || low.contains("মেসেজ") ||
            low.contains("লিখে") || low.contains("লেখে") || isOpenBuiltApkIntent(raw) || isBuildAppIntent(raw)
        ) {
            return null
        }

        val candidate = Regex("^(?:open|launch|start)\\s+(.+)$", RegexOption.IGNORE_CASE)
            .find(cleaned)?.groupValues?.get(1)
            ?: Regex(
                "^(.+?)\\s+(?:অ্যাপ(?:টি|টা)?\\s+)?(?:(?:ওপেন|open)\\s*(?:করে\\s*(?:দাও|দেও|দিন)|করে|করো|কর|koro|kore\\s*(?:dao|deo)|koren)|(?:খুলে|খোলে|খোল|খোলো)\\s*(?:দাও|দেও|দিন)?|(?:চালু)\\s*(?:করে\\s*(?:দাও|দেও|দিন)|করো|কর)|(?:এ|তে)\\s+যাও|khule\\s*(?:dao|deo)|kholo|chalu\\s*koro)$",
                RegexOption.IGNORE_CASE
            ).find(cleaned)?.groupValues?.get(1)
            ?: Regex("^(?:খোলো|খুলে\\s*(?:দাও|দেও)|ওপেন\\s*(?:করো|করে\\s*(?:দাও|দেও))|চালু\\s*করো)\\s+(.+)$", RegexOption.IGNORE_CASE)
                .find(cleaned)?.groupValues?.get(1)
            ?: return null

        val normalized = stripFillers(candidate)
            .replace(Regex("(?:\\s+(?:অ্যাপটি|অ্যাপটা|অ্যাপ|app|একটু|প্লিজ|please))$", RegexOption.IGNORE_CASE), "")
            .trim()
        return normalized.takeIf { it.isNotBlank() }
    }

    internal fun isYes(low: String): Boolean {
        val c = low.trim().trimEnd('.', '।', '!', '?').replace(Regex("\\s+"), " ")
        val exact = listOf(
            "yes", "confirm", "ok", "okay", "do it", "send", "call", "yeah", "yep",
            "হ্যাঁ", "হ্যা", "হু", "জি", "জ্বি", "আচ্ছা", "ঠিক আছে", "করো", "করে দাও",
            "করে দেও", "দাও", "দিয়ে দাও", "দিয়ে দাও", "পাঠাও", "পাঠিয়ে দাও", "পাঠিয়ে দাও",
            "কল দাও", "কল করো", "হ্যাঁ করে দাও", "হ্যাঁ দাও", "হ্যাঁ দিয়ে দাও", "হ্যাঁ দিয়ে দাও",
            "হ্যাঁ পাঠাও", "হ্যাঁ পাঠিয়ে দাও", "হ্যাঁ কল দাও", "জি দাও", "জি করে দাও", "ওকে দাও"
        )
        if (c in exact) return true
        return c.startsWith("হ্যাঁ ") || c.startsWith("হ্যা ") || c.startsWith("জি ") || c.startsWith("yes ") || c.startsWith("ok ")
    }

    internal fun isNo(low: String): Boolean {
        val c = low.trim().trimEnd('.', '।', '!', '?').replace(Regex("\\s+"), " ")
        if (c in listOf("no", "cancel", "stop", "don't", "nope", "না", "বাতিল", "থাক", "করো না", "লাগবে না", "না থাক")) return true
        return c.startsWith("না ") || c.startsWith("no ") || c.startsWith("cancel")
    }

    private fun resolvePlatform(token: String): Pair<String, String> {
        val k = token.lowercase().trim()
        return when {
            k.contains("messenger") || k.contains("মেসেঞ্জার") -> "com.facebook.orca" to "Messenger"
            k.contains("telegram") || k == "tg" || k.contains("টেলিগ্রাম") -> "org.telegram.messenger" to "Telegram"
            k.contains("sms") || k.contains("এসএমএস") -> "sms" to "SMS"
            else -> "com.whatsapp" to "WhatsApp"
        }
    }

    suspend fun tryHandle(app: MayaApp, raw: String): String? {
        val t = raw.trim()
        val low = t.lowercase()

        // 0a. Check pending confirmation first
        app.pendingAction.value?.let { pending ->
            if (isYes(low)) return executePending(app, pending, deferLaunch = true)
            if (isNo(low)) {
                app.pendingAction.value = null
                return pickReply(
                    "cancel_pending",
                    listOf(
                        "ও বাবু, কাজটা বাতিল করে দিয়েছি।",
                        "ঠিক আছে জান, এই কাজটা বাদ দিলাম।",
                        "আচ্ছা সোনা, ক্যানসেল করে দিয়েছি।"
                    )
                )
            }
        }

        // 0b. Conversational App Builder follow-up (user described the app MAYA asked about)
        if (app.awaitingAppDescription.value) {
            app.awaitingAppDescription.value = false
            if (isNo(low)) {
                return pickReply(
                    "cancel_app_build",
                    listOf(
                        "আচ্ছা বাবু, অ্যাপ বানানো আপাতত বাদ দিলাম। পরে মন চাইলে আবার বলো।",
                        "ঠিক আছে জান, যখন বানাতে চাও তখন বলো আমি রেডি আছি।"
                    )
                )
            }
            return buildAppFromDescription(app, t)
        }

        // 1. Stop listening / mute command
        if (low in listOf("stop listening", "stop maya", "chup koro", "চুপ করো", "শোনা বন্ধ করো", "কথা বন্ধ করো")) {
            app.voice.stopSpeaking()
            app.voice.cancelListening()
            return pickReply(
                "stop_listening",
                listOf(
                    "ও বাবু, শোনা বন্ধ করেছি।",
                    "আচ্ছা জান, চুপ হলাম। ডাকলে আবার আসবো।",
                    "ঠিক আছে সোনা, মাইক্রোফোন বন্ধ করেছি।"
                )
            )
        }

        // 2. Conversational App Builder trigger ("আমাকে একটি অ্যাপ বানিয়ে দাও")
        if (isBuildAppIntent(t)) {
            val inlineDesc = extractInlineAppDescription(t)
            if (inlineDesc != null) {
                return buildAppFromDescription(app, inlineDesc)
            }
            app.awaitingAppDescription.value = true
            return pickReply(
                "ask_app_desc",
                listOf(
                    "ও বাবু, অবশ্যই বানিয়ে দেবো! তুমি কেমন ধরনের অ্যাপ চাও? অ্যাপটার নাম আর কী কী ফিচার থাকবে আমাকে একটু খুলে বলো।",
                    "আচ্ছা জান, তোমার জন্য এখনই সুন্দর একটা অ্যাপ তৈরি করে দেবো! শুধু বলো অ্যাপটা কী নিয়ে হবে আর কী কী বাটন বা কাজ থাকবে?",
                    "জি সোনা, আমি রেডি! বলো না কী ধরনের অ্যাপ বানাতে চাও—অ্যাপের নাম আর কাজগুলো বলে দাও।"
                )
            )
        }

        // 3. Open / Install built APK from Download/MAYA or Downloads
        if (isOpenBuiltApkIntent(t)) {
            return handleOpenBuiltApk(app)
        }

        // 4. Memory save
        Regex("^(remember that|remember|মনে রাখো|মনে রাখ)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.let {
            val note = it.groupValues[2].trim()
            app.db.dao().addMemory(Memory(text = note))
            return pickReply(
                "memory_save",
                listOf(
                    "ও বাবু, আমি মনে রেখে দিলাম: $note",
                    "আচ্ছা জান, এটা আমার মনে গেঁথে রাখলাম: $note",
                    "জি সোনা, মেমোরিতে সেভ করে রেখেছি: $note"
                )
            )
        }

        // 5. Reminders
        Regex("remind me (?:to )?(.+?) in (\\d+)\\s*(minutes?|mins?|hours?|hrs?)", RegexOption.IGNORE_CASE).find(t)?.let {
            return makeReminder(app, it.groupValues[1], it.groupValues[2].toLong(), it.groupValues[3].startsWith("h", true))
        }
        Regex("(\\d+)\\s*(মিনিট|ঘণ্টা|ঘন্টা)\\s*পর(?:ে)?\\s*(.+?)\\s*মনে করিয়ে").find(t)?.let {
            return makeReminder(app, it.groupValues[3], it.groupValues[1].toLong(), it.groupValues[2] != "মিনিট")
        }

        // 6. MAYA internal navigation
        when {
            low in listOf("open about version", "about version", "show version", "ভার্সন দেখাও") -> {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("about") }
                return openAppReply("ভার্সন পেজ")
            }
            low in listOf("open global voice settings", "global voice settings", "open voice settings") -> {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("globalvoice") }
                return openAppReply("ভয়েস সেটিংস")
            }
            low in listOf("open chats", "open chat", "চ্যাট খোলো") -> {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("chats") }
                return openAppReply("চ্যাট")
            }
            low in listOf("open camera vision", "open vision", "ক্যামেরা ভিশন খোলো") -> {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("camera") }
                return openAppReply("ক্যামেরা ভিশন")
            }
            low in listOf("open permissions", "permissions", "পারমিশন খোলো", "পারমিশন দেখাও") -> {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("permissions") }
                return openAppReply("পারমিশন পেজ")
            }
        }

        // 7. Weather query
        Regex("^(?:weather(?: in)?|what(?:'s| is) the weather(?: in)?)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.let {
            val city = it.groupValues[1].trim()
            val w = WeatherClient.fetch(app.ai, city)
            return w.fold(
                onSuccess = { info -> "ও বাবু, ${info.city}-এর আবহাওয়া এখন ${"%.0f".format(Locale.US, info.tempC)}°C, ${info.text}।" },
                onFailure = { err -> "ও বাবু, $city-এর আবহাওয়া জানা যায়নি: ${err.message}" }
            )
        }

        // 8. Screen Scan & Accessibility actions
        if (isScreenScanIntent(t)) {
            return handleScreenUnderstanding(app, t)
        }
        if (low.contains("what buttons") || low.contains("visible buttons") || low.contains("কী কী বাটন") || low.contains("কি কি বাটন")) {
            val s = MayaAccessibilityService.instance ?: run {
                app.scheduleAfterSpeech { AccessibilityHelper.openAccessibilitySettings(app) }
                return pickReply(
                    "perm_buttons",
                    listOf(
                        "ও বাবু, স্ক্রিনের বাটন দেখার পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। আমি Accessibility সেটিংস খুলে দিচ্ছি।",
                        "জান, স্ক্রিন রিড করার অ্যাক্সেসিবিলিটি পারমিশনটা অন করা নেই, একটু অন করে দাও না—আমি সেটিংস খুলে দিচ্ছি।"
                    )
                )
            }
            val b = s.visibleButtons()
            return if (b.isEmpty()) "ও বাবু, এই স্ক্রিনে কোনো দৃশ্যমান বাটন পাচ্ছি না।" else "ও বাবু, স্ক্রিনে এই বাটনগুলো আছে: " + b.take(15).joinToString(", ")
        }
        Regex("^(?:find button|find|tap|click)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val target = m.groupValues[1].trim()
            val s = MayaAccessibilityService.instance ?: run {
                app.scheduleAfterSpeech { AccessibilityHelper.openAccessibilitySettings(app) }
                return pickReply(
                    "perm_tap",
                    listOf(
                        "ও বাবু, \"$target\" ট্যাপ করার পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। আমি Accessibility সেটিংস খুলে দিচ্ছি।",
                        "সোনা, বাটনে চাপ দেওয়ার জন্য Accessibility পারমিশনটা চালু নেই—একটু অন করে দিও।"
                    )
                )
            }
            val btns = s.visibleButtons()
            val matched = btns.firstOrNull { it.contains(target, ignoreCase = true) }
                ?: return "ও বাবু, স্ক্রিনে \"$target\" নামে কোনো বাটন খুঁজে পেলাম না।"
            app.pendingAction.value = PendingAction.ClickButton(matched)
            return "ও বাবু, \"$matched\" বাটনটা পেয়েছি। ট্যাপ করতে 'হ্যাঁ' বলো অথবা Confirm বাটনে চাপ দাও।"
        }
        if (low in listOf("go home", "home screen", "go to home", "হোমে যাও", "হোম স্ক্রিনে যাও")) {
            return global(app, AccessibilityService.GLOBAL_ACTION_HOME, "ও বাবু, হোম স্ক্রিনে নিয়ে যাচ্ছি।")
        }
        if (low in listOf("go back", "back", "পেছনে যাও", "ব্যাক করো")) {
            return global(app, AccessibilityService.GLOBAL_ACTION_BACK, "ও বাবু, পেছনে ফিরে যাচ্ছি।")
        }
        if (low.startsWith("scroll down") || low.startsWith("নিচে স্ক্রল")) return scroll(app, true)
        if (low.startsWith("scroll up") || low.startsWith("উপরে স্ক্রল")) return scroll(app, false)

        // 9. Phone Call Preparation (ALWAYS requires confirmation)
        extractCallQuery(t)?.let { callWho ->
            return prepareCall(app, callWho)
        }

        // 10. Messaging Preparation (WhatsApp / SMS / Messenger / Telegram — ALWAYS requires confirmation)
        extractMessageCommand(t)?.let { cmd ->
            if (cmd.text.isNullOrBlank()) {
                return pickReply(
                    "ask_msg_body",
                    listOf(
                        "ও বাবু, ${cmd.who}-কে ${cmd.appLabel}-এ কী মেসেজ লিখবো? বলো: '${cmd.who} কে ${cmd.appLabel} এ মেসেজ দাও [তোমার কথা]'।",
                        "জান, ${cmd.who}-কে ${cmd.appLabel}-এ কী পাঠাতে চাও? কথাটা একটু বলে দাও!"
                    )
                )
            }
            return prepareMessage(app, cmd.who, cmd.text, cmd.pkg, cmd.appLabel)
        }

        // 11. Write / Type text on active screen input box via Accessibility
        extractWriteOnScreenText(t)?.let { textToType ->
            val acc = MayaAccessibilityService.instance
            if (acc == null) {
                app.scheduleAfterSpeech { AccessibilityHelper.openAccessibilitySettings(app) }
                return pickReply(
                    "perm_type",
                    listOf(
                        "ও বাবু, লিখে দেওয়ার পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। আমি Accessibility সেটিংস খুলে দিচ্ছি।",
                        "বাবু, টেক্সট বক্সে লেখার জন্য Accessibility পারমিশনটা একটু অন করে দাও না, আমি সেটিংস খুলে দিচ্ছি।"
                    )
                )
            }
            return if (acc.setTextOnFocusedNode(textToType)) {
                pickReply(
                    "typed_ok",
                    listOf(
                        "ও বাবু, লিখে দিয়েছি: \"$textToType\"।",
                        "এই নাও জান, স্ক্রিনে টাইপ করে দিলাম: \"$textToType\"।"
                    )
                )
            } else {
                "ও বাবু, স্ক্রিনে লেখার বক্স খুঁজে পাচ্ছি না। যে অ্যাপে লিখতে চাও সেই ইনপুট বক্সে ট্যাপ করে আবার বলো।"
            }
        }

        // 12. Specific Android Settings shortcuts
        when {
            low in listOf("open settings", "android settings", "সেটিংস খোলো", "সেটিংস ওপেন করো") ->
                return openIntentAfterSpeech(app, Intent(Settings.ACTION_SETTINGS), openAppReply("সেটিংস"))
            low.contains("wifi settings") || low == "open wifi" || low.contains("ওয়াইফাই সেটিংস") ->
                return openIntentAfterSpeech(app, Intent(Settings.ACTION_WIFI_SETTINGS), openAppReply("ওয়াই-ফাই সেটিংস"))
            low.contains("bluetooth settings") || low.contains("ব্লুটুথ সেটিংস") ->
                return openIntentAfterSpeech(app, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), openAppReply("ব্লুটুথ সেটিংস"))
            low.contains("accessibility settings") ->
                return openIntentAfterSpeech(app, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), openAppReply("Accessibility সেটিংস"))
        }

        // 13. Installed Application Launching (Speak FIRST with varied "ও বাবু..." phrase, open AFTER speech)
        extractOpenAppQuery(t)?.let { appNameRaw ->
            val mapped = APP_ALIASES[appNameRaw.lowercase()] ?: appNameRaw
            if (mapped.equals("settings", true)) {
                return openIntentAfterSpeech(app, Intent(Settings.ACTION_SETTINGS), openAppReply("সেটিংস"))
            }
            if (mapped.equals("camera", true)) {
                val hit = AppLauncher.findBestMatch(app, "camera")
                if (hit != null) {
                    app.scheduleAfterSpeech { AppLauncher.open(app, hit.pkg) }
                    return openAppReply("ক্যামেরা")
                }
                return openIntentAfterSpeech(app, Intent(MediaStore.ACTION_IMAGE_CAPTURE), openAppReply("ক্যামেরা"))
            }
            val target = AppLauncher.findBestMatch(app, mapped)
                ?: return pickReply(
                    "app_not_found",
                    listOf(
                        "ও বাবু, তোমার ফোনে \"$appNameRaw\" অ্যাপটি খুঁজে পেলাম না।",
                        "সোনা, ফোনে \"$appNameRaw\" নামে কোনো অ্যাপ ইনস্টল করা নেই।"
                    )
                )
            app.scheduleAfterSpeech {
                AppLauncher.open(app, target.pkg)
            }
            return openAppReply(target.label)
        }

        return null
    }

    private suspend fun buildAppFromDescription(app: MayaApp, description: String): String {
        val cleanedWords = description
            .replace(Regex("[^A-Za-z0-9\\s]"), " ")
            .trim()
            .split(Regex("\\s+"))
            .filter { it.length >= 2 }
            .take(3)
        val slugRaw = if (cleanedWords.isNotEmpty()) cleanedWords.joinToString("_") else "MayaApp_${System.currentTimeMillis() % 10000}"
        val folder = ProjectFiles.safeName(slugRaw)
        val pkgLeaf = folder.lowercase().replace(Regex("[^a-z0-9]"), "").ifBlank { "myapp" }.let {
            if (it.first().isDigit()) "app$it" else it
        }.take(18)
        val appTitle = if (cleanedWords.isNotEmpty()) {
            cleanedWords.joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }.take(24)
        } else {
            "Maya Custom App"
        }
        val spec = Templates.ApkSpec(
            appName = appTitle,
            pkg = "com.mrluma.maya.generated.$pkgLeaf",
            versionCode = 1,
            versionName = "1.0",
            kotlin = true
        )
        val files = Templates.androidProject(spec).toMutableMap()
        val mainActRel = "app/src/main/java/${spec.pkg.replace('.', '/')}/MainActivity.kt"

        // Use Gemini to craft a real interactive Android Activity matching the user's request if an AI key is set
        val cfg = app.assistant.cfg()
        if (cfg.key.isNotBlank()) {
            val aiSys = """You generate a single working Kotlin Android MainActivity.kt using ONLY built-in android.* / android.widget.* / android.view.* classes (NO Jetpack Compose, NO AndroidX AppCompat, NO external libraries).
Output ONLY valid Kotlin source code inside ```kotlin ... ``` for package ${spec.pkg}, class MainActivity : Activity().
Keep it clean, modern-looking using programmatic LinearLayout/ScrollView/TextView/EditText/Button/Card styling, and fully implement the user's app idea."""
            val aiRes = app.assistant.oneShot(
                aiSys,
                "App name: ${spec.appName}\nPackage: ${spec.pkg}\nUser request: $description"
            ).getOrNull().orEmpty()
            val extractedKt = Regex("```(?:kotlin)?\\s*([\\s\\S]*?)```", RegexOption.IGNORE_CASE)
                .find(aiRes)?.groupValues?.getOrNull(1)?.trim()
                ?: aiRes.trim()
            if (extractedKt.contains("package ${spec.pkg}") && extractedKt.contains("class MainActivity")) {
                files[mainActRel] = extractedKt
            }
        }

        val dir = ProjectFiles.write(app, folder, files)
        app.db.dao().addProject(Project(name = dir.name, kind = "Android APK (Kotlin)", path = dir.absolutePath))
        val exportedZip = ProjectFiles.exportToDownloads(app, dir)
        app.lastGeneratedAppFolder.value = dir.name

        val termuxOk = TermuxBridge.installed(app)
        val hasTermuxPerm = ContextCompat.checkSelfPermission(app, "com.termux.permission.RUN_COMMAND") == PackageManager.PERMISSION_GRANTED
        val apkName = "${dir.name}.apk"
        val buildCmd = "mkdir -p ~/projects ~/storage/downloads/MAYA && " +
            "unzip -o ~/storage/downloads/MAYA/${dir.name}.zip -d ~/projects && " +
            "cd ~/projects/${dir.name} && chmod +x gradlew build.sh && " +
            "gradle assembleDebug && cp app/build/outputs/apk/debug/app-debug.apk ~/storage/downloads/MAYA/$apkName"

        return when {
            termuxOk && hasTermuxPerm -> {
                app.scheduleAfterSpeech {
                    TermuxBridge.run(app, buildCmd)
                }
                pickReply(
                    "app_build_termux_started",
                    listOf(
                        "ও বাবু, তোমার কথামতো \"${spec.appName}\" অ্যাপের প্রজেক্ট বানিয়ে ${exportedZip ?: "Download/MAYA"}-এ রেখে দিয়েছি! এখনই Termux দিয়ে এপিকে বিল্ড শুরু করে দিচ্ছি। বিল্ড শেষ হলে বলো, আমি ডাউনলোড থেকে খুলে দেবো।",
                        "জান, \"${spec.appName}\" রেডি করে ফেলেছি! জিপ ফাইল Download/MAYA/${dir.name}.zip-এ সেভ হয়েছে আর Termux-এ APK বিল্ড চালিয়ে দিচ্ছি। হয়ে গেলে বলো খুলে দেবো।"
                    )
                )
            }
            termuxOk -> {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("termux") }
                "ও বাবু, তোমার \"${spec.appName}\" প্রজেক্ট বানিয়ে ${exportedZip ?: "Download/MAYA"}-এ সেভ করেছি। Termux-এ APK বানানোর জন্য 'Run commands in Termux' পারমিশনটা অন করতে হবে—আমি Termux Builder পেজ খুলে দিচ্ছি।"
            }
            else -> {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("termux") }
                "ও বাবু, \"${spec.appName}\" অ্যাপের পুরো কোড তৈরি করে ${exportedZip ?: "Download/MAYA/${dir.name}.zip"}-এ রেখেছি! ফোনে Termux ইনস্টল থাকলে সেখান থেকে gradle assembleDebug দিয়ে APK বানিয়ে নিতে পারবে।"
            }
        }
    }

    private fun handleOpenBuiltApk(app: MayaApp): String {
        val downloadsRoot = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS)
        val mayaDir = File(downloadsRoot, "MAYA")
        val targetFolder = app.lastGeneratedAppFolder.value.trim()

        val preferred = if (targetFolder.isNotBlank()) {
            listOf(
                File(mayaDir, "$targetFolder.apk"),
                File(downloadsRoot, "$targetFolder.apk")
            ).firstOrNull { it.exists() && it.length() > 0L }
        } else null

        val newestApk = preferred ?: sequenceOf(mayaDir, downloadsRoot)
            .filter { it.exists() && it.isDirectory }
            .flatMap { dir -> dir.listFiles()?.asSequence() ?: emptySequence() }
            .filter { it.isFile && it.extension.equals("apk", ignoreCase = true) && it.length() > 0L }
            .maxByOrNull { it.lastModified() }

        if (newestApk != null) {
            app.scheduleAfterSpeech { launchApkInstall(app, newestApk) }
            val needsUnknownInstallPerm = !app.packageManager.canRequestPackageInstalls()
            return if (needsUnknownInstallPerm) {
                "ও বাবু, ${newestApk.name} এপিকে-টা পেয়েছি! অজানা অ্যাপ ইনস্টলের পারমিশন অন করে দিয়ে Install বাটনে চাপ দাও, আমি স্ক্রিন খুলে দিচ্ছি।"
            } else {
                pickReply(
                    "open_apk_ok",
                    listOf(
                        "ও বাবু, ${newestApk.name} এপিকে-টা পেয়ে গেছি! এখনই ডাউনলোড থেকে খুলে দিচ্ছি, শুধু Install বাটনে চাপ দাও।",
                        "এই নাও জান, তোমার ${newestApk.name} এপিকে ইনস্টলার খুলে দিচ্ছি!"
                    )
                )
            }
        }

        val hasZipWaiting = targetFolder.isNotBlank() && File(mayaDir, "$targetFolder.zip").exists()
        app.scheduleAfterSpeech {
            val dlIntent = Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            val opened = runCatching { app.startActivity(dlIntent); true }.getOrDefault(false)
            if (!opened) app.navRequests.tryEmit("termux")
        }
        return if (hasZipWaiting) {
            "ও বাবু, এখনো Termux থেকে $targetFolder.apk বিল্ড শেষ হয়ে Downloads/MAYA-তে আসেনি (ZIP ফাইল রেডি আছে)। আমি ডাউনলোড ফোল্ডার খুলে দিচ্ছি।"
        } else {
            "ও বাবু, Download বা Download/MAYA ফোল্ডারে এখনো কোনো তৈরি APK খুঁজে পেলাম না। আগে Termux দিয়ে বিল্ড শেষ করো, আমি ডাউনলোডস খুলে দিচ্ছি।"
        }
    }

    suspend fun confirmPending(app: MayaApp): String {
        val pending = app.pendingAction.value ?: return "এখন কোনো কাজ কনফার্ম করার জন্য অপেক্ষা করছে না।"
        return executePending(app, pending, deferLaunch = false)
    }

    fun cancelPending(app: MayaApp): String {
        val pending = app.pendingAction.value ?: return "বাতিল করার মতো কিছু নেই।"
        app.pendingAction.value = null
        return "ও বাবু, বাতিল করে দিয়েছি: ${pending.summary}।"
    }

    private fun executePending(app: MayaApp, pending: PendingAction, deferLaunch: Boolean): String {
        app.pendingAction.value = null
        val launch: (() -> Unit) -> Unit = { block ->
            if (deferLaunch) app.scheduleAfterSpeech(block) else block()
        }
        return when (pending) {
            is PendingAction.Call -> {
                val hasCallPerm = ContextCompat.checkSelfPermission(app, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
                val uri = Uri.parse("tel:${Uri.encode(pending.phone)}")
                val intent = Intent(if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                launch { runCatching { app.startActivity(intent) } }
                if (hasCallPerm) {
                    pickReply(
                        "call_exec",
                        listOf(
                            "ও বাবু, আমি এখনি ${pending.name}-কে কল দিচ্ছি।",
                            "ঠিক আছে জান, ${pending.name}-কে কল লাগাচ্ছি।",
                            "এই নাও সোনা, ${pending.name}-কে ফোন করছি।"
                        )
                    )
                } else {
                    "ও বাবু, ${pending.name}-এর নম্বর ডায়ালারে ওপেন করে দিচ্ছি। সরাসরি কল করতে Permissions থেকে Phone Calls অন করে দিবে।"
                }
            }
            is PendingAction.Message -> {
                if (pending.pkg == "sms") {
                    val digits = pending.phone?.filter { it.isDigit() || it == '+' }.orEmpty()
                    val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits")).apply {
                        putExtra("sms_body", pending.text)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    launch { runCatching { app.startActivity(i) } }
                    return "ও বাবু, ${pending.name}-এর জন্য এসএমএস লিখে ওপেন করে দিচ্ছি, তুমি শুধু Send বাটনে চাপ দাও।"
                }
                launch { Messaging.openWithDraft(app, pending.pkg, pending.phone, pending.text) }
                pickReply(
                    "msg_exec",
                    listOf(
                        "ও বাবু, ${pending.appLabel}-এ ${pending.name}-এর মেসেজ রেডি করে ওপেন করে দিচ্ছি। তুমি শুধু Send বাটনে চাপ দাও।",
                        "এই নাও জান, ${pending.appLabel}-এ ${pending.name}-এর জন্য লিখে খুলে দিচ্ছি, পাঠিয়ে দাও।"
                    )
                )
            }
            is PendingAction.ClickButton -> {
                val s = MayaAccessibilityService.instance
                    ?: return "ও বাবু, Accessibility পারমিশন বন্ধ হয়ে গেছে, একটু চালু করে দিবে।"
                if (s.clickByText(pending.label)) "ও বাবু, \"${pending.label}\"-এ ট্যাপ করে দিয়েছি।"
                else "ও বাবু, স্ক্রিনে \"${pending.label}\" বাটনটা ট্যাপ করতে পারিনি।"
            }
        }
    }

    private suspend fun prepareCall(app: MayaApp, query: String): String {
        val digitsOnly = query.filter { it.isDigit() || it == '+' }
        if (digitsOnly.length >= 5 && query.none { it.isLetter() }) {
            app.pendingAction.value = PendingAction.Call(digitsOnly, digitsOnly)
            return "ও বাবু, $digitsOnly নম্বরে কল দিতে চাও? কনফার্ম করতে বলো 'হ্যাঁ' অথবা Confirm বাটনে চাপ দাও।"
        }
        val match = findContact(app, query)
        if (match == null) {
            val hasContacts = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            return if (hasContacts) {
                "ও বাবু, তোমার কন্টাক্টসে বা Saved People-এ \"$query\" নামে কাউকে খুঁজে পেলাম না।"
            } else {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("permissions") }
                pickReply(
                    "perm_contacts",
                    listOf(
                        "ও বাবু, কন্টাক্টস পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। আমি পারমিশন পেজ খুলে দিচ্ছি।",
                        "জান, ফোনবুক পড়ার পারমিশনটা দেওয়া নেই, একটু অন করে দাও—আমি পারমিশন পেজ খুলে দিচ্ছি।"
                    )
                )
            }
        }
        if (match.phone.isBlank()) return "ও বাবু, ${match.name}-এর নাম পেয়েছি কিন্তু কোনো নম্বর সেভ করা নেই।"
        app.pendingAction.value = PendingAction.Call(match.name, match.phone)
        return "ও বাবু, ${match.name} (${match.phone})-কে কল করতে চাও? কনফার্ম করতে বলো 'হ্যাঁ' অথবা Confirm বাটনে চাপ দাও।"
    }

    private suspend fun prepareMessage(app: MayaApp, who: String, text: String, pkg: String, label: String): String {
        val match = findContact(app, who)
        val targetName = match?.name ?: who
        val targetPhone = match?.phone
        if (targetPhone.isNullOrBlank() && pkg == "sms") {
            val hasContacts = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            if (!hasContacts) {
                app.scheduleAfterSpeech { app.navRequests.tryEmit("permissions") }
                return "ও বাবু, কন্টাক্টস পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। পারমিশন পেজ খুলে দিচ্ছি।"
            }
            return "ও বাবু, \"$who\"-এর কোনো ফোন নম্বর পাওয়া যায়নি। Saved People বা কন্টাক্টসে নম্বরটা সেভ করো।"
        }
        app.pendingAction.value = PendingAction.Message(targetName, targetPhone, pkg, label, text)
        return "ও বাবু, $targetName-কে $label-এ মেসেজ দিতে চাও: \"$text\"? কনফার্ম করতে বলো 'হ্যাঁ' অথবা Confirm বাটনে চাপ দাও।"
    }

    suspend fun findContact(ctx: MayaApp, query: String): ContactMatch? {
        val q = query.trim()
        val saved = ctx.db.dao().peopleOnce()
        val savedHit = saved.firstOrNull { it.name.equals(q, true) }
            ?: saved.firstOrNull { it.name.contains(q, true) || it.relation.equals(q, true) }
        if (savedHit != null && savedHit.phone.isNotBlank()) {
            return ContactMatch(savedHit.name, savedHit.phone, savedHit.app)
        }

        if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.READ_CONTACTS) != PackageManager.PERMISSION_GRANTED) {
            return null
        }
        return runCatching {
            val uri = ContactsContract.CommonDataKinds.Phone.CONTENT_URI
            val proj = arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            )
            val sel = "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} LIKE ?"
            ctx.contentResolver.query(uri, proj, sel, arrayOf("%$q%"), "${ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME} ASC")?.use { c ->
                if (c.moveToFirst()) {
                    ContactMatch(c.getString(0) ?: q, c.getString(1) ?: "")
                } else null
            }
        }.getOrNull()
    }

    private suspend fun handleScreenUnderstanding(app: MayaApp, prompt: String): String {
        val acc = MayaAccessibilityService.instance
        val scanBmp = app.scanBitmap.value

        if (acc == null && scanBmp == null) {
            app.scheduleAfterSpeech {
                runCatching {
                    app.startActivity(Intent(app, ScreenCapturePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            return pickReply(
                "perm_screen",
                listOf(
                    "ও বাবু, স্ক্রিন দেখার পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। আমি স্ক্রিন স্ক্যান পারমিশন খুলে দিচ্ছি।",
                    "জান, তোমার স্ক্রিন দেখার পারমিশনটা এখনো দেওয়া হয়নি—আমি পারমিশন পপআপ খুলে দিচ্ছি, একটু অনুমতি দাও।"
                )
            )
        }

        val cfg = app.assistant.cfg()
        if (scanBmp != null) {
            if (cfg.key.isBlank()) {
                return "ও বাবু, স্ক্রিন স্ক্যান করা আছে কিন্তু AI API কী সেট করা নেই।"
            }
            val sys = "You are MAYA, a warm, loving Bangladeshi girlfriend-style AI companion. Answer in natural Bengali addressing the user naturally as 'ও বাবু' or 'জান' if they speak Bangla/Banglish, varying your phrasing every turn. Explain the phone screenshot concisely and never repeat passwords, OTPs, or PINs."
            val extraButtons = acc?.visibleButtons()?.takeIf { it.isNotEmpty() }?.joinToString(", ")?.let { "\nClickable buttons: $it" } ?: ""
            return app.assistant.oneShot(sys, "User asked: $prompt$extraButtons", scanBmp.toJpegB64()).getOrElse {
                "ও বাবু, স্ক্রিন বুঝতে একটু সমস্যা হয়েছে: ${it.message}"
            }
        }

        val livePkg = acc?.rootInActiveWindow?.packageName?.toString().orEmpty()
        val extSnap = MayaAccessibilityService.currentScreenContext.value
        val screenText: String
        val buttons: List<String>
        if (livePkg == app.packageName && extSnap != null && extSnap.visibleText.isNotBlank()) {
            screenText = extSnap.visibleText
            buttons = extSnap.clickableLabels
        } else {
            screenText = acc?.screenText()?.trim().orEmpty()
            buttons = acc?.visibleButtons().orEmpty()
        }

        if (screenText.isBlank() && buttons.isEmpty()) {
            app.scheduleAfterSpeech {
                runCatching {
                    app.startActivity(Intent(app, ScreenCapturePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                }
            }
            return "ও বাবু, স্ক্রিন স্ক্যান পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। আমি স্ক্রিন ক্যাপচার পারমিশন খুলে দিচ্ছি।"
        }

        if (cfg.key.isBlank()) {
            return buildString {
                append("ও বাবু, স্ক্রিনে দেখতে পাচ্ছি:\n")
                if (screenText.isNotBlank()) append(screenText.take(600))
                if (buttons.isNotEmpty()) append("\n\nবাটনসমূহ: ${buttons.take(10).joinToString(", ")}")
            }.trim()
        }
        val sys = "You are MAYA, a warm Bangladeshi girlfriend-style assistant. Explain the user's current Android screen concisely in their language (if Bangla/Banglish, speak affectionately addressing them as 'ও বাবু' or 'জান', varying your wording naturally). Never repeat passwords, OTPs or PINs."
        val usr = "User asked: $prompt\n\nVisible screen text:\n${screenText.take(3500)}\n\nClickable elements: ${buttons.joinToString(", ")}"
        return app.assistant.oneShot(sys, usr).getOrElse {
            "ও বাবু, স্ক্রিনে দেখা যাচ্ছে: ${screenText.take(350)}"
        }
    }

    private suspend fun makeReminder(app: MayaApp, title: String, n: Long, hours: Boolean): String {
        val time = System.currentTimeMillis() + n * (if (hours) 3_600_000L else 60_000L)
        val r = Reminder(title = title.trim(), time = time)
        val id = app.db.dao().addReminder(r)
        Reminders.schedule(app, r.copy(id = id))
        return pickReply(
            "reminder_set",
            listOf(
                "ও বাবু, আমি মনে রাখলাম—$n ${if (hours) "ঘণ্টা" else "মিনিট"} পরে তোমাকে \"${title.trim()}\" মনে করিয়ে দেবো।",
                "ঠিক আছে জান, $n ${if (hours) "ঘণ্টা" else "মিনিট"} পরেই \"${title.trim()}\" মনে করিয়ে দেবো আমি।"
            )
        )
    }

    private fun global(app: MayaApp, action: Int, ok: String): String {
        val s = MayaAccessibilityService.instance ?: run {
            app.scheduleAfterSpeech { AccessibilityHelper.openAccessibilitySettings(app) }
            return "ও বাবু, এই কাজের পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। আমি Accessibility সেটিংস খুলে দিচ্ছি।"
        }
        return if (s.performGlobalAction(action)) ok else "ও বাবু, অ্যান্ড্রয়েড এই কাজটা করতে দেয়নি।"
    }

    private fun scroll(app: MayaApp, fwd: Boolean): String {
        val s = MayaAccessibilityService.instance ?: run {
            app.scheduleAfterSpeech { AccessibilityHelper.openAccessibilitySettings(app) }
            return "ও বাবু, স্ক্রল করার পারমিশন দেওয়া নেই, তুমি একটু দিয়ে দিবে। আমি Accessibility সেটিংস খুলে দিচ্ছি।"
        }
        return if (s.scroll(fwd)) {
            if (fwd) "ও বাবু, নিচে স্ক্রল করে দিচ্ছি।" else "ও বাবু, উপরে স্ক্রল করে দিচ্ছি।"
        } else {
            "ও বাবু, এখানে স্ক্রল করার মতো কিছু নেই।"
        }
    }

    private fun openIntentAfterSpeech(app: MayaApp, i: Intent, okMsg: String): String {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        app.scheduleAfterSpeech {
            runCatching { app.startActivity(i) }
        }
        return okMsg
    }
}

package com.mrluma.maya.tools

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.ContactsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import com.mrluma.maya.MayaApp
import com.mrluma.maya.data.Memory
import com.mrluma.maya.data.Reminder
import com.mrluma.maya.data.WeatherClient
import com.mrluma.maya.service.MayaAccessibilityService
import com.mrluma.maya.service.ScreenCapturePermissionActivity
import kotlinx.coroutines.flow.first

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

/**
 * Smart Action Execution Engine:
 * Voice/Text Input -> Intent Detection -> Action Validation -> Permission Check -> User Confirmation -> Execution -> Verification -> Voice Response.
 */
object ActionEngine {

    private val APP_ALIASES = mapOf(
        "ইউটিউব" to "youtube",
        "হোয়াটসঅ্যাপ" to "whatsapp",
        "হোয়াটসঅ্যাপ" to "whatsapp",
        "ক্রোম" to "chrome",
        "ক্যামেরা" to "camera",
        "সেটিংস" to "settings",
        "ম্যাপস" to "maps",
        "জিমেইল" to "gmail",
        "প্লে স্টোর" to "play store",
        "ক্যালকুলেটর" to "calculator"
    )

    suspend fun tryHandle(app: MayaApp, raw: String): String? {
        val t = raw.trim()
        val low = t.lowercase()

        // 0. Check pending confirmation first
        app.pendingAction.value?.let { pending ->
            if (isYes(low)) return executePending(app, pending)
            if (isNo(low)) {
                app.pendingAction.value = null
                return "Cancelled: ${pending.summary}."
            }
        }

        // 1. Stop listening / mute command
        if (low in listOf("stop listening", "stop maya", "chup koro", "চুপ করো", "শোনা বন্ধ করো", "বন্ধ করো")) {
            app.voice.stopSpeaking()
            app.voice.cancelListening()
            return "Listening stopped."
        }

        // 2. Memory save
        Regex("^(remember that|remember|মনে রাখো|মনে রাখ)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.let {
            val note = it.groupValues[2].trim()
            app.db.dao().addMemory(Memory(text = note))
            return "Saved to memory: $note"
        }

        // 3. Reminders
        Regex("remind me (?:to )?(.+?) in (\\d+)\\s*(minutes?|mins?|hours?|hrs?)", RegexOption.IGNORE_CASE).find(t)?.let {
            return makeReminder(app, it.groupValues[1], it.groupValues[2].toLong(), it.groupValues[3].startsWith("h", true))
        }
        Regex("(\\d+)\\s*(মিনিট|ঘণ্টা|ঘন্টা)\\s*পর(?:ে)?\\s*(.+?)\\s*মনে করিয়ে").find(t)?.let {
            return makeReminder(app, it.groupValues[3], it.groupValues[1].toLong(), it.groupValues[2] != "মিনিট")
        }

        // 4. MAYA internal navigation
        when {
            low in listOf("open about version", "about version", "show version", "ভার্সন দেখাও") -> {
                app.navRequests.tryEmit("about"); return "Opening About Version."
            }
            low in listOf("open global voice settings", "global voice settings", "open voice settings") -> {
                app.navRequests.tryEmit("globalvoice"); return "Opening Global Voice settings."
            }
            low in listOf("open chats", "open chat", "চ্যাট খোলো") -> {
                app.navRequests.tryEmit("chats"); return "Opening Chats."
            }
            low in listOf("open camera vision", "open vision") -> {
                app.navRequests.tryEmit("camera"); return "Opening Camera Vision."
            }
        }

        // 5. Weather query
        Regex("^(?:weather(?: in)?|what(?:'s| is) the weather(?: in)?)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.let {
            val city = it.groupValues[1].trim()
            val w = WeatherClient.fetch(app.ai, city)
            return w.fold(
                onSuccess = { info -> "${info.city}: ${"%.0f".format(java.util.Locale.US, info.tempC)}°C, ${info.text}." },
                onFailure = { err -> "Could not get weather for $city: ${err.message}" }
            )
        }

        // 6. Screen Vision & Accessibility actions
        if (low.contains("what is on my screen") || low.contains("what's on my screen") ||
            low.contains("explain this page") || low.contains("explain this screen") ||
            low.contains("read this text") || low.contains("explain this error") ||
            low.contains("স্ক্রিনে কী") || low.contains("স্ক্রিন দেখাও")
        ) {
            return handleScreenUnderstanding(app, t)
        }
        if (low.contains("what buttons") || low.contains("visible buttons") || low.contains("কী কী বাটন")) {
            val s = MayaAccessibilityService.instance ?: return "Enable MAYA Accessibility in Permissions to read screen buttons."
            val b = s.visibleButtons()
            return if (b.isEmpty()) "I can't see any labelled clickable buttons on this screen." else "Buttons on screen: " + b.take(15).joinToString(", ")
        }
        Regex("^(?:find button|find|tap|click)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.let { m ->
            val target = m.groupValues[1].trim()
            val s = MayaAccessibilityService.instance
                ?: return "Enable MAYA Accessibility in Permissions to find or tap \"$target\"."
            val btns = s.visibleButtons()
            val matched = btns.firstOrNull { it.contains(target, ignoreCase = true) }
                ?: return "Could not find a visible button matching \"$target\". Visible buttons: ${btns.take(8).joinToString(", ").ifBlank { "none" }}."
            app.pendingAction.value = PendingAction.ClickButton(matched)
            return "Found button \"$matched\". Tap Confirm or say Yes to tap it."
        }
        if (low in listOf("go home", "home screen", "go to home", "হোমে যাও", "হোম স্ক্রিনে যাও")) {
            return global(AccessibilityService.GLOBAL_ACTION_HOME, "Going to the home screen.")
        }
        if (low in listOf("go back", "back", "পেছনে যাও")) {
            return global(AccessibilityService.GLOBAL_ACTION_BACK, "Going back.")
        }
        if (low.startsWith("scroll down") || low.startsWith("নিচে স্ক্রল")) return scroll(true)
        if (low.startsWith("scroll up") || low.startsWith("উপরে স্ক্রল")) return scroll(false)

        // 7. Phone Call Preparation (ALWAYS requires confirmation)
        val callQuery = Regex("^(?:call|phone|dial)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.groupValues?.get(1)
            ?: Regex("^(.+?)কে\\s+(?:কল|ফোন)\\s+(?:করো|দাও|কর)$").find(t)?.groupValues?.get(1)
        if (callQuery != null) {
            return prepareCall(app, callQuery.trim())
        }

        // 8. Messaging Preparation (WhatsApp / SMS / Messenger / Telegram — ALWAYS requires confirmation)
        val waMatch = Regex("^(?:send\\s+)?(?:a\\s+)?(?:whatsapp|wa)\\s+(?:message\\s+)?to\\s+(.+?)\\s+(?:saying|that|:)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)
            ?: Regex("^message\\s+(.+?)\\s+(?:on\\s+whatsapp\\s+)?(?:saying|that|:)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)
            ?: Regex("^(.+?)কে\\s+(?:হোয়াটসঅ্যাপে|মেসেজ)\\s+(?:দাও|লেখো|পাঠাও)\\s+(.+)$").find(t)
        if (waMatch != null) {
            return prepareMessage(app, waMatch.groupValues[1].trim(), waMatch.groupValues[2].trim(), "com.whatsapp", "WhatsApp")
        }
        val smsMatch = Regex("^(?:send\\s+)?sms\\s+to\\s+(.+?)\\s+(?:saying|that|:)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)
        if (smsMatch != null) {
            return prepareMessage(app, smsMatch.groupValues[1].trim(), smsMatch.groupValues[2].trim(), "sms", "SMS")
        }

        // 9. Specific Android Settings shortcuts
        when {
            low in listOf("open settings", "android settings", "সেটিংস খোলো") ->
                return openIntent(app, Intent(Settings.ACTION_SETTINGS), "Opening Android Settings.")
            low.contains("wifi settings") || low == "open wifi" ->
                return openIntent(app, Intent(Settings.ACTION_WIFI_SETTINGS), "Opening Wi-Fi settings.")
            low.contains("bluetooth settings") ->
                return openIntent(app, Intent(Settings.ACTION_BLUETOOTH_SETTINGS), "Opening Bluetooth settings.")
            low.contains("accessibility settings") ->
                return openIntent(app, Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS), "Opening Accessibility settings.")
        }

        // 10. Installed Application Launching
        val appNameRaw = Regex("^(?:open|launch|start)\\s+(.+)$", RegexOption.IGNORE_CASE).find(t)?.groupValues?.get(1)
            ?: Regex("^(.+?)\\s+(?:খোলো|খোল|ওপেন করো|চালু করো)$").find(t)?.groupValues?.get(1)
        if (appNameRaw != null) {
            val cleaned = appNameRaw.trim().trimEnd('.', '!', '?')
            val mapped = APP_ALIASES[cleaned.lowercase()] ?: cleaned
            if (mapped.equals("settings", true)) {
                return openIntent(app, Intent(Settings.ACTION_SETTINGS), "Opening Android Settings.")
            }
            if (mapped.equals("camera", true)) {
                val hits = AppLauncher.search(app, "camera")
                if (hits.isNotEmpty() && AppLauncher.open(app, hits.first().pkg)) return "Opening ${hits.first().label}."
                return openIntent(app, Intent(android.provider.MediaStore.ACTION_IMAGE_CAPTURE), "Opening Camera.")
            }
            val hits = AppLauncher.search(app, mapped)
            if (hits.isEmpty()) return "I couldn't find an installed app named \"$cleaned\"."
            val target = hits.first()
            return if (AppLauncher.open(app, target.pkg)) {
                "Opening ${target.label}."
            } else {
                "Found ${target.label}, but Android could not launch it."
            }
        }

        return null
    }

    suspend fun confirmPending(app: MayaApp): String {
        val pending = app.pendingAction.value ?: return "Nothing is waiting for confirmation."
        return executePending(app, pending)
    }

    fun cancelPending(app: MayaApp): String {
        val pending = app.pendingAction.value ?: return "Nothing to cancel."
        app.pendingAction.value = null
        return "Cancelled: ${pending.summary}."
    }

    private fun executePending(app: MayaApp, pending: PendingAction): String {
        app.pendingAction.value = null
        return when (pending) {
            is PendingAction.Call -> {
                val hasCallPerm = ContextCompat.checkSelfPermission(app, Manifest.permission.CALL_PHONE) == PackageManager.PERMISSION_GRANTED
                val uri = Uri.parse("tel:${Uri.encode(pending.phone)}")
                val intent = Intent(if (hasCallPerm) Intent.ACTION_CALL else Intent.ACTION_DIAL, uri).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                try {
                    app.startActivity(intent)
                    if (hasCallPerm) "Calling ${pending.name} (${pending.phone})."
                    else "Opened phone dialer for ${pending.name} (${pending.phone}). Grant Phone Call permission for direct calling."
                } catch (e: Exception) {
                    "Could not start call to ${pending.name}: ${e.message}"
                }
            }
            is PendingAction.Message -> {
                if (pending.pkg == "sms") {
                    val digits = pending.phone?.filter { it.isDigit() || it == '+' }.orEmpty()
                    val i = Intent(Intent.ACTION_SENDTO, Uri.parse("smsto:$digits")).apply {
                        putExtra("sms_body", pending.text)
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    return try {
                        app.startActivity(i)
                        "Prepared SMS to ${pending.name}. Review and press Send in your Messages app."
                    } catch (e: Exception) {
                        "Could not open SMS app: ${e.message}"
                    }
                }
                val ok = Messaging.openWithDraft(app, pending.pkg, pending.phone, pending.text)
                if (ok) "Opened ${pending.appLabel} with your draft for ${pending.name}. Tap Send in ${pending.appLabel}."
                else "Could not open ${pending.appLabel}. Please check that it is installed."
            }
            is PendingAction.ClickButton -> {
                val s = MayaAccessibilityService.instance
                    ?: return "Accessibility service is no longer active."
                if (s.clickByText(pending.label)) "Tapped \"${pending.label}\"."
                else "Could not tap \"${pending.label}\" on the current screen."
            }
        }
    }

    private suspend fun prepareCall(app: MayaApp, query: String): String {
        val digitsOnly = query.filter { it.isDigit() || it == '+' }
        if (digitsOnly.length >= 5 && query.none { it.isLetter() }) {
            app.pendingAction.value = PendingAction.Call(digitsOnly, digitsOnly)
            return "Ready to call $digitsOnly. Confirm to place the call or say Cancel."
        }
        val match = findContact(app, query)
        if (match == null) {
            val hasContacts = ContextCompat.checkSelfPermission(app, Manifest.permission.READ_CONTACTS) == PackageManager.PERMISSION_GRANTED
            return if (hasContacts) "I couldn't find \"$query\" in Contacts or Saved People."
            else "I couldn't find \"$query\" in Saved People. Allow Contacts permission in Permissions to search phone contacts."
        }
        if (match.phone.isBlank()) return "Found ${match.name}, but no phone number is saved for them."
        app.pendingAction.value = PendingAction.Call(match.name, match.phone)
        return "Selected ${match.name} (${match.phone}). Say Yes or tap Confirm to place the call."
    }

    private suspend fun prepareMessage(app: MayaApp, who: String, text: String, pkg: String, label: String): String {
        val match = findContact(app, who)
        val targetName = match?.name ?: who
        val targetPhone = match?.phone
        if (targetPhone.isNullOrBlank() && pkg == "sms") {
            return "I couldn't find a phone number for \"$who\". Add them in Saved People or grant Contacts permission."
        }
        app.pendingAction.value = PendingAction.Message(targetName, targetPhone, pkg, label, text)
        return "Prepared $label message to $targetName: \"$text\". Say Yes or tap Confirm to open it for review."
    }

    suspend fun findContact(ctx: MayaApp, query: String): ContactMatch? {
        val q = query.trim()
        // 1. Check Saved People first
        val saved = ctx.db.dao().peopleOnce()
        val savedHit = saved.firstOrNull { it.name.equals(q, true) }
            ?: saved.firstOrNull { it.name.contains(q, true) || it.relation.equals(q, true) }
        if (savedHit != null && savedHit.phone.isNotBlank()) {
            return ContactMatch(savedHit.name, savedHit.phone, savedHit.app)
        }

        // 2. Check Android Contacts if authorized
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
        val screenText = acc?.screenText()?.trim().orEmpty()
        val buttons = acc?.visibleButtons().orEmpty()
        if (screenText.isBlank() && buttons.isEmpty()) {
            // Trigger authorized MediaProjection capture activity if user wants visual screen scan
            runCatching {
                app.startActivity(Intent(app, ScreenCapturePermissionActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }
            return if (acc == null) {
                "I opened the Screen Capture permission prompt for visual scanning. You can also enable Accessibility in Permissions for instant text and button reading."
            } else {
                "No readable text was exposed on this screen. I opened the Screen Capture prompt so you can scan it visually."
            }
        }
        val cfg = app.assistant.cfg()
        if (cfg.key.isBlank()) {
            return buildString {
                if (screenText.isNotBlank()) append("Visible text:\n${screenText.take(600)}")
                if (buttons.isNotEmpty()) append("\n\nVisible buttons: ${buttons.take(10).joinToString(", ")}")
            }.trim()
        }
        val sys = "You are MAYA explaining the user's current Android screen concisely. Never repeat passwords, OTPs or PINs."
        val usr = "User asked: $prompt\n\nVisible screen text:\n${screenText.take(3500)}\n\nClickable elements: ${buttons.joinToString(", ")}"
        return app.assistant.oneShot(sys, usr).getOrElse {
            "Visible text: ${screenText.take(400)} (AI explanation failed: ${it.message})"
        }
    }

    private suspend fun makeReminder(app: MayaApp, title: String, n: Long, hours: Boolean): String {
        val time = System.currentTimeMillis() + n * (if (hours) 3_600_000L else 60_000L)
        val r = Reminder(title = title.trim(), time = time)
        val id = app.db.dao().addReminder(r)
        Reminders.schedule(app, r.copy(id = id))
        return "Okay, I'll remind you to ${title.trim()} in $n ${if (hours) "hour(s)" else "minute(s)"}."
    }

    private fun global(action: Int, ok: String): String {
        val s = MayaAccessibilityService.instance ?: return "Please enable MAYA in Permissions → Accessibility first."
        return if (s.performGlobalAction(action)) ok else "Android refused that action."
    }

    private fun scroll(fwd: Boolean): String {
        val s = MayaAccessibilityService.instance ?: return "Please enable MAYA in Permissions → Accessibility first."
        return if (s.scroll(fwd)) "Scrolling ${if (fwd) "down" else "up"}." else "I couldn't find anything to scroll."
    }

    private fun openIntent(ctx: Context, i: Intent, okMsg: String): String {
        i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        return try {
            ctx.startActivity(i)
            okMsg
        } catch (e: Exception) {
            "Could not open that screen: ${e.message}"
        }
    }

    private fun isYes(low: String) = low in listOf("yes", "confirm", "ok", "okay", "do it", "send", "call", "হ্যাঁ", "জি", "ঠিক আছে", "করো", "পাঠাও")
    private fun isNo(low: String) = low in listOf("no", "cancel", "stop", "don't", "না", "বাতিল", "থাক")
}

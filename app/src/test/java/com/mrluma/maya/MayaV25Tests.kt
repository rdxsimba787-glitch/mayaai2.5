package com.mrluma.maya

import com.mrluma.maya.data.*
import com.mrluma.maya.tools.PendingAction
import com.mrluma.maya.ui.AiWidgetVisualState
import com.mrluma.maya.ui.formatCountdown
import com.mrluma.maya.ui.resolveWidgetState
import com.mrluma.maya.voice.VoiceManager
import com.mrluma.maya.voice.WakeWordEngine
import org.junit.Assert.*
import org.junit.Test

class MayaV25Tests {

    @Test
    fun wakeWordExtractsExactAndTrailingCommands() {
        assertEquals("", WakeWordEngine.extractCommandAfterWake("Hey MAYA", "Hey MAYA"))
        assertEquals("open YouTube", WakeWordEngine.extractCommandAfterWake("Hey MAYA, open YouTube", "Hey MAYA"))
        assertEquals("ইউটিউব খোলো", WakeWordEngine.extractCommandAfterWake("হেই মায়া ইউটিউব খোলো", "Hey MAYA"))
        assertEquals("what is on my screen", WakeWordEngine.extractCommandAfterWake("Okay Maya what is on my screen", "Hey MAYA"))
        assertNull(WakeWordEngine.extractCommandAfterWake("open chrome", "Hey MAYA"))
    }

    @Test
    fun customWakePhraseWorks() {
        assertEquals("call Rahat", WakeWordEngine.extractCommandAfterWake("Maya Buddy call Rahat", "Maya Buddy"))
        assertEquals("", WakeWordEngine.extractCommandAfterWake("maya buddy", "Maya Buddy"))
    }

    @Test
    fun femaleVoiceHeuristicsDistinguishFemaleAndMale() {
        assertTrue(VoiceManager.looksFemale("bn-bd-x-ban-local"))
        assertTrue(VoiceManager.looksFemale("en-us-x-sfg-local"))
        assertTrue(VoiceManager.looksFemale("en-us-female-1"))
        assertFalse(VoiceManager.looksFemale("en-us-x-iom-local"))
        assertTrue(VoiceManager.looksMale("en-us-x-iom-local"))
        assertFalse(VoiceManager.looksMale("en-us-x-sfg-local"))
    }

    @Test
    fun speechCleaningStripsMarkdownAndUrls() {
        val raw = "Here is **bold** `code` and ```kotlin\nval x = 1\n``` see https://example.com"
        val cleaned = VoiceManager.cleanForSpeech(raw)
        assertFalse(cleaned.contains("**"))
        assertFalse(cleaned.contains("val x = 1"))
        assertFalse(cleaned.contains("https://"))
    }

    @Test
    fun languageTagsMapBanglaBanglishEnglish() {
        assertEquals("bn-BD", VoiceManager.sttTag("bn"))
        assertEquals("bn-BD", VoiceManager.sttTag("bn-en"))
        assertEquals("en-US", VoiceManager.sttTag("en"))
        assertEquals("hi-IN", VoiceManager.sttTag("hi"))
    }

    @Test
    fun pendingActionsExposeClearConfirmationSummaries() {
        val call = PendingAction.Call("Rahat", "+8801700000000")
        assertTrue(call.summary.contains("Rahat"))
        val msg = PendingAction.Message("Nila", "+8801800000000", "com.whatsapp", "WhatsApp", "Hello")
        assertTrue(msg.summary.contains("WhatsApp"))
        assertTrue(msg.summary.contains("Hello"))
    }

    @Test
    fun serverTrialCountdownExpiresAndSupportsExtension() {
        val start = 1_700_000_000_000L
        assertEquals(20 * 60_000L, computeTrialRemainingMs(start, 20L, 0L, start))
        assertEquals(5 * 60_000L, computeTrialRemainingMs(start, 20L, 0L, start + 15 * 60_000L))
        assertEquals(0L, computeTrialRemainingMs(start, 20L, 0L, start + 21 * 60_000L))
        assertEquals(9 * 60_000L, computeTrialRemainingMs(start, 20L, 10L, start + 21 * 60_000L))
        assertEquals("19:42", formatCountdown(19 * 60 + 42))
    }

    @Test
    fun licenceValidationChecksStatusExpiryMaxUsersAndRebind() {
        val now = 1_700_000_000_000L
        assertTrue(
            validateLicenceForUser("ACTIVE", now + 86_400_000L, now, 0L, 1L, emptyList(), "uid_1").allowed
        )
        assertFalse(
            validateLicenceForUser("DISABLED", now + 86_400_000L, now, 0L, 1L, emptyList(), "uid_1").allowed
        )
        assertFalse(
            validateLicenceForUser("REVOKED", now + 86_400_000L, now, 0L, 1L, emptyList(), "uid_1").allowed
        )
        assertFalse(
            validateLicenceForUser("ACTIVE", now - 1000L, now, 0L, 1L, emptyList(), "uid_1").allowed
        )
        assertFalse(
            validateLicenceForUser("ACTIVE", now + 86_400_000L, now, 1L, 1L, listOf("uid_other"), "uid_1").allowed
        )
        val rebind = validateLicenceForUser("ACTIVE", now + 86_400_000L, now, 1L, 1L, listOf("uid_1"), "uid_1")
        assertTrue(rebind.allowed)
        assertTrue(rebind.alreadyBoundToUser)
    }

    @Test
    fun licenceKeyHashingIsNormalizedAndDeterministic() {
        val h1 = hashLicenceKey("maya-abcd-1234-wxyz")
        val h2 = hashLicenceKey(" MAYA-ABCD-1234-WXYZ ")
        assertEquals(64, h1.length)
        assertEquals(h1, h2)
    }

    @Test
    fun updateVerificationRejectsMismatchedApkChecksumPackageOrSignature() {
        assertTrue(
            verifyUpdateCompatibility(
                "com.mrluma.maya", 3L, "com.mrluma.maya", 2L,
                "abc", "ABC", "cert1", "CERT1", "cert1"
            ).compatible
        )
        assertFalse(
            verifyUpdateCompatibility(
                "com.mrluma.maya", 3L, "com.mrluma.maya", 2L,
                "abc", "def", "cert1", "cert1", "cert1"
            ).compatible
        )
        assertFalse(
            verifyUpdateCompatibility(
                "com.other.app", 3L, "com.mrluma.maya", 2L,
                "abc", "abc", "cert1", "cert1", "cert1"
            ).compatible
        )
        assertFalse(
            verifyUpdateCompatibility(
                "com.mrluma.maya", 2L, "com.mrluma.maya", 2L,
                "abc", "abc", "cert1", "cert1", "cert1"
            ).compatible
        )
        assertFalse(
            verifyUpdateCompatibility(
                "com.mrluma.maya", 3L, "com.mrluma.maya", 2L,
                "abc", "abc", "cert1", "cert_wrong", "cert1"
            ).compatible
        )
    }

    @Test
    fun widgetStateMapsRealVoiceAndErrorStates() {
        assertEquals(AiWidgetVisualState.IDLE, resolveWidgetState(VoiceManager.St.IDLE, null))
        assertEquals(AiWidgetVisualState.LISTENING, resolveWidgetState(VoiceManager.St.LISTENING, null))
        assertEquals(AiWidgetVisualState.THINKING, resolveWidgetState(VoiceManager.St.THINKING, null))
        assertEquals(AiWidgetVisualState.SPEAKING, resolveWidgetState(VoiceManager.St.SPEAKING, null))
        assertEquals(AiWidgetVisualState.ERROR, resolveWidgetState(VoiceManager.St.IDLE, "Mic unavailable"))
    }

    @Test
    fun premiumPlansAndAdminAuthSecurityWorkCorrectly() {
        assertEquals(4, PREMIUM_PLANS.size)
        assertEquals(listOf("৳100", "৳250", "৳580", "৳899"), PREMIUM_PLANS.map { it.priceBdt })

        val secretParts = listOf("GamerX", "92", "!!!")
        assertTrue(AuthSecurity.verifyAdminPassword(secretParts.joinToString("")))
        assertFalse(AuthSecurity.verifyAdminPassword("wrong_password"))
        assertFalse(AuthSecurity.verifyAdminPassword(""))

        val salt = AuthSecurity.generateSaltHex()
        val hash = AuthSecurity.hashPassword("MyPass123", salt)
        assertTrue(AuthSecurity.verifyUserPassword("MyPass123", salt, hash))
        assertFalse(AuthSecurity.verifyUserPassword("WrongPass", salt, hash))
        assertNotNull(AuthSecurity.validateSignUpInput("ab", "bad", "123"))
        assertNull(AuthSecurity.validateSignUpInput("sohan_01", "sohan@example.com", "pass123"))
    }

    @Test
    fun elevenLabsDefaultsToShirinFemaleVoice() {
        assertEquals("Shirin - Bold and Assured", com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_NAME)
        assertEquals("LfOfAMiRitn3E5dOWmra", com.mrluma.maya.voice.ElevenLabsTts.DEFAULT_VOICE_ID)
        val cfg = AppConfig()
        assertEquals("", cfg.elevenLabsApiKey)
        assertEquals("LfOfAMiRitn3E5dOWmra", cfg.elevenLabsVoiceId)
        assertEquals("Shirin - Bold and Assured", cfg.elevenLabsVoiceName)
        assertEquals("sk_admin_test", com.mrluma.maya.voice.ElevenLabsTts.resolveApiKey(null, " sk_admin_test "))
        assertEquals("", com.mrluma.maya.voice.ElevenLabsTts.resolveApiKey(null, "ELEVENLABS_API_KEY_DEFAULT_VALUE"))
    }

    @Test
    fun actionEngineParsesBanglaBanglishOpenAppCommands() {
        assertEquals("youtube", com.mrluma.maya.tools.ActionEngine.extractOpenAppQuery("আমাকে youtube ওপেন করে দেও"))
        assertEquals("ইউটিউব", com.mrluma.maya.tools.ActionEngine.extractOpenAppQuery("আমাকে ইউটিউব ওপেন করে দাও"))
        assertEquals("ইউটিউব", com.mrluma.maya.tools.ActionEngine.extractOpenAppQuery("ইউটিউব খুলে দাও"))
        assertEquals("youtube", com.mrluma.maya.tools.ActionEngine.extractOpenAppQuery("youtube open kore dao"))
        assertEquals("WhatsApp", com.mrluma.maya.tools.ActionEngine.extractOpenAppQuery("Open WhatsApp"))
    }

    @Test
    fun actionEngineParsesScreenScanAndScreenTypingWithoutBreakingCreativeWriting() {
        assertTrue(com.mrluma.maya.tools.ActionEngine.isScreenScanIntent("আমার scan দেখো"))
        assertTrue(com.mrluma.maya.tools.ActionEngine.isScreenScanIntent("স্ক্রিন দেখো"))
        assertTrue(com.mrluma.maya.tools.ActionEngine.isScreenScanIntent("what is on my screen"))
        assertFalse(com.mrluma.maya.tools.ActionEngine.isScreenScanIntent("স্ক্রিনে লিখে দাও হ্যালো"))

        assertEquals("আমি এখন আসছি", com.mrluma.maya.tools.ActionEngine.extractWriteOnScreenText("বক্সে লিখে দাও আমি এখন আসছি"))
        assertEquals("হ্যালো বন্ধু", com.mrluma.maya.tools.ActionEngine.extractWriteOnScreenText("টাইপ করো হ্যালো বন্ধু"))
        assertNull(com.mrluma.maya.tools.ActionEngine.extractWriteOnScreenText("একটা সুন্দর কবিতা লিখে দাও"))
        assertNull(com.mrluma.maya.tools.ActionEngine.extractWriteOnScreenText("আমার কিছু সাজ দিয়ে দাও"))
    }

    @Test
    fun actionEngineParsesBanglaCallMessageAndConfirmations() {
        assertEquals("রাহাত", com.mrluma.maya.tools.ActionEngine.extractCallQuery("আমাকে রাহাত কে কল দিয়ে দাও"))
        assertEquals("আম্মু", com.mrluma.maya.tools.ActionEngine.extractCallQuery("আম্মুকে ফোন করো"))
        assertEquals("Rahat", com.mrluma.maya.tools.ActionEngine.extractCallQuery("Call Rahat"))

        val wa = com.mrluma.maya.tools.ActionEngine.extractMessageCommand("রাহাত কে হোয়াটসঅ্যাপে মেসেজ দাও আমি আসছি")
        assertNotNull(wa)
        assertEquals("রাহাত", wa?.who)
        assertEquals("com.whatsapp", wa?.pkg)
        assertEquals("আমি আসছি", wa?.text)

        val tg = com.mrluma.maya.tools.ActionEngine.extractMessageCommand("Nila কে টেলিগ্রামে মেসেজ দাও কেমন আছো")
        assertNotNull(tg)
        assertEquals("org.telegram.messenger", tg?.pkg)
        assertEquals("কেমন আছো", tg?.text)

        val missingBody = com.mrluma.maya.tools.ActionEngine.extractMessageCommand("রাহাতকে মেসেজ দাও")
        assertNotNull(missingBody)
        assertEquals("রাহাত", missingBody?.who)
        assertNull(missingBody?.text)

        assertTrue(com.mrluma.maya.tools.ActionEngine.isYes("হ্যাঁ করে দাও"))
        assertTrue(com.mrluma.maya.tools.ActionEngine.isYes("দাও"))
        assertTrue(com.mrluma.maya.tools.ActionEngine.isNo("না থাক"))
    }

    @Test
    fun actionEngineParsesAppBuilderApkOpenAndVariesReplies() {
        assertTrue(com.mrluma.maya.tools.ActionEngine.isBuildAppIntent("আমাকে একটি অ্যাপ বানিয়ে দাও"))
        assertTrue(com.mrluma.maya.tools.ActionEngine.isBuildAppIntent("একটা নতুন অ্যাপ তৈরি করো"))
        assertTrue(com.mrluma.maya.tools.ActionEngine.isBuildAppIntent("make me an app"))
        assertNull(com.mrluma.maya.tools.ActionEngine.extractInlineAppDescription("আমাকে একটি অ্যাপ বানিয়ে দাও"))
        assertNotNull(com.mrluma.maya.tools.ActionEngine.extractInlineAppDescription("আমাকে একটি ডেইলি ক্যালকুলেটর ও নোট অ্যাপ বানিয়ে দাও"))
        assertFalse(com.mrluma.maya.tools.ActionEngine.isBuildAppIntent("ইউটিউব অ্যাপ ওপেন করো"))

        assertTrue(com.mrluma.maya.tools.ActionEngine.isOpenBuiltApkIntent("আমার ওই এপিকেটা ডাউনলোড বাটনে খুলে দাও"))
        assertTrue(com.mrluma.maya.tools.ActionEngine.isOpenBuiltApkIntent("apk টা খুলে দাও"))
        assertTrue(com.mrluma.maya.tools.ActionEngine.isOpenBuiltApkIntent("open built apk"))
        assertFalse(com.mrluma.maya.tools.ActionEngine.isOpenBuiltApkIntent("ইউটিউব খুলে দাও"))

        val variants = listOf("variant A", "variant B", "variant C")
        val first = com.mrluma.maya.tools.ActionEngine.pickReply("test_variety", variants)
        val second = com.mrluma.maya.tools.ActionEngine.pickReply("test_variety", variants)
        assertNotEquals(first, second)
    }
}

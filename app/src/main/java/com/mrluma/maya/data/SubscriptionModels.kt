package com.mrluma.maya.data

import com.google.firebase.Timestamp
import java.security.MessageDigest
import java.util.Locale

const val ADMIN_EMAIL = "arsohanvai123@gmail.com"
const val DEFAULT_TRIAL_MINUTES = 20L

data class PlanOption(
    val id: String,
    val name: String,
    val durationDays: Long,
    val durationLabel: String,
    val priceBdt: String,
    val highlightTag: String = ""
)

val PREMIUM_PLANS: List<PlanOption> = listOf(
    PlanOption(
        id = "weekly",
        name = "Weekly",
        durationDays = 7L,
        durationLabel = "7 Days",
        priceBdt = "৳100",
        highlightTag = "Starter"
    ),
    PlanOption(
        id = "monthly",
        name = "Monthly",
        durationDays = 30L,
        durationLabel = "30 Days",
        priceBdt = "৳250",
        highlightTag = "Popular"
    ),
    PlanOption(
        id = "quarterly",
        name = "Quarterly",
        durationDays = 90L,
        durationLabel = "90 Days",
        priceBdt = "৳580",
        highlightTag = "Save 22%"
    ),
    PlanOption(
        id = "yearly",
        name = "Yearly",
        durationDays = 365L,
        durationLabel = "365 Days",
        priceBdt = "৳899",
        highlightTag = "Best Value"
    )
)

sealed class AccessState {
    data class PremiumActive(
        val expiresAtMs: Long,
        val email: String,
        val licenceName: String
    ) : AccessState()

    data class TrialActive(
        val trialStarted: Boolean,
        val remainingMs: Long,
        val durationMinutes: Long
    ) : AccessState()

    data class Locked(
        val reason: String,
        val offlineBlocked: Boolean = false
    ) : AccessState()

    data object Unverified : AccessState()
}

data class AppConfig(
    val defaultTrialMinutes: Long = DEFAULT_TRIAL_MINUTES,
    val trialEnabled: Boolean = true,
    val whatsappUrl: String = "",
    val telegramUrl: String = "",
    val paymentInstructions: String = "Contact Mr Luma support via WhatsApp or Telegram to purchase a MAYA AI Premium Licence key.",
    val supportMessage: String = "",
    val publicReleaseDate: String = "2026-12-15",
    val publicWhatsNew: String = "",
    val elevenLabsApiKey: String = "",
    val elevenLabsVoiceId: String = "LfOfAMiRitn3E5dOWmra",
    val elevenLabsVoiceName: String = "Shirin - Bold and Assured"
)

data class UserAccount(
    val uid: String = "",
    val email: String = "",
    val displayName: String = "",
    val subscriptionStatus: String = "FREE",
    val activeLicenceId: String = "",
    val activeLicenceName: String = "",
    val premiumExpiresAtMs: Long = 0L
)

data class LicenceRecord(
    val id: String = "",
    val licenceName: String = "",
    val keyHash: String = "",
    val keyMasked: String = "",
    val status: String = "ACTIVE",
    val currentUsers: Long = 0L,
    val maxUsers: Long = 1L,
    val durationDays: Long = 30L,
    val boundUids: List<String> = emptyList(),
    val firstActivatedAt: Timestamp? = null,
    val expiresAtMs: Long = 0L,
    val createdAtMs: Long = 0L
)

data class DeviceTrial(
    val installId: String = "",
    val accountUid: String = "",
    val status: String = "ACTIVE",
    val trialStart: Timestamp? = null,
    val durationMinutes: Long = DEFAULT_TRIAL_MINUTES,
    val extraMinutes: Long = 0L
)

data class AdminDashboardStats(
    val totalUsers: Int = 0,
    val activePremiumUsers: Int = 0,
    val trialUsers: Int = 0,
    val expiredUsers: Int = 0,
    val totalLicences: Int = 0,
    val activeLicences: Int = 0,
    val expiredLicences: Int = 0,
    val disabledLicences: Int = 0,
    val currentAppVersion: String = "2.5.0"
)

data class AppUpdateInfo(
    val versionCode: Long = 0L,
    val versionName: String = "",
    val title: String = "",
    val description: String = "",
    val releaseNotes: String = "",
    val apkUrl: String = "",
    val checksumSha256: String = "",
    val fileSizeBytes: Long = 0L,
    val signingCertSha256: String = "",
    val mandatory: Boolean = false
)

data class LocalApkInspection(
    val fileName: String = "",
    val packageName: String = "",
    val versionCode: Long = 0L,
    val versionName: String = "",
    val fileSizeBytes: Long = 0L,
    val checksumSha256: String = "",
    val signingCertSha256: String = "",
    val compatibleWithApp: Boolean = false,
    val compatibilityNote: String = ""
)

data class LicenceValidationResult(
    val allowed: Boolean,
    val alreadyBoundToUser: Boolean = false,
    val reason: String = ""
)

data class UpdateCompatibilityResult(
    val compatible: Boolean,
    val reason: String = ""
)

fun computeTrialRemainingMs(
    startMs: Long,
    durationMinutes: Long,
    extraMinutes: Long,
    nowMs: Long
): Long {
    val totalMinutes = (durationMinutes + extraMinutes).coerceAtLeast(0L)
    if (startMs <= 0L) return totalMinutes * 60_000L
    val expiresAtMs = startMs + totalMinutes * 60_000L
    return (expiresAtMs - nowMs).coerceAtLeast(0L)
}

fun validateLicenceForUser(
    status: String,
    expiresAtMs: Long,
    nowMs: Long,
    currentUsers: Long,
    maxUsers: Long,
    boundUids: List<String>,
    uid: String
): LicenceValidationResult {
    if (!status.equals("ACTIVE", ignoreCase = true)) {
        return LicenceValidationResult(false, reason = "Licence is $status.")
    }
    if (expiresAtMs > 0L && nowMs >= expiresAtMs) {
        return LicenceValidationResult(false, reason = "Licence has expired.")
    }
    if (uid.isNotBlank() && boundUids.contains(uid)) {
        return LicenceValidationResult(true, alreadyBoundToUser = true)
    }
    if (currentUsers >= maxUsers) {
        return LicenceValidationResult(false, reason = "Licence maximum user limit reached ($currentUsers/$maxUsers).")
    }
    return LicenceValidationResult(true, alreadyBoundToUser = false)
}

fun hashLicenceKey(raw: String): String {
    val normalized = raw.trim().uppercase(Locale.US)
    val digest = MessageDigest.getInstance("SHA-256").digest(normalized.toByteArray(Charsets.UTF_8))
    return digest.joinToString("") { "%02x".format(Locale.US, it) }
}

fun verifyUpdateCompatibility(
    apkPkg: String,
    apkVersionCode: Long,
    currentPkg: String,
    currentVersionCode: Long,
    apkSha256: String,
    expectedSha256: String,
    apkCert: String,
    expectedCert: String,
    currentCert: String
): UpdateCompatibilityResult {
    if (apkPkg != currentPkg) {
        return UpdateCompatibilityResult(false, "Package name mismatch ($apkPkg != $currentPkg).")
    }
    if (apkVersionCode <= currentVersionCode) {
        return UpdateCompatibilityResult(false, "Update version ($apkVersionCode) is not newer than installed ($currentVersionCode).")
    }
    if (expectedSha256.isNotBlank() && !apkSha256.equals(expectedSha256, ignoreCase = true)) {
        return UpdateCompatibilityResult(false, "APK SHA-256 checksum mismatch.")
    }
    if (expectedCert.isNotBlank() && !apkCert.equals(expectedCert, ignoreCase = true)) {
        return UpdateCompatibilityResult(false, "APK signing certificate does not match published release.")
    }
    if (currentCert.isNotBlank() && apkCert.isNotBlank() && !apkCert.equals(currentCert, ignoreCase = true)) {
        return UpdateCompatibilityResult(false, "APK signing certificate does not match installed app.")
    }
    return UpdateCompatibilityResult(true, "Verified compatible APK.")
}

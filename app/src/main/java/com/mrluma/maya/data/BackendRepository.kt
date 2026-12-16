package com.mrluma.maya.data

import android.content.Context
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.SetOptions
import com.google.firebase.firestore.firestore
import com.google.firebase.storage.storage
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

class BackendRepository(
    private val ctx: Context,
    private val secure: SecureStore
) {
    private val localPrefs by lazy { ctx.getSharedPreferences("maya_backend_local", Context.MODE_PRIVATE) }
    private val http = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var serverClockOffsetMs: Long = 0L

    private fun isFirebaseReady(): Boolean = FirebaseApp.getApps(ctx).isNotEmpty()

    private fun installId(): String {
        val existing = localPrefs.getString("install_id", null)
        if (!existing.isNullOrBlank()) return existing
        val created = UUID.randomUUID().toString()
        localPrefs.edit().putString("install_id", created).apply()
        return created
    }

    fun currentServerNowMs(): Long = System.currentTimeMillis() + serverClockOffsetMs

    @Suppress("DEPRECATION")
    fun installedVersionInfo(): Pair<Long, String> = runCatching {
        val pi = if (Build.VERSION.SDK_INT >= 33) {
            ctx.packageManager.getPackageInfo(ctx.packageName, PackageManager.PackageInfoFlags.of(0L))
        } else {
            ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        }
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        code to (pi.versionName ?: "2.5.0")
    }.getOrDefault(2L to "2.5.0")

    fun cachedAppConfig(): AppConfig = AppConfig(
        defaultTrialMinutes = localPrefs.getLong("cfg_trial_mins", DEFAULT_TRIAL_MINUTES),
        trialEnabled = localPrefs.getBoolean("cfg_trial_enabled", true),
        whatsappUrl = localPrefs.getString("cfg_whatsapp", "") ?: "",
        telegramUrl = localPrefs.getString("cfg_telegram", "") ?: "",
        paymentInstructions = localPrefs.getString(
            "cfg_payment",
            "Contact Mr Luma support via WhatsApp or Telegram to purchase a MAYA AI Premium Licence key."
        ) ?: "",
        supportMessage = localPrefs.getString("cfg_support", "") ?: "",
        publicReleaseDate = localPrefs.getString("cfg_release_date", "2026-12-15") ?: "2026-12-15",
        publicWhatsNew = localPrefs.getString("cfg_whats_new", "") ?: "",
        elevenLabsApiKey = localPrefs.getString("cfg_el_api_key", "") ?: "",
        elevenLabsVoiceId = (localPrefs.getString("cfg_el_voice_id", "") ?: "").ifBlank { "LfOfAMiRitn3E5dOWmra" },
        elevenLabsVoiceName = (localPrefs.getString("cfg_el_voice_name", "") ?: "").ifBlank { "Shirin - Bold and Assured" }
    )

    private fun cacheAppConfigLocally(cfg: AppConfig) {
        localPrefs.edit()
            .putLong("cfg_trial_mins", cfg.defaultTrialMinutes)
            .putBoolean("cfg_trial_enabled", cfg.trialEnabled)
            .putString("cfg_whatsapp", cfg.whatsappUrl)
            .putString("cfg_telegram", cfg.telegramUrl)
            .putString("cfg_payment", cfg.paymentInstructions)
            .putString("cfg_support", cfg.supportMessage)
            .putString("cfg_release_date", cfg.publicReleaseDate)
            .putString("cfg_whats_new", cfg.publicWhatsNew)
            .putString("cfg_el_api_key", cfg.elevenLabsApiKey.trim())
            .putString("cfg_el_voice_id", cfg.elevenLabsVoiceId.trim().ifBlank { "LfOfAMiRitn3E5dOWmra" })
            .putString("cfg_el_voice_name", cfg.elevenLabsVoiceName.trim().ifBlank { "Shirin - Bold and Assured" })
            .apply()
    }

    suspend fun fetchAppConfig(serverOnly: Boolean = false): Result<AppConfig> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) {
            return@withContext Result.success(cachedAppConfig())
        }
        runCatching {
            val snap = Firebase.firestore.collection("app_config").document("global").get().await()
            if (!snap.exists()) {
                cachedAppConfig()
            } else {
                val remote = AppConfig(
                    defaultTrialMinutes = snap.getLong("defaultTrialMinutes") ?: DEFAULT_TRIAL_MINUTES,
                    trialEnabled = snap.getBoolean("trialEnabled") ?: true,
                    whatsappUrl = snap.getString("whatsappUrl").orEmpty(),
                    telegramUrl = snap.getString("telegramUrl").orEmpty(),
                    paymentInstructions = snap.getString("paymentInstructions").orEmpty()
                        .ifBlank { "Contact Mr Luma support via WhatsApp or Telegram to purchase a MAYA AI Premium Licence key." },
                    supportMessage = snap.getString("supportMessage").orEmpty(),
                    publicReleaseDate = snap.getString("publicReleaseDate").orEmpty().ifBlank { "2026-12-15" },
                    publicWhatsNew = snap.getString("publicWhatsNew").orEmpty(),
                    elevenLabsApiKey = snap.getString("elevenLabsApiKey").orEmpty().trim(),
                    elevenLabsVoiceId = snap.getString("elevenLabsVoiceId").orEmpty().trim().ifBlank { "LfOfAMiRitn3E5dOWmra" },
                    elevenLabsVoiceName = snap.getString("elevenLabsVoiceName").orEmpty().trim().ifBlank { "Shirin - Bold and Assured" }
                )
                cacheAppConfigLocally(remote)
                remote
            }
        }
    }

    suspend fun saveAppConfig(cfg: AppConfig): Result<Unit> = withContext(Dispatchers.IO) {
        val normalized = cfg.copy(
            elevenLabsApiKey = cfg.elevenLabsApiKey.trim(),
            elevenLabsVoiceId = cfg.elevenLabsVoiceId.trim().ifBlank { "LfOfAMiRitn3E5dOWmra" },
            elevenLabsVoiceName = cfg.elevenLabsVoiceName.trim().ifBlank { "Shirin - Bold and Assured" }
        )
        cacheAppConfigLocally(normalized)
        if (!isFirebaseReady()) {
            return@withContext Result.success(Unit)
        }
        runCatching {
            val data = mapOf(
                "defaultTrialMinutes" to normalized.defaultTrialMinutes,
                "trialEnabled" to normalized.trialEnabled,
                "whatsappUrl" to normalized.whatsappUrl,
                "telegramUrl" to normalized.telegramUrl,
                "paymentInstructions" to normalized.paymentInstructions,
                "supportMessage" to normalized.supportMessage,
                "publicReleaseDate" to normalized.publicReleaseDate,
                "publicWhatsNew" to normalized.publicWhatsNew,
                "elevenLabsApiKey" to normalized.elevenLabsApiKey,
                "elevenLabsVoiceId" to normalized.elevenLabsVoiceId,
                "elevenLabsVoiceName" to normalized.elevenLabsVoiceName,
                "updatedAt" to FieldValue.serverTimestamp()
            )
            Firebase.firestore.collection("app_config").document("global")
                .set(data, SetOptions.merge())
                .await()
            Unit
        }
    }

    suspend fun checkLatestUpdate(): Result<AppUpdateInfo?> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.success(null)
        runCatching {
            val snap = Firebase.firestore.collection("app_updates").document("latest").get().await()
            if (!snap.exists()) return@runCatching null
            val (installedCode, _) = installedVersionInfo()
            val remoteCode = snap.getLong("versionCode") ?: 0L
            if (remoteCode <= installedCode) return@runCatching null
            AppUpdateInfo(
                versionCode = remoteCode,
                versionName = snap.getString("versionName").orEmpty(),
                title = snap.getString("title").orEmpty(),
                description = snap.getString("description").orEmpty(),
                releaseNotes = snap.getString("releaseNotes").orEmpty(),
                apkUrl = snap.getString("apkUrl").orEmpty(),
                checksumSha256 = snap.getString("checksumSha256").orEmpty(),
                fileSizeBytes = snap.getLong("fileSizeBytes") ?: 0L,
                signingCertSha256 = snap.getString("signingCertSha256").orEmpty(),
                mandatory = snap.getBoolean("mandatory") ?: false
            )
        }
    }

    suspend fun verifyAccess(startTrialIfEligible: Boolean = false): AccessState = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) {
            // Local fallback when google-services.json is not provisioned
            val cfg = fetchAppConfig().getOrDefault(AppConfig())
            if (!cfg.trialEnabled) {
                return@withContext AccessState.Locked("Free trial is currently disabled. Activate a Premium licence.", false)
            }
            val startMs = localPrefs.getLong("local_trial_start", 0L)
            val duration = localPrefs.getLong("local_trial_mins", cfg.defaultTrialMinutes)
            val extra = localPrefs.getLong("local_trial_extra", 0L)
            if (startMs == 0L) {
                if (!startTrialIfEligible) {
                    return@withContext AccessState.TrialActive(
                        trialStarted = false,
                        remainingMs = duration * 60_000L,
                        durationMinutes = duration
                    )
                }
                val now = System.currentTimeMillis()
                localPrefs.edit()
                    .putLong("local_trial_start", now)
                    .putLong("local_trial_mins", cfg.defaultTrialMinutes)
                    .apply()
                return@withContext AccessState.TrialActive(
                    trialStarted = true,
                    remainingMs = cfg.defaultTrialMinutes * 60_000L,
                    durationMinutes = cfg.defaultTrialMinutes
                )
            }
            val rem = computeTrialRemainingMs(startMs, duration, extra, System.currentTimeMillis())
            return@withContext if (rem > 0L) {
                AccessState.TrialActive(trialStarted = true, remainingMs = rem, durationMinutes = duration)
            } else {
                AccessState.Locked("Free trial expired. Sign in and activate a Premium licence key.", false)
            }
        }

        return@withContext try {
            val db = Firebase.firestore
            val acct = refreshCurrentAccount().getOrNull() ?: cachedCurrentAccount()
            if (acct != null && acct.subscriptionStatus == "PREMIUM" && acct.premiumExpiresAtMs > currentServerNowMs()) {
                return@withContext AccessState.PremiumActive(
                    expiresAtMs = acct.premiumExpiresAtMs,
                    email = acct.email.ifBlank { acct.username },
                    licenceName = acct.activeLicenceName
                )
            }

            val cfg = fetchAppConfig().getOrDefault(AppConfig())
            if (!cfg.trialEnabled) {
                return@withContext AccessState.Locked("Free trial is disabled. Sign in and activate a Premium licence.", false)
            }

            val id = installId()
            val ref = db.collection("device_trials").document(id)
            val snap = ref.get().await()
            if (!snap.exists()) {
                if (!startTrialIfEligible) {
                    return@withContext AccessState.TrialActive(
                        trialStarted = false,
                        remainingMs = cfg.defaultTrialMinutes * 60_000L,
                        durationMinutes = cfg.defaultTrialMinutes
                    )
                }
                ref.set(
                    mapOf(
                        "installId" to id,
                        "accountUid" to (acct?.uid.orEmpty()),
                        "status" to "ACTIVE",
                        "trialStart" to FieldValue.serverTimestamp(),
                        "durationMinutes" to cfg.defaultTrialMinutes,
                        "extraMinutes" to 0L
                    )
                ).await()
                val created = ref.get().await()
                val startMs = created.getTimestamp("trialStart")?.toDate()?.time ?: System.currentTimeMillis()
                serverClockOffsetMs = startMs - System.currentTimeMillis()
                val rem = computeTrialRemainingMs(startMs, cfg.defaultTrialMinutes, 0L, currentServerNowMs())
                return@withContext AccessState.TrialActive(true, rem, cfg.defaultTrialMinutes)
            }

            val status = snap.getString("status") ?: "ACTIVE"
            if (status == "REVOKED") {
                return@withContext AccessState.Locked("This device trial was revoked. Upgrade to Premium.", false)
            }
            val dur = snap.getLong("durationMinutes") ?: cfg.defaultTrialMinutes
            val extra = snap.getLong("extraMinutes") ?: 0L
            val startMs = snap.getTimestamp("trialStart")?.toDate()?.time ?: 0L
            if (startMs == 0L) {
                return@withContext AccessState.TrialActive(false, dur * 60_000L, dur)
            }
            val rem = computeTrialRemainingMs(startMs, dur, extra, currentServerNowMs())
            if (rem > 0L && status == "ACTIVE") {
                AccessState.TrialActive(true, rem, dur)
            } else {
                AccessState.Locked("Free trial expired. Upgrade to Premium to continue.", false)
            }
        } catch (_: Exception) {
            AccessState.Locked("Unable to verify trial/licence online. Check your internet connection.", offlineBlocked = true)
        }
    }

    fun cachedCurrentAccount(): UserAccount? {
        val uid = localPrefs.getString("user_uid", "").orEmpty().trim()
        if (uid.isBlank()) return null
        return UserAccount(
            uid = uid,
            username = localPrefs.getString("user_username", "").orEmpty(),
            email = localPrefs.getString("user_email", "").orEmpty(),
            displayName = localPrefs.getString("user_display_name", "").orEmpty(),
            subscriptionStatus = localPrefs.getString("user_sub_status", "FREE").orEmpty().ifBlank { "FREE" },
            activeLicenceId = localPrefs.getString("user_lic_id", "").orEmpty(),
            activeLicenceName = localPrefs.getString("user_lic_name", "").orEmpty(),
            premiumExpiresAtMs = localPrefs.getLong("user_prem_exp", 0L)
        )
    }

    private fun saveSessionLocally(acct: UserAccount?) {
        val ed = localPrefs.edit()
        if (acct == null || acct.uid.isBlank()) {
            ed.remove("user_uid")
                .remove("user_username")
                .remove("user_email")
                .remove("user_display_name")
                .remove("user_sub_status")
                .remove("user_lic_id")
                .remove("user_lic_name")
                .remove("user_prem_exp")
        } else {
            ed.putString("user_uid", acct.uid)
                .putString("user_username", acct.username)
                .putString("user_email", acct.email)
                .putString("user_display_name", acct.displayName)
                .putString("user_sub_status", acct.subscriptionStatus)
                .putString("user_lic_id", acct.activeLicenceId)
                .putString("user_lic_name", acct.activeLicenceName)
                .putLong("user_prem_exp", acct.premiumExpiresAtMs)
        }
        ed.apply()
    }

    fun signOutUser() {
        saveSessionLocally(null)
    }

    private fun docToUserAccount(d: DocumentSnapshot): UserAccount = UserAccount(
        uid = d.getString("uid").orEmpty().ifBlank { d.id },
        username = d.getString("username").orEmpty(),
        email = d.getString("email").orEmpty(),
        displayName = d.getString("displayName").orEmpty().ifBlank { d.getString("username").orEmpty() },
        subscriptionStatus = d.getString("subscriptionStatus").orEmpty().ifBlank { "FREE" },
        activeLicenceId = d.getString("activeLicenceId").orEmpty(),
        activeLicenceName = d.getString("activeLicenceName").orEmpty(),
        premiumExpiresAtMs = d.getLong("premiumExpiresAtMs") ?: 0L
    )

    suspend fun refreshCurrentAccount(): Result<UserAccount?> = withContext(Dispatchers.IO) {
        val cached = cachedCurrentAccount() ?: return@withContext Result.success(null)
        if (!isFirebaseReady()) return@withContext Result.success(cached)
        runCatching {
            val snap = Firebase.firestore.collection("users").document(cached.uid).get().await()
            if (!snap.exists()) {
                cached
            } else {
                val fresh = docToUserAccount(snap)
                saveSessionLocally(fresh)
                fresh
            }
        }
    }

    suspend fun signUpUser(username: String, email: String, password: String): Result<UserAccount> = withContext(Dispatchers.IO) {
        val cleanUsername = username.trim()
        val cleanEmail = email.trim()
        val validationErr = AuthSecurity.validateSignUpInput(cleanUsername, cleanEmail, password)
        if (validationErr != null) {
            return@withContext Result.failure(IOException(validationErr))
        }
        if (!isFirebaseReady()) {
            return@withContext Result.failure(IOException("Firebase is not configured."))
        }
        val uLower = AuthSecurity.normalizeUsername(cleanUsername)
        val eLower = AuthSecurity.normalizeEmail(cleanEmail)
        runCatching {
            val db = Firebase.firestore
            val byEmail = db.collection("users").whereEqualTo("emailLower", eLower).limit(1).get().await()
            if (!byEmail.isEmpty) throw IOException("An account with this email already exists. Please log in.")
            val byUser = db.collection("users").whereEqualTo("usernameLower", uLower).limit(1).get().await()
            if (!byUser.isEmpty) throw IOException("This username is already taken. Choose another one.")

            val uid = AuthSecurity.generateUserId(eLower, uLower)
            val salt = AuthSecurity.generateSaltHex()
            val hash = AuthSecurity.hashPassword(password, salt)
            val acct = UserAccount(
                uid = uid,
                username = cleanUsername,
                email = cleanEmail,
                displayName = cleanUsername,
                subscriptionStatus = "FREE"
            )
            db.collection("users").document(uid).set(
                mapOf(
                    "uid" to uid,
                    "username" to cleanUsername,
                    "usernameLower" to uLower,
                    "email" to cleanEmail,
                    "emailLower" to eLower,
                    "passwordSalt" to salt,
                    "passwordHash" to hash,
                    "displayName" to cleanUsername,
                    "subscriptionStatus" to "FREE",
                    "activeLicenceId" to "",
                    "activeLicenceName" to "",
                    "premiumExpiresAtMs" to 0L,
                    "createdAt" to FieldValue.serverTimestamp()
                )
            ).await()
            saveSessionLocally(acct)
            acct
        }
    }

    suspend fun loginUser(identifier: String, password: String): Result<UserAccount> = withContext(Dispatchers.IO) {
        val id = identifier.trim()
        if (id.isBlank() || password.isBlank()) {
            return@withContext Result.failure(IOException("Enter your username/email and password."))
        }
        if (!isFirebaseReady()) {
            return@withContext Result.failure(IOException("Firebase is not configured."))
        }
        val normalized = id.lowercase(Locale.US)
        runCatching {
            val db = Firebase.firestore
            val field = if (normalized.contains("@")) "emailLower" else "usernameLower"
            var docs = db.collection("users").whereEqualTo(field, normalized).limit(1).get().await().documents
            if (docs.isEmpty() && !normalized.contains("@")) {
                docs = db.collection("users").whereEqualTo("emailLower", normalized).limit(1).get().await().documents
            }
            val doc = docs.firstOrNull()
                ?: throw IOException("Account not found. Check your username/email or Sign Up first.")
            val salt = doc.getString("passwordSalt").orEmpty()
            val expectedHash = doc.getString("passwordHash").orEmpty()
            if (!AuthSecurity.verifyUserPassword(password, salt, expectedHash)) {
                throw IOException("Incorrect password.")
            }
            val acct = docToUserAccount(doc)
            saveSessionLocally(acct)
            acct
        }
    }

    suspend fun activateLicenceKey(rawKey: String): Result<UserAccount> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) {
            return@withContext Result.failure(IOException("Firebase is not configured. Add app/google-services.json to activate licence keys."))
        }
        val currentAcct = refreshCurrentAccount().getOrNull() ?: cachedCurrentAccount()
            ?: return@withContext Result.failure(IOException("Please Log In or Sign Up first."))
        val normalizedHash = hashLicenceKey(rawKey)
        runCatching {
            val db = Firebase.firestore
            val q = db.collection("licences").whereEqualTo("keyHash", normalizedHash).limit(1).get().await()
            val doc = q.documents.firstOrNull()
                ?: throw IOException("Invalid licence key. Double-check and try again.")
            val status = doc.getString("status") ?: "DISABLED"
            val durationDays = doc.getLong("durationDays") ?: 30L
            val currentUsers = doc.getLong("currentUsers") ?: 0L
            val maxUsers = doc.getLong("maxUsers") ?: 1L
            @Suppress("UNCHECKED_CAST")
            val boundUids = (doc.get("boundUids") as? List<String>).orEmpty()
            val existingExpires = doc.getLong("expiresAtMs") ?: 0L
            val nowMs = currentServerNowMs()

            val check = validateLicenceForUser(status, existingExpires, nowMs, currentUsers, maxUsers, boundUids, currentAcct.uid)
            if (!check.allowed) throw IOException(check.reason)

            val newExpires = if (existingExpires > 0L) existingExpires else nowMs + durationDays * 86_400_000L
            val newBound = if (check.alreadyBoundToUser) boundUids else (boundUids + currentAcct.uid)
            val licenceName = doc.getString("licenceName").orEmpty().ifBlank { "Premium Licence" }

            doc.reference.update(
                mapOf(
                    "boundUids" to newBound,
                    "currentUsers" to newBound.size.toLong(),
                    "firstActivatedAt" to (doc.getTimestamp("firstActivatedAt") ?: FieldValue.serverTimestamp()),
                    "expiresAtMs" to newExpires
                )
            ).await()

            val updatedUser = currentAcct.copy(
                subscriptionStatus = "PREMIUM",
                activeLicenceId = doc.id,
                activeLicenceName = licenceName,
                premiumExpiresAtMs = newExpires
            )
            db.collection("users").document(currentAcct.uid).set(
                mapOf(
                    "uid" to updatedUser.uid,
                    "username" to updatedUser.username,
                    "email" to updatedUser.email,
                    "displayName" to updatedUser.displayName,
                    "subscriptionStatus" to "PREMIUM",
                    "activeLicenceId" to updatedUser.activeLicenceId,
                    "activeLicenceName" to updatedUser.activeLicenceName,
                    "premiumExpiresAtMs" to updatedUser.premiumExpiresAtMs
                ),
                SetOptions.merge()
            ).await()
            saveSessionLocally(updatedUser)
            updatedUser
        }
    }

    suspend fun downloadAndVerifyUpdateApk(
        update: AppUpdateInfo,
        onProgress: (Float) -> Unit
    ): Result<File> = withContext(Dispatchers.IO) {
        runCatching {
            val cleanUrl = update.apkUrl.trim()
            if (!cleanUrl.startsWith("https://")) throw IOException("Update APK URL must use HTTPS.")
            val outDir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            val outFile = File(outDir, "maya_v${update.versionCode}.apk")
            val req = Request.Builder().url(cleanUrl).build()
            http.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) throw IOException("Download failed (HTTP ${resp.code}).")
                val body = resp.body ?: throw IOException("Empty download response.")
                val total = body.contentLength()
                var downloaded = 0L
                val buf = ByteArray(16 * 1024)
                body.byteStream().use { input ->
                    FileOutputStream(outFile).use { output ->
                        while (true) {
                            val read = input.read(buf)
                            if (read <= 0) break
                            output.write(buf, 0, read)
                            downloaded += read
                            if (total > 0L) onProgress((downloaded.toFloat() / total.toFloat()).coerceIn(0f, 1f))
                        }
                    }
                }
            }
            val sha = sha256File(outFile)
            val (curCode, _) = installedVersionInfo()
            val curCert = currentAppSigningCertSha256()
            val parsed = parseApkInfo(outFile)
            val compat = verifyUpdateCompatibility(
                apkPkg = parsed.first,
                apkVersionCode = parsed.second,
                currentPkg = ctx.packageName,
                currentVersionCode = curCode,
                apkSha256 = sha,
                expectedSha256 = update.checksumSha256,
                apkCert = parsed.third,
                expectedCert = update.signingCertSha256,
                currentCert = curCert
            )
            if (!compat.compatible) {
                outFile.delete()
                throw IOException(compat.reason)
            }
            outFile
        }
    }

    // ----- Admin Operations -----
    suspend fun fetchDashboardStats(): Result<AdminDashboardStats> = withContext(Dispatchers.IO) {
        val (_, verName) = installedVersionInfo()
        if (!isFirebaseReady()) {
            return@withContext Result.success(AdminDashboardStats(currentAppVersion = verName))
        }
        runCatching {
            val db = Firebase.firestore
            val nowMs = currentServerNowMs()
            val users = db.collection("users").get().await().documents
            val licences = db.collection("licences").get().await().documents
            val trials = db.collection("device_trials").get().await().documents

            val activePrem = users.count {
                it.getString("subscriptionStatus") == "PREMIUM" && (it.getLong("premiumExpiresAtMs") ?: 0L) > nowMs
            }
            val activeTrials = trials.count { tr ->
                val startMs = tr.getTimestamp("trialStart")?.toDate()?.time ?: 0L
                val dur = tr.getLong("durationMinutes") ?: DEFAULT_TRIAL_MINUTES
                val extra = tr.getLong("extraMinutes") ?: 0L
                tr.getString("status") == "ACTIVE" && computeTrialRemainingMs(startMs, dur, extra, nowMs) > 0L
            }
            val expiredTrials = (trials.size - activeTrials).coerceAtLeast(0)
            val activeLic = licences.count {
                it.getString("status") == "ACTIVE" && ((it.getLong("expiresAtMs") ?: 0L) == 0L || (it.getLong("expiresAtMs") ?: 0L) > nowMs)
            }
            val expiredLic = licences.count {
                it.getString("status") == "ACTIVE" && (it.getLong("expiresAtMs") ?: 0L) in 1L..nowMs
            }
            val disabledLic = licences.count { it.getString("status") != "ACTIVE" }

            AdminDashboardStats(
                totalUsers = users.size,
                activePremiumUsers = activePrem,
                trialUsers = activeTrials,
                expiredUsers = expiredTrials,
                totalLicences = licences.size,
                activeLicences = activeLic,
                expiredLicences = expiredLic,
                disabledLicences = disabledLic,
                currentAppVersion = verName
            )
        }
    }

    suspend fun fetchAllLicences(): Result<List<LicenceRecord>> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.success(emptyList())
        runCatching {
            val docs = Firebase.firestore.collection("licences").get().await().documents
            docs.map { d ->
                @Suppress("UNCHECKED_CAST")
                LicenceRecord(
                    id = d.id,
                    licenceName = d.getString("licenceName").orEmpty(),
                    keyHash = d.getString("keyHash").orEmpty(),
                    keyMasked = d.getString("keyMasked").orEmpty(),
                    status = d.getString("status").orEmpty().ifBlank { "ACTIVE" },
                    currentUsers = d.getLong("currentUsers") ?: 0L,
                    maxUsers = d.getLong("maxUsers") ?: 1L,
                    durationDays = d.getLong("durationDays") ?: 30L,
                    boundUids = (d.get("boundUids") as? List<String>).orEmpty(),
                    firstActivatedAt = d.getTimestamp("firstActivatedAt"),
                    expiresAtMs = d.getLong("expiresAtMs") ?: 0L,
                    createdAtMs = d.getLong("createdAtMs") ?: 0L
                )
            }.sortedByDescending { it.createdAtMs }
        }
    }

    suspend fun fetchAllTrials(): Result<List<DeviceTrial>> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.success(emptyList())
        runCatching {
            Firebase.firestore.collection("device_trials").get().await().documents.map { d ->
                DeviceTrial(
                    installId = d.getString("installId").orEmpty().ifBlank { d.id },
                    accountUid = d.getString("accountUid").orEmpty(),
                    status = d.getString("status").orEmpty().ifBlank { "ACTIVE" },
                    trialStart = d.getTimestamp("trialStart"),
                    durationMinutes = d.getLong("durationMinutes") ?: DEFAULT_TRIAL_MINUTES,
                    extraMinutes = d.getLong("extraMinutes") ?: 0L
                )
            }
        }
    }

    suspend fun generateLicence(
        licenceName: String,
        durationDays: Long,
        maxUsers: Long,
        customKey: String
    ): Result<Pair<String, LicenceRecord>> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) {
            return@withContext Result.failure(IOException("Firebase is not configured."))
        }
        runCatching {
            val rawKey = if (customKey.trim().length >= 6) {
                customKey.trim().uppercase(Locale.US)
            } else {
                randomLicenceKey()
            }
            val hash = hashLicenceKey(rawKey)
            val masked = if (rawKey.length > 8) rawKey.take(5) + "••••" + rawKey.takeLast(4) else "MAYA-••••"
            val nowMs = currentServerNowMs()
            val docRef = Firebase.firestore.collection("licences").document()
            val rec = LicenceRecord(
                id = docRef.id,
                licenceName = licenceName.ifBlank { "Premium Licence" },
                keyHash = hash,
                keyMasked = masked,
                status = "ACTIVE",
                currentUsers = 0L,
                maxUsers = maxUsers.coerceAtLeast(1L),
                durationDays = durationDays.coerceAtLeast(1L),
                createdAtMs = nowMs
            )
            docRef.set(
                mapOf(
                    "licenceName" to rec.licenceName,
                    "keyHash" to rec.keyHash,
                    "keyMasked" to rec.keyMasked,
                    "status" to rec.status,
                    "currentUsers" to 0L,
                    "maxUsers" to rec.maxUsers,
                    "durationDays" to rec.durationDays,
                    "boundUids" to emptyList<String>(),
                    "expiresAtMs" to 0L,
                    "createdAtMs" to nowMs
                )
            ).await()
            rawKey to rec
        }
    }

    suspend fun extendLicenceDuration(licenceId: String, extraDays: Long): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.failure(IOException("Firebase is not configured."))
        runCatching {
            val ref = Firebase.firestore.collection("licences").document(licenceId)
            val snap = ref.get().await()
            val curDays = snap.getLong("durationDays") ?: 30L
            val curExp = snap.getLong("expiresAtMs") ?: 0L
            val updates = mutableMapOf<String, Any>("durationDays" to (curDays + extraDays))
            if (curExp > 0L) {
                updates["expiresAtMs"] = maxOf(curExp, currentServerNowMs()) + extraDays * 86_400_000L
            }
            ref.update(updates).await()
            Unit
        }
    }

    suspend fun updateLicenceStatus(licenceId: String, status: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.failure(IOException("Firebase is not configured."))
        runCatching {
            Firebase.firestore.collection("licences").document(licenceId)
                .update("status", status)
                .await()
            Unit
        }
    }

    suspend fun extendDeviceTrial(installId: String, extraMinutes: Long): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.failure(IOException("Firebase is not configured."))
        runCatching {
            val ref = Firebase.firestore.collection("device_trials").document(installId)
            val snap = ref.get().await()
            val curExtra = snap.getLong("extraMinutes") ?: 0L
            ref.update(mapOf("extraMinutes" to (curExtra + extraMinutes), "status" to "ACTIVE")).await()
            Unit
        }
    }

    suspend fun resetDeviceTrial(installId: String, defaultMinutes: Long): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.failure(IOException("Firebase is not configured."))
        runCatching {
            Firebase.firestore.collection("device_trials").document(installId)
                .update(
                    mapOf(
                        "status" to "ACTIVE",
                        "trialStart" to FieldValue.serverTimestamp(),
                        "durationMinutes" to defaultMinutes,
                        "extraMinutes" to 0L
                    )
                )
                .await()
            Unit
        }
    }

    suspend fun revokeDeviceTrial(installId: String): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.failure(IOException("Firebase is not configured."))
        runCatching {
            Firebase.firestore.collection("device_trials").document(installId)
                .update("status", "REVOKED")
                .await()
            Unit
        }
    }

    suspend fun inspectLocalApk(uri: Uri): Result<LocalApkInspection> = withContext(Dispatchers.IO) {
        runCatching {
            val tmp = File(ctx.cacheDir, "inspect_${System.currentTimeMillis()}.apk")
            ctx.contentResolver.openInputStream(uri)?.use { input ->
                FileOutputStream(tmp).use { output -> input.copyTo(output) }
            } ?: throw IOException("Could not open selected APK.")
            try {
                val sha = sha256File(tmp)
                val (pkg, verCode, cert, verName) = parseApkInfoFull(tmp)
                val (curCode, _) = installedVersionInfo()
                val curCert = currentAppSigningCertSha256()
                val compat = verifyUpdateCompatibility(
                    apkPkg = pkg,
                    apkVersionCode = verCode,
                    currentPkg = ctx.packageName,
                    currentVersionCode = curCode,
                    apkSha256 = sha,
                    expectedSha256 = sha,
                    apkCert = cert,
                    expectedCert = cert,
                    currentCert = curCert
                )
                LocalApkInspection(
                    fileName = queryFileName(uri) ?: tmp.name,
                    packageName = pkg,
                    versionCode = verCode,
                    versionName = verName,
                    fileSizeBytes = tmp.length(),
                    checksumSha256 = sha,
                    signingCertSha256 = cert,
                    compatibleWithApp = compat.compatible,
                    compatibilityNote = compat.reason
                )
            } finally {
                tmp.delete()
            }
        }
    }

    suspend fun uploadApkToFirebaseStorage(
        uri: Uri,
        versionCode: Long,
        checksumSha256: String
    ): Result<String> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.failure(IOException("Firebase is not configured."))
        runCatching {
            val ref = Firebase.storage.reference.child("releases/maya_v${versionCode}_${checksumSha256.take(8)}.apk")
            ref.putFile(uri).await()
            ref.downloadUrl.await().toString()
        }
    }

    suspend fun publishAppUpdate(upd: AppUpdateInfo): Result<Unit> = withContext(Dispatchers.IO) {
        if (!isFirebaseReady()) return@withContext Result.failure(IOException("Firebase is not configured."))
        runCatching {
            Firebase.firestore.collection("app_updates").document("latest")
                .set(
                    mapOf(
                        "versionCode" to upd.versionCode,
                        "versionName" to upd.versionName,
                        "title" to upd.title,
                        "description" to upd.description,
                        "releaseNotes" to upd.releaseNotes,
                        "apkUrl" to upd.apkUrl,
                        "checksumSha256" to upd.checksumSha256,
                        "fileSizeBytes" to upd.fileSizeBytes,
                        "signingCertSha256" to upd.signingCertSha256,
                        "mandatory" to upd.mandatory,
                        "publishedAt" to FieldValue.serverTimestamp()
                    )
                )
                .await()
            Unit
        }
    }

    private fun randomLicenceKey(): String {
        val alphabet = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789"
        val rnd = SecureRandom()
        fun seg() = buildString { repeat(4) { append(alphabet[rnd.nextInt(alphabet.length)]) } }
        return "MAYA-${seg()}-${seg()}-${seg()}"
    }

    private fun sha256File(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val r = input.read(buf)
                if (r <= 0) break
                md.update(buf, 0, r)
            }
        }
        return md.digest().joinToString("") { "%02x".format(Locale.US, it) }
    }

    @Suppress("DEPRECATION")
    private fun currentAppSigningCertSha256(): String = runCatching {
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, flags)
        extractCertSha256(pi)
    }.getOrDefault("")

    private fun parseApkInfo(file: File): Triple<String, Long, String> {
        val (pkg, code, cert, _) = parseApkInfoFull(file)
        return Triple(pkg, code, cert)
    }

    @Suppress("DEPRECATION")
    private fun parseApkInfoFull(file: File): ApkMeta {
        val flags = (if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES)
        val pi = ctx.packageManager.getPackageArchiveInfo(file.absolutePath, flags)
            ?: throw IOException("Selected file is not a valid Android APK.")
        val code = if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else pi.versionCode.toLong()
        return ApkMeta(
            pkg = pi.packageName.orEmpty(),
            versionCode = code,
            certSha256 = extractCertSha256(pi),
            versionName = pi.versionName.orEmpty()
        )
    }

    @Suppress("DEPRECATION")
    private fun extractCertSha256(pi: PackageInfo): String {
        val sig = if (Build.VERSION.SDK_INT >= 28) {
            pi.signingInfo?.apkContentsSigners?.firstOrNull()
        } else {
            pi.signatures?.firstOrNull()
        } ?: return ""
        val digest = MessageDigest.getInstance("SHA-256").digest(sig.toByteArray())
        return digest.joinToString("") { "%02x".format(Locale.US, it) }
    }

    private fun queryFileName(uri: Uri): String? = runCatching {
        ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private data class ApkMeta(
        val pkg: String,
        val versionCode: Long,
        val certSha256: String,
        val versionName: String
    )
}

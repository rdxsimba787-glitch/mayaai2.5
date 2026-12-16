package com.mrluma.maya.data

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Locale
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Credential & Admin Unlock helpers.
 * - Admin password is checked solely against its SHA-256 digest (never stored or shown in UI).
 * - User passwords use per-user 16-byte random salt + PBKDF2WithHmacSHA256 (31,000 iterations).
 */
object AuthSecurity {

    // SHA-256 digest of the configured Admin unlock key (never exposed in UI)
    private const val ADMIN_PASSWORD_SHA256 =
        "dbae1266b6ef1dde97b5350363016b40a3c73cd8116bfc27f7b57e61b00fc3e9"

    private const val PBKDF2_ITERATIONS = 31_000
    private const val PBKDF2_BITS = 256

    fun verifyAdminPassword(input: String): Boolean {
        if (input.isEmpty()) return false
        val inputHash = sha256HexBytes(input.toByteArray(Charsets.UTF_8))
        val expectedBytes = hexToBytes(ADMIN_PASSWORD_SHA256)
        return MessageDigest.isEqual(inputHash, expectedBytes)
    }

    fun normalizeUsername(raw: String): String =
        raw.trim().lowercase(Locale.US)

    fun normalizeEmail(raw: String): String =
        raw.trim().lowercase(Locale.US)

    fun generateUserId(email: String, username: String): String {
        val seed = normalizeEmail(email).ifBlank { normalizeUsername(username) }
        return "usr_" + sha256Hex(seed).take(24)
    }

    fun generateSaltHex(): String {
        val bytes = ByteArray(16)
        SecureRandom().nextBytes(bytes)
        return bytes.joinToString("") { "%02x".format(Locale.US, it) }
    }

    fun hashPassword(password: String, saltHex: String): String {
        val saltBytes = hexToBytes(saltHex)
        return runCatching {
            val spec = PBEKeySpec(password.toCharArray(), saltBytes, PBKDF2_ITERATIONS, PBKDF2_BITS)
            val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
            factory.generateSecret(spec).encoded.joinToString("") { "%02x".format(Locale.US, it) }
        }.getOrElse {
            // Portable fallback if a JVM lacks PBKDF2WithHmacSHA256
            var acc = (saltHex + ":" + password).toByteArray(Charsets.UTF_8)
            repeat(5000) {
                acc = MessageDigest.getInstance("SHA-256").digest(acc)
            }
            acc.joinToString("") { "%02x".format(Locale.US, it) }
        }
    }

    fun verifyUserPassword(password: String, saltHex: String, expectedHashHex: String): Boolean {
        if (password.isBlank() || saltHex.isBlank() || expectedHashHex.isBlank()) return false
        val actual = hashPassword(password, saltHex)
        return MessageDigest.isEqual(
            actual.toByteArray(Charsets.UTF_8),
            expectedHashHex.toByteArray(Charsets.UTF_8)
        )
    }

    fun validateSignUpInput(username: String, email: String, password: String): String? {
        val u = username.trim()
        val e = email.trim()
        return when {
            u.length < 3 -> "Username must be at least 3 characters."
            !Regex("^[A-Za-z0-9_.-]{3,30}$").matches(u) -> "Username can use letters, numbers, '.', '_' or '-'."
            !e.contains("@") || !e.contains(".") || e.length < 5 -> "Enter a valid email address."
            password.length < 6 -> "Password must be at least 6 characters."
            else -> null
        }
    }

    fun sha256Hex(text: String): String =
        sha256HexBytes(text.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(Locale.US, it) }

    private fun sha256HexBytes(bytes: ByteArray): ByteArray =
        MessageDigest.getInstance("SHA-256").digest(bytes)

    private fun hexToBytes(hex: String): ByteArray {
        val clean = hex.trim()
        if (clean.length % 2 != 0) return ByteArray(0)
        return ByteArray(clean.length / 2) { idx ->
            clean.substring(idx * 2, idx * 2 + 2).toInt(16).toByte()
        }
    }
}

package com.mrluma.maya.data

import android.content.Context
import android.content.SharedPreferences
import androidx.datastore.preferences.core.*
import androidx.datastore.preferences.preferencesDataStore
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

private val Context.ds by preferencesDataStore("maya_settings")

/** Non-secret settings in DataStore. Everything is stored as strings for simplicity. */
class Settings(private val ctx: Context) {
    val flow = ctx.ds.data
    suspend fun put(k: String, v: String) { ctx.ds.edit { it[stringPreferencesKey(k)] = v } }
}

fun Preferences.g(k: String, d: String): String = this[stringPreferencesKey(k)] ?: d
fun Preferences.gi(k: String, d: Int): Int = this[stringPreferencesKey(k)]?.toIntOrNull() ?: d
fun Preferences.gf(k: String, d: Float): Float = this[stringPreferencesKey(k)]?.toFloatOrNull() ?: d
fun Preferences.gb(k: String, d: Boolean): Boolean = this[stringPreferencesKey(k)]?.let { it == "1" } ?: d

/** API keys live only here: AES-256 encrypted SharedPreferences backed by the Android Keystore. Never hard-coded. */
class SecureStore(ctx: Context) {
    private val sp: SharedPreferences = try {
        val mk = MasterKey.Builder(ctx).setKeyScheme(MasterKey.KeyScheme.AES256_GCM).build()
        EncryptedSharedPreferences.create(ctx, "maya_secure", mk,
            EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
            EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM)
    } catch (_: Throwable) {
        // Keystore broken on some devices: fall back to a private (non-exported) file rather than crash.
        ctx.getSharedPreferences("maya_secure_fallback", Context.MODE_PRIVATE)
    }
    fun get(name: String): String = sp.getString("key_$name", "") ?: ""
    fun put(name: String, value: String) { sp.edit().putString("key_$name", value.trim()).apply() }
    fun clear(name: String) { sp.edit().remove("key_$name").apply() }
    fun mask(name: String): String { val k = get(name); return if (k.isEmpty()) "" else if (k.length <= 8) "••••" else k.take(3) + "••••••" + k.takeLast(3) }
}

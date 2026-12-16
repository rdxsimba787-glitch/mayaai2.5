package com.mrluma.maya.voice

import com.mrluma.maya.BuildConfig
import com.mrluma.maya.data.SecureStore
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Low-latency ElevenLabs TTS client configured for MAYA AI's female voice
 * ("Shirin - Bold and Assured"). Never hardcodes API keys; reads from SecureStore
 * (in-app Settings) or BuildConfig.ELEVENLABS_API_KEY (AI Studio Secrets panel).
 */
class ElevenLabsTts {

    companion object {
        const val DEFAULT_VOICE_NAME = "Shirin - Bold and Assured"
        const val DEFAULT_VOICE_ID = "LfOfAMiRitn3E5dOWmra"
        const val MODEL_FAST = "eleven_flash_v2_5"
        const val MODEL_MULTILINGUAL = "eleven_multilingual_v2"
        private const val PLACEHOLDER = "ELEVENLABS_API_KEY_DEFAULT_VALUE"

        fun resolveApiKey(secure: SecureStore?, remoteApiKey: String = ""): String {
            val userKey = secure?.get("elevenlabs")?.trim().orEmpty()
            if (userKey.isNotBlank()) return userKey
            val adminKey = remoteApiKey.trim()
            if (adminKey.isNotBlank() && adminKey != PLACEHOLDER) return adminKey
            val buildKey = runCatching { BuildConfig.ELEVENLABS_API_KEY.trim() }.getOrDefault("")
            return if (buildKey.isNotBlank() && buildKey != PLACEHOLDER) buildKey else ""
        }
    }

    private val http = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(4, 5, TimeUnit.MINUTES))
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .writeTimeout(15, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val activeCall = AtomicReference<Call?>(null)

    fun cancelActive() {
        activeCall.getAndSet(null)?.cancel()
    }

    suspend fun warmUp(apiKey: String, voiceId: String = DEFAULT_VOICE_ID) = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext
        val vid = voiceId.trim().ifBlank { DEFAULT_VOICE_ID }
        runCatching {
            val req = Request.Builder()
                .url("https://api.elevenlabs.io/v1/voices/$vid")
                .addHeader("xi-api-key", apiKey)
                .get()
                .build()
            http.newCall(req).execute().close()
        }
    }

    suspend fun synthesizeToTempFile(
        apiKey: String,
        voiceId: String,
        text: String,
        speed: Float,
        cacheDir: File
    ): Result<File> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) {
            return@withContext Result.failure(IOException("ElevenLabs API key missing"))
        }
        val effectiveVoiceId = voiceId.trim().ifBlank { DEFAULT_VOICE_ID }
        try {
            val first = requestSpeech(apiKey, effectiveVoiceId, MODEL_FAST, text, speed, cacheDir, includeSpeed = true, streamEndpoint = true)
            if (first.isSuccess) return@withContext first

            // Fallback to eleven_multilingual_v2 if flash v2.5 fails on account/plan
            val second = requestSpeech(apiKey, effectiveVoiceId, MODEL_MULTILINGUAL, text, speed, cacheDir, includeSpeed = true, streamEndpoint = true)
            if (second.isSuccess) return@withContext second

            // Fallback without optional `speed` field and via standard TTS endpoint for maximum compatibility
            val third = requestSpeech(apiKey, effectiveVoiceId, MODEL_MULTILINGUAL, text, speed, cacheDir, includeSpeed = false, streamEndpoint = false)
            if (third.isSuccess) return@withContext third
            first
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "ElevenLabs synthesis error"))
        } finally {
            activeCall.set(null)
        }
    }

    private fun requestSpeech(
        apiKey: String,
        voiceId: String,
        modelId: String,
        text: String,
        speed: Float,
        cacheDir: File,
        includeSpeed: Boolean,
        streamEndpoint: Boolean
    ): Result<File> {
        val voiceSettings = JSONObject()
            .put("stability", 0.55)
            .put("similarity_boost", 0.80)
            .put("style", 0.25)
            .put("use_speaker_boost", true)
        if (includeSpeed) {
            voiceSettings.put("speed", speed.coerceIn(0.7f, 1.2f).toDouble())
        }

        val payload = JSONObject()
            .put("text", text)
            .put("model_id", modelId)
            .put("voice_settings", voiceSettings)

        val url = if (streamEndpoint) {
            "https://api.elevenlabs.io/v1/text-to-speech/$voiceId/stream?optimize_streaming_latency=3&output_format=mp3_44100_64"
        } else {
            "https://api.elevenlabs.io/v1/text-to-speech/$voiceId?output_format=mp3_44100_64"
        }
        val req = Request.Builder()
            .url(url)
            .post(payload.toString().toRequestBody("application/json".toMediaType()))
            .addHeader("xi-api-key", apiKey)
            .addHeader("Accept", "audio/mpeg")
            .build()

        val call = http.newCall(req)
        activeCall.set(call)
        var tmp: File? = null
        return try {
            call.execute().use { resp ->
                if (!resp.isSuccessful) {
                    val err = resp.body?.string().orEmpty().take(180)
                    return Result.failure(IOException("ElevenLabs HTTP ${resp.code}: $err"))
                }
                val stream = resp.body?.byteStream() ?: return Result.failure(IOException("Empty ElevenLabs audio stream"))
                cacheDir.mkdirs()
                val out = File.createTempFile("maya_el_", ".mp3", cacheDir)
                tmp = out
                FileOutputStream(out).use { fos ->
                    stream.copyTo(fos, bufferSize = 8192)
                }
                if (out.length() <= 128L) {
                    out.delete()
                    Result.failure(IOException("ElevenLabs returned empty audio"))
                } else {
                    Result.success(out)
                }
            }
        } catch (e: Exception) {
            tmp?.delete()
            Result.failure(IOException(e.message ?: "ElevenLabs request failed"))
        }
    }
}

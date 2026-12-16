package com.mrluma.maya.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.withContext
import okhttp3.Call
import okhttp3.ConnectionPool
import okhttp3.Dispatcher
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Production AI client for Google Gemini (REST + SSE streaming), OpenRouter, and OpenAI-compatible endpoints.
 * Features connection pooling + pre-warm, retry with exponential backoff, automatic Gemini fallback models,
 * streaming-to-unary fallback, and zero hardcoded API keys.
 */
class AiClient {
    private val http = OkHttpClient.Builder()
        .connectionPool(ConnectionPool(6, 5, TimeUnit.MINUTES))
        .dispatcher(Dispatcher().apply {
            maxRequests = 32
            maxRequestsPerHost = 8
        })
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(30, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    private val activeStreamCall = AtomicReference<Call?>(null)

    /** Time-to-first-token (for streaming) or total latency (for unary) in milliseconds. */
    val lastLatencyMs = MutableStateFlow<Long?>(null)

    @Volatile
    private var cachedGeminiVerification: Pair<String, GeminiVerification>? = null
    @Volatile
    private var cachedGeminiAt: Long = 0L

    private class HttpStatusException(val code: Int, message: String) : IOException(message)

    data class Cfg(
        val provider: String,
        val key: String,
        val model: String,
        val base: String,
        val responseMode: String = "fast"
    )

    data class Turn(val role: String, val text: String) // role: "user" | "assistant"

    data class GeminiModelInfo(
        val id: String,
        val displayName: String,
        val description: String
    )

    data class GeminiVerification(
        val requestedName: String,
        val requestedModelId: String,
        val requestedAvailable: Boolean,
        val recommendedDefaultId: String?,
        val availableModels: List<GeminiModelInfo>,
        val statusMessage: String
    )

    data class UpdateManifest(
        val latestVersion: String,
        val releaseDate: String,
        val notes: String,
        val downloadUrl: String
    )

    fun cancelActiveStream() {
        activeStreamCall.getAndSet(null)?.cancel()
    }

    /** Pre-warms DNS + TLS + HTTP/2 connection pool so the first AI voice/chat turn has minimal handshake latency. */
    suspend fun warmUp(provider: String = "gemini", apiKey: String = "") = withContext(Dispatchers.IO) {
        if (provider != "gemini") return@withContext
        runCatching {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=1")
                .apply { if (apiKey.isNotBlank()) addHeader("x-goog-api-key", apiKey) }
                .head()
                .build()
            http.newCall(req).execute().close()
        }
    }

    suspend fun chat(cfg: Cfg, system: String, turns: List<Turn>, imageB64: String? = null): Result<String> =
        withContext(Dispatchers.IO) {
            val startedAt = System.currentTimeMillis()
            try {
                if (cfg.key.isBlank()) throw IOException("No API key for ${cfg.provider}. Add it in Settings → API Key.")
                if (cfg.model.isBlank()) throw IOException("No model selected. Choose one in Settings → AI Model.")
                val out = if (cfg.provider == "gemini") {
                    geminiWithRetryAndFallback(cfg, system, turns, imageB64)
                } else {
                    withRetry { openAiStyle(cfg, system, turns, imageB64) }
                }
                lastLatencyMs.value = System.currentTimeMillis() - startedAt
                Result.success(out)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Result.failure(IOException(e.message ?: e.javaClass.simpleName))
            }
        }

    /** True SSE streaming chat with retry/fallback before first byte. Cancels any prior in-flight stream. */
    suspend fun chatStream(
        cfg: Cfg,
        system: String,
        turns: List<Turn>,
        imageB64: String? = null,
        onDelta: suspend (delta: String, full: String) -> Unit
    ): Result<String> = withContext(Dispatchers.IO) {
        cancelActiveStream()
        val startedAt = System.currentTimeMillis()
        try {
            if (cfg.key.isBlank()) throw IOException("No API key for ${cfg.provider}. Add it in Settings → API Key.")
            if (cfg.model.isBlank()) throw IOException("No model selected. Choose one in Settings → AI Model.")
            val full = if (cfg.provider == "gemini") {
                geminiStreamWithRetryAndFallback(cfg, system, turns, imageB64, startedAt, onDelta)
            } else {
                openAiStyleStream(cfg, system, turns, imageB64, startedAt, onDelta)
            }
            Result.success(full)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: e.javaClass.simpleName))
        } finally {
            activeStreamCall.set(null)
        }
    }

    private fun geminiCandidateModels(primary: String): List<String> {
        val clean = primary.trim()
        val fallbacks = listOf("gemini-2.5-flash", "gemini-2.0-flash")
        return (listOf(clean) + fallbacks).distinct().filter { it.isNotBlank() }
    }

    private fun isRetryable(e: Throwable): Boolean = when (e) {
        is HttpStatusException -> e.code == 429 || e.code in 500..599
        is SocketTimeoutException, is ConnectException -> true
        else -> false
    }

    private fun shouldTryFallbackModel(e: Throwable): Boolean =
        e is HttpStatusException && (e.code == 404 || e.code == 429 || e.code in 500..599)

    private suspend fun <T> withRetry(maxAttempts: Int = 3, block: suspend (attempt: Int) -> T): T {
        var lastErr: Throwable? = null
        for (attempt in 0 until maxAttempts) {
            currentCoroutineContext().ensureActive()
            try {
                return block(attempt)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastErr = e
                if (attempt == maxAttempts - 1 || !isRetryable(e)) throw e
                val jitter = (0..180).random().toLong()
                delay(420L * (1 shl attempt) + jitter)
            }
        }
        throw lastErr ?: IOException("Request failed")
    }

    private suspend fun geminiWithRetryAndFallback(
        cfg: Cfg,
        system: String,
        turns: List<Turn>,
        img: String?
    ): String {
        var lastError: Throwable? = null
        for (modelId in geminiCandidateModels(cfg.model)) {
            val candidateCfg = cfg.copy(model = modelId)
            try {
                return withRetry {
                    try {
                        gemini(candidateCfg, system, turns, img, allowZeroThinking = true)
                    } catch (e: HttpStatusException) {
                        if (e.code == 400 && candidateCfg.responseMode == "fast") {
                            gemini(candidateCfg, system, turns, img, allowZeroThinking = false)
                        } else throw e
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                lastError = e
                if (!shouldTryFallbackModel(e)) throw e
            }
        }
        throw lastError ?: IOException("Gemini request failed")
    }

    private suspend fun geminiStreamWithRetryAndFallback(
        cfg: Cfg,
        system: String,
        turns: List<Turn>,
        img: String?,
        startedAt: Long,
        onDelta: suspend (String, String) -> Unit
    ): String {
        var lastError: Throwable? = null
        for (modelId in geminiCandidateModels(cfg.model)) {
            val candidateCfg = cfg.copy(model = modelId)
            var streamedAnyToken = false
            try {
                return withRetry(maxAttempts = 2) {
                    try {
                        geminiStream(candidateCfg, system, turns, img, allowZeroThinking = true) { delta, full ->
                            if (!streamedAnyToken) {
                                streamedAnyToken = true
                                lastLatencyMs.value = System.currentTimeMillis() - startedAt
                            }
                            onDelta(delta, full)
                        }
                    } catch (e: HttpStatusException) {
                        if (!streamedAnyToken && e.code == 400 && candidateCfg.responseMode == "fast") {
                            geminiStream(candidateCfg, system, turns, img, allowZeroThinking = false) { delta, full ->
                                if (!streamedAnyToken) {
                                    streamedAnyToken = true
                                    lastLatencyMs.value = System.currentTimeMillis() - startedAt
                                }
                                onDelta(delta, full)
                            }
                        } else throw e
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                if (streamedAnyToken) throw e
                lastError = e
                // If SSE stream failed before first token, try unary generateContent on this model before moving to fallback
                if (!shouldTryFallbackModel(e)) {
                    val unary = runCatching { gemini(candidateCfg, system, turns, img, allowZeroThinking = false) }.getOrNull()
                    if (!unary.isNullOrBlank()) {
                        lastLatencyMs.value = System.currentTimeMillis() - startedAt
                        onDelta(unary, unary)
                        return unary
                    }
                    throw e
                }
            }
        }
        throw lastError ?: IOException("Gemini streaming failed")
    }

    private fun geminiPayload(
        cfg: Cfg,
        system: String,
        turns: List<Turn>,
        img: String?,
        allowZeroThinking: Boolean = true
    ): JSONObject {
        val contents = JSONArray()
        turns.forEachIndexed { i, t ->
            val parts = JSONArray().put(JSONObject().put("text", t.text))
            if (img != null && i == turns.lastIndex && t.role == "user") {
                parts.put(JSONObject().put("inline_data", JSONObject().put("mime_type", "image/jpeg").put("data", img)))
            }
            contents.put(JSONObject().put("role", if (t.role == "user") "user" else "model").put("parts", parts))
        }
        val genCfg = JSONObject().apply {
            when (cfg.responseMode) {
                "fast" -> {
                    put("temperature", 0.65)
                    put("maxOutputTokens", 512)
                    if (allowZeroThinking && cfg.model.contains("2.5", ignoreCase = true)) {
                        put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
                    }
                }
                "detailed" -> { put("temperature", 0.75); put("maxOutputTokens", 2048) }
                else -> { put("temperature", 0.7); put("maxOutputTokens", 1024) }
            }
        }
        return JSONObject()
            .put("contents", contents)
            .put("systemInstruction", JSONObject().put("parts", JSONArray().put(JSONObject().put("text", system))))
            .put("generationConfig", genCfg)
    }

    private fun gemini(cfg: Cfg, system: String, turns: List<Turn>, img: String?, allowZeroThinking: Boolean = true): String {
        val body = geminiPayload(cfg, system, turns, img, allowZeroThinking)
        val res = post(
            "https://generativelanguage.googleapis.com/v1beta/models/${cfg.model}:generateContent",
            body,
            mapOf("x-goog-api-key" to cfg.key)
        )
        val parts = JSONObject(res).optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")
            ?: throw IOException("Empty answer (the request may have been blocked by the safety filter).")
        return buildString { for (i in 0 until parts.length()) append(parts.getJSONObject(i).optString("text")) }.trim()
    }

    private suspend fun geminiStream(
        cfg: Cfg,
        system: String,
        turns: List<Turn>,
        img: String?,
        allowZeroThinking: Boolean = true,
        onDelta: suspend (String, String) -> Unit
    ): String {
        val body = geminiPayload(cfg, system, turns, img, allowZeroThinking)
        val url = "https://generativelanguage.googleapis.com/v1beta/models/${cfg.model}:streamGenerateContent?alt=sse"
        val rb = Request.Builder()
            .url(url)
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .addHeader("x-goog-api-key", cfg.key)
            .addHeader("Accept", "text/event-stream")
        val call = http.newCall(rb.build())
        activeStreamCall.set(call)
        val sb = StringBuilder()
        call.execute().use { r ->
            if (!r.isSuccessful) {
                val errBody = r.body?.string().orEmpty()
                throw HttpStatusException(r.code, friendly(r.code, errBody))
            }
            val stream = r.body?.byteStream() ?: throw IOException("Empty response stream")
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val jsonStr = line.removePrefix("data:").trim()
                    if (jsonStr.isEmpty() || jsonStr == "[DONE]") continue
                    val chunkObj = runCatching { JSONObject(jsonStr) }.getOrNull() ?: continue
                    val parts = chunkObj.optJSONArray("candidates")?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts") ?: continue
                    val deltaBuf = StringBuilder()
                    for (i in 0 until parts.length()) {
                        val txt = parts.optJSONObject(i)?.optString("text").orEmpty()
                        if (txt.isNotEmpty()) deltaBuf.append(txt)
                    }
                    val delta = deltaBuf.toString()
                    if (delta.isNotEmpty()) {
                        sb.append(delta)
                        onDelta(delta, sb.toString())
                    }
                }
            }
        }
        val finalOut = sb.toString().trim()
        if (finalOut.isEmpty()) throw IOException("Empty answer from Gemini stream.")
        return finalOut
    }

    private fun openAiPayload(cfg: Cfg, system: String, turns: List<Turn>, img: String?, stream: Boolean): JSONObject {
        val msgs = JSONArray().put(JSONObject().put("role", "system").put("content", system))
        turns.forEachIndexed { i, t ->
            val m = JSONObject().put("role", t.role)
            if (img != null && i == turns.lastIndex && t.role == "user") {
                m.put(
                    "content", JSONArray()
                        .put(JSONObject().put("type", "text").put("text", t.text))
                        .put(JSONObject().put("type", "image_url").put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$img")))
                )
            } else {
                m.put("content", t.text)
            }
            msgs.put(m)
        }
        return JSONObject().put("model", cfg.model).put("messages", msgs).apply {
            if (stream) put("stream", true)
        }
    }

    private fun openAiStyle(cfg: Cfg, system: String, turns: List<Turn>, img: String?): String {
        val base = if (cfg.provider == "openrouter") "https://openrouter.ai/api/v1" else cfg.base.trim().trimEnd('/')
        if (base.isBlank()) throw IOException("Base URL is empty. Set it in Settings → API Key.")
        val headers = mutableMapOf("Authorization" to "Bearer ${cfg.key}")
        if (cfg.provider == "openrouter") headers["X-Title"] = "MAYA AI"
        val res = post("$base/chat/completions", openAiPayload(cfg, system, turns, img, stream = false), headers)
        return JSONObject(res).optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.trim()
            ?: throw IOException("Provider returned no answer.")
    }

    private suspend fun openAiStyleStream(
        cfg: Cfg,
        system: String,
        turns: List<Turn>,
        img: String?,
        startedAt: Long,
        onDelta: suspend (String, String) -> Unit
    ): String {
        val base = if (cfg.provider == "openrouter") "https://openrouter.ai/api/v1" else cfg.base.trim().trimEnd('/')
        if (base.isBlank()) throw IOException("Base URL is empty. Set it in Settings → API Key.")
        val rb = Request.Builder()
            .url("$base/chat/completions")
            .post(openAiPayload(cfg, system, turns, img, stream = true).toString().toRequestBody("application/json".toMediaType()))
            .addHeader("Authorization", "Bearer ${cfg.key}")
            .addHeader("Accept", "text/event-stream")
        if (cfg.provider == "openrouter") rb.addHeader("X-Title", "MAYA AI")
        val call = http.newCall(rb.build())
        activeStreamCall.set(call)
        val sb = StringBuilder()
        var firstRecorded = false
        call.execute().use { r ->
            if (!r.isSuccessful) throw HttpStatusException(r.code, friendly(r.code, r.body?.string().orEmpty()))
            val stream = r.body?.byteStream() ?: throw IOException("Empty response stream")
            BufferedReader(InputStreamReader(stream, Charsets.UTF_8)).use { reader ->
                while (true) {
                    currentCoroutineContext().ensureActive()
                    val line = reader.readLine() ?: break
                    if (!line.startsWith("data:")) continue
                    val data = line.removePrefix("data:").trim()
                    if (data.isEmpty()) continue
                    if (data == "[DONE]") break
                    val obj = runCatching { JSONObject(data) }.getOrNull() ?: continue
                    val delta = obj.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("delta")?.optString("content").orEmpty()
                    if (delta.isNotEmpty()) {
                        if (!firstRecorded) {
                            firstRecorded = true
                            lastLatencyMs.value = System.currentTimeMillis() - startedAt
                        }
                        sb.append(delta)
                        onDelta(delta, sb.toString())
                    }
                }
            }
        }
        val finalOut = sb.toString().trim()
        if (finalOut.isEmpty()) throw IOException("Provider returned no answer.")
        return finalOut
    }

    /**
     * Queries the live Gemini `/v1beta/models` endpoint to verify available `generateContent` models.
     */
    suspend fun verifyGeminiModels(apiKey: String, forceRefresh: Boolean = false): Result<GeminiVerification> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext Result.failure(IOException("Add a Gemini API key first to verify live models."))
        val cached = cachedGeminiVerification
        if (!forceRefresh && cached != null && cached.first == apiKey && System.currentTimeMillis() - cachedGeminiAt < 300_000L) {
            return@withContext Result.success(cached.second)
        }
        try {
            val req = Request.Builder()
                .url("https://generativelanguage.googleapis.com/v1beta/models?pageSize=100")
                .addHeader("x-goog-api-key", apiKey)
                .build()
            val body = http.newCall(req).execute().use { r ->
                val s = r.body?.string().orEmpty()
                if (!r.isSuccessful) throw HttpStatusException(r.code, friendly(r.code, s))
                s
            }
            val arr = JSONObject(body).optJSONArray("models") ?: JSONArray()
            val models = mutableListOf<GeminiModelInfo>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val methods = m.optJSONArray("supportedGenerationMethods")
                var canGen = false
                if (methods != null) {
                    for (j in 0 until methods.length()) {
                        if (methods.optString(j) == "generateContent") { canGen = true; break }
                    }
                }
                if (!canGen) continue
                val rawName = m.optString("name")
                val id = rawName.removePrefix("models/")
                if (id.isBlank()) continue
                models += GeminiModelInfo(
                    id = id,
                    displayName = m.optString("displayName", id),
                    description = m.optString("description", "")
                )
            }
            val requestedMatch = models.firstOrNull {
                it.id.equals("gemini-3.8-flash", true) ||
                    it.id.contains("3.8-flash", true) ||
                    it.displayName.contains("3.8 Flash", true)
            }
            val recommended = requestedMatch?.id
                ?: models.firstOrNull { it.id == "gemini-2.5-flash" }?.id
                ?: models.firstOrNull { it.id == "gemini-2.0-flash" }?.id
                ?: models.firstOrNull { it.id.contains("flash", true) && !it.id.contains("8b", true) }?.id
                ?: models.firstOrNull()?.id

            val status = if (requestedMatch != null) {
                "Verified: ${requestedMatch.displayName} (${requestedMatch.id}) is available."
            } else {
                "Gemini 3.8 Flash is NOT available on the configured Gemini API. ${models.size} verified models returned."
            }
            val result = GeminiVerification(
                requestedName = "Gemini 3.8 Flash",
                requestedModelId = "gemini-3.8-flash",
                requestedAvailable = requestedMatch != null,
                recommendedDefaultId = recommended,
                availableModels = models.sortedByDescending { it.id.contains("flash", true) },
                statusMessage = status
            )
            cachedGeminiVerification = apiKey to result
            cachedGeminiAt = System.currentTimeMillis()
            Result.success(result)
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Model verification failed"))
        }
    }

    /** Free OpenRouter models (price 0). Public endpoint, no key needed. */
    suspend fun freeOpenRouterModels(): Result<List<String>> = withContext(Dispatchers.IO) {
        try {
            val arr = JSONObject(get("https://openrouter.ai/api/v1/models")).getJSONArray("data")
            val out = mutableListOf<String>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i); val p = o.optJSONObject("pricing")
                if (p != null && p.optString("prompt") == "0" && p.optString("completion") == "0") out += o.getString("id")
            }
            Result.success(out.sorted().take(80))
        } catch (e: Exception) { Result.failure(IOException(e.message ?: "failed")) }
    }

    /** Real JSON update check against an admin-configured manifest URL. Never fakes update availability. */
    suspend fun fetchUpdateManifest(url: String): Result<UpdateManifest> = withContext(Dispatchers.IO) {
        try {
            val clean = url.trim()
            if (!clean.startsWith("https://")) throw IOException("Update feed URL must start with https://")
            val json = JSONObject(get(clean))
            Result.success(
                UpdateManifest(
                    latestVersion = json.optString("version", ""),
                    releaseDate = json.optString("releaseDate", ""),
                    notes = json.optString("notes", ""),
                    downloadUrl = json.optString("downloadUrl", "")
                )
            )
        } catch (e: Exception) {
            Result.failure(IOException(e.message ?: "Update check failed"))
        }
    }

    suspend fun getText(url: String): Result<String> = withContext(Dispatchers.IO) {
        try { Result.success(get(url)) } catch (e: Exception) { Result.failure(IOException(e.message ?: "failed")) }
    }

    private fun get(url: String): String {
        http.newCall(Request.Builder().url(url).build()).execute().use { r ->
            val s = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw HttpStatusException(r.code, friendly(r.code, s)); return s
        }
    }

    private fun post(url: String, body: JSONObject, headers: Map<String, String>): String {
        val rb = Request.Builder().url(url).post(body.toString().toRequestBody("application/json".toMediaType()))
        headers.forEach { (k, v) -> rb.addHeader(k, v) }
        http.newCall(rb.build()).execute().use { r ->
            val s = r.body?.string().orEmpty()
            if (!r.isSuccessful) throw HttpStatusException(r.code, friendly(r.code, s)); return s
        }
    }

    private fun friendly(code: Int, body: String): String {
        val msg = runCatching {
            val o = JSONObject(body); o.optJSONObject("error")?.optString("message") ?: o.optString("message")
        }.getOrNull().orEmpty()
        val hint = when (code) {
            400 -> "Bad request (check the model name)"
            401, 403 -> "API key rejected or not allowed"
            404 -> "Model or URL not found"
            429 -> "Rate limit or quota reached, try later"
            in 500..599 -> "Provider server problem"
            else -> ""
        }
        return "HTTP $code. $hint. ${msg.take(200)}".replace("..", ".").trim()
    }
}

data class WeatherInfo(val city: String, val tempC: Double, val text: String)

object WeatherClient {
    /** Real weather from Open-Meteo (free, no API key). */
    suspend fun fetch(ai: AiClient, city: String): Result<WeatherInfo> = try {
        val g = ai.getText("https://geocoding-api.open-meteo.com/v1/search?count=1&name=" + java.net.URLEncoder.encode(city, "UTF-8")).getOrThrow()
        val r = JSONObject(g).optJSONArray("results")?.optJSONObject(0) ?: throw IOException("City not found")
        val w = ai.getText("https://api.open-meteo.com/v1/forecast?current_weather=true&latitude=${r.getDouble("latitude")}&longitude=${r.getDouble("longitude")}").getOrThrow()
        val cw = JSONObject(w).getJSONObject("current_weather")
        Result.success(WeatherInfo(r.optString("name", city), cw.getDouble("temperature"), code(cw.getInt("weathercode"))))
    } catch (e: Exception) { Result.failure(IOException(e.message ?: "Weather unavailable")) }

    private fun code(c: Int) = when (c) {
        0 -> "Clear sky"; 1, 2 -> "Partly cloudy"; 3 -> "Cloudy"; 45, 48 -> "Fog"
        in 51..57 -> "Drizzle"; in 61..67 -> "Rain"; in 71..77 -> "Snow"; in 80..82 -> "Rain showers"
        in 95..99 -> "Thunderstorm"; else -> "—"
    }
}

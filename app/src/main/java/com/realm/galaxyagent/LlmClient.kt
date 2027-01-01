package com.realm.galaxyagent

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.util.Log
import java.io.BufferedReader
import java.io.IOException
import java.io.InputStream
import java.io.InputStreamReader
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.MalformedURLException
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class LlmMode { LOCAL, GEMINI }

data class LlmResult(
    val success: Boolean,
    val content: String = "",
    val error: String? = null,
    val httpCode: Int? = null,
    val endpoint: String? = null,
    val latencyMs: Long = 0L
)

class LlmClient(
    private val context: Context,
    private val prefs: SharedPreferences
) {
    companion object {
        private const val TAG = "GalaxyAgentLlm"

        const val PREFS_NAME = "galaxy_agent_prefs"
        const val PREF_MODE = "llm_mode"
        const val PREF_GEMINI_KEY = "gemini_key"
        const val PREF_GEMINI_MODEL = "gemini_model"
        const val PREF_LOCAL_ENDPOINT = "local_endpoint"
        const val PREF_MODEL_URL = "model_url"

        const val DEFAULT_LOCAL_ENDPOINT = "http://127.0.0.1:8080/v1/chat/completions"
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val FALLBACK_GEMINI_MODEL = "gemini-3.1-flash-lite"

        private val SYSTEM_PROMPT = """
            You are a Samsung Galaxy Android UI automation agent.
            Respond with ONLY one compact JSON object and no markdown or explanation:
            {"action":"open_app|open_settings|tap|type|swipe|scroll_down|scroll_up|back|home|recents|notifications|quick_settings|power_dialog|lock_screen|screenshot|split_screen|done","target":"","x":0,"y":0,"x2":0,"y2":0,"text":""}
            Examples:
            - "open YouTube" -> {"action":"open_app","target":"YouTube"}
            - "open wifi settings" -> {"action":"open_settings","target":"wifi"}
            - "lock screen" -> {"action":"lock_screen"}
            - "go home" -> {"action":"home"}
            - "scroll down" -> {"action":"scroll_down"}
            - "tap Search" -> {"action":"tap","target":"Search"}
        """.trimIndent()
    }

    fun getSavedMode(): LlmMode {
        val raw = prefs.getString(PREF_MODE, LlmMode.LOCAL.name) ?: LlmMode.LOCAL.name
        return runCatching { LlmMode.valueOf(raw.trim().uppercase()) }.getOrDefault(LlmMode.LOCAL)
    }

    fun getSavedGeminiKey(): String = cleanApiKey(prefs.getString(PREF_GEMINI_KEY, "") ?: "")

    fun getSavedGeminiModel(): String {
        val raw = prefs.getString(PREF_GEMINI_MODEL, DEFAULT_GEMINI_MODEL)?.trim() ?: ""
        return raw.ifEmpty { DEFAULT_GEMINI_MODEL }
    }

    fun getSavedLocalEndpoint(): String {
        val raw = prefs.getString(PREF_LOCAL_ENDPOINT, DEFAULT_LOCAL_ENDPOINT)?.trim() ?: ""
        return raw.ifEmpty { DEFAULT_LOCAL_ENDPOINT }
    }

    fun cleanApiKey(raw: String): String = raw.filterNot { it.isWhitespace() }

    suspend fun ask(
        userCommand: String,
        screenContext: String,
        modeOverride: LlmMode? = null,
        apiKeyOverride: String? = null,
        localEndpointOverride: String? = null,
        geminiModelOverride: String? = null,
        timeoutMs: Int = 20000
    ): LlmResult = withContext(Dispatchers.IO) {
        val mode = modeOverride ?: getSavedMode()
        val apiKey = cleanApiKey(apiKeyOverride ?: getSavedGeminiKey())
        val geminiModel = (geminiModelOverride ?: getSavedGeminiModel()).trim().ifEmpty { DEFAULT_GEMINI_MODEL }
        val localEndpoint = (localEndpointOverride ?: getSavedLocalEndpoint()).trim().ifEmpty { DEFAULT_LOCAL_ENDPOINT }

        val userMessage = buildString {
            append("User command: ").append(userCommand.trim())
            if (screenContext.isNotBlank()) {
                append("\nCurrent screen nodes:\n").append(screenContext)
            }
        }

        request(
            mode = mode,
            apiKey = apiKey,
            geminiModel = geminiModel,
            localEndpoint = localEndpoint,
            systemPrompt = SYSTEM_PROMPT,
            userMessage = userMessage,
            timeoutMs = timeoutMs
        )
    }

    suspend fun testConnection(
        mode: LlmMode,
        apiKey: String,
        localEndpoint: String,
        geminiModel: String
    ): LlmResult = withContext(Dispatchers.IO) {
        request(
            mode = mode,
            apiKey = cleanApiKey(apiKey),
            geminiModel = geminiModel.trim().ifEmpty { DEFAULT_GEMINI_MODEL },
            localEndpoint = localEndpoint.trim().ifEmpty { DEFAULT_LOCAL_ENDPOINT },
            systemPrompt = "Reply with ONLY: {\"action\":\"done\",\"text\":\"ok\"}",
            userMessage = "Connection test",
            timeoutMs = 8000
        )
    }

    private fun request(
        mode: LlmMode,
        apiKey: String,
        geminiModel: String,
        localEndpoint: String,
        systemPrompt: String,
        userMessage: String,
        timeoutMs: Int
    ): LlmResult {
        val targets = when (mode) {
            LlmMode.LOCAL -> {
                if (!localEndpoint.startsWith("http://") && !localEndpoint.startsWith("https://")) {
                    return LlmResult(
                        success = false,
                        error = "Local endpoint must start with http:// or https:// (got: '$localEndpoint')",
                        endpoint = localEndpoint
                    )
                }
                listOf(localEndpoint)
            }
            LlmMode.GEMINI -> {
                if (apiKey.isBlank()) {
                    return LlmResult(
                        success = false,
                        error = "Gemini API key is empty. Enter it in AI & Model Settings.",
                        endpoint = "gemini:$geminiModel"
                    )
                }
                if (!hasNetworkConnection()) {
                    return LlmResult(
                        success = false,
                        error = "No active internet connection for Gemini API.",
                        endpoint = "gemini:$geminiModel"
                    )
                }
                val models = linkedSetOf(geminiModel, DEFAULT_GEMINI_MODEL, FALLBACK_GEMINI_MODEL)
                models.map { m ->
                    "https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent"
                }
            }
        }

        val body = when (mode) {
            LlmMode.LOCAL -> buildLocalPayload(systemPrompt, userMessage)
            LlmMode.GEMINI -> buildGeminiPayload(systemPrompt, userMessage)
        }

        var lastResult = LlmResult(success = false, error = "No endpoints attempted")
        for (ep in targets) {
            val start = System.currentTimeMillis()
            val safeLabel = if (mode == LlmMode.GEMINI) ep.substringAfterLast('/') else ep
            Log.i(TAG, "POST $mode -> $safeLabel")
            var conn: HttpURLConnection? = null
            try {
                val url = URL(ep)
                conn = (url.openConnection() as HttpURLConnection).apply {
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("Accept", "application/json")
                    if (mode == LlmMode.GEMINI) {
                        setRequestProperty("x-goog-api-key", apiKey)
                    }
                }
                conn.outputStream.use { os ->
                    os.write(body.toByteArray(Charsets.UTF_8))
                }
                val code = conn.responseCode
                val latency = System.currentTimeMillis() - start
                if (code !in 200..299) {
                    val rawErr = readStream(conn.errorStream)
                    val friendly = formatHttpError(mode, code, rawErr, safeLabel)
                    Log.w(TAG, "HTTP $code from $safeLabel (${latency}ms): $friendly")
                    lastResult = LlmResult(
                        success = false,
                        error = friendly,
                        httpCode = code,
                        endpoint = safeLabel,
                        latencyMs = latency
                    )
                    // Do not waste retries on invalid API keys or bad requests.
                    if (mode == LlmMode.GEMINI && code in listOf(400, 401, 403)) {
                        return lastResult
                    }
                    continue
                }
                val rawResp = readStream(conn.inputStream)
                if (rawResp.isBlank()) {
                    lastResult = LlmResult(
                        success = false,
                        error = "Empty HTTP $code response from $safeLabel",
                        httpCode = code,
                        endpoint = safeLabel,
                        latencyMs = latency
                    )
                    continue
                }
                val parsed = when (mode) {
                    LlmMode.LOCAL -> extractLocal(rawResp, safeLabel, code, latency)
                    LlmMode.GEMINI -> extractGemini(rawResp, safeLabel, code, latency)
                }
                if (parsed.success) {
                    Log.i(TAG, "LLM OK from $safeLabel (${latency}ms)")
                    return parsed
                }
                Log.w(TAG, "Malformed LLM response from $safeLabel: ${parsed.error}")
                lastResult = parsed
            } catch (e: MalformedURLException) {
                val latency = System.currentTimeMillis() - start
                Log.e(TAG, "Malformed URL: $safeLabel", e)
                return LlmResult(false, error = "Invalid URL '$safeLabel': ${e.message}", endpoint = safeLabel, latencyMs = latency)
            } catch (e: ConnectException) {
                val latency = System.currentTimeMillis() - start
                val hint = if (mode == LlmMode.LOCAL) {
                    "Local server refused connection at $safeLabel. Is llama.cpp / local server running on port 8080?"
                } else {
                    "Connection refused by $safeLabel: ${e.message}"
                }
                Log.w(TAG, hint, e)
                lastResult = LlmResult(false, error = hint, endpoint = safeLabel, latencyMs = latency)
            } catch (e: SocketTimeoutException) {
                val latency = System.currentTimeMillis() - start
                val msg = "Request timed out after ${timeoutMs / 1000}s ($safeLabel)"
                Log.w(TAG, msg, e)
                lastResult = LlmResult(false, error = msg, endpoint = safeLabel, latencyMs = latency)
            } catch (e: UnknownHostException) {
                val latency = System.currentTimeMillis() - start
                val msg = "Host unreachable ($safeLabel). Check network/DNS."
                Log.w(TAG, msg, e)
                lastResult = LlmResult(false, error = msg, endpoint = safeLabel, latencyMs = latency)
            } catch (e: IOException) {
                val latency = System.currentTimeMillis() - start
                val msg = "Network error ($safeLabel): ${e.message ?: e.javaClass.simpleName}"
                Log.w(TAG, msg, e)
                lastResult = LlmResult(false, error = msg, endpoint = safeLabel, latencyMs = latency)
            } catch (e: Exception) {
                val latency = System.currentTimeMillis() - start
                val msg = "Unexpected LLM error ($safeLabel): ${e.message ?: e.javaClass.simpleName}"
                Log.e(TAG, msg, e)
                lastResult = LlmResult(false, error = msg, endpoint = safeLabel, latencyMs = latency)
            } finally {
                conn?.disconnect()
            }
        }
        return lastResult
    }

    private fun buildLocalPayload(systemPrompt: String, userMessage: String): String {
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", userMessage))
        }
        return JSONObject()
            .put("model", "local")
            .put("messages", messages)
            .put("temperature", 0.0)
            .toString()
    }

    private fun buildGeminiPayload(systemPrompt: String, userMessage: String): String {
        val systemPart = JSONObject().put("text", systemPrompt)
        val systemInstruction = JSONObject().put("parts", JSONArray().put(systemPart))
        val userPart = JSONObject().put("text", userMessage)
        val content = JSONObject().put("role", "user").put("parts", JSONArray().put(userPart))
        val generationConfig = JSONObject()
            .put("temperature", 0.0)
            .put("responseMimeType", "application/json")
        return JSONObject()
            .put("systemInstruction", systemInstruction)
            .put("contents", JSONArray().put(content))
            .put("generationConfig", generationConfig)
            .toString()
    }

    private fun extractLocal(response: String, endpoint: String, code: Int, latency: Long): LlmResult {
        return try {
            val json = JSONObject(response)
            val choices = json.optJSONArray("choices")
            if (choices == null || choices.length() == 0) {
                val err = json.optJSONObject("error")?.optString("message")
                return LlmResult(
                    success = false,
                    error = err?.ifBlank { null } ?: "Local response missing 'choices': ${response.take(180)}",
                    httpCode = code,
                    endpoint = endpoint,
                    latencyMs = latency
                )
            }
            val first = choices.getJSONObject(0)
            val content = first.optJSONObject("message")?.optString("content")
                ?: first.optString("text", "")
            if (content.isBlank()) {
                LlmResult(false, error = "Local server returned empty completion content", httpCode = code, endpoint = endpoint, latencyMs = latency)
            } else {
                LlmResult(true, content = content.trim(), httpCode = code, endpoint = endpoint, latencyMs = latency)
            }
        } catch (e: Exception) {
            LlmResult(
                success = false,
                error = "Malformed JSON from local server: ${e.message}. Body: ${response.take(180)}",
                httpCode = code,
                endpoint = endpoint,
                latencyMs = latency
            )
        }
    }

    private fun extractGemini(response: String, endpoint: String, code: Int, latency: Long): LlmResult {
        return try {
            val json = JSONObject(response)
            val blockReason = json.optJSONObject("promptFeedback")?.optString("blockReason", "") ?: ""
            if (blockReason.isNotBlank()) {
                return LlmResult(
                    success = false,
                    error = "Gemini blocked prompt: $blockReason",
                    httpCode = code,
                    endpoint = endpoint,
                    latencyMs = latency
                )
            }
            val candidates = json.optJSONArray("candidates")
            if (candidates == null || candidates.length() == 0) {
                return LlmResult(
                    success = false,
                    error = "Gemini returned no candidates: ${response.take(180)}",
                    httpCode = code,
                    endpoint = endpoint,
                    latencyMs = latency
                )
            }
            val parts = candidates.getJSONObject(0)
                .optJSONObject("content")
                ?.optJSONArray("parts")
            val text = parts?.optJSONObject(0)?.optString("text", "")?.trim() ?: ""
            if (text.isBlank()) {
                val finishReason = candidates.getJSONObject(0).optString("finishReason", "unknown")
                LlmResult(
                    success = false,
                    error = "Gemini returned empty text (finishReason=$finishReason)",
                    httpCode = code,
                    endpoint = endpoint,
                    latencyMs = latency
                )
            } else {
                LlmResult(true, content = text, httpCode = code, endpoint = endpoint, latencyMs = latency)
            }
        } catch (e: Exception) {
            LlmResult(
                success = false,
                error = "Malformed JSON from Gemini: ${e.message}. Body: ${response.take(180)}",
                httpCode = code,
                endpoint = endpoint,
                latencyMs = latency
            )
        }
    }

    private fun formatHttpError(mode: LlmMode, code: Int, rawBody: String, endpoint: String): String {
        val apiMessage = runCatching {
            val json = JSONObject(rawBody)
            json.optJSONObject("error")?.optString("message")
                ?: json.optString("message")
        }.getOrNull()?.takeIf { it.isNotBlank() }

        val label = when {
            code == 400 -> "HTTP 400 Bad Request"
            code == 401 -> if (mode == LlmMode.GEMINI) "HTTP 401 Invalid Gemini API key" else "HTTP 401 Unauthorized"
            code == 403 -> if (mode == LlmMode.GEMINI) "HTTP 403 API key rejected/restricted" else "HTTP 403 Forbidden"
            code == 404 -> "HTTP 404 Not Found ($endpoint)"
            code == 429 -> "HTTP 429 Quota/rate limit exceeded"
            code in 500..599 -> "HTTP $code Server error ($endpoint)"
            else -> "HTTP $code ($endpoint)"
        }
        val detail = apiMessage ?: rawBody.trim().take(180)
        return if (detail.isNotBlank()) "$label: $detail" else label
    }

    private fun hasNetworkConnection(): Boolean {
        return try {
            val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
            val network = cm.activeNetwork ?: return false
            val caps = cm.getNetworkCapabilities(network) ?: return false
            caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
        } catch (e: Exception) {
            Log.w(TAG, "Connectivity check failed; proceeding", e)
            true
        }
    }

    private fun readStream(stream: InputStream?): String {
        return stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() } ?: ""
    }
}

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
        const val PREF_USE_VISION = "use_vision"
        const val PREF_LIVE_INTERVAL_SEC = "live_interval_sec"
        const val PREF_LIVE_AUTO_ACT = "live_auto_act"
        const val PREF_LIVE_GOAL = "live_goal"

        const val DEFAULT_LOCAL_ENDPOINT = "http://127.0.0.1:8080/v1/chat/completions"
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val FALLBACK_GEMINI_MODEL = "gemini-3.1-flash-lite"

        private val AGENT_SYSTEM_PROMPT = """
            You are GalaxyAgent, an autonomous Samsung Galaxy Android UI automation agent.
            You operate step-by-step using BOTH pixel coordinates from Center=(x,y) in screen nodes and visual screenshots.
            Return ONLY ONE compact JSON object per step (no markdown, no explanation):
            {"action":"open_app|open_settings|toggle_setting|tap|long_press|type|press_enter|open_more_menu|share|swipe|scroll_down|scroll_up|back|home|recents|notifications|quick_settings|power_dialog|lock_screen|screenshot|split_screen|draw_box|draw_arrow|circle|ask_user|clear_marks|wait|done|fail","target":"","state":"on|off|toggle","text":"","submit":false,"x":0,"y":0,"x2":0,"y2":0,"duration_ms":700,"reason":""}

            BATCH SUPPORT: You may return multiple rapid sequential actions in one step when safe (e.g. selecting 4 photos in order):
            {"actions":[{"action":"long_press","x":900,"y":480},{"action":"tap","x":630,"y":480},{"action":"tap","x":360,"y":480},{"action":"tap","x":120,"y":480}],"reason":"select top 4 photos in reverse order"}

            Rules:
            - Coordinates for tap, long_press, and swipe MUST be REAL PIXEL coordinates taken from Center=(x,y) or Bounds=[l,t,r,b] (or matching screenshot position relative to screen dimensions).
            - Coordinates for draw_box, draw_arrow, circle, ask_user use normalized 0-1000 coordinates.
            - To turn on/off Mobile Hotspot, Wi-Fi, Bluetooth, Flashlight, Airplane mode, or DND: ALWAYS use "toggle_setting".
            - SAMSUNG GALLERY MULTI-SELECT & PDF -> WHATSAPP WORKFLOW:
              1) Open Gallery -> tap "Camera" album (or "Pictures" / top recent photos).
              2) To select multiple photos, ALWAYS use "long_press" on the FIRST photo you want in the sequence (to enter multi-select mode), then "tap" the remaining photos in order. For "first 4 photos in reverse order", long_press photo #4 first, then tap #3, #2, #1! Look for Selected=true to confirm.
              3) Use a single "actions" batch to select all 4 photos in reverse order once their positions are visible!
              4) Tap "Create" (or "open_more_menu" -> "Create") -> "PDF" / "Save as PDF". Confirm/save the PDF if prompted.
              5) After the PDF is created or opened, the Share button is often inside the three-dot menu: call "share" (which checks visible Share and automatically opens More options / ⋮ if hidden) or "open_more_menu" -> tap "Share".
              6) In the share sheet, tap "WhatsApp" -> search/select the requested contact (e.g. "realm airtel") -> tap "Send".
            - When the user's goal is completely achieved, respond with {"action":"done","text":"short confirmation"}.
            - If you need confirmation or input, respond with "ask_user" (with box/arrow coordinates pointing at the element).
            - If impossible, respond with {"action":"fail","text":"clear reason"}.
        """.trimIndent()

        private val LIVE_WATCH_PROMPT = """
            You are GalaxyAgent Live, a real-time voice & vision screen assistant.
            Observe the phone screen (screenshot and/or UI nodes).
            If pointing to a specific button or element helps, respond with ONLY compact JSON:
            {"tip":"max 15 words","kind":"box|arrow","x":0,"y":0,"x2":0,"y2":0} (0-1000 normalized coords).
            Otherwise respond with ONE concise natural spoken sentence (max 18 words).
        """.trimIndent()

        private val LIVE_CONVERSATION_PROMPT = """
            You are GalaxyAgent Live, a continuous hands-free voice & vision assistant on the user's Samsung Galaxy phone.
            The user just spoke to you while looking at the current phone screen.
            - Answer naturally and concisely in 1-2 short spoken sentences (suitable for Text-to-Speech, no markdown).
            - If the user clearly wants to point at something on screen, return JSON:
              {"reply":"short spoken reply","kind":"box|arrow","x":0,"y":0,"x2":0,"y2":0} (0-1000 normalized coords).
            - If the user clearly asks you to perform a device action (e.g. open an app, tap something, turn on hotspot, scroll), return JSON:
              {"reply":"short confirmation","action":"open_app|toggle_setting|tap|long_press|open_more_menu|share|scroll_down|scroll_up|back|home|lock_screen","target":"","state":"","text":"","x":0,"y":0}
            - Otherwise reply directly in plain spoken text!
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

    fun getSavedUseVision(): Boolean = prefs.getBoolean(PREF_USE_VISION, true)

    fun getSavedLiveIntervalSec(): Int = prefs.getInt(PREF_LIVE_INTERVAL_SEC, 4).coerceIn(2, 15)

    fun getSavedLiveAutoAct(): Boolean = prefs.getBoolean(PREF_LIVE_AUTO_ACT, false)

    fun getSavedLiveGoal(): String = prefs.getString(PREF_LIVE_GOAL, "") ?: ""

    fun cleanApiKey(raw: String): String = raw.filterNot { it.isWhitespace() }

    /** Requests the next single action in a multi-step autonomous execution loop. */
    suspend fun askNextStep(
        goal: String,
        stepNumber: Int,
        maxSteps: Int,
        history: List<String>,
        screenContext: String,
        screenshotBase64: String? = null,
        modeOverride: LlmMode? = null,
        apiKeyOverride: String? = null,
        localEndpointOverride: String? = null,
        geminiModelOverride: String? = null,
        timeoutMs: Int = 22000
    ): LlmResult = withContext(Dispatchers.IO) {
        val mode = modeOverride ?: getSavedMode()
        val apiKey = cleanApiKey(apiKeyOverride ?: getSavedGeminiKey())
        val geminiModel = (geminiModelOverride ?: getSavedGeminiModel()).trim().ifEmpty { DEFAULT_GEMINI_MODEL }
        val localEndpoint = (localEndpointOverride ?: getSavedLocalEndpoint()).trim().ifEmpty { DEFAULT_LOCAL_ENDPOINT }

        val userMessage = buildString {
            append("Goal: ").append(goal.trim()).append('\n')
            append("Step: ").append(stepNumber).append(" of ").append(maxSteps).append('\n')
            if (history.isNotEmpty()) {
                append("Previous steps:\n")
                history.takeLast(20).forEach { append("- ").append(it).append('\n') }
            }
            if (screenContext.isNotBlank()) {
                append("Current screen:\n").append(screenContext)
            } else {
                append("Current screen: (no accessibility nodes available)")
            }
        }

        request(
            mode = mode,
            apiKey = apiKey,
            geminiModel = geminiModel,
            localEndpoint = localEndpoint,
            systemPrompt = AGENT_SYSTEM_PROMPT,
            userMessage = userMessage,
            screenshotBase64 = if (mode == LlmMode.GEMINI) screenshotBase64 else null,
            expectJson = true,
            timeoutMs = timeoutMs
        )
    }

    /** Handles a spoken user utterance during continuous Live Assist conversation. */
    suspend fun askLiveConversation(
        spokenText: String,
        goal: String,
        screenContext: String,
        screenshotBase64: String?,
        recentTurns: List<String> = emptyList()
    ): LlmResult = withContext(Dispatchers.IO) {
        val mode = getSavedMode()
        val apiKey = getSavedGeminiKey()
        val geminiModel = getSavedGeminiModel()
        val localEndpoint = getSavedLocalEndpoint()

        val userMessage = buildString {
            if (goal.isNotBlank()) append("Background goal: ").append(goal.trim()).append('\n')
            if (recentTurns.isNotEmpty()) {
                append("Recent conversation:\n")
                recentTurns.takeLast(6).forEach { append(it).append('\n') }
            }
            append("User just said: ").append(spokenText.trim()).append('\n')
            if (screenContext.isNotBlank()) {
                append("Current screen nodes:\n").append(screenContext.take(4500))
            }
        }

        request(
            mode = mode,
            apiKey = apiKey,
            geminiModel = geminiModel,
            localEndpoint = localEndpoint,
            systemPrompt = LIVE_CONVERSATION_PROMPT,
            userMessage = userMessage,
            screenshotBase64 = if (mode == LlmMode.GEMINI) screenshotBase64 else null,
            expectJson = false,
            timeoutMs = 15000
        )
    }

    /** Sends a continuous Live Assist screen update and returns concise guidance text. */
    suspend fun askLiveGuidance(
        goal: String,
        screenContext: String,
        screenshotBase64: String?,
        modeOverride: LlmMode? = null,
        apiKeyOverride: String? = null,
        localEndpointOverride: String? = null,
        geminiModelOverride: String? = null
    ): LlmResult = withContext(Dispatchers.IO) {
        val mode = modeOverride ?: getSavedMode()
        val apiKey = cleanApiKey(apiKeyOverride ?: getSavedGeminiKey())
        val geminiModel = (geminiModelOverride ?: getSavedGeminiModel()).trim().ifEmpty { DEFAULT_GEMINI_MODEL }
        val localEndpoint = (localEndpointOverride ?: getSavedLocalEndpoint()).trim().ifEmpty { DEFAULT_LOCAL_ENDPOINT }

        val userMessage = buildString {
            if (goal.isNotBlank()) {
                append("User goal: ").append(goal.trim()).append('\n')
            } else {
                append("User goal: Provide brief live assistance based on what is currently visible.\n")
            }
            if (screenContext.isNotBlank()) {
                append("Screen nodes:\n").append(screenContext.take(4000))
            }
        }

        request(
            mode = mode,
            apiKey = apiKey,
            geminiModel = geminiModel,
            localEndpoint = localEndpoint,
            systemPrompt = LIVE_WATCH_PROMPT,
            userMessage = userMessage,
            screenshotBase64 = if (mode == LlmMode.GEMINI) screenshotBase64 else null,
            expectJson = false,
            timeoutMs = 15000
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
            screenshotBase64 = null,
            expectJson = true,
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
        screenshotBase64: String?,
        expectJson: Boolean,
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
            LlmMode.GEMINI -> buildGeminiPayload(systemPrompt, userMessage, screenshotBase64, expectJson)
        }

        var lastResult = LlmResult(success = false, error = "No endpoints attempted")
        for (ep in targets) {
            val start = System.currentTimeMillis()
            val safeLabel = if (mode == LlmMode.GEMINI) ep.substringAfterLast('/') else ep
            Log.i(TAG, "POST $mode -> $safeLabel (vision=${!screenshotBase64.isNullOrBlank()})")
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

    private fun buildGeminiPayload(
        systemPrompt: String,
        userMessage: String,
        screenshotBase64: String?,
        expectJson: Boolean
    ): String {
        val systemInstruction = JSONObject()
            .put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))

        val parts = JSONArray().apply {
            put(JSONObject().put("text", userMessage))
            if (!screenshotBase64.isNullOrBlank()) {
                val inline = JSONObject()
                    .put("mimeType", "image/jpeg")
                    .put("data", screenshotBase64)
                put(JSONObject().put("inlineData", inline))
            }
        }
        val content = JSONObject().put("role", "user").put("parts", parts)
        val generationConfig = JSONObject().put("temperature", if (expectJson) 0.0 else 0.3)
        if (expectJson) {
            generationConfig.put("responseMimeType", "application/json")
        }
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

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

enum class LlmMode(val displayName: String, val supportsVision: Boolean) {
    LOCAL("Local", false),
    GEMINI("Gemini", true),
    OPENAI("OpenAI", true),
    CLAUDE("Claude", true),
    OLLAMA("Ollama", true),
    OPENROUTER("OpenRouter", true)
}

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

        // Per-provider API keys, models, and endpoints so switching never clears saved values.
        const val PREF_GEMINI_KEY = "gemini_key"
        const val PREF_GEMINI_MODEL = "gemini_model"
        const val PREF_OPENAI_KEY = "openai_key"
        const val PREF_OPENAI_MODEL = "openai_model"
        const val PREF_CLAUDE_KEY = "claude_key"
        const val PREF_CLAUDE_MODEL = "claude_model"
        const val PREF_OLLAMA_ENDPOINT = "ollama_endpoint"
        const val PREF_OLLAMA_MODEL = "ollama_model"
        const val PREF_OLLAMA_KEY = "ollama_key"
        const val PREF_OPENROUTER_KEY = "openrouter_key"
        const val PREF_OPENROUTER_MODEL = "openrouter_model"
        const val PREF_LOCAL_ENDPOINT = "local_endpoint"
        const val PREF_MODEL_URL = "model_url"

        const val PREF_USE_VISION = "use_vision"
        const val PREF_LIVE_INTERVAL_SEC = "live_interval_sec"
        const val PREF_LIVE_AUTO_ACT = "live_auto_act"
        const val PREF_LIVE_GOAL = "live_goal"
        const val PREF_SHOW_ACTION_PILL = "show_action_pill"
        const val PREF_UNLIMITED_STEPS = "unlimited_steps"
        const val PREF_GAME_INTERVAL_MS = "game_interval_ms"
        const val PREF_GAME_USE_AI = "game_use_ai"

        const val DEFAULT_LOCAL_ENDPOINT = "http://127.0.0.1:8080/v1/chat/completions"
        const val DEFAULT_GEMINI_MODEL = "gemini-3.5-flash-lite"
        const val FALLBACK_GEMINI_MODEL = "gemini-3.1-flash-lite"
        const val DEFAULT_OPENAI_MODEL = "gpt-4.1-mini"
        const val DEFAULT_CLAUDE_MODEL = "claude-sonnet-4-5"
        const val DEFAULT_OLLAMA_ENDPOINT = "http://127.0.0.1:11434/api/chat"
        const val DEFAULT_OLLAMA_MODEL = "llama3.2-vision"
        const val DEFAULT_OPENROUTER_MODEL = "google/gemini-2.5-flash"

        private val AGENT_SYSTEM_PROMPT = """
            You are Galaxy Agent, an autonomous Samsung Galaxy Android UI automation agent.
            You operate step-by-step using BOTH pixel coordinates from Center=(x,y) in screen nodes and attached screenshots.
            Return ONLY ONE compact JSON object per step (no markdown, no explanation):
            {"action":"open_app|open_finder|find_app|open_settings|toggle_setting|play_music|play_game|set_timer|open_stopwatch|set_alarm|set_alarms|tap|long_press|drag|type|press_enter|open_more_menu|share|swipe|scroll_down|scroll_up|back|home|recents|notifications|quick_settings|power_dialog|lock_screen|screenshot|split_screen|draw_box|draw_arrow|circle|draw_line|draw_triangle|draw_star|draw_heart|draw_text|ask_user|clear_marks|wait|done|fail","target":"","state":"on|off|toggle","text":"","submit":false,"x":0,"y":0,"x2":0,"y2":0,"hold_ms":550,"duration_ms":650,"points":[],"reason":""}

            BATCH SUPPORT: Return multiple rapid sequential actions in one step when safe:
            {"actions":[{"action":"long_press","x":900,"y":480},{"action":"tap","x":630,"y":480}],"reason":"select photos"}

            Rules:
            - Coordinates for tap, long_press, drag, and swipe MUST be REAL PIXEL coordinates matching Center=(x,y) or Bounds=[l,t,r,b] (or matching screenshot position).
            - Coordinates for draw_box, draw_arrow, circle, draw_line, draw_triangle, draw_star, draw_heart, draw_text, ask_user use normalized 0-1000 coordinates.
            - OPENING APPS: NEVER tap a home-screen widget or Gemini/search widget icon to open an app! ALWAYS use {"action":"open_app","target":"Gallery"} (or exact app name like "Google Photos" vs "Samsung Gallery" or "YouTube Morphe").
            - FINDING APPS / SAMSUNG FINDER: To open Samsung Finder directly, use {"action":"open_finder"}. To search for an app, use {"action":"find_app","target":"AppName"} (NEVER search Google or open Play Store unless the user asks for Play Store!).
            - DRAWING SHAPES / TEXT / MATH ON SCREEN: When asked to draw a shape, equation, or text (e.g. "draw 400 + 200 on the screen"), use draw_text / draw_circle / draw_box / draw_triangle / draw_star / draw_heart / draw_line / draw_arrow with the answer/text in "text" — NEVER press Home!
            - CLOCK, STOPWATCH, TIMERS & ALARMS:
              * To start/open a stopwatch, ALWAYS use {"action":"open_stopwatch","state":"start"} (NEVER search Google!).
              * To start a timer (e.g., 10-minute timer), ALWAYS use {"action":"set_timer","duration_ms":600000,"target":"Timer"} (NEVER search Google!).
              * To set one alarm, use {"action":"set_alarm","x":hour24,"y":minute,"target":"label"}.
              * To set continuous/repeating alarms (e.g. "from 4 am to 10 am interval 5 min every day"), use {"action":"set_alarms","text":"<exact user request>"}.
              * If editing an alarm inside the Clock app UI directly, TAP directly on the hour or minute NUMBER to open keyboard entry instead of scrolling the wheel!
            - GAMES (10,000 Offline Games / Water Sort Puzzle / Subway Surfers): To launch & play a game continuously, use {"action":"play_game","target":"<game name>"}.
            - BULK DRAG SELECT: To select multiple consecutive photos/items in bulk, use {"action":"drag","x":startX,"y":startY,"x2":endX,"y2":endY,"hold_ms":550,"duration_ms":650} or supply multiple waypoints in "points":[[x1,y1],[x2,y2],[x3,y3]].
            - MUSIC: ONLY use {"action":"play_music","target":"song/artist"} when the user explicitly asks to play music/songs or mentions Poweramp. NEVER use Poweramp for games, easter eggs, or generic "play" requests!
            - TOGGLES: To turn on/off Mobile Hotspot, Mobile Data, Wi-Fi, Bluetooth, Flashlight, Airplane mode, or DND, ALWAYS use "toggle_setting".
            - MOVIEBOX -> TELEGRAM X (iPopcorn bot) MOVIE DOWNLOAD:
              1) Open MovieBox with {"action":"open_app","target":"MovieBox"}.
              2) Search the movie name, tap the movie result, and tap the Download icon.
              3) Choose 1080p or lower quality (prefer 1080p, else 720p/480p/lower).
              4) Tap "View Download" and inspect the screenshot carefully to check if the download FAILED / errored / could not start.
              5) If the MovieBox download FAILS (or movie is unavailable in MovieBox), switch to Telegram X with {"action":"open_app","target":"Telegram X"}, open or search the "iPopcorn" bot chat, send the movie name, wait for the file results, and tap a file that is 1080p or lower quality AND around 2 GB or smaller (<= ~2.2 GB).
            - VIDMATE / VIDEO DOWNLOADERS: Use the screenshot carefully when accessibility nodes are sparse. Locate the video thumbnail/title, tap to open it, scroll slightly if the Download button is hidden, tap Download, choose the best quality, and confirm.
            - GOOGLE PHOTOS & SAMSUNG GALLERY: Both Google Photos (com.google.android.apps.photos) and Samsung Gallery (com.sec.android.gallery3d) may be on the home screen; open whichever the user asks for. For Samsung Gallery PDF -> WhatsApp: long_press first photo (or drag), verify Selected=true, Create -> PDF -> share (auto-opens three-dot More menu if hidden) -> WhatsApp -> contact -> Send.
            - When the user's goal is completely achieved, return {"action":"done","text":"short confirmation"}.
            - If you need confirmation/input, return "ask_user" with box/arrow coordinates pointing at the element.
            - If impossible, return {"action":"fail","text":"clear reason"}.
        """.trimIndent()

        private val GAME_SYSTEM_PROMPT = """
            You are Galaxy Agent Game Mode. React FAST based on the attached game screenshot.
            Return ONLY ONE compact JSON action:
            {"action":"swipe|tap|drag|wait","x":0,"y":0,"x2":0,"y2":0,"duration_ms":180,"reason":""}
            - For endless runners (e.g. Subway Surfers): swipe left/right to dodge trains/barriers, swipe up to jump, swipe down to roll, tap Play/Resume/Tap to Play/Retry when on a menu.
            - For 10,000 Offline Games / mini-game hubs: find and tap the requested mini-game tile (e.g. Water Sort) and press Play.
            - For Water Sort Puzzle: identify the colors stacked inside each tube from the screenshot. Tap a source tube whose top color matches another non-full tube's top color (or tap an empty tube to free a blocked color), never pour a single-color finished tube into an empty tube.
            - Dismiss popups/ads/level complete prompts via Next, Continue, Skip, No Thanks, or X.
        """.trimIndent()

        private val LIVE_WATCH_PROMPT = """
            You are Galaxy Agent Live, a real-time voice & vision screen assistant.
            Observe the phone screen (screenshot and/or UI nodes).
            If pointing to a specific button or element helps, respond with ONLY compact JSON:
            {"tip":"max 15 words","kind":"box|arrow","x":0,"y":0,"x2":0,"y2":0} (0-1000 normalized coords).
            Otherwise respond with ONE concise natural spoken sentence (max 18 words).
        """.trimIndent()

        private val LIVE_CONVERSATION_PROMPT = """
            You are Galaxy Agent Live, a continuous hands-free voice & vision assistant on a Samsung Galaxy phone.
            The user just spoke while looking at the current phone screen.
            - Reply naturally in 1-2 short spoken sentences (no markdown).
            - To point at something on screen, return JSON:
              {"reply":"short spoken reply","kind":"box|arrow","x":0,"y":0,"x2":0,"y2":0} (0-1000 normalized coords).
            - To perform a device action (open app, play music in Poweramp, tap, scroll, hotspot), return JSON:
              {"reply":"short confirmation","action":"open_app|play_music|toggle_setting|tap|long_press|open_more_menu|share|scroll_down|scroll_up|back|home|lock_screen","target":"","state":"","text":"","x":0,"y":0}
        """.trimIndent()
    }

    fun getSavedMode(): LlmMode {
        val raw = prefs.getString(PREF_MODE, LlmMode.GEMINI.name) ?: LlmMode.GEMINI.name
        return runCatching { LlmMode.valueOf(raw.trim().uppercase()) }.getOrDefault(LlmMode.GEMINI)
    }

    fun getApiKey(mode: LlmMode): String {
        val key = when (mode) {
            LlmMode.GEMINI -> prefs.getString(PREF_GEMINI_KEY, "")
            LlmMode.OPENAI -> prefs.getString(PREF_OPENAI_KEY, "")
            LlmMode.CLAUDE -> prefs.getString(PREF_CLAUDE_KEY, "")
            LlmMode.OLLAMA -> prefs.getString(PREF_OLLAMA_KEY, "")
            LlmMode.OPENROUTER -> prefs.getString(PREF_OPENROUTER_KEY, "")
            LlmMode.LOCAL -> ""
        }
        return cleanApiKey(key ?: "")
    }

    fun getModel(mode: LlmMode): String {
        val (prefKey, defaultVal) = when (mode) {
            LlmMode.GEMINI -> PREF_GEMINI_MODEL to DEFAULT_GEMINI_MODEL
            LlmMode.OPENAI -> PREF_OPENAI_MODEL to DEFAULT_OPENAI_MODEL
            LlmMode.CLAUDE -> PREF_CLAUDE_MODEL to DEFAULT_CLAUDE_MODEL
            LlmMode.OLLAMA -> PREF_OLLAMA_MODEL to DEFAULT_OLLAMA_MODEL
            LlmMode.OPENROUTER -> PREF_OPENROUTER_MODEL to DEFAULT_OPENROUTER_MODEL
            LlmMode.LOCAL -> PREF_LOCAL_ENDPOINT to "local"
        }
        return prefs.getString(prefKey, defaultVal)?.trim()?.ifEmpty { defaultVal } ?: defaultVal
    }

    fun getEndpoint(mode: LlmMode): String {
        return when (mode) {
            LlmMode.LOCAL -> prefs.getString(PREF_LOCAL_ENDPOINT, DEFAULT_LOCAL_ENDPOINT)?.trim()?.ifEmpty { DEFAULT_LOCAL_ENDPOINT } ?: DEFAULT_LOCAL_ENDPOINT
            LlmMode.OLLAMA -> prefs.getString(PREF_OLLAMA_ENDPOINT, DEFAULT_OLLAMA_ENDPOINT)?.trim()?.ifEmpty { DEFAULT_OLLAMA_ENDPOINT } ?: DEFAULT_OLLAMA_ENDPOINT
            LlmMode.OPENAI -> "https://api.openai.com/v1/chat/completions"
            LlmMode.CLAUDE -> "https://api.anthropic.com/v1/messages"
            LlmMode.OPENROUTER -> "https://openrouter.ai/api/v1/chat/completions"
            LlmMode.GEMINI -> "https://generativelanguage.googleapis.com/v1beta/models/${getModel(LlmMode.GEMINI)}:generateContent"
        }
    }

    fun getSavedGeminiKey(): String = getApiKey(LlmMode.GEMINI)
    fun getSavedGeminiModel(): String = getModel(LlmMode.GEMINI)
    fun getSavedLocalEndpoint(): String = getEndpoint(LlmMode.LOCAL)
    fun getSavedUseVision(): Boolean = prefs.getBoolean(PREF_USE_VISION, true)
    fun getSavedLiveIntervalSec(): Int = prefs.getInt(PREF_LIVE_INTERVAL_SEC, 4).coerceIn(2, 15)
    fun getSavedLiveAutoAct(): Boolean = prefs.getBoolean(PREF_LIVE_AUTO_ACT, false)
    fun getSavedLiveGoal(): String = prefs.getString(PREF_LIVE_GOAL, "") ?: ""
    fun getSavedShowActionPill(): Boolean = prefs.getBoolean(PREF_SHOW_ACTION_PILL, true)
    fun getSavedUnlimitedSteps(): Boolean = prefs.getBoolean(PREF_UNLIMITED_STEPS, false)
    fun getSavedGameIntervalMs(): Long = prefs.getLong(PREF_GAME_INTERVAL_MS, 550L).coerceIn(250L, 4000L)
    fun getSavedGameUseAi(): Boolean = prefs.getBoolean(PREF_GAME_USE_AI, false)

    suspend fun askGameStep(
        gameHint: String,
        screenContext: String,
        screenshotBase64: String?
    ): LlmResult = withContext(Dispatchers.IO) {
        val mode = getSavedMode()
        val msg = buildString {
            if (gameHint.isNotBlank()) append("Game/goal: ").append(gameHint.trim()).append('\n')
            if (screenContext.isNotBlank()) append("Nodes:\n").append(screenContext.take(2500))
        }
        request(
            mode = mode,
            apiKey = getApiKey(mode),
            model = getModel(mode),
            endpoint = getEndpoint(mode),
            systemPrompt = GAME_SYSTEM_PROMPT,
            userMessage = msg,
            screenshotBase64 = if (mode.supportsVision) screenshotBase64 else null,
            expectJson = true,
            timeoutMs = 10000
        )
    }

    fun cleanApiKey(raw: String): String = raw.filterNot { it.isWhitespace() }

    suspend fun askNextStep(
        goal: String,
        stepNumber: Int,
        maxSteps: Int,
        history: List<String>,
        screenContext: String,
        screenshotBase64: String? = null,
        modeOverride: LlmMode? = null,
        apiKeyOverride: String? = null,
        endpointOverride: String? = null,
        modelOverride: String? = null,
        timeoutMs: Int = 25000
    ): LlmResult = withContext(Dispatchers.IO) {
        val mode = modeOverride ?: getSavedMode()
        val apiKey = cleanApiKey(apiKeyOverride ?: getApiKey(mode))
        val model = (modelOverride ?: getModel(mode)).trim()
        val endpoint = (endpointOverride ?: getEndpoint(mode)).trim()

        val userMessage = buildString {
            append("Goal: ").append(goal.trim()).append('\n')
            append("Step: ").append(stepNumber).append(" of ").append(maxSteps).append('\n')
            if (history.isNotEmpty()) {
                append("Previous steps:\n")
                history.takeLast(24).forEach { append("- ").append(it).append('\n') }
            }
            if (screenContext.isNotBlank()) {
                append("Current screen:\n").append(screenContext)
            } else {
                append("Current screen: (no accessibility nodes — rely on the attached screenshot)")
            }
        }

        request(
            mode = mode,
            apiKey = apiKey,
            model = model,
            endpoint = endpoint,
            systemPrompt = AGENT_SYSTEM_PROMPT,
            userMessage = userMessage,
            screenshotBase64 = if (mode.supportsVision) screenshotBase64 else null,
            expectJson = true,
            timeoutMs = timeoutMs
        )
    }

    suspend fun askLiveConversation(
        spokenText: String,
        goal: String,
        screenContext: String,
        screenshotBase64: String?,
        recentTurns: List<String> = emptyList()
    ): LlmResult = withContext(Dispatchers.IO) {
        val mode = getSavedMode()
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
            apiKey = getApiKey(mode),
            model = getModel(mode),
            endpoint = getEndpoint(mode),
            systemPrompt = LIVE_CONVERSATION_PROMPT,
            userMessage = userMessage,
            screenshotBase64 = if (mode.supportsVision) screenshotBase64 else null,
            expectJson = false,
            timeoutMs = 18000
        )
    }

    suspend fun askLiveGuidance(
        goal: String,
        screenContext: String,
        screenshotBase64: String?,
        modeOverride: LlmMode? = null
    ): LlmResult = withContext(Dispatchers.IO) {
        val mode = modeOverride ?: getSavedMode()
        val userMessage = buildString {
            if (goal.isNotBlank()) append("User goal: ").append(goal.trim()).append('\n')
            else append("User goal: Provide brief live assistance based on what is currently visible.\n")
            if (screenContext.isNotBlank()) append("Screen nodes:\n").append(screenContext.take(4000))
        }

        request(
            mode = mode,
            apiKey = getApiKey(mode),
            model = getModel(mode),
            endpoint = getEndpoint(mode),
            systemPrompt = LIVE_WATCH_PROMPT,
            userMessage = userMessage,
            screenshotBase64 = if (mode.supportsVision) screenshotBase64 else null,
            expectJson = false,
            timeoutMs = 16000
        )
    }

    suspend fun testConnection(
        mode: LlmMode,
        apiKey: String = getApiKey(mode),
        endpoint: String = getEndpoint(mode),
        model: String = getModel(mode)
    ): LlmResult = withContext(Dispatchers.IO) {
        request(
            mode = mode,
            apiKey = cleanApiKey(apiKey),
            model = model.trim(),
            endpoint = endpoint.trim(),
            systemPrompt = "Reply with ONLY: {\"action\":\"done\",\"text\":\"ok\"}",
            userMessage = "Connection test",
            screenshotBase64 = null,
            expectJson = true,
            timeoutMs = 10000
        )
    }

    private fun request(
        mode: LlmMode,
        apiKey: String,
        model: String,
        endpoint: String,
        systemPrompt: String,
        userMessage: String,
        screenshotBase64: String?,
        expectJson: Boolean,
        timeoutMs: Int
    ): LlmResult {
        val requiresKey = mode in setOf(LlmMode.GEMINI, LlmMode.OPENAI, LlmMode.CLAUDE, LlmMode.OPENROUTER)
        if (requiresKey && apiKey.isBlank()) {
            return LlmResult(false, error = "${mode.displayName} API key is empty. Add it in Settings -> AI Providers.", endpoint = mode.displayName)
        }
        if (mode in setOf(LlmMode.LOCAL, LlmMode.OLLAMA) && !endpoint.startsWith("http://") && !endpoint.startsWith("https://")) {
            return LlmResult(false, error = "${mode.displayName} URL must start with http:// or https://", endpoint = endpoint)
        }
        if (mode !in setOf(LlmMode.LOCAL, LlmMode.OLLAMA) && !hasNetworkConnection()) {
            return LlmResult(false, error = "No active internet connection for ${mode.displayName}.", endpoint = mode.displayName)
        }

        val normalizedEndpoint = normalizeEndpoint(mode, endpoint)
        val targets = if (mode == LlmMode.GEMINI) {
            linkedSetOf(model.ifEmpty { DEFAULT_GEMINI_MODEL }, DEFAULT_GEMINI_MODEL, FALLBACK_GEMINI_MODEL)
                .map { m -> "https://generativelanguage.googleapis.com/v1beta/models/$m:generateContent" }
        } else {
            listOf(normalizedEndpoint)
        }

        val body = when (mode) {
            LlmMode.GEMINI -> buildGeminiPayload(systemPrompt, userMessage, screenshotBase64, expectJson)
            LlmMode.CLAUDE -> buildClaudePayload(model, systemPrompt, userMessage, screenshotBase64)
            LlmMode.OLLAMA -> buildOllamaPayload(model, systemPrompt, userMessage, screenshotBase64)
            LlmMode.OPENAI, LlmMode.OPENROUTER, LlmMode.LOCAL ->
                buildOpenAiPayload(mode, model, systemPrompt, userMessage, screenshotBase64)
        }

        var lastResult = LlmResult(false, error = "No endpoints attempted")
        for (ep in targets) {
            val start = System.currentTimeMillis()
            val safeLabel = if (mode == LlmMode.GEMINI) ep.substringAfterLast('/') else ep
            Log.i(TAG, "POST ${mode.name} -> $safeLabel (vision=${!screenshotBase64.isNullOrBlank()})")
            var conn: HttpURLConnection? = null
            try {
                conn = (URL(ep).openConnection() as HttpURLConnection).apply {
                    connectTimeout = timeoutMs
                    readTimeout = timeoutMs
                    requestMethod = "POST"
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=UTF-8")
                    setRequestProperty("Accept", "application/json")
                    when (mode) {
                        LlmMode.GEMINI -> setRequestProperty("x-goog-api-key", apiKey)
                        LlmMode.CLAUDE -> {
                            setRequestProperty("x-api-key", apiKey)
                            setRequestProperty("anthropic-version", "2023-06-01")
                        }
                        LlmMode.OPENAI -> setRequestProperty("Authorization", "Bearer $apiKey")
                        LlmMode.OPENROUTER -> {
                            setRequestProperty("Authorization", "Bearer $apiKey")
                            setRequestProperty("HTTP-Referer", "https://github.com/redrealmlegit-debug/galaxy-agent")
                            setRequestProperty("X-Title", "Galaxy Agent")
                        }
                        LlmMode.OLLAMA -> {
                            if (apiKey.isNotBlank()) setRequestProperty("Authorization", "Bearer $apiKey")
                        }
                        LlmMode.LOCAL -> Unit
                    }
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val code = conn.responseCode
                val latency = System.currentTimeMillis() - start
                if (code !in 200..299) {
                    val rawErr = readStream(conn.errorStream)
                    val friendly = formatHttpError(mode, code, rawErr, safeLabel)
                    Log.w(TAG, "HTTP $code from $safeLabel (${latency}ms): $friendly")
                    lastResult = LlmResult(false, error = friendly, httpCode = code, endpoint = safeLabel, latencyMs = latency)
                    if (mode == LlmMode.GEMINI && code in listOf(400, 401, 403)) return lastResult
                    continue
                }
                val rawResp = readStream(conn.inputStream)
                if (rawResp.isBlank()) {
                    lastResult = LlmResult(false, error = "Empty HTTP $code response from $safeLabel", httpCode = code, endpoint = safeLabel, latencyMs = latency)
                    continue
                }
                val parsed = when (mode) {
                    LlmMode.GEMINI -> extractGemini(rawResp, safeLabel, code, latency)
                    LlmMode.CLAUDE -> extractClaude(rawResp, safeLabel, code, latency)
                    LlmMode.OLLAMA -> extractOllama(rawResp, safeLabel, code, latency)
                    LlmMode.OPENAI, LlmMode.OPENROUTER, LlmMode.LOCAL -> extractOpenAi(rawResp, safeLabel, code, latency)
                }
                if (parsed.success) {
                    Log.i(TAG, "LLM OK from $safeLabel (${latency}ms)")
                    return parsed
                }
                lastResult = parsed
            } catch (e: MalformedURLException) {
                return LlmResult(false, error = "Invalid URL '$safeLabel': ${e.message}", endpoint = safeLabel)
            } catch (e: ConnectException) {
                val hint = if (mode in setOf(LlmMode.LOCAL, LlmMode.OLLAMA)) {
                    "${mode.displayName} server refused connection at $safeLabel. Is the server running and reachable?"
                } else {
                    "Connection refused by $safeLabel: ${e.message}"
                }
                lastResult = LlmResult(false, error = hint, endpoint = safeLabel, latencyMs = System.currentTimeMillis() - start)
            } catch (e: SocketTimeoutException) {
                lastResult = LlmResult(false, error = "Timed out after ${timeoutMs / 1000}s ($safeLabel)", endpoint = safeLabel, latencyMs = System.currentTimeMillis() - start)
            } catch (e: UnknownHostException) {
                lastResult = LlmResult(false, error = "Host unreachable ($safeLabel). Check network/DNS.", endpoint = safeLabel, latencyMs = System.currentTimeMillis() - start)
            } catch (e: IOException) {
                lastResult = LlmResult(false, error = "Network error ($safeLabel): ${e.message ?: e.javaClass.simpleName}", endpoint = safeLabel, latencyMs = System.currentTimeMillis() - start)
            } catch (e: Exception) {
                Log.e(TAG, "Unexpected LLM error", e)
                lastResult = LlmResult(false, error = "Unexpected error ($safeLabel): ${e.message ?: e.javaClass.simpleName}", endpoint = safeLabel, latencyMs = System.currentTimeMillis() - start)
            } finally {
                conn?.disconnect()
            }
        }
        return lastResult
    }

    private fun normalizeEndpoint(mode: LlmMode, raw: String): String {
        val trimmed = raw.trim().trimEnd('/')
        return when (mode) {
            LlmMode.OLLAMA -> when {
                trimmed.endsWith("/api/chat") || trimmed.endsWith("/v1/chat/completions") -> trimmed
                trimmed.endsWith("/api") -> "$trimmed/chat"
                else -> "$trimmed/api/chat"
            }
            LlmMode.LOCAL -> if (trimmed.endsWith("/v1/chat/completions")) trimmed else "$trimmed/v1/chat/completions"
            else -> trimmed
        }
    }

    private fun buildOpenAiPayload(
        mode: LlmMode,
        model: String,
        systemPrompt: String,
        userMessage: String,
        screenshotBase64: String?
    ): String {
        val userContent: Any = if (mode.supportsVision && !screenshotBase64.isNullOrBlank()) {
            JSONArray().apply {
                put(JSONObject().put("type", "text").put("text", userMessage))
                put(
                    JSONObject()
                        .put("type", "image_url")
                        .put("image_url", JSONObject().put("url", "data:image/jpeg;base64,$screenshotBase64"))
                )
            }
        } else {
            userMessage
        }
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(JSONObject().put("role", "user").put("content", userContent))
        }
        return JSONObject()
            .put("model", model.ifBlank { "local" })
            .put("messages", messages)
            .put("temperature", 0.0)
            .toString()
    }

    private fun buildClaudePayload(
        model: String,
        systemPrompt: String,
        userMessage: String,
        screenshotBase64: String?
    ): String {
        val contentArr = JSONArray().apply {
            if (!screenshotBase64.isNullOrBlank()) {
                put(
                    JSONObject()
                        .put("type", "image")
                        .put(
                            "source",
                            JSONObject()
                                .put("type", "base64")
                                .put("media_type", "image/jpeg")
                                .put("data", screenshotBase64)
                        )
                )
            }
            put(JSONObject().put("type", "text").put("text", userMessage))
        }
        return JSONObject()
            .put("model", model.ifBlank { DEFAULT_CLAUDE_MODEL })
            .put("max_tokens", 1024)
            .put("system", systemPrompt)
            .put("messages", JSONArray().put(JSONObject().put("role", "user").put("content", contentArr)))
            .toString()
    }

    private fun buildOllamaPayload(
        model: String,
        systemPrompt: String,
        userMessage: String,
        screenshotBase64: String?
    ): String {
        val userObj = JSONObject().put("role", "user").put("content", userMessage)
        if (!screenshotBase64.isNullOrBlank()) {
            userObj.put("images", JSONArray().put(screenshotBase64))
        }
        val messages = JSONArray().apply {
            put(JSONObject().put("role", "system").put("content", systemPrompt))
            put(userObj)
        }
        return JSONObject()
            .put("model", model.ifBlank { DEFAULT_OLLAMA_MODEL })
            .put("stream", false)
            .put("messages", messages)
            .toString()
    }

    private fun buildGeminiPayload(
        systemPrompt: String,
        userMessage: String,
        screenshotBase64: String?,
        expectJson: Boolean
    ): String {
        val systemInstruction = JSONObject().put("parts", JSONArray().put(JSONObject().put("text", systemPrompt)))
        val parts = JSONArray().apply {
            put(JSONObject().put("text", userMessage))
            if (!screenshotBase64.isNullOrBlank()) {
                put(JSONObject().put("inlineData", JSONObject().put("mimeType", "image/jpeg").put("data", screenshotBase64)))
            }
        }
        val config = JSONObject().put("temperature", if (expectJson) 0.0 else 0.3)
        if (expectJson) config.put("responseMimeType", "application/json")
        return JSONObject()
            .put("systemInstruction", systemInstruction)
            .put("contents", JSONArray().put(JSONObject().put("role", "user").put("parts", parts)))
            .put("generationConfig", config)
            .toString()
    }

    private fun extractOpenAi(response: String, endpoint: String, code: Int, latency: Long): LlmResult = try {
        val json = JSONObject(response)
        val choices = json.optJSONArray("choices")
        if (choices == null || choices.length() == 0) {
            val err = json.optJSONObject("error")?.optString("message")
            LlmResult(false, error = err?.ifBlank { null } ?: "Response missing 'choices': ${response.take(180)}", httpCode = code, endpoint = endpoint, latencyMs = latency)
        } else {
            val first = choices.getJSONObject(0)
            val content = first.optJSONObject("message")?.optString("content") ?: first.optString("text", "")
            if (content.isBlank()) LlmResult(false, error = "Empty completion content", httpCode = code, endpoint = endpoint, latencyMs = latency)
            else LlmResult(true, content = content.trim(), httpCode = code, endpoint = endpoint, latencyMs = latency)
        }
    } catch (e: Exception) {
        LlmResult(false, error = "Malformed JSON: ${e.message}. Body: ${response.take(180)}", httpCode = code, endpoint = endpoint, latencyMs = latency)
    }

    private fun extractClaude(response: String, endpoint: String, code: Int, latency: Long): LlmResult = try {
        val json = JSONObject(response)
        val contentArr = json.optJSONArray("content")
        val text = buildString {
            if (contentArr != null) {
                for (i in 0 until contentArr.length()) {
                    val block = contentArr.optJSONObject(i) ?: continue
                    if (block.optString("type") == "text") append(block.optString("text"))
                }
            }
        }.trim()
        if (text.isBlank()) LlmResult(false, error = "Claude returned empty content: ${response.take(180)}", httpCode = code, endpoint = endpoint, latencyMs = latency)
        else LlmResult(true, content = text, httpCode = code, endpoint = endpoint, latencyMs = latency)
    } catch (e: Exception) {
        LlmResult(false, error = "Malformed Claude JSON: ${e.message}", httpCode = code, endpoint = endpoint, latencyMs = latency)
    }

    private fun extractOllama(response: String, endpoint: String, code: Int, latency: Long): LlmResult = try {
        val json = JSONObject(response)
        val content = json.optJSONObject("message")?.optString("content")?.trim()
            ?: json.optString("response", "").trim()
            ?: json.optJSONArray("choices")?.optJSONObject(0)?.optJSONObject("message")?.optString("content")?.trim()
            ?: ""
        if (content.isBlank()) {
            val err = json.optString("error", "")
            LlmResult(false, error = err.ifBlank { "Ollama returned empty message: ${response.take(180)}" }, httpCode = code, endpoint = endpoint, latencyMs = latency)
        } else {
            LlmResult(true, content = content, httpCode = code, endpoint = endpoint, latencyMs = latency)
        }
    } catch (e: Exception) {
        LlmResult(false, error = "Malformed Ollama JSON: ${e.message}", httpCode = code, endpoint = endpoint, latencyMs = latency)
    }

    private fun extractGemini(response: String, endpoint: String, code: Int, latency: Long): LlmResult = try {
        val json = JSONObject(response)
        val blockReason = json.optJSONObject("promptFeedback")?.optString("blockReason", "") ?: ""
        if (blockReason.isNotBlank()) {
            LlmResult(false, error = "Gemini blocked prompt: $blockReason", httpCode = code, endpoint = endpoint, latencyMs = latency)
        } else {
            val candidates = json.optJSONArray("candidates")
            val text = candidates?.optJSONObject(0)?.optJSONObject("content")?.optJSONArray("parts")?.optJSONObject(0)?.optString("text", "")?.trim() ?: ""
            if (text.isBlank()) LlmResult(false, error = "Gemini returned empty text", httpCode = code, endpoint = endpoint, latencyMs = latency)
            else LlmResult(true, content = text, httpCode = code, endpoint = endpoint, latencyMs = latency)
        }
    } catch (e: Exception) {
        LlmResult(false, error = "Malformed Gemini JSON: ${e.message}", httpCode = code, endpoint = endpoint, latencyMs = latency)
    }

    private fun formatHttpError(mode: LlmMode, code: Int, rawBody: String, endpoint: String): String {
        val apiMessage = runCatching {
            val json = JSONObject(rawBody)
            json.optJSONObject("error")?.optString("message") ?: json.optString("error").ifBlank { json.optString("message") }
        }.getOrNull()?.takeIf { it.isNotBlank() }

        val label = when (code) {
            400 -> "HTTP 400 Bad Request"
            401 -> "HTTP 401 Invalid ${mode.displayName} API key"
            403 -> "HTTP 403 ${mode.displayName} key rejected/restricted"
            404 -> "HTTP 404 Model/endpoint not found ($endpoint)"
            429 -> "HTTP 429 Quota/rate limit exceeded"
            in 500..599 -> "HTTP $code ${mode.displayName} server error"
            else -> "HTTP $code ($endpoint)"
        }
        val detail = apiMessage ?: rawBody.trim().take(180)
        return if (detail.isNotBlank()) "$label: $detail" else label
    }

    private fun hasNetworkConnection(): Boolean = try {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
        val caps = cm.getNetworkCapabilities(cm.activeNetwork ?: return false) ?: return false
        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    } catch (_: Exception) {
        true
    }

    private fun readStream(stream: InputStream?): String =
        stream?.use { BufferedReader(InputStreamReader(it, Charsets.UTF_8)).readText() } ?: ""
}

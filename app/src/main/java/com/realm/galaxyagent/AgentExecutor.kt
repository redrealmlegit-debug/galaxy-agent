package com.realm.galaxyagent

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class AgentAction(
    val action: String,
    val target: String = "",
    val x: Float = 0f,
    val y: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val text: String = "",
    val durationMs: Long = 300L
)

data class ExecutionResult(
    val success: Boolean,
    val summary: String,
    val detail: String = "",
    val usedFallback: Boolean = false
)

class AgentExecutor(
    private val appLauncher: AppLauncher,
    private val llmClient: LlmClient
) {
    companion object {
        private const val TAG = "GalaxyAgentExec"
    }

    // Execution lock preventing overlapping commands or button double-taps.
    private val executionLock = Mutex()

    fun isLocked(): Boolean = executionLock.isLocked

    suspend fun runCommand(
        rawCommand: String,
        mode: LlmMode,
        apiKey: String,
        localEndpoint: String,
        geminiModel: String,
        onLog: (String) -> Unit
    ): ExecutionResult {
        val command = rawCommand.trim()
        if (command.isEmpty()) {
            return ExecutionResult(false, "Enter a command first (e.g., \"open YouTube\")")
        }
        if (!executionLock.tryLock()) {
            return ExecutionResult(false, "Execution locked: another command is already running")
        }
        try {
            val backendDesc = when (mode) {
                LlmMode.LOCAL -> "Local (${localEndpoint.trim().ifEmpty { LlmClient.DEFAULT_LOCAL_ENDPOINT }})"
                LlmMode.GEMINI -> "Gemini (${geminiModel.trim().ifEmpty { LlmClient.DEFAULT_GEMINI_MODEL }})"
            }
            onLog("Start: \"$command\" via $backendDesc")

            val svc = AgentAccessibilityService.instance
            val screenContext = if (svc != null) {
                withContext(Dispatchers.IO) { svc.readScreenNodes() }
            } else {
                onLog("Note: AccessibilityService not connected (app launches & direct intents still work; screen/gesture actions need Accessibility).")
                ""
            }

            val llmResult = llmClient.ask(
                userCommand = command,
                screenContext = screenContext,
                modeOverride = mode,
                apiKeyOverride = apiKey,
                localEndpointOverride = localEndpoint,
                geminiModelOverride = geminiModel
            )

            if (llmResult.success) {
                onLog("LLM OK (${llmResult.endpoint}, ${llmResult.latencyMs}ms): ${llmResult.content}")
                val parsed = parseActionJson(llmResult.content)
                if (parsed == null) {
                    val direct = parseDirectCommand(command)
                    if (direct != null) {
                        onLog("Malformed LLM JSON; falling back to direct action '${direct.action}'")
                        val directRes = executeAction(direct, onLog)
                        return directRes.copy(
                            summary = "${directRes.summary} (LLM JSON was invalid)",
                            usedFallback = true
                        )
                    }
                    return ExecutionResult(
                        success = false,
                        summary = "LLM returned invalid JSON action",
                        detail = llmResult.content
                    )
                }
                return executeAction(parsed, onLog)
            }

            // LLM failed: surface the exact error loudly before checking direct command fallback.
            val llmErr = llmResult.error ?: "Unknown LLM error"
            Log.w(TAG, "LLM failed: $llmErr")
            onLog("LLM error: $llmErr")

            val direct = parseDirectCommand(command)
            if (direct != null) {
                onLog("Running direct fallback for '${direct.action}'${if (direct.target.isNotEmpty()) " (${direct.target})" else ""}...")
                val directRes = executeAction(direct, onLog)
                val note = if (directRes.success) {
                    "${directRes.summary} [Fallback — AI error: $llmErr]"
                } else {
                    "${directRes.summary} [AI error: $llmErr]"
                }
                return directRes.copy(
                    summary = note,
                    detail = llmErr,
                    usedFallback = true
                )
            }

            return ExecutionResult(false, llmErr, detail = llmErr)
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected execution failure", e)
            val msg = "Unexpected error: ${e.message ?: e.javaClass.simpleName}"
            onLog(msg)
            return ExecutionResult(false, msg)
        } finally {
            executionLock.unlock()
        }
    }

    suspend fun runQuickAction(actionName: String, onLog: (String) -> Unit): ExecutionResult {
        if (!executionLock.tryLock()) {
            return ExecutionResult(false, "Execution locked: wait for current command to finish")
        }
        return try {
            executeAction(AgentAction(action = actionName), onLog)
        } catch (e: Exception) {
            Log.e(TAG, "Quick action $actionName threw", e)
            ExecutionResult(false, "Action '$actionName' failed: ${e.message ?: e.javaClass.simpleName}")
        } finally {
            executionLock.unlock()
        }
    }

    private suspend fun executeAction(action: AgentAction, onLog: (String) -> Unit): ExecutionResult {
        val kind = action.action.trim().lowercase()
        onLog("Execute: $kind${if (action.target.isNotBlank()) " target=\"${action.target}\"" else ""}")

        return when (kind) {
            "open_app", "launch_app", "open" -> {
                val res = withContext(Dispatchers.Main) { appLauncher.openApp(action.target) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message, res.packageName ?: "")
            }
            "open_settings", "settings" -> {
                val res = withContext(Dispatchers.Main) { appLauncher.openSettingsScreen(action.target) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message)
            }
            "tap", "click" -> {
                val svc = requireService() ?: return missingServiceResult("tap")
                val ok = if (action.target.isNotBlank()) {
                    withContext(Dispatchers.IO) { svc.findAndClickNode(action.target) }
                } else {
                    svc.tapAt(action.x, action.y)
                }
                val label = if (action.target.isNotBlank()) "'${action.target}'" else "(${action.x.toInt()}, ${action.y.toInt()})"
                val msg = if (ok) "Tapped $label" else "Failed to tap $label (not found or gesture cancelled)"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "type", "input", "set_text" -> {
                val svc = requireService() ?: return missingServiceResult("type")
                val ok = withContext(Dispatchers.IO) { svc.setText(action.text) }
                val msg = if (ok) "Typed \"${action.text}\"" else "Failed to type: no focused or editable field found"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "swipe" -> {
                val svc = requireService() ?: return missingServiceResult("swipe")
                val ok = svc.swipe(action.x, action.y, action.x2, action.y2, action.durationMs)
                val msg = if (ok) "Swiped (${action.x.toInt()},${action.y.toInt()}) -> (${action.x2.toInt()},${action.y2.toInt()})" else "Swipe gesture failed or was cancelled"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "scroll_down" -> {
                val svc = requireService() ?: return missingServiceResult("scroll down")
                val ok = svc.scroll(forward = true)
                val msg = if (ok) "Scrolled down" else "Scroll down gesture failed"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "scroll_up" -> {
                val svc = requireService() ?: return missingServiceResult("scroll up")
                val ok = svc.scroll(forward = false)
                val msg = if (ok) "Scrolled up" else "Scroll up gesture failed"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "back" -> runGlobalAction("Back") { it.performBack() }.also { onLog(it.summary) }
            "home" -> runGlobalAction("Home") { it.performHome() }.also { onLog(it.summary) }
            "recents" -> runGlobalAction("Recents") { it.performRecents() }.also { onLog(it.summary) }
            "notifications" -> runGlobalAction("Notifications") { it.performNotifications() }.also { onLog(it.summary) }
            "quick_settings" -> runGlobalAction("Quick Settings") { it.performQuickSettings() }.also { onLog(it.summary) }
            "power_dialog", "power" -> runGlobalAction("Power Dialog") { it.performPowerDialog() }.also { onLog(it.summary) }
            "split_screen" -> runGlobalAction("Split Screen") { it.performToggleSplitScreen() }.also { onLog(it.summary) }
            "lock", "lock_screen" -> runGlobalAction("Lock Screen") { it.performLockScreen() }.also { onLog(it.summary) }
            "screenshot" -> runGlobalAction("Screenshot") { it.performTakeScreenshot() }.also { onLog(it.summary) }
            "done" -> {
                val msg = action.text.ifBlank { "Done" }
                onLog("Done: $msg")
                ExecutionResult(true, msg)
            }
            else -> {
                val msg = "Unsupported action '$kind'"
                onLog("Error: $msg")
                ExecutionResult(false, msg)
            }
        }
    }

    private fun runGlobalAction(label: String, block: (AgentAccessibilityService) -> Boolean): ExecutionResult {
        val svc = requireService() ?: return missingServiceResult(label)
        val ok = block(svc)
        return if (ok) {
            ExecutionResult(true, "Executed $label")
        } else {
            ExecutionResult(false, "$label action failed (may require higher Android version or active service)")
        }
    }

    private fun requireService(): AgentAccessibilityService? = AgentAccessibilityService.instance

    private fun missingServiceResult(action: String): ExecutionResult {
        return ExecutionResult(
            false,
            "Cannot run '$action': Accessibility Service is not connected. Tap 'Open Settings' and enable GalaxyAgent."
        )
    }

    internal fun parseActionJson(raw: String): AgentAction? {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        val jsonSlice = trimmed.substring(start, end + 1)
        return try {
            val obj = JSONObject(jsonSlice)
            val action = obj.optString("action", "").trim()
            if (action.isEmpty()) return null
            AgentAction(
                action = action,
                target = obj.optString("target", "").trim(),
                x = obj.optDouble("x", 0.0).takeIf { it.isFinite() }?.toFloat() ?: 0f,
                y = obj.optDouble("y", 0.0).takeIf { it.isFinite() }?.toFloat() ?: 0f,
                x2 = obj.optDouble("x2", 0.0).takeIf { it.isFinite() }?.toFloat() ?: 0f,
                y2 = obj.optDouble("y2", 0.0).takeIf { it.isFinite() }?.toFloat() ?: 0f,
                text = obj.optString("text", ""),
                durationMs = obj.optLong("duration_ms", 300L)
            )
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse action JSON: $jsonSlice", e)
            null
        }
    }

    internal fun parseDirectCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lower = cleaned.lowercase()
        return when {
            lower in listOf("lock", "lock screen", "lock phone", "lock device") ->
                AgentAction("lock_screen")
            lower in listOf("home", "go home", "home screen") ->
                AgentAction("home")
            lower in listOf("back", "go back") ->
                AgentAction("back")
            lower in listOf("recents", "recent apps", "app switcher", "overview") ->
                AgentAction("recents")
            lower in listOf("notifications", "open notifications", "show notifications", "notification shade") ->
                AgentAction("notifications")
            lower in listOf("quick settings", "open quick settings") ->
                AgentAction("quick_settings")
            lower in listOf("power", "power menu", "power dialog") ->
                AgentAction("power_dialog")
            lower in listOf("screenshot", "take screenshot", "take a screenshot") ->
                AgentAction("screenshot")
            lower in listOf("split screen", "toggle split screen") ->
                AgentAction("split_screen")
            lower in listOf("scroll down", "swipe up") ->
                AgentAction("scroll_down")
            lower in listOf("scroll up", "swipe down") ->
                AgentAction("scroll_up")
            lower.startsWith("open ") && lower.endsWith(" settings") -> {
                val target = cleaned.substring(5, cleaned.length - 9).trim()
                AgentAction("open_settings", target = target)
            }
            lower == "settings" || lower == "open settings" ->
                AgentAction("open_settings", target = "settings")
            lower.startsWith("open ") ->
                AgentAction("open_app", target = cleaned.substring(5).trim())
            lower.startsWith("launch ") ->
                AgentAction("open_app", target = cleaned.substring(7).trim())
            lower.startsWith("start ") ->
                AgentAction("open_app", target = cleaned.substring(6).trim())
            lower.startsWith("tap ") ->
                AgentAction("tap", target = cleaned.substring(4).trim())
            lower.startsWith("click ") ->
                AgentAction("tap", target = cleaned.substring(6).trim())
            lower.startsWith("type ") ->
                AgentAction("type", text = cleaned.substring(5))
            else -> null
        }
    }
}

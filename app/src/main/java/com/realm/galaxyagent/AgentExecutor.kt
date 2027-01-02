package com.realm.galaxyagent

import android.content.Context
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import android.util.Log
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import org.json.JSONObject

data class AgentAction(
    val action: String,
    val target: String = "",
    val state: String = "",
    val text: String = "",
    val submit: Boolean = false,
    val count: Int = 1,
    val x: Float = 0f,
    val y: Float = 0f,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val holdMs: Long = 550L,
    val durationMs: Long = 300L,
    val points: List<Pair<Float, Float>> = emptyList(),
    val reason: String = ""
)

data class ExecutionResult(
    val success: Boolean,
    val summary: String,
    val detail: String = "",
    val usedFallback: Boolean = false
)

enum class OverlayStatus { IDLE, RUNNING, LIVE, SUCCESS, WARNING, ERROR }

data class AgentBusState(
    val status: OverlayStatus = OverlayStatus.IDLE,
    val message: String = "Ready",
    val isRunning: Boolean = false,
    val isLiveActive: Boolean = false,
    val isOverlayActive: Boolean = false,
    val wakeStatus: String = "Wake word off",
    val isWakeActive: Boolean = false,
    val annotations: List<ScreenAnnotation> = emptyList(),
    val imageGallery: List<FoundImage> = emptyList(),
    val imageGallerySeq: Long = 0L,
    val latestFeedItems: List<FeedItem> = emptyList(),
    val latestFeedTitle: String = "",
    val latestFeedKind: String = "",
    val latestFeedSeq: Long = 0L,
    val activeGoal: String = "",
    val taskStartMs: Long = 0L,
    val elapsedMs: Long = 0L,
    val currentStep: Int = 0,
    val maxSteps: Int = 0,
    val stepsLog: List<String> = emptyList()
)

/** Shared live state between MainActivity, AgentExecutor, WakeWordManager, OverlayService, and LiveChipNotifier. */
object AgentStateBus {
    private val _state = MutableStateFlow(AgentBusState())
    val state: StateFlow<AgentBusState> = _state.asStateFlow()

    val stopFlag = AtomicBoolean(false)

    fun beginTask(goal: String, maxSteps: Int) {
        val now = System.currentTimeMillis()
        val cur = _state.value
        val next = cur.copy(
            status = OverlayStatus.RUNNING,
            message = "Starting: $goal",
            isRunning = true,
            activeGoal = goal,
            taskStartMs = now,
            elapsedMs = 0L,
            currentStep = 0,
            maxSteps = maxSteps,
            stepsLog = listOf("0.0s • Started")
        )
        _state.value = next
        LiveChipNotifier.postFromBus(next, force = true)
    }

    fun recordStep(step: Int, maxSteps: Int, detail: String) {
        val cur = _state.value
        val elapsed = if (cur.taskStartMs > 0L) (System.currentTimeMillis() - cur.taskStartMs).coerceAtLeast(0L) else 0L
        val line = "${LiveChipNotifier.formatDuration(elapsed)} • $detail"
        val nextLog = (cur.stepsLog + line).takeLast(12)
        val next = cur.copy(
            status = OverlayStatus.RUNNING,
            message = detail,
            isRunning = true,
            elapsedMs = elapsed,
            currentStep = step,
            maxSteps = maxSteps,
            stepsLog = nextLog
        )
        _state.value = next
        LiveChipNotifier.postFromBus(next, force = true)
    }

    fun update(
        status: OverlayStatus? = null,
        message: String? = null,
        isRunning: Boolean? = null,
        isLiveActive: Boolean? = null,
        isOverlayActive: Boolean? = null,
        wakeStatus: String? = null,
        isWakeActive: Boolean? = null
    ) {
        val cur = _state.value
        val resolvedRunning = isRunning ?: cur.isRunning
        val resolvedElapsed = if (cur.taskStartMs > 0L && cur.isRunning) {
            (System.currentTimeMillis() - cur.taskStartMs).coerceAtLeast(0L)
        } else {
            cur.elapsedMs
        }
        val nextLog = if (!message.isNullOrBlank() && message != cur.message && (cur.isRunning || resolvedRunning)) {
            val line = "${LiveChipNotifier.formatDuration(resolvedElapsed)} • ${message.take(72)}"
            (cur.stepsLog + line).takeLast(12)
        } else {
            cur.stepsLog
        }
        val next = cur.copy(
            status = status ?: cur.status,
            message = message ?: cur.message,
            isRunning = resolvedRunning,
            isLiveActive = isLiveActive ?: cur.isLiveActive,
            isOverlayActive = isOverlayActive ?: cur.isOverlayActive,
            wakeStatus = wakeStatus ?: cur.wakeStatus,
            isWakeActive = isWakeActive ?: cur.isWakeActive,
            elapsedMs = resolvedElapsed,
            stepsLog = nextLog
        )
        _state.value = next
        if (next.isRunning || next.isLiveActive || next.isWakeActive ||
            next.status == OverlayStatus.SUCCESS || next.status == OverlayStatus.ERROR || next.status == OverlayStatus.WARNING
        ) {
            LiveChipNotifier.postFromBus(next, force = (status != null || isRunning == false))
        }
    }

    fun setAnnotations(items: List<ScreenAnnotation>) {
        _state.value = _state.value.copy(annotations = items)
    }

    fun clearAnnotations() {
        if (_state.value.annotations.isNotEmpty()) {
            _state.value = _state.value.copy(annotations = emptyList())
        }
    }

    fun showImages(images: List<FoundImage>) {
        if (images.isEmpty()) return
        val cur = _state.value
        _state.value = cur.copy(imageGallery = images, imageGallerySeq = cur.imageGallerySeq + 1L)
    }

    fun clearImages() {
        if (_state.value.imageGallery.isNotEmpty()) {
            _state.value = _state.value.copy(imageGallery = emptyList())
        }
    }

    fun showFeedItems(items: List<FeedItem>, title: String, kind: String) {
        if (items.isEmpty()) return
        val cur = _state.value
        _state.value = cur.copy(
            latestFeedItems = items,
            latestFeedTitle = title,
            latestFeedKind = kind,
            latestFeedSeq = cur.latestFeedSeq + 1L
        )
    }

    fun clearFeedItems() {
        if (_state.value.latestFeedItems.isNotEmpty()) {
            _state.value = _state.value.copy(latestFeedItems = emptyList(), latestFeedTitle = "", latestFeedKind = "")
        }
    }

    fun requestStop() {
        stopFlag.set(true)
        update(message = "Stopping...")
    }

    fun clearStop() {
        stopFlag.set(false)
    }
}

private data class WhatsAppSendSpec(val contact: String, val message: String)

class AgentExecutor(
    private val context: Context,
    private val appLauncher: AppLauncher,
    private val llmClient: LlmClient
) {
    companion object {
        private const val TAG = "GalaxyAgentExec"
        private const val MAX_STEPS = 60
        private val VISION_PRIORITY_PACKAGES = listOf(
            "whatsapp", "w4b", "vidmate", "youtube", "morphe", "revanced", "tiktok", "instagram", "facebook", "chrome", "browser", "webview",
            "gallery", "photos", "camera", "pdf", "files", "myfiles", "subway", "surfer", "game", "farmer",
            "moviebox", "oneroom", "challegram", "telegram", "clock", "offlinegames", "offline", "watersort", "water.sort", "puzzle", "launcher"
        )
    }

    private val executionLock = Mutex()
    private var torchOn = false
    @Volatile
    private var activeGoalText: String = ""

    fun isLocked(): Boolean = executionLock.isLocked

    suspend fun runCommand(
        rawCommand: String,
        mode: LlmMode,
        apiKey: String,
        endpoint: String,
        model: String,
        useVision: Boolean,
        unlimitedSteps: Boolean = llmClient.getSavedUnlimitedSteps(),
        onLog: (String) -> Unit
    ): ExecutionResult {
        val command = rawCommand.trim()
        if (command.isEmpty()) {
            return ExecutionResult(false, "Enter a command first (e.g., \"open YouTube\")")
        }
        if (!executionLock.tryLock()) {
            return ExecutionResult(false, "Execution locked: another command is already running")
        }
        AgentStateBus.clearStop()
        activeGoalText = command
        AgentStateBus.beginTask(command, if (unlimitedSteps) 0 else MAX_STEPS)

        try {
            val directMemory = parseDirectMemoryCommand(command)
            if (directMemory != null) {
                onLog("Direct memory: ${directMemory.action}")
                return executeAction(directMemory, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directWidget = parseDirectWidgetCommand(command)
            if (directWidget != null) {
                onLog("Direct AI Widget Designer: \"${directWidget.text}\"")
                return executeAction(directWidget, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directMaps = parseDirectMapsCommand(command)
            if (directMaps != null) {
                onLog("Direct Google Maps: \"${directMaps.target}\"")
                return executeAction(directMaps, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directReminder = parseDirectReminderCommand(command)
            if (directReminder != null) {
                onLog("Direct Samsung Reminder: \"${directReminder.text}\"")
                return executeAction(directReminder, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directQa = parseDirectQuickQuestionCommand(command)
            if (directQa != null) {
                onLog("Direct Quick Answer (AI first, Google fallback): \"${directQa.text}\"")
                return executeAction(directQa, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.WARNING,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directStopwatch = parseDirectStopwatchCommand(command)
            if (directStopwatch != null) {
                onLog("Direct Clock stopwatch (state=${directStopwatch.state})")
                return executeAction(directStopwatch, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directTimer = parseDirectTimerCommand(command)
            if (directTimer != null) {
                onLog("Direct Clock timer: ${directTimer.durationMs / 1000L}s")
                return executeAction(directTimer, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directAlarms = parseDirectContinuousAlarmsCommand(command)
            if (directAlarms != null) {
                onLog("Direct Clock alarms: \"${directAlarms.text}\"")
                return executeAction(directAlarms, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directDraw = parseDirectDrawCommand(command)
            if (directDraw != null) {
                onLog("Direct screen draw: ${directDraw.action} \"${directDraw.text}\"")
                return executeAction(directDraw, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directFinder = parseDirectFinderCommand(command)
            if (directFinder != null) {
                onLog("Direct Samsung Finder launch")
                return executeAction(directFinder, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directPlayStore = parseDirectPlayStoreCommand(command)
            if (directPlayStore != null) {
                onLog("Direct Play Store search: \"${directPlayStore.target}\"")
                return executeAction(directPlayStore, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directGame = parseDirectGameCommand(command)
            if (directGame != null) {
                onLog("Direct Game Mode launch: \"${directGame.target}\"")
                return executeAction(directGame, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.LIVE else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directFindApp = parseDirectFindAppCommand(command)
            if (directFindApp != null) {
                onLog("Direct Samsung Finder search: \"${directFindApp.target}\"")
                return executeAction(directFindApp, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directMusic = parseDirectMusicCommand(command)
            if (directMusic != null) {
                onLog("Direct Poweramp music: \"${directMusic.target}\"")
                return executeAction(directMusic, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val directToggle = parseDirectToggleCommand(command)
            val directSimple = parseDirectSimpleCommand(command)
            val directWhatsApp = parseWhatsAppSendCommand(command)

            if (directToggle != null) {
                onLog("Direct toggle: ${directToggle.target} -> ${directToggle.state}")
                return executeAction(directToggle, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            if (directSimple != null && !isLikelyMultiStep(command)) {
                onLog("Direct command: ${directSimple.action}${if (directSimple.target.isNotEmpty()) " (${directSimple.target})" else ""}")
                return executeAction(directSimple, onLog).also { res ->
                    AgentStateBus.update(
                        status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                        message = res.summary,
                        isRunning = false
                    )
                }
            }

            val limitLabel = if (unlimitedSteps) "∞" else "$MAX_STEPS"
            val backendDesc = "${mode.displayName} ($model${if (mode.supportsVision && useVision) " + Vision" else ""})"
            onLog("Multi-step run (max $limitLabel steps): \"$command\" via $backendDesc")

            val history = mutableListOf<String>()
            var lastLlmError = ""
            var step = 0

            while (unlimitedSteps || step < MAX_STEPS) {
                step++
                if (AgentStateBus.stopFlag.get()) {
                    val stopped = ExecutionResult(false, "Stopped by user at step $step")
                    onLog(stopped.summary)
                    AgentStateBus.update(status = OverlayStatus.WARNING, message = stopped.summary, isRunning = false)
                    return stopped
                }

                val svc = AgentAccessibilityService.instance
                val activePkg = if (svc != null) withContext(Dispatchers.IO) { svc.activePackageName().lowercase() } else ""
                val screenContext = if (svc != null) {
                    withContext(Dispatchers.IO) { svc.readScreenNodes() }
                } else {
                    if (step == 1) onLog("Note: AccessibilityService not connected (enable for screen reading & auto-tapping).")
                    ""
                }

                val isVidMate = activePkg.contains("vidmate") || command.contains("vidmate", ignoreCase = true)
                val isSparseOrVideo = isVidMate ||
                    (activePkg.isNotBlank() && VISION_PRIORITY_PACKAGES.any { activePkg.contains(it) }) ||
                    screenContext.lines().count { it.isNotBlank() } < 8
                val shouldCaptureScreenshot = svc != null && mode.supportsVision && (useVision || isSparseOrVideo)
                val screenshot = if (shouldCaptureScreenshot) {
                    if (!useVision && isSparseOrVideo && step == 1) {
                        onLog("Auto-enabling screen screenshot for visual app (${activePkg.ifBlank { "VidMate/sparse UI" }})")
                    }
                    val capW = if (isVidMate) 1080 else 840
                    val capQ = if (isVidMate) 80 else 65
                    withContext(Dispatchers.IO) { svc?.takeScreenshotBase64(maxWidth = capW, quality = capQ) }
                } else null

                val isWhatsApp = activePkg.contains("whatsapp") || activePkg.contains("w4b")
                val saveGalleryGoal = isSaveToGalleryGoal(command)
                val pointGoal = isPointAtGoal(command)
                val expectedContact = extractExpectedWhatsAppContact(command)

                val contextPrefixes = mutableListOf<String>()
                UniversalLibrary.lookupSamsungSetting(command)?.let { route ->
                    contextPrefixes.add("✓ SAMSUNG ONE UI EXACT PATH: \"${route.title}\" is located at ${route.path}. Do NOT look in the wrong menu (e.g. Double tap to turn on/off screen is in Advanced features → Motions and gestures, NOT Display!).")
                }
                if (isVidMate && screenshot != null) {
                    contextPrefixes.add("⚠ VIDMATE VISUAL MODE: Read the attached screenshot FIRST before tapping! VidMate uses nested WebView/overlay players & fake/ad Download buttons. Ignore Sponsored cards, promo download agents, top-right badges, and MY FILES tab. Tap ONLY the real white downward-arrow-into-tray icon (↓ over [_]) right under the video thumbnail on the RIGHT side (left of ⋮).")
                } else if (isVidMate) {
                    contextPrefixes.add("⚠ VIDMATE NODE-TREE FALLBACK (screenshot blocked/FLAG_SECURE): Inspect the UI tree for player/detail download buttons (`btn_download`, `iv_download`, `dl_icon`, content-desc containing `Download` near the video title/right edge above comments — NEVER tap `MY FILES`, bottom nav, or ad banners with `Ad`/`Sponsored`/`Install`).")
                }
                if (isWhatsApp && saveGalleryGoal) {
                    val openHeader = withContext(Dispatchers.IO) { svc?.readWhatsAppHeaderTitle().orEmpty() }
                    val mediaThumbs = withContext(Dispatchers.IO) { svc?.listVisibleMediaBounds().orEmpty() }
                    if (openHeader.isNotBlank()) {
                        val wrongChat = expectedContact.isNotBlank() && !openHeader.contains(expectedContact, ignoreCase = true)
                        contextPrefixes.add(
                            if (wrongChat) {
                                "⛔ WRONG WHATSAPP CHAT/GROUP OPEN: Header is \"$openHeader\", but the user asked for \"$expectedContact\"! Press BACK immediately and open \"$expectedContact\"!"
                            } else {
                                "✓ WHATSAPP CHAT/GROUP HEADER: \"$openHeader\""
                            }
                        )
                    }
                    if (mediaThumbs.isNotEmpty()) {
                        val listed = mediaThumbs.mapIndexed { i, r ->
                            "#${i + 1} Center=(${r.centerX()},${r.centerY()}) [${r.left},${r.top},${r.right},${r.bottom}]"
                        }.joinToString(" | ")
                        contextPrefixes.add("📸 VISIBLE IMAGE THUMBNAILS (tap ONE to open photo viewer): $listed")
                    }
                    contextPrefixes.add(
                        "⚠ WHATSAPP SAVE-TO-GALLERY MODE: NEVER tap Forward, Share, or Send! Save strictly ONE image at a time: " +
                            "(1) Verify the open chat/group matches ${if (expectedContact.isNotBlank()) "\"$expectedContact\"" else "the requested sender/group"}. " +
                            "(2) Tap 1 image thumbnail (from VISIBLE IMAGE THUMBNAILS or screenshot). If it opens an album grid, tap 1 photo inside the album to enter the full-screen viewer. " +
                            "(3) Once the full-screen viewer is open, call {\"action\":\"save_whatsapp_image\"} (auto-reveals hidden toolbar, taps 3-dot More options ⋮, opens any nested More/More options submenu, and taps Save!). " +
                            "(4) Press \"back\" (or swipe to the next image) and repeat for each image."
                    )
                }
                if (pointGoal) {
                    val hintTarget = expectedContact.ifBlank { extractPointTargetPhrase(command) }
                    contextPrefixes.add(
                        "✓ POINTING MODE: When the target is visible on screen, return {\"action\":\"draw_box\",\"target\":\"${hintTarget.ifBlank { "exact visible label" }}\",\"text\":\"$hintTarget\"} so Galaxy Agent snaps the glowing box onto its EXACT real screen bounds. Do NOT guess random coordinates or draw a box while still on the wrong app/screen."
                    )
                }
                val enrichedScreenContext = if (contextPrefixes.isNotEmpty()) {
                    contextPrefixes.joinToString("\n") + "\n" + screenContext
                } else screenContext

                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Step $step/$limitLabel: thinking...")

                val llmResult = llmClient.askNextStep(
                    goal = command,
                    stepNumber = step,
                    maxSteps = if (unlimitedSteps) 9999 else MAX_STEPS,
                    history = history,
                    screenContext = enrichedScreenContext,
                    screenshotBase64 = screenshot,
                    modeOverride = mode,
                    apiKeyOverride = apiKey,
                    endpointOverride = endpoint,
                    modelOverride = model
                )

                if (!llmResult.success) {
                    lastLlmError = llmResult.error ?: "Unknown LLM error"
                    onLog("Step $step LLM error: $lastLlmError")

                    // On Step 1 failure, use smart deterministic multi-step fallback if available!
                    if (step == 1 && directWhatsApp != null) {
                        onLog("AI unavailable; running built-in WhatsApp workflow for '${directWhatsApp.contact}'...")
                        val waRes = runWhatsAppWorkflow(directWhatsApp, onLog)
                        val msg = if (waRes.success) {
                            "${waRes.summary} [Fallback — AI error: $lastLlmError]"
                        } else {
                            "${waRes.summary} [AI error: $lastLlmError]"
                        }
                        val out = waRes.copy(summary = msg, detail = lastLlmError, usedFallback = true)
                        AgentStateBus.update(
                            status = if (out.success) OverlayStatus.WARNING else OverlayStatus.ERROR,
                            message = out.summary,
                            isRunning = false
                        )
                        return out
                    }
                    if (step == 1 && directSimple != null) {
                        onLog("AI unavailable; running direct fallback '${directSimple.action}'...")
                        val simpleRes = executeAction(directSimple, onLog)
                        val out = simpleRes.copy(
                            summary = "${simpleRes.summary} [Fallback — AI error: $lastLlmError]",
                            detail = lastLlmError,
                            usedFallback = true
                        )
                        AgentStateBus.update(
                            status = if (out.success) OverlayStatus.WARNING else OverlayStatus.ERROR,
                            message = out.summary,
                            isRunning = false
                        )
                        return out
                    }
                    val fail = ExecutionResult(false, lastLlmError, detail = lastLlmError)
                    AgentStateBus.update(status = OverlayStatus.ERROR, message = fail.summary, isRunning = false)
                    return fail
                }

                onLog("Step $step LLM (${llmResult.latencyMs}ms): ${llmResult.content}")
                val batch = parseActionsBatch(llmResult.content)
                if (batch.isEmpty()) {
                    history.add("Step $step: Invalid JSON returned")
                    onLog("Step $step: malformed JSON action")
                    if (step == 1 && directWhatsApp != null) {
                        val waRes = runWhatsAppWorkflow(directWhatsApp, onLog)
                        AgentStateBus.update(
                            status = if (waRes.success) OverlayStatus.WARNING else OverlayStatus.ERROR,
                            message = waRes.summary,
                            isRunning = false
                        )
                        return waRes.copy(usedFallback = true)
                    }
                    continue
                }

                var lastKind = ""
                var lastDuration = 300L
                for ((idx, parsed) in batch.withIndex()) {
                    if (AgentStateBus.stopFlag.get()) {
                        val stopped = ExecutionResult(false, "Stopped by user at step $step")
                        onLog(stopped.summary)
                        AgentStateBus.update(status = OverlayStatus.WARNING, message = stopped.summary, isRunning = false)
                        return stopped
                    }
                    val kind = parsed.action.trim().lowercase()
                    lastKind = kind
                    lastDuration = parsed.durationMs
                    if (kind == "done") {
                        val doneMsg = parsed.text.ifBlank { parsed.reason.ifBlank { "Completed \"$command\"" } }
                        onLog("Done: $doneMsg")
                        AgentStateBus.update(status = OverlayStatus.SUCCESS, message = doneMsg, isRunning = false)
                        return ExecutionResult(true, doneMsg)
                    }
                    if (kind == "fail") {
                        val failMsg = parsed.text.ifBlank { parsed.reason.ifBlank { "Agent could not complete task" } }
                        onLog("Failed: $failMsg")
                        AgentStateBus.update(status = OverlayStatus.ERROR, message = failMsg, isRunning = false)
                        return ExecutionResult(false, failMsg)
                    }
                    if (kind == "ask_user" || kind == "ask") {
                        val askRes = executeAction(parsed, onLog)
                        AgentStateBus.update(status = OverlayStatus.WARNING, message = askRes.summary, isRunning = false)
                        return askRes
                    }

                    val stepLabel = if (batch.size > 1) "Step $step.${idx + 1}: $kind" else "Step $step: $kind"
                    AgentStateBus.recordStep(
                        step = step,
                        maxSteps = if (unlimitedSteps) 0 else MAX_STEPS,
                        detail = "$stepLabel${if (parsed.target.isNotBlank()) " ${parsed.target}" else ""}"
                    )
                    val stepRes = executeAction(parsed, onLog)
                    val coordTag = if (parsed.x > 0f) "@${parsed.x.toInt()},${parsed.y.toInt()}" else ""
                    val entry = "$stepLabel (${parsed.target} $coordTag): ${if (stepRes.success) "OK" else "FAIL"} - ${stepRes.summary}"
                    history.add(entry)
                    if (kind == "tap" && parsed.x > 0f && history.size >= 2) {
                        val prev = history[history.size - 2]
                        val prevCoord = Regex("""@(\d+),(\d+)""").find(prev)
                        if (prevCoord != null) {
                            val px = prevCoord.groupValues[1].toFloatOrNull() ?: -999f
                            val py = prevCoord.groupValues[2].toFloatOrNull() ?: -999f
                            if (kotlin.math.abs(px - parsed.x) < 48f && kotlin.math.abs(py - parsed.y) < 48f) {
                                history.add("WARNING: Repeated tap near ($coordTag) — look closely at the screenshot and choose a DIFFERENT button!")
                                onLog("Guard: detected repeated tap near $coordTag; asking AI to re-examine screenshot")
                            }
                        }
                    }

                    if (idx < batch.lastIndex) {
                        delay(if (kind == "long_press" || kind == "long_click") 450L else 280L)
                    }
                }

                // Settle time between UI transitions.
                val settleMs = when (lastKind) {
                    "open_app", "launch_app", "open", "toggle_setting" -> 1250L
                    "share", "open_more_menu", "more_menu" -> 750L
                    "wait" -> lastDuration.coerceIn(300L, 4000L)
                    else -> 650L
                }
                delay(settleMs)
            }

            val maxMsg = "Stopped after reaching max $MAX_STEPS steps. Last error: ${lastLlmError.ifBlank { "goal not marked done" }}"
            onLog(maxMsg)
            AgentStateBus.update(status = OverlayStatus.WARNING, message = maxMsg, isRunning = false)
            return ExecutionResult(false, maxMsg)
        } catch (e: Exception) {
            Log.e(TAG, "Unexpected execution failure", e)
            val msg = "Unexpected error: ${e.message ?: e.javaClass.simpleName}"
            onLog(msg)
            AgentStateBus.update(status = OverlayStatus.ERROR, message = msg, isRunning = false)
            return ExecutionResult(false, msg)
        } finally {
            activeGoalText = ""
            AgentStateBus.update(isRunning = false)
            executionLock.unlock()
        }
    }

    suspend fun runQuickAction(actionName: String, onLog: (String) -> Unit): ExecutionResult {
        if (!executionLock.tryLock()) {
            return ExecutionResult(false, "Execution locked: wait for current command to finish")
        }
        AgentStateBus.clearStop()
        AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Running $actionName...", isRunning = true)
        return try {
            val res = executeAction(AgentAction(action = actionName), onLog)
            AgentStateBus.update(
                status = if (res.success) OverlayStatus.SUCCESS else OverlayStatus.ERROR,
                message = res.summary,
                isRunning = false
            )
            res
        } catch (e: Exception) {
            Log.e(TAG, "Quick action $actionName threw", e)
            val msg = "Action '$actionName' failed: ${e.message ?: e.javaClass.simpleName}"
            AgentStateBus.update(status = OverlayStatus.ERROR, message = msg, isRunning = false)
            ExecutionResult(false, msg)
        } finally {
            AgentStateBus.update(isRunning = false)
            executionLock.unlock()
        }
    }

    /** Executes one parsed action inside the live loop (used by OverlayService Auto-Act). */
    suspend fun executeSingleAction(action: AgentAction, onLog: (String) -> Unit): ExecutionResult {
        if (!executionLock.tryLock()) {
            return ExecutionResult(false, "Execution locked")
        }
        return try {
            executeAction(action, onLog)
        } finally {
            executionLock.unlock()
        }
    }

    private suspend fun runWhatsAppWorkflow(spec: WhatsAppSendSpec, onLog: (String) -> Unit): ExecutionResult {
        val svc = requireService()
            ?: return ExecutionResult(false, "Enable Accessibility Service to send WhatsApp messages automatically.")

        onLog("WA 1/5: Opening WhatsApp...")
        val launch = withContext(Dispatchers.Main) { appLauncher.openApp("WhatsApp") }
        if (!launch.success) return ExecutionResult(false, launch.message)
        delay(1400)
        if (AgentStateBus.stopFlag.get()) return ExecutionResult(false, "Stopped by user")

        onLog("WA 2/5: Opening search...")
        val searchClicked = withContext(Dispatchers.IO) {
            svc.findAndClickAny(listOf("Search", "Search…", "menuitem_search", "search_input", "Ask Meta AI or Search"))
        }
        if (!searchClicked) return ExecutionResult(false, "Opened WhatsApp, but couldn't find the Search button.")
        delay(700)

        onLog("WA 3/5: Typing contact \"${spec.contact}\"...")
        val typedContact = withContext(Dispatchers.IO) {
            svc.setText(spec.contact, targetQuery = "search", submit = false)
        }
        if (!typedContact) return ExecutionResult(false, "Couldn't type contact name '${spec.contact}' into WhatsApp search.")
        delay(1100)
        if (AgentStateBus.stopFlag.get()) return ExecutionResult(false, "Stopped by user")

        onLog("WA 4/5: Selecting \"${spec.contact}\"...")
        val contactClicked = withContext(Dispatchers.IO) {
            svc.findAndClickNode(spec.contact, skipEditable = true)
        }
        if (!contactClicked) return ExecutionResult(false, "Couldn't find contact '${spec.contact}' in WhatsApp search results.")
        delay(1000)

        onLog("WA 5/5: Typing & sending message...")
        val typedMsg = withContext(Dispatchers.IO) {
            svc.setText(spec.message, targetQuery = "message", submit = false)
        }
        if (!typedMsg) return ExecutionResult(false, "Opened chat with '${spec.contact}', but couldn't type message.")
        delay(500)

        val sent = withContext(Dispatchers.IO) {
            svc.findAndClickAny(listOf("Send", "send"))
        }
        return if (sent) {
            val msg = "Sent \"${spec.message}\" to ${spec.contact} on WhatsApp"
            onLog("Success: $msg")
            ExecutionResult(true, msg)
        } else {
            ExecutionResult(false, "Typed message to '${spec.contact}', but couldn't tap Send button.")
        }
    }

    private suspend fun executeAction(action: AgentAction, onLog: (String) -> Unit): ExecutionResult {
        val kind = action.action.trim().lowercase()
        onLog("Execute: $kind${if (action.target.isNotBlank()) " target=\"${action.target}\"" else ""}${if (action.state.isNotBlank()) " state=${action.state}" else ""}")

        return when (kind) {
            "open_app", "launch_app", "open" -> {
                val res = withContext(Dispatchers.Main) { appLauncher.openApp(action.target) }
                if (res.success) {
                    onLog("Success: ${res.message}")
                    ExecutionResult(true, res.message, res.packageName ?: "")
                } else {
                    onLog("Not matched directly (${res.message}); trying Samsung Finder -> Play Store...")
                    val findRes = withContext(Dispatchers.IO) { appLauncher.findApp(action.target) }
                    onLog(if (findRes.success) "Success: ${findRes.message}" else "Error: ${findRes.message}")
                    ExecutionResult(findRes.success, findRes.message, findRes.packageName ?: "", usedFallback = true)
                }
            }
            "open_maps", "maps" -> {
                val query = action.target.ifBlank { action.text }
                val res = withContext(Dispatchers.Main) { appLauncher.openMapsSearch(query) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message, res.packageName ?: "")
            }
            "open_reminder", "set_reminder", "reminder" -> {
                val details = action.text.ifBlank { action.target }
                val res = withContext(Dispatchers.IO) { appLauncher.openSamsungReminder(details) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message, res.packageName ?: "")
            }
            "remember", "save_memory" -> {
                val fact = action.text.ifBlank { action.target }.trim()
                val entry = MemoryStore(context).add(fact)
                val msg = if (entry != null) "Remembered: \"${entry.text}\"" else "Nothing to remember"
                onLog(msg)
                ExecutionResult(entry != null, msg)
            }
            "forget", "delete_memory" -> {
                val q = action.target.ifBlank { action.text }.trim()
                val removed = MemoryStore(context).removeMatching(q)
                val msg = if (removed > 0) "Forgot $removed memory item(s) matching \"$q\"" else "No memory matched \"$q\""
                onLog(msg)
                ExecutionResult(removed > 0, msg)
            }
            "create_widget", "design_widget" -> {
                val prompt = action.text.ifBlank { action.target }.ifBlank { "Dark cyan hub with Photos, Gallery, Clock, YouTube Morphe" }
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "AI designing widget...")
                val res = llmClient.designWidget(prompt)
                if (!res.success) {
                    val msg = "Widget AI error: ${res.error ?: "Configure an AI API key in Settings"}"
                    onLog("Error: $msg")
                    ExecutionResult(false, msg)
                } else {
                    val cfg = WidgetCatalog.parseAiWidgetJson(res.content)
                    if (cfg == null) {
                        val msg = "Could not parse AI widget design"
                        onLog("Error: $msg")
                        ExecutionResult(false, msg)
                    } else {
                        WidgetCatalog.save(context, cfg)
                        GalaxyWidgetProvider.updateAllWidgets(context)
                        val pinned = withContext(Dispatchers.Main) { GalaxyWidgetProvider.pinToHomeScreen(context) }
                        val msg = "Created widget \"${cfg.title}\"${if (pinned) " — confirm pin on Home!" else " (saved in Widgets tab)"}"
                        onLog("Success: $msg")
                        ExecutionResult(true, msg)
                    }
                }
            }
            "ask_qa", "quick_answer" -> {
                val q = action.text.ifBlank { action.target }
                val ql = q.lowercase()
                // Direct personalized News RSS with real thumbnails & summaries!
                if (Regex("""\b(?:news|discover|headlines)\b""").containsMatchIn(ql)) {
                    AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Fetching personalized news...")
                    val topic = q.replace(Regex("""(?i)\b(?:tell|me|the|latest|today's|news|from|my|google|discover|headlines|please)\b"""), "").trim()
                    val items = GoogleServicesHelper.fetchTopNews(context, topic, limit = 16)
                    if (items.isNotEmpty()) {
                        AgentStateBus.showFeedItems(items, if (topic.isNotBlank()) "News: $topic" else "Your News", "news")
                        val summary = items.take(6).mapIndexed { i, it -> "${i + 1}. ${it.title} (${it.source})" }.joinToString("\n")
                        onLog("News Headlines (${items.size} with thumbnails):\n$summary")
                        return ExecutionResult(true, "Loaded ${items.size} news articles — tap any card below!")
                    }
                }
                // Direct YouTube Subscriptions (Videos OR Shorts!) without opening YouTube!
                if (Regex("""\b(?:what'?s\s+new|latest|new\s+videos?|shorts?|load\s+vid|load\s+shorts?)\b""").containsMatchIn(ql) &&
                    Regex("""\b(?:yt|youtube|subscription|subscriptions|shorts?|videos?)\b""").containsMatchIn(ql)
                ) {
                    val kind = if (Regex("""\bshorts?\b""").containsMatchIn(ql)) YouTubeFeedKind.SHORTS else YouTubeFeedKind.VIDEOS
                    AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Loading YouTube ${kind.label}...")
                    val (vids, errs) = GoogleServicesHelper.fetchYouTubeFeedDetailed(context, kind, limitPerChannel = 15)
                    if (vids.isNotEmpty()) {
                        AgentStateBus.showFeedItems(
                            vids,
                            "YouTube ${kind.label}",
                            if (kind == YouTubeFeedKind.SHORTS) "shorts" else "videos"
                        )
                        val summary = vids.take(6).mapIndexed { i, it -> "${i + 1}. ${it.title} — ${it.source}" }.joinToString("\n")
                        onLog("YouTube ${kind.label} (${vids.size}):\n$summary")
                        return ExecutionResult(true, "Loaded ${vids.size} YouTube ${kind.label.lowercase()} — tap any thumbnail to copy & open in Morphe!")
                    } else {
                        val msg = if (errs.isNotEmpty()) errs.joinToString("; ")
                        else "No YouTube channels added yet. Go to Settings → Google & Feeds and add @MKBHD (or share any channel/video)!"
                        onLog(msg)
                        return ExecutionResult(false, msg)
                    }
                }

                val wantsShow = Regex("""\b(?:show\s*me|show|draw|picture|photo|pic|image|display)\b""").containsMatchIn(ql)
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Asking AI: $q...")
                val res = llmClient.answerQuickQuestion(q)
                if (res.success && res.content.isNotBlank()) {
                    val ans = res.content.trim()
                    ensureOverlayForDrawing()
                    if (wantsShow) {
                        val subjectQuery = ans
                            .replace(Regex("""(?i)\b(?:was|were|is|are|the|president|of|united states|us|on|in|as of|from|may|january|february|march|april|june|july|august|september|october|november|december|\d{4})\b"""), " ")
                            .replace(Regex("""[^a-zA-Z0-9\s.'-]"""), " ")
                            .replace(Regex("""\s+"""), " ")
                            .trim()
                            .split(' ')
                            .take(4)
                            .joinToString(" ")
                            .ifBlank { ans.take(32) }
                        val found = ImageFinderHelper.fetchImage(context, subjectQuery)
                            ?: ImageFinderHelper.fetchImage(context, ans.take(40))
                        if (found != null) {
                            AgentStateBus.showImages(listOf(found.copy(subtitle = ans.take(56))))
                            onLog("Success: $ans (+ image shown)")
                            return ExecutionResult(true, ans)
                        }
                    }
                    AgentStateBus.setAnnotations(
                        listOf(ScreenAnnotation(AnnotationKind.TEXT, 500f, 420f, label = ans.take(64), colorHex = android.graphics.Color.parseColor("#64FFDA"), normalized = true))
                    )
                    onLog("Success: $ans")
                    ExecutionResult(true, ans)
                } else {
                    onLog("AI answer unavailable (${res.error}); opening Google search fallback...")
                    val g = withContext(Dispatchers.Main) { appLauncher.openGoogleSearch(q) }
                    ensureOverlayForDrawing()
                    AgentStateBus.setAnnotations(
                        listOf(ScreenAnnotation(AnnotationKind.BOX, 50f, 190f, 950f, 410f, "Answer here", android.graphics.Color.parseColor("#00E5FF"), normalized = true))
                    )
                    ExecutionResult(g.success, g.message, usedFallback = true)
                }
            }
            "open_finder", "samsung_finder" -> {
                val res = withContext(Dispatchers.IO) { appLauncher.openFinderOnly() }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message, res.packageName ?: "")
            }
            "play_store", "search_play_store" -> {
                val res = withContext(Dispatchers.Main) { appLauncher.openPlayStoreSearch(action.target.ifBlank { action.text }) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message)
            }
            "open_stopwatch", "stopwatch" -> {
                val autoStart = action.state.equals("start", true) || action.state.isBlank()
                val res = withContext(Dispatchers.IO) { appLauncher.openStopwatch(autoStart) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message, res.packageName ?: "")
            }
            "find_app", "search_app" -> {
                val res = withContext(Dispatchers.IO) { appLauncher.findApp(action.target.ifBlank { action.text }) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message, res.packageName ?: "")
            }
            "set_timer", "timer" -> {
                val seconds = ((action.durationMs / 1000L).toInt()).coerceAtLeast(1)
                val label = action.target.ifBlank { "Galaxy Timer" }
                val res = withContext(Dispatchers.Main) { appLauncher.startTimer(seconds, label) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message, res.packageName ?: "")
            }
            "set_alarm", "alarm" -> {
                val h = action.x.toInt().coerceIn(0, 23)
                val m = action.y.toInt().coerceIn(0, 59)
                val days = if (action.text.contains("daily", true) || action.text.contains("every day", true)) {
                    arrayListOf(Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY, Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY)
                } else null
                val ok = withContext(Dispatchers.Main) {
                    appLauncher.setSingleAlarm(h, m, days, action.target.ifBlank { "Galaxy Alarm" }, skipUi = false)
                }
                val msg = if (ok) String.format(Locale.US, "Set alarm for %02d:%02d", h, m) else "Could not open Clock to set alarm"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "set_alarms", "continuous_alarms" -> executeContinuousAlarms(action.text.ifBlank { action.target }, onLog)
            "play_game", "launch_game" -> {
                val gameQuery = action.target.ifBlank { action.text }.ifBlank { "10,000 Offline Games" }
                val launchRes = withContext(Dispatchers.Main) { appLauncher.openApp(gameQuery) }
                onLog(if (launchRes.success) "Launched game: ${launchRes.message}" else "Game launch fallback: ${launchRes.message}")
                if (launchRes.success) {
                    val lower = gameQuery.lowercase()
                    val strategy = if (lower.contains("subway") || lower.contains("surfer") || lower.contains("temple")) {
                        GameModeStrategy.TURBO_REFLEX
                    } else {
                        GameModeStrategy.PUZZLE_SMART
                    }
                    delay(2200L)
                    OverlayService.startGameMode(context, gameQuery, strategy.name)
                    val msg = "Launched $gameQuery & started Game Mode (${strategy.label})"
                    onLog(msg)
                    ExecutionResult(true, msg, launchRes.packageName ?: "")
                } else {
                    ExecutionResult(false, launchRes.message)
                }
            }
            "open_settings", "settings" -> {
                val res = withContext(Dispatchers.Main) { appLauncher.openSettingsScreen(action.target) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message)
            }
            "toggle_setting", "toggle" -> executeToggleSetting(action.target, action.state, onLog)
            "mobile_data" -> executeToggleSetting("mobile_data", "on", onLog)
            "play_music", "music", "play" -> {
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Playing in Poweramp...")
                val res = withContext(Dispatchers.Main) { appLauncher.playMusicInPoweramp(action.target.ifBlank { action.text }) }
                onLog(if (res.success) "Success: ${res.message}" else "Error: ${res.message}")
                ExecutionResult(res.success, res.message, res.packageName ?: "")
            }
            "tap", "click" -> {
                val svc = requireService() ?: return missingServiceResult("tap")
                val targetLower = action.target.trim().lowercase()
                val activePkgNow = withContext(Dispatchers.IO) { svc.activePackageName().lowercase() }
                val inWhatsApp = activePkgNow.contains("whatsapp") || activePkgNow.contains("w4b")
                if (inWhatsApp && isSaveToGalleryGoal(activeGoalText)) {
                    val forbidden = listOf("forward", "send", "share", "share via", "send to")
                    if (forbidden.any { targetLower == it || targetLower.startsWith("$it ") }) {
                        val msg = "Blocked '${action.target}': to save WhatsApp images to Gallery, tap 1 image → 3-dot More menu (⋮) → Save (never Forward/Share/Send)."
                        onLog(msg)
                        return ExecutionResult(false, msg)
                    }
                }
                val label = if (action.target.isNotBlank()) "'${action.target}'" else "(${action.x.toInt()}, ${action.y.toInt()})"
                val taps = action.count.coerceIn(1, 20)
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = if (taps > 1) "Tapping $label x$taps..." else "Tapping $label...")
                val ok = if (taps > 1) {
                    if (action.target.isNotBlank()) svc.multiTapNode(action.target, taps) else svc.multiTapAt(action.x, action.y, taps)
                } else if (action.target.isNotBlank()) {
                    svc.findAndTapAny(listOf(action.target))
                } else {
                    svc.tapAt(action.x, action.y)
                }
                val msg = if (ok) "Tapped $label${if (taps > 1) " x$taps" else ""}" else "Failed to tap $label"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "multi_tap", "multitap", "rapid_tap" -> {
                val svc = requireService() ?: return missingServiceResult("multi_tap")
                val taps = (if (action.count > 1) action.count else 7).coerceIn(2, 20)
                val label = if (action.target.isNotBlank()) "'${action.target}'" else "(${action.x.toInt()}, ${action.y.toInt()})"
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Multi-tapping $label x$taps...")
                val ok = if (action.target.isNotBlank()) {
                    svc.multiTapNode(action.target, taps)
                } else {
                    svc.multiTapAt(action.x, action.y, taps)
                }
                val msg = if (ok) "Multi-tapped $label x$taps" else "Failed to multi-tap $label"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "long_press", "long_click", "hold" -> {
                val svc = requireService() ?: return missingServiceResult("long_press")
                val label = if (action.target.isNotBlank()) "'${action.target}'" else "(${action.x.toInt()}, ${action.y.toInt()})"
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Long-pressing $label...")
                val ok = if (action.target.isNotBlank()) {
                    svc.longClickNode(action.target)
                } else {
                    svc.longPressAt(action.x, action.y, if (action.durationMs >= 450L) action.durationMs else 720L)
                }
                val msg = if (ok) "Long-pressed $label" else "Failed to long-press $label"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "open_more_menu", "more_menu", "overflow" -> {
                val svc = requireService() ?: return missingServiceResult("open_more_menu")
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Opening More menu (⋮)...")
                val activePkgNow = withContext(Dispatchers.IO) { svc.activePackageName().lowercase() }
                val inWhatsApp = activePkgNow.contains("whatsapp") || activePkgNow.contains("w4b")
                var ok = withContext(Dispatchers.IO) { svc.openMoreMenu() }
                if (!ok && inWhatsApp) {
                    // Photo viewer toolbar auto-hides — tap center once to reveal it, then retry!
                    val dm = context.resources.displayMetrics
                    svc.tapAt(dm.widthPixels * 0.5f, dm.heightPixels * 0.48f)
                    delay(420L)
                    ok = withContext(Dispatchers.IO) { svc.openMoreMenu() }
                }
                if (!ok && inWhatsApp) {
                    // Final fallback: tap top-right ⋮ icon zone in full-screen viewer.
                    ok = svc.tapTopRightOverflowFallback()
                    if (ok) delay(480L)
                }
                val msg = if (ok) "Opened More options (⋮) menu" else "Could not find More options (⋮) button — make sure the photo is open full-screen"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "save_whatsapp_image", "save_image", "save_media" -> {
                val svc = requireService() ?: return missingServiceResult("save_whatsapp_image")
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Saving WhatsApp image (More → Save)...")
                val saveLabels = listOf("Save", "Save to gallery", "Save image", "Save photo", "Save to device", "Download")
                val moreSubLabels = listOf("More options", "More")

                // 1) If Save is already visible in an open menu, tap it right away.
                var savedHit = withContext(Dispatchers.IO) { svc.tapMenuItemByLabels(saveLabels, minTopPx = 120) }
                if (savedHit != null) {
                    val msg = "Tapped '$savedHit' — image saved to Gallery"
                    onLog(msg)
                    return ExecutionResult(true, msg)
                }

                // 2) Open top-right More options (⋮), revealing hidden viewer toolbar if needed.
                var menuOpen = withContext(Dispatchers.IO) { svc.openMoreMenu() }
                if (!menuOpen) {
                    val dm = context.resources.displayMetrics
                    svc.tapAt(dm.widthPixels * 0.5f, dm.heightPixels * 0.48f)
                    delay(440L)
                    menuOpen = withContext(Dispatchers.IO) { svc.openMoreMenu() }
                }
                if (!menuOpen) {
                    menuOpen = svc.tapTopRightOverflowFallback()
                }
                delay(550L)

                // 3) Check for Save directly inside the first dropdown menu.
                savedHit = withContext(Dispatchers.IO) { svc.tapMenuItemByLabels(saveLabels, minTopPx = 160) }
                if (savedHit != null) {
                    val msg = "Opened More (⋮) and tapped '$savedHit' — saved to Gallery"
                    onLog(msg)
                    return ExecutionResult(true, msg)
                }

                // 4) Nested submenu flow: tap "More" / "More options" INSIDE the dropdown (below toolbar), then tap "Save"!
                val subHit = withContext(Dispatchers.IO) { svc.tapMenuItemByLabels(moreSubLabels, minTopPx = 190) }
                if (subHit != null) {
                    onLog("Opened nested '$subHit' submenu inside WhatsApp menu...")
                    delay(550L)
                    savedHit = withContext(Dispatchers.IO) { svc.tapMenuItemByLabels(saveLabels, minTopPx = 160) }
                    if (savedHit != null) {
                        val msg = "Tapped More → '$subHit' → '$savedHit' — saved to Gallery"
                        onLog(msg)
                        return ExecutionResult(true, msg)
                    }
                }

                val failMsg = "Could not find 'Save' inside WhatsApp's More options menu. Make sure a single image is open full-screen (not the album grid or chat list)."
                onLog(failMsg)
                ExecutionResult(false, failMsg)
            }
            "share" -> {
                val svc = requireService() ?: return missingServiceResult("share")
                val activePkgNow = withContext(Dispatchers.IO) { svc.activePackageName().lowercase() }
                if ((activePkgNow.contains("whatsapp") || activePkgNow.contains("w4b")) && isSaveToGalleryGoal(activeGoalText)) {
                    val msg = "Blocked 'share': user asked to save WhatsApp images to Gallery, not send/forward them. Tap 1 image → open_more_menu (⋮) → tap 'Save'."
                    onLog(msg)
                    return ExecutionResult(false, msg)
                }
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Sharing...")
                val directShare = withContext(Dispatchers.IO) {
                    svc.findAndClickAny(listOf("Share", "Share via", "share_button", "action_share"), skipEditable = true)
                }
                if (directShare) {
                    val msg = "Tapped Share"
                    onLog(msg)
                    ExecutionResult(true, msg)
                } else {
                    val openedMore = withContext(Dispatchers.IO) { svc.openMoreMenu() }
                    if (!openedMore) {
                        val msg = "Share not visible and More options (⋮) menu not found"
                        onLog(msg)
                        ExecutionResult(false, msg)
                    } else {
                        delay(650)
                        val menuShare = withContext(Dispatchers.IO) {
                            svc.findAndClickAny(listOf("Share", "Share PDF", "Share file", "Send file"), skipEditable = true)
                        }
                        val msg = if (menuShare) "Opened More menu (⋮) and tapped Share" else "Opened More menu (⋮), but Share option was not found"
                        onLog(msg)
                        ExecutionResult(menuShare, msg)
                    }
                }
            }
            "type", "input", "set_text" -> {
                val svc = requireService() ?: return missingServiceResult("type")
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Fill: \"${action.text.take(40)}\"")
                val ok = svc.focusAndSetText(action.text, targetQuery = action.target.ifBlank { null }, submit = action.submit)
                val msg = if (ok) "Filled \"${action.text}\"" else "Failed to fill: no editable field found"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "press_enter", "enter", "submit" -> {
                val svc = requireService() ?: return missingServiceResult("press_enter")
                val ok = withContext(Dispatchers.IO) { svc.pressEnter() }
                val msg = if (ok) "Pressed Enter" else "Failed to press Enter (API 30+ required)"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "swipe" -> {
                val svc = requireService() ?: return missingServiceResult("swipe")
                val ok = svc.swipe(action.x, action.y, action.x2, action.y2, action.durationMs)
                val msg = if (ok) "Swiped" else "Swipe gesture failed"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "drag", "drag_select", "bulk_select" -> {
                val svc = requireService() ?: return missingServiceResult("drag")
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Dragging to select...")
                val ok = if (action.points.size >= 2) {
                    svc.dragWaypoints(action.points, holdMs = action.holdMs, segmentMs = action.durationMs.coerceIn(180L, 1200L))
                } else {
                    svc.drag(action.x, action.y, action.x2, action.y2, holdMs = action.holdMs, moveMs = action.durationMs.coerceIn(220L, 1500L))
                }
                val msg = if (ok) "Drag selection completed" else "Drag gesture failed"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "scroll_down" -> {
                val svc = requireService() ?: return missingServiceResult("scroll down")
                val ok = svc.scroll(forward = true)
                val msg = if (ok) "Scrolled down" else "Scroll down failed"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "scroll_up" -> {
                val svc = requireService() ?: return missingServiceResult("scroll up")
                val ok = svc.scroll(forward = false)
                val msg = if (ok) "Scrolled up" else "Scroll up failed"
                onLog(msg)
                ExecutionResult(ok, msg)
            }
            "wait" -> {
                delay(action.durationMs.coerceIn(250L, 4000L))
                ExecutionResult(true, "Waited")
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
            "draw_box", "box", "highlight", "point" -> {
                ensureOverlayForDrawing()
                val label = action.text.ifBlank { action.reason.ifBlank { action.target } }
                val res = resolveGroundedAnnotationBox(action, kind == "point")
                if (res == null) {
                    val miss = "Target '${label.ifBlank { action.target }}' is not visible on screen right now — scroll or open the right screen first (no random box drawn)."
                    onLog(miss)
                    ExecutionResult(false, miss)
                } else {
                    AgentStateBus.setAnnotations(listOf(res))
                    val modeTag = if (!res.normalized) " (snapped to element)" else ""
                    val msg = "Highlighted box on screen$modeTag${if (label.isNotBlank()) ": $label" else ""}"
                    onLog(msg)
                    ExecutionResult(true, msg)
                }
            }
            "draw_arrow", "arrow" -> {
                ensureOverlayForDrawing()
                val label = action.text.ifBlank { action.reason.ifBlank { action.target } }
                val ann = ScreenAnnotation(
                    kind = AnnotationKind.ARROW,
                    x1 = if (action.x > 0f) action.x else 220f,
                    y1 = if (action.y > 0f) action.y else 320f,
                    x2 = if (action.x2 > 0f) action.x2 else 760f,
                    y2 = if (action.y2 > 0f) action.y2 else 520f,
                    label = label,
                    colorHex = android.graphics.Color.parseColor("#FFAB40"),
                    normalized = action.x <= 1000f && action.y <= 1000f && action.x2 <= 1000f && action.y2 <= 1000f
                )
                AgentStateBus.setAnnotations(listOf(ann))
                val msg = "Drew arrow on screen${if (label.isNotBlank()) ": $label" else ""}"
                onLog(msg)
                ExecutionResult(true, msg)
            }
            "circle", "draw_circle" -> {
                ensureOverlayForDrawing()
                val label = action.text.ifBlank { action.reason.ifBlank { action.target } }
                val ann = ScreenAnnotation(
                    kind = AnnotationKind.CIRCLE,
                    x1 = if (action.x > 0f) action.x else 500f,
                    y1 = if (action.y > 0f) action.y else 460f,
                    x2 = if (action.x2 > 0f) action.x2 else 180f,
                    label = label,
                    colorHex = android.graphics.Color.parseColor("#7C4DFF"),
                    normalized = action.x <= 1000f && action.y <= 1000f
                )
                AgentStateBus.setAnnotations(listOf(ann))
                val msg = "Drew circle on screen${if (label.isNotBlank()) ": $label" else ""}"
                onLog(msg)
                ExecutionResult(true, msg)
            }
            "draw_line", "line" -> {
                ensureOverlayForDrawing()
                val label = action.text.ifBlank { action.reason.ifBlank { action.target } }
                val ann = ScreenAnnotation(
                    kind = AnnotationKind.LINE,
                    x1 = if (action.x > 0f) action.x else 180f,
                    y1 = if (action.y > 0f) action.y else 480f,
                    x2 = if (action.x2 > 0f) action.x2 else 820f,
                    y2 = if (action.y2 > 0f) action.y2 else 480f,
                    label = label,
                    colorHex = android.graphics.Color.parseColor("#64FFDA"),
                    normalized = action.x <= 1000f && action.y <= 1000f && action.x2 <= 1000f && action.y2 <= 1000f
                )
                AgentStateBus.setAnnotations(listOf(ann))
                val msg = "Drew line on screen"
                onLog(msg)
                ExecutionResult(true, msg)
            }
            "draw_triangle", "triangle" -> {
                ensureOverlayForDrawing()
                val label = action.text.ifBlank { action.reason.ifBlank { action.target } }
                AgentStateBus.setAnnotations(
                    listOf(
                        ScreenAnnotation(
                            kind = AnnotationKind.TRIANGLE,
                            x1 = if (action.x > 0f) action.x else 500f,
                            y1 = if (action.y > 0f) action.y else 470f,
                            x2 = if (action.x2 > 0f) action.x2 else 220f,
                            label = label,
                            colorHex = android.graphics.Color.parseColor("#00E5FF"),
                            normalized = true
                        )
                    )
                )
                ExecutionResult(true, "Drew triangle on screen").also { onLog(it.summary) }
            }
            "draw_star", "star" -> {
                ensureOverlayForDrawing()
                val label = action.text.ifBlank { action.reason.ifBlank { action.target } }
                AgentStateBus.setAnnotations(
                    listOf(
                        ScreenAnnotation(
                            kind = AnnotationKind.STAR,
                            x1 = if (action.x > 0f) action.x else 500f,
                            y1 = if (action.y > 0f) action.y else 470f,
                            x2 = if (action.x2 > 0f) action.x2 else 220f,
                            label = label,
                            colorHex = android.graphics.Color.parseColor("#FFD54F"),
                            normalized = true
                        )
                    )
                )
                ExecutionResult(true, "Drew star on screen").also { onLog(it.summary) }
            }
            "draw_heart", "heart" -> {
                ensureOverlayForDrawing()
                val label = action.text.ifBlank { action.reason.ifBlank { action.target } }
                AgentStateBus.setAnnotations(
                    listOf(
                        ScreenAnnotation(
                            kind = AnnotationKind.HEART,
                            x1 = if (action.x > 0f) action.x else 500f,
                            y1 = if (action.y > 0f) action.y else 470f,
                            x2 = if (action.x2 > 0f) action.x2 else 210f,
                            label = label,
                            colorHex = android.graphics.Color.parseColor("#FF5C8A"),
                            normalized = true
                        )
                    )
                )
                ExecutionResult(true, "Drew heart on screen").also { onLog(it.summary) }
            }
            "draw_text", "text_overlay" -> {
                ensureOverlayForDrawing()
                val text = action.text.ifBlank { action.target.ifBlank { action.reason } }
                AgentStateBus.setAnnotations(
                    listOf(
                        ScreenAnnotation(
                            kind = AnnotationKind.TEXT,
                            x1 = if (action.x > 0f) action.x else 500f,
                            y1 = if (action.y > 0f) action.y else 440f,
                            label = text,
                            colorHex = android.graphics.Color.parseColor("#00E5FF"),
                            normalized = true
                        )
                    )
                )
                val msg = "Drew \"$text\" on screen"
                onLog(msg)
                ExecutionResult(true, msg)
            }
            "draw_sketch", "sketch", "draw_pokemon" -> {
                ensureOverlayForDrawing()
                val subject = action.text.ifBlank { action.target.ifBlank { action.reason } }.trim()
                val lowerSubj = subject.lowercase()
                val wantsVectorOnly = kind == "sketch" || lowerSubj.startsWith("sketch ") || lowerSubj.startsWith("outline ")

                // 1a) Exact textbook 2D chemical structures ONLY for explicit "sketch ..." mode;
                // normal "draw benzene" MUST strictly fetch & display a verified internet image!
                if (wantsVectorOnly) {
                    UniversalLibrary.buildMoleculeSpec(subject)?.let { mol ->
                        AgentStateBus.setAnnotations(
                            listOf(
                                ScreenAnnotation(
                                    kind = AnnotationKind.SKETCH,
                                    x1 = 0f,
                                    y1 = 0f,
                                    label = "${mol.name} — ${mol.dimensionLabel}",
                                    colorHex = mol.accentHex,
                                    normalized = true,
                                    paths = mol.paths
                                )
                            )
                        )
                        val msg = "Sketched ${mol.name} (${mol.dimensionLabel})"
                        onLog("Success: $msg")
                        return ExecutionResult(true, msg)
                    }
                }

                // 1b) ALWAYS draw exact mathematical geometric shapes (with user dimensions!) no matter what!
                if (UniversalLibrary.isShapeRequest(subject)) {
                    val spec = UniversalLibrary.buildShapeSpec(subject)
                    if (spec != null) {
                        AgentStateBus.setAnnotations(
                            listOf(
                                ScreenAnnotation(
                                    kind = AnnotationKind.SKETCH,
                                    x1 = 0f,
                                    y1 = 0f,
                                    label = "${spec.name} (${spec.dimensionLabel})",
                                    colorHex = spec.accentHex,
                                    normalized = true,
                                    paths = spec.paths
                                )
                            )
                        )
                        val msg = "Drew ${spec.name} (${spec.dimensionLabel})"
                        onLog("Success: $msg")
                        return ExecutionResult(true, msg)
                    }
                }

                if (!wantsVectorOnly) {
                    // 2) Generation/series requests (e.g. "all Samsung S series phones" -> S1..S26 Ultra in order!).
                    val series = UniversalLibrary.expandSeriesRequest(subject)
                    if (series != null) {
                        AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Loading ${series.first} (${series.second.size} models)...")
                        val imgs = ImageFinderHelper.fetchSeries(context, series.second)
                        if (imgs.isNotEmpty()) {
                            AgentStateBus.showImages(imgs)
                            val msg = "Showing ${imgs.size} models from ${series.first} (use Prev/Next!)"
                            onLog("Success: $msg")
                            return ExecutionResult(true, msg)
                        }
                    }

                    // 3) Full 1,025-Pokémon Pokédex (strict official internet artwork — NEVER random drawings!).
                    if (kind == "draw_pokemon" || lowerSubj.contains("pokemon") || lowerSubj.contains("pokémon") || PokedexHelper.isKnownPokemon(context, subject)) {
                        AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Finding official Pokémon art: $subject...")
                        val entry = PokedexHelper.fetchPokemon(context, subject)
                        if (entry != null) {
                            AgentStateBus.showImages(
                                listOf(
                                    FoundImage(
                                        title = entry.badgeTitle,
                                        subtitle = entry.typesLabel,
                                        accentColor = entry.colorHex,
                                        bitmap = entry.bitmap,
                                        sourceUrl = "https://www.pokemon.com/us/pokedex/${entry.displayName.lowercase()}",
                                        transparentFriendly = true
                                    )
                                )
                            )
                            val msg = "Showed ${entry.badgeTitle} (${entry.typesLabel})"
                            onLog("Success: $msg")
                            return ExecutionResult(true, msg)
                        }
                        // Strict internet fallback for Pokémon (never doodle random lines!).
                        val fallbackPoke = ImageFinderHelper.fetchImage(context, "$subject pokemon")
                        if (fallbackPoke != null) {
                            AgentStateBus.showImages(listOf(fallbackPoke))
                            val msg = "Showed ${fallbackPoke.title}"
                            onLog("Success: $msg")
                            return ExecutionResult(true, msg)
                        }
                        val err = "Could not find internet artwork for Pokémon \"$subject\" — check internet connection."
                        onLog("Error: $err")
                        return ExecutionResult(false, err)
                    }

                    // 4) Universal reviewed picture finder (Benzene SVG structure, MKBHD logo, Mrwhosetheboss, cars, animals, plants, leaders!).
                    AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Searching & verifying image: $subject...")
                    val img = ImageFinderHelper.fetchImage(context, subject)
                    if (img != null) {
                        AgentStateBus.showImages(listOf(img))
                        val msg = "Showed ${img.title} (${ImageFinderHelper.currentTargetResolution(context).label})"
                        onLog("Success: $msg")
                        return ExecutionResult(true, msg)
                    }
                    // Strictly NO ugly random doodle fallback when user wanted a real internet picture!
                    val err = "No verified image found on the internet for \"$subject\". Try rephrasing or check connection."
                    onLog("Error: $err")
                    return ExecutionResult(false, err)
                }

                // 5) Explicit vector sketch mode ("sketch cat" / "outline house").
                val preset = SketchPresets.byName(subject)
                if (preset != null) {
                    AgentStateBus.setAnnotations(
                        listOf(
                            ScreenAnnotation(
                                kind = AnnotationKind.SKETCH,
                                x1 = 0f,
                                y1 = 0f,
                                label = subject.replaceFirstChar { it.uppercase() },
                                colorHex = android.graphics.Color.parseColor("#64FFDA"),
                                normalized = true,
                                paths = preset
                            )
                        )
                    )
                    val msg = "Sketched $subject on screen!"
                    onLog("Success: $msg")
                    ExecutionResult(true, msg)
                } else {
                    AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Sketching $subject...")
                    val aiRes = llmClient.generateDrawingSketch(subject)
                    val parsedPaths = if (aiRes.success) parseSketchPaths(aiRes.content) else null
                    if (parsedPaths != null && parsedPaths.first.isNotEmpty()) {
                        AgentStateBus.setAnnotations(
                            listOf(
                                ScreenAnnotation(
                                    kind = AnnotationKind.SKETCH,
                                    x1 = 0f,
                                    y1 = 0f,
                                    label = subject.replaceFirstChar { it.uppercase() },
                                    colorHex = parsedPaths.second,
                                    normalized = true,
                                    paths = parsedPaths.first
                                )
                            )
                        )
                        val msg = "Sketched $subject (${parsedPaths.first.size} strokes)!"
                        onLog("Success: $msg")
                        ExecutionResult(true, msg)
                    } else {
                        val err = "Could not sketch \"$subject\": ${aiRes.error ?: "no valid strokes"}"
                        onLog("Error: $err")
                        ExecutionResult(false, err)
                    }
                }
            }
            "ask_user", "ask" -> {
                val question = action.text.ifBlank { action.reason.ifBlank { "Need your confirmation on screen" } }
                if (action.x > 0f || action.y > 0f) {
                    val hasEnd = action.x2 > 0f && action.y2 > 0f
                    AgentStateBus.setAnnotations(
                        listOf(
                            ScreenAnnotation(
                                kind = if (hasEnd) AnnotationKind.BOX else AnnotationKind.CIRCLE,
                                x1 = action.x,
                                y1 = action.y,
                                x2 = if (hasEnd) action.x2 else 85f,
                                y2 = if (hasEnd) action.y2 else 0f,
                                label = question,
                                colorHex = android.graphics.Color.parseColor("#FFD740"),
                                normalized = action.x <= 1000f && action.y <= 1000f && action.x2 <= 1000f && action.y2 <= 1000f
                            )
                        )
                    )
                }
                AgentStateBus.update(status = OverlayStatus.WARNING, message = "Question: $question")
                onLog("Ask user: $question")
                ExecutionResult(true, "Asked user: $question")
            }
            "clear_marks", "clear_overlay" -> {
                AgentStateBus.clearAnnotations()
                ExecutionResult(true, "Cleared screen drawings")
            }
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

    private suspend fun executeToggleSetting(targetRaw: String, stateRaw: String, onLog: (String) -> Unit): ExecutionResult {
        val target = targetRaw.trim().lowercase()
        val desiredOn: Boolean? = when (stateRaw.trim().lowercase()) {
            "on", "enable", "true" -> true
            "off", "disable", "false" -> false
            else -> null
        }

        // Flashlight works directly via CameraManager (no Accessibility required).
        if (target.contains("flash") || target.contains("torch")) {
            val enable = desiredOn ?: !torchOn
            return toggleFlashlight(enable).also { onLog(it.summary) }
        }

        val svc = requireService() ?: return missingServiceResult("toggle $target")

        val (openAction, labels, displayName) = when {
            target.contains("hotspot") || target.contains("tether") -> Triple(
                { appLauncher.openHotspotSettings() },
                listOf("Mobile Hotspot", "Portable hotspot", "Wi-Fi hotspot", "Wi-Fi Hotspot", "Hotspot"),
                "Mobile Hotspot"
            )
            target.contains("data") || target.contains("mobile_data") -> Triple(
                { appLauncher.openMobileDataSettings() },
                listOf("Mobile data", "Use mobile data", "Data usage", "SIM data"),
                "Mobile Data"
            )
            target.contains("wifi") || target.contains("wi-fi") -> Triple(
                { appLauncher.openSettingsScreen("wifi") },
                listOf("Wi-Fi", "WiFi", "Use Wi-Fi"),
                "Wi-Fi"
            )
            target.contains("bluetooth") -> Triple(
                { appLauncher.openSettingsScreen("bluetooth") },
                listOf("Bluetooth", "Use Bluetooth"),
                "Bluetooth"
            )
            target.contains("airplane") || target.contains("flight") -> Triple(
                { appLauncher.openSettingsScreen("airplane mode") },
                listOf("Airplane mode", "Flight mode"),
                "Airplane Mode"
            )
            target.contains("dnd") || target.contains("do not disturb") -> Triple(
                { appLauncher.openSettingsScreen("dnd") },
                listOf("Do not disturb", "Do Not Disturb"),
                "Do Not Disturb"
            )
            else -> Triple(
                { appLauncher.openSettingsScreen(target) },
                listOf(targetRaw.trim()),
                targetRaw.ifBlank { "Setting" }
            )
        }

        // For Mobile Data on Samsung One UI, Quick Settings tile is far more reliable than Data Roaming/Connections screens.
        if (target.contains("data") || target.contains("mobile_data")) {
            onLog("Opening Quick Settings to flip Mobile Data tile...")
            svc.performQuickSettings()
            delay(750L)
            var qsRes = withContext(Dispatchers.IO) { svc.toggleQuickSettingsTile(labels, desiredOn) }
            if (qsRes.status == SwitchStatus.NOT_FOUND) {
                // Swipe down once more to expand the full Quick Settings grid.
                val dm = svc.resources.displayMetrics
                svc.swipe(dm.widthPixels * 0.5f, dm.heightPixels * 0.25f, dm.widthPixels * 0.5f, dm.heightPixels * 0.72f, 260L)
                delay(650L)
                qsRes = withContext(Dispatchers.IO) { svc.toggleQuickSettingsTile(labels, desiredOn) }
            }
            when (qsRes.status) {
                SwitchStatus.ALREADY_SET -> {
                    val stateTxt = if (qsRes.isOnAfter == true) "ON" else "OFF"
                    svc.performBack()
                    val msg = "$displayName is already $stateTxt"
                    onLog("Success: $msg")
                    return ExecutionResult(true, msg)
                }
                SwitchStatus.TOGGLED -> {
                    val stateTxt = qsRes.isOnAfter?.let { if (it) " ON" else " OFF" } ?: ""
                    delay(350L)
                    svc.performBack()
                    val msg = "Turned $displayName$stateTxt"
                    onLog("Success: $msg")
                    return ExecutionResult(true, msg)
                }
                else -> {
                    svc.performBack()
                    delay(350L)
                }
            }
        }

        val openRes = withContext(Dispatchers.Main) { openAction() }
        if (!openRes.success) {
            return ExecutionResult(false, openRes.message)
        }
        onLog("Opened $displayName screen; locating switch...")

        // Poll up to 4 seconds for the exact labeled switch on the Settings screen.
        val allowBlind = target.contains("wifi") || target.contains("wi-fi") || target.contains("bluetooth") || target.contains("hotspot")
        val attempts = 8
        for (attempt in 1..attempts) {
            if (AgentStateBus.stopFlag.get()) return ExecutionResult(false, "Stopped by user")
            delay(500)
            val toggleRes = withContext(Dispatchers.IO) { svc.toggleLabeledSwitch(labels, desiredOn, allowBlindSwitchFallback = allowBlind) }
            when (toggleRes.status) {
                SwitchStatus.ALREADY_SET -> {
                    val stateTxt = if (toggleRes.isOnAfter == true) "ON" else "OFF"
                    val msg = "$displayName is already $stateTxt"
                    onLog("Success: $msg")
                    return ExecutionResult(true, msg)
                }
                SwitchStatus.TOGGLED -> {
                    val stateTxt = toggleRes.isOnAfter?.let { if (it) " ON" else " OFF" } ?: ""
                    val msg = "Turned $displayName$stateTxt"
                    onLog("Success: $msg")
                    return ExecutionResult(true, msg)
                }
                SwitchStatus.FAILED -> {
                    if (attempt == attempts) {
                        val msg = "$displayName switch found, but failed to flip: ${toggleRes.message}"
                        onLog("Error: $msg")
                        return ExecutionResult(false, msg)
                    }
                }
                SwitchStatus.NOT_FOUND -> Unit
            }
        }
        val msg = "Opened $displayName settings, but couldn't locate the toggle switch on screen."
        onLog("Error: $msg")
        return ExecutionResult(false, msg)
    }

    private fun toggleFlashlight(enable: Boolean): ExecutionResult {
        return try {
            val cm = context.getSystemService(Context.CAMERA_SERVICE) as CameraManager
            val cameraId = cm.cameraIdList.firstOrNull { id ->
                cm.getCameraCharacteristics(id).get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            } ?: return ExecutionResult(false, "No camera flash found on device")
            cm.setTorchMode(cameraId, enable)
            torchOn = enable
            ExecutionResult(true, "Turned Flashlight ${if (enable) "ON" else "OFF"}")
        } catch (e: Exception) {
            Log.e(TAG, "toggleFlashlight failed", e)
            ExecutionResult(false, "Flashlight error: ${e.message}")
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
        val enabledInSettings = AgentAccessibilityService.isEnabledInSettings(context)
        val msg = if (enabledInSettings) {
            "Cannot run '$action': Accessibility is ON in Settings but stuck/unbound. Turn Galaxy Agent Accessibility OFF and back ON in Settings to reconnect."
        } else {
            "Cannot run '$action': Accessibility Service is not enabled. Enable Galaxy Agent in Accessibility Settings."
        }
        return ExecutionResult(false, msg)
    }

    private fun parseSketchPaths(raw: String): Pair<List<List<Pair<Float, Float>>>, Int>? {
        val start = raw.indexOf('{')
        val end = raw.lastIndexOf('}')
        if (start < 0 || end <= start) return null
        return try {
            val obj = JSONObject(raw.substring(start, end + 1))
            val colorStr = obj.optString("color", "#64FFDA").trim()
            val color = runCatching { android.graphics.Color.parseColor(colorStr) }.getOrDefault(android.graphics.Color.parseColor("#64FFDA"))
            val arr = obj.optJSONArray("paths") ?: return null
            val rawStrokes = mutableListOf<List<Pair<Float, Float>>>()
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = Float.MIN_VALUE
            var maxY = Float.MIN_VALUE
            for (i in 0 until arr.length()) {
                val polyArr = arr.optJSONArray(i) ?: continue
                val pts = mutableListOf<Pair<Float, Float>>()
                for (j in 0 until polyArr.length()) {
                    val p = polyArr.optJSONArray(j) ?: continue
                    if (p.length() >= 2) {
                        val px = p.optDouble(0, Double.NaN)
                        val py = p.optDouble(1, Double.NaN)
                        if (px.isFinite() && py.isFinite()) {
                            val fx = px.toFloat()
                            val fy = py.toFloat()
                            pts.add(fx to fy)
                            if (fx < minX) minX = fx
                            if (fy < minY) minY = fy
                            if (fx > maxX) maxX = fx
                            if (fy > maxY) maxY = fy
                        }
                    }
                }
                if (pts.size >= 2) rawStrokes.add(pts)
            }
            if (rawStrokes.isEmpty()) return null
            val bw = (maxX - minX).coerceAtLeast(1f)
            val bh = (maxY - minY).coerceAtLeast(1f)
            // Uniformly scale & center ANY coordinate range cleanly into 120..880 (preserving aspect ratio!).
            val scale = 760f / maxOf(bw, bh)
            val cx = (minX + maxX) * 0.5f
            val cy = (minY + maxY) * 0.5f
            val normalized = rawStrokes.map { stroke ->
                stroke.map { (x, y) ->
                    (500f + (x - cx) * scale).coerceIn(60f, 940f) to (500f + (y - cy) * scale).coerceIn(60f, 940f)
                }
            }
            normalized to color
        } catch (_: Exception) {
            null
        }
    }

    internal fun parseActionsBatch(raw: String): List<AgentAction> {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start < 0 || end <= start) return emptyList()
        val jsonSlice = trimmed.substring(start, end + 1)
        return try {
            val obj = JSONObject(jsonSlice)
            val arr = obj.optJSONArray("actions")
            if (arr != null && arr.length() > 0) {
                val out = mutableListOf<AgentAction>()
                for (i in 0 until arr.length()) {
                    val item = arr.optJSONObject(i) ?: continue
                    parseActionObj(item)?.let { out.add(it) }
                }
                if (out.isNotEmpty()) return out
            }
            parseActionObj(obj)?.let { listOf(it) } ?: emptyList()
        } catch (e: Exception) {
            Log.w(TAG, "Failed to parse action batch JSON: $jsonSlice", e)
            emptyList()
        }
    }

    internal fun parseActionJson(raw: String): AgentAction? = parseActionsBatch(raw).firstOrNull()

    private fun parseActionObj(obj: JSONObject): AgentAction? {
        val action = obj.optString("action", "").trim()
        if (action.isEmpty()) return null
        val pts = mutableListOf<Pair<Float, Float>>()
        val ptsArr = obj.optJSONArray("points")
        if (ptsArr != null) {
            for (i in 0 until ptsArr.length()) {
                val p = ptsArr.optJSONArray(i) ?: continue
                if (p.length() >= 2) {
                    val px = p.optDouble(0, Double.NaN)
                    val py = p.optDouble(1, Double.NaN)
                    if (px.isFinite() && py.isFinite()) pts.add(px.toFloat() to py.toFloat())
                }
            }
        }
        return AgentAction(
            action = action,
            target = obj.optString("target", "").trim(),
            state = obj.optString("state", "").trim(),
            text = obj.optString("text", ""),
            submit = obj.optBoolean("submit", false),
            count = obj.optInt("count", 1).coerceIn(1, 20),
            x = obj.optDouble("x", 0.0).takeIf { it.isFinite() }?.toFloat() ?: 0f,
            y = obj.optDouble("y", 0.0).takeIf { it.isFinite() }?.toFloat() ?: 0f,
            x2 = obj.optDouble("x2", 0.0).takeIf { it.isFinite() }?.toFloat() ?: 0f,
            y2 = obj.optDouble("y2", 0.0).takeIf { it.isFinite() }?.toFloat() ?: 0f,
            holdMs = obj.optLong("hold_ms", 550L),
            durationMs = obj.optLong("duration_ms", 300L),
            points = pts,
            reason = obj.optString("reason", "").trim()
        )
    }

    private fun isLikelyMultiStep(raw: String): Boolean {
        val lower = raw.lowercase()
        return lower.contains(" and ") ||
            lower.contains(" then ") ||
            lower.contains("send ") ||
            lower.contains("message ") ||
            lower.contains("text ") ||
            lower.contains("search for ") ||
            lower.contains("play ")
    }

    private suspend fun executeContinuousAlarms(specText: String, onLog: (String) -> Unit): ExecutionResult {
        val lower = specText.lowercase()
        val repeatDaily = lower.contains("every day") || lower.contains("everyday") ||
            lower.contains("daily") || lower.contains("repeat")
        val allDays = if (repeatDaily) {
            arrayListOf(
                Calendar.SUNDAY, Calendar.MONDAY, Calendar.TUESDAY,
                Calendar.WEDNESDAY, Calendar.THURSDAY, Calendar.FRIDAY, Calendar.SATURDAY
            )
        } else null

        val rangeMatch = Regex("""from\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?\s+to\s+(\d{1,2})(?::(\d{2}))?\s*(am|pm)?""")
            .find(lower)
        val intervalMatch = Regex("""(?:interval\s+of\s+|every\s+)(\d+)\s*(?:min|mins|minute|minutes|m)\b""")
            .find(lower)

        if (rangeMatch == null) {
            // Single alarm fallback (e.g., "set alarm at 7:30 am")
            val single = Regex("""(\d{1,2})(?::(\d{2}))?\s*(am|pm)""").find(lower)
                ?: return ExecutionResult(false, "Could not parse alarm time from: \"$specText\"")
            val hour = toHour24(single.groupValues[1].toInt(), single.groupValues[3])
            val minute = single.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
            val ok = withContext(Dispatchers.Main) {
                appLauncher.setSingleAlarm(hour, minute, allDays, "Galaxy Alarm", skipUi = false)
            }
            val msg = if (ok) String.format(Locale.US, "Opened Clock to set alarm %02d:%02d%s", hour, minute, if (repeatDaily) " (daily)" else "")
            else "Could not open Clock to set alarm"
            onLog(msg)
            return ExecutionResult(ok, msg)
        }

        val startH = toHour24(rangeMatch.groupValues[1].toInt(), rangeMatch.groupValues[3])
        val startM = rangeMatch.groupValues[2].toIntOrNull()?.coerceIn(0, 59) ?: 0
        val endH = toHour24(rangeMatch.groupValues[4].toInt(), rangeMatch.groupValues[6])
        val endM = rangeMatch.groupValues[5].toIntOrNull()?.coerceIn(0, 59) ?: 0
        val intervalMin = (intervalMatch?.groupValues?.get(1)?.toIntOrNull() ?: 5).coerceIn(1, 180)

        val startTotal = startH * 60 + startM
        var endTotal = endH * 60 + endM
        if (endTotal < startTotal) endTotal += 24 * 60

        val times = mutableListOf<Pair<Int, Int>>()
        var cur = startTotal
        while (cur <= endTotal && times.size < 120) {
            val mod = cur % (24 * 60)
            times.add((mod / 60) to (mod % 60))
            cur += intervalMin
        }
        if (times.isEmpty()) return ExecutionResult(false, "No valid alarm times computed")

        onLog("Setting ${times.size} continuous alarms (interval ${intervalMin}m${if (repeatDaily) ", daily" else ""}) via Clock...")
        var created = 0
        for ((idx, hm) in times.withIndex()) {
            if (AgentStateBus.stopFlag.get()) {
                val msg = "Stopped after setting $created/${times.size} alarms"
                onLog(msg)
                return ExecutionResult(created > 0, msg)
            }
            val (h, m) = hm
            val label = String.format(Locale.US, "Galaxy %02d:%02d", h, m)
            AgentStateBus.update(
                status = OverlayStatus.RUNNING,
                message = String.format(Locale.US, "Setting alarm %d/%d (%02d:%02d)...", idx + 1, times.size, h, m)
            )
            val ok = withContext(Dispatchers.Main) {
                appLauncher.setSingleAlarm(h, m, allDays, label, skipUi = true)
            }
            if (ok) created++
            delay(140L)
        }
        val first = times.first()
        val last = times.last()
        val summary = String.format(
            Locale.US,
            "Set %d/%d alarms from %02d:%02d to %02d:%02d every %dm%s",
            created, times.size, first.first, first.second, last.first, last.second, intervalMin,
            if (repeatDaily) " (daily)" else ""
        )
        onLog("Success: $summary")
        withContext(Dispatchers.Main) { appLauncher.openClock() }
        return ExecutionResult(created > 0, summary)
    }

    private fun toHour24(hour: Int, amPm: String): Int {
        val h = hour.coerceIn(0, 23)
        return when (amPm.lowercase()) {
            "am" -> if (h == 12) 0 else h
            "pm" -> if (h in 1..11) h + 12 else h
            else -> h
        }
    }

    private fun parseDirectTimerCommand(raw: String): AgentAction? {
        val lower = raw.trim().trim('"', '\'', '.', '!', '?').lowercase()
        if (!lower.contains("timer")) return null
        val h = Regex("""(\d+)\s*(?:hour|hours|hr|hrs|h)\b""").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val m = Regex("""(\d+)\s*[-\s]*(?:minute|minutes|min|mins|m)\b""").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val s = Regex("""(\d+)\s*(?:second|seconds|sec|secs|s)\b""").find(lower)?.groupValues?.get(1)?.toIntOrNull() ?: 0
        val totalSeconds = h * 3600 + m * 60 + s
        if (totalSeconds <= 0) return null
        return AgentAction(action = "set_timer", target = "Galaxy Timer", durationMs = totalSeconds * 1000L)
    }

    private fun parseDirectContinuousAlarmsCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lower = cleaned.lowercase()
        if (!lower.contains("alarm")) return null
        val looksContinuous = lower.contains("alarms") || lower.contains("continuous") ||
            (lower.contains("from ") && lower.contains(" to "))
        val looksSingle = Regex("""(?:set|add|create)\s+(?:an?\s+)?alarm\b.*\d{1,2}(?::\d{2})?\s*(?:am|pm)""").containsMatchIn(lower)
        if (!looksContinuous && !looksSingle) return null
        return AgentAction(action = "set_alarms", text = cleaned)
    }

    private fun parseDirectMemoryCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lower = cleaned.lowercase()
        val rememberMatch = Regex("""(?i)^remember\s+(?:that\s+)?(.+)$""").matchEntire(cleaned)
        if (rememberMatch != null) {
            return AgentAction(action = "remember", text = rememberMatch.groupValues[1].trim())
        }
        val forgetMatch = Regex("""(?i)^forget\s+(?:about\s+)?(.+)$""").matchEntire(cleaned)
        if (forgetMatch != null && !lower.contains("password")) {
            return AgentAction(action = "forget", target = forgetMatch.groupValues[1].trim())
        }
        return null
    }

    private fun parseDirectWidgetCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val m = Regex("""(?i)^(?:create|make|design|build)\s+(?:a\s+|an\s+|me\s+a\s+)?(?:custom\s+)?widget\b(?:\s+(.+))?$""").matchEntire(cleaned)
            ?: return null
        val prompt = m.groupValues[1].trim().ifBlank { cleaned }
        return AgentAction(action = "create_widget", text = prompt)
    }

    private fun parseDirectMapsCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val patterns = listOf(
            Regex("""(?i)^(?:show|find|open|search|locate)\s+(.+?)\s+(?:in|on)\s+(?:google\s+)?maps?$"""),
            Regex("""(?i)^maps?\s+(?:search\s+)?(.+)$"""),
            Regex("""(?i)^directions?\s+to\s+(.+)$"""),
            Regex("""(?i)^navigate\s+to\s+(.+)$""")
        )
        for (p in patterns) {
            p.matchEntire(cleaned)?.let { m ->
                val place = m.groupValues[1].trim()
                if (place.isNotEmpty()) return AgentAction(action = "open_maps", target = place)
            }
        }
        return null
    }

    private fun parseDirectReminderCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val patterns = listOf(
            Regex("""(?i)^(?:please\s+|can\s+you\s+|i\s+)?(?:set|add|create)\s+(?:a\s+)?reminder(?:\s+(?:to|for|about)|:)?\s+(.+)$"""),
            Regex("""(?i)^(?:please\s+|can\s+you\s+|i\s+)?remind\s+me(?:\s+(?:to|for|about))?\s+(.+)$""")
        )
        for (p in patterns) {
            p.matchEntire(cleaned)?.let { m ->
                val details = m.groupValues[1].trim()
                if (details.isNotEmpty()) return AgentAction(action = "open_reminder", text = details)
            }
        }
        return null
    }

    private fun parseDirectQuickQuestionCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lower = cleaned.lowercase()
        val isAction = lower.startsWith("open ") || lower.startsWith("launch ") || lower.startsWith("play ") ||
            lower.startsWith("draw ") || lower.startsWith("turn ") || lower.startsWith("set ") ||
            lower.startsWith("find ") || lower.startsWith("send ") || lower.startsWith("remember ") ||
            lower.startsWith("forget ") || lower.contains("maps") || lower.contains("whatsapp") ||
            lower.contains("gallery") || lower.contains("moviebox") || lower.contains("alarm") ||
            lower.contains("timer") || lower.contains("stopwatch") || lower.contains("reminder") ||
            lower.contains("widget") || lower.contains("offline games")
        if (isAction) return null
        val looksLikeQuestion = lower.contains("distance") || lower.contains("how far") ||
            lower.contains("weather") || lower.contains("temperature") || lower.contains("who is") ||
            lower.contains("what is") || lower.contains("when is") || lower.contains("where is") ||
            lower.contains("how many") || lower.contains("how much") || lower.contains("capital of") ||
            lower.contains("meaning of") || lower.contains("news") || lower.contains("headlines") ||
            lower.contains("what's new") || lower.contains("whats new") ||
            lower.contains(" to ") && lower.contains("km") ||
            raw.trim().endsWith("?")
        return if (looksLikeQuestion) AgentAction(action = "ask_qa", text = cleaned) else null
    }

    private fun parseDirectGameCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lower = cleaned.lowercase()
        if (lower.contains("movie") || lower.contains("music") || lower.contains("song")) return null
        // Multi-step instructions ("play the first game in easy mode and win") should use Vision AI!
        if (lower.contains(" and ") || lower.contains("easy") || lower.contains("hard") ||
            lower.contains("first") || lower.contains("win") || lower.contains("match") ||
            lower.contains("level") || lower.contains("mode")
        ) return null
        val isGameWord = lower.contains("offline games") || lower.contains("10000 offline") ||
            lower.contains("10,000 offline") || lower.contains("watersort") ||
            lower.contains("water sort") || lower.contains("subway surfers") ||
            lower.contains("no wifi games")
        if (!isGameWord) return null
        if (lower.startsWith("play ") || lower.startsWith("start ") || lower.startsWith("launch ") || lower.startsWith("open ")) {
            val target = cleaned.replace(Regex("""(?i)^(?:play|start|launch|open)\s+(?:the\s+)?(?:game\s+)?"""), "").trim()
            return AgentAction(action = "play_game", target = target.ifBlank { "10,000 Offline Games" })
        }
        return null
    }

    private fun ensureOverlayForDrawing() {
        if (OverlayService.canDrawOverlays(context)) {
            OverlayService.startOverlay(context)
        }
    }

    private fun parseDirectStopwatchCommand(raw: String): AgentAction? {
        val lower = raw.trim().trim('"', '\'', '.', '!', '?').lowercase()
        if (!lower.contains("stopwatch")) return null
        val state = if (lower.contains("open") && !lower.contains("start") && !lower.contains("run")) "open" else "start"
        return AgentAction(action = "open_stopwatch", state = state)
    }

    private fun parseDirectFinderCommand(raw: String): AgentAction? {
        val lower = raw.trim().trim('"', '\'', '.', '!', '?').lowercase()
        return if (lower in setOf("finder", "open finder", "launch finder", "samsung finder", "open samsung finder", "s finder", "open s finder")) {
            AgentAction(action = "open_finder")
        } else null
    }

    private fun parseDirectPlayStoreCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val patterns = listOf(
            Regex("""(?i)^(?:search|find)\s+(.+?)\s+(?:on|in)\s+(?:the\s+)?play\s*store$"""),
            Regex("""(?i)^search\s+(?:the\s+)?play\s*store\s+for\s+(.+)$"""),
            Regex("""(?i)^install\s+(.+?)\s+from\s+(?:the\s+)?play\s*store$""")
        )
        for (p in patterns) {
            p.matchEntire(cleaned)?.let { m ->
                val q = m.groupValues[1].trim()
                if (q.isNotEmpty()) return AgentAction(action = "play_store", target = q)
            }
        }
        return null
    }

    private fun parseDirectDrawCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lowerAll = cleaned.lowercase()
        // Never hijack maps, settings, notifications, news, YouTube feeds, or questions!
        if (lowerAll.contains(" on map") || lowerAll.contains(" on the map") || lowerAll.contains(" in maps") ||
            lowerAll.contains("settings") || lowerAll.contains("notification") || lowerAll.contains("news") ||
            lowerAll.contains("youtube") || lowerAll.contains("what's new") || lowerAll.contains("whats new") ||
            lowerAll.contains("who ") || lowerAll.contains("what ") || lowerAll.contains("where ") ||
            lowerAll.contains("when ") || lowerAll.contains("how ") || lowerAll.contains("why ") ||
            lowerAll.contains(" and ")
        ) return null
        val m = Regex("""(?i)^(?:draw|paint|show(?:\s+me)?(?:\s+(?:a|an|the)\s+(?:pic|picture|photo|image)\s+of)?)\s+(?:a\s+|an\s+|the\s+)?(.+?)(?:\s+on\s+(?:the\s+)?screen)?$""").matchEntire(cleaned)
            ?: return null
        val content = m.groupValues[1].trim()
        val lower = content.lowercase()
        if (lower in setOf("apps", "home", "recents", "menu", "desktop", "screen", "recent apps")) return null
        return when {
            lower == "box" -> AgentAction(action = "draw_box", x = 220f, y = 360f, x2 = 780f, y2 = 580f)
            lower == "arrow" -> AgentAction(action = "draw_arrow", x = 220f, y = 340f, x2 = 760f, y2 = 560f)
            lower == "line" -> AgentAction(action = "draw_line", x = 180f, y = 480f, x2 = 820f, y2 = 480f)
            lower.startsWith("text ") -> AgentAction(action = "draw_text", text = content.substring(5).trim(), x = 500f, y = 440f)
            else -> {
                val evaluated = evaluateMathExpression(content)
                if (evaluated != null) {
                    AgentAction(action = "draw_text", text = "$content = $evaluated", x = 500f, y = 440f)
                } else {
                    AgentAction(action = "draw_sketch", text = content)
                }
            }
        }
    }

    /** Safely evaluates simple arithmetic expressions like "400 + 200" or "(12 * 5) / 2". */
    private fun evaluateMathExpression(expr: String): String? {
        val cleaned = expr.replace('×', '*').replace('÷', '/').replace(Regex("""(?i)(\d)\s*x\s*(\d)"""), "$1*$2")
        if (!Regex("""^[0-9+\-*/().\s]+$""").matches(cleaned)) return null
        if (!cleaned.any { it in "+-*/" }) return null
        val s = cleaned.replace(" ", "")
        var pos = 0
        fun parseExpr(): Double? {
            fun parseTerm(): Double? {
                fun parseFactor(): Double? {
                    if (pos >= s.length) return null
                    if (s[pos] == '+') { pos++; return parseFactor() }
                    if (s[pos] == '-') { pos++; return parseFactor()?.let { -it } }
                    if (s[pos] == '(') {
                        pos++
                        val v = parseExpr() ?: return null
                        if (pos >= s.length || s[pos] != ')') return null
                        pos++
                        return v
                    }
                    val start = pos
                    while (pos < s.length && (s[pos].isDigit() || s[pos] == '.')) pos++
                    return if (pos > start) s.substring(start, pos).toDoubleOrNull() else null
                }
                var v = parseFactor() ?: return null
                while (pos < s.length && (s[pos] == '*' || s[pos] == '/')) {
                    val op = s[pos++]
                    val rhs = parseFactor() ?: return null
                    v = if (op == '*') v * rhs else if (rhs != 0.0) v / rhs else return null
                }
                return v
            }
            var v = parseTerm() ?: return null
            while (pos < s.length && (s[pos] == '+' || s[pos] == '-')) {
                val op = s[pos++]
                val rhs = parseTerm() ?: return null
                v = if (op == '+') v + rhs else v - rhs
            }
            return v
        }
        val result = parseExpr() ?: return null
        if (pos != s.length || !result.isFinite()) return null
        return if (result % 1.0 == 0.0) result.toLong().toString() else String.format(Locale.US, "%.4f", result).trimEnd('0').trimEnd('.')
    }

    private fun parseDirectFindAppCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lower = cleaned.lowercase()
        if (lower.contains("movie") || lower.contains("video") || lower.contains("song") ||
            lower.contains("photo") || lower.contains("pdf") || lower.contains("youtube") ||
            lower.contains("vidmate") || lower.contains("moviebox") || lower.contains("telegram") ||
            lower.contains("alarm") || lower.contains("timer") || lower.contains("stopwatch") ||
            lower.contains("play store") || lower.contains("playstore") || lower.contains(" and ")
        ) return null
        val m = Regex("""(?i)^(?:find|search\s+for|search\s+app|find\s+app|find\s+me|where\s+is)\s+(?:the\s+)?(?:app\s+)?(.+?)(?:\s+app)?$""")
            .matchEntire(cleaned) ?: return null
        val query = m.groupValues[1].trim()
        if (query.isEmpty()) return null
        return AgentAction(action = "find_app", target = query)
    }

    /** Only routes explicit music/Poweramp requests to Poweramp (never bare "play" or games/easter eggs). */
    private fun parseDirectMusicCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lower = cleaned.lowercase()
        if (lower.contains("youtube") || lower.contains("vidmate") || lower.contains("spotify") ||
            lower.contains("game") || lower.contains("easter") || lower.contains("android")
        ) return null
        return when {
            lower in listOf("play music", "start music", "resume music", "open music", "play my music") ->
                AgentAction("play_music", target = "")
            lower.startsWith("play music ") ->
                AgentAction("play_music", target = cleaned.substring(11).trim())
            lower.startsWith("play ") && lower.contains("poweramp") ->
                AgentAction("play_music", target = cleaned.substring(5).trim())
            else -> null
        }
    }

    private fun parseDirectToggleCommand(raw: String): AgentAction? {
        val lower = raw.trim().trim('"', '\'', '.', '!', '?').lowercase()
        val state = when {
            lower.contains("turn on") || lower.contains("enable") || lower.contains("switch on") || lower.endsWith(" on") -> "on"
            lower.contains("turn off") || lower.contains("disable") || lower.contains("switch off") || lower.endsWith(" off") -> "off"
            lower.contains("toggle") -> "toggle"
            else -> return null
        }
        val target = when {
            lower.contains("hotspot") || lower.contains("tether") -> "hotspot"
            lower.contains("mobile data") || lower.contains("cellular data") || lower.endsWith(" data") -> "mobile_data"
            lower.contains("flash") || lower.contains("torch") -> "flashlight"
            lower.contains("wifi") || lower.contains("wi-fi") -> "wifi"
            lower.contains("bluetooth") -> "bluetooth"
            lower.contains("airplane") || lower.contains("flight mode") -> "airplane"
            lower.contains("do not disturb") || lower.contains("dnd") -> "dnd"
            else -> return null
        }
        return AgentAction(action = "toggle_setting", target = target, state = state)
    }

    private fun parseWhatsAppSendCommand(raw: String): WhatsAppSendSpec? {
        val trimmed = raw.trim().trim('"', '\'', '.')
        val patterns = listOf(
            Regex("""(?i)(?:open\s+whatsapp\s+and\s+)?(?:send|text|message)\s+(.+?)\s+to\s+([a-zA-Z0-9 ._-]+?)(?:\s+on\s+whatsapp)?$"""),
            Regex("""(?i)(?:open\s+whatsapp\s+and\s+)?(?:message|text|dm)\s+([a-zA-Z0-9 ._-]+?)\s+(?:saying|with|:)\s+(.+?)(?:\s+on\s+whatsapp)?$""")
        )
        if (!trimmed.contains("whatsapp", ignoreCase = true)) return null
        patterns[0].matchEntire(trimmed)?.let { m ->
            val msg = m.groupValues[1].trim().trim('"', '\'')
            val contact = m.groupValues[2].trim()
            if (msg.isNotEmpty() && contact.isNotEmpty()) return WhatsAppSendSpec(contact, msg)
        }
        patterns[1].matchEntire(trimmed)?.let { m ->
            val contact = m.groupValues[1].trim()
            val msg = m.groupValues[2].trim().trim('"', '\'')
            if (msg.isNotEmpty() && contact.isNotEmpty()) return WhatsAppSendSpec(contact, msg)
        }
        return null
    }

    internal fun parseDirectSimpleCommand(raw: String): AgentAction? {
        val cleaned = raw.trim().trim('"', '\'', '.', '!', '?')
        val lower = cleaned.lowercase()
        if (lower.contains("timer") || lower.contains("alarm") || lower.contains("stopwatch")) return null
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
            lower.startsWith("open ") && lower.endsWith(" settings") ->
                AgentAction("open_settings", target = cleaned.substring(5, cleaned.length - 9).trim())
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

    /**
     * Resolves a glowing BOX annotation snapped tightly to real Accessibility node bounds whenever
     * a target label exists on screen (fixing random boxes like "point at dad's chat").
     * Returns null instead of fabricating a random box when the requested element isn't visible.
     */
    private fun resolveGroundedAnnotationBox(action: AgentAction, isPointAction: Boolean): ScreenAnnotation? {
        val label = action.text.ifBlank { action.reason.ifBlank { action.target } }
        val lowerAll = "${action.target} ${action.text} ${action.reason} $activeGoalText".lowercase()
        val isChatLike = lowerAll.contains("chat") || lowerAll.contains("conversation") || lowerAll.contains("whatsapp") || lowerAll.contains("message")

        val rawCandidates = listOf(
            action.target,
            action.text,
            extractPointTargetPhrase(activeGoalText),
            extractExpectedWhatsAppContact(activeGoalText),
            action.reason
        )
        val candidates = LinkedHashSet<String>()
        for (raw in rawCandidates) {
            val t = raw.trim().trim('"', '\'', '.', ',', '!', '?')
            if (t.length < 2) continue
            candidates.add(t)
            val stripped = t
                .replace(Regex("""(?i)\b(?:point\s+at|highlight|box\s+around|show\s+where|the|my|chat\s+with|in\s+whatsapp|on\s+whatsapp)\b"""), " ")
                .replace(Regex("""(?i)['’]s\s*(?:chat|message|profile|name|row|button|icon)?\b"""), " ")
                .replace(Regex("""(?i)\b(?:chat|conversation|button|icon|option|row|item|tab|card|link|field)\b"""), " ")
                .replace(Regex("""\s+"""), " ")
                .trim()
            if (stripped.length >= 2) candidates.add(stripped)
        }

        val svc = AgentAccessibilityService.instance
        if (svc != null && candidates.isNotEmpty()) {
            for (cand in candidates) {
                // Skip overly generic labels so we don't snap to the whole WhatsApp header word.
                if (cand.lowercase() in setOf("whatsapp", "screen", "here", "this", "that", "there", "box", "arrow")) continue
                val rect = svc.findNodeBounds(cand, skipEditable = false, preferRow = isChatLike)
                if (rect != null) {
                    val dm = context.resources.displayMetrics
                    val pad = (6f * dm.density).coerceIn(8f, 20f)
                    val l = (rect.left - pad).coerceAtLeast(2f)
                    val t = (rect.top - pad).coerceAtLeast(2f)
                    val r = (rect.right + pad).coerceAtMost(dm.widthPixels.toFloat() - 2f)
                    val b = (rect.bottom + pad).coerceAtMost(dm.heightPixels.toFloat() - 2f)
                    return ScreenAnnotation(
                        kind = AnnotationKind.BOX,
                        x1 = l,
                        y1 = t,
                        x2 = r,
                        y2 = b,
                        label = label.ifBlank { cand },
                        colorHex = android.graphics.Color.parseColor("#00E5FF"),
                        normalized = false
                    )
                }
            }
        }

        // If user asked to point at a named chat/contact that isn't visible yet, refuse to draw a fake box.
        val hasNamedTarget = action.target.isNotBlank() || (isPointAtGoal(activeGoalText) && extractPointTargetPhrase(activeGoalText).isNotBlank())
        val hasExplicitBox = action.x2 > action.x && action.y2 > action.y && (action.x > 0f || action.y > 0f)
        if (hasNamedTarget && svc != null && (isChatLike || !hasExplicitBox)) {
            return null
        }

        // Fallback only when the LLM supplied real coordinates (never fabricate hardcoded defaults!).
        val x1 = action.x
        val y1 = action.y
        val x2 = action.x2
        val y2 = action.y2
        if (x1 <= 0f && y1 <= 0f && x2 <= 0f && y2 <= 0f) return null

        val dm = context.resources.displayMetrics
        val looksLikeNormalized = x1 <= 1000f && y1 <= 1000f && x2 <= 1000f && y2 <= 1000f &&
            (dm.heightPixels > 1200 && maxOf(x1, y1, x2, y2) <= 1000f)

        return if (isPointAction || x2 <= 0f || y2 <= 0f || (x2 <= x1 && y2 <= y1)) {
            val cx = if (x2 > 0f && x2 != x1) x2 else x1
            val cy = if (y2 > 0f && y2 != y1) y2 else y1
            val halfW = if (looksLikeNormalized) 120f else dm.widthPixels * 0.14f
            val halfH = if (looksLikeNormalized) 60f else dm.heightPixels * 0.045f
            val maxW = if (looksLikeNormalized) 980f else dm.widthPixels - 8f
            val maxH = if (looksLikeNormalized) 960f else dm.heightPixels - 8f
            ScreenAnnotation(
                kind = AnnotationKind.BOX,
                x1 = (cx - halfW).coerceAtLeast(10f),
                y1 = (cy - halfH).coerceAtLeast(20f),
                x2 = (cx + halfW).coerceAtMost(maxW),
                y2 = (cy + halfH).coerceAtMost(maxH),
                label = label,
                colorHex = android.graphics.Color.parseColor("#00E5FF"),
                normalized = looksLikeNormalized
            )
        } else {
            ScreenAnnotation(
                kind = AnnotationKind.BOX,
                x1 = x1,
                y1 = y1,
                x2 = x2,
                y2 = y2,
                label = label,
                colorHex = android.graphics.Color.parseColor("#00E5FF"),
                normalized = looksLikeNormalized
            )
        }
    }

    private fun isSaveToGalleryGoal(goal: String): Boolean {
        val g = goal.lowercase()
        val wantsSave = g.contains("save") || g.contains("download")
        val mediaWord = g.contains("image") || g.contains("photo") || g.contains("pic") ||
            g.contains("video") || g.contains("media") || g.contains("gallery")
        val explicitSend = Regex("""\b(?:send\s+(?:it|them|this|that)\s+to|forward\s+to|share\s+(?:it|them)?\s*to)\b""").containsMatchIn(g)
        return wantsSave && mediaWord && !explicitSend
    }

    private fun isPointAtGoal(goal: String): Boolean {
        val g = goal.lowercase()
        return g.contains("point at") || g.contains("point to") || g.contains("highlight") || g.contains("box around") || g.contains("show me where")
    }

    private fun extractPointTargetPhrase(goal: String): String {
        val m = Regex("""(?i)(?:point\s+(?:at|to)|highlight|box\s+around|show\s+(?:me\s+)?where(?:\s+is)?)\s+(?:the\s+|my\s+)?(.+?)(?:\s+in\s+\w+|\s+on\s+(?:the\s+)?screen|[.!?]|$)""")
            .find(goal.trim())
        return m?.groupValues?.get(1)?.trim().orEmpty()
    }

    private fun extractExpectedWhatsAppContact(goal: String): String {
        val patterns = listOf(
            Regex("""(?i)\b(?:images?|photos?|pics?|pictures?|videos?|media)\s+(?:in\s+the\s+|in\s+|from\s+the\s+|from\s+)?([a-zA-Z0-9 _.-]+?)\s+group\b"""),
            Regex("""(?i)\bin\s+(?:the\s+)?([a-zA-Z0-9 _.-]+?)\s+group\b"""),
            Regex("""(?i)\b(?:images?|photos?|pics?|pictures?|videos?|media)\s+(?:my\s+|from\s+)?([a-zA-Z0-9 _.-]+?)\s+sent\b"""),
            Regex("""(?i)\bsent\s+by\s+(?:my\s+)?([a-zA-Z0-9 _.-]+?)(?:\s+in|\s+on|\s+to|[.!?]|$)"""),
            Regex("""(?i)\bfrom\s+(?:my\s+)?([a-zA-Z0-9 _.-]+?)(?:\s+in|\s+on|\s+to|\s+whatsapp|[.!?]|$)"""),
            Regex("""(?i)\b(?:my\s+)?([a-zA-Z0-9 _.-]+?)['’]s\s+(?:chat|group|conversation|whatsapp|messages?)\b"""),
            Regex("""(?i)\bchat\s+(?:with\s+)?(?:my\s+)?([a-zA-Z0-9 _.-]+?)(?:\s+in|\s+on|[.!?]|$)""")
        )
        for (p in patterns) {
            val hit = p.find(goal.trim())?.groupValues?.get(1)?.trim().orEmpty()
            val cleaned = hit.replace(Regex("""(?i)\b(?:my|the|whatsapp|gallery|images?|photos?|group)\b"""), "").trim()
            if (cleaned.length in 2..32 && cleaned.lowercase() !in setOf("whatsapp", "gallery", "chat", "group", "me")) {
                return cleaned
            }
        }
        return ""
    }
}

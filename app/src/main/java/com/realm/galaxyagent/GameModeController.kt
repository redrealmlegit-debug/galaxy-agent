package com.realm.galaxyagent

import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

enum class GameModeStrategy(val label: String) {
    TURBO_REFLEX("Turbo Reflex"),
    AI_VISION("AI Vision")
}

/**
 * Continuous game automation controller for endless runners (e.g. Subway Surfers)
 * and long/infinite grind games (e.g. idle or farming games).
 */
class GameModeController(
    private val llmClient: LlmClient,
    private val executor: AgentExecutor
) {
    companion object {
        private const val TAG = "GalaxyGameMode"
    }

    suspend fun runLoop(
        strategy: GameModeStrategy,
        intervalMs: Long,
        gameHint: String,
        onLog: (String) -> Unit
    ) {
        AgentStateBus.clearStop()
        AgentStateBus.update(
            status = OverlayStatus.LIVE,
            message = "Game Mode (${strategy.label}) active",
            isRunning = true
        )
        onLog("Started Game Mode: ${strategy.label} (${intervalMs}ms)")

        var tick = 0
        val clampedInterval = intervalMs.coerceIn(250L, 4000L)
        val reflexPattern = listOf("left", "up", "right", "down", "right", "up", "left")

        try {
            while (coroutineContext.isActive && !AgentStateBus.stopFlag.get()) {
                val svc = AgentAccessibilityService.instance
                if (svc == null) {
                    AgentStateBus.update(status = OverlayStatus.WARNING, message = "Game Mode: enable Accessibility Service")
                    delay(1200L)
                    continue
                }
                tick++

                if (strategy == GameModeStrategy.TURBO_REFLEX) {
                    // Auto-tap common runner retry/play buttons when present.
                    val resumed = withContext(Dispatchers.IO) {
                        svc.findAndClickAny(listOf("Play", "Tap to play", "Retry", "Restart", "Continue", "Save me"), skipEditable = true)
                    }
                    if (resumed) {
                        AgentStateBus.update(status = OverlayStatus.LIVE, message = "Game #$tick: Auto-tapped Play/Retry")
                        delay(800L)
                        continue
                    }

                    val dm = svc.resources.displayMetrics
                    val w = dm.widthPixels.toFloat()
                    val h = dm.heightPixels.toFloat()
                    val cx = w * 0.5f
                    val cy = h * 0.55f
                    val move = reflexPattern[tick % reflexPattern.size]
                    val ok = when (move) {
                        "left" -> svc.swipe(cx, cy, w * 0.16f, cy, 140L)
                        "right" -> svc.swipe(cx, cy, w * 0.84f, cy, 140L)
                        "up" -> svc.swipe(cx, cy, cx, h * 0.22f, 140L)
                        else -> svc.swipe(cx, cy, cx, h * 0.84f, 140L)
                    }
                    AgentStateBus.update(
                        status = if (ok) OverlayStatus.LIVE else OverlayStatus.WARNING,
                        message = "Game #$tick: $move"
                    )
                    delay(clampedInterval)
                } else {
                    val screenshot = if (llmClient.getSavedMode().supportsVision) {
                        withContext(Dispatchers.IO) { svc.takeScreenshotBase64(maxWidth = 640, quality = 48) }
                    } else null
                    val nodes = withContext(Dispatchers.IO) { svc.readScreenNodes(maxChars = 2500) }
                    val res = llmClient.askGameStep(gameHint, nodes, screenshot)
                    if (res.success) {
                        val action = executor.parseActionJson(res.content)
                        if (action != null) {
                            executor.executeSingleAction(action) { Log.i(TAG, it) }
                            AgentStateBus.update(
                                status = OverlayStatus.LIVE,
                                message = "Game AI #$tick: ${action.action}"
                            )
                        }
                    } else {
                        AgentStateBus.update(status = OverlayStatus.WARNING, message = "Game AI: ${res.error?.take(45)}")
                    }
                    delay(clampedInterval.coerceAtLeast(450L))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "Game Mode stopped with error", e)
            onLog("Game Mode error: ${e.message}")
        } finally {
            AgentStateBus.update(status = OverlayStatus.IDLE, message = "Game Mode stopped (ticks=$tick)", isRunning = false)
            onLog("Game Mode stopped after $tick ticks")
        }
    }
}

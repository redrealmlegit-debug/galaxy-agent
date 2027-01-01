package com.realm.galaxyagent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.Icon
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.TextView
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Floating translucent frosted-glass overlay pill, full-screen non-touchable box/arrow
 * annotation layer, "Hey Galaxy" wake phrase controller, and continuous Live voice/vision assistant.
 */
class OverlayService : Service() {

    companion object {
        private const val TAG = "GalaxyAgentOverlay"
        private const val CHANNEL_ID = "galaxy_agent_live_channel"
        private const val NOTIF_ID = 4201

        const val ACTION_SHOW_OVERLAY = "com.realm.galaxyagent.SHOW_OVERLAY"
        const val ACTION_START_LIVE = "com.realm.galaxyagent.START_LIVE"
        const val ACTION_STOP_LIVE = "com.realm.galaxyagent.STOP_LIVE"
        const val ACTION_START_WAKE = "com.realm.galaxyagent.START_WAKE"
        const val ACTION_STOP_WAKE = "com.realm.galaxyagent.STOP_WAKE"
        const val ACTION_VOICE_ONCE = "com.realm.galaxyagent.VOICE_ONCE"
        const val ACTION_RUN_EXTERNAL_TASK = "com.realm.galaxyagent.RUN_EXTERNAL_TASK"
        const val ACTION_START_GAME_MODE = "com.realm.galaxyagent.START_GAME_MODE"
        const val ACTION_STOP_GAME_MODE = "com.realm.galaxyagent.STOP_GAME_MODE"
        const val ACTION_STOP_ALL = "com.realm.galaxyagent.STOP_ALL"

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun startOverlay(context: Context) {
            startServiceCompat(context, Intent(context, OverlayService::class.java).apply { action = ACTION_SHOW_OVERLAY })
        }

        fun startLiveAssist(context: Context) {
            startServiceCompat(context, Intent(context, OverlayService::class.java).apply { action = ACTION_START_LIVE })
        }

        fun stopLiveAssist(context: Context) {
            context.startService(Intent(context, OverlayService::class.java).apply { action = ACTION_STOP_LIVE })
        }

        fun startWakeWord(context: Context) {
            startServiceCompat(context, Intent(context, OverlayService::class.java).apply { action = ACTION_START_WAKE })
        }

        fun stopWakeWord(context: Context) {
            context.startService(Intent(context, OverlayService::class.java).apply { action = ACTION_STOP_WAKE })
        }

        fun triggerVoiceOnce(context: Context) {
            startServiceCompat(context, Intent(context, OverlayService::class.java).apply { action = ACTION_VOICE_ONCE })
        }

        fun runTaskFromExternal(context: Context, command: String, autoMobileData: Boolean) {
            startServiceCompat(
                context,
                Intent(context, OverlayService::class.java).apply {
                    action = ACTION_RUN_EXTERNAL_TASK
                    putExtra("command", command)
                    putExtra("auto_data", autoMobileData)
                }
            )
        }

        fun startGameMode(context: Context, hint: String = "", strategyName: String? = null) {
            startServiceCompat(
                context,
                Intent(context, OverlayService::class.java).apply {
                    action = ACTION_START_GAME_MODE
                    putExtra("hint", hint)
                    if (!strategyName.isNullOrBlank()) putExtra("strategy", strategyName)
                }
            )
        }

        fun stopGameMode(context: Context) {
            context.startService(Intent(context, OverlayService::class.java).apply { action = ACTION_STOP_GAME_MODE })
        }

        fun stopAll(context: Context) {
            context.startService(Intent(context, OverlayService::class.java).apply { action = ACTION_STOP_ALL })
        }

        private fun startServiceCompat(context: Context, intent: Intent) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                context.startForegroundService(intent)
            } else {
                context.startService(intent)
            }
        }
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var windowManager: WindowManager? = null
    private var overlayRoot: LinearLayout? = null
    private var annotationView: ScreenAnnotationView? = null
    private var orbView: ImageView? = null
    private var statusView: TextView? = null
    private var liveButton: TextView? = null
    private var wakeButton: TextView? = null
    private var expanded = false

    private var stateCollectorJob: Job? = null
    private var liveLoopJob: Job? = null
    private var gameModeJob: Job? = null
    private var autoClearJob: Job? = null
    private var lastScreenHash: Int = 0
    private var lastLiveNotifMs: Long = 0L
    private var lastLiveNotifText: String = ""
    private var runStartedAtMs: Long = 0L
    private val recentConversationTurns = mutableListOf<String>()

    private lateinit var llmClient: LlmClient
    private lateinit var executor: AgentExecutor
    private lateinit var gameController: GameModeController
    private lateinit var wakeWordManager: WakeWordManager
    private lateinit var voiceResponder: LiveVoiceResponder

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        llmClient = LlmClient(applicationContext, prefs)
        executor = AgentExecutor(applicationContext, AppLauncher(applicationContext), llmClient)
        gameController = GameModeController(llmClient, executor)
        voiceResponder = LiveVoiceResponder(applicationContext) { speaking ->
            if (speaking) {
                wakeWordManager.pauseForSpeaking()
            } else {
                wakeWordManager.resumeAfterSpeaking()
            }
        }
        wakeWordManager = WakeWordManager(
            context = applicationContext,
            onStateChanged = { wakeState, msg ->
                val active = wakeState == WakeState.LISTENING_WAKE ||
                    wakeState == WakeState.LISTENING_COMMAND ||
                    wakeState == WakeState.CONVERSATION ||
                    wakeState == WakeState.PAUSED_TTS
                AgentStateBus.update(
                    status = when (wakeState) {
                        WakeState.LISTENING_COMMAND, WakeState.CONVERSATION -> OverlayStatus.LIVE
                        WakeState.ERROR -> OverlayStatus.ERROR
                        else -> null
                    },
                    message = if (wakeState == WakeState.LISTENING_COMMAND || wakeState == WakeState.ERROR) msg else null,
                    wakeStatus = msg,
                    isWakeActive = active
                )
                if (wakeState == WakeState.LISTENING_COMMAND) {
                    setExpanded(true)
                }
            },
            onCommandCaptured = { spoken ->
                Log.i(TAG, "Captured speech (live=${AgentStateBus.state.value.isLiveActive}): $spoken")
                if (AgentStateBus.state.value.isLiveActive) {
                    handleLiveVoiceUtterance(spoken)
                } else {
                    AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Heard: \"$spoken\"")
                    serviceScope.launch {
                        val mode = llmClient.getSavedMode()
                        executor.runCommand(
                            rawCommand = spoken,
                            mode = mode,
                            apiKey = llmClient.getApiKey(mode),
                            endpoint = llmClient.getEndpoint(mode),
                            model = llmClient.getModel(mode),
                            useVision = llmClient.getSavedUseVision(),
                            onLog = { Log.i(TAG, it) }
                        )
                    }
                }
            }
        )

        createNotificationChannel()
        startForegroundCompat("Frosted glass assistant ready")
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (canDrawOverlays(this)) {
            attachAnnotationOverlay()
            attachOverlay()
        } else {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW not granted; running without floating overlays")
        }
        observeStateBus()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW_OVERLAY -> ensureOverlaysAttached()
            ACTION_START_LIVE -> {
                ensureOverlaysAttached()
                startLiveLoop()
            }
            ACTION_STOP_LIVE -> stopLiveLoop()
            ACTION_START_WAKE -> {
                ensureOverlaysAttached()
                wakeWordManager.startWakeListening()
                updateNotification("Listening for \"Hey Galaxy\"...")
            }
            ACTION_STOP_WAKE -> {
                wakeWordManager.stop()
                updateNotification("Wake word stopped")
            }
            ACTION_VOICE_ONCE -> {
                ensureOverlaysAttached()
                wakeWordManager.triggerSingleCommandCapture()
            }
            ACTION_RUN_EXTERNAL_TASK -> {
                ensureOverlaysAttached()
                val cmd = intent.getStringExtra("command")?.trim().orEmpty()
                val autoData = intent.getBooleanExtra("auto_data", false)
                if (cmd.isNotEmpty()) {
                    serviceScope.launch {
                        if (autoData) {
                            AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Turning on Mobile Data...")
                            executor.runQuickAction("mobile_data") { Log.i(TAG, it) }
                            delay(2500L)
                        }
                        val mode = llmClient.getSavedMode()
                        executor.runCommand(
                            rawCommand = cmd,
                            mode = mode,
                            apiKey = llmClient.getApiKey(mode),
                            endpoint = llmClient.getEndpoint(mode),
                            model = llmClient.getModel(mode),
                            useVision = llmClient.getSavedUseVision(),
                            unlimitedSteps = llmClient.getSavedUnlimitedSteps(),
                            onLog = { Log.i(TAG, it) }
                        )
                    }
                }
            }
            ACTION_START_GAME_MODE -> {
                ensureOverlaysAttached()
                val hint = intent.getStringExtra("hint").orEmpty()
                val requestedStrategy = intent.getStringExtra("strategy")
                val strategy = when {
                    !requestedStrategy.isNullOrBlank() -> runCatching { GameModeStrategy.valueOf(requestedStrategy) }.getOrNull()
                    else -> null
                } ?: if (llmClient.getSavedGameUseAi()) GameModeStrategy.AI_VISION else GameModeStrategy.TURBO_REFLEX
                gameModeJob?.cancel()
                gameModeJob = serviceScope.launch {
                    gameController.runLoop(
                        strategy = strategy,
                        intervalMs = llmClient.getSavedGameIntervalMs(),
                        gameHint = hint,
                        onLog = { Log.i(TAG, it) }
                    )
                }
                updateNotification("Game Mode (${strategy.label}) running")
            }
            ACTION_STOP_GAME_MODE -> {
                AgentStateBus.requestStop()
                gameModeJob?.cancel()
                gameModeJob = null
                updateNotification("Game Mode stopped")
            }
            ACTION_STOP_ALL -> {
                AgentStateBus.requestStop()
                AgentStateBus.clearAnnotations()
                gameModeJob?.cancel()
                voiceResponder.stopSpeaking()
                wakeWordManager.stop()
                stopLiveLoop()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    private fun ensureOverlaysAttached() {
        if (!canDrawOverlays(this)) return
        if (annotationView == null) attachAnnotationOverlay()
        if (overlayRoot == null) attachOverlay()
    }

    override fun onDestroy() {
        autoClearJob?.cancel()
        gameModeJob?.cancel()
        stopLiveLoop()
        voiceResponder.shutdown()
        wakeWordManager.destroy()
        stateCollectorJob?.cancel()
        detachOverlay()
        detachAnnotationOverlay()
        AgentStateBus.clearAnnotations()
        AgentStateBus.update(isOverlayActive = false, isLiveActive = false, isWakeActive = false, wakeStatus = "Mic off")
        serviceScope.cancel()
        super.onDestroy()
    }

    /** Handles a spoken question/command inside continuous Live Assist, answering aloud via TTS. */
    private fun handleLiveVoiceUtterance(spoken: String) {
        val text = spoken.trim()
        if (text.isEmpty()) return
        recentConversationTurns.add("User: $text")
        if (recentConversationTurns.size > 12) recentConversationTurns.removeAt(0)

        AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Thinking: \"$text\"")
        setExpanded(true)

        serviceScope.launch {
            val svc = AgentAccessibilityService.instance
            val screenText = if (svc != null) {
                withContext(Dispatchers.IO) { svc.readScreenNodes(maxChars = 5000) }
            } else ""
            val screenshot = if (svc != null && llmClient.getSavedUseVision() && llmClient.getSavedMode().supportsVision) {
                withContext(Dispatchers.IO) { svc.takeScreenshotBase64(maxWidth = 720, quality = 60) }
            } else null

            val res = llmClient.askLiveConversation(
                spokenText = text,
                goal = llmClient.getSavedLiveGoal(),
                screenContext = screenText,
                screenshotBase64 = screenshot,
                recentTurns = recentConversationTurns
            )

            if (!res.success) {
                val err = res.error ?: "Live reply error"
                AgentStateBus.update(status = OverlayStatus.ERROR, message = err)
                voiceResponder.speak("Sorry, I hit an error. $err")
                return@launch
            }

            handleLiveConversationReply(res.content)
        }
    }

    private fun handleLiveConversationReply(raw: String) {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val obj = JSONObject(trimmed.substring(start, end + 1))
                val reply = obj.optString("reply", obj.optString("tip", "")).trim()
                val actionName = obj.optString("action", "").trim()
                val kind = obj.optString("kind", "").trim().lowercase()

                if (kind == "box" || kind == "arrow") {
                    val annKind = if (kind == "arrow") AnnotationKind.ARROW else AnnotationKind.BOX
                    AgentStateBus.setAnnotations(
                        listOf(
                            ScreenAnnotation(
                                kind = annKind,
                                x1 = obj.optDouble("x", 0.0).toFloat(),
                                y1 = obj.optDouble("y", 0.0).toFloat(),
                                x2 = obj.optDouble("x2", 0.0).toFloat(),
                                y2 = obj.optDouble("y2", 0.0).toFloat(),
                                label = reply,
                                colorHex = if (annKind == AnnotationKind.ARROW) Color.parseColor("#FFAB40") else Color.parseColor("#00E5FF"),
                                normalized = true
                            )
                        )
                    )
                }

                if (reply.isNotBlank()) {
                    recentConversationTurns.add("Assistant: $reply")
                    AgentStateBus.update(status = OverlayStatus.LIVE, message = reply)
                    updateNotification(reply)
                    voiceResponder.speak(reply)
                }

                if (actionName.isNotBlank()) {
                    val parsed = executor.parseActionJson(trimmed)
                    if (parsed != null) {
                        serviceScope.launch {
                            val actRes = executor.executeSingleAction(parsed) { Log.i(TAG, it) }
                            AgentStateBus.update(
                                status = if (actRes.success) OverlayStatus.LIVE else OverlayStatus.WARNING,
                                message = actRes.summary
                            )
                        }
                    }
                }
                return
            } catch (_: Exception) {
                // Fall back to plain spoken text below.
            }
        }

        val clean = trimmed.replace('\n', ' ').trim()
        recentConversationTurns.add("Assistant: $clean")
        AgentStateBus.update(status = OverlayStatus.LIVE, message = clean)
        updateNotification(clean)
        voiceResponder.speak(clean)
    }

    private fun observeStateBus() {
        stateCollectorJob?.cancel()
        stateCollectorJob = serviceScope.launch {
            AgentStateBus.state.collect { st ->
                val accent = when (st.status) {
                    OverlayStatus.LIVE -> Color.parseColor("#00E5FF")
                    OverlayStatus.RUNNING -> Color.parseColor("#8B5CF6")
                    OverlayStatus.SUCCESS -> Color.parseColor("#00E676")
                    OverlayStatus.WARNING -> Color.parseColor("#FFD740")
                    OverlayStatus.ERROR -> Color.parseColor("#FF5252")
                    OverlayStatus.IDLE -> if (st.isWakeActive) Color.parseColor("#64FFDA") else Color.parseColor("#80D8FF")
                }
                orbView?.background = frostedDrawable(
                    topColor = Color.parseColor("#D60F1728"),
                    bottomColor = Color.parseColor("#CC05080F"),
                    strokeColor = accent,
                    strokeDp = 1.8f,
                    radiusPx = dp(22).toFloat()
                )
                statusView?.text = st.message.take(105)
                statusView?.setTextColor(accent)
                if (llmClient.getSavedShowActionPill() && (st.isRunning || st.message.startsWith("Fill:") || st.status == OverlayStatus.WARNING)) {
                    statusView?.visibility = View.VISIBLE
                } else if (!expanded) {
                    statusView?.visibility = View.GONE
                }
                liveButton?.text = if (st.isLiveActive) "Stop Live" else "Live"
                wakeButton?.text = if (st.isWakeActive) "Mic ON" else "Wake"

                val nowMs = System.currentTimeMillis()
                val isTerminal = st.status == OverlayStatus.SUCCESS || st.status == OverlayStatus.ERROR || st.status == OverlayStatus.WARNING
                if (isTerminal || st.isRunning || st.isLiveActive || st.isWakeActive) {
                    if (isTerminal || nowMs - lastLiveNotifMs > 360L || st.message != lastLiveNotifText) {
                        lastLiveNotifMs = nowMs
                        lastLiveNotifText = st.message
                        updateLiveNotification(st)
                    }
                }

                annotationView?.setAnnotations(st.annotations)
                if (st.annotations.isNotEmpty() && st.status != OverlayStatus.WARNING) {
                    autoClearJob?.cancel()
                    autoClearJob = serviceScope.launch {
                        delay(12000L)
                        AgentStateBus.clearAnnotations()
                    }
                }
            }
        }
    }

    private fun startLiveLoop() {
        if (liveLoopJob?.isActive == true) return
        lastScreenHash = 0
        recentConversationTurns.clear()
        AgentStateBus.clearStop()
        AgentStateBus.update(status = OverlayStatus.LIVE, message = "Live listening continuously...", isLiveActive = true)
        updateNotification("Live Assist active — mic listening & screen watching")

        // Keep continuous mic listening enabled during Live Assist!
        if (wakeWordManager.hasMicPermission()) {
            wakeWordManager.startContinuousConversation()
        } else {
            AgentStateBus.update(status = OverlayStatus.WARNING, message = "Live active (grant Mic for continuous voice)")
        }

        val history = mutableListOf<String>()
        var step = 0
        liveLoopJob = serviceScope.launch {
            while (isActive) {
                val intervalMs = llmClient.getSavedLiveIntervalSec() * 1000L
                val svc = AgentAccessibilityService.instance
                if (svc == null) {
                    delay(intervalMs)
                    continue
                }
                val activePkg = withContext(Dispatchers.IO) { svc.activePackageName() }
                if (activePkg == packageName) {
                    delay(intervalMs)
                    continue
                }

                val autoAct = llmClient.getSavedLiveAutoAct()
                val goal = llmClient.getSavedLiveGoal().trim()
                if (!autoAct || goal.isBlank()) {
                    // In continuous voice mode, only send proactive watch tips when the screen changes noticeably.
                    val screenText = withContext(Dispatchers.IO) { svc.readScreenNodes(maxChars = 4200) }
                    val hash = screenText.hashCode()
                    if (hash == lastScreenHash) {
                        delay(intervalMs)
                        continue
                    }
                    lastScreenHash = hash
                    val screenshot = if (llmClient.getSavedUseVision() && llmClient.getSavedMode().supportsVision) {
                        withContext(Dispatchers.IO) { svc.takeScreenshotBase64(maxWidth = 720, quality = 60) }
                    } else null
                    val res = llmClient.askLiveGuidance(goal, screenText, screenshot)
                    if (res.success) {
                        handleLiveGuidanceOutput(res.content)
                    }
                    delay(intervalMs)
                    continue
                }

                val screenText = withContext(Dispatchers.IO) { svc.readScreenNodes(maxChars = 6500) }
                val screenshot = if (llmClient.getSavedUseVision() && llmClient.getSavedMode().supportsVision) {
                    withContext(Dispatchers.IO) { svc.takeScreenshotBase64(maxWidth = 840, quality = 65) }
                } else null
                step++
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Live Step $step/60: thinking...")
                val res = llmClient.askNextStep(
                    goal = goal,
                    stepNumber = step,
                    maxSteps = 60,
                    history = history,
                    screenContext = screenText,
                    screenshotBase64 = screenshot
                )
                if (res.success) {
                    val batch = executor.parseActionsBatch(res.content)
                    for (action in batch) {
                        when (action.action.lowercase()) {
                            "done" -> {
                                val doneTxt = action.text.ifBlank { "Live goal done!" }
                                AgentStateBus.update(status = OverlayStatus.SUCCESS, message = doneTxt)
                                voiceResponder.speak(doneTxt)
                                stopLiveLoop()
                                return@launch
                            }
                            "fail" -> {
                                val failTxt = action.text.ifBlank { "Live goal failed" }
                                AgentStateBus.update(status = OverlayStatus.ERROR, message = failTxt)
                                voiceResponder.speak(failTxt)
                                stopLiveLoop()
                                return@launch
                            }
                            "ask_user", "ask" -> {
                                executor.executeSingleAction(action) { Log.i(TAG, it) }
                                voiceResponder.speak(action.text.ifBlank { "Please check your screen." })
                                stopLiveLoop()
                                return@launch
                            }
                            else -> {
                                val actRes = executor.executeSingleAction(action) { Log.i(TAG, it) }
                                history.add("Step $step (${action.action} ${action.target}): ${actRes.summary}")
                                AgentStateBus.update(
                                    status = if (actRes.success) OverlayStatus.LIVE else OverlayStatus.WARNING,
                                    message = actRes.summary
                                )
                            }
                        }
                    }
                } else {
                    AgentStateBus.update(status = OverlayStatus.ERROR, message = res.error ?: "Live AI error")
                }
                delay(intervalMs)
            }
        }
    }

    private fun handleLiveGuidanceOutput(raw: String) {
        val trimmed = raw.trim()
        val start = trimmed.indexOf('{')
        val end = trimmed.lastIndexOf('}')
        if (start >= 0 && end > start) {
            try {
                val obj = JSONObject(trimmed.substring(start, end + 1))
                val tip = obj.optString("tip", "").trim()
                val kind = obj.optString("kind", "box").trim().lowercase()
                val x1 = obj.optDouble("x", 0.0).toFloat()
                val y1 = obj.optDouble("y", 0.0).toFloat()
                val x2 = obj.optDouble("x2", 0.0).toFloat()
                val y2 = obj.optDouble("y2", 0.0).toFloat()
                if (x1 > 0f || y1 > 0f || x2 > 0f || y2 > 0f) {
                    val annKind = if (kind == "arrow") AnnotationKind.ARROW else AnnotationKind.BOX
                    AgentStateBus.setAnnotations(
                        listOf(
                            ScreenAnnotation(
                                kind = annKind,
                                x1 = x1,
                                y1 = y1,
                                x2 = x2,
                                y2 = y2,
                                label = tip,
                                colorHex = if (annKind == AnnotationKind.ARROW) Color.parseColor("#FFAB40") else Color.parseColor("#00E5FF"),
                                normalized = true
                            )
                        )
                    )
                }
                if (tip.isNotBlank()) {
                    AgentStateBus.update(status = OverlayStatus.LIVE, message = tip)
                    updateNotification(tip)
                    voiceResponder.speak(tip)
                    return
                }
            } catch (_: Exception) {
            }
        }
        val clean = trimmed.replace('\n', ' ')
        AgentStateBus.update(status = OverlayStatus.LIVE, message = clean)
        updateNotification(clean)
        voiceResponder.speak(clean)
    }

    private fun stopLiveLoop() {
        liveLoopJob?.cancel()
        liveLoopJob = null
        voiceResponder.stopSpeaking()
        wakeWordManager.stop()
        AgentStateBus.update(isLiveActive = false)
        if (AgentStateBus.state.value.status == OverlayStatus.LIVE) {
            AgentStateBus.update(status = OverlayStatus.IDLE, message = "Live stopped")
        }
        updateNotification("Floating assistant idle")
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        statusView?.visibility = if (expanded) View.VISIBLE else View.GONE
        overlayRoot?.getChildAt(1)?.visibility = if (expanded) View.VISIBLE else View.GONE
    }

    private fun attachAnnotationOverlay() {
        if (annotationView != null) return
        val wm = windowManager ?: return
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        val view = ScreenAnnotationView(this)
        try {
            wm.addView(view, params)
            annotationView = view
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach ScreenAnnotationView", e)
        }
    }

    private fun detachAnnotationOverlay() {
        annotationView?.let { v ->
            try {
                windowManager?.removeView(v)
            } catch (_: Exception) {
            }
        }
        annotationView = null
    }

    private fun attachOverlay() {
        if (overlayRoot != null) return
        val wm = windowManager ?: return
        val layoutType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            layoutType,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(140)
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = frostedDrawable(
                topColor = Color.parseColor("#C8141E30"),
                bottomColor = Color.parseColor("#C805070D"),
                strokeColor = Color.parseColor("#66FFFFFF"),
                strokeDp = 1f,
                radiusPx = dp(24).toFloat()
            )
            setPadding(dp(8), dp(8), dp(8), dp(8))
        }

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }

        val orb = ImageView(this).apply {
            setImageResource(R.mipmap.ic_launcher_round)
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = frostedDrawable(
                topColor = Color.parseColor("#D60F1728"),
                bottomColor = Color.parseColor("#CC05080F"),
                strokeColor = Color.parseColor("#00E5FF"),
                strokeDp = 1.8f,
                radiusPx = dp(22).toFloat()
            )
            setPadding(dp(3), dp(3), dp(3), dp(3))
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(42), dp(42))
        }
        orbView = orb

        val status = TextView(this).apply {
            text = "Ready"
            setTextColor(Color.parseColor("#80D8FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 2
            setPadding(dp(8), 0, dp(6), 0)
            visibility = View.GONE
        }
        statusView = status

        header.addView(orb)
        header.addView(status)

        val controls = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(6), 0, 0)
            visibility = View.GONE
        }
        val micBtn = chipButton("Mic", Color.parseColor("#00E5FF")) {
            wakeWordManager.triggerSingleCommandCapture()
        }
        val wakeBtn = chipButton("Wake", Color.parseColor("#64FFDA")) {
            if (AgentStateBus.state.value.isWakeActive) wakeWordManager.stop() else wakeWordManager.startWakeListening()
        }
        wakeButton = wakeBtn
        val liveBtn = chipButton("Live", Color.parseColor("#B388FF")) {
            if (liveLoopJob?.isActive == true) stopLiveLoop() else startLiveLoop()
        }
        liveButton = liveBtn
        val clearBtn = chipButton("Clr", Color.parseColor("#FFD740")) {
            AgentStateBus.clearAnnotations()
        }
        val stopBtn = chipButton("Stop", Color.parseColor("#FF5252")) {
            AgentStateBus.requestStop()
            AgentStateBus.clearAnnotations()
            stopLiveLoop()
        }
        val closeBtn = chipButton("✕", Color.parseColor("#CFD8DC")) {
            stopLiveLoop()
            AgentStateBus.clearAnnotations()
            stopSelf()
        }
        controls.addView(micBtn)
        controls.addView(wakeBtn)
        controls.addView(liveBtn)
        controls.addView(clearBtn)
        controls.addView(stopBtn)
        controls.addView(closeBtn)

        root.addView(header)
        root.addView(controls)

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false
        orb.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (kotlin.math.abs(dx) > 6 || kotlin.math.abs(dy) > 6) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    try {
                        wm.updateViewLayout(root, params)
                    } catch (_: Exception) {
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) setExpanded(!expanded)
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(root, params)
            overlayRoot = root
            AgentStateBus.update(isOverlayActive = true)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach overlay view", e)
        }
    }

    private fun detachOverlay() {
        overlayRoot?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {
            }
        }
        overlayRoot = null
    }

    private fun chipButton(label: String, textColor: Int, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 10.5f)
            background = frostedDrawable(
                topColor = Color.parseColor("#38FFFFFF"),
                bottomColor = Color.parseColor("#18FFFFFF"),
                strokeColor = Color.parseColor("#55FFFFFF"),
                strokeDp = 0.8f,
                radiusPx = dp(12).toFloat()
            )
            setPadding(dp(8), dp(5), dp(8), dp(5))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(4) }
            setOnClickListener { onClick() }
        }
    }

    private fun frostedDrawable(
        topColor: Int,
        bottomColor: Int,
        strokeColor: Int,
        strokeDp: Float,
        radiusPx: Float
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TOP_BOTTOM,
            intArrayOf(topColor, bottomColor)
        ).apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setStroke(dp(strokeDp).coerceAtLeast(1), strokeColor)
        }
    }

    private fun dp(value: Int): Int = dp(value.toFloat())

    private fun dp(value: Float): Int =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value, resources.displayMetrics).toInt()

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Galaxy Agent Live Chip & Now Bar",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Live status chip & Now Bar progress showing what Galaxy Agent is working on"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun shortChipLabel(text: String, status: OverlayStatus, isRunning: Boolean, isLive: Boolean, isWake: Boolean): String {
        val stepMatch = Regex("""Step\s+(\d+(?:/\d+|/∞)?)""").find(text)
        if (stepMatch != null) return "Step ${stepMatch.groupValues[1]}"
        return when {
            status == OverlayStatus.SUCCESS -> "Done ✓"
            status == OverlayStatus.ERROR -> "Error"
            status == OverlayStatus.WARNING -> "Needs You"
            isLive -> "Live"
            isRunning && text.startsWith("Game", true) -> "Game"
            isRunning && text.startsWith("Fill:", true) -> "Typing"
            isRunning -> "Working"
            isWake -> "Hey Galaxy"
            else -> "Ready"
        }
    }

    private fun buildNotification(
        text: String,
        status: OverlayStatus = OverlayStatus.IDLE,
        isRunning: Boolean = false,
        isLive: Boolean = false,
        isWake: Boolean = false
    ): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            this,
            1,
            Intent(this, OverlayService::class.java).apply { action = ACTION_STOP_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val chipText = shortChipLabel(text, status, isRunning, isLive, isWake)
        val accentHex = when (status) {
            OverlayStatus.LIVE -> Color.parseColor("#00E5FF")
            OverlayStatus.RUNNING -> Color.parseColor("#8B5CF6")
            OverlayStatus.SUCCESS -> Color.parseColor("#00E676")
            OverlayStatus.WARNING -> Color.parseColor("#FFD740")
            OverlayStatus.ERROR -> Color.parseColor("#FF5252")
            OverlayStatus.IDLE -> if (isWake) Color.parseColor("#64FFDA") else Color.parseColor("#80D8FF")
        }

        if (isRunning && runStartedAtMs == 0L) runStartedAtMs = System.currentTimeMillis()
        if (!isRunning && !isLive) runStartedAtMs = 0L

        val stepPair = Regex("""Step\s+(\d+)/(\d+)""").find(text)
        val curStep = stepPair?.groupValues?.getOrNull(1)?.toIntOrNull()
        val maxStep = stepPair?.groupValues?.getOrNull(2)?.toIntOrNull()

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        builder
            .setContentTitle(if (isRunning || isLive) "Galaxy Agent • $chipText" else "Galaxy Agent")
            .setContentText(text.take(160))
            .setSubText(chipText)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setColor(accentHex)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(if (isRunning) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STATUS)
            .setOnlyAlertOnce(true)
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                    if (isRunning || isLive) "Stop" else "Close",
                    stopPending
                ).build()
            )
            .setStyle(Notification.BigTextStyle().bigText(text))

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setColorized(isRunning || isLive)
        }
        if (runStartedAtMs > 0L) {
            builder.setWhen(runStartedAtMs).setShowWhen(true).setUsesChronometer(true)
        }
        if (isRunning && curStep != null && maxStep != null && maxStep > 0) {
            builder.setProgress(maxStep, curStep.coerceIn(0, maxStep), false)
        } else if (isRunning) {
            builder.setProgress(100, 0, true)
        }

        // Safely invoke API 36+ Live Update / Now Bar chip promotion methods when available at runtime.
        runCatching {
            val m1 = builder.javaClass.getMethod("setRequestPromotedOngoing", Boolean::class.javaPrimitiveType)
            m1.invoke(builder, true)
        }
        runCatching {
            val m2 = builder.javaClass.getMethod("setShortCriticalText", String::class.java)
            m2.invoke(builder, chipText)
        }

        val notif = builder.build()
        notif.extras.putBoolean("android.requestPromotedOngoing", true)
        notif.extras.putString("android.shortCriticalText", chipText)
        return notif
    }

    private fun startForegroundCompat(text: String) {
        val notif = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateLiveNotification(st: AgentBusState) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(
            NOTIF_ID,
            buildNotification(
                text = st.message,
                status = st.status,
                isRunning = st.isRunning,
                isLive = st.isLiveActive,
                isWake = st.isWakeActive
            )
        )
    }

    private fun updateNotification(text: String) {
        val st = AgentStateBus.state.value
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(
            NOTIF_ID,
            buildNotification(text, st.status, st.isRunning, st.isLiveActive, st.isWakeActive)
        )
    }
}

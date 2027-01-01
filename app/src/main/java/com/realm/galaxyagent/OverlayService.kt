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
 * Floating Liquid Glass overlay bubble, full-screen non-touchable box/arrow annotation layer,
 * "Hey Galaxy" wake word controller, and Gemini Live-style continuous screen assistance service.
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
    private var orbView: TextView? = null
    private var statusView: TextView? = null
    private var liveButton: TextView? = null
    private var wakeButton: TextView? = null
    private var expanded = false

    private var stateCollectorJob: Job? = null
    private var liveLoopJob: Job? = null
    private var autoClearJob: Job? = null
    private var lastScreenHash: Int = 0

    private lateinit var llmClient: LlmClient
    private lateinit var executor: AgentExecutor
    private lateinit var wakeWordManager: WakeWordManager

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        llmClient = LlmClient(applicationContext, prefs)
        executor = AgentExecutor(applicationContext, AppLauncher(applicationContext), llmClient)
        wakeWordManager = WakeWordManager(
            context = applicationContext,
            onStateChanged = { wakeState, msg ->
                val active = wakeState == WakeState.LISTENING_WAKE || wakeState == WakeState.LISTENING_COMMAND
                AgentStateBus.update(
                    status = when (wakeState) {
                        WakeState.LISTENING_COMMAND -> OverlayStatus.LIVE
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
            onCommandCaptured = { command ->
                Log.i(TAG, "Voice command captured: $command")
                AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Heard: \"$command\"")
                serviceScope.launch {
                    executor.runCommand(
                        rawCommand = command,
                        mode = llmClient.getSavedMode(),
                        apiKey = llmClient.getSavedGeminiKey(),
                        localEndpoint = llmClient.getSavedLocalEndpoint(),
                        geminiModel = llmClient.getSavedGeminiModel(),
                        useVision = llmClient.getSavedUseVision(),
                        onLog = { Log.i(TAG, it) }
                    )
                }
            }
        )

        createNotificationChannel()
        startForegroundCompat("Liquid glass assistant ready")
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
            ACTION_STOP_ALL -> {
                AgentStateBus.requestStop()
                AgentStateBus.clearAnnotations()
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
        stopLiveLoop()
        wakeWordManager.destroy()
        stateCollectorJob?.cancel()
        detachOverlay()
        detachAnnotationOverlay()
        AgentStateBus.clearAnnotations()
        AgentStateBus.update(isOverlayActive = false, isLiveActive = false, isWakeActive = false, wakeStatus = "Wake word off")
        serviceScope.cancel()
        super.onDestroy()
    }

    private fun observeStateBus() {
        stateCollectorJob?.cancel()
        stateCollectorJob = serviceScope.launch {
            AgentStateBus.state.collect { st ->
                val accent = when (st.status) {
                    OverlayStatus.LIVE -> Color.parseColor("#00E5FF")
                    OverlayStatus.RUNNING -> Color.parseColor("#7C4DFF")
                    OverlayStatus.SUCCESS -> Color.parseColor("#00E676")
                    OverlayStatus.WARNING -> Color.parseColor("#FFD740")
                    OverlayStatus.ERROR -> Color.parseColor("#FF5252")
                    OverlayStatus.IDLE -> if (st.isWakeActive) Color.parseColor("#40C4FF") else Color.parseColor("#80D8FF")
                }
                orbView?.background = liquidGlassDrawable(
                    topColor = Color.parseColor("#D90D1626"),
                    bottomColor = Color.parseColor("#CC05080F"),
                    strokeColor = accent,
                    strokeDp = 1.6f,
                    radiusPx = dp(22).toFloat()
                )
                orbView?.text = when {
                    st.isLiveActive -> "LIVE"
                    st.isRunning -> "•••"
                    st.isWakeActive -> "HEY"
                    else -> "GA"
                }
                statusView?.text = st.message.take(100)
                statusView?.setTextColor(accent)
                liveButton?.text = if (st.isLiveActive) "Stop Live" else "Live"
                wakeButton?.text = if (st.isWakeActive) "Wake ON" else "Wake"

                // Update full-screen box/arrow annotations layer.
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
        AgentStateBus.clearStop()
        AgentStateBus.update(status = OverlayStatus.LIVE, message = "Live assist watching...", isLiveActive = true)
        updateNotification("Live Assist active — reading screen")

        val history = mutableListOf<String>()
        var step = 0
        liveLoopJob = serviceScope.launch {
            while (isActive) {
                val intervalMs = llmClient.getSavedLiveIntervalSec() * 1000L
                val svc = AgentAccessibilityService.instance
                if (svc == null) {
                    AgentStateBus.update(status = OverlayStatus.WARNING, message = "Live paused: enable Accessibility")
                    delay(intervalMs)
                    continue
                }
                val activePkg = withContext(Dispatchers.IO) { svc.activePackageName() }
                if (activePkg == packageName) {
                    AgentStateBus.update(status = OverlayStatus.LIVE, message = "Live ready — switch to any app")
                    delay(intervalMs)
                    continue
                }

                val screenText = withContext(Dispatchers.IO) { svc.readScreenNodes(maxChars = 4200) }
                val hash = screenText.hashCode()
                val mode = llmClient.getSavedMode()
                val useVision = llmClient.getSavedUseVision() && mode == LlmMode.GEMINI
                val autoAct = llmClient.getSavedLiveAutoAct()
                val goal = llmClient.getSavedLiveGoal().trim()

                if (hash == lastScreenHash && !autoAct) {
                    delay(intervalMs)
                    continue
                }
                lastScreenHash = hash

                val screenshot = if (useVision) {
                    withContext(Dispatchers.IO) { svc.takeScreenshotBase64(maxWidth = 640, quality = 52) }
                } else null

                if (autoAct && goal.isNotBlank()) {
                    step++
                    AgentStateBus.update(status = OverlayStatus.RUNNING, message = "Live Step $step: thinking...")
                    val res = llmClient.askNextStep(
                        goal = goal,
                        stepNumber = step,
                        maxSteps = 20,
                        history = history,
                        screenContext = screenText,
                        screenshotBase64 = screenshot
                    )
                    if (res.success) {
                        val action = executor.parseActionJson(res.content)
                        if (action != null) {
                            when (action.action.lowercase()) {
                                "done" -> {
                                    AgentStateBus.update(status = OverlayStatus.SUCCESS, message = action.text.ifBlank { "Live goal done!" })
                                    stopLiveLoop()
                                    break
                                }
                                "fail" -> {
                                    AgentStateBus.update(status = OverlayStatus.ERROR, message = action.text.ifBlank { "Live goal failed" })
                                    stopLiveLoop()
                                    break
                                }
                                "ask_user", "ask" -> {
                                    executor.executeSingleAction(action) { Log.i(TAG, it) }
                                    stopLiveLoop()
                                    break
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
                } else {
                    val res = llmClient.askLiveGuidance(
                        goal = goal,
                        screenContext = screenText,
                        screenshotBase64 = screenshot
                    )
                    if (res.success) {
                        handleLiveGuidanceOutput(res.content)
                    } else {
                        AgentStateBus.update(status = OverlayStatus.ERROR, message = res.error ?: "Live error")
                    }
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
                    return
                }
            } catch (_: Exception) {
                // Fall back to plain text below.
            }
        }
        val clean = trimmed.replace('\n', ' ')
        AgentStateBus.update(status = OverlayStatus.LIVE, message = clean)
        updateNotification(clean)
    }

    private fun stopLiveLoop() {
        liveLoopJob?.cancel()
        liveLoopJob = null
        AgentStateBus.update(isLiveActive = false)
        if (AgentStateBus.state.value.status == OverlayStatus.LIVE) {
            AgentStateBus.update(status = OverlayStatus.IDLE, message = "Live stopped")
        }
        updateNotification("Floating assistant idle")
    }

    private fun setExpanded(value: Boolean) {
        expanded = value
        statusView?.visibility = if (expanded) View.VISIBLE else View.GONE
        (overlayRoot?.getChildAt(1))?.visibility = if (expanded) View.VISIBLE else View.GONE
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
            background = liquidGlassDrawable(
                topColor = Color.parseColor("#C8131B2E"),
                bottomColor = Color.parseColor("#C804060B"),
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

        val orb = TextView(this).apply {
            text = "GA"
            setTextColor(Color.WHITE)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            gravity = Gravity.CENTER
            background = liquidGlassDrawable(
                topColor = Color.parseColor("#D90D1626"),
                bottomColor = Color.parseColor("#CC05080F"),
                strokeColor = Color.parseColor("#00E5FF"),
                strokeDp = 1.6f,
                radiusPx = dp(22).toFloat()
            )
            setPadding(dp(12), dp(8), dp(12), dp(8))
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
        val wakeBtn = chipButton("Wake", Color.parseColor("#40C4FF")) {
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
            wakeWordManager.stop()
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
            background = liquidGlassDrawable(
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

    private fun liquidGlassDrawable(
        topColor: Int,
        bottomColor: Int,
        strokeColor: Int,
        strokeDp: Float,
        radiusPx: Float
    ): GradientDrawable {
        return GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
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
                "GalaxyAgent Live & Wake Assistant",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls Liquid Glass overlay, Hey Galaxy wake word, and live screen assistance"
            }
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(text: String): Notification {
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
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        return builder
            .setContentTitle("GalaxyAgent")
            .setContentText(text)
            .setSmallIcon(android.R.drawable.ic_menu_compass)
            .setContentIntent(openPending)
            .addAction(
                Notification.Action.Builder(
                    Icon.createWithResource(this, android.R.drawable.ic_media_pause),
                    "Stop",
                    stopPending
                ).build()
            )
            .setOngoing(true)
            .build()
    }

    private fun startForegroundCompat(text: String) {
        val notif = buildNotification(text)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notif, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notif)
        }
    }

    private fun updateNotification(text: String) {
        (getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).notify(NOTIF_ID, buildNotification(text))
    }
}

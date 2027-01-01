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

/**
 * Floating dark-glass overlay bubble and Gemini Live-style continuous screen assistance service.
 * Requires SYSTEM_ALERT_WINDOW ("Draw over other apps") to display the floating pill.
 */
class OverlayService : Service() {

    companion object {
        private const val TAG = "GalaxyAgentOverlay"
        private const val CHANNEL_ID = "galaxy_agent_live_channel"
        private const val NOTIF_ID = 4201

        const val ACTION_SHOW_OVERLAY = "com.realm.galaxyagent.SHOW_OVERLAY"
        const val ACTION_START_LIVE = "com.realm.galaxyagent.START_LIVE"
        const val ACTION_STOP_LIVE = "com.realm.galaxyagent.STOP_LIVE"
        const val ACTION_STOP_ALL = "com.realm.galaxyagent.STOP_ALL"

        fun canDrawOverlays(context: Context): Boolean = Settings.canDrawOverlays(context)

        fun startOverlay(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_SHOW_OVERLAY }
            startServiceCompat(context, intent)
        }

        fun startLiveAssist(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_START_LIVE }
            startServiceCompat(context, intent)
        }

        fun stopLiveAssist(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_STOP_LIVE }
            context.startService(intent)
        }

        fun stopAll(context: Context) {
            val intent = Intent(context, OverlayService::class.java).apply { action = ACTION_STOP_ALL }
            context.startService(intent)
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
    private var orbView: TextView? = null
    private var statusView: TextView? = null
    private var controlsRow: LinearLayout? = null
    private var liveButton: TextView? = null
    private var expanded = false

    private var stateCollectorJob: Job? = null
    private var liveLoopJob: Job? = null
    private var lastScreenHash: Int = 0

    private lateinit var llmClient: LlmClient
    private lateinit var executor: AgentExecutor

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
        llmClient = LlmClient(applicationContext, prefs)
        executor = AgentExecutor(applicationContext, AppLauncher(applicationContext), llmClient)
        createNotificationChannel()
        startForegroundCompat("Overlay ready")
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        if (canDrawOverlays(this)) {
            attachOverlay()
        } else {
            Log.w(TAG, "SYSTEM_ALERT_WINDOW not granted; running without floating bubble")
        }
        observeStateBus()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_SHOW_OVERLAY -> {
                if (canDrawOverlays(this) && overlayRoot == null) attachOverlay()
                updateNotification("Floating assistant active")
            }
            ACTION_START_LIVE -> {
                if (canDrawOverlays(this) && overlayRoot == null) attachOverlay()
                startLiveLoop()
            }
            ACTION_STOP_LIVE -> stopLiveLoop()
            ACTION_STOP_ALL -> {
                AgentStateBus.requestStop()
                stopLiveLoop()
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_STICKY
    }

    override fun onDestroy() {
        stopLiveLoop()
        stateCollectorJob?.cancel()
        detachOverlay()
        AgentStateBus.update(isOverlayActive = false, isLiveActive = false)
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
                    OverlayStatus.IDLE -> Color.parseColor("#80D8FF")
                }
                orbView?.background = pillBg(Color.parseColor("#CC0A0F18"), accent, 2f)
                orbView?.text = when {
                    st.isLiveActive -> "LIVE"
                    st.isRunning -> "•••"
                    else -> "GA"
                }
                statusView?.text = st.message.take(90)
                statusView?.setTextColor(accent)
                liveButton?.text = if (st.isLiveActive) "Stop Live" else "Live"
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
                    AgentStateBus.update(
                        status = OverlayStatus.WARNING,
                        message = "Live paused: enable Accessibility Service"
                    )
                    delay(intervalMs)
                    continue
                }

                val activePkg = withContext(Dispatchers.IO) { svc.activePackageName() }
                if (activePkg == packageName) {
                    AgentStateBus.update(
                        status = OverlayStatus.LIVE,
                        message = "Live ready — switch to any app"
                    )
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
                                    val msg = action.text.ifBlank { "Live goal done!" }
                                    AgentStateBus.update(status = OverlayStatus.SUCCESS, message = msg)
                                    stopLiveLoop()
                                    break
                                }
                                "fail" -> {
                                    val msg = action.text.ifBlank { "Live goal failed" }
                                    AgentStateBus.update(status = OverlayStatus.ERROR, message = msg)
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
                        AgentStateBus.update(
                            status = OverlayStatus.ERROR,
                            message = res.error ?: "Live AI error"
                        )
                    }
                } else {
                    val res = llmClient.askLiveGuidance(
                        goal = goal,
                        screenContext = screenText,
                        screenshotBase64 = screenshot
                    )
                    if (res.success) {
                        val tip = res.content.replace('\n', ' ').trim()
                        Log.i(TAG, "Live tip: $tip")
                        AgentStateBus.update(status = OverlayStatus.LIVE, message = tip)
                        updateNotification(tip)
                    } else {
                        AgentStateBus.update(
                            status = OverlayStatus.ERROR,
                            message = res.error ?: "Live error"
                        )
                    }
                }

                delay(intervalMs)
            }
        }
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
            background = pillBg(Color.parseColor("#B805080F"), Color.parseColor("#44FFFFFF"), 1f, dp(22).toFloat())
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
            background = pillBg(Color.parseColor("#CC0A0F18"), Color.parseColor("#00E5FF"), 2f)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        }
        orbView = orb

        val status = TextView(this).apply {
            text = "Ready"
            setTextColor(Color.parseColor("#80D8FF"))
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            maxLines = 2
            setPadding(dp(8), 0, dp(4), 0)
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
        val liveBtn = chipButton("Live", Color.parseColor("#00E5FF")) {
            if (liveLoopJob?.isActive == true) stopLiveLoop() else startLiveLoop()
        }
        liveButton = liveBtn
        val stopBtn = chipButton("Stop", Color.parseColor("#FF5252")) {
            AgentStateBus.requestStop()
            stopLiveLoop()
        }
        val openBtn = chipButton("Open", Color.WHITE) {
            val open = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
            }
            startActivity(open)
        }
        val closeBtn = chipButton("✕", Color.parseColor("#B0BEC5")) {
            stopLiveLoop()
            stopSelf()
        }
        controls.addView(liveBtn)
        controls.addView(stopBtn)
        controls.addView(openBtn)
        controls.addView(closeBtn)
        controlsRow = controls

        root.addView(header)
        root.addView(controls)

        // Smooth drag + tap-to-expand touch handler.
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
                    } catch (_: Exception) {}
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        expanded = !expanded
                        status.visibility = if (expanded) View.VISIBLE else View.GONE
                        controls.visibility = if (expanded) View.VISIBLE else View.GONE
                    }
                    true
                }
                else -> false
            }
        }

        try {
            wm.addView(root, params)
            overlayRoot = root
            AgentStateBus.update(isOverlayActive = true)
            Log.i(TAG, "Floating overlay attached")
        } catch (e: Exception) {
            Log.e(TAG, "Failed to attach overlay view", e)
        }
    }

    private fun detachOverlay() {
        overlayRoot?.let { view ->
            try {
                windowManager?.removeView(view)
            } catch (_: Exception) {}
        }
        overlayRoot = null
    }

    private fun chipButton(label: String, textColor: Int, onClick: () -> Unit): TextView {
        return TextView(this).apply {
            text = label
            setTextColor(textColor)
            setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f)
            background = pillBg(Color.parseColor("#33FFFFFF"), Color.parseColor("#44FFFFFF"), 1f, dp(12).toFloat())
            setPadding(dp(10), dp(5), dp(10), dp(5))
            layoutParams = LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(5) }
            setOnClickListener { onClick() }
        }
    }

    private fun pillBg(fill: Int, stroke: Int, strokeDp: Float, radiusPx: Float = dp(24).toFloat()): GradientDrawable {
        return GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = radiusPx
            setColor(fill)
            setStroke(dp(strokeDp.toInt()).coerceAtLeast(1), stroke)
        }
    }

    private fun dp(value: Int): Int {
        return TypedValue.applyDimension(
            TypedValue.COMPLEX_UNIT_DIP,
            value.toFloat(),
            resources.displayMetrics
        ).toInt()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "GalaxyAgent Live Assistant",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Controls floating overlay and continuous screen assistance"
            }
            val nm = getSystemService(NotificationManager::class.java)
            nm.createNotificationChannel(channel)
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
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.notify(NOTIF_ID, buildNotification(text))
    }
}

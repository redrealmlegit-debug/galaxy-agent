package com.realm.galaxyagent

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.drawable.Icon
import android.os.Build
import java.util.Locale

/**
 * Shared One UI Live Notification Chip & Now Bar builder/publisher.
 * Works whether OverlayService is active or not, showing live step timeline,
 * step count, active goal, and exact elapsed duration (never just bare "Done").
 */
object LiveChipNotifier {
    const val CHANNEL_ID = "galaxy_agent_overlay_channel"
    const val NOTIF_ID = 7007

    @Volatile
    private var appContext: Context? = null
    @Volatile
    private var lastPostMs: Long = 0L
    @Volatile
    private var lastSummary: String = ""

    fun init(context: Context) {
        appContext = context.applicationContext
        ensureChannel(context.applicationContext)
    }

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Galaxy Agent Live Chip & Now Bar",
                NotificationManager.IMPORTANCE_DEFAULT
            ).apply {
                description = "Live status chip & Now Bar showing active goal, step trail, and elapsed time"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
                lockscreenVisibility = Notification.VISIBILITY_PUBLIC
            }
            context.getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
    }

    fun formatDuration(ms: Long): String {
        val safe = ms.coerceAtLeast(0L)
        return when {
            safe < 1000L -> "${safe}ms"
            safe < 60_000L -> String.format(Locale.US, "%.1fs", safe / 1000.0)
            else -> {
                val totalSec = safe / 1000L
                val min = totalSec / 60L
                val sec = totalSec % 60L
                "${min}m ${sec}s"
            }
        }
    }

    fun postFromBus(st: AgentBusState, force: Boolean = false) {
        val ctx = appContext ?: return
        val now = System.currentTimeMillis()
        val isTerminal = st.status == OverlayStatus.SUCCESS || st.status == OverlayStatus.ERROR || st.status == OverlayStatus.WARNING
        if (!force && !isTerminal && now - lastPostMs < 300L && st.message == lastSummary) return
        lastPostMs = now
        lastSummary = st.message
        ensureChannel(ctx)
        runCatching {
            val nm = ctx.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            nm.notify(NOTIF_ID, buildNotification(ctx, st))
        }
    }

    fun buildNotification(context: Context, st: AgentBusState, overrideText: String? = null): Notification {
        val text = (overrideText ?: st.message).trim().ifBlank { "Ready" }
        val openPending = PendingIntent.getActivity(
            context,
            0,
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val stopPending = PendingIntent.getService(
            context,
            1,
            Intent(context, OverlayService::class.java).apply { action = OverlayService.ACTION_STOP_ALL },
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val liveElapsedMs = when {
            st.isRunning && st.taskStartMs > 0L -> (System.currentTimeMillis() - st.taskStartMs).coerceAtLeast(0L)
            st.elapsedMs > 0L -> st.elapsedMs
            else -> 0L
        }
        val durStr = if (liveElapsedMs > 0L) formatDuration(liveElapsedMs) else ""

        val chipText = buildString {
            when {
                st.status == OverlayStatus.SUCCESS -> append("Done")
                st.status == OverlayStatus.ERROR -> append("Error")
                st.status == OverlayStatus.WARNING -> append("Check")
                st.isLiveActive -> append("Live")
                st.isRunning && st.currentStep > 0 && st.maxSteps > 0 -> append("${st.currentStep}/${st.maxSteps}")
                st.isRunning && st.currentStep > 0 -> append("S${st.currentStep}")
                st.isRunning && text.startsWith("Game", true) -> append("Game")
                st.isRunning && text.startsWith("Fill:", true) -> append("Typing")
                st.isRunning -> append("Working")
                st.isWakeActive -> append("Hey Galaxy")
                else -> append("Ready")
            }
            if (durStr.isNotEmpty()) {
                append(" • ")
                append(if (liveElapsedMs >= 1000L && st.isRunning) "${liveElapsedMs / 1000L}s" else durStr)
            }
        }

        val accentHex = when (st.status) {
            OverlayStatus.LIVE -> Color.parseColor("#00E5FF")
            OverlayStatus.RUNNING -> Color.parseColor("#8B5CF6")
            OverlayStatus.SUCCESS -> Color.parseColor("#00E676")
            OverlayStatus.WARNING -> Color.parseColor("#FFD740")
            OverlayStatus.ERROR -> Color.parseColor("#FF5252")
            OverlayStatus.IDLE -> if (st.isWakeActive) Color.parseColor("#64FFDA") else Color.parseColor("#80D8FF")
        }

        val title = when {
            st.isRunning && st.currentStep > 0 && st.maxSteps > 0 ->
                "Galaxy Agent • Step ${st.currentStep}/${st.maxSteps}${if (durStr.isNotEmpty()) " • $durStr" else ""}"
            st.status == OverlayStatus.SUCCESS ->
                "Galaxy Agent • Done${if (durStr.isNotEmpty()) " in $durStr" else ""}${if (st.stepsLog.size > 1) " (${st.stepsLog.size} steps)" else ""}"
            st.status == OverlayStatus.ERROR ->
                "Galaxy Agent • Error${if (durStr.isNotEmpty()) " after $durStr" else ""}"
            st.status == OverlayStatus.WARNING ->
                "Galaxy Agent • Attention${if (durStr.isNotEmpty()) " • $durStr" else ""}"
            st.isLiveActive -> "Galaxy Agent • Live Voice & Vision"
            st.isWakeActive -> "Galaxy Agent • Listening"
            else -> "Galaxy Agent"
        }

        val bigBody = buildString {
            if (st.activeGoal.isNotBlank()) {
                append("Goal: ").append(st.activeGoal).append('\n')
            }
            append(text)
            if (durStr.isNotEmpty() || st.currentStep > 0) {
                append('\n')
                val metaParts = mutableListOf<String>()
                if (durStr.isNotEmpty()) metaParts.add("Time: $durStr")
                if (st.currentStep > 0) {
                    metaParts.add(if (st.maxSteps > 0) "Steps: ${st.currentStep}/${st.maxSteps}" else "Steps: ${st.currentStep}")
                } else if (st.stepsLog.isNotEmpty()) {
                    metaParts.add("Steps: ${st.stepsLog.size}")
                }
                append(metaParts.joinToString("  •  "))
            }
            if (st.stepsLog.isNotEmpty()) {
                append("\n\nActivity:")
                for (line in st.stepsLog.takeLast(6)) {
                    append("\n• ").append(line)
                }
            }
        }

        val collapsed = android.widget.RemoteViews(context.packageName, R.layout.notification_live_chip).apply {
            setTextViewText(R.id.notif_title, title)
            setTextViewText(R.id.notif_subtitle, text.take(120))
            setTextViewText(R.id.notif_chip, chipText)
            setTextColor(R.id.notif_chip, accentHex)
        }
        val expanded = android.widget.RemoteViews(context.packageName, R.layout.notification_live_expanded).apply {
            setTextViewText(R.id.notif_exp_title, title)
            setTextViewText(R.id.notif_exp_chip, chipText)
            setTextColor(R.id.notif_exp_chip, accentHex)
            setTextViewText(R.id.notif_exp_body, bigBody)
            setTextViewText(R.id.notif_exp_action, if (st.isRunning || st.isLiveActive) "Stop" else "Close")
            setOnClickPendingIntent(R.id.notif_exp_action, stopPending)
            when {
                st.isRunning && st.currentStep > 0 && st.maxSteps > 0 ->
                    setProgressBar(R.id.notif_exp_progress, st.maxSteps, st.currentStep.coerceIn(0, st.maxSteps), false)
                st.isRunning ->
                    setProgressBar(R.id.notif_exp_progress, 100, 0, true)
                st.status == OverlayStatus.ERROR ->
                    setProgressBar(R.id.notif_exp_progress, 100, 100, false)
                else ->
                    setProgressBar(R.id.notif_exp_progress, 100, 100, false)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                setColorStateList(
                    R.id.notif_exp_progress,
                    "setProgressTintList",
                    android.content.res.ColorStateList.valueOf(accentHex)
                )
            }
        }

        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(context, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(context)
        }

        builder
            .setContentTitle(title)
            .setContentText(text.take(160))
            .setSubText(chipText)
            .setSmallIcon(R.drawable.ic_launcher_monochrome)
            .setColor(accentHex)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(if (st.isRunning) Notification.CATEGORY_PROGRESS else Notification.CATEGORY_STATUS)
            .setOnlyAlertOnce(true)
            .setOngoing(st.isRunning || st.isLiveActive || st.isWakeActive || st.isOverlayActive)
            .setContentIntent(openPending)
            .setCustomContentView(collapsed)
            .setCustomBigContentView(expanded)
            .setCustomHeadsUpContentView(collapsed)
            .setStyle(Notification.DecoratedCustomViewStyle())

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            builder.setColorized(false)
        }
        if (st.isRunning && st.taskStartMs > 0L) {
            builder.setWhen(st.taskStartMs).setShowWhen(true).setUsesChronometer(true)
        } else {
            builder.setUsesChronometer(false)
        }

        // Safely invoke Android 16 / One UI 7+ promoted Live Update / Now Bar methods if present.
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
}

package com.realm.galaxyagent

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import android.widget.RemoteViews

/**
 * Custom home-screen widget integrating Galaxy Agent voice/Live actions
 * with user-selected Google Apps and Samsung Apps shortcuts.
 */
class GalaxyWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val TAG = "GalaxyWidget"
        const val ACTION_WIDGET_OPEN_APP = "com.realm.galaxyagent.ACTION_WIDGET_OPEN_APP"

        private val SLOT_IDS = intArrayOf(
            R.id.widget_slot_0,
            R.id.widget_slot_1,
            R.id.widget_slot_2,
            R.id.widget_slot_3
        )

        fun updateAllWidgets(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, GalaxyWidgetProvider::class.java))
            for (id in ids) {
                updateWidget(context, mgr, id)
            }
        }

        fun pinToHomeScreen(context: Context): Boolean {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return false
            val mgr = AppWidgetManager.getInstance(context)
            if (!mgr.isRequestPinAppWidgetSupported) return false
            return mgr.requestPinAppWidget(ComponentName(context, GalaxyWidgetProvider::class.java), null, null)
        }

        private fun updateWidget(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val cfg = WidgetCatalog.load(context)
            val views = RemoteViews(context.packageName, R.layout.galaxy_custom_widget)
            views.setInt(R.id.widget_root, "setBackgroundResource", cfg.theme.bgResId)
            views.setTextViewText(R.id.widget_title, cfg.title)
            views.setTextViewText(R.id.widget_subtitle, cfg.subtitle.ifBlank { "Google & Samsung Quick Hub" })
            views.setTextColor(R.id.widget_title, cfg.theme.accentHex)

            val openAppPi = PendingIntent.getActivity(
                context,
                9000 + widgetId,
                Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            views.setOnClickPendingIntent(R.id.widget_header_area, openAppPi)

            val micIntent = Intent(context, OverlayService::class.java).apply { action = OverlayService.ACTION_VOICE_ONCE }
            val micPi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(context, 9100 + widgetId, micIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            } else {
                PendingIntent.getService(context, 9100 + widgetId, micIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            views.setOnClickPendingIntent(R.id.widget_btn_mic, micPi)

            val liveIntent = Intent(context, OverlayService::class.java).apply { action = OverlayService.ACTION_START_LIVE }
            val livePi = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                PendingIntent.getForegroundService(context, 9200 + widgetId, liveIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            } else {
                PendingIntent.getService(context, 9200 + widgetId, liveIntent, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
            }
            views.setOnClickPendingIntent(R.id.widget_btn_live, livePi)

            val slots = cfg.selectedIds.mapNotNull { WidgetCatalog.byId(it) }.take(4)
            for (i in SLOT_IDS.indices) {
                val viewId = SLOT_IDS[i]
                val shortcut = slots.getOrNull(i)
                if (shortcut != null) {
                    views.setTextViewText(viewId, shortcut.label)
                    val appIntent = Intent(context, GalaxyWidgetProvider::class.java).apply {
                        action = ACTION_WIDGET_OPEN_APP
                        putExtra("app_query", shortcut.queryOrPackage)
                    }
                    val pi = PendingIntent.getBroadcast(
                        context,
                        9300 + widgetId * 10 + i,
                        appIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(viewId, pi)
                } else {
                    views.setTextViewText(viewId, "—")
                }
            }

            mgr.updateAppWidget(widgetId, views)
        }
    }

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        for (id in appWidgetIds) {
            updateWidget(context, appWidgetManager, id)
        }
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        if (intent.action == ACTION_WIDGET_OPEN_APP) {
            val query = intent.getStringExtra("app_query")?.trim().orEmpty()
            if (query.isNotEmpty()) {
                Log.i(TAG, "Widget shortcut tapped: $query")
                val res = AppLauncher(context.applicationContext).openApp(query)
                if (!res.success && query.contains("Finder", ignoreCase = true)) {
                    OverlayService.runTaskFromExternal(context, "open Samsung Finder", false)
                }
            }
        }
    }
}

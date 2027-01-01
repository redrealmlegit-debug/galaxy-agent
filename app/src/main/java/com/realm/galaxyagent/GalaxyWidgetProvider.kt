package com.realm.galaxyagent

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.os.Build
import android.util.Log
import android.widget.RemoteViews
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * Pixel-inspired Expressive home-screen widget provider supporting 4 layouts,
 * real rounded app icons, multi-layered ambient glass backgrounds, and
 * automatic sync with the active Expressive/wallpaper tonal palette.
 */
class GalaxyWidgetProvider : AppWidgetProvider() {

    companion object {
        private const val TAG = "GalaxyWidget"
        const val ACTION_WIDGET_OPEN_APP = "com.realm.galaxyagent.ACTION_WIDGET_OPEN_APP"

        private val SLOT_WRAP_IDS = intArrayOf(
            R.id.widget_slot_wrap_0,
            R.id.widget_slot_wrap_1,
            R.id.widget_slot_wrap_2,
            R.id.widget_slot_wrap_3
        )
        private val SLOT_ICON_IDS = intArrayOf(
            R.id.widget_icon_0,
            R.id.widget_icon_1,
            R.id.widget_icon_2,
            R.id.widget_icon_3
        )
        private val SLOT_TEXT_IDS = intArrayOf(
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
            return runCatching {
                mgr.requestPinAppWidget(ComponentName(context, GalaxyWidgetProvider::class.java), null, null)
            }.getOrDefault(false)
        }

        private fun renderCustomBackground(startHex: Int, endHex: Int, accentHex: Int, isCompact: Boolean): Bitmap {
            val w = 780
            val h = if (isCompact) 180 else 300
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val rect = RectF(2f, 2f, w - 2f, h - 2f)
            val corner = if (isCompact) h * 0.48f else 68f
            val clipPath = Path().apply { addRoundRect(rect, corner, corner, Path.Direction.CW) }
            canvas.save()
            canvas.clipPath(clipPath)

            // Base expressive dark tonal gradient.
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, w.toFloat(), h.toFloat(),
                    Color.argb(244, Color.red(startHex), Color.green(startHex), Color.blue(startHex)),
                    Color.argb(250, Color.red(endHex), Color.green(endHex), Color.blue(endHex)),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(rect, bgPaint)

            // Ambient radial glow orb (top-left) derived from accent.
            val orb1 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.14f, h * 0.08f, w * 0.54f,
                    Color.argb(115, Color.red(accentHex), Color.green(accentHex), Color.blue(accentHex)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(w * 0.14f, h * 0.08f, w * 0.54f, orb1)

            // Secondary complementary glow orb (bottom-right).
            val hsv = FloatArray(3)
            Color.colorToHSV(accentHex, hsv)
            hsv[0] = (hsv[0] + 46f) % 360f
            hsv[1] = (hsv[1] * 0.85f).coerceIn(0.25f, 1f)
            val secondary = Color.HSVToColor(hsv)
            val orb2 = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = RadialGradient(
                    w * 0.88f, h * 0.96f, w * 0.52f,
                    Color.argb(92, Color.red(secondary), Color.green(secondary), Color.blue(secondary)),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawCircle(w * 0.88f, h * 0.96f, w * 0.52f, orb2)

            // Subtle frosted top specular sheen for real glass depth.
            val sheenPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                shader = LinearGradient(
                    0f, 0f, 0f, h * 0.48f,
                    Color.argb(58, 255, 255, 255),
                    Color.TRANSPARENT,
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRect(0f, 0f, w.toFloat(), h * 0.48f, sheenPaint)
            canvas.restore()

            // Crisp top-lit luminous rim border.
            val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeWidth = 3.2f
                shader = LinearGradient(
                    0f, 0f, 0f, h.toFloat(),
                    intArrayOf(
                        Color.argb(190, 255, 255, 255),
                        Color.argb(155, Color.red(accentHex), Color.green(accentHex), Color.blue(accentHex)),
                        Color.argb(60, Color.red(secondary), Color.green(secondary), Color.blue(secondary))
                    ),
                    floatArrayOf(0f, 0.45f, 1f),
                    Shader.TileMode.CLAMP
                )
            }
            canvas.drawRoundRect(rect, corner, corner, strokePaint)
            return bmp
        }

        private fun renderAppIconBitmap(context: Context, launcher: AppLauncher, label: String, query: String, accentHex: Int): Bitmap {
            val size = 96
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(out)
            val pkg = launcher.resolvePackageForWidget(query)
            val drawable: Drawable? = pkg?.let {
                runCatching { context.packageManager.getApplicationIcon(it) }.getOrNull()
            }
            val rect = RectF(2f, 2f, size - 2f, size - 2f)
            if (drawable != null) {
                val raw = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
                val rc = Canvas(raw)
                drawable.setBounds(0, 0, size, size)
                drawable.draw(rc)
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = BitmapShader(raw, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
                }
                canvas.drawRoundRect(rect, size * 0.30f, size * 0.30f, paint)
                val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    style = Paint.Style.STROKE
                    strokeWidth = 2.4f
                    color = Color.argb(115, 255, 255, 255)
                }
                canvas.drawRoundRect(rect, size * 0.30f, size * 0.30f, rim)
                raw.recycle()
            } else {
                // Crisp expressive monogram fallback badge.
                val bg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    shader = LinearGradient(
                        0f, 0f, size.toFloat(), size.toFloat(),
                        Color.argb(200, Color.red(accentHex), Color.green(accentHex), Color.blue(accentHex)),
                        Color.argb(95, Color.red(accentHex), Color.green(accentHex), Color.blue(accentHex)),
                        Shader.TileMode.CLAMP
                    )
                }
                canvas.drawRoundRect(rect, size * 0.32f, size * 0.32f, bg)
                val textPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Color.WHITE
                    textSize = 44f
                    typeface = Typeface.DEFAULT_BOLD
                    textAlign = Paint.Align.CENTER
                }
                val ch = label.trim().firstOrNull()?.uppercase() ?: "G"
                val fm = textPaint.fontMetrics
                val baseY = size / 2f - (fm.ascent + fm.descent) / 2f
                canvas.drawText(ch, size / 2f, baseY, textPaint)
            }
            return out
        }

        private fun greetingForNow(): String {
            val h = Calendar.getInstance().get(Calendar.HOUR_OF_DAY)
            return when (h) {
                in 5..11 -> "Good morning"
                in 12..16 -> "Good afternoon"
                in 17..21 -> "Good evening"
                else -> "Night mode ready"
            }
        }

        private fun updateWidget(context: Context, mgr: AppWidgetManager, widgetId: Int) {
            val cfg = WidgetCatalog.load(context)
            val accent = cfg.effectiveAccent(context)
            val bgStart = cfg.effectiveBgStart(context)
            val bgEnd = cfg.effectiveBgEnd(context)
            val layoutId = when (cfg.style) {
                WidgetStyle.PILL_HUB -> R.layout.galaxy_custom_widget
                WidgetStyle.BENTO_GRID -> R.layout.galaxy_widget_bento
                WidgetStyle.AT_A_GLANCE -> R.layout.galaxy_widget_glance
                WidgetStyle.COMPACT_DOCK -> R.layout.galaxy_widget_compact
            }
            val views = RemoteViews(context.packageName, layoutId)
            views.setImageViewBitmap(
                R.id.widget_bg_image,
                renderCustomBackground(bgStart, bgEnd, accent, isCompact = cfg.style == WidgetStyle.COMPACT_DOCK)
            )
            views.setInt(R.id.widget_root, "setBackgroundResource", 0)

            // Title & subtitle vary slightly for Glance + Bar vs other styles.
            if (cfg.style == WidgetStyle.AT_A_GLANCE) {
                val dateStr = SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(Date())
                views.setTextViewText(R.id.widget_title, dateStr)
                views.setTextViewText(R.id.widget_subtitle, cfg.subtitle.ifBlank { greetingForNow() })
                views.setTextColor(R.id.widget_title, Color.WHITE)
                views.setTextColor(R.id.widget_btn_live, accent)
            } else if (cfg.style != WidgetStyle.COMPACT_DOCK) {
                views.setTextViewText(R.id.widget_title, cfg.title)
                if (cfg.style == WidgetStyle.PILL_HUB) {
                    views.setTextViewText(R.id.widget_subtitle, cfg.subtitle.ifBlank { "Expressive Quick Hub" })
                }
                views.setTextColor(R.id.widget_title, accent)
                views.setTextColor(R.id.widget_btn_live, accent)
            } else {
                views.setTextColor(R.id.widget_btn_live, accent)
            }

            if (cfg.style != WidgetStyle.COMPACT_DOCK) {
                val openAppPi = PendingIntent.getActivity(
                    context,
                    9000 + widgetId,
                    Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                views.setOnClickPendingIntent(R.id.widget_header_area, openAppPi)
            }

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

            val launcher = AppLauncher(context.applicationContext)
            val slots = cfg.resolvedShortcuts()
            for (i in 0 until 4) {
                val shortcut = slots.getOrNull(i)
                val iconViewId = SLOT_ICON_IDS[i]
                if (shortcut != null) {
                    val iconBmp = renderAppIconBitmap(context, launcher, shortcut.first, shortcut.second, accent)
                    views.setImageViewBitmap(iconViewId, iconBmp)
                    val appIntent = Intent(context, GalaxyWidgetProvider::class.java).apply {
                        action = ACTION_WIDGET_OPEN_APP
                        putExtra("app_query", shortcut.second)
                    }
                    val pi = PendingIntent.getBroadcast(
                        context,
                        9300 + widgetId * 10 + i,
                        appIntent,
                        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                    )
                    views.setOnClickPendingIntent(iconViewId, pi)
                    if (cfg.style == WidgetStyle.PILL_HUB || cfg.style == WidgetStyle.BENTO_GRID) {
                        views.setTextViewText(SLOT_TEXT_IDS[i], shortcut.first)
                        views.setOnClickPendingIntent(SLOT_WRAP_IDS[i], pi)
                    }
                } else {
                    if (cfg.style == WidgetStyle.PILL_HUB || cfg.style == WidgetStyle.BENTO_GRID) {
                        views.setTextViewText(SLOT_TEXT_IDS[i], "—")
                    }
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
                val launcher = AppLauncher(context.applicationContext)
                if (query.contains("galaxyfinder", true) || query.contains("finder", true)) {
                    val direct = launcher.openApp("com.samsung.android.app.galaxyfinder")
                    if (!direct.success) {
                        OverlayService.runTaskFromExternal(context, "open Finder", false)
                    }
                } else {
                    val res = launcher.openApp(query)
                    if (!res.success) {
                        OverlayService.runTaskFromExternal(context, "find $query", false)
                    }
                }
            }
        }
    }
}

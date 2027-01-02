package com.realm.galaxyagent

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.PathInterpolator
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import kotlin.math.roundToInt

enum class MiniCorner(val displayName: String, val gravity: Int) {
    TOP_RIGHT("Top Right", Gravity.TOP or Gravity.END),
    TOP_LEFT("Top Left", Gravity.TOP or Gravity.START),
    BOTTOM_RIGHT("Bottom Right", Gravity.BOTTOM or Gravity.END),
    BOTTOM_LEFT("Bottom Left", Gravity.BOTTOM or Gravity.START)
}

object ImageOverlayPrefs {
    private const val PREF_CORNER = "img_overlay_corner"
    private const val PREF_MINI_DP = "img_overlay_mini_dp"
    private const val PREF_TRANSPARENT = "img_overlay_transparent"
    private const val PREF_START_MINI = "img_overlay_start_mini"
    private const val PREF_ANIM_SPEED = "ui_anim_speed"

    fun getCorner(context: Context): MiniCorner {
        val raw = context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getString(PREF_CORNER, MiniCorner.TOP_RIGHT.name).orEmpty()
        return runCatching { MiniCorner.valueOf(raw) }.getOrDefault(MiniCorner.TOP_RIGHT)
    }

    fun setCorner(context: Context, corner: MiniCorner) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putString(PREF_CORNER, corner.name).apply()
    }

    fun getMiniSizeDp(context: Context): Int =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getInt(PREF_MINI_DP, 132).coerceIn(88, 220)

    fun setMiniSizeDp(context: Context, dpVal: Int) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putInt(PREF_MINI_DP, dpVal.coerceIn(88, 220)).apply()
    }

    /** Default FALSE: crisp opaque card when showing images (no washed-out transparency!). */
    fun isTransparentBg(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_TRANSPARENT, false)

    fun setTransparentBg(context: Context, enabled: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_TRANSPARENT, enabled).apply()
    }

    fun getStartMini(context: Context): Boolean =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(PREF_START_MINI, true)

    fun setStartMini(context: Context, enabled: Boolean) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putBoolean(PREF_START_MINI, enabled).apply()
    }

    fun getAnimSpeed(context: Context): Float =
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .getFloat(PREF_ANIM_SPEED, 1.0f).coerceIn(0.4f, 2.5f)

    fun setAnimSpeed(context: Context, speed: Float) {
        context.getSharedPreferences(LlmClient.PREFS_NAME, Context.MODE_PRIVATE)
            .edit().putFloat(PREF_ANIM_SPEED, speed.coerceIn(0.4f, 2.5f)).apply()
    }
}

/**
 * Interactive floating image window manager:
 * - Shows images OPAQUE & crisp by default in a mini corner window (customizable corner & size).
 * - Preserves natural bitmap aspect ratio (never forced square!).
 * - Smooth ease-out-expo expanding/collapsing animations scaled by Animation Speed setting.
 * - Tap mini window -> expands into full main view; tap outside image -> collapses back to mini!
 * - Top bar has X (close), ⋮ (Save to Gallery, Go to source, Pin/Unpin, Transparent bg toggle, Resize slider).
 * - Supports ordered multi-image series carousels (e.g. Samsung Galaxy S1 -> S26 Ultra!).
 */
class FloatingImageWindow(private val context: Context, private val windowManager: WindowManager) {

    private var rootView: View? = null
    private var items: List<FoundImage> = emptyList()
    private var currentIndex: Int = 0
    private var expanded: Boolean = false
    private var pinned: Boolean = false
    private var transparentBg: Boolean = false
    private var customScale: Float = 1.0f
    private var menuVisible: Boolean = false
    private val smoothEase = PathInterpolator(0.22f, 1f, 0.36f, 1f)

    fun isShowing(): Boolean = rootView != null
    fun isPinned(): Boolean = pinned

    fun show(list: List<FoundImage>, startMini: Boolean = ImageOverlayPrefs.getStartMini(context)) {
        if (list.isEmpty()) return
        items = list
        currentIndex = 0
        pinned = false
        transparentBg = ImageOverlayPrefs.isTransparentBg(context)
        customScale = 1.0f
        menuVisible = false
        expanded = !startMini
        rebuildWindow()
    }

    fun dismiss() {
        rootView?.let { v -> runCatching { windowManager.removeView(v) } }
        rootView = null
        menuVisible = false
        pinned = false
    }

    fun refreshStyleIfVisible() {
        if (rootView != null) {
            transparentBg = ImageOverlayPrefs.isTransparentBg(context)
            rebuildWindow()
        }
    }

    private fun animDur(baseMs: Long): Long {
        val speed = ImageOverlayPrefs.getAnimSpeed(context).coerceIn(0.4f, 2.5f)
        return (baseMs / speed).toLong().coerceIn(110L, 900L)
    }

    private fun dp(v: Float): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP, v, context.resources.displayMetrics
    ).roundToInt()

    private fun rebuildWindow() {
        rootView?.let { v -> runCatching { windowManager.removeView(v) } }
        val img = items.getOrNull(currentIndex) ?: return
        val corner = ImageOverlayPrefs.getCorner(context)
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val accent = img.accentColor
        val bmpRatio = (img.bitmap.width.toFloat() / img.bitmap.height.coerceAtLeast(1).toFloat())
            .coerceIn(0.42f, 2.35f)

        val dm = context.resources.displayMetrics
        if (!expanded) {
            // ===== MINI CORNER WINDOW =====
            val baseDp = ImageOverlayPrefs.getMiniSizeDp(context).toFloat()
            val miniLongPx = dp(baseDp)
            val wPx = if (bmpRatio >= 1f) miniLongPx else (miniLongPx * bmpRatio).roundToInt().coerceAtLeast(dp(64f))
            val hPx = if (bmpRatio >= 1f) (miniLongPx / bmpRatio).roundToInt().coerceAtLeast(dp(54f)) else miniLongPx

            val card = FrameLayout(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(18f).toFloat()
                    setColor(if (transparentBg) Color.argb(120, 10, 15, 26) else Color.parseColor("#FF0B111E"))
                    setStroke(dp(1.4f), Color.argb(200, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                clipToOutline = true
                elevation = dp(12f).toFloat()
                setOnClickListener {
                    expanded = true
                    menuVisible = false
                    rebuildWindow()
                }
            }
            val iv = ImageView(context).apply {
                setImageBitmap(img.bitmap)
                scaleType = ImageView.ScaleType.FIT_CENTER
                setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
            }
            card.addView(iv, FrameLayout.LayoutParams(wPx, hPx))

            // Subtle close chip on mini corner
            val closeChip = TextView(context).apply {
                text = "✕"
                setTextColor(Color.WHITE)
                textSize = 10f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#D90B111E"))
                }
                setOnClickListener { dismiss() }
            }
            card.addView(
                closeChip,
                FrameLayout.LayoutParams(dp(22f), dp(22f), Gravity.TOP or Gravity.END).apply {
                    setMargins(dp(4f), dp(4f), dp(4f), dp(4f))
                }
            )
            if (items.size > 1) {
                val badge = TextView(context).apply {
                    text = "${currentIndex + 1}/${items.size}"
                    setTextColor(Color.WHITE)
                    textSize = 9f
                    setPadding(dp(6f), dp(2f), dp(6f), dp(2f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(50f).toFloat()
                        setColor(Color.parseColor("#DD0B111E"))
                    }
                }
                card.addView(
                    badge,
                    FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.START).apply {
                        setMargins(dp(6f), dp(6f), dp(6f), dp(6f))
                    }
                )
            }

            val lp = WindowManager.LayoutParams(
                wPx, hPx, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = corner.gravity
                x = dp(12f)
                y = dp(44f)
            }

            card.alpha = 0f
            card.scaleX = 0.72f
            card.scaleY = 0.72f
            runCatching { windowManager.addView(card, lp) }
            card.animate()
                .alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(animDur(320L))
                .setInterpolator(smoothEase)
                .start()
            rootView = card
        } else {
            // ===== EXPANDED MAIN VIEW (tap outside -> mini again!) =====
            val backdrop = FrameLayout(context).apply {
                setBackgroundColor(if (transparentBg) Color.argb(60, 0, 0, 0) else Color.argb(185, 2, 5, 12))
                setOnClickListener {
                    // Tapping outside the image shrinks smoothly back to mini corner window!
                    expanded = false
                    menuVisible = false
                    rebuildWindow()
                }
            }

            val maxCardW = (dm.widthPixels * 0.90f * customScale).roundToInt().coerceIn(dp(180f), (dm.widthPixels * 0.96f).roundToInt())
            val maxImgH = (dm.heightPixels * 0.62f * customScale).roundToInt().coerceIn(dp(140f), (dm.heightPixels * 0.70f).roundToInt())
            val naturalImgW = maxCardW - dp(20f)
            var imgW = naturalImgW
            var imgH = (imgW / bmpRatio).roundToInt()
            if (imgH > maxImgH) {
                imgH = maxImgH
                imgW = (imgH * bmpRatio).roundToInt().coerceAtLeast(dp(120f))
            }

            val card = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                background = GradientDrawable().apply {
                    shape = GradientDrawable.RECTANGLE
                    cornerRadius = dp(24f).toFloat()
                    setColor(if (transparentBg) Color.argb(95, 8, 13, 24) else Color.parseColor("#FF0B111E"))
                    setStroke(dp(1.5f), Color.argb(200, Color.red(accent), Color.green(accent), Color.blue(accent)))
                }
                setPadding(dp(10f), dp(10f), dp(10f), dp(12f))
                elevation = dp(18f).toFloat()
                // Consume clicks so tapping card doesn't minimize!
                setOnClickListener { }
            }

            // Top bar: Title | Pin indicator | ⋮ More | ✕ Close
            val topBar = LinearLayout(context).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                setPadding(dp(4f), 0, dp(2f), dp(8f))
            }
            val titleCol = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                layoutParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
            }
            titleCol.addView(TextView(context).apply {
                text = (if (pinned) "📌 " else "") + img.title
                setTextColor(Color.WHITE)
                textSize = 14.5f
                paint.isFakeBoldText = true
                maxLines = 1
            })
            if (img.subtitle.isNotBlank() || items.size > 1) {
                titleCol.addView(TextView(context).apply {
                    text = buildString {
                        if (items.size > 1) append("${currentIndex + 1}/${items.size} • ")
                        append(img.subtitle.ifBlank { "Image" })
                    }
                    setTextColor(accent)
                    textSize = 11f
                    maxLines = 1
                })
            }
            topBar.addView(titleCol)

            fun iconChip(glyph: String, onTap: () -> Unit): TextView = TextView(context).apply {
                text = glyph
                setTextColor(Color.WHITE)
                textSize = 15f
                gravity = Gravity.CENTER
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#2AFFFFFF"))
                }
                layoutParams = LinearLayout.LayoutParams(dp(34f), dp(34f)).apply { leftMargin = dp(6f) }
                setOnClickListener { onTap() }
            }
            val menuContainer = LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                visibility = if (menuVisible) View.VISIBLE else View.GONE
                background = GradientDrawable().apply {
                    cornerRadius = dp(16f).toFloat()
                    setColor(Color.parseColor("#F5111827"))
                    setStroke(dp(1f), Color.parseColor("#44FFFFFF"))
                }
                setPadding(dp(12f), dp(8f), dp(12f), dp(10f))
            }

            topBar.addView(iconChip("⋮") {
                menuVisible = !menuVisible
                menuContainer.visibility = if (menuVisible) View.VISIBLE else View.GONE
            })
            topBar.addView(iconChip("✕") { dismiss() })
            card.addView(topBar)

            // Actual Image — natural aspect ratio preserved, ZERO forced square!
            val iv = ImageView(context).apply {
                setImageBitmap(img.bitmap)
                scaleType = ImageView.ScaleType.FIT_CENTER
                layoutParams = LinearLayout.LayoutParams(imgW.coerceAtLeast(dp(160f)), imgH).apply {
                    gravity = Gravity.CENTER_HORIZONTAL
                }
                setOnClickListener {
                    expanded = false
                    menuVisible = false
                    rebuildWindow()
                }
            }
            card.addView(iv)

            // Series Carousel Prev / Next buttons (e.g. Samsung S1..S26 Ultra!)
            if (items.size > 1) {
                val nav = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER
                    setPadding(0, dp(8f), 0, 0)
                }
                fun navBtn(lbl: String, onTap: () -> Unit) = TextView(context).apply {
                    text = lbl
                    setTextColor(Color.WHITE)
                    textSize = 12f
                    paint.isFakeBoldText = true
                    setPadding(dp(14f), dp(6f), dp(14f), dp(6f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(50f).toFloat()
                        setColor(Color.parseColor("#2EFFFFFF"))
                    }
                    layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                        setMargins(dp(6f), 0, dp(6f), 0)
                    }
                    setOnClickListener { onTap() }
                }
                nav.addView(navBtn("‹ Prev") {
                    currentIndex = if (currentIndex > 0) currentIndex - 1 else items.lastIndex
                    rebuildWindow()
                })
                nav.addView(TextView(context).apply {
                    text = "${currentIndex + 1} / ${items.size}"
                    setTextColor(Color.parseColor("#CBD5E1"))
                    textSize = 11.5f
                })
                nav.addView(navBtn("Next ›") {
                    currentIndex = (currentIndex + 1) % items.size
                    rebuildWindow()
                })
                card.addView(nav)
            }

            // Expandable ⋮ More Options Panel
            fun menuAction(label: String, onTap: () -> Unit) = TextView(context).apply {
                text = label
                setTextColor(Color.WHITE)
                textSize = 12.5f
                setPadding(dp(4f), dp(9f), dp(4f), dp(9f))
                setOnClickListener { onTap() }
            }
            menuContainer.addView(menuAction("💾  Save image to Gallery") { saveToGallery(img) })
            if (img.sourceUrl.isNotBlank()) {
                menuContainer.addView(menuAction("🌐  Go to source") {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(img.sourceUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                    }
                    expanded = false
                    rebuildWindow()
                })
            }
            menuContainer.addView(menuAction(if (pinned) "📍  Unpin image" else "📌  Pin image (keep visible)") {
                pinned = !pinned
                menuVisible = false
                Toast.makeText(context, if (pinned) "Image pinned" else "Image unpinned", Toast.LENGTH_SHORT).show()
                rebuildWindow()
            })
            menuContainer.addView(menuAction(if (transparentBg) "⬛  Solid opaque background" else "🫧  Transparent background") {
                transparentBg = !transparentBg
                ImageOverlayPrefs.setTransparentBg(context, transparentBg)
                rebuildWindow()
            })
            menuContainer.addView(TextView(context).apply {
                text = "Resize: ${(customScale * 100).roundToInt()}%"
                setTextColor(Color.parseColor("#94A3B8"))
                textSize = 11f
                setPadding(dp(4f), dp(6f), dp(4f), dp(2f))
            })
            val seek = SeekBar(context).apply {
                max = 60 // 0.55 .. 1.15
                progress = ((customScale - 0.55f) * 100f).roundToInt().coerceIn(0, 60)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(seekBar: SeekBar?, p: Int, fromUser: Boolean) {
                        if (fromUser) customScale = 0.55f + (p / 100f)
                    }
                    override fun onStartTrackingTouch(seekBar: SeekBar?) {}
                    override fun onStopTrackingTouch(seekBar: SeekBar?) { rebuildWindow() }
                })
            }
            menuContainer.addView(seek)
            card.addView(menuContainer, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(8f)
            })

            backdrop.addView(
                card,
                FrameLayout.LayoutParams(FrameLayout.LayoutParams.WRAP_CONTENT, FrameLayout.LayoutParams.WRAP_CONTENT, Gravity.CENTER)
            )

            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT
            )

            card.alpha = 0f
            card.scaleX = 0.62f
            card.scaleY = 0.62f
            card.pivotX = if (corner == MiniCorner.TOP_LEFT || corner == MiniCorner.BOTTOM_LEFT) 0f else (imgW.toFloat())
            card.pivotY = if (corner == MiniCorner.TOP_LEFT || corner == MiniCorner.TOP_RIGHT) 0f else (imgH.toFloat())

            runCatching { windowManager.addView(backdrop, lp) }
            card.animate()
                .alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(animDur(340L))
                .setInterpolator(smoothEase)
                .start()
            rootView = backdrop
        }
    }

    private fun saveToGallery(img: FoundImage) {
        try {
            val fname = "GalaxyAgent_${img.title.replace(Regex("""[^a-zA-Z0-9]+"""), "_").take(36)}_${System.currentTimeMillis()}.png"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, fname)
                put(MediaStore.Images.Media.MIME_TYPE, "image/png")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Galaxy Agent")
                }
            }
            val uri = context.contentResolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            if (uri != null) {
                context.contentResolver.openOutputStream(uri)?.use { out ->
                    img.bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
                }
                Toast.makeText(context, "Saved to Pictures/Galaxy Agent", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_SHORT).show()
        }
    }
}

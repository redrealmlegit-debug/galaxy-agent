package com.realm.galaxyagent

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PathMeasure
import android.graphics.RectF
import android.os.SystemClock
import android.util.TypedValue
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class AnnotationKind { BOX, ARROW, CIRCLE, LINE, TRIANGLE, STAR, HEART, TEXT, SKETCH, IMAGE }

data class ScreenAnnotation(
    val kind: AnnotationKind,
    val x1: Float,
    val y1: Float,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val label: String = "",
    val colorHex: Int = Color.parseColor("#00E5FF"),
    val normalized: Boolean = false,
    val paths: List<List<Pair<Float, Float>>> = emptyList(),
    val bitmap: Bitmap? = null,
    val subLabel: String = ""
)

/**
 * Full-screen non-touchable overlay canvas with fast stroke-by-stroke draw animations
 * for glowing boxes, arrows, circles, geometric shapes, math/text cards, and multi-stroke
 * vector sketches (built-in cat/dog/house/sun/car/flower/smiley/rocket/fish/tree or AI paths).
 */
class ScreenAnnotationView(context: Context) : View(context) {

    private var annotations: List<ScreenAnnotation> = emptyList()
    private var animStartMs: Long = 0L

    private val glowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
    }
    private val labelBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#E0070C18")
    }
    private val labelBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.4f)
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(13f)
        isFakeBoldText = true
    }
    private val heroTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(34f)
        isFakeBoldText = true
        textAlign = Paint.Align.CENTER
    }
    private val heroSubPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.parseColor("#B0C4DE")
        textSize = sp(12f)
        textAlign = Paint.Align.CENTER
    }

    private val rect = RectF()
    private val path = Path()
    private val partialPath = Path()
    private val pathMeasure = PathMeasure()

    fun setAnnotations(items: List<ScreenAnnotation>) {
        annotations = items
        animStartMs = SystemClock.uptimeMillis()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (annotations.isEmpty()) return

        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val elapsed = (SystemClock.uptimeMillis() - animStartMs).coerceAtLeast(0L)
        // Fast crisp draw-on reveal (~480ms for boxes/shapes, ~950ms for multi-stroke sketches).
        val shapeProgress = easeOutCubic((elapsed / 420f).coerceIn(0f, 1f))
        val sketchProgress = easeOutCubic((elapsed / 980f).coerceIn(0f, 1f))
        val t = (System.currentTimeMillis() % 1800L) / 1800f
        val pulse = 0.65f + 0.35f * sin(t * 2f * Math.PI).toFloat()

        val winLoc = IntArray(2)
        getLocationOnScreen(winLoc)
        val offX = winLoc[0].toFloat()
        val offY = winLoc[1].toFloat()

        for (item in annotations) {
            val sx = if (item.normalized) w / 1000f else 1f
            val sy = if (item.normalized) h / 1000f else 1f
            val dx = if (item.normalized) 0f else offX
            val dy = if (item.normalized) 0f else offY
            val x1 = (item.x1 * sx - dx).coerceIn(0f, w)
            val y1 = (item.y1 * sy - dy).coerceIn(0f, h)
            val x2 = (item.x2 * sx - dx).coerceIn(0f, w)
            val y2 = (item.y2 * sy - dy).coerceIn(0f, h)

            val baseColor = item.colorHex
            val glowAlpha = (115 * pulse).toInt().coerceIn(45, 145)
            glowPaint.color = Color.argb(glowAlpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            glowPaint.strokeWidth = dp(8.5f)
            strokePaint.color = baseColor
            strokePaint.strokeWidth = dp(3.1f)

            when (item.kind) {
                AnnotationKind.BOX -> {
                    val left = minOf(x1, x2)
                    val top = minOf(y1, y2)
                    val right = maxOf(x1, x2).coerceAtLeast(left + dp(36f))
                    val bottom = maxOf(y1, y2).coerceAtLeast(top + dp(36f))
                    rect.set(left, top, right, bottom)
                    val radius = dp(16f)
                    path.reset()
                    path.addRoundRect(rect, radius, radius, Path.Direction.CW)
                    if (shapeProgress > 0.6f) {
                        val fillA = (40 * ((shapeProgress - 0.6f) / 0.4f)).toInt().coerceIn(0, 40)
                        fillPaint.color = Color.argb(fillA, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                        canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    }
                    drawAnimatedPath(canvas, path, shapeProgress)
                    if (item.label.isNotBlank() && shapeProgress > 0.45f) {
                        drawLabelPill(canvas, item.label, left, (top - dp(10f)), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.CIRCLE -> {
                    val r = maxOf(dp(34f), if (x2 > 0f) x2 * sx else dp(60f)) * (0.95f + 0.05f * pulse)
                    path.reset()
                    path.addCircle(x1, y1, r, Path.Direction.CW)
                    if (shapeProgress > 0.6f) {
                        fillPaint.color = Color.argb((34 * ((shapeProgress - 0.6f) / 0.4f)).toInt(), Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                        canvas.drawCircle(x1, y1, r, fillPaint)
                    }
                    drawAnimatedPath(canvas, path, shapeProgress)
                    if (item.label.isNotBlank() && shapeProgress > 0.5f) {
                        drawLabelPill(canvas, item.label, x1 - dp(60f), y1 - r - dp(10f), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.ARROW -> {
                    val ex = x1 + (x2 - x1) * shapeProgress
                    val ey = y1 + (y2 - y1) * shapeProgress
                    canvas.drawLine(x1, y1, ex, ey, glowPaint)
                    canvas.drawLine(x1, y1, ex, ey, strokePaint)
                    if (shapeProgress > 0.72f) drawArrowHead(canvas, x1, y1, ex, ey, baseColor)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, x1 - dp(40f), y1 - dp(12f), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.LINE -> {
                    val ex = x1 + (x2 - x1) * shapeProgress
                    val ey = y1 + (y2 - y1) * shapeProgress
                    canvas.drawLine(x1, y1, ex, ey, glowPaint)
                    canvas.drawLine(x1, y1, ex, ey, strokePaint)
                }
                AnnotationKind.TRIANGLE -> {
                    val r = maxOf(dp(56f), if (x2 > 0f) x2 * sx else dp(90f))
                    path.reset()
                    path.moveTo(x1, y1 - r)
                    path.lineTo(x1 + r * 0.92f, y1 + r * 0.68f)
                    path.lineTo(x1 - r * 0.92f, y1 + r * 0.68f)
                    path.close()
                    drawStyledAnimatedPath(canvas, baseColor, shapeProgress)
                }
                AnnotationKind.STAR -> {
                    val outerR = maxOf(dp(54f), if (x2 > 0f) x2 * sx else dp(88f))
                    val innerR = outerR * 0.44f
                    path.reset()
                    for (i in 0 until 10) {
                        val angle = Math.toRadians((-90.0 + i * 36.0))
                        val r = if (i % 2 == 0) outerR else innerR
                        val px = x1 + (r * cos(angle)).toFloat()
                        val py = y1 + (r * sin(angle)).toFloat()
                        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
                    }
                    path.close()
                    drawStyledAnimatedPath(canvas, baseColor, shapeProgress)
                }
                AnnotationKind.HEART -> {
                    val s = maxOf(dp(48f), if (x2 > 0f) x2 * sx else dp(84f))
                    path.reset()
                    path.moveTo(x1, y1 + s * 0.65f)
                    path.cubicTo(x1 - s * 1.15f, y1 - s * 0.05f, x1 - s * 0.68f, y1 - s * 0.98f, x1, y1 - s * 0.36f)
                    path.cubicTo(x1 + s * 0.68f, y1 - s * 0.98f, x1 + s * 1.15f, y1 - s * 0.05f, x1, y1 + s * 0.65f)
                    path.close()
                    drawStyledAnimatedPath(canvas, baseColor, shapeProgress)
                }
                AnnotationKind.SKETCH -> {
                    drawAnimatedSketch(canvas, item, w, h, baseColor, sketchProgress)
                }
                AnnotationKind.IMAGE -> {
                    drawImageCard(canvas, item, w, h, baseColor, shapeProgress)
                }
                AnnotationKind.TEXT -> {
                    drawHeroTextCard(canvas, item.label.ifBlank { "Galaxy Agent" }, x1, y1, baseColor, w, h, shapeProgress)
                }
            }
        }

        postInvalidateOnAnimation()
    }

    private fun drawImageCard(
        canvas: Canvas,
        item: ScreenAnnotation,
        screenW: Float,
        screenH: Float,
        baseColor: Int,
        progress: Float
    ) {
        val bmp = item.bitmap ?: return
        val cardSize = min(screenW * 0.72f, screenH * 0.36f)
        val extraH = dp(64f)
        val cardW = cardSize + dp(28f)
        val cardH = cardSize + extraH
        val cx = screenW * 0.5f
        val cy = screenH * 0.45f

        // Snappy spring-like pop overshoot on reveal.
        val pop = if (progress < 0.72f) {
            0.78f + (progress / 0.72f) * 0.26f
        } else {
            1.04f - ((progress - 0.72f) / 0.28f) * 0.04f
        }

        canvas.save()
        canvas.scale(pop, pop, cx, cy)
        val left = cx - cardW * 0.5f
        val top = cy - cardH * 0.5f
        rect.set(left, top, left + cardW, top + cardH)

        labelBgPaint.color = Color.parseColor("#D9080D1A")
        canvas.drawRoundRect(rect, dp(28f), dp(28f), labelBgPaint)
        labelBgPaint.color = Color.parseColor("#E0070C18")

        // Type-colored inner radial aura glow behind artwork.
        fillPaint.color = Color.argb(62, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
        canvas.drawCircle(cx, top + dp(18f) + cardSize * 0.5f, cardSize * 0.42f, fillPaint)

        // Glowing animated border.
        path.reset()
        path.addRoundRect(rect, dp(28f), dp(28f), Path.Direction.CW)
        drawAnimatedPath(canvas, path, progress.coerceAtLeast(0.15f))

        // Draw crisp Pokémon artwork preserving aspect ratio.
        val imgRect = RectF(left + dp(14f), top + dp(14f), left + dp(14f) + cardSize, top + dp(14f) + cardSize)
        canvas.drawBitmap(bmp, null, imgRect, null)

        // Title & type subtitle inside the bottom of the card.
        heroTextPaint.textSize = sp(19f)
        heroSubPaint.textSize = sp(12f)
        heroSubPaint.color = baseColor
        val title = item.label.ifBlank { "Pokémon" }
        canvas.drawText(title, cx, imgRect.bottom + dp(20f), heroTextPaint)
        if (item.subLabel.isNotBlank()) {
            canvas.drawText(item.subLabel, cx, imgRect.bottom + dp(38f), heroSubPaint)
        }
        heroSubPaint.color = Color.parseColor("#B0C4DE")
        canvas.restore()
    }

    private fun drawAnimatedPath(canvas: Canvas, src: Path, progress: Float) {
        if (progress >= 0.999f) {
            canvas.drawPath(src, glowPaint)
            canvas.drawPath(src, strokePaint)
            return
        }
        pathMeasure.setPath(src, false)
        val len = pathMeasure.length
        partialPath.reset()
        pathMeasure.getSegment(0f, len * progress, partialPath, true)
        canvas.drawPath(partialPath, glowPaint)
        canvas.drawPath(partialPath, strokePaint)
    }

    private fun drawStyledAnimatedPath(canvas: Canvas, baseColor: Int, progress: Float) {
        if (progress > 0.72f) {
            fillPaint.color = Color.argb((44 * ((progress - 0.72f) / 0.28f)).toInt(), Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            canvas.drawPath(path, fillPaint)
        }
        drawAnimatedPath(canvas, path, progress)
    }

    private fun drawAnimatedSketch(
        canvas: Canvas,
        item: ScreenAnnotation,
        screenW: Float,
        screenH: Float,
        baseColor: Int,
        progress: Float
    ) {
        val strokes = item.paths
        if (strokes.isEmpty()) return
        val total = strokes.size.toFloat()
        val revealedStrokes = progress * total

        // UNIFORM aspect-ratio-preserving square viewport centered on screen
        // (fixes the 2.2x tall vertical distortion on 9:20 Galaxy screens!).
        val side = min(screenW * 0.84f, screenH * 0.44f)
        val offsetX = (screenW - side) * 0.5f
        val offsetY = (screenH - side) * 0.44f
        val mapX: (Float) -> Float = { px -> if (item.normalized) offsetX + (px / 1000f) * side else px }
        val mapY: (Float) -> Float = { py -> if (item.normalized) offsetY + (py / 1000f) * side else py }

        // Crisp translucent glass showcase backing pad.
        var minX = Float.MAX_VALUE
        var minY = Float.MAX_VALUE
        var maxX = Float.MIN_VALUE
        var maxY = Float.MIN_VALUE

        for (poly in strokes) {
            for ((px, py) in poly) {
                val x = mapX(px)
                val y = mapY(py)
                if (x < minX) minX = x
                if (y < minY) minY = y
                if (x > maxX) maxX = x
                if (y > maxY) maxY = y
            }
        }
        if (minX < maxX && minY < maxY) {
            rect.set(
                (minX - dp(24f)).coerceAtLeast(dp(12f)),
                (minY - dp(24f)).coerceAtLeast(dp(42f)),
                (maxX + dp(24f)).coerceAtMost(screenW - dp(12f)),
                (maxY + dp(26f)).coerceAtMost(screenH - dp(32f))
            )
            labelBgPaint.color = Color.parseColor("#C8060B16")
            canvas.drawRoundRect(rect, dp(26f), dp(26f), labelBgPaint)
            labelBorderPaint.color = Color.argb(135, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            canvas.drawRoundRect(rect, dp(26f), dp(26f), labelBorderPaint)
            labelBgPaint.color = Color.parseColor("#E0070C18")
        }

        strokePaint.strokeWidth = dp(4.2f)
        glowPaint.strokeWidth = dp(10.5f)
        for ((idx, poly) in strokes.withIndex()) {
            if (poly.size < 2) continue
            val segProgress = (revealedStrokes - idx).coerceIn(0f, 1f)
            if (segProgress <= 0f) break
            path.reset()
            path.moveTo(mapX(poly[0].first), mapY(poly[0].second))
            if (poly.size >= 4) {
                for (i in 1 until poly.size - 1) {
                    val cx = mapX(poly[i].first)
                    val cy = mapY(poly[i].second)
                    val nx = mapX(poly[i + 1].first)
                    val ny = mapY(poly[i + 1].second)
                    path.quadTo(cx, cy, (cx + nx) * 0.5f, (cy + ny) * 0.5f)
                }
                path.lineTo(mapX(poly.last().first), mapY(poly.last().second))
            } else {
                for (i in 1 until poly.size) {
                    path.lineTo(mapX(poly[i].first), mapY(poly[i].second))
                }
            }
            drawAnimatedPath(canvas, path, segProgress)
        }
        strokePaint.strokeWidth = dp(3.1f)
        glowPaint.strokeWidth = dp(8.5f)
        if (item.label.isNotBlank() && progress > 0.35f) {
            drawLabelPill(canvas, item.label, rect.left + dp(8f), rect.top - dp(8f), baseColor, screenW, screenH, anchorBottom = true)
        }
    }

    private fun drawHeroTextCard(
        canvas: Canvas,
        text: String,
        cx: Float,
        cy: Float,
        accentColor: Int,
        screenW: Float,
        screenH: Float,
        progress: Float
    ) {
        val display = if (text.length > 36) text.take(35) + "…" else text
        val maxTextW = screenW - dp(72f)
        heroTextPaint.textSize = sp(32f)
        val measured = heroTextPaint.measureText(display)
        if (measured > maxTextW && measured > 1f) {
            heroTextPaint.textSize = (sp(32f) * (maxTextW / measured)).coerceAtLeast(sp(18f))
        }
        val fm = heroTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val sub = "Galaxy Agent"
        val subH = dp(18f)
        val cardW = min(screenW - dp(32f), maxOf(dp(180f), heroTextPaint.measureText(display) + dp(48f)))
        val cardH = textH + subH + dp(34f)
        val left = (cx - cardW / 2f).coerceIn(dp(16f), (screenW - cardW - dp(16f)).coerceAtLeast(dp(16f)))
        val top = (cy - cardH / 2f).coerceIn(dp(64f), (screenH - cardH - dp(64f)).coerceAtLeast(dp(64f)))

        rect.set(left, top, left + cardW, top + cardH)
        val radius = dp(24f)
        canvas.drawRoundRect(rect, radius, radius, labelBgPaint)
        path.reset()
        path.addRoundRect(rect, radius, radius, Path.Direction.CW)
        drawAnimatedPath(canvas, path, progress)

        val alpha = (255 * progress).toInt().coerceIn(0, 255)
        heroTextPaint.alpha = alpha
        heroSubPaint.alpha = alpha
        val baseline = top + dp(18f) - fm.ascent
        canvas.drawText(display, left + cardW / 2f, baseline, heroTextPaint)
        canvas.drawText(sub, left + cardW / 2f, top + cardH - dp(14f), heroSubPaint)
        heroTextPaint.alpha = 255
        heroSubPaint.alpha = 255
    }

    private fun drawArrowHead(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int) {
        val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val headLen = dp(18f)
        val spread = Math.toRadians(28.0)
        val ax = (x2 - headLen * cos(angle - spread)).toFloat()
        val ay = (y2 - headLen * sin(angle - spread)).toFloat()
        val bx = (x2 - headLen * cos(angle + spread)).toFloat()
        val by = (y2 - headLen * sin(angle + spread)).toFloat()

        path.reset()
        path.moveTo(x2, y2)
        path.lineTo(ax, ay)
        path.lineTo(bx, by)
        path.close()

        fillPaint.color = color
        canvas.drawPath(path, fillPaint)
    }

    private fun drawLabelPill(
        canvas: Canvas,
        text: String,
        preferredX: Float,
        preferredY: Float,
        borderColor: Int,
        screenW: Float,
        screenH: Float,
        anchorBottom: Boolean
    ) {
        val clipped = if (text.length > 48) text.take(47) + "…" else text
        val padH = dp(12f)
        val padV = dp(7f)
        val textW = labelTextPaint.measureText(clipped)
        val fm = labelTextPaint.fontMetrics
        val textH = fm.descent - fm.ascent
        val pillW = textW + padH * 2f
        val pillH = textH + padV * 2f

        val left = preferredX.coerceIn(dp(10f), (screenW - pillW - dp(10f)).coerceAtLeast(dp(10f)))
        var top = if (anchorBottom) preferredY - pillH else preferredY
        if (top < dp(36f)) top = (preferredY + dp(24f)).coerceAtMost(screenH - pillH - dp(24f))
        top = top.coerceIn(dp(36f), (screenH - pillH - dp(24f)).coerceAtLeast(dp(36f)))

        rect.set(left, top, left + pillW, top + pillH)
        val radius = pillH * 0.5f
        labelBorderPaint.color = borderColor
        canvas.drawRoundRect(rect, radius, radius, labelBgPaint)
        canvas.drawRoundRect(rect, radius, radius, labelBorderPaint)
        canvas.drawText(clipped, left + padH, top + padV - fm.ascent, labelTextPaint)
    }

    private fun easeOutCubic(x: Float): Float {
        val inv = 1f - x
        return 1f - inv * inv * inv
    }

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun sp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
}

/** Crisp built-in vector sketches (normalized 0..1000 coordinates) for instant drawing! */
object SketchPresets {
    fun byName(raw: String): List<List<Pair<Float, Float>>>? {
        val k = raw.lowercase()
        return when {
            k.contains("horse") || k.contains("pony") || k.contains("stallion") || k.contains("mare") || k.contains("unicorn") -> horse()
            k.contains("dog") || k.contains("puppy") -> dog()
            k.contains("cat") || k.contains("kitty") || k.contains("kitten") -> cat()
            k.contains("car") || k.contains("vehicle") || k.contains("sedan") -> car()
            k.contains("bird") || k.contains("pigeon") || k.contains("sparrow") || k.contains("crow") -> bird()
            k.contains("rocket") || k.contains("spaceship") -> rocket()
            k.contains("tree") -> tree()
            k.contains("butterfly") -> butterfly()
            k.contains("pokeball") || k.contains("poke ball") -> pokeball()
            k.contains("pikachu") -> pikachu()
            k.contains("square") || k.contains("box") || k.contains("cube") -> square()
            k.contains("rectangle") || k.contains("rect") -> rectangle()
            k.contains("diamond") || k.contains("rhombus") -> diamond()
            k.contains("house") || k.contains("home") -> house()
            k.contains("smiley") || k.contains("smile") || k.contains("happy face") || k.contains("emoji") -> smiley()
            k.contains("sun") -> sun()
            k.contains("fish") -> fish()
            k.contains("flower") -> flower()
            else -> null
        }
    }

    private fun arcCircle(cx: Float, cy: Float, rx: Float, ry: Float, steps: Int = 24): List<Pair<Float, Float>> {
        val pts = mutableListOf<Pair<Float, Float>>()
        for (i in 0..steps) {
            val a = (2.0 * Math.PI * i) / steps
            pts.add((cx + rx * cos(a).toFloat()) to (cy + ry * sin(a).toFloat()))
        }
        return pts
    }

    private fun cat(): List<List<Pair<Float, Float>>> = listOf(
        // Head outline
        arcCircle(500f, 470f, 220f, 190f, 28),
        // Left ear
        listOf(330f to 360f, 290f to 200f, 430f to 300f),
        // Right ear
        listOf(670f to 360f, 710f to 200f, 570f to 300f),
        // Left eye
        arcCircle(420f, 440f, 24f, 28f, 16),
        // Right eye
        arcCircle(580f, 440f, 24f, 28f, 16),
        // Nose triangle
        listOf(480f to 500f, 520f to 500f, 500f to 526f, 480f to 500f),
        // Smile left & right
        listOf(500f to 526f, 480f to 555f, 448f to 552f),
        listOf(500f to 526f, 520f to 555f, 552f to 552f),
        // Whiskers left
        listOf(380f to 500f, 210f to 475f),
        listOf(380f to 522f, 200f to 522f),
        listOf(380f to 544f, 215f to 568f),
        // Whiskers right
        listOf(620f to 500f, 790f to 475f),
        listOf(620f to 522f, 800f to 522f),
        listOf(620f to 544f, 785f to 568f)
    )

    private fun house(): List<List<Pair<Float, Float>>> = listOf(
        // Roof
        listOf(240f to 440f, 500f to 250f, 760f to 440f, 240f to 440f),
        // Walls
        listOf(290f to 440f, 290f to 700f, 710f to 700f, 710f to 440f),
        // Door
        listOf(450f to 700f, 450f to 560f, 550f to 560f, 550f to 700f),
        // Windows
        listOf(330f to 490f, 410f to 490f, 410f to 555f, 330f to 555f, 330f to 490f),
        listOf(590f to 490f, 670f to 490f, 670f to 555f, 590f to 555f, 590f to 490f)
    )

    private fun smiley(): List<List<Pair<Float, Float>>> {
        val smile = (25..155 step 10).map { deg ->
            val rad = Math.toRadians(deg.toDouble())
            (500f + 135f * cos(rad).toFloat()) to (485f + 100f * sin(rad).toFloat())
        }
        return listOf(
            arcCircle(500f, 470f, 230f, 210f, 32),
            arcCircle(420f, 415f, 24f, 26f, 16),
            arcCircle(580f, 415f, 24f, 26f, 16),
            smile
        )
    }

    private fun sun(): List<List<Pair<Float, Float>>> {
        val rays = (0 until 8).map { i ->
            val a = Math.toRadians(i * 45.0)
            listOf(
                (500f + 150f * cos(a).toFloat()) to (470f + 140f * sin(a).toFloat()),
                (500f + 250f * cos(a).toFloat()) to (470f + 230f * sin(a).toFloat())
            )
        }
        return listOf(arcCircle(500f, 470f, 120f, 110f, 28)) + rays
    }

    private fun fish(): List<List<Pair<Float, Float>>> = listOf(
        arcCircle(470f, 470f, 210f, 125f, 28),
        listOf(670f to 470f, 800f to 360f, 800f to 580f, 670f to 470f),
        arcCircle(355f, 445f, 18f, 18f, 14),
        listOf(420f to 360f, 490f to 300f, 540f to 365f)
    )

    private fun flower(): List<List<Pair<Float, Float>>> {
        val petals = (0 until 6).map { i ->
            val a = Math.toRadians(i * 60.0)
            arcCircle(500f + 110f * cos(a).toFloat(), 410f + 100f * sin(a).toFloat(), 66f, 60f, 18)
        }
        return petals + listOf(
            arcCircle(500f, 410f, 52f, 48f, 20),
            listOf(500f to 540f, 500f to 730f)
        )
    }

    /** Recognizable side-profile horse silhouette with arched neck, mane, jointed legs, hooves, and flowing tail. */
    private fun horse(): List<List<Pair<Float, Float>>> = listOf(
        // Forehead, bridge of nose, muzzle, and lower jaw
        listOf(306f to 268f, 272f to 292f, 238f to 342f, 206f to 392f, 208f to 424f, 234f to 434f, 274f to 416f, 300f to 382f, 314f to 346f),
        // Front pointed ear
        listOf(306f to 268f, 298f to 206f, 326f to 248f),
        // Back pointed ear
        listOf(326f to 248f, 336f to 204f, 356f to 256f),
        // Eye & nostril
        arcCircle(279f, 316f, 9f, 9f, 12),
        arcCircle(224f, 400f, 6f, 5f, 10),
        // Arched neck crest -> withers -> back -> rounded croup/rump
        listOf(356f to 256f, 406f to 292f, 452f to 356f, 484f to 410f, 566f to 420f, 662f to 404f, 728f to 430f, 756f to 480f),
        // Flowing mane strands along the crest
        listOf(354f to 262f, 384f to 252f, 412f to 274f, 444f to 288f),
        listOf(378f to 284f, 414f to 284f, 442f to 312f, 466f to 326f),
        listOf(408f to 316f, 440f to 324f, 468f to 352f, 488f to 372f),
        // Throat -> muscular chest -> belly -> flank
        listOf(314f to 346f, 326f to 408f, 336f to 476f, 366f to 534f, 440f to 560f, 558f to 562f, 656f to 544f, 694f to 514f),
        // Front near leg + hoof (forward stride)
        listOf(386f to 534f, 370f to 618f, 354f to 708f, 342f to 742f),
        listOf(326f to 742f, 360f to 742f),
        // Front far leg + hoof
        listOf(426f to 550f, 422f to 628f, 428f to 708f, 420f to 742f),
        listOf(404f to 742f, 438f to 742f),
        // Hind near leg with hock + hoof
        listOf(666f to 530f, 686f to 592f, 706f to 648f, 684f to 712f, 672f to 742f),
        listOf(656f to 742f, 690f to 742f),
        // Hind far leg with hock + hoof
        listOf(722f to 506f, 746f to 584f, 760f to 644f, 748f to 710f, 738f to 742f),
        listOf(722f to 742f, 756f to 742f),
        // Sweeping layered tail
        listOf(748f to 462f, 796f to 488f, 826f to 558f, 820f to 640f),
        listOf(754f to 476f, 788f to 522f, 798f to 590f, 790f to 652f),
        listOf(746f to 486f, 770f to 540f, 772f to 606f)
    )

    private fun dog(): List<List<Pair<Float, Float>>> = listOf(
        // Head + snout
        listOf(300f to 360f, 240f to 382f, 218f to 416f, 244f to 442f, 308f to 442f, 344f to 404f, 326f to 360f),
        // Floppy ear
        listOf(314f to 362f, 356f to 372f, 366f to 448f, 336f to 456f, 324f to 410f),
        // Eye & nose
        arcCircle(292f, 388f, 8f, 8f, 12),
        arcCircle(228f, 404f, 8f, 7f, 10),
        // Body back & chest
        listOf(344f to 404f, 412f to 424f, 560f to 420f, 672f to 428f, 704f to 468f),
        listOf(336f to 456f, 370f to 524f, 466f to 544f, 608f to 538f, 682f to 512f),
        // Legs
        listOf(388f to 522f, 384f to 662f, 360f to 662f),
        listOf(428f to 532f, 434f to 662f, 412f to 662f),
        listOf(626f to 526f, 636f to 662f, 614f to 662f),
        listOf(672f to 506f, 692f to 662f, 670f to 662f),
        // Wagging tail
        listOf(698f to 452f, 756f to 388f, 784f to 326f)
    )

    private fun car(): List<List<Pair<Float, Float>>> = listOf(
        // Sleek body silhouette
        listOf(180f to 560f, 198f to 492f, 310f to 472f, 396f to 382f, 604f to 380f, 696f to 470f, 816f to 494f, 826f to 560f),
        // Base line between wheels
        listOf(180f to 560f, 260f to 560f),
        listOf(380f to 560f, 620f to 560f),
        listOf(740f to 560f, 826f to 560f),
        // Windows
        listOf(342f to 468f, 412f to 398f, 504f to 398f, 504f to 468f, 342f to 468f),
        listOf(524f to 398f, 594f to 398f, 668f to 468f, 524f to 468f, 524f to 398f),
        // Wheels & rims
        arcCircle(320f, 560f, 60f, 60f, 24),
        arcCircle(320f, 560f, 28f, 28f, 16),
        arcCircle(680f, 560f, 60f, 60f, 24),
        arcCircle(680f, 560f, 28f, 28f, 16)
    )

    private fun bird(): List<List<Pair<Float, Float>>> = listOf(
        // Body
        arcCircle(500f, 470f, 155f, 108f, 28),
        // Head & beak
        arcCircle(358f, 392f, 76f, 72f, 22),
        listOf(286f to 382f, 214f to 396f, 288f to 416f),
        arcCircle(342f, 376f, 10f, 10f, 12),
        // Wing
        listOf(428f to 450f, 514f to 404f, 606f to 468f, 508f to 522f, 428f to 450f),
        // Tail feathers
        listOf(646f to 450f, 774f to 382f, 748f to 472f, 782f to 526f, 648f to 488f),
        // Legs
        listOf(478f to 574f, 468f to 666f, 434f to 676f),
        listOf(528f to 574f, 524f to 666f, 492f to 676f)
    )

    private fun rocket(): List<List<Pair<Float, Float>>> = listOf(
        // Fuselage & nose
        listOf(500f to 200f, 412f to 342f, 412f to 606f, 588f to 606f, 588f to 342f, 500f to 200f),
        // Nose band
        listOf(422f to 326f, 578f to 326f),
        // Porthole window
        arcCircle(500f, 426f, 46f, 46f, 22),
        arcCircle(500f, 426f, 28f, 28f, 18),
        // Left & right fins
        listOf(412f to 492f, 316f to 604f, 412f to 596f),
        listOf(588f to 492f, 684f to 604f, 588f to 596f),
        // Exhaust flame
        listOf(446f to 612f, 468f to 702f, 500f to 758f, 534f to 700f, 554f to 612f)
    )

    private fun tree(): List<List<Pair<Float, Float>>> = listOf(
        // Trunk
        listOf(458f to 748f, 472f to 510f),
        listOf(542f to 748f, 528f to 510f),
        listOf(432f to 748f, 568f to 748f),
        // Cloud-like rounded canopy
        arcCircle(500f, 356f, 134f, 118f, 26),
        arcCircle(376f, 434f, 102f, 88f, 22),
        arcCircle(624f, 434f, 102f, 88f, 22)
    )

    private fun butterfly(): List<List<Pair<Float, Float>>> = listOf(
        // Body
        arcCircle(500f, 490f, 22f, 148f, 20),
        // Antennae
        listOf(490f to 348f, 438f to 260f),
        listOf(510f to 348f, 562f to 260f),
        // Upper wings
        listOf(480f to 432f, 344f to 300f, 226f to 378f, 286f to 506f, 478f to 492f),
        listOf(520f to 432f, 656f to 300f, 774f to 378f, 714f to 506f, 522f to 492f),
        // Lower wings
        listOf(478f to 508f, 304f to 534f, 294f to 656f, 418f to 678f, 480f to 580f),
        listOf(522f to 508f, 696f to 534f, 706f to 656f, 582f to 678f, 520f to 580f)
    )

    private fun pokeball(): List<List<Pair<Float, Float>>> = listOf(
        arcCircle(500f, 500f, 260f, 260f, 36),
        listOf(240f to 500f, 415f to 500f),
        listOf(585f to 500f, 760f to 500f),
        arcCircle(500f, 500f, 85f, 85f, 24),
        arcCircle(500f, 500f, 42f, 42f, 18)
    )

    private fun pikachu(): List<List<Pair<Float, Float>>> = listOf(
        // Face outline
        arcCircle(500f, 520f, 210f, 190f, 30),
        // Left & right long ears
        listOf(342f to 402f, 250f to 166f, 418f to 342f),
        listOf(658f to 402f, 750f to 166f, 582f to 342f),
        // Ear tip bands
        listOf(272f to 224f, 326f to 248f),
        listOf(728f to 224f, 674f to 248f),
        // Eyes
        arcCircle(418f, 488f, 24f, 24f, 16),
        arcCircle(582f, 488f, 24f, 24f, 16),
        // Red cheeks
        arcCircle(342f, 578f, 36f, 30f, 16),
        arcCircle(658f, 578f, 36f, 30f, 16),
        // Nose & smile
        listOf(486f to 532f, 514f to 532f, 500f to 548f, 486f to 532f),
        listOf(446f to 580f, 474f to 602f, 500f to 582f, 526f to 602f, 554f to 580f)
    )

    private fun square(): List<List<Pair<Float, Float>>> = listOf(
        listOf(260f to 260f, 740f to 260f, 740f to 740f, 260f to 740f, 260f to 260f)
    )

    private fun rectangle(): List<List<Pair<Float, Float>>> = listOf(
        listOf(180f to 310f, 820f to 310f, 820f to 690f, 180f to 690f, 180f to 310f)
    )

    private fun diamond(): List<List<Pair<Float, Float>>> = listOf(
        listOf(500f to 200f, 790f to 500f, 500f to 800f, 210f to 500f, 500f to 200f)
    )
}

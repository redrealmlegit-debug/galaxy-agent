package com.realm.galaxyagent

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.TypedValue
import android.view.View
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

enum class AnnotationKind { BOX, ARROW, CIRCLE, LINE, TRIANGLE, STAR, HEART, TEXT }

data class ScreenAnnotation(
    val kind: AnnotationKind,
    val x1: Float,
    val y1: Float,
    val x2: Float = 0f,
    val y2: Float = 0f,
    val label: String = "",
    val colorHex: Int = Color.parseColor("#00E5FF"),
    val normalized: Boolean = false
)

/**
 * Full-screen non-touchable overlay canvas that draws glowing boxes, arrows,
 * spotlight rings, geometric shapes (line, triangle, star, heart), and bold
 * floating text/math cards over any running Android app.
 */
class ScreenAnnotationView(context: Context) : View(context) {

    private var annotations: List<ScreenAnnotation> = emptyList()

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

    fun setAnnotations(items: List<ScreenAnnotation>) {
        annotations = items
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        super.onDraw(canvas)
        if (annotations.isEmpty()) return

        val w = width.toFloat().coerceAtLeast(1f)
        val h = height.toFloat().coerceAtLeast(1f)
        val t = (System.currentTimeMillis() % 1800L) / 1800f
        val pulse = 0.65f + 0.35f * sin(t * 2f * Math.PI).toFloat()

        for (item in annotations) {
            val sx = if (item.normalized) w / 1000f else 1f
            val sy = if (item.normalized) h / 1000f else 1f
            val x1 = (item.x1 * sx).coerceIn(0f, w)
            val y1 = (item.y1 * sy).coerceIn(0f, h)
            val x2 = (item.x2 * sx).coerceIn(0f, w)
            val y2 = (item.y2 * sy).coerceIn(0f, h)

            val baseColor = item.colorHex
            val glowAlpha = (115 * pulse).toInt().coerceIn(45, 145)
            glowPaint.color = Color.argb(glowAlpha, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            glowPaint.strokeWidth = dp(8.5f)
            strokePaint.color = baseColor
            strokePaint.strokeWidth = dp(3.0f)

            when (item.kind) {
                AnnotationKind.BOX -> {
                    val left = minOf(x1, x2)
                    val top = minOf(y1, y2)
                    val right = maxOf(x1, x2).coerceAtLeast(left + dp(36f))
                    val bottom = maxOf(y1, y2).coerceAtLeast(top + dp(36f))
                    rect.set(left, top, right, bottom)
                    val radius = dp(16f)
                    fillPaint.color = Color.argb(38, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    canvas.drawRoundRect(rect, radius, radius, glowPaint)
                    canvas.drawRoundRect(rect, radius, radius, strokePaint)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, left, (top - dp(10f)), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.CIRCLE -> {
                    val r = maxOf(dp(34f), if (x2 > 0f) x2 * sx else dp(60f)) * (0.95f + 0.06f * pulse)
                    fillPaint.color = Color.argb(34, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                    canvas.drawCircle(x1, y1, r, fillPaint)
                    canvas.drawCircle(x1, y1, r, glowPaint)
                    canvas.drawCircle(x1, y1, r, strokePaint)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, x1 - dp(60f), y1 - r - dp(10f), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.ARROW -> {
                    canvas.drawLine(x1, y1, x2, y2, glowPaint)
                    canvas.drawLine(x1, y1, x2, y2, strokePaint)
                    drawArrowHead(canvas, x1, y1, x2, y2, baseColor)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, x1 - dp(40f), y1 - dp(12f), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.LINE -> {
                    canvas.drawLine(x1, y1, x2, y2, glowPaint)
                    canvas.drawLine(x1, y1, x2, y2, strokePaint)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, (x1 + x2) / 2f - dp(40f), minOf(y1, y2) - dp(12f), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.TRIANGLE -> {
                    val r = maxOf(dp(56f), if (x2 > 0f) x2 * sx else dp(90f))
                    path.reset()
                    path.moveTo(x1, y1 - r)
                    path.lineTo(x1 + r * 0.92f, y1 + r * 0.68f)
                    path.lineTo(x1 - r * 0.92f, y1 + r * 0.68f)
                    path.close()
                    drawStyledPath(canvas, baseColor)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, x1 - dp(50f), y1 - r - dp(12f), baseColor, w, h, anchorBottom = true)
                    }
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
                    drawStyledPath(canvas, baseColor)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, x1 - dp(50f), y1 - outerR - dp(12f), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.HEART -> {
                    val s = maxOf(dp(48f), if (x2 > 0f) x2 * sx else dp(84f))
                    path.reset()
                    path.moveTo(x1, y1 + s * 0.65f)
                    path.cubicTo(x1 - s * 1.15f, y1 - s * 0.05f, x1 - s * 0.68f, y1 - s * 0.98f, x1, y1 - s * 0.36f)
                    path.cubicTo(x1 + s * 0.68f, y1 - s * 0.98f, x1 + s * 1.15f, y1 - s * 0.05f, x1, y1 + s * 0.65f)
                    path.close()
                    drawStyledPath(canvas, baseColor)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, x1 - dp(50f), y1 - s - dp(8f), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.TEXT -> {
                    drawHeroTextCard(canvas, item.label.ifBlank { "Galaxy Agent" }, x1, y1, baseColor, w, h)
                }
            }
        }

        // Keep pulsing gently while annotations are displayed.
        postInvalidateOnAnimation()
    }

    private fun drawStyledPath(canvas: Canvas, baseColor: Int) {
        fillPaint.color = Color.argb(46, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
        canvas.drawPath(path, fillPaint)
        canvas.drawPath(path, glowPaint)
        canvas.drawPath(path, strokePaint)
    }

    private fun drawHeroTextCard(
        canvas: Canvas,
        text: String,
        cx: Float,
        cy: Float,
        accentColor: Int,
        screenW: Float,
        screenH: Float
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
        val sub = "Galaxy Agent Drawing"
        val subH = dp(18f)
        val cardW = min(screenW - dp(32f), maxOf(dp(180f), heroTextPaint.measureText(display) + dp(48f)))
        val cardH = textH + subH + dp(34f)
        val left = (cx - cardW / 2f).coerceIn(dp(16f), (screenW - cardW - dp(16f)).coerceAtLeast(dp(16f)))
        val top = (cy - cardH / 2f).coerceIn(dp(64f), (screenH - cardH - dp(64f)).coerceAtLeast(dp(64f)))

        rect.set(left, top, left + cardW, top + cardH)
        val radius = dp(24f)
        canvas.drawRoundRect(rect, radius, radius, labelBgPaint)
        canvas.drawRoundRect(rect, radius, radius, glowPaint)
        labelBorderPaint.color = accentColor
        canvas.drawRoundRect(rect, radius, radius, labelBorderPaint)

        val baseline = top + dp(18f) - fm.ascent
        canvas.drawText(display, left + cardW / 2f, baseline, heroTextPaint)
        canvas.drawText(sub, left + cardW / 2f, top + cardH - dp(14f), heroSubPaint)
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

    private fun dp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v, resources.displayMetrics)

    private fun sp(v: Float): Float =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_SP, v, resources.displayMetrics)
}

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
import kotlin.math.sin

enum class AnnotationKind { BOX, ARROW, CIRCLE }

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
 * spotlight rings, and question labels over any running Android app.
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
        color = Color.parseColor("#D9080D16")
    }
    private val labelBorderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp(1.2f)
    }
    private val labelTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        textSize = sp(13f)
        isFakeBoldText = true
    }

    private val rect = RectF()
    private val arrowPath = Path()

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
            glowPaint.color = Color.argb((110 * pulse).toInt().coerceIn(40, 140), Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
            glowPaint.strokeWidth = dp(8f)
            strokePaint.color = baseColor
            strokePaint.strokeWidth = dp(2.8f)

            when (item.kind) {
                AnnotationKind.BOX -> {
                    val left = minOf(x1, x2)
                    val top = minOf(y1, y2)
                    val right = maxOf(x1, x2).coerceAtLeast(left + dp(24f))
                    val bottom = maxOf(y1, y2).coerceAtLeast(top + dp(24f))
                    rect.set(left, top, right, bottom)
                    val radius = dp(14f)
                    fillPaint.color = Color.argb(36, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
                    canvas.drawRoundRect(rect, radius, radius, fillPaint)
                    canvas.drawRoundRect(rect, radius, radius, glowPaint)
                    canvas.drawRoundRect(rect, radius, radius, strokePaint)
                    if (item.label.isNotBlank()) {
                        drawLabelPill(canvas, item.label, left, (top - dp(10f)), baseColor, w, h, anchorBottom = true)
                    }
                }
                AnnotationKind.CIRCLE -> {
                    val r = maxOf(dp(28f), if (x2 > 0f) x2 * sx else dp(44f)) * (0.94f + 0.08f * pulse)
                    fillPaint.color = Color.argb(30, Color.red(baseColor), Color.green(baseColor), Color.blue(baseColor))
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
            }
        }

        // Keep pulsing gently while annotations are displayed.
        postInvalidateOnAnimation()
    }

    private fun drawArrowHead(canvas: Canvas, x1: Float, y1: Float, x2: Float, y2: Float, color: Int) {
        val angle = atan2((y2 - y1).toDouble(), (x2 - x1).toDouble())
        val headLen = dp(18f)
        val spread = Math.toRadians(28.0)
        val ax = (x2 - headLen * cos(angle - spread)).toFloat()
        val ay = (y2 - headLen * sin(angle - spread)).toFloat()
        val bx = (x2 - headLen * cos(angle + spread)).toFloat()
        val by = (y2 - headLen * sin(angle + spread)).toFloat()

        arrowPath.reset()
        arrowPath.moveTo(x2, y2)
        arrowPath.lineTo(ax, ay)
        arrowPath.lineTo(bx, by)
        arrowPath.close()

        fillPaint.color = color
        canvas.drawPath(arrowPath, fillPaint)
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

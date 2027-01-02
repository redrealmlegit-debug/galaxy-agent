package com.realm.galaxyagent

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import java.util.Calendar
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.random.Random

/** Card surface style modes matching the sleek Appearance customization panel. */
enum class CardStyleMode(val displayName: String) {
    DEFAULT("Default"),
    ACCENT("Accent"),
    GRADIENT("Gradient"),
    SOLID("Solid")
}

/** Curated dual-color gradient stops for Gradient card style (matches Ocean Teal Morphe cards + themes). */
enum class GradientPreset(
    val displayName: String,
    val startColor: Color,
    val midColor: Color,
    val endColor: Color
) {
    OCEAN_TEAL("Ocean Teal", Color(0xCC0D2E4E), Color(0xCC0A4C66), Color(0xCC007E86)),
    AURORA("Aurora", Color(0xCC0B2240), Color(0xCC123F6E), Color(0xCC00838F)),
    LAVENDER("Lavender", Color(0xCC211240), Color(0xCC3B1D6E), Color(0xCC6D28D9)),
    SAGE_MINT("Sage Mint", Color(0xCC082620), Color(0xCC0C473C), Color(0xCC0F766E)),
    WARM_CORAL("Coral", Color(0xCC321419), Color(0xCC5B2330), Color(0xCC9A3412)),
    BERRY_ROSE("Rose", Color(0xCC310D22), Color(0xCC58183A), Color(0xFF9D174D)),
    OBSIDIAN("AMOLED", Color(0xDD0A0E17), Color(0xDD111827), Color(0xDD1B2434))
}

/** All 11 selectable animated ambient backgrounds. */
enum class BgAnimationType(val displayName: String, val glyph: String) {
    CIRCLES("Circles", "○"),
    RINGS("Rings", "◎"),
    MESH("Mesh", "#"),
    SPACE("Space", "✦"),
    SHAPES("Shapes", "⬠"),
    SNOW("Snow", "❄"),
    GRID("Grid", "▦"),
    PARTICLES("Particles", "∘"),
    LAVA_LAMP("Lava lamp", "◉"),
    NONE("None", "⊘"),
    RANDOM("Random", "⇄")
}

data class VisualSettingsState(
    val cardStyle: CardStyleMode = CardStyleMode.DEFAULT,
    val gradientPreset: GradientPreset = GradientPreset.OCEAN_TEAL,
    val showOutlines: Boolean = true,
    val topBarBlur: Boolean = true,
    val bgAnimation: BgAnimationType = BgAnimationType.SHAPES,
    val parallaxEnabled: Boolean = true,
    val seasonalThemes: Boolean = true
)

val LocalVisualSettings = compositionLocalOf { VisualSettingsState() }

object SeasonalThemeHelper {
    /** True during winter holiday window (Dec 15 – Jan 7). */
    fun isWinterSnowSeason(): Boolean {
        val cal = Calendar.getInstance()
        val m = cal.get(Calendar.MONTH) // 0=Jan, 11=Dec
        val d = cal.get(Calendar.DAY_OF_MONTH)
        return (m == Calendar.DECEMBER && d >= 15) || (m == Calendar.JANUARY && d <= 7)
    }

    fun activeSeasonalBanner(): String? =
        if (isWinterSnowSeason()) "Winter Snow theme is active until Jan 7 while seasonal themes are on" else null

    fun activeSeasonalGreeting(): String? =
        if (isWinterSnowSeason()) "Let it snow, let it automate" else null

    fun resolveEffectiveAnimation(selected: BgAnimationType, seasonalOn: Boolean, randomPick: BgAnimationType): BgAnimationType {
        if (selected == BgAnimationType.NONE) return BgAnimationType.NONE
        if (seasonalOn && isWinterSnowSeason() && selected == BgAnimationType.SNOW) return BgAnimationType.SNOW
        return if (selected == BgAnimationType.RANDOM) randomPick else selected
    }
}

private data class AnimSeed(
    val x: Float,
    val y: Float,
    val size: Float,
    val speed: Float,
    val phase: Float,
    val rotSpeed: Float,
    val shapeType: Int
)

/**
 * Full-screen GPU-friendly animated ambient background implementing all 11 Morphe-style animations
 * (Circles, Rings, Mesh, Space, Shapes, Snow, Grid, Particles, Lava lamp, None, Random) plus
 * smooth low-pass-filtered tilt parallax. Reads clock strictly in Canvas draw phase -> 0 recompositions!
 */
@Composable
fun AnimatedExpressiveBackground(
    animationType: BgAnimationType,
    seasonalThemes: Boolean,
    parallaxEnabled: Boolean,
    lightweight: Boolean,
    blurMode: GlassBlurMode,
    modifier: Modifier = Modifier
) {
    val palette = LocalExpressiveColors.current
    val context = androidx.compose.ui.platform.LocalContext.current

    val randomPick = remember {
        val pool = BgAnimationType.values().filter { it != BgAnimationType.NONE && it != BgAnimationType.RANDOM }
        pool[Random(System.currentTimeMillis()).nextInt(pool.size)]
    }
    val effectiveAnim = when {
        lightweight -> if (animationType == BgAnimationType.NONE) BgAnimationType.NONE else BgAnimationType.CIRCLES
        seasonalThemes && SeasonalThemeHelper.isWinterSnowSeason() && animationType == BgAnimationType.SHAPES -> BgAnimationType.SNOW
        else -> SeasonalThemeHelper.resolveEffectiveAnimation(animationType, seasonalThemes, randomPick)
    }

    val seeds = remember {
        val rng = Random(4242)
        List(34) { idx ->
            AnimSeed(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                size = 0.55f + rng.nextFloat() * 1.15f,
                speed = 0.35f + rng.nextFloat() * 0.85f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                rotSpeed = (rng.nextFloat() - 0.5f) * 2f,
                shapeType = idx % 4
            )
        }
    }

    val infinite = rememberInfiniteTransition(label = "bgAnim")
    val clockState = infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 24000, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "bgClock"
    )

    // Smooth hardware tilt parallax (no recompositions!).
    val tiltX = remember { mutableFloatStateOf(0f) }
    val tiltY = remember { mutableFloatStateOf(0f) }
    DisposableEffect(parallaxEnabled, lightweight, context) {
        if (!parallaxEnabled || lightweight) {
            tiltX.floatValue = 0f
            tiltY.floatValue = 0f
            return@DisposableEffect onDispose {}
        }
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val sensor = sm?.getDefaultSensor(Sensor.TYPE_GRAVITY)
            ?: sm?.getDefaultSensor(Sensor.TYPE_ACCELEROMETER)
        if (sm == null || sensor == null) return@DisposableEffect onDispose {}

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                val tx = (-event.values[0] / 9.81f).coerceIn(-1f, 1f) * 28f
                val ty = ((event.values[1] - 4.5f) / 9.81f).coerceIn(-1f, 1f) * 22f
                // Low-pass filter for buttery smooth motion without jitter.
                tiltX.floatValue = tiltX.floatValue * 0.88f + tx * 0.12f
                tiltY.floatValue = tiltY.floatValue * 0.88f + ty * 0.12f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_UI)
        onDispose { sm.unregisterListener(listener) }
    }

    Box(modifier = modifier.fillMaxSize().background(FrostedTokens.PitchBlack)) {
        // Base ambient tonal glow (looks silky soft without expensive full-screen blur pass!).
        val orbAlpha = when {
            lightweight -> 0.45f
            blurMode == GlassBlurMode.OFF -> 0.35f
            blurMode == GlassBlurMode.DEEP -> 1.15f
            else -> 0.90f
        }
        if (effectiveAnim != BgAnimationType.NONE || blurMode != GlassBlurMode.OFF) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = tiltX.floatValue * 0.65f
                        translationY = tiltY.floatValue * 0.65f
                    }
            ) {
                val t = clockState.value * 2f * PI.toFloat()
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to palette.primary.copy(alpha = (0.24f * orbAlpha).coerceAtMost(0.45f)),
                            0.55f to palette.primary.copy(alpha = 0.08f * orbAlpha),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * (0.16f + 0.06f * sin(t)), size.height * (0.10f + 0.04f * cos(t))),
                        radius = size.width * 0.78f
                    ),
                    radius = size.width * 0.78f,
                    center = Offset(size.width * (0.16f + 0.06f * sin(t)), size.height * (0.10f + 0.04f * cos(t)))
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to palette.secondary.copy(alpha = (0.24f * orbAlpha).coerceAtMost(0.45f)),
                            0.55f to palette.secondary.copy(alpha = 0.08f * orbAlpha),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * (0.86f - 0.06f * cos(t)), size.height * (0.34f + 0.05f * sin(t))),
                        radius = size.width * 0.70f
                    ),
                    radius = size.width * 0.70f,
                    center = Offset(size.width * (0.86f - 0.06f * cos(t)), size.height * (0.34f + 0.05f * sin(t)))
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to palette.tertiary.copy(alpha = (0.18f * orbAlpha).coerceAtMost(0.35f)),
                            0.60f to palette.tertiary.copy(alpha = 0.05f * orbAlpha),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * (0.72f + 0.08f * sin(t + 1.5f)), size.height * 0.88f),
                        radius = size.width * 0.68f
                    ),
                    radius = size.width * 0.68f,
                    center = Offset(size.width * (0.72f + 0.08f * sin(t + 1.5f)), size.height * 0.88f)
                )
            }
        }

        // Dynamic themed animation overlay (drawn strictly inside Canvas draw phase!).
        if (effectiveAnim != BgAnimationType.NONE) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        translationX = tiltX.floatValue
                        translationY = tiltY.floatValue
                    }
            ) {
                val p = clockState.value
                val twoPi = 2f * PI.toFloat()
                val w = size.width
                val h = size.height

                when (effectiveAnim) {
                    BgAnimationType.SNOW -> {
                        // Delicate 6-point crystal snowflakes & soft snow dots falling gently.
                        for (i in 0 until 26) {
                            val s = seeds[i]
                            val fy = ((s.y + p * s.speed * 2.2f) % 1.12f) - 0.06f
                            val fx = (s.x + sin(p * twoPi * s.speed + s.phase) * 0.045f + 1f) % 1f
                            val cx = fx * w
                            val cy = fy * h
                            val r = (5f + s.size * 10f)
                            val alpha = (0.20f + 0.42f * (s.size / 1.7f)).coerceIn(0.18f, 0.68f)
                            if (i % 3 == 0) {
                                drawSnowflakeCrystal(cx, cy, r, (p * 360f * s.rotSpeed + s.phase * 57f), Color.White.copy(alpha = alpha))
                            } else {
                                drawCircle(Color.White.copy(alpha = alpha * 0.72f), radius = r * 0.28f, center = Offset(cx, cy))
                            }
                        }
                    }

                    BgAnimationType.SHAPES -> {
                        // Floating translucent geometric polygons (pentagons, hexagons, diamonds, rounded squares).
                        val strokeW = 1.6f
                        for (i in 0 until 15) {
                            val s = seeds[i]
                            val cx = ((s.x + sin(p * twoPi * 0.5f + s.phase) * 0.07f) * w)
                            val cy = ((s.y + cos(p * twoPi * 0.5f + s.phase * 0.8f) * 0.06f) * h)
                            val r = 20f + s.size * 34f
                            val deg = p * 360f * s.rotSpeed * 0.6f + s.phase * 57f
                            val c = when (i % 3) {
                                0 -> palette.primary
                                1 -> palette.secondary
                                else -> palette.tertiary
                            }
                            rotate(degrees = deg, pivot = Offset(cx, cy)) {
                                when (s.shapeType) {
                                    0 -> drawPolygon(cx, cy, r, 5, c.copy(alpha = 0.08f), c.copy(alpha = 0.24f), strokeW)
                                    1 -> drawPolygon(cx, cy, r, 6, c.copy(alpha = 0.07f), c.copy(alpha = 0.22f), strokeW)
                                    2 -> drawPolygon(cx, cy, r, 4, c.copy(alpha = 0.06f), c.copy(alpha = 0.22f), strokeW)
                                    else -> drawRoundRect(
                                        color = c.copy(alpha = 0.09f),
                                        topLeft = Offset(cx - r * 0.65f, cy - r * 0.65f),
                                        size = Size(r * 1.3f, r * 1.3f),
                                        cornerRadius = CornerRadius(r * 0.34f, r * 0.34f)
                                    )
                                }
                            }
                        }
                    }

                    BgAnimationType.CIRCLES -> {
                        for (i in 0 until 14) {
                            val s = seeds[i]
                            val cx = (s.x + sin(p * twoPi + s.phase) * 0.06f) * w
                            val cy = (s.y + cos(p * twoPi * 0.8f + s.phase) * 0.05f) * h
                            val r = 26f + s.size * 58f
                            val c = if (i % 2 == 0) palette.primary else palette.secondary
                            drawCircle(c.copy(alpha = 0.09f), radius = r, center = Offset(cx, cy))
                            drawCircle(c.copy(alpha = 0.20f), radius = r, center = Offset(cx, cy), style = Stroke(1.3f))
                        }
                    }

                    BgAnimationType.RINGS -> {
                        val origin = Offset(w * 0.5f, h * 0.42f)
                        val maxR = maxOf(w, h) * 0.78f
                        for (i in 0 until 7) {
                            val phase = (p * 1.4f + i / 7f) % 1f
                            val r = phase * maxR
                            val a = (1f - phase) * 0.26f
                            val c = if (i % 2 == 0) palette.primary else palette.tertiary
                            drawCircle(c.copy(alpha = a), radius = r, center = origin, style = Stroke(2.2f))
                        }
                    }

                    BgAnimationType.MESH -> {
                        val pts = List(16) { i ->
                            val s = seeds[i]
                            Offset(
                                x = (s.x + sin(p * twoPi * s.speed + s.phase) * 0.07f) * w,
                                y = (s.y + cos(p * twoPi * s.speed + s.phase * 1.1f) * 0.06f) * h
                            )
                        }
                        val maxDist = w * 0.36f
                        for (i in pts.indices) {
                            for (j in i + 1 until pts.size) {
                                val dx = pts[i].x - pts[j].x
                                val dy = pts[i].y - pts[j].y
                                val d = kotlin.math.sqrt(dx * dx + dy * dy)
                                if (d < maxDist) {
                                    val a = (1f - d / maxDist) * 0.24f
                                    drawLine(palette.primary.copy(alpha = a), pts[i], pts[j], strokeWidth = 1.4f)
                                }
                            }
                            drawCircle(palette.tertiary.copy(alpha = 0.38f), radius = 3.6f, center = pts[i])
                        }
                    }

                    BgAnimationType.SPACE -> {
                        for (i in seeds.indices) {
                            val s = seeds[i]
                            val cx = ((s.x + p * 0.08f * s.speed) % 1f) * w
                            val cy = s.y * h
                            val twinkle = (0.35f + 0.65f * (0.5f + 0.5f * sin(p * twoPi * 3f + s.phase)))
                            val r = 1.4f + s.size * 2.4f
                            drawCircle(Color.White.copy(alpha = 0.58f * twinkle), radius = r, center = Offset(cx, cy))
                            if (i % 7 == 0) {
                                drawCircle(palette.primary.copy(alpha = 0.16f * twinkle), radius = r * 5.2f, center = Offset(cx, cy))
                            }
                        }
                    }

                    BgAnimationType.GRID -> {
                        val cols = 9
                        val rows = 18
                        val stepX = w / cols
                        val stepY = h / rows
                        for (r in 0..rows) {
                            for (c in 0..cols) {
                                val wave = 0.5f + 0.5f * sin(p * twoPi * 2f + c * 0.55f + r * 0.42f)
                                val rad = 1.6f + wave * 2.4f
                                val tint = if ((c + r) % 2 == 0) palette.primary else palette.secondary
                                drawCircle(tint.copy(alpha = 0.10f + wave * 0.22f), radius = rad, center = Offset(c * stepX, r * stepY))
                            }
                        }
                    }

                    BgAnimationType.PARTICLES -> {
                        for (i in 0 until 26) {
                            val s = seeds[i]
                            val cy = (1.06f - ((s.y + p * s.speed * 1.9f) % 1.12f)) * h
                            val cx = ((s.x + sin(p * twoPi * s.speed + s.phase) * 0.04f + 1f) % 1f) * w
                            val rad = 2.2f + s.size * 4.5f
                            val tint = when (i % 3) {
                                0 -> palette.primary
                                1 -> palette.tertiary
                                else -> palette.secondary
                            }
                            drawCircle(tint.copy(alpha = 0.36f), radius = rad, center = Offset(cx, cy))
                            drawCircle(tint.copy(alpha = 0.10f), radius = rad * 3.0f, center = Offset(cx, cy))
                        }
                    }

                    BgAnimationType.LAVA_LAMP -> {
                        for (i in 0 until 5) {
                            val s = seeds[i]
                            val cx = w * (0.18f + 0.64f * (0.5f + 0.5f * sin(p * twoPi * (0.6f + i * 0.15f) + s.phase)))
                            val cy = h * (0.12f + 0.76f * (0.5f + 0.5f * cos(p * twoPi * (0.5f + i * 0.12f) + s.phase)))
                            val rad = w * (0.34f + s.size * 0.14f)
                            val tint = when (i % 3) {
                                0 -> palette.primary
                                1 -> palette.secondary
                                else -> palette.highlight
                            }
                            drawCircle(
                                brush = Brush.radialGradient(
                                    colorStops = arrayOf(
                                        0.0f to tint.copy(alpha = 0.24f),
                                        0.55f to tint.copy(alpha = 0.08f),
                                        1.0f to Color.Transparent
                                    ),
                                    center = Offset(cx, cy),
                                    radius = rad
                                ),
                                radius = rad,
                                center = Offset(cx, cy)
                            )
                        }
                    }

                    BgAnimationType.NONE, BgAnimationType.RANDOM -> Unit
                }
            }
        }
    }
}

private fun DrawScope.drawSnowflakeCrystal(cx: Float, cy: Float, r: Float, rotationDeg: Float, color: Color) {
    rotate(degrees = rotationDeg, pivot = Offset(cx, cy)) {
        for (k in 0 until 3) {
            val ang = k * 60.0 * PI / 180.0
            val dx = (cos(ang) * r).toFloat()
            val dy = (sin(ang) * r).toFloat()
            drawLine(color, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = 1.5f)
            // Tiny side crystal barbs near each tip.
            val bx = dx * 0.62f
            val by = dy * 0.62f
            val p1 = ang + 0.75
            val p2 = ang - 0.75
            val bl = r * 0.30f
            drawLine(color, Offset(cx + bx, cy + by), Offset(cx + bx + (cos(p1) * bl).toFloat(), cy + by + (sin(p1) * bl).toFloat()), 1.1f)
            drawLine(color, Offset(cx + bx, cy + by), Offset(cx + bx + (cos(p2) * bl).toFloat(), cy + by + (sin(p2) * bl).toFloat()), 1.1f)
            drawLine(color, Offset(cx - bx, cy - by), Offset(cx - bx - (cos(p1) * bl).toFloat(), cy - by - (sin(p1) * bl).toFloat()), 1.1f)
            drawLine(color, Offset(cx - bx, cy - by), Offset(cx - bx - (cos(p2) * bl).toFloat(), cy - by - (sin(p2) * bl).toFloat()), 1.1f)
        }
    }
}

private fun DrawScope.drawPolygon(
    cx: Float,
    cy: Float,
    r: Float,
    sides: Int,
    fill: Color,
    stroke: Color,
    strokeW: Float
) {
    val path = Path()
    for (i in 0 until sides) {
        val ang = -PI / 2.0 + i * (2.0 * PI / sides)
        val px = cx + (cos(ang) * r).toFloat()
        val py = cy + (sin(ang) * r).toFloat()
        if (i == 0) path.moveTo(px, py) else path.lineTo(px, py)
    }
    path.close()
    drawPath(path, color = fill)
    drawPath(path, color = stroke, style = Stroke(width = strokeW))
}

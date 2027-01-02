package com.realm.galaxyagent

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.random.Random

/** Card surface style modes matching the Appearance customization panel. */
enum class CardStyleMode(val displayName: String) {
    DEFAULT("Default"),
    ACCENT("Accent"),
    GRADIENT("Gradient"),
    SOLID("Solid")
}

/** Curated dual-color gradient stops for Gradient card style. */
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

/** All 11 selectable continuous physics-driven animated backgrounds. */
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
    val parallaxEnabled: Boolean = true
)

/** Shared passive touch tracker fed from root PointerEventPass.Initial (never consumes events!). */
class TouchRippleState {
    var xPx by mutableFloatStateOf(-1000f)
    var yPx by mutableFloatStateOf(-1000f)
    var vxPx by mutableFloatStateOf(0f)
    var vyPx by mutableFloatStateOf(0f)
    var active by mutableStateOf(false)
    var energy by mutableFloatStateOf(0f)
}

val LocalVisualSettings = compositionLocalOf { VisualSettingsState() }

// Independent physics particle state (mutated in-place inside withFrameNanos for 0 GC pressure!)
private class PhysicsBody(
    var x: Float,      // normalized 0..1
    var y: Float,      // normalized 0..1
    var z: Float,      // depth 0.05..1.0 (used by Space forward warp)
    var vx: Float,
    var vy: Float,
    var rx: Float,     // 3D rotation angles (Shapes)
    var ry: Float,
    var rz: Float,
    var vrx: Float,
    var vry: Float,
    var vrz: Float,
    var size: Float,
    var phase: Float,
    var shapeKind: Int // 0=cube, 1=octahedron, 2=tetrahedron, 3=hex prism
)

private data class Vec3(val x: Float, val y: Float, val z: Float)

// Precomputed 3D wireframe polyhedra geometry (zero allocations per frame!)
private val CUBE_VERTS = arrayOf(
    Vec3(-1f, -1f, -1f), Vec3(1f, -1f, -1f), Vec3(1f, 1f, -1f), Vec3(-1f, 1f, -1f),
    Vec3(-1f, -1f, 1f), Vec3(1f, -1f, 1f), Vec3(1f, 1f, 1f), Vec3(-1f, 1f, 1f)
)
private val CUBE_EDGES = arrayOf(
    0 to 1, 1 to 2, 2 to 3, 3 to 0,
    4 to 5, 5 to 6, 6 to 7, 7 to 4,
    0 to 4, 1 to 5, 2 to 6, 3 to 7
)

private val OCTA_VERTS = arrayOf(
    Vec3(0f, -1.25f, 0f), Vec3(1f, 0f, 0f), Vec3(0f, 0f, 1f),
    Vec3(-1f, 0f, 0f), Vec3(0f, 0f, -1f), Vec3(0f, 1.25f, 0f)
)
private val OCTA_EDGES = arrayOf(
    0 to 1, 0 to 2, 0 to 3, 0 to 4,
    5 to 1, 5 to 2, 5 to 3, 5 to 4,
    1 to 2, 2 to 3, 3 to 4, 4 to 1
)

private val TETRA_VERTS = arrayOf(
    Vec3(0f, -1.15f, 0f), Vec3(1.05f, 0.72f, -0.65f),
    Vec3(-1.05f, 0.72f, -0.65f), Vec3(0f, 0.72f, 1.15f)
)
private val TETRA_EDGES = arrayOf(
    0 to 1, 0 to 2, 0 to 3, 1 to 2, 2 to 3, 3 to 1
)

private val HEX_VERTS: Array<Vec3> = Array(12) { idx ->
    val ring = if (idx < 6) -0.78f else 0.78f
    val ang = (idx % 6) * (PI / 3.0)
    Vec3((cos(ang) * 0.95).toFloat(), ring, (sin(ang) * 0.95).toFloat())
}
private val HEX_EDGES: Array<Pair<Int, Int>> = Array(18) { i ->
    when {
        i < 6 -> i to ((i + 1) % 6)
        i < 12 -> (i) to (6 + ((i - 6 + 1) % 6))
        else -> (i - 12) to (i - 12 + 6)
    }
}

/**
 * Full-screen continuous physics-driven animated background engine.
 * - Uses delta-time integration inside withFrameNanos (zero looping jumps or animation breaks!)
 * - 3D wireframe rotating polyhedra for Shapes (matching reference screenshot)
 * - Continuous forward warp-speed starfield for Space
 * - Slow, serene crystal snowfall for Snow (no seasonal overrides!)
 * - Smooth dark-muted organic morphing metaballs for Lava lamp
 * - ALL animations react smoothly to BOTH device tilt and touch/drag!
 * - Smooth crossfade transition whenever switching animation modes.
 */
@Composable
fun AnimatedExpressiveBackground(
    animationType: BgAnimationType,
    parallaxEnabled: Boolean,
    lightweight: Boolean,
    blurMode: GlassBlurMode,
    touchState: TouchRippleState,
    modifier: Modifier = Modifier
) {
    val palette = LocalExpressiveColors.current
    val context = LocalContext.current

    val randomPick = remember {
        val pool = BgAnimationType.values().filter { it != BgAnimationType.NONE && it != BgAnimationType.RANDOM }
        pool[Random(System.currentTimeMillis()).nextInt(pool.size)]
    }
    val resolvedTarget = when {
        animationType == BgAnimationType.NONE -> BgAnimationType.NONE
        lightweight -> BgAnimationType.CIRCLES
        animationType == BgAnimationType.RANDOM -> randomPick
        else -> animationType
    }

    // Smooth cross-fade transition between animation types (never snaps abruptly!).
    var activeAnim by remember { mutableStateOf(resolvedTarget) }
    var prevAnim by remember { mutableStateOf<BgAnimationType?>(null) }
    val transitionAlpha by animateFloatAsState(
        targetValue = 1f,
        animationSpec = tween(durationMillis = 550),
        label = "bgFade"
    )
    LaunchedEffect(resolvedTarget) {
        if (resolvedTarget != activeAnim) {
            prevAnim = activeAnim
            activeAnim = resolvedTarget
        }
    }
    val fadeInProgress = remember { mutableFloatStateOf(1f) }
    LaunchedEffect(activeAnim) {
        fadeInProgress.floatValue = 0f
        val start = withFrameNanos { it }
        while (fadeInProgress.floatValue < 1f) {
            val now = withFrameNanos { it }
            fadeInProgress.floatValue = ((now - start) / 520_000_000f).coerceIn(0f, 1f)
        }
        prevAnim = null
    }

    // Continuous physics bodies (mutated in place — zero per-frame allocations!).
    val bodies = remember {
        val rng = Random(2027)
        List(70) { idx ->
            PhysicsBody(
                x = rng.nextFloat(),
                y = rng.nextFloat(),
                z = 0.08f + rng.nextFloat() * 0.92f,
                vx = (rng.nextFloat() - 0.5f) * 0.045f,
                vy = (rng.nextFloat() - 0.5f) * 0.045f,
                rx = rng.nextFloat() * 6.28f,
                ry = rng.nextFloat() * 6.28f,
                rz = rng.nextFloat() * 6.28f,
                vrx = (rng.nextFloat() - 0.5f) * 0.72f,
                vry = (rng.nextFloat() - 0.5f) * 0.78f,
                vrz = (rng.nextFloat() - 0.5f) * 0.45f,
                size = 0.55f + rng.nextFloat() * 1.15f,
                phase = rng.nextFloat() * (2f * PI.toFloat()),
                shapeKind = idx % 4
            )
        }
    }

    // Smooth hardware tilt vector (low-pass filtered, zero recompositions).
    val tiltX = remember { mutableFloatStateOf(0f) } // -1..1
    val tiltY = remember { mutableFloatStateOf(0f) } // -1..1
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
                val gx = (-event.values[0] / 9.81f).coerceIn(-1f, 1f)
                val gy = ((event.values[1] - 4.2f) / 9.81f).coerceIn(-1f, 1f)
                tiltX.floatValue = tiltX.floatValue * 0.90f + gx * 0.10f
                tiltY.floatValue = tiltY.floatValue * 0.90f + gy * 0.10f
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) {}
        }
        sm.registerListener(listener, sensor, SensorManager.SENSOR_DELAY_GAME)
        onDispose { sm.unregisterListener(listener) }
    }

    // Continuous frame tick & physics simulation (read ONLY inside Canvas draw lambda -> 0 recompositions!).
    val simTime = remember { mutableFloatStateOf(0f) }
    val framePulse = remember { mutableLongStateOf(0L) }
    val canvasSize = remember { mutableStateOf(Pair(1080f, 2340f)) }

    LaunchedEffect(activeAnim, lightweight) {
        if (activeAnim == BgAnimationType.NONE && prevAnim == null) return@LaunchedEffect
        var lastNs = 0L
        while (true) {
            withFrameNanos { ns ->
                val dt = if (lastNs == 0L) 0.016f else ((ns - lastNs) / 1_000_000_000f).coerceIn(0.001f, 0.045f)
                lastNs = ns
                simTime.floatValue += dt
                val gx = tiltX.floatValue
                val gy = tiltY.floatValue
                val (cw, ch) = canvasSize.value
                val tx = if (touchState.energy > 0.02f) touchState.xPx / cw.coerceAtLeast(1f) else -9f
                val ty = if (touchState.energy > 0.02f) touchState.yPx / ch.coerceAtLeast(1f) else -9f
                val tEnergy = touchState.energy
                touchState.energy = if (touchState.active) 1f else (tEnergy * (1f - dt * 3.5f)).coerceAtLeast(0f)

                val anim = activeAnim
                for (i in bodies.indices) {
                    val b = bodies[i]
                    // 3D rotation integration
                    b.rx += b.vrx * dt
                    b.ry += b.vry * dt
                    b.rz += b.vrz * dt

                    // Touch pick-and-throw physics shared by all animations!
                    if (tEnergy > 0.04f) {
                        val dx = b.x - tx
                        val dy = (b.y - ty) * (ch / cw.coerceAtLeast(1f))
                        val d = hypot(dx, dy)
                        if (touchState.active && d < 0.14f) {
                            // Softly pull/carry grabbed shape with finger and impart throw velocity!
                            val grab = ((0.14f - d) / 0.14f) * dt * 7.5f
                            val nvx = (touchState.vxPx / cw.coerceAtLeast(1f)) * 0.45f
                            val nvy = (touchState.vyPx / ch.coerceAtLeast(1f)) * 0.45f
                            b.vx += ((tx - b.x) * grab + nvx * 0.35f)
                            b.vy += ((ty - b.y) * grab + nvy * 0.35f)
                            b.vrx += (nvx - nvy) * 1.8f
                            b.vry += (nvy + nvx) * 1.6f
                        } else if (d < 0.28f && d > 0.004f) {
                            val push = ((0.28f - d) / 0.28f) * tEnergy * dt * 0.55f
                            b.vx += (dx / d) * push + (touchState.vxPx / cw.coerceAtLeast(1f)) * 0.16f * dt
                            b.vy += (dy / d) * push * 0.7f + (touchState.vyPx / ch.coerceAtLeast(1f)) * 0.16f * dt
                            b.vrx += push * 4.5f
                            b.vry -= push * 3.8f
                        }
                    }

                    when (anim) {
                        BgAnimationType.SNOW -> {
                            // Slow, peaceful dreamy snowfall with gentle tilt wind sway (no forced speed!).
                            val targetVy = 0.022f + (b.size * 0.016f)
                            val sway = sin(simTime.floatValue * 0.65f + b.phase) * 0.016f + gx.coerceIn(-0.45f, 0.45f) * 0.036f
                            b.vx += (sway - b.vx) * (dt * 1.4f)
                            b.vy += (targetVy - b.vy) * (dt * 1.5f)
                            b.x = (b.x + b.vx * dt + 1.08f) % 1.08f - 0.04f
                            b.y += b.vy * dt
                            if (b.y > 1.06f) {
                                b.y = -0.05f
                                b.x = (b.x + 0.37f) % 1f
                            }
                        }

                        BgAnimationType.SPACE -> {
                            // Continuous forward warp-speed travel along Z toward the camera!
                            val speedZ = 0.14f + (b.size * 0.08f) + tEnergy * 0.18f
                            b.z -= speedZ * dt
                            if (b.z <= 0.03f) {
                                b.z = 1.0f
                                val ang = (b.phase + simTime.floatValue * 1.3f)
                                val rad = 0.08f + ((i * 37) % 100) / 115f
                                b.x = 0.5f + cos(ang) * rad * 0.65f
                                b.y = 0.5f + sin(ang) * rad * 0.65f
                            }
                        }

                        BgAnimationType.PARTICLES -> {
                            // Rising luminous sparks with gentle tilt drift.
                            val targetVy = -(0.028f + b.size * 0.022f)
                            b.vx += (gx.coerceIn(-0.45f, 0.45f) * 0.042f + sin(simTime.floatValue + b.phase) * 0.012f - b.vx) * dt * 1.6f
                            b.vy += (targetVy - b.vy) * dt * 1.4f
                            b.x = (b.x + b.vx * dt + 1.1f) % 1.1f - 0.05f
                            b.y += b.vy * dt
                            if (b.y < -0.06f) {
                                b.y = 1.06f
                                b.x = (b.x + 0.29f) % 1f
                            }
                        }

                        BgAnimationType.SHAPES, BgAnimationType.CIRCLES, BgAnimationType.LAVA_LAMP, BgAnimationType.MESH -> {
                            // Gentle capped tilt (never crams shapes into a corner when lying down!) + soft centering spring!
                            val cgx = gx.coerceIn(-0.38f, 0.38f)
                            val cgy = gy.coerceIn(-0.38f, 0.38f)
                            b.vx += (cgx * 0.008f + (0.5f - b.x) * 0.014f) * dt
                            b.vy += (cgy * 0.007f + (0.5f - b.y) * 0.014f) * dt
                            // Keep subtle autonomous drift & allow lively throw speeds (up to 0.65!).
                            val damp = 1f - (dt * 0.45f)
                            b.vx *= damp
                            b.vy *= damp
                            val spd = hypot(b.vx, b.vy)
                            val minSpd = if (anim == BgAnimationType.LAVA_LAMP) 0.012f else 0.016f
                            val maxSpd = if (anim == BgAnimationType.LAVA_LAMP) 0.14f else 0.65f
                            if (spd < minSpd) {
                                b.vx += cos(b.phase + simTime.floatValue * 0.22f) * minSpd * dt * 1.9f
                                b.vy += sin(b.phase + simTime.floatValue * 0.22f) * minSpd * dt * 1.9f
                            } else if (spd > maxSpd) {
                                val s = maxSpd / spd
                                b.vx *= s; b.vy *= s
                            }
                            b.x += b.vx * dt
                            b.y += b.vy * dt
                            if (b.x < 0.03f) { b.x = 0.03f; b.vx = kotlin.math.abs(b.vx) * 0.85f }
                            if (b.x > 0.97f) { b.x = 0.97f; b.vx = -kotlin.math.abs(b.vx) * 0.85f }
                            if (b.y < 0.04f) { b.y = 0.04f; b.vy = kotlin.math.abs(b.vy) * 0.85f }
                            if (b.y > 0.96f) { b.y = 0.96f; b.vy = -kotlin.math.abs(b.vy) * 0.85f }
                            b.vrx = b.vrx * (1f - dt * 0.45f) + (if (b.vrx >= 0f) 0.18f else -0.18f) * dt * 0.45f
                            b.vry = b.vry * (1f - dt * 0.45f) + (if (b.vry >= 0f) 0.22f else -0.22f) * dt * 0.45f
                        }

                        BgAnimationType.RINGS, BgAnimationType.GRID, BgAnimationType.NONE, BgAnimationType.RANDOM -> Unit
                    }
                }
                framePulse.longValue = ns
            }
        }
    }

    Box(modifier = modifier.fillMaxSize().background(FrostedTokens.PitchBlack)) {
        // Subtle tonal ambient wash (zero blur pass lag!).
        val orbAlpha = when {
            lightweight -> 0.40f
            blurMode == GlassBlurMode.OFF -> 0.28f
            blurMode == GlassBlurMode.DEEP -> 1.0f
            else -> 0.78f
        }
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    translationX = tiltX.floatValue * 22f
                    translationY = tiltY.floatValue * 16f
                }
        ) {
            canvasSize.value = size.width to size.height
            val t = simTime.floatValue * 0.25f
            drawCircle(
                brush = Brush.radialGradient(
                    colorStops = arrayOf(
                        0.0f to palette.primary.copy(alpha = 0.20f * orbAlpha),
                        0.55f to palette.primary.copy(alpha = 0.06f * orbAlpha),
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
                        0.0f to palette.secondary.copy(alpha = 0.20f * orbAlpha),
                        0.55f to palette.secondary.copy(alpha = 0.06f * orbAlpha),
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
                        0.0f to palette.tertiary.copy(alpha = 0.14f * orbAlpha),
                        0.60f to palette.tertiary.copy(alpha = 0.04f * orbAlpha),
                        1.0f to Color.Transparent
                    ),
                    center = Offset(size.width * (0.72f + 0.07f * sin(t + 1.4f)), size.height * 0.88f),
                    radius = size.width * 0.68f
                ),
                radius = size.width * 0.68f,
                center = Offset(size.width * (0.72f + 0.07f * sin(t + 1.4f)), size.height * 0.88f)
            )
        }

        // Previous animation fading out smoothly during switch.
        val outgoing = prevAnim
        if (outgoing != null && outgoing != BgAnimationType.NONE && fadeInProgress.floatValue < 0.99f) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = (1f - fadeInProgress.floatValue) * transitionAlpha
                        translationX = tiltX.floatValue * 28f
                        translationY = tiltY.floatValue * 20f
                    }
            ) {
                framePulse.longValue
                renderAnimationFrame(outgoing, bodies, simTime.floatValue, tiltX.floatValue, tiltY.floatValue, touchState, palette)
            }
        }

        // Active physics animation fading in smoothly.
        if (activeAnim != BgAnimationType.NONE) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer {
                        alpha = fadeInProgress.floatValue
                        translationX = tiltX.floatValue * 32f
                        translationY = tiltY.floatValue * 22f
                    }
            ) {
                framePulse.longValue
                renderAnimationFrame(activeAnim, bodies, simTime.floatValue, tiltX.floatValue, tiltY.floatValue, touchState, palette)
            }
        }
    }
}

private fun DrawScope.renderAnimationFrame(
    anim: BgAnimationType,
    bodies: List<PhysicsBody>,
    t: Float,
    tiltX: Float,
    tiltY: Float,
    touch: TouchRippleState,
    palette: ExpressiveColors
) {
    val w = size.width
    val h = size.height

    when (anim) {
        BgAnimationType.SHAPES -> {
            // 3D wireframe rotating polyhedra matching the sleek translucent Morphe Shapes aesthetic!
            for (i in 0 until 9) {
                val b = bodies[i]
                val cx = b.x * w
                val cy = b.y * h
                val scale = (36f + b.size * 52f)
                val tint = when (i % 3) {
                    0 -> Color(0xFFB8C7DC)
                    1 -> palette.primary
                    else -> palette.secondary
                }
                val (verts, edges) = when (b.shapeKind) {
                    0 -> CUBE_VERTS to CUBE_EDGES
                    1 -> OCTA_VERTS to OCTA_EDGES
                    2 -> TETRA_VERTS to TETRA_EDGES
                    else -> HEX_VERTS to HEX_EDGES
                }
                drawWireframePolyhedron(cx, cy, scale, b.rx, b.ry, b.rz, verts, edges, tint)
            }
        }

        BgAnimationType.LAVA_LAMP -> {
            // Soft dark-muted organic morphing metaballs (matching the Lava lamp screenshot!)
            for (i in 0 until 6) {
                val b = bodies[i]
                val cx = b.x * w
                val cy = b.y * h
                val rad = w * (0.30f + b.size * 0.14f) * (0.94f + 0.08f * sin(t * 0.55f + b.phase))
                val tint = when (i % 3) {
                    0 -> palette.primary.copy(alpha = 0.18f)
                    1 -> Color(0xFF3A4458).copy(alpha = 0.30f)
                    else -> palette.secondary.copy(alpha = 0.17f)
                }
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to tint,
                            0.68f to tint.copy(alpha = tint.alpha * 0.6f),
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

        BgAnimationType.SPACE -> {
            // Continuous 3D forward warp-speed starfield!
            val vx = w * (0.5f + tiltX * 0.18f + if (touch.energy > 0.05f) ((touch.xPx / w) - 0.5f) * 0.25f * touch.energy else 0f)
            val vy = h * (0.46f + tiltY * 0.14f + if (touch.energy > 0.05f) ((touch.yPx / h) - 0.5f) * 0.22f * touch.energy else 0f)
            val fov = minOf(w, h) * 0.85f
            for (i in 0 until 64) {
                val b = bodies[i]
                val sx = vx + (b.x - 0.5f) * (fov / b.z)
                val sy = vy + (b.y - 0.5f) * (fov / b.z)
                if (sx < -40f || sx > w + 40f || sy < -40f || sy > h + 40f) continue
                val prevZ = (b.z + 0.055f + touch.energy * 0.05f).coerceAtMost(1.05f)
                val px = vx + (b.x - 0.5f) * (fov / prevZ)
                val py = vy + (b.y - 0.5f) * (fov / prevZ)
                val brightness = (1f - b.z).coerceIn(0.15f, 1f)
                val tint = if (i % 6 == 0) palette.primary else Color.White
                drawLine(
                    color = tint.copy(alpha = 0.72f * brightness),
                    start = Offset(px, py),
                    end = Offset(sx, sy),
                    strokeWidth = (1.1f + 2.4f * brightness)
                )
                drawCircle(
                    color = tint.copy(alpha = 0.90f * brightness),
                    radius = (0.9f + 2.0f * brightness),
                    center = Offset(sx, sy)
                )
            }
        }

        BgAnimationType.SNOW -> {
            // Peaceful, slow drifting crystal snowflakes (zero seasonal forcing!)
            for (i in 0 until 32) {
                val b = bodies[i]
                val cx = b.x * w
                val cy = b.y * h
                val r = 4.5f + b.size * 9.5f
                val alpha = (0.18f + 0.42f * (b.size / 1.7f)).coerceIn(0.16f, 0.62f)
                if (i % 3 == 0) {
                    drawSnowflakeCrystal(cx, cy, r, b.rz * 57.3f, Color.White.copy(alpha = alpha))
                } else {
                    drawCircle(Color.White.copy(alpha = alpha * 0.68f), radius = r * 0.25f, center = Offset(cx, cy))
                }
            }
        }

        BgAnimationType.CIRCLES -> {
            for (i in 0 until 15) {
                val b = bodies[i]
                val cx = b.x * w
                val cy = b.y * h
                val r = 24f + b.size * 58f
                val c = if (i % 2 == 0) palette.primary else palette.secondary
                drawCircle(c.copy(alpha = 0.08f), radius = r, center = Offset(cx, cy))
                drawCircle(c.copy(alpha = 0.22f), radius = r, center = Offset(cx, cy), style = Stroke(1.3f))
            }
        }

        BgAnimationType.RINGS -> {
            val ox = w * (0.5f + tiltX * 0.14f)
            val oy = h * (0.44f + tiltY * 0.12f)
            val tx = if (touch.energy > 0.05f) touch.xPx else ox
            val ty = if (touch.energy > 0.05f) touch.yPx else oy
            val origin = Offset(ox + (tx - ox) * 0.35f * touch.energy, oy + (ty - oy) * 0.35f * touch.energy)
            val maxR = maxOf(w, h) * 0.80f
            for (i in 0 until 8) {
                val phase = (t * 0.16f + i / 8f) % 1f
                val r = phase * maxR
                val a = (1f - phase) * 0.28f
                val c = if (i % 2 == 0) palette.primary else palette.tertiary
                drawCircle(c.copy(alpha = a), radius = r, center = origin, style = Stroke(2.0f))
            }
        }

        BgAnimationType.MESH -> {
            val count = 18
            val maxDist = w * 0.38f
            for (i in 0 until count) {
                val a = bodies[i]
                val ax = a.x * w
                val ay = a.y * h
                for (j in i + 1 until count) {
                    val b = bodies[j]
                    val bx = b.x * w
                    val by = b.y * h
                    val d = sqrt((ax - bx) * (ax - bx) + (ay - by) * (ay - by))
                    if (d < maxDist) {
                        val alpha = (1f - d / maxDist) * 0.26f
                        drawLine(palette.primary.copy(alpha = alpha), Offset(ax, ay), Offset(bx, by), strokeWidth = 1.3f)
                    }
                }
                drawCircle(palette.tertiary.copy(alpha = 0.42f), radius = 3.5f, center = Offset(ax, ay))
            }
        }

        BgAnimationType.GRID -> {
            val cols = 9
            val rows = 18
            val stepX = w / cols
            val stepY = h / rows
            for (r in 0..rows) {
                for (c in 0..cols) {
                    val px = c * stepX
                    val py = r * stepY
                    val wave = 0.5f + 0.5f * sin(t * 1.1f + c * 0.52f + r * 0.38f + tiltX * 2.5f + tiltY * 2.0f)
                    val touchBoost = if (touch.energy > 0.04f) {
                        val d = hypot(px - touch.xPx, py - touch.yPx)
                        ((1f - (d / (w * 0.40f)).coerceIn(0f, 1f)) * touch.energy)
                    } else 0f
                    val rad = 1.5f + wave * 2.0f + touchBoost * 4.2f
                    val tint = if ((c + r) % 2 == 0) palette.primary else palette.secondary
                    drawCircle(tint.copy(alpha = (0.09f + wave * 0.18f + touchBoost * 0.45f).coerceAtMost(0.85f)), radius = rad, center = Offset(px, py))
                }
            }
        }

        BgAnimationType.PARTICLES -> {
            for (i in 0 until 28) {
                val b = bodies[i]
                val cx = b.x * w
                val cy = b.y * h
                val rad = 2.0f + b.size * 4.5f
                val tint = when (i % 3) {
                    0 -> palette.primary
                    1 -> palette.tertiary
                    else -> palette.secondary
                }
                drawCircle(tint.copy(alpha = 0.40f), radius = rad, center = Offset(cx, cy))
                drawCircle(tint.copy(alpha = 0.10f), radius = rad * 3.1f, center = Offset(cx, cy))
            }
        }

        BgAnimationType.NONE, BgAnimationType.RANDOM -> Unit
    }
}

private fun DrawScope.drawWireframePolyhedron(
    cx: Float,
    cy: Float,
    scale: Float,
    rx: Float,
    ry: Float,
    rz: Float,
    verts: Array<Vec3>,
    edges: Array<Pair<Int, Int>>,
    color: Color
) {
    val cosX = cos(rx); val sinX = sin(rx)
    val cosY = cos(ry); val sinY = sin(ry)
    val cosZ = cos(rz); val sinZ = sin(rz)
    val proj = Array(verts.size) { idx ->
        val v = verts[idx]
        // Rotate X -> Y -> Z
        val y1 = v.y * cosX - v.z * sinX
        val z1 = v.y * sinX + v.z * cosX
        val x2 = v.x * cosY + z1 * sinY
        val z2 = -v.x * sinY + z1 * cosY
        val x3 = x2 * cosZ - y1 * sinZ
        val y3 = x2 * sinZ + y1 * cosZ
        val persp = 3.2f / (3.2f - z2)
        Offset(cx + x3 * scale * persp, cy + y3 * scale * persp)
    }
    for ((a, b) in edges) {
        drawLine(color.copy(alpha = 0.24f), proj[a], proj[b], strokeWidth = 1.6f)
    }
    // Subtle translucent face fill wash on the centroid.
    drawCircle(color.copy(alpha = 0.045f), radius = scale * 0.9f, center = Offset(cx, cy))
}

private fun DrawScope.drawSnowflakeCrystal(cx: Float, cy: Float, r: Float, rotationDeg: Float, color: Color) {
    rotate(degrees = rotationDeg, pivot = Offset(cx, cy)) {
        for (k in 0 until 3) {
            val ang = k * 60.0 * PI / 180.0
            val dx = (cos(ang) * r).toFloat()
            val dy = (sin(ang) * r).toFloat()
            drawLine(color, Offset(cx - dx, cy - dy), Offset(cx + dx, cy + dy), strokeWidth = 1.4f)
            val bx = dx * 0.62f
            val by = dy * 0.62f
            val p1 = ang + 0.75
            val p2 = ang - 0.75
            val bl = r * 0.30f
            drawLine(color, Offset(cx + bx, cy + by), Offset(cx + bx + (cos(p1) * bl).toFloat(), cy + by + (sin(p1) * bl).toFloat()), 1.0f)
            drawLine(color, Offset(cx + bx, cy + by), Offset(cx + bx + (cos(p2) * bl).toFloat(), cy + by + (sin(p2) * bl).toFloat()), 1.0f)
            drawLine(color, Offset(cx - bx, cy - by), Offset(cx - bx - (cos(p1) * bl).toFloat(), cy - by - (sin(p1) * bl).toFloat()), 1.0f)
            drawLine(color, Offset(cx - bx, cy - by), Offset(cx - bx - (cos(p2) * bl).toFloat(), cy - by - (sin(p2) * bl).toFloat()), 1.0f)
        }
    }
}

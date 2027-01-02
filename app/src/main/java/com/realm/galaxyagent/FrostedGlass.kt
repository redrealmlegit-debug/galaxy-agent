package com.realm.galaxyagent

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Expressive tonal palettes matching Widget themes + Ocean Teal (12 unified AMOLED glass themes!). */
enum class ExpressivePalette(val displayName: String) {
    DYNAMIC("Dynamic Tonal"),
    OCEAN_TEAL("Ocean Teal"),
    AURORA("Aurora"),
    LAVENDER("Lavender"),
    EMERALD("Sage Mint"),
    SUNSET("Warm Coral"),
    BERRY_ROSE("Berry Rose"),
    MIDNIGHT_INDIGO("Midnight Indigo"),
    CYBER_LIME("Cyber Lime"),
    SOLAR_GOLD("Solar Gold"),
    CRIMSON_NOIR("Crimson Noir"),
    OBSIDIAN("AMOLED")
}

/** Global animation speed multiplier (0.4x = cinematic, 1.0x = normal, 2.0x = ultra-snappy). */
val LocalAnimSpeed = compositionLocalOf { 1.0f }

/** Real-time blur intensity for the GPU-cached ambient backdrop layer. */
enum class GlassBlurMode(val displayName: String, val radiusDp: Float) {
    OFF("Off", 0f),
    SOFT("Soft", 0f),
    DEEP("Deep", 12f)
}

data class ExpressiveColors(
    val primary: Color = Color(0xFF00E5FF),
    val secondary: Color = Color(0xFF8B5CF6),
    val tertiary: Color = Color(0xFF64FFDA),
    val highlight: Color = Color(0xFFFF4D9D),
    val surfaceTop: Color = Color(0x2AFFFFFF),
    val surfaceBody: Color = Color(0x900A101C),
    val surfaceBottom: Color = Color(0xC204070D),
    val surfaceFallback: Color = Color(0xD40D1320),
    val borderTop: Color = Color(0x78FFFFFF)
)

val LocalExpressiveColors = compositionLocalOf { ExpressiveColors() }

/** Resolves Material Expressive / wallpaper-derived dark tonal colors blended for AMOLED glass. */
@Composable
fun rememberExpressiveColors(palette: ExpressivePalette, context: Context): ExpressiveColors {
    return remember(palette, Build.VERSION.SDK_INT) {
        when (palette) {
            ExpressivePalette.DYNAMIC -> {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    runCatching {
                        val scheme = dynamicDarkColorScheme(context)
                        ExpressiveColors(
                            primary = scheme.primary,
                            secondary = scheme.secondary,
                            tertiary = scheme.tertiary,
                            highlight = scheme.primaryContainer.copy(alpha = 0.9f),
                            surfaceTop = scheme.surfaceVariant.copy(alpha = 0.30f),
                            surfaceBody = scheme.surfaceContainer.copy(alpha = 0.62f),
                            surfaceBottom = scheme.background.copy(alpha = 0.82f),
                            surfaceFallback = scheme.surfaceContainerHigh.copy(alpha = 0.88f),
                            borderTop = scheme.primary.copy(alpha = 0.56f)
                        )
                    }.getOrElse { auroraColors() }
                } else {
                    auroraColors()
                }
            }
            ExpressivePalette.OCEAN_TEAL -> ExpressiveColors(
                primary = Color(0xFF2DD4BF),
                secondary = Color(0xFF38BDF8),
                tertiary = Color(0xFF67E8F9),
                highlight = Color(0xFF0EA5E9),
                surfaceTop = Color(0x2C38BDF8),
                surfaceBody = Color(0xB4092038),
                surfaceBottom = Color(0xCC032A36),
                surfaceFallback = Color(0xDA0B2740),
                borderTop = Color(0x7C99F6E4)
            )
            ExpressivePalette.AURORA -> auroraColors()
            ExpressivePalette.LAVENDER -> ExpressiveColors(
                primary = Color(0xFFC4B5FD),
                secondary = Color(0xFFF472B6),
                tertiary = Color(0xFF93C5FD),
                highlight = Color(0xFFA78BFA),
                surfaceTop = Color(0x2EC4B5FD),
                surfaceBody = Color(0x90120D22),
                surfaceBottom = Color(0xC4070510),
                surfaceFallback = Color(0xD4141026),
                borderTop = Color(0x80E9D5FF)
            )
            ExpressivePalette.EMERALD -> ExpressiveColors(
                primary = Color(0xFF6EE7B7),
                secondary = Color(0xFF2DD4BF),
                tertiary = Color(0xFFA7F3D0),
                highlight = Color(0xFF34D399),
                surfaceTop = Color(0x2A6EE7B7),
                surfaceBody = Color(0x90071815),
                surfaceBottom = Color(0xC4030B0A),
                surfaceFallback = Color(0xD40A1E1B),
                borderTop = Color(0x78D1FAE5)
            )
            ExpressivePalette.SUNSET -> ExpressiveColors(
                primary = Color(0xFFFCD34D),
                secondary = Color(0xFFFB7185),
                tertiary = Color(0xFFFDBA74),
                highlight = Color(0xFFF43F5E),
                surfaceTop = Color(0x2EFDBA74),
                surfaceBody = Color(0x901C0E12),
                surfaceBottom = Color(0xC40C0508),
                surfaceFallback = Color(0xD41F1115),
                borderTop = Color(0x80FDE68A)
            )
            ExpressivePalette.BERRY_ROSE -> ExpressiveColors(
                primary = Color(0xFFFDA4AF),
                secondary = Color(0xFFFB7185),
                tertiary = Color(0xFFF0ABFC),
                highlight = Color(0xFFF43F5E),
                surfaceTop = Color(0x2CFDA4AF),
                surfaceBody = Color(0x961C0B16),
                surfaceBottom = Color(0xCC0B0409),
                surfaceFallback = Color(0xD8200D1A),
                borderTop = Color(0x7CFECDD3)
            )
            ExpressivePalette.MIDNIGHT_INDIGO -> ExpressiveColors(
                primary = Color(0xFF818CF8),
                secondary = Color(0xFF38BDF8),
                tertiary = Color(0xFFA5B4FC),
                highlight = Color(0xFF6366F1),
                surfaceTop = Color(0x2E818CF8),
                surfaceBody = Color(0x960D1128),
                surfaceBottom = Color(0xCC050714),
                surfaceFallback = Color(0xD8111632),
                borderTop = Color(0x80C7D2FE)
            )
            ExpressivePalette.CYBER_LIME -> ExpressiveColors(
                primary = Color(0xFFA3E635),
                secondary = Color(0xFF22D3EE),
                tertiary = Color(0xFFD9F99D),
                highlight = Color(0xFF84CC16),
                surfaceTop = Color(0x2AA3E635),
                surfaceBody = Color(0x960B180E),
                surfaceBottom = Color(0xCC050B06),
                surfaceFallback = Color(0xD80F1E12),
                borderTop = Color(0x7CECFCCB)
            )
            ExpressivePalette.SOLAR_GOLD -> ExpressiveColors(
                primary = Color(0xFFFBBF24),
                secondary = Color(0xFFF97316),
                tertiary = Color(0xFFFDE68A),
                highlight = Color(0xFFF59E0B),
                surfaceTop = Color(0x2EFBBF24),
                surfaceBody = Color(0x961A1308),
                surfaceBottom = Color(0xCC0B0803),
                surfaceFallback = Color(0xD820180A),
                borderTop = Color(0x80FEF3C7)
            )
            ExpressivePalette.CRIMSON_NOIR -> ExpressiveColors(
                primary = Color(0xFFF43F5E),
                secondary = Color(0xFFA855F7),
                tertiary = Color(0xFFFB7185),
                highlight = Color(0xFFE11D48),
                surfaceTop = Color(0x2CF43F5E),
                surfaceBody = Color(0x981B090F),
                surfaceBottom = Color(0xCC0A0306),
                surfaceFallback = Color(0xD8220C14),
                borderTop = Color(0x7CFECDD3)
            )
            ExpressivePalette.OBSIDIAN -> ExpressiveColors(
                primary = Color(0xFFE2E8F0),
                secondary = Color(0xFF94A3B8),
                tertiary = Color(0xFFCBD5E1),
                highlight = Color(0xFF64748B),
                surfaceTop = Color(0x1EFFFFFF),
                surfaceBody = Color(0xCA090C13),
                surfaceBottom = Color(0xE0020306),
                surfaceFallback = Color(0xE60B0F17),
                borderTop = Color(0x52FFFFFF)
            )
        }
    }
}

private fun auroraColors() = ExpressiveColors(
    primary = FrostedTokens.CyanAccent,
    secondary = FrostedTokens.VioletAccent,
    tertiary = FrostedTokens.MintAccent,
    highlight = FrostedTokens.RoseAccent,
    surfaceTop = FrostedTokens.SurfaceTop,
    surfaceBody = FrostedTokens.SurfaceBody,
    surfaceBottom = FrostedTokens.SurfaceBottom,
    surfaceFallback = FrostedTokens.SurfaceFallback,
    borderTop = FrostedTokens.BorderTopBright
)

@Composable
fun ProvideExpressiveGlass(colors: ExpressiveColors, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalExpressiveColors provides colors, content = content)
}

/** Neutral tokens for translucent frosted-glass surfaces over pitch-black AMOLED backgrounds. */
object FrostedTokens {
    val PitchBlack = Color(0xFF000000)
    val CyanAccent = Color(0xFF00E5FF)
    val MintAccent = Color(0xFF64FFDA)
    val VioletAccent = Color(0xFF8B5CF6)
    val RoseAccent = Color(0xFFFF4D9D)
    val GreenAccent = Color(0xFF00E676)
    val AmberAccent = Color(0xFFFFD740)
    val RedAccent = Color(0xFFFF5252)
    val TextHigh = Color(0xFFF5F8FF)
    val TextMuted = Color(0xFF93A4BD)

    val SurfaceTop = Color(0x26FFFFFF)
    val SurfaceBody = Color(0x8A0A101C)
    val SurfaceBottom = Color(0xB804070D)
    val SurfaceFallback = Color(0xCC0D1320)

    val BorderTopBright = Color(0x70FFFFFF)
    val BorderMid = Color(0x22FFFFFF)
    val BorderBottomSoft = Color(0x18FFFFFF)

    val BackdropBlurRadius: Dp = 12.dp

    // Snappy bouncy spring physics (fast initial launch + lively controlled overshoot).
    val PressSpring = spring<Float>(
        dampingRatio = 0.50f,
        stiffness = 560f
    )
    val RevealSpring = spring<Float>(
        dampingRatio = 0.64f,
        stiffness = 430f
    )
    val BounceSwitchSpring = spring<Float>(
        dampingRatio = 0.58f,
        stiffness = 460f
    )
}

/** Detects low-memory or pre-Android 12 devices that benefit from reduced/zero live blur. */
fun isLightweightGlassRecommended(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return true
    return try {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        am?.isLowRamDevice == true
    } catch (_: Exception) {
        false
    }
}

/**
 * Single GPU-cached ambient backdrop layer rendered once behind cards (never nested).
 * Reads [driftPhaseProvider] strictly inside graphicsLayer so drifting causes ZERO Compose
 * recompositions across the entire app, keeping scrolling & tab swipes silky 120fps.
 */
@Composable
fun FrostedBackdrop(
    driftPhaseProvider: () -> Float,
    lightweight: Boolean,
    blurMode: GlassBlurMode = GlassBlurMode.SOFT,
    modifier: Modifier = Modifier
) {
    val palette = LocalExpressiveColors.current
    val effectiveBlur = if (lightweight || Build.VERSION.SDK_INT < Build.VERSION_CODES.S) 0f else blurMode.radiusDp
    val orbAlphaScale = when {
        lightweight -> 0.55f
        blurMode == GlassBlurMode.OFF -> 0.45f
        else -> 1.0f
    }

    Box(modifier = modifier.fillMaxSize().background(FrostedTokens.PitchBlack)) {
        val blurModifier = remember(effectiveBlur) {
            if (effectiveBlur > 0f) Modifier.fillMaxSize().blur(effectiveBlur.dp)
            else Modifier.fillMaxSize()
        }
        // Read driftPhase ONLY inside graphicsLayer (zero recomposition!) and outside blurred Canvas.
        Box(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer {
                    val p = if (lightweight || blurMode == GlassBlurMode.OFF) 0.5f else driftPhaseProvider()
                    translationX = (p - 0.5f) * 24f
                    translationY = (0.5f - p) * 16f
                }
        ) {
            Canvas(modifier = blurModifier) {
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to palette.primary.copy(alpha = 0.28f * orbAlphaScale),
                            0.55f to palette.primary.copy(alpha = 0.10f * orbAlphaScale),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * 0.14f, size.height * 0.08f),
                        radius = size.width * 0.72f
                    ),
                    radius = size.width * 0.72f,
                    center = Offset(size.width * 0.14f, size.height * 0.08f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to palette.secondary.copy(alpha = 0.26f * orbAlphaScale),
                            0.55f to palette.secondary.copy(alpha = 0.09f * orbAlphaScale),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * 0.90f, size.height * 0.28f),
                        radius = size.width * 0.66f
                    ),
                    radius = size.width * 0.66f,
                    center = Offset(size.width * 0.90f, size.height * 0.28f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to palette.highlight.copy(alpha = 0.15f * orbAlphaScale),
                            0.55f to palette.highlight.copy(alpha = 0.05f * orbAlphaScale),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * 0.16f, size.height * 0.68f),
                        radius = size.width * 0.58f
                    ),
                    radius = size.width * 0.58f,
                    center = Offset(size.width * 0.16f, size.height * 0.68f)
                )
                drawCircle(
                    brush = Brush.radialGradient(
                        colorStops = arrayOf(
                            0.0f to palette.tertiary.copy(alpha = 0.19f * orbAlphaScale),
                            0.55f to palette.tertiary.copy(alpha = 0.06f * orbAlphaScale),
                            1.0f to Color.Transparent
                        ),
                        center = Offset(size.width * 0.80f, size.height * 0.90f),
                        radius = size.width * 0.66f
                    ),
                    radius = size.width * 0.66f,
                    center = Offset(size.width * 0.80f, size.height * 0.90f)
                )
            }
        }
    }
}

@Composable
fun ProvideVisualSettings(settings: VisualSettingsState, content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalVisualSettings provides settings, content = content)
}

/**
 * Translucent Material Expressive card honoring CardStyleMode (Default/Accent/Gradient/Solid),
 * GradientPreset (Morphe-inspired horizontal gradient), and the Outlines toggle.
 */
@Composable
fun FrostedSurfaceCard(
    accentColor: Color = LocalExpressiveColors.current.primary,
    lightweight: Boolean = false,
    cornerRadius: Dp = 26.dp,
    revealIndex: Int = 0,
    content: @Composable ColumnScope.() -> Unit
) {
    val palette = LocalExpressiveColors.current
    val visual = LocalVisualSettings.current
    val shape = remember(cornerRadius) { RoundedCornerShape(cornerRadius) }
    val reveal = remember { Animatable(if (lightweight) 1f else 0.94f) }

    LaunchedEffect(Unit) {
        if (lightweight) {
            reveal.snapTo(1f)
        } else {
            reveal.animateTo(1f, animationSpec = FrostedTokens.RevealSpring)
        }
    }

    val fillBrush = remember(lightweight, accentColor, palette, visual.cardStyle, visual.gradientPreset) {
        when {
            lightweight -> Brush.verticalGradient(listOf(palette.surfaceFallback, Color(0xE4060911)))
            visual.cardStyle == CardStyleMode.GRADIENT -> Brush.horizontalGradient(
                colorStops = arrayOf(
                    0.0f to visual.gradientPreset.startColor,
                    0.52f to visual.gradientPreset.midColor,
                    1.0f to visual.gradientPreset.endColor
                )
            )
            visual.cardStyle == CardStyleMode.ACCENT -> Brush.horizontalGradient(
                listOf(
                    accentColor.copy(alpha = 0.30f),
                    palette.surfaceBody.copy(alpha = 0.88f)
                )
            )
            visual.cardStyle == CardStyleMode.SOLID -> Brush.verticalGradient(
                listOf(Color(0xE6101622), Color(0xEE0B1019))
            )
            else -> Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to palette.surfaceTop,
                    0.24f to palette.surfaceBody,
                    0.86f to palette.surfaceBottom,
                    1.0f to accentColor.copy(alpha = 0.13f)
                )
            )
        }
    }

    val highlightBorder = remember(accentColor, palette, visual.showOutlines, visual.cardStyle) {
        if (!visual.showOutlines) {
            Brush.verticalGradient(listOf(Color.Transparent, Color.Transparent))
        } else if (visual.cardStyle == CardStyleMode.GRADIENT) {
            Brush.verticalGradient(listOf(Color(0x48FFFFFF), accentColor.copy(alpha = 0.20f)))
        } else {
            Brush.verticalGradient(
                colorStops = arrayOf(
                    0.0f to palette.borderTop,
                    0.30f to FrostedTokens.BorderMid,
                    0.78f to accentColor.copy(alpha = 0.34f),
                    1.0f to FrostedTokens.BorderBottomSoft
                )
            )
        }
    }

    val borderModifier = if (visual.showOutlines) {
        Modifier.border(width = 1.dp, brush = highlightBorder, shape = shape)
    } else Modifier

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = reveal.value
                val s = 0.985f + 0.015f * reveal.value
                scaleX = s
                scaleY = s
            }
            .clip(shape)
            .background(fillBrush)
            .then(borderModifier)
            .padding(15.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

/** Pill button with smooth GPU-composited spring press feedback (scaleX/scaleY). */
@Composable
fun FrostedPill(
    label: String,
    accent: Color = LocalExpressiveColors.current.primary,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val visual = LocalVisualSettings.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.90f else 1f,
        animationSpec = FrostedTokens.PressSpring,
        label = "pillScale"
    )
    val shape = remember { RoundedCornerShape(50) }
    val borderBrush = remember(accent, active) {
        Brush.verticalGradient(
            listOf(
                Color(0x88FFFFFF),
                accent.copy(alpha = if (active) 0.90f else 0.38f)
            )
        )
    }

    Surface(
        color = if (active) accent.copy(alpha = 0.28f) else Color(0x20FFFFFF),
        shape = shape,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (visual.showOutlines || active) Modifier.border(1.dp, borderBrush, shape) else Modifier)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (active) accent else FrostedTokens.TextHigh,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
        )
    }
}

/** Rounded expressive frosted action button with top-lit 1dp highlight border and spring press scale. */
@Composable
fun FrostedButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val visual = LocalVisualSettings.current
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.92f else 1f,
        animationSpec = FrostedTokens.PressSpring,
        label = "btnScale"
    )
    val shape = remember { RoundedCornerShape(20.dp) }
    val borderBrush = remember {
        Brush.verticalGradient(listOf(Color(0x6CFFFFFF), Color(0x1CFFFFFF)))
    }

    Surface(
        color = Color(0x22FFFFFF),
        shape = shape,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .then(if (visual.showOutlines) Modifier.border(1.dp, borderBrush, shape) else Modifier)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 11.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = FrostedTokens.TextHigh,
                fontSize = 11.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }
}

/** Compact tinted status chip with subtle 1dp highlight edge. */
@Composable
fun FrostedStatusChip(label: String, color: Color) {
    val visual = LocalVisualSettings.current
    val shape = remember { RoundedCornerShape(50) }
    val borderBrush = remember(color) {
        Brush.verticalGradient(listOf(color.copy(alpha = 0.72f), color.copy(alpha = 0.25f)))
    }
    Surface(
        color = color.copy(alpha = 0.16f),
        shape = shape,
        modifier = if (visual.showOutlines) Modifier.border(1.dp, borderBrush, shape) else Modifier
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp)
        )
    }
}

/**
 * Material Expressive scalloped-bloom logo with sculpted cosmic G-arc and 4-point sparkle,
 * dynamically tinted by the active theme (or custom icon preview colors).
 */
@Composable
fun MaterialExpressiveLogo(
    size: Dp = 42.dp,
    bgStart: Color = LocalExpressiveColors.current.primary.copy(alpha = 0.34f),
    bgEnd: Color = LocalExpressiveColors.current.secondary.copy(alpha = 0.56f),
    accent: Color = LocalExpressiveColors.current.primary,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier.then(Modifier.padding(0.dp)).size(size)) {
        val w = this.size.width
        val h = this.size.height
        val cx = w * 0.5f
        val cy = h * 0.5f
        val r = minOf(w, h) * 0.48f

        // 8-lobe soft Material Expressive scalloped bloom path.
        val bloom = androidx.compose.ui.graphics.Path()
        val steps = 72
        for (i in 0..steps) {
            val ang = (i.toFloat() / steps) * (2.0 * kotlin.math.PI)
            val wobble = 1.0 + 0.085 * kotlin.math.cos(ang * 8.0)
            val px = cx + (r * wobble * kotlin.math.cos(ang)).toFloat()
            val py = cy + (r * wobble * kotlin.math.sin(ang)).toFloat()
            if (i == 0) bloom.moveTo(px, py) else bloom.lineTo(px, py)
        }
        bloom.close()
        drawPath(
            path = bloom,
            brush = Brush.linearGradient(
                colors = listOf(bgStart, bgEnd),
                start = Offset(0f, 0f),
                end = Offset(w, h)
            )
        )
        drawPath(
            path = bloom,
            color = Color(0x88FFFFFF),
            style = androidx.compose.ui.graphics.drawscope.Stroke(width = (r * 0.06f).coerceAtLeast(1f))
        )

        // Sculpted white G-arc
        val gStroke = (r * 0.22f).coerceAtLeast(2.4f)
        val gR = r * 0.48f
        drawArc(
            color = Color.White,
            startAngle = 315f,
            sweepAngle = -280f,
            useCenter = false,
            topLeft = Offset(cx - gR, cy - gR),
            size = androidx.compose.ui.geometry.Size(gR * 2f, gR * 2f),
            style = androidx.compose.ui.graphics.drawscope.Stroke(
                width = gStroke,
                cap = androidx.compose.ui.graphics.StrokeCap.Round
            )
        )
        drawLine(
            color = Color.White,
            start = Offset(cx + gR * 0.04f, cy + gR * 0.06f),
            end = Offset(cx + gR * 0.92f, cy + gR * 0.06f),
            strokeWidth = gStroke,
            cap = androidx.compose.ui.graphics.StrokeCap.Round
        )

        // 4-point AI star in upper-right aperture
        val sx = cx + r * 0.42f
        val sy = cy - r * 0.40f
        val sr = r * 0.26f
        val star = androidx.compose.ui.graphics.Path().apply {
            moveTo(sx, sy - sr)
            quadraticTo(sx + sr * 0.20f, sy - sr * 0.20f, sx + sr, sy)
            quadraticTo(sx + sr * 0.20f, sy + sr * 0.20f, sx, sy + sr)
            quadraticTo(sx - sr * 0.20f, sy + sr * 0.20f, sx - sr, sy)
            quadraticTo(sx - sr * 0.20f, sy - sr * 0.20f, sx, sy - sr)
            close()
        }
        drawPath(star, color = accent)
    }
}

/**
 * Floating top app bar scrim that smoothly fades in a translucent frosted blur backing
 * whenever content scrolls underneath it (zero recompositions via scrollOffsetProvider).
 */
@Composable
fun FloatingBlurredTopBarBackground(
    scrollOffsetProvider: () -> Int,
    blurEnabled: Boolean,
    lightweight: Boolean,
    modifier: Modifier = Modifier
) {
    val palette = LocalExpressiveColors.current
    val useRealBlur = blurEnabled && !lightweight && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
    Box(
        modifier = modifier
            .fillMaxWidth()
            .graphicsLayer {
                val frac = (scrollOffsetProvider() / 110f).coerceIn(0f, 1f)
                alpha = if (blurEnabled) (0.22f + 0.78f * frac) else (0.10f + 0.72f * frac)
            }
            .then(
                if (useRealBlur) Modifier.background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xE804070E),
                            palette.surfaceBody.copy(alpha = 0.88f),
                            Color(0x00000000)
                        )
                    )
                ) else Modifier.background(
                    Brush.verticalGradient(
                        listOf(
                            Color(0xF003050B),
                            Color(0xD2050811),
                            Color(0x00000000)
                        )
                    )
                )
            )
    )
}

/**
 * Silky ColorOS-style rubber-band bounce when scrolling past the top or bottom edge.
 * Updates a MutableFloatState synchronously (zero coroutine allocation per touch pixel!) and
 * reads it strictly inside graphicsLayer so scrolling stays 120fps with zero layout thrash.
 */
fun Modifier.rubberBandOverscrollVertical(maxPullPx: Float = 165f): Modifier = composed {
    val rawOffset = remember { mutableFloatStateOf(0f) }
    val reboundJob = remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val bounceSpring = remember { spring<Float>(dampingRatio = 0.52f, stiffness = 390f) }
    val connection = remember(maxPullPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val cur = rawOffset.floatValue
                if (cur != 0f && source == NestedScrollSource.UserInput) {
                    val pullingBack = (cur > 0f && available.y < 0f) || (cur < 0f && available.y > 0f)
                    if (pullingBack) {
                        reboundJob.value?.cancel()
                        val next = if (cur > 0f) (cur + available.y).coerceAtLeast(0f) else (cur + available.y).coerceAtMost(0f)
                        rawOffset.floatValue = next
                        return Offset(0f, next - cur)
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.y != 0f) {
                    reboundJob.value?.cancel()
                    val cur = rawOffset.floatValue
                    val resistance = 0.36f * (1f - (abs(cur) / maxPullPx).coerceIn(0f, 0.92f))
                    rawOffset.floatValue = (cur + available.y * resistance).coerceIn(-maxPullPx, maxPullPx)
                    return available
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                reboundJob.value?.cancel()
                val start = rawOffset.floatValue
                val hasKick = abs(available.y) > 250f && start == 0f
                if (hasKick || start != 0f) {
                    reboundJob.value = scope.launch {
                        val anim = Animatable(start)
                        if (hasKick) {
                            val kick = (available.y * 0.032f).coerceIn(-maxPullPx * 0.52f, maxPullPx * 0.52f)
                            anim.animateTo(kick, spring(dampingRatio = 0.72f, stiffness = 700f)) {
                                rawOffset.floatValue = value
                            }
                        }
                        anim.animateTo(0f, bounceSpring) {
                            rawOffset.floatValue = value
                        }
                        rawOffset.floatValue = 0f
                    }
                }
                return Velocity.Zero
            }
        }
    }
    this
        .nestedScroll(connection)
        .graphicsLayer { translationY = rawOffset.floatValue }
}

/**
 * Silky ColorOS-style rubber-band bounce for horizontal edge overscroll (e.g. HorizontalPager).
 * Zero coroutine allocations per drag pixel.
 */
fun Modifier.rubberBandOverscrollHorizontal(maxPullPx: Float = 110f): Modifier = composed {
    val rawOffset = remember { mutableFloatStateOf(0f) }
    val reboundJob = remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()
    val bounceSpring = remember { spring<Float>(dampingRatio = 0.54f, stiffness = 420f) }
    val connection = remember(maxPullPx) {
        object : NestedScrollConnection {
            override fun onPreScroll(available: Offset, source: NestedScrollSource): Offset {
                val cur = rawOffset.floatValue
                if (cur != 0f && source == NestedScrollSource.UserInput) {
                    val pullingBack = (cur > 0f && available.x < 0f) || (cur < 0f && available.x > 0f)
                    if (pullingBack) {
                        reboundJob.value?.cancel()
                        val next = if (cur > 0f) (cur + available.x).coerceAtLeast(0f) else (cur + available.x).coerceAtMost(0f)
                        rawOffset.floatValue = next
                        return Offset(next - cur, 0f)
                    }
                }
                return Offset.Zero
            }

            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput && available.x != 0f) {
                    reboundJob.value?.cancel()
                    val cur = rawOffset.floatValue
                    val resistance = 0.32f * (1f - (abs(cur) / maxPullPx).coerceIn(0f, 0.92f))
                    rawOffset.floatValue = (cur + available.x * resistance).coerceIn(-maxPullPx, maxPullPx)
                    return available
                }
                return Offset.Zero
            }

            override suspend fun onPostFling(consumed: Velocity, available: Velocity): Velocity {
                reboundJob.value?.cancel()
                val start = rawOffset.floatValue
                val hasKick = abs(available.x) > 250f && start == 0f
                if (hasKick || start != 0f) {
                    reboundJob.value = scope.launch {
                        val anim = Animatable(start)
                        if (hasKick) {
                            val kick = (available.x * 0.028f).coerceIn(-maxPullPx * 0.50f, maxPullPx * 0.50f)
                            anim.animateTo(kick, spring(dampingRatio = 0.72f, stiffness = 700f)) {
                                rawOffset.floatValue = value
                            }
                        }
                        anim.animateTo(0f, bounceSpring) {
                            rawOffset.floatValue = value
                        }
                        rawOffset.floatValue = 0f
                    }
                }
                return Velocity.Zero
            }
        }
    }
    this
        .nestedScroll(connection)
        .graphicsLayer { translationX = rawOffset.floatValue }
}

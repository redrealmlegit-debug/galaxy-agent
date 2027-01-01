package com.realm.galaxyagent

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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

    // Semi-transparent low-opacity surface tints.
    val SurfaceTop = Color(0x26FFFFFF)
    val SurfaceBody = Color(0x8A0A101C)
    val SurfaceBottom = Color(0xB804070D)
    val SurfaceFallback = Color(0xCC0D1320)

    // 1dp translucent highlight border (brighter on the top edge).
    val BorderTopBright = Color(0x70FFFFFF)
    val BorderMid = Color(0x22FFFFFF)
    val BorderBottomSoft = Color(0x18FFFFFF)

    // Moderate blur radius kept off individual cards to prevent nested blur overhead.
    val BackdropBlurRadius: Dp = 26.dp

    val PressSpring = spring<Float>(
        dampingRatio = 0.68f,
        stiffness = 460f
    )
    val RevealSpring = spring<Float>(
        dampingRatio = 0.82f,
        stiffness = 340f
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
 * Single ambient backdrop layer rendered once behind cards (never nested).
 * Uses GPU-composited translation/alpha and falls back to soft translucent tints in lightweight mode.
 */
@Composable
fun FrostedBackdrop(
    driftPhase: Float,
    lightweight: Boolean,
    modifier: Modifier = Modifier
) {
    val baseModifier = if (!lightweight && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        modifier.fillMaxSize().blur(FrostedTokens.BackdropBlurRadius)
    } else {
        modifier.fillMaxSize()
    }

    val orbAlphaScale = if (lightweight) 0.55f else 1.0f

    Box(modifier = modifier.fillMaxSize().background(FrostedTokens.PitchBlack)) {
        Canvas(
            modifier = baseModifier.graphicsLayer {
                // GPU-composited subtle drift instead of animating layout properties.
                translationX = (driftPhase - 0.5f) * 28f
                translationY = (0.5f - driftPhase) * 18f
            }
        ) {
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(FrostedTokens.CyanAccent.copy(alpha = 0.22f * orbAlphaScale), Color.Transparent),
                    center = Offset(size.width * 0.16f, size.height * 0.08f),
                    radius = size.width * 0.58f
                ),
                radius = size.width * 0.58f,
                center = Offset(size.width * 0.16f, size.height * 0.08f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(FrostedTokens.VioletAccent.copy(alpha = 0.24f * orbAlphaScale), Color.Transparent),
                    center = Offset(size.width * 0.88f, size.height * 0.30f),
                    radius = size.width * 0.54f
                ),
                radius = size.width * 0.54f,
                center = Offset(size.width * 0.88f, size.height * 0.30f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(FrostedTokens.RoseAccent.copy(alpha = 0.11f * orbAlphaScale), Color.Transparent),
                    center = Offset(size.width * 0.18f, size.height * 0.68f),
                    radius = size.width * 0.44f
                ),
                radius = size.width * 0.44f,
                center = Offset(size.width * 0.18f, size.height * 0.68f)
            )
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(FrostedTokens.MintAccent.copy(alpha = 0.13f * orbAlphaScale), Color.Transparent),
                    center = Offset(size.width * 0.80f, size.height * 0.90f),
                    radius = size.width * 0.55f
                ),
                radius = size.width * 0.55f,
                center = Offset(size.width * 0.80f, size.height * 0.90f)
            )
        }
    }
}

/**
 * Translucent frosted-glass card with a fine 1dp top-lit specular border and spring-driven
 * GPU-composited reveal motion (alpha + translationY only, no layout size thrashing).
 */
@Composable
fun FrostedSurfaceCard(
    accentColor: Color = FrostedTokens.CyanAccent,
    lightweight: Boolean = false,
    cornerRadius: Dp = 24.dp,
    revealIndex: Int = 0,
    content: @Composable ColumnScope.() -> Unit
) {
    val shape = RoundedCornerShape(cornerRadius)
    val reveal = remember { Animatable(0f) }

    LaunchedEffect(Unit) {
        if (lightweight) {
            reveal.snapTo(1f)
        } else {
            kotlinx.coroutines.delay((revealIndex * 35L).coerceAtMost(210L))
            reveal.animateTo(1f, animationSpec = FrostedTokens.RevealSpring)
        }
    }

    val fillBrush = if (lightweight) {
        Brush.verticalGradient(
            listOf(FrostedTokens.SurfaceFallback, Color(0xD9070B12))
        )
    } else {
        Brush.verticalGradient(
            colorStops = arrayOf(
                0.0f to FrostedTokens.SurfaceTop,
                0.22f to FrostedTokens.SurfaceBody,
                0.88f to FrostedTokens.SurfaceBottom,
                1.0f to accentColor.copy(alpha = 0.10f)
            )
        )
    }

    val highlightBorder = Brush.verticalGradient(
        colorStops = arrayOf(
            0.0f to FrostedTokens.BorderTopBright,
            0.35f to FrostedTokens.BorderMid,
            0.78f to accentColor.copy(alpha = 0.28f),
            1.0f to FrostedTokens.BorderBottomSoft
        )
    )

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = reveal.value
                translationY = (1f - reveal.value) * 20f
            }
            .clip(shape)
            .background(fillBrush)
            .border(width = 1.dp, brush = highlightBorder, shape = shape)
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
        content = content
    )
}

/** Pill button with smooth GPU-composited spring press feedback (scaleX/scaleY). */
@Composable
fun FrostedPill(
    label: String,
    accent: Color = FrostedTokens.CyanAccent,
    active: Boolean = false,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.94f else 1f,
        animationSpec = FrostedTokens.PressSpring,
        label = "pillScale"
    )
    val shape = RoundedCornerShape(50)
    val borderBrush = Brush.verticalGradient(
        listOf(
            Color(0x78FFFFFF),
            accent.copy(alpha = if (active) 0.85f else 0.35f)
        )
    )

    Surface(
        color = if (active) accent.copy(alpha = 0.24f) else Color(0x1CFFFFFF),
        shape = shape,
        modifier = Modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .border(1.dp, borderBrush, shape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Text(
            text = label,
            color = if (active) accent else FrostedTokens.TextHigh,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

/** Rounded frosted action button with top-lit 1dp highlight border and spring press scale. */
@Composable
fun FrostedButton(
    label: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed) 0.95f else 1f,
        animationSpec = FrostedTokens.PressSpring,
        label = "btnScale"
    )
    val shape = RoundedCornerShape(16.dp)
    val borderBrush = Brush.verticalGradient(
        listOf(Color(0x60FFFFFF), Color(0x16FFFFFF))
    )

    Surface(
        color = Color(0x1CFFFFFF),
        shape = shape,
        modifier = modifier
            .graphicsLayer {
                scaleX = scale
                scaleY = scale
            }
            .border(1.dp, borderBrush, shape)
            .clickable(interactionSource = interactionSource, indication = null, onClick = onClick)
    ) {
        Box(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
            contentAlignment = Alignment.Center
        ) {
            Text(
                text = label,
                color = FrostedTokens.TextHigh,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                maxLines = 1
            )
        }
    }
}

/** Compact tinted status chip with subtle 1dp highlight edge. */
@Composable
fun FrostedStatusChip(label: String, color: Color) {
    val shape = RoundedCornerShape(50)
    Surface(
        color = color.copy(alpha = 0.14f),
        shape = shape,
        modifier = Modifier.border(
            1.dp,
            Brush.verticalGradient(listOf(color.copy(alpha = 0.65f), color.copy(alpha = 0.25f))),
            shape
        )
    ) {
        Text(
            text = label,
            color = color,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
        )
    }
}

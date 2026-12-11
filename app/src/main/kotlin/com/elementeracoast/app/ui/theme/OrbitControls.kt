package com.elementeracoast.app.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.drawscope.Stroke
import kotlin.math.cos
import kotlin.math.sin
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.Alignment
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.IconButton
import androidx.compose.material3.LocalContentColor
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.dp

internal val orbitKeyHeight = 36.dp
internal val orbitInk = Color(0xFF203441)
internal val orbitStatusBar = Color(0xFFB7D8CF)
internal val orbitSignal = Color(0xFFED925E)
internal const val ORBIT_GEAR_PERIOD_MS = 8500
internal val orbitCream = Color(0xFFFFF5DE)
internal val orbitCase = Brush.linearGradient(listOf(Color(0xFF395564), Color(0xFF1D3443)))
internal val orbitActive: Boolean @Composable get() = LocalCoastAppearance.current.preset == CoastThemePreset.Orbit

internal fun Modifier.orbitPanel(inset: Boolean = false, display: Boolean = false, radius: androidx.compose.ui.unit.Dp = if (inset) 8.dp else 6.dp, keyColor: Color? = null): Modifier {
    val shape = RoundedCornerShape(radius)
    val colors = when {
        display -> listOf(Color(0xFF8FBDB6), Color(0xFFC8DED5), Color(0xFFB8DAD2))
        inset -> listOf(Color(0xFFE2D2B7), Color(0xFFFFF9EB), Color(0xFFFFFAEE))
        keyColor != null -> listOf(lerp(keyColor, Color.White, .12f), keyColor, lerp(keyColor, orbitInk, .22f))
        else -> listOf(orbitCream, Color(0xFFF6EACF), Color(0xFFE1CDAB))
    }
    return this.shadow(if (inset) 0.dp else 2.dp, shape)
        .background(Brush.verticalGradient(colors), shape)
        .drawWithCache {
            val rim = 1.dp.toPx()
            val edge = radius.toPx()
            val innerSize = Size((size.width - rim * 4).coerceAtLeast(0f), (size.height - rim * 4).coerceAtLeast(0f))
            onDrawBehind {
                if (innerSize.width > 0f && innerSize.height > 0f) {
                    drawRoundRect(
                        if (inset) orbitInk.copy(alpha = .16f) else Color.White.copy(alpha = .55f),
                        topLeft = Offset(rim * 2, rim * 2), size = innerSize,
                        cornerRadius = CornerRadius((edge - rim).coerceAtLeast(0f)), style = Stroke(rim)
                    )
                    if (size.width > edge * 2) drawLine(
                        if (inset) orbitInk.copy(alpha = .28f) else orbitInk.copy(alpha = .22f),
                        Offset(edge, if (inset) rim * 2 else size.height - rim * 2),
                        Offset(size.width - edge, if (inset) rim * 2 else size.height - rim * 2), rim
                    )
                }
            }
        }
        .border(1.dp, if (display) Color(0xFF526F71) else if (keyColor != null) lerp(keyColor, orbitInk, .38f) else Color(0xFFAF997B), shape)
}

@Composable
internal fun orbitPressScale(pressed: Boolean, down: Float = .945f): State<Float> = animateFloatAsState(
    if (pressed) down else 1f, tween(if (pressed) 55 else 145, easing = CubicBezierEasing(.18f,.82f,.24f,1.22f)),
    label = "Orbit key"
)

@Composable
internal fun OrbitIconButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    if (!orbitActive) { IconButton(onClick = onClick, content = content); return }
    val source = remember { MutableInteractionSource() }
    val pressed by source.collectIsPressedAsState()
    val travel by orbitKeyTravel(pressed)
    CompositionLocalProvider(LocalContentColor provides orbitInk) {
        IconButton(onClick, Modifier.size(48.dp), interactionSource = source) {
            Box(Modifier.size(orbitKeyHeight).graphicsLayer { translationY = travel.dp.toPx() }.orbitPanel(),
                contentAlignment = Alignment.Center) { content() }
        }
    }
}

/** Mechanical faces never change measured size or intercept the owning control's click. */
@Composable
internal fun orbitKeyTravel(pressed: Boolean): State<Float> = animateFloatAsState(
    if (pressed) 1.8f else 0f, tween(if (pressed) 55 else 145),
    label = "Orbit key travel"
)

internal fun orbitMessageFill(role: SnowLetterSurfaceRole, appearance: CoastAppearance): Color {
    val color = if (role == SnowLetterSurfaceRole.UserBubble) {
        appearance.userBubbleColor ?: Color(0xFFD0E2D7)
    } else Color(0xFFFFF9EB)
    return color.copy(alpha = color.alpha * appearance.messageSurfaceAlpha.coerceIn(.55f, 1f))
}

/** Cached enamel face with tiny corner fasteners, all within the original bubble bounds. */
internal fun Modifier.orbitMessageFrame(fill: Color): Modifier {
    val shape = RoundedCornerShape(12.dp)
    return background(fill, shape).drawWithCache {
        val rim = .8.dp.toPx()
        val corner = 12.dp.toPx()
        val inner = 2.dp.toPx()
        val rivet = 1.25.dp.toPx()
        val inset = 6.dp.toPx()
        val edge = orbitInk.copy(alpha = .27f * fill.alpha)
        val light = Color.White.copy(alpha = .62f * fill.alpha)
        val innerSize = Size((size.width - inner * 2).coerceAtLeast(0f), (size.height - inner * 2).coerceAtLeast(0f))
        onDrawBehind {
            if (innerSize.width > 0f && innerSize.height > 0f) {
                drawRoundRect(light, topLeft = Offset(inner, inner), size = innerSize,
                    cornerRadius = CornerRadius(corner - inner), style = Stroke(rim))
            }
            if (size.width >= 40.dp.toPx() && size.height >= 28.dp.toPx()) {
                for (x in listOf(inset, size.width - inset)) {
                    val point = Offset(x, inset)
                    drawCircle(edge, rivet, point)
                    drawLine(light, point + Offset(-rivet * .55f, rivet * .55f),
                        point + Offset(rivet * .55f, -rivet * .55f), rim)
                }
            }
        }
    }.border(.8.dp, orbitInk.copy(alpha = .30f * fill.alpha), shape)
}

/** Only the current streaming avatar gets a clock; historical rings remain static.
 * Read the angle in the layer, not in composition, so streamed message text is not
 * recomposed every frame by the decorative rotation.
 */
@Composable
internal fun OrbitGearRing(active: Boolean, modifier: Modifier = Modifier) {
    val angle = remember { Animatable(0f) }
    LaunchedEffect(active) {
        if (active && (android.os.Build.VERSION.SDK_INT < 26 || android.animation.ValueAnimator.areAnimatorsEnabled())) {
            while (true) {
                val start = angle.value % 360f
                angle.snapTo(start)
                angle.animateTo(360f, tween(
                    ((360f - start) / 360f * ORBIT_GEAR_PERIOD_MS).toInt().coerceAtLeast(1),
                    easing = LinearEasing
                ))
                angle.snapTo(0f)
            }
        } else if (angle.value != 0f) {
            if (android.os.Build.VERSION.SDK_INT >= 26 && !android.animation.ValueAnimator.areAnimatorsEnabled()) {
                angle.snapTo(0f)
            } else {
                angle.animateTo(angle.value + 12f, tween(600, easing = FastOutSlowInEasing))
            }
        }
    }
    Box(modifier.graphicsLayer { rotationZ = angle.value }.drawWithCache {
        val radius = size.minDimension / 2f
        val center = Offset(size.width / 2f, size.height / 2f)
        val path = Path()
        val points = 48
        for (i in 0 until points) {
            val radians = i * 2.0 * Math.PI / points
            val r = radius * if (i % 4 == 1 || i % 4 == 2) .96f else .83f
            val x = center.x + cos(radians).toFloat() * r
            val y = center.y + sin(radians).toFloat() * r
            if (i == 0) path.moveTo(x, y) else path.lineTo(x, y)
        }
        path.close()
        onDrawBehind {
            drawPath(path, Color(0xFFBFC9BB))
            drawPath(path, Color(0xFF667D78), style = Stroke(.65.dp.toPx()))
            drawCircle(Color(0xFFF5E6C5), radius * .79f, center)
            drawCircle(orbitInk, radius * .76f, center, style = Stroke(.8.dp.toPx()))
        }
    })
}

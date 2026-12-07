package com.elementeracoast.app.ui.theme

import androidx.compose.animation.core.CubicBezierEasing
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
internal val orbitCream = Color(0xFFFFF5DE)
internal val orbitCase = Brush.linearGradient(listOf(Color(0xFF395564), Color(0xFF1D3443)))
internal val orbitActive: Boolean @Composable get() = LocalCoastAppearance.current.preset == CoastThemePreset.Orbit

internal fun Modifier.orbitPanel(inset: Boolean = false, display: Boolean = false, radius: androidx.compose.ui.unit.Dp = if (inset) 8.dp else 6.dp): Modifier {
    val shape = RoundedCornerShape(radius)
    val colors = when {
        display -> listOf(Color(0xFF8FBDB6), Color(0xFFC8DED5), Color(0xFFB8DAD2))
        inset -> listOf(Color(0xFFE2D2B7), Color(0xFFFFF9EB), Color(0xFFFFFAEE))
        else -> listOf(orbitCream, Color(0xFFF6EACF), Color(0xFFE1CDAB))
    }
    return this.shadow(if (inset) 0.dp else 2.dp, shape)
        .background(Brush.verticalGradient(colors), shape)
        .border(1.dp, if (display) Color(0xFF526F71) else Color(0xFFAF997B), shape)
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
    val scale by orbitPressScale(pressed)
    CompositionLocalProvider(LocalContentColor provides orbitInk) {
        IconButton(onClick, Modifier.size(48.dp), interactionSource = source) {
            Box(Modifier.size(orbitKeyHeight).graphicsLayer { scaleX = scale; scaleY = scale }.orbitPanel(),
                contentAlignment = Alignment.Center) { content() }
        }
    }
}

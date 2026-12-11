package com.elementeracoast.app.ui.theme

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class OrbitMechanicalStyleTest {
    private val palette = CoastThemePreset.Orbit.palette()
    private val appearance = CoastAppearance(preset = CoastThemePreset.Orbit, palette = palette)

    @Test fun savedThemeAndMessageCustomizationArePreserved() {
        assertEquals(CoastThemePreset.Orbit, CoastThemePreset.fromStored("Orbit"))
        val custom = Color(0xCCBED4DA)
        CoastPaperMode.entries.forEach { mode ->
            val configured = appearance.copy(paperMode = mode, userBubbleColor = custom, messageSurfaceAlpha = .6f)
            assertEquals(custom.copy(alpha = custom.alpha * .6f), orbitMessageFill(SnowLetterSurfaceRole.UserBubble, configured))
            assertEquals(Color(0xFFFFF9EB).copy(alpha = .6f), orbitMessageFill(SnowLetterSurfaceRole.AssistantBubble, configured))
            assertEquals(mode, configured.paperMode)
        }
    }

    @Test fun defaultEnamelAndLcdTextAreReadable() {
        val opaque = appearance.copy(messageSurfaceAlpha = 1f)
        for (role in listOf(SnowLetterSurfaceRole.AssistantBubble, SnowLetterSurfaceRole.UserBubble)) {
            val fill = orbitMessageFill(role, opaque)
            assertTrue(contrast(palette.textPrimary, fill) >= 4.5f)
        }
        assertTrue(contrast(orbitInk, orbitStatusBar) >= 4.5f)
        assertTrue(contrast(orbitInk, orbitCream) >= 4.5f)
    }

    @Test fun opacityIsClampedToTheExistingRange() {
        assertEquals(Color(0xFFD0E2D7).copy(alpha = .55f),
            orbitMessageFill(SnowLetterSurfaceRole.UserBubble, appearance.copy(messageSurfaceAlpha = 0f)))
        assertEquals(Color(0xFFFFF9EB),
            orbitMessageFill(SnowLetterSurfaceRole.AssistantBubble, appearance.copy(messageSurfaceAlpha = 2f)))
    }

    private fun contrast(a: Color, b: Color): Float =
        (maxOf(a.luminance(), b.luminance()) + .05f) / (minOf(a.luminance(), b.luminance()) + .05f)
}

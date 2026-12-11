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
            val configured = appearance.copy(paperMode = mode, orbitUserBubbleColor = custom, userBubbleColor = Color.Red, messageSurfaceAlpha = .6f)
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

    @Test fun orbitPaletteAndBothBubbleOverridesAreIndependent() {
        assertEquals(5, OrbitPalette.entries.size)
        assertEquals(OrbitPalette.Original, OrbitPalette.fromStored("unknown"))
        assertEquals(OrbitPalette.SandGold, OrbitPalette.fromIndex(3))
        for (choice in OrbitPalette.entries) {
            val configured = appearance.copy(orbitPalette = choice, messageSurfaceAlpha = 1f, userBubbleColor = Color.Red)
            assertEquals(choice.userBubble, orbitMessageFill(SnowLetterSurfaceRole.UserBubble, configured))
            assertEquals(choice.card, orbitMessageFill(SnowLetterSurfaceRole.AssistantBubble, configured))
            assertTrue(contrast(orbitInk, choice.key) >= 4.5f)
            assertTrue(contrast(choice.caseInk, choice.housing) >= 4.5f)
            val custom = configured.copy(orbitAssistantBubbleColor = Color(0xFFEAF0F7))
            assertEquals(choice.userBubble, orbitMessageFill(SnowLetterSurfaceRole.UserBubble, custom))
            assertEquals(Color(0xFFEAF0F7), orbitMessageFill(SnowLetterSurfaceRole.AssistantBubble, custom))
        }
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

package com.rush.flashcards

import androidx.compose.ui.graphics.Color
import com.rush.flashcards.ui.theme.AlmostBlackPurple
import com.rush.flashcards.ui.theme.BurgundyLightPink
import com.rush.flashcards.ui.theme.BurgundyRose
import com.rush.flashcards.ui.theme.DarkPurple
import com.rush.flashcards.ui.theme.DarkWine
import com.rush.flashcards.ui.theme.DeepBurgundy
import com.rush.flashcards.ui.theme.DeepPurple
import com.rush.flashcards.ui.theme.MutedViolet
import com.rush.flashcards.ui.theme.RushAppTheme
import com.rush.flashcards.ui.theme.RushIconStyle
import com.rush.flashcards.ui.theme.RushLauncherIconManager
import com.rush.flashcards.ui.theme.RushThemePreferences
import com.rush.flashcards.ui.theme.colorSchemeFor
import com.rush.flashcards.ui.theme.tokensFor
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeTest {

    @Test
    fun exactPaletteHexColorsForDeepBurgundyAndMutedViolet() {
        assertEquals(Color(0xFF3A0519), DeepBurgundy)
        assertEquals(Color(0xFF670D2F), DarkWine)
        assertEquals(Color(0xFFA53860), BurgundyRose)
        assertEquals(Color(0xFFEF88AD), BurgundyLightPink)

        assertEquals(Color(0xFF635985), MutedViolet)
        assertEquals(Color(0xFF443C68), DeepPurple)
        assertEquals(Color(0xFF393053), DarkPurple)
        assertEquals(Color(0xFF181228), AlmostBlackPurple)
    }

    @Test
    fun themeKeyResolutionAndFallbacks() {
        RushAppTheme.entries.forEach { theme ->
            assertEquals(theme, RushAppTheme.fromKey(theme.key, systemDark = false))
            assertEquals(theme, RushAppTheme.fromKey(theme.key, systemDark = true))
        }
        assertEquals(RushAppTheme.PLATINUM_SLATE, RushAppTheme.fromKey("light", systemDark = true))
        assertEquals(RushAppTheme.DARK_AMETHYST, RushAppTheme.fromKey("dark", systemDark = false))
        assertEquals(RushAppTheme.DARK_GLASSY_GLOSS, RushAppTheme.fromKey("system", systemDark = false))
        assertEquals(RushAppTheme.DARK_GLASSY_GLOSS, RushAppTheme.fromKey("system", systemDark = true))
    }

    @Test
    fun glossyThemesAndUniquePerThemeIconsAndLauncherAliases() {
        assertTrue(RushAppTheme.LIGHT_GLOSSY_PINK.isGlossy)
        assertFalse(RushAppTheme.LIGHT_GLOSSY_PINK.isDark)
        assertEquals(RushIconStyle.LIGHT_GLOSSY_PINK, RushAppTheme.LIGHT_GLOSSY_PINK.iconStyle)
        assertTrue(tokensFor(RushAppTheme.LIGHT_GLOSSY_PINK).isGlossy)

        assertTrue(RushAppTheme.DARK_GLASSY_GLOSS.isGlossy)
        assertTrue(RushAppTheme.DARK_GLASSY_GLOSS.isDark)
        assertEquals(RushIconStyle.DARK_GLASSY_GLOSS, RushAppTheme.DARK_GLASSY_GLOSS.iconStyle)
        assertTrue(tokensFor(RushAppTheme.DARK_GLASSY_GLOSS).isGlossy)

        assertFalse(RushAppTheme.SOFT_APRICOT.isGlossy)
        assertFalse(RushAppTheme.DEEP_BURGUNDY.isGlossy)
        assertFalse(RushAppTheme.MUTED_VIOLET.isGlossy)

        // Every theme must map 1-to-1 to a unique RushIconStyle and launcher alias
        assertEquals(RushAppTheme.entries.size, RushIconStyle.entries.size)
        val aliases = RushAppTheme.entries.map { RushLauncherIconManager.aliasClassNameFor(it) }.toSet()
        assertEquals(RushAppTheme.entries.size, aliases.size)
        assertTrue(RushLauncherIconManager.isManifestDefaultAlias(RushAppTheme.DARK_GLASSY_GLOSS))
        assertFalse(RushLauncherIconManager.isManifestDefaultAlias(RushAppTheme.SOFT_APRICOT))
        assertFalse(RushLauncherIconManager.isManifestDefaultAlias(RushAppTheme.DARK_AMETHYST))

        // Dark Glassy Gloss enforces tiered white typography/icons with neutral smoked surfaces
        val glassScheme = colorSchemeFor(RushAppTheme.DARK_GLASSY_GLOSS)
        assertEquals(Color(0xFFFFFFFF), glassScheme.onBackground)
        assertEquals(Color(0xFFFFFFFF), glassScheme.primary)
        assertTrue(glassScheme.secondary.alpha == 1f && glassScheme.secondary.red < 1f)
        assertTrue(glassScheme.onSurfaceVariant.alpha < 1f && glassScheme.onSurfaceVariant.alpha > 0.6f)

        // All theme color schemes resolve cleanly
        RushAppTheme.entries.forEach { theme ->
            val scheme = colorSchemeFor(theme)
            val tokens = tokensFor(theme)
            assertEquals(theme.isGlossy, tokens.isGlossy)
            assertEquals(theme.isDark, tokens.isDark)
            assertTrue(tokens.backdropGradient.size >= 2)
            assertTrue(scheme.primary != Color.Unspecified)
        }
    }

    @Test
    fun darkThemesEnforceWhiteReadableTypographyAndNeutralGlassyGloss() {
        fun perceptualBrightness(c: Color): Float =
            0.2126f * c.red + 0.7152f * c.green + 0.0722f * c.blue

        RushAppTheme.entries.filter { it.isDark }.forEach { theme ->
            val scheme = colorSchemeFor(theme)
            assertEquals("${theme.key} onBackground must be white", Color.White, scheme.onBackground)
            assertEquals("${theme.key} onSurface must be white", Color.White, scheme.onSurface)
            assertTrue(
                "${theme.key} onSurfaceVariant must remain bright and readable",
                perceptualBrightness(scheme.onSurfaceVariant) > 0.45f && scheme.onSurfaceVariant.alpha >= 0.7f
            )
            assertTrue(
                "${theme.key} onSecondaryContainer must remain readable",
                perceptualBrightness(scheme.onSecondaryContainer) > 0.7f
            )
        }

        // Verify Dark Glassy Gloss contains zero violet/purple accents across palette & tokens
        val glassScheme = colorSchemeFor(RushAppTheme.DARK_GLASSY_GLOSS)
        val glassTokens = tokensFor(RushAppTheme.DARK_GLASSY_GLOSS)
        val glassColors = listOf(
            glassScheme.primary,
            glassScheme.secondary,
            glassScheme.tertiary,
            glassScheme.background,
            glassScheme.surface,
            glassScheme.surfaceVariant,
            glassTokens.surfaceTop,
            glassTokens.surfaceBottom,
            glassTokens.topBarContainer,
            glassTokens.drawerContainer
        ) + glassTokens.backdropGradient
        glassColors.forEach { c ->
            val saturationSpread = maxOf(c.red, c.green, c.blue) - minOf(c.red, c.green, c.blue)
            assertTrue(
                "Dark Glassy Gloss surface/accent should remain neutral smoked charcoal/white without violet tint: $c",
                saturationSpread <= 0.12f
            )
        }
    }

    @Test
    fun startupThemeResolutionPrefersCachedSavedThemeWithoutDefaultFlash() {
        assertEquals(
            RushAppTheme.DARK_GLASSY_GLOSS.key,
            RushThemePreferences.resolveStartupThemeKey(
                cachedMode = RushAppTheme.DARK_GLASSY_GLOSS.key,
                dbMode = RushAppTheme.SOFT_APRICOT.key
            )
        )
        assertEquals(
            RushAppTheme.DEEP_BURGUNDY.key,
            RushThemePreferences.resolveStartupThemeKey(
                cachedMode = null,
                dbMode = RushAppTheme.DEEP_BURGUNDY.key
            )
        )
        assertEquals(
            "system",
            RushThemePreferences.resolveStartupThemeKey(cachedMode = null, dbMode = null)
        )
        assertEquals(
            RushAppTheme.DARK_GLASSY_GLOSS,
            RushThemePreferences.resolveThemeForStartup(
                savedMode = RushAppTheme.DARK_GLASSY_GLOSS.key,
                systemDark = false
            )
        )
        assertEquals(
            RushAppTheme.MUTED_VIOLET,
            RushThemePreferences.resolveThemeForStartup(
                savedMode = RushAppTheme.MUTED_VIOLET.key,
                systemDark = false
            )
        )
    }
}

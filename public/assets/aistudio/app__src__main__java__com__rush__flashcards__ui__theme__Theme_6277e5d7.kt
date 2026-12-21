package com.rush.flashcards.ui.theme

import android.app.Activity
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

enum class RushIconStyle {
    SOFT_APRICOT,
    LIGHT_GLOSSY_PINK,
    PLATINUM_SLATE,
    DEEP_BURGUNDY,
    MUTED_VIOLET,
    DARK_AMETHYST,
    DARK_GLASSY_GLOSS
}

@Immutable
data class RushThemeTokens(
    val theme: RushAppTheme,
    val isDark: Boolean,
    val isGlossy: Boolean,
    val iconStyle: RushIconStyle,
    val backdropGradient: List<Color>,
    val surfaceTop: Color,
    val surfaceBottom: Color,
    val borderTop: Color,
    val borderBottom: Color,
    val sheenColor: Color,
    val topBarContainer: Color,
    val drawerContainer: Color
)

val LocalRushThemeTokens = staticCompositionLocalOf {
    tokensFor(RushAppTheme.DARK_GLASSY_GLOSS)
}

enum class RushAppTheme(
    val key: String,
    val displayName: String,
    val subtitle: String,
    val isDark: Boolean,
    val isGlossy: Boolean,
    val iconStyle: RushIconStyle,
    val paletteSwatches: List<Pair<String, Color>>
) {
    SOFT_APRICOT(
        key = "soft_apricot",
        displayName = "Soft Apricot",
        subtitle = "Warm, romantic soft pink aesthetic",
        isDark = false,
        isGlossy = false,
        iconStyle = RushIconStyle.SOFT_APRICOT,
        paletteSwatches = listOf(
            "Soft Apricot" to SoftApricot,
            "Cotton Candy" to CottonCandy,
            "Blush Rose" to BlushRose,
            "Cherry Rose" to CherryRose,
            "Crimson Violet" to CrimsonViolet
        )
    ),
    LIGHT_GLOSSY_PINK(
        key = "light_glossy_pink",
        displayName = "Light Glossy Pink",
        subtitle = "Warm apricot-inspired pearl glass finish",
        isDark = false,
        isGlossy = true,
        iconStyle = RushIconStyle.LIGHT_GLOSSY_PINK,
        paletteSwatches = listOf(
            "Warm Cream" to GlossyApricotBg,
            "Soft Apricot" to SoftApricot,
            "Glossy Rose" to GlossyPinkRose,
            "Cherry Coral" to GlossyPinkCoral,
            "Blush Glow" to GlossyApricotBlush
        )
    ),
    PLATINUM_SLATE(
        key = "platinum_slate",
        displayName = "Platinum & Slate",
        subtitle = "Clean, neutral modern grey aesthetic",
        isDark = false,
        isGlossy = false,
        iconStyle = RushIconStyle.PLATINUM_SLATE,
        paletteSwatches = listOf(
            "Bright Snow" to BrightSnow,
            "Platinum" to Platinum,
            "Alabaster Grey" to AlabasterGrey,
            "Silver Slate" to SilverSlate,
            "Gunmetal" to Gunmetal,
            "Shadow Grey" to ShadowGrey
        )
    ),
    DEEP_BURGUNDY(
        key = "deep_burgundy",
        displayName = "Deep Burgundy / Rose",
        subtitle = "Rich wine surfaces with luminous rose highlights",
        isDark = true,
        isGlossy = false,
        iconStyle = RushIconStyle.DEEP_BURGUNDY,
        paletteSwatches = listOf(
            "Deep Burgundy" to DeepBurgundy,
            "Dark Wine" to DarkWine,
            "Rose" to BurgundyRose,
            "Light Pink" to BurgundyLightPink
        )
    ),
    MUTED_VIOLET(
        key = "muted_violet",
        displayName = "Muted Violet / Dark Purple",
        subtitle = "Velvety twilight purple with balanced contrast",
        isDark = true,
        isGlossy = false,
        iconStyle = RushIconStyle.MUTED_VIOLET,
        paletteSwatches = listOf(
            "Muted Violet" to MutedViolet,
            "Deep Purple" to DeepPurple,
            "Dark Purple" to DarkPurple,
            "Almost Black Purple" to AlmostBlackPurple
        )
    ),
    DARK_AMETHYST(
        key = "dark_amethyst",
        displayName = "Dark Amethyst",
        subtitle = "Luxurious deep purple aesthetic",
        isDark = true,
        isGlossy = false,
        iconStyle = RushIconStyle.DARK_AMETHYST,
        paletteSwatches = listOf(
            "Dark Amethyst" to DarkAmethyst,
            "Deep Amethyst" to DeepAmethyst,
            "Indigo Ink" to IndigoInk,
            "Royal Violet" to RoyalViolet,
            "Magic Lilac" to MagicLilac,
            "Mauve" to Mauve
        )
    ),
    DARK_GLASSY_GLOSS(
        key = "dark_glassy_gloss",
        displayName = "Black Glossy",
        subtitle = "Official default — glossy obsidian glass and chrome silver",
        isDark = true,
        isGlossy = true,
        iconStyle = RushIconStyle.DARK_GLASSY_GLOSS,
        paletteSwatches = listOf(
            "Obsidian Base" to ObsidianGlassBg,
            "Smoked Glass" to ObsidianGlassSurface,
            "Crisp White" to ObsidianWhitePrimary,
            "Soft White" to ObsidianWhiteSoft,
            "Graphite Glass" to ObsidianGlassRaised
        )
    );

    companion object {
        fun fromKey(key: String, systemDark: Boolean): RushAppTheme {
            return when (key) {
                SOFT_APRICOT.key -> SOFT_APRICOT
                LIGHT_GLOSSY_PINK.key -> LIGHT_GLOSSY_PINK
                PLATINUM_SLATE.key, "light" -> PLATINUM_SLATE
                DEEP_BURGUNDY.key -> DEEP_BURGUNDY
                MUTED_VIOLET.key -> MUTED_VIOLET
                DARK_AMETHYST.key, "dark" -> DARK_AMETHYST
                DARK_GLASSY_GLOSS.key -> DARK_GLASSY_GLOSS
                else -> DARK_GLASSY_GLOSS
            }
        }
    }
}

private val SoftApricotColorScheme = lightColorScheme(
    primary = CherryRose,
    onPrimary = Color.White,
    primaryContainer = CottonCandy,
    onPrimaryContainer = CrimsonViolet,
    secondary = BlushRose,
    onSecondary = Color.White,
    secondaryContainer = SoftApricot,
    onSecondaryContainer = CrimsonViolet,
    tertiary = CrimsonViolet,
    onTertiary = Color.White,
    background = SoftApricotBg,
    onBackground = CrimsonViolet,
    surface = SoftApricotSurface,
    onSurface = CrimsonViolet,
    surfaceVariant = SoftApricot,
    onSurfaceVariant = Color(0xFF6B1D3B),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF8F4),
    surfaceContainer = Color(0xFFFCEADF),
    surfaceContainerHigh = SoftApricot,
    surfaceContainerHighest = Color(0xFFF7CEBC),
    outline = BlushRose,
    outlineVariant = Color(0xFFF0C3B4)
)

private val LightGlossyPinkColorScheme = lightColorScheme(
    primary = GlossyPinkCoral,
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFC7D4),
    onPrimaryContainer = CrimsonViolet,
    secondary = GlossyPinkRose,
    onSecondary = Color.White,
    secondaryContainer = GlossyPeachTint,
    onSecondaryContainer = CrimsonViolet,
    tertiary = CherryRose,
    onTertiary = Color.White,
    background = GlossyApricotBg,
    onBackground = CrimsonViolet,
    surface = Color(0xFFFFFBF8),
    onSurface = CrimsonViolet,
    surfaceVariant = Color(0xFFFDE3D8),
    onSurfaceVariant = Color(0xFF732341),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFFF7F2),
    surfaceContainer = Color(0xFFFFEBE2),
    surfaceContainerHigh = Color(0xFFFCDCD0),
    surfaceContainerHighest = Color(0xFFF8CDC0),
    outline = Color(0xFFE38CA1),
    outlineVariant = Color(0xFFF5C9D1)
)

private val PlatinumSlateColorScheme = lightColorScheme(
    primary = Gunmetal,
    onPrimary = BrightSnow,
    primaryContainer = AlabasterGrey,
    onPrimaryContainer = ShadowGrey,
    secondary = IronGrey,
    onSecondary = BrightSnow,
    secondaryContainer = Platinum,
    onSecondaryContainer = ShadowGrey,
    tertiary = SlateGrey,
    onTertiary = Color.White,
    background = BrightSnow,
    onBackground = ShadowGrey,
    surface = Color.White,
    onSurface = ShadowGrey,
    surfaceVariant = Platinum,
    onSurfaceVariant = IronGrey,
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = BrightSnow,
    surfaceContainer = Platinum,
    surfaceContainerHigh = AlabasterGrey,
    surfaceContainerHighest = PaleSlate,
    outline = SilverSlate,
    outlineVariant = PaleSlate
)

private val DeepBurgundyColorScheme = darkColorScheme(
    primary = BurgundyLightPink,
    onPrimary = DeepBurgundy,
    primaryContainer = BurgundyRose,
    onPrimaryContainer = Color.White,
    secondary = BurgundyRose,
    onSecondary = Color.White,
    secondaryContainer = DarkWine,
    onSecondaryContainer = Color(0xFFFFF2F7),
    tertiary = Color(0xFFF6B4CD),
    onTertiary = DeepBurgundy,
    background = DeepBurgundy,
    onBackground = Color.White,
    surface = DarkWine,
    onSurface = Color.White,
    surfaceVariant = Color(0xFF530824),
    onSurfaceVariant = Color(0xFFF7CCD9),
    surfaceContainerLowest = Color(0xFF280311),
    surfaceContainerLow = DeepBurgundy,
    surfaceContainer = Color(0xFF510924),
    surfaceContainerHigh = DarkWine,
    surfaceContainerHighest = Color(0xFF7D163D),
    outline = BurgundyRose,
    outlineVariant = Color(0xFF832247)
)

private val MutedVioletColorScheme = darkColorScheme(
    primary = MutedVioletHighlight,
    onPrimary = AlmostBlackPurple,
    primaryContainer = MutedViolet,
    onPrimaryContainer = Color.White,
    secondary = MutedViolet,
    onSecondary = Color.White,
    secondaryContainer = DeepPurple,
    onSecondaryContainer = Color(0xFFF4F1FC),
    tertiary = Color(0xFFC5BCE5),
    onTertiary = AlmostBlackPurple,
    background = AlmostBlackPurple,
    onBackground = Color.White,
    surface = DarkPurple,
    onSurface = Color.White,
    surfaceVariant = DeepPurple,
    onSurfaceVariant = Color(0xFFE0DAEE),
    surfaceContainerLowest = Color(0xFF110D1D),
    surfaceContainerLow = AlmostBlackPurple,
    surfaceContainer = Color(0xFF292140),
    surfaceContainerHigh = DarkPurple,
    surfaceContainerHighest = DeepPurple,
    outline = MutedViolet,
    outlineVariant = DeepPurple
)

private val DarkAmethystColorScheme = darkColorScheme(
    primary = MagicLilac,
    onPrimary = DarkAmethyst,
    primaryContainer = IndigoVelvet,
    onPrimaryContainer = Color.White,
    secondary = LavenderPurple,
    onSecondary = DarkAmethyst,
    secondaryContainer = IndigoInk,
    onSecondaryContainer = Color(0xFFF5EAFF),
    tertiary = Color(0xFFD8B4FF),
    onTertiary = DarkAmethyst,
    background = DarkAmethyst,
    onBackground = Color.White,
    surface = DeepAmethyst,
    onSurface = Color.White,
    surfaceVariant = IndigoInk,
    onSurfaceVariant = Color(0xFFEBD2FF),
    surfaceContainerLowest = Color(0xFF0A001A),
    surfaceContainerLow = DarkAmethyst,
    surfaceContainer = DeepAmethyst,
    surfaceContainerHigh = IndigoInk,
    surfaceContainerHighest = IndigoVelvet,
    outline = RoyalViolet,
    outlineVariant = IndigoVelvet
)

private val DarkGlassyGlossColorScheme = darkColorScheme(
    primary = ObsidianWhitePrimary,
    onPrimary = Color(0xFF090C11),
    primaryContainer = Color(0xFF232934),
    onPrimaryContainer = ObsidianWhitePrimary,
    secondary = ObsidianWhiteSoft,
    onSecondary = Color(0xFF0C1017),
    secondaryContainer = Color(0xFF1D222C),
    onSecondaryContainer = ObsidianWhitePrimary,
    tertiary = Color(0xFFD0D5DD),
    onTertiary = Color(0xFF0C1017),
    background = ObsidianGlassBg,
    onBackground = ObsidianWhitePrimary,
    surface = ObsidianGlassSurface,
    onSurface = ObsidianWhitePrimary,
    surfaceVariant = ObsidianGlassRaised,
    onSurfaceVariant = ObsidianWhiteMuted,
    surfaceContainerLowest = Color(0xFF05070A),
    surfaceContainerLow = Color(0xFF0D1016),
    surfaceContainer = Color(0xFF141821),
    surfaceContainerHigh = ObsidianGlassRaised,
    surfaceContainerHighest = Color(0xFF262C38),
    outline = Color(0x4DFFFFFF),
    outlineVariant = Color(0x24FFFFFF)
)

fun colorSchemeFor(theme: RushAppTheme): ColorScheme {
    return when (theme) {
        RushAppTheme.SOFT_APRICOT -> SoftApricotColorScheme
        RushAppTheme.LIGHT_GLOSSY_PINK -> LightGlossyPinkColorScheme
        RushAppTheme.PLATINUM_SLATE -> PlatinumSlateColorScheme
        RushAppTheme.DEEP_BURGUNDY -> DeepBurgundyColorScheme
        RushAppTheme.MUTED_VIOLET -> MutedVioletColorScheme
        RushAppTheme.DARK_AMETHYST -> DarkAmethystColorScheme
        RushAppTheme.DARK_GLASSY_GLOSS -> DarkGlassyGlossColorScheme
    }
}

fun tokensFor(theme: RushAppTheme): RushThemeTokens {
    return when (theme) {
        RushAppTheme.SOFT_APRICOT -> RushThemeTokens(
            theme = theme,
            isDark = false,
            isGlossy = false,
            iconStyle = theme.iconStyle,
            backdropGradient = listOf(SoftApricotBg, Color(0xFFFFEFE6), Color(0xFFFFF8F4)),
            surfaceTop = Color.White,
            surfaceBottom = Color(0xFFFFF8F4),
            borderTop = Color(0xFFF0C3B4),
            borderBottom = Color(0xFFE8B5A5),
            sheenColor = Color.Transparent,
            topBarContainer = SoftApricotBg.copy(alpha = 0.94f),
            drawerContainer = Color(0xFFFFFAF7)
        )
        RushAppTheme.LIGHT_GLOSSY_PINK -> RushThemeTokens(
            theme = theme,
            isDark = false,
            isGlossy = true,
            iconStyle = theme.iconStyle,
            backdropGradient = listOf(Color(0xFFFFFAF7), Color(0xFFFFECE3), Color(0xFFFFDFE8)),
            surfaceTop = Color(0xEDFFFFFF),
            surfaceBottom = Color(0xD9FFEBE6),
            borderTop = Color(0xFAFFFFFF),
            borderBottom = Color(0x99F2B2C2),
            sheenColor = Color(0x58FFFFFF),
            topBarContainer = Color(0xDEFFF6F2),
            drawerContainer = Color(0xF5FFF8F4)
        )
        RushAppTheme.PLATINUM_SLATE -> RushThemeTokens(
            theme = theme,
            isDark = false,
            isGlossy = false,
            iconStyle = theme.iconStyle,
            backdropGradient = listOf(BrightSnow, Platinum.copy(alpha = 0.65f), BrightSnow),
            surfaceTop = Color.White,
            surfaceBottom = Color(0xFFFAFBFD),
            borderTop = PaleSlate,
            borderBottom = SilverSlate.copy(alpha = 0.6f),
            sheenColor = Color.Transparent,
            topBarContainer = BrightSnow.copy(alpha = 0.94f),
            drawerContainer = Color.White
        )
        RushAppTheme.DEEP_BURGUNDY -> RushThemeTokens(
            theme = theme,
            isDark = true,
            isGlossy = false,
            iconStyle = theme.iconStyle,
            backdropGradient = listOf(Color(0xFF280311), DeepBurgundy, Color(0xFF4B0922)),
            surfaceTop = Color(0xFF6B0F32),
            surfaceBottom = DarkWine,
            borderTop = BurgundyLightPink.copy(alpha = 0.30f),
            borderBottom = BurgundyRose.copy(alpha = 0.45f),
            sheenColor = Color.Transparent,
            topBarContainer = DeepBurgundy.copy(alpha = 0.94f),
            drawerContainer = Color(0xFF2F0415)
        )
        RushAppTheme.MUTED_VIOLET -> RushThemeTokens(
            theme = theme,
            isDark = true,
            isGlossy = false,
            iconStyle = theme.iconStyle,
            backdropGradient = listOf(Color(0xFF110D1D), AlmostBlackPurple, Color(0xFF251E3B)),
            surfaceTop = Color(0xFF413761),
            surfaceBottom = DarkPurple,
            borderTop = MutedVioletHighlight.copy(alpha = 0.32f),
            borderBottom = MutedViolet.copy(alpha = 0.45f),
            sheenColor = Color.Transparent,
            topBarContainer = AlmostBlackPurple.copy(alpha = 0.94f),
            drawerContainer = Color(0xFF1D1631)
        )
        RushAppTheme.DARK_AMETHYST -> RushThemeTokens(
            theme = theme,
            isDark = true,
            isGlossy = false,
            iconStyle = theme.iconStyle,
            backdropGradient = listOf(Color(0xFF0A001A), DarkAmethyst, Color(0xFF1A0034)),
            surfaceTop = Color(0xFF2C0352),
            surfaceBottom = DeepAmethyst,
            borderTop = MagicLilac.copy(alpha = 0.28f),
            borderBottom = RoyalViolet.copy(alpha = 0.45f),
            sheenColor = Color.Transparent,
            topBarContainer = DarkAmethyst.copy(alpha = 0.94f),
            drawerContainer = Color(0xFF160130)
        )
        RushAppTheme.DARK_GLASSY_GLOSS -> RushThemeTokens(
            theme = theme,
            isDark = true,
            isGlossy = true,
            iconStyle = theme.iconStyle,
            backdropGradient = listOf(Color(0xFF06080C), Color(0xFF0F131B), Color(0xFF090B10)),
            surfaceTop = Color(0xD11E232D),
            surfaceBottom = Color(0xB810141C),
            borderTop = Color(0x52FFFFFF),
            borderBottom = Color(0x18FFFFFF),
            sheenColor = Color(0x18FFFFFF),
            topBarContainer = Color(0xD90A0D13),
            drawerContainer = Color(0xF20C1017)
        )
    }
}

private val RushShapes = Shapes(
    extraSmall = RoundedCornerShape(10.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp)
)

private val RushTypography = Typography(
    headlineSmall = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 24.sp,
        lineHeight = 30.sp,
        letterSpacing = (-0.3).sp
    ),
    titleLarge = TextStyle(
        fontWeight = FontWeight.Bold,
        fontSize = 21.sp,
        lineHeight = 27.sp,
        letterSpacing = (-0.2).sp
    ),
    titleMedium = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 16.sp,
        lineHeight = 22.sp
    ),
    titleSmall = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    ),
    labelLarge = TextStyle(
        fontWeight = FontWeight.SemiBold,
        fontSize = 14.sp,
        lineHeight = 20.sp
    )
)

val LocalRushEffectiveFontScale = staticCompositionLocalOf { 1.0f }

@Composable
fun RushTheme(
    themeMode: String = RushAppTheme.DARK_GLASSY_GLOSS.key,
    textScale: Float = 1.0f,
    content: @Composable () -> Unit
) {
    val systemDark = isSystemInDarkTheme()
    val resolvedTheme = RushAppTheme.fromKey(themeMode, systemDark)
    val targetScheme = colorSchemeFor(resolvedTheme)
    val tokens = tokensFor(resolvedTheme)

    val animSpec = tween<Color>(durationMillis = 260)
    val animatedBg by animateColorAsState(targetScheme.background, animSpec, label = "bg")
    val animatedSurface by animateColorAsState(targetScheme.surface, animSpec, label = "surface")
    val animatedPrimary by animateColorAsState(targetScheme.primary, animSpec, label = "primary")
    val animatedOnBg by animateColorAsState(targetScheme.onBackground, animSpec, label = "onBg")
    val animatedOnSurface by animateColorAsState(targetScheme.onSurface, animSpec, label = "onSurface")

    val colorScheme = targetScheme.copy(
        background = animatedBg,
        surface = animatedSurface,
        primary = animatedPrimary,
        onBackground = animatedOnBg,
        onSurface = animatedOnSurface
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                WindowCompat.getInsetsController(window, view).isAppearanceLightStatusBars = !resolvedTheme.isDark
            }
        }
    }

    val currentDensity = LocalDensity.current
    val clampedScale = textScale.coerceIn(0.80f, 1.40f)
    val effectiveScale = currentDensity.fontScale * clampedScale
    CompositionLocalProvider(
        LocalRushThemeTokens provides tokens,
        LocalRushEffectiveFontScale provides effectiveScale,
        LocalDensity provides Density(
            density = currentDensity.density,
            fontScale = effectiveScale
        )
    ) {
        MaterialTheme(
            colorScheme = colorScheme,
            shapes = RushShapes,
            typography = RushTypography,
            content = content
        )
    }
}

package com.rush.desktop

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

enum class DesktopThemeId(val displayName: String, val isDark: Boolean) {
    BLACK_GLOSSY("Black Glossy", true),
    SOFT_APRICOT("Soft Apricot", false),
    GLOSSY_PINK("Light Glossy Pink", false),
    PLATINUM_SLATE("Platinum & Slate", false),
    DEEP_BURGUNDY("Deep Burgundy", true),
    MUTED_VIOLET("Muted Violet", true),
    DARK_AMETHYST("Dark Amethyst", true)
}

fun desktopColorScheme(id: DesktopThemeId): ColorScheme = when (id) {
    DesktopThemeId.BLACK_GLOSSY -> darkColorScheme(
        primary = Color(0xFFFFFFFF),
        onPrimary = Color(0xFF0A0C10),
        secondary = Color(0xFFCBD5E1),
        background = Color(0xFF050608),
        surface = Color(0xFF0E1117),
        surfaceVariant = Color(0xFF1A1F2A),
        onBackground = Color(0xFFFFFFFF),
        onSurface = Color(0xFFF3F4F6),
        onSurfaceVariant = Color(0xFF9CA3AF),
        outlineVariant = Color(0xFF2A3140),
        error = Color(0xFFEF4444)
    )
    DesktopThemeId.SOFT_APRICOT -> lightColorScheme(
        primary = Color(0xFFA53860),
        onPrimary = Color.White,
        secondary = Color(0xFFDA627D),
        background = Color(0xFFFFF6F0),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFF9E6DC),
        onBackground = Color(0xFF450920),
        onSurface = Color(0xFF450920),
        onSurfaceVariant = Color(0xFF7A4050)
    )
    DesktopThemeId.GLOSSY_PINK -> lightColorScheme(
        primary = Color(0xFFC8466E),
        onPrimary = Color.White,
        secondary = Color(0xFFE57891),
        background = Color(0xFFFFF4EE),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFFEE1D4),
        onBackground = Color(0xFF3E1020),
        onSurface = Color(0xFF3E1020),
        onSurfaceVariant = Color(0xFF7D4B5A)
    )
    DesktopThemeId.PLATINUM_SLATE -> lightColorScheme(
        primary = Color(0xFF343A40),
        onPrimary = Color.White,
        secondary = Color(0xFF6C757D),
        background = Color(0xFFF8F9FA),
        surface = Color(0xFFFFFFFF),
        surfaceVariant = Color(0xFFE9ECEF),
        onBackground = Color(0xFF212529),
        onSurface = Color(0xFF212529),
        onSurfaceVariant = Color(0xFF495057)
    )
    DesktopThemeId.DEEP_BURGUNDY -> darkColorScheme(
        primary = Color(0xFFEF88AD),
        onPrimary = Color(0xFF3A0519),
        secondary = Color(0xFFA53860),
        background = Color(0xFF210410),
        surface = Color(0xFF3A0519),
        surfaceVariant = Color(0xFF4E0C25),
        onBackground = Color(0xFFFFF0F5),
        onSurface = Color(0xFFFFF0F5),
        onSurfaceVariant = Color(0xFFD9A6BA)
    )
    DesktopThemeId.MUTED_VIOLET -> darkColorScheme(
        primary = Color(0xFFA99FD0),
        onPrimary = Color(0xFF181228),
        secondary = Color(0xFF635985),
        background = Color(0xFF181228),
        surface = Color(0xFF261E3C),
        surfaceVariant = Color(0xFF393053),
        onBackground = Color(0xFFEEEAF8),
        onSurface = Color(0xFFEEEAF8),
        onSurfaceVariant = Color(0xFFB5ACCE)
    )
    DesktopThemeId.DARK_AMETHYST -> darkColorScheme(
        primary = Color(0xFFC77DFF),
        onPrimary = Color(0xFF100028),
        secondary = Color(0xFF9D4EDD),
        background = Color(0xFF100028),
        surface = Color(0xFF1C0536),
        surfaceVariant = Color(0xFF2E0B52),
        onBackground = Color(0xFFF5EBFF),
        onSurface = Color(0xFFF5EBFF),
        onSurfaceVariant = Color(0xFFC4A3E0)
    )
}

@Composable
fun RushDesktopTheme(themeId: DesktopThemeId, content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = desktopColorScheme(themeId),
        content = content
    )
}

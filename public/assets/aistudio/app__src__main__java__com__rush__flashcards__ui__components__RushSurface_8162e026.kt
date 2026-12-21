package com.rush.flashcards.ui.components

import android.app.ActivityManager
import android.content.Context
import android.graphics.BitmapFactory
import android.os.Build
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rush.flashcards.R
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import com.rush.flashcards.ui.theme.RushAppTheme
import com.rush.flashcards.ui.theme.RushIconStyle
import com.rush.flashcards.ui.theme.RushThemeTokens
import com.rush.flashcards.ui.theme.tokensFor

private object RushApkgIconBitmapCache {
    @Volatile
    private var cached: ImageBitmap? = null
    @Volatile
    private var attempted: Boolean = false

    fun get(context: Context): ImageBitmap? {
        cached?.let { return it }
        if (attempted) return null
        return synchronized(this) {
            cached?.let { return it }
            if (attempted) return null
            attempted = true
            runCatching {
                context.applicationContext.assets.open("rush_apkg_icon.webp").use { stream ->
                    BitmapFactory.decodeStream(stream)?.asImageBitmap()
                }
            }.getOrNull().also { cached = it }
        }
    }
}

@Composable
fun rememberIsLowRamDevice(): Boolean {
    val context = LocalContext.current
    return remember(context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.Q) {
            true
        } else {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            activityManager?.isLowRamDevice == true
        }
    }
}

/**
 * Dynamically themed RUSH app icon backed by the official vector drawables
 * (`drawable-anydpi-v26/ic_rush_icon_*.xml`), defaulting to Black Glossy.
 */
@Composable
fun RushBrandIcon(
    themeOverride: RushAppTheme? = null,
    size: Dp = 40.dp,
    modifier: Modifier = Modifier
) {
    val activeTokens = LocalRushThemeTokens.current
    val resolvedTheme = themeOverride ?: activeTokens.theme
    val resolvedStyle = resolvedTheme.iconStyle
    val iconRes = when (resolvedStyle) {
        RushIconStyle.SOFT_APRICOT -> R.drawable.ic_rush_icon_soft_apricot
        RushIconStyle.LIGHT_GLOSSY_PINK -> R.drawable.ic_rush_icon_light_glossy_pink
        RushIconStyle.PLATINUM_SLATE -> R.drawable.ic_rush_icon_platinum_slate
        RushIconStyle.DEEP_BURGUNDY -> R.drawable.ic_rush_icon_deep_burgundy
        RushIconStyle.MUTED_VIOLET -> R.drawable.ic_rush_icon_muted_violet
        RushIconStyle.DARK_AMETHYST -> R.drawable.ic_rush_icon_dark_amethyst
        RushIconStyle.DARK_GLASSY_GLOSS -> R.drawable.ic_rush_icon_dark_glassy_gloss
    }
    val shape = RoundedCornerShape((size.value * 0.22f).dp)

    Image(
        painter = painterResource(id = iconRes),
        contentDescription = "${resolvedTheme.displayName} app icon",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(shape)
    )
}

/**
 * Renders the official Black Glossy `.rush` archive icon vector (`ic_rush_file_icon.xml`)
 * matching the default Black Glossy RUSH launcher artwork.
 */
@Composable
fun RushFileIconBadge(
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    val shape = RoundedCornerShape((size.value * 0.22f).dp)
    Image(
        painter = painterResource(id = R.drawable.ic_rush_file_icon),
        contentDescription = "RUSH native file icon",
        contentScale = ContentScale.Crop,
        modifier = modifier
            .size(size)
            .clip(shape)
            .border(
                width = 0.75.dp,
                brush = Brush.verticalGradient(
                    colors = listOf(
                        Color.White.copy(alpha = 0.34f),
                        Color.White.copy(alpha = 0.08f)
                    )
                ),
                shape = shape
            )
    )
}

/**
 * Renders the dedicated dark glossy glass RUSH APKG compatibility icon (`rush_apkg_icon.webp`)
 * with a crisp specular rim highlight across legacy `.apkg` listings.
 */
@Composable
fun RushApkgIconBadge(
    size: Dp = 32.dp,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val imageBitmap = remember(context) { RushApkgIconBitmapCache.get(context) }
    val shape = RoundedCornerShape((size.value * 0.22f).dp)
    if (imageBitmap != null) {
        Image(
            bitmap = imageBitmap,
            contentDescription = "RUSH APKG file icon",
            contentScale = ContentScale.Crop,
            filterQuality = FilterQuality.High,
            modifier = modifier
                .size(size)
                .clip(shape)
                .border(
                    width = 0.75.dp,
                    brush = Brush.verticalGradient(
                        colors = listOf(
                            Color.White.copy(alpha = 0.34f),
                            Color.White.copy(alpha = 0.08f)
                        )
                    ),
                    shape = shape
                )
        )
    } else {
        RushFileIconBadge(size = size, modifier = modifier)
    }
}

/**
 * Full-screen ambient backdrop honoring flat and glossy theme gradients.
 */
@Composable
fun RushAmbientBackdrop(
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalRushThemeTokens.current
    val backdropBrush = remember(tokens.backdropGradient) {
        Brush.verticalGradient(colors = tokens.backdropGradient)
    }
    val glowColor = if (tokens.isDark) {
        Color.White.copy(alpha = 0.055f)
    } else {
        Color(0xFFFFB6C8).copy(alpha = 0.16f)
    }
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(brush = backdropBrush)
            .then(
                if (tokens.isGlossy) {
                    Modifier.drawWithCache {
                        val center = Offset(size.width * 0.88f, size.height * 0.12f)
                        val radius = size.width * 0.85f
                        val radialBrush = Brush.radialGradient(
                            colors = listOf(glowColor, Color.Transparent),
                            center = center,
                            radius = radius
                        )
                        onDrawBehind {
                            drawCircle(
                                brush = radialBrush,
                                center = center,
                                radius = radius
                            )
                        }
                    }
                } else {
                    Modifier
                }
            )
    ) {
        CompositionLocalProvider(
            LocalContentColor provides MaterialTheme.colorScheme.onBackground
        ) {
            content()
        }
    }
}

/**
 * Theme-adaptive card surface: translucent layered glass with specular rim on glossy themes,
 * and refined elevated Material 3 surface with subtle border on flat themes.
 */
@Composable
fun RushModernCard(
    modifier: Modifier = Modifier,
    tokensOverride: RushThemeTokens? = null,
    shape: Shape = RoundedCornerShape(18.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val tokens = tokensOverride ?: LocalRushThemeTokens.current
    val isLowRam = rememberIsLowRamDevice()
    val resolvedContentColor = if (tokensOverride != null) {
        if (tokensOverride.isDark) Color.White else MaterialTheme.colorScheme.onSurface
    } else {
        MaterialTheme.colorScheme.onSurface
    }
    if (tokens.isGlossy) {
        val fillBrush = remember(tokens.surfaceTop, tokens.surfaceBottom) {
            Brush.verticalGradient(colors = listOf(tokens.surfaceTop, tokens.surfaceBottom))
        }
        val borderBrush = remember(tokens.borderTop, tokens.borderBottom) {
            Brush.verticalGradient(colors = listOf(tokens.borderTop, tokens.borderBottom))
        }
        val baseModifier = modifier
            .clip(shape)
            .background(brush = fillBrush)
        val glossyModifier = if (isLowRam) {
            baseModifier
        } else {
            val sheenColor = tokens.sheenColor
            baseModifier.drawWithCache {
                val sheenBrush = Brush.verticalGradient(
                    colors = listOf(sheenColor, Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.45f
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(brush = sheenBrush)
                }
            }
        }
        Box(
            modifier = glossyModifier
                .border(
                    width = 1.dp,
                    brush = borderBrush,
                    shape = shape
                )
        ) {
            CompositionLocalProvider(LocalContentColor provides resolvedContentColor) {
                Column(modifier = Modifier.fillMaxWidth(), content = content)
            }
        }
    } else {
        ElevatedCard(
            shape = shape,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surface,
                contentColor = resolvedContentColor
            ),
            elevation = CardDefaults.elevatedCardElevation(defaultElevation = 2.dp),
            modifier = modifier.border(
                BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
                shape = shape
            )
        ) {
            CompositionLocalProvider(LocalContentColor provides resolvedContentColor) {
                content()
            }
        }
    }
}

/**
 * Nested rounded surface for inner metric boxes, battery-health tiles, recommendation rows,
 * and option cards so every inner container inherits glass highlights and legible typography.
 */
@Composable
fun RushGlassSubSurface(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(14.dp),
    highlighted: Boolean = false,
    content: @Composable BoxScope.() -> Unit
) {
    val tokens = LocalRushThemeTokens.current
    val isLowRam = rememberIsLowRamDevice()
    if (tokens.isGlossy) {
        val topFill = if (tokens.isDark) {
            if (highlighted) Color(0x40FFFFFF) else Color(0x21FFFFFF)
        } else {
            if (highlighted) Color(0xF5FFFFFF) else Color(0xC8FFFFFF)
        }
        val bottomFill = if (tokens.isDark) {
            if (highlighted) Color(0x1EFFFFFF) else Color(0x0DFFFFFF)
        } else {
            if (highlighted) Color(0xE0FFDCE6) else Color(0x9EFFE9E2)
        }
        val borderTop = if (highlighted) {
            if (tokens.isDark) Color(0xB8FFFFFF) else MaterialTheme.colorScheme.primary.copy(alpha = 0.85f)
        } else {
            tokens.borderTop.copy(alpha = if (tokens.isDark) 0.55f else 0.90f)
        }
        val borderBottom = if (highlighted) {
            if (tokens.isDark) Color(0x52FFFFFF) else MaterialTheme.colorScheme.primary.copy(alpha = 0.45f)
        } else {
            tokens.borderBottom.copy(alpha = if (tokens.isDark) 0.35f else 0.75f)
        }
        val fillBrush = remember(topFill, bottomFill) {
            Brush.verticalGradient(colors = listOf(topFill, bottomFill))
        }
        val borderBrush = remember(borderTop, borderBottom) {
            Brush.verticalGradient(colors = listOf(borderTop, borderBottom))
        }
        val baseSubModifier = modifier
            .clip(shape)
            .background(brush = fillBrush)
        val sheenSubModifier = if (isLowRam) {
            baseSubModifier
        } else {
            val sheenColor = Color.White.copy(alpha = if (tokens.isDark) 0.07f else 0.35f)
            baseSubModifier.drawWithCache {
                val sheenBrush = Brush.verticalGradient(
                    colors = listOf(sheenColor, Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.42f
                )
                onDrawWithContent {
                    drawContent()
                    drawRect(brush = sheenBrush)
                }
            }
        }
        Box(
            modifier = sheenSubModifier
                .border(
                    width = if (highlighted) 1.5.dp else 1.dp,
                    brush = borderBrush,
                    shape = shape
                )
        ) {
            CompositionLocalProvider(LocalContentColor provides MaterialTheme.colorScheme.onSurface) {
                content()
            }
        }
    } else {
        Surface(
            shape = shape,
            color = if (highlighted) {
                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
            } else {
                MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
            },
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(
                width = if (highlighted) 1.5.dp else 0.75.dp,
                color = if (highlighted) {
                    MaterialTheme.colorScheme.primary.copy(alpha = 0.8f)
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)
                }
            ),
            modifier = modifier
        ) {
            Box(content = content)
        }
    }
}

fun Modifier.rushGlassSurface(
    tokens: RushThemeTokens,
    shape: Shape = RoundedCornerShape(18.dp)
): Modifier = if (tokens.isGlossy) {
    this
        .clip(shape)
        .background(
            brush = Brush.verticalGradient(
                colors = listOf(tokens.surfaceTop, tokens.surfaceBottom)
            )
        )
        .drawWithContent {
            drawContent()
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(tokens.sheenColor, Color.Transparent),
                    startY = 0f,
                    endY = size.height * 0.45f
                )
            )
        }
        .border(
            width = 1.dp,
            brush = Brush.verticalGradient(
                colors = listOf(tokens.borderTop, tokens.borderBottom)
            ),
            shape = shape
        )
} else {
    this
}

fun previewTokensFor(theme: RushAppTheme): RushThemeTokens = tokensFor(theme)

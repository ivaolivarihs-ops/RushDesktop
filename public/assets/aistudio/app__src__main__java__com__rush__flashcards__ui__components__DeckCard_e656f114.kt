package com.rush.flashcards.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Block
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.theme.LocalRushThemeTokens

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompactDeckCounters(
    newCards: Int,
    learningCards: Int,
    reviewCards: Int,
    modifier: Modifier = Modifier
) {
    val tokens = LocalRushThemeTokens.current
    val newTint = if (tokens.isDark) Color(0xFF7BB8FF) else Color(0xFF1D4ED8)
    val learningTint = if (tokens.isDark) Color(0xFFF6CE5B) else CramColors.Moderate
    val reviewTint = if (tokens.isDark) Color(0xFF66E2A0) else CramColors.Easy
    val separatorTint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.72f)
    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
    ) {
        Text(
            text = newCards.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = newTint
        )
        Text(
            text = "/",
            style = MaterialTheme.typography.labelSmall,
            color = separatorTint
        )
        Text(
            text = learningCards.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = learningTint
        )
        Text(
            text = "/",
            style = MaterialTheme.typography.labelSmall,
            color = separatorTint
        )
        Text(
            text = reviewCards.toString(),
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.Bold,
            color = reviewTint
        )
    }
}

@OptIn(ExperimentalFoundationApi::class, ExperimentalLayoutApi::class)
@Composable
fun DeckCard(
    item: DeckWithStats,
    onOpenDeck: () -> Unit,
    onStudyDeck: () -> Unit = onOpenDeck,
    onToggleFavorite: () -> Unit,
    onEditDeck: (() -> Unit)? = null,
    onMoveDeck: (() -> Unit)? = null,
    onDeleteDeck: (() -> Unit)? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    isMoveBlocked: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val progress = DeckOrganizer.completionPercent(item.totalCards, item.knownCards)
    val fontScale = LocalDensity.current.fontScale
    val ringSize = (48f * fontScale.coerceIn(1f, 1.45f)).dp
    val resolvedCategoryPath = remember(item.programName, item.courseName, item.topicName, item.categoryName) {
        listOfNotNull(
            item.programName?.trim()?.takeIf { it.isNotEmpty() },
            item.courseName?.trim()?.takeIf { it.isNotEmpty() },
            item.topicName?.trim()?.takeIf { it.isNotEmpty() }
        ).distinct().takeIf { it.isNotEmpty() }?.joinToString(" › ")
            ?: item.categoryName?.trim()?.takeIf { it.isNotEmpty() }
    }
    var menuExpanded by remember { mutableStateOf(false) }
    val cardShape = RoundedCornerShape(18.dp)
    val tokens = LocalRushThemeTokens.current
    val trackColor = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }

    val primaryTint = MaterialTheme.colorScheme.primary
    val onPrimaryTint = MaterialTheme.colorScheme.onPrimary
    val unselectedBadgeBorder = MaterialTheme.colorScheme.outline

    Box(modifier = modifier.fillMaxWidth()) {
        RushModernCard(
            shape = cardShape,
            modifier = Modifier
                .fillMaxWidth()
                .alpha(if (isMoveBlocked) 0.45f else 1f)
                .clip(cardShape)
                .drawWithContent {
                    drawContent()
                    if (isSelected) {
                        val radiusPx = 18.dp.toPx()
                        val strokePx = 2.dp.toPx()
                        val half = strokePx / 2f
                        drawRoundRect(
                            color = primaryTint.copy(alpha = 0.10f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                        drawRoundRect(
                            color = primaryTint,
                            topLeft = Offset(half, half),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = strokePx)
                        )
                    }
                }
                .combinedClickable(
                    enabled = !isMoveBlocked,
                    onClick = {
                        if (isSelectionMode) onLongPress?.invoke() else onOpenDeck()
                    },
                    onLongClick = if (isMoveBlocked) null else onLongPress
                )
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp)
            ) {
            if (fontScale >= 1.7f) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.widthIn(min = 52.dp)
                ) {
                    CircularProgressIndicator(
                        progress = { progress / 100f },
                        strokeWidth = 4.dp,
                        trackColor = trackColor,
                        modifier = Modifier.size(36.dp)
                    )
                    Text(
                        text = "$progress%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            } else {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier.size(ringSize)
                ) {
                    CircularProgressIndicator(
                        progress = { progress / 100f },
                        strokeWidth = 4.dp,
                        trackColor = trackColor,
                        modifier = Modifier.fillMaxSize()
                    )
                    Text(
                        text = "$progress%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(4.dp),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    if (isMoveBlocked) {
                        Icon(
                            Icons.Rounded.Block,
                            contentDescription = "Moving item",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp).size(16.dp)
                        )
                    } else if (item.deck.isMainDeck) {
                        Icon(
                            Icons.Rounded.Folder,
                            contentDescription = "Main Deck",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(top = 2.dp).size(16.dp)
                        )
                    }
                    Text(
                        text = item.deck.title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                }

                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    if (item.deck.isMainDeck || item.subdeckCount > 0) {
                        Surface(
                            color = if (tokens.isGlossy && tokens.isDark) Color(0x26FFFFFF) else MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp),
                            border = if (tokens.isGlossy) BorderStroke(0.75.dp, tokens.borderTop.copy(alpha = 0.55f)) else null
                        ) {
                            Text(
                                text = "${item.subdeckCount} Subdeck${if (item.subdeckCount == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (tokens.isGlossy && tokens.isDark) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                    Text(
                        text = "${item.totalCards} Card${if (item.totalCards == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!resolvedCategoryPath.isNullOrBlank()) {
                        Text(
                            text = "• $resolvedCategoryPath",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                if (item.totalCards > 0) {
                    CompactDeckCounters(
                        newCards = item.newCards,
                        learningCards = item.learningCards,
                        reviewCards = item.reviewCards
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggleFavorite, enabled = !isMoveBlocked) {
                    Icon(
                        imageVector = if (item.deck.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                        contentDescription = "Favorite Deck",
                        tint = if (item.deck.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (!isMoveBlocked && (onEditDeck != null || onDeleteDeck != null || onMoveDeck != null)) {
                    Box {
                        IconButton(onClick = { menuExpanded = true }) {
                            Icon(
                                Icons.Rounded.MoreVert,
                                contentDescription = "Deck Options",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                            onEditDeck?.let {
                                DropdownMenuItem(
                                    text = { Text("Edit") },
                                    onClick = { menuExpanded = false; it() }
                                )
                            }
                            onMoveDeck?.let {
                                DropdownMenuItem(
                                    text = { Text("Move") },
                                    onClick = { menuExpanded = false; it() }
                                )
                            }
                            onDeleteDeck?.let {
                                DropdownMenuItem(
                                    text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                    onClick = { menuExpanded = false; it() }
                                )
                            }
                        }
                    }
                }
            }
            }
        }
        if (isSelectionMode) {
            DeckSelectionBadge(
                isSelected = isSelected,
                primaryColor = primaryTint,
                onPrimaryColor = onPrimaryTint,
                outlineColor = unselectedBadgeBorder,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            )
        }
    }
}

@Composable
private fun DeckSelectionBadge(
    isSelected: Boolean,
    primaryColor: Color,
    onPrimaryColor: Color,
    outlineColor: Color,
    modifier: Modifier = Modifier
) {
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .size(20.dp)
            .clip(CircleShape)
            .background(if (isSelected) primaryColor else Color.Black.copy(alpha = 0.28f))
            .border(
                width = 1.5.dp,
                color = if (isSelected) primaryColor else outlineColor.copy(alpha = 0.85f),
                shape = CircleShape
            )
    ) {
        if (isSelected) {
            Icon(
                imageVector = Icons.Rounded.Check,
                contentDescription = "Selected",
                tint = onPrimaryColor,
                modifier = Modifier.size(13.dp)
            )
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun MainDeckGridTile(
    item: DeckWithStats,
    onOpenDeck: () -> Unit,
    onStudyDeck: () -> Unit = onOpenDeck,
    onToggleFavorite: () -> Unit,
    onEditDeck: (() -> Unit)? = null,
    onMoveDeck: (() -> Unit)? = null,
    onDeleteDeck: (() -> Unit)? = null,
    isSelectionMode: Boolean = false,
    isSelected: Boolean = false,
    isMoveBlocked: Boolean = false,
    onLongPress: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val progress = DeckOrganizer.completionPercent(item.totalCards, item.knownCards)
    val fontScale = LocalDensity.current.fontScale
    val ringSize = (44f * fontScale.coerceIn(1f, 1.45f)).dp
    var menuExpanded by remember { mutableStateOf(false) }
    val tileShape = RoundedCornerShape(18.dp)
    val tokens = LocalRushThemeTokens.current
    val trackColor = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }

    val primaryTint = MaterialTheme.colorScheme.primary
    val onPrimaryTint = MaterialTheme.colorScheme.onPrimary
    val unselectedBadgeBorder = MaterialTheme.colorScheme.outline

    Box(modifier = modifier) {
        RushModernCard(
            shape = tileShape,
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 128.dp)
                .alpha(if (isMoveBlocked) 0.45f else 1f)
                .clip(tileShape)
                .drawWithContent {
                    drawContent()
                    if (isSelected) {
                        val radiusPx = 18.dp.toPx()
                        val strokePx = 2.dp.toPx()
                        val half = strokePx / 2f
                        drawRoundRect(
                            color = primaryTint.copy(alpha = 0.10f),
                            cornerRadius = CornerRadius(radiusPx, radiusPx)
                        )
                        drawRoundRect(
                            color = primaryTint,
                            topLeft = Offset(half, half),
                            size = Size(size.width - strokePx, size.height - strokePx),
                            cornerRadius = CornerRadius(radiusPx, radiusPx),
                            style = Stroke(width = strokePx)
                        )
                    }
                }
                .combinedClickable(
                    enabled = !isMoveBlocked,
                    onClick = {
                        if (isSelectionMode) onLongPress?.invoke() else onOpenDeck()
                    },
                    onLongClick = if (isMoveBlocked) null else onLongPress
                )
        ) {
            Column(
                verticalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                    if (isMoveBlocked) {
                        Icon(
                            imageVector = Icons.Rounded.Block,
                            contentDescription = "Moving item",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    } else if (item.deck.isMainDeck || item.subdeckCount > 0) {
                        Surface(
                            color = if (tokens.isGlossy && tokens.isDark) Color(0x26FFFFFF) else MaterialTheme.colorScheme.secondaryContainer,
                            shape = RoundedCornerShape(6.dp),
                            border = if (tokens.isGlossy) BorderStroke(0.75.dp, tokens.borderTop.copy(alpha = 0.55f)) else null
                        ) {
                            Text(
                                text = "${item.subdeckCount} Subdeck${if (item.subdeckCount == 1) "" else "s"}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (tokens.isGlossy && tokens.isDark) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.Folder,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }

                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = onToggleFavorite,
                        enabled = !isMoveBlocked,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            imageVector = if (item.deck.isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                            contentDescription = "Favorite Deck",
                            tint = if (item.deck.isFavorite) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    if (!isMoveBlocked && (onEditDeck != null || onMoveDeck != null || onDeleteDeck != null)) {
                        Box {
                            IconButton(
                                onClick = { menuExpanded = true },
                                modifier = Modifier.size(44.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.MoreVert,
                                    contentDescription = "Deck Options",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                            DropdownMenu(expanded = menuExpanded, onDismissRequest = { menuExpanded = false }) {
                                onEditDeck?.let {
                                    DropdownMenuItem(
                                        text = { Text("Edit") },
                                        onClick = { menuExpanded = false; it() }
                                    )
                                }
                                onMoveDeck?.let {
                                    DropdownMenuItem(
                                        text = { Text("Move") },
                                        onClick = { menuExpanded = false; it() }
                                    )
                                }
                                onDeleteDeck?.let {
                                    DropdownMenuItem(
                                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                        onClick = { menuExpanded = false; it() }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = item.deck.title,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 3,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = "${item.totalCards} Card${if (item.totalCards == 1) "" else "s"}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (item.totalCards > 0) {
                        CompactDeckCounters(
                            newCards = item.newCards,
                            learningCards = item.learningCards,
                            reviewCards = item.reviewCards
                        )
                    }
                }

                if (fontScale >= 1.7f) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        CircularProgressIndicator(
                            progress = { progress / 100f },
                            strokeWidth = 3.5.dp,
                            trackColor = trackColor,
                            modifier = Modifier.size(34.dp)
                        )
                        Text(
                            text = "$progress%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                } else {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.size(ringSize)
                    ) {
                        CircularProgressIndicator(
                            progress = { progress / 100f },
                            strokeWidth = 3.5.dp,
                            trackColor = trackColor,
                            modifier = Modifier.fillMaxSize()
                        )
                        Text(
                            text = "$progress%",
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
            }
        }
        if (isSelectionMode) {
            DeckSelectionBadge(
                isSelected = isSelected,
                primaryColor = primaryTint,
                onPrimaryColor = onPrimaryTint,
                outlineColor = unselectedBadgeBorder,
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .padding(6.dp)
            )
        }
    }
}

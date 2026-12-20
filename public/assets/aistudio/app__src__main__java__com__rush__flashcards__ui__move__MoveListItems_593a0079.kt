package com.rush.flashcards.ui.move

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.DragHandle
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SelectableDeckRow(
    deckId: Long,
    title: String,
    subtitle: String,
    isSelected: Boolean,
    isMoveModeActive: Boolean,
    isForbiddenDestination: Boolean,
    onNavigateIntoDeck: (Long) -> Unit,
    onToggleSelect: (Long) -> Unit,
    dragHandleModifier: Modifier = Modifier,
    modifier: Modifier = Modifier
) {
    val rowAlpha = if (isMoveModeActive && isForbiddenDestination && !isSelected) 0.55f else 1f
    val borderColor = if (isSelected) MoveGlowRed else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (isSelected) {
        MoveGlowRed.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .alpha(rowAlpha)
            .combinedClickable(
                onClick = {
                    if (!isMoveModeActive || !isForbiddenDestination) {
                        onNavigateIntoDeck(deckId)
                    }
                },
                onLongClick = { onToggleSelect(deckId) }
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isMoveModeActive) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect(deckId) },
                    colors = CheckboxDefaults.colors(checkedColor = MoveGlowRed)
                )
            } else {
                Icon(
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            if (!isMoveModeActive) {
                Icon(
                    imageVector = Icons.Default.DragHandle,
                    contentDescription = "Reorder visually",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = dragHandleModifier.size(24.dp)
                )
            }
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SelectableCardRow(
    cardId: Long,
    frontPreview: String,
    isSelected: Boolean,
    isMoveModeActive: Boolean,
    onOpenCard: (Long) -> Unit,
    onToggleSelect: (Long) -> Unit,
    modifier: Modifier = Modifier
) {
    val borderColor = if (isSelected) MoveGlowRed else MaterialTheme.colorScheme.outlineVariant
    val containerColor = if (isSelected) {
        MoveGlowRed.copy(alpha = 0.08f)
    } else {
        MaterialTheme.colorScheme.surface
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = containerColor,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(if (isSelected) 1.5.dp else 1.dp, borderColor),
        modifier = modifier
            .fillMaxWidth()
            .combinedClickable(
                onClick = {
                    if (isMoveModeActive) {
                        onToggleSelect(cardId)
                    } else {
                        onOpenCard(cardId)
                    }
                },
                onLongClick = { onToggleSelect(cardId) }
            )
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (isMoveModeActive) {
                Checkbox(
                    checked = isSelected,
                    onCheckedChange = { onToggleSelect(cardId) },
                    colors = CheckboxDefaults.colors(checkedColor = MoveGlowRed)
                )
            }

            Text(
                text = frontPreview,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

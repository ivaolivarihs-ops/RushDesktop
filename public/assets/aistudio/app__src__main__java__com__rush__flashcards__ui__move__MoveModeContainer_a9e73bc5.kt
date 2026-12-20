package com.rush.flashcards.ui.move

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.rush.flashcards.domain.move.MoveSelectionState

val MoveGlowRed = Color(0xFFE53935)

@Composable
fun MoveModeContainer(
    moveState: MoveSelectionState,
    isValidDestination: Boolean,
    onMoveHereClick: () -> Unit,
    onCancelMoveClick: () -> Unit,
    content: @Composable () -> Unit
) {
    val glowAlpha by animateFloatAsState(
        targetValue = if (moveState.isMoveModeActive) 1f else 0f,
        animationSpec = tween(durationMillis = 250),
        label = "MoveModeEdgeGlow"
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .drawWithContent {
                drawContent()
                if (glowAlpha > 0f) {
                    val edgeThickness = 18.dp.toPx()
                    val strokeWidth = 2.5.dp.toPx()
                    val primaryGlow = MoveGlowRed.copy(alpha = 0.28f * glowAlpha)
                    val borderStroke = MoveGlowRed.copy(alpha = 0.85f * glowAlpha)

                    // Top inner glow
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(primaryGlow, Color.Transparent),
                            startY = 0f,
                            endY = edgeThickness
                        ),
                        size = size.copy(height = edgeThickness)
                    )
                    // Bottom inner glow
                    drawRect(
                        brush = Brush.verticalGradient(
                            colors = listOf(Color.Transparent, primaryGlow),
                            startY = size.height - edgeThickness,
                            endY = size.height
                        ),
                        topLeft = Offset(0f, size.height - edgeThickness),
                        size = size.copy(height = edgeThickness)
                    )
                    // Left inner glow
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(primaryGlow, Color.Transparent),
                            startX = 0f,
                            endX = edgeThickness
                        ),
                        size = size.copy(width = edgeThickness)
                    )
                    // Right inner glow
                    drawRect(
                        brush = Brush.horizontalGradient(
                            colors = listOf(Color.Transparent, primaryGlow),
                            startX = size.width - edgeThickness,
                            endX = size.width
                        ),
                        topLeft = Offset(size.width - edgeThickness, 0f),
                        size = size.copy(width = edgeThickness)
                    )
                    // Crisp inner perimeter border
                    drawRect(
                        color = borderStroke,
                        style = Stroke(width = strokeWidth)
                    )
                }
            }
    ) {
        content()

        AnimatedVisibility(
            visible = moveState.isMoveModeActive,
            enter = slideInVertically { fullHeight -> fullHeight },
            exit = slideOutVertically { fullHeight -> fullHeight },
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        ) {
            MoveActionBottomBar(
                selectedCount = moveState.totalSelectedCount,
                isValidDestination = isValidDestination,
                onMoveHereClick = onMoveHereClick,
                onCancelClick = onCancelMoveClick
            )
        }
    }
}

@Composable
private fun MoveActionBottomBar(
    selectedCount: Int,
    isValidDestination: Boolean,
    onMoveHereClick: () -> Unit,
    onCancelClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(1.dp, MoveGlowRed.copy(alpha = 0.5f)),
        shadowElevation = 8.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            IconButton(
                onClick = onCancelClick,
                modifier = Modifier.size(40.dp)
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Cancel Move",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "$selectedCount selected",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = if (isValidDestination) "Navigate & tap Move Here" else "Cannot move here",
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isValidDestination) {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    } else {
                        MoveGlowRed
                    }
                )
            }

            Button(
                onClick = onMoveHereClick,
                enabled = isValidDestination,
                shape = RoundedCornerShape(12.dp),
                contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = MoveGlowRed,
                    contentColor = Color.White,
                    disabledContainerColor = MaterialTheme.colorScheme.surfaceVariant,
                    disabledContentColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
            ) {
                Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Move Here",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.Bold
                )
            }
        }
    }
}

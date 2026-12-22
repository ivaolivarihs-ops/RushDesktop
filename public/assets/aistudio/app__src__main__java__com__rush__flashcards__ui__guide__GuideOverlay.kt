package com.rush.flashcards.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.NearMe
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import kotlin.math.roundToInt

/**
 * Lightweight root-level walkthrough overlay drawn above Scaffold/NavHost ONLY when a guide is active.
 * Uses 4 simple dim rectangles instead of an offscreen saveLayer to stay fast on low-RAM devices.
 */
@Composable
fun GuideOverlay(
    controller: GuideController,
    modifier: Modifier = Modifier
) {
    val guide = controller.activeGuide ?: return
    val step = controller.currentStep
    val isComplete = controller.isShowingCompletion
    val density = LocalDensity.current
    val tokens = LocalRushThemeTokens.current

    BackHandler(enabled = true) {
        if (controller.stepIndex > 0 || isComplete) {
            controller.previousStep()
        } else {
            controller.exitGuide()
        }
    }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var tooltipSize by remember { mutableStateOf(IntSize.Zero) }

    val padPx = with(density) { 8.dp.toPx() }
    val marginPx = with(density) { 16.dp.toPx() }
    val gapPx = with(density) { 14.dp.toPx() }

    val rawTarget: Rect? = if (!isComplete) {
        step?.targetId?.let { controller.targetBounds[it] }
    } else null

    val spotlightRect: Rect? = remember(rawTarget, containerSize, padPx) {
        if (rawTarget == null || containerSize.width <= 0 || containerSize.height <= 0) {
            null
        } else {
            val left = (rawTarget.left - padPx).coerceIn(0f, containerSize.width.toFloat())
            val top = (rawTarget.top - padPx).coerceIn(0f, containerSize.height.toFloat())
            val right = (rawTarget.right + padPx).coerceIn(left, containerSize.width.toFloat())
            val bottom = (rawTarget.bottom + padPx).coerceIn(top, containerSize.height.toFloat())
            if (right - left > 4f && bottom - top > 4f) Rect(left, top, right, bottom) else null
        }
    }

    val scrimColor = Color.Black.copy(alpha = 0.62f)
    val accentColor = MaterialTheme.colorScheme.primary

    // Animated pointer glides smoothly between targets
    val pointerX = remember { Animatable(0f) }
    val pointerY = remember { Animatable(0f) }
    var pointerInitialized by remember { mutableStateOf(false) }

    LaunchedEffect(spotlightRect) {
        if (spotlightRect != null) {
            val targetX = (spotlightRect.left + spotlightRect.width * 0.55f)
                .coerceIn(marginPx, (containerSize.width - 36f).coerceAtLeast(marginPx))
            val targetY = (spotlightRect.top + spotlightRect.height * 0.55f)
                .coerceIn(marginPx, (containerSize.height - 36f).coerceAtLeast(marginPx))
            if (!pointerInitialized) {
                pointerX.snapTo(targetX)
                pointerY.snapTo(targetY)
                pointerInitialized = true
            } else {
                pointerX.animateTo(targetX, tween(340, easing = FastOutSlowInEasing))
                pointerY.animateTo(targetY, tween(340, easing = FastOutSlowInEasing))
            }
        }
    }

    val pulseTransition = rememberInfiniteTransition(label = "guide_pointer_pulse")
    val pulseOffset by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 7f,
        animationSpec = infiniteRepeatable(
            animation = tween(720, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pointer_bob"
    )

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
    ) {
        // Draw dim scrim with spotlight cutout using 4 fast rectangles (no offscreen saveLayer).
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (spotlightRect == null) {
                drawRect(color = scrimColor)
            } else {
                // Top band
                if (spotlightRect.top > 0f) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset.Zero,
                        size = Size(size.width, spotlightRect.top)
                    )
                }
                // Bottom band
                if (spotlightRect.bottom < size.height) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(0f, spotlightRect.bottom),
                        size = Size(size.width, size.height - spotlightRect.bottom)
                    )
                }
                // Left band
                if (spotlightRect.left > 0f) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(0f, spotlightRect.top),
                        size = Size(spotlightRect.left, spotlightRect.height)
                    )
                }
                // Right band
                if (spotlightRect.right < size.width) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(spotlightRect.right, spotlightRect.top),
                        size = Size(size.width - spotlightRect.right, spotlightRect.height)
                    )
                }
                // Crisp spotlight highlight border
                val cornerPx = 14.dp.toPx()
                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(spotlightRect.left, spotlightRect.top),
                    size = Size(spotlightRect.width, spotlightRect.height),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }
        }

        // Hit-testing blockers outside the spotlight cutout so accidental background taps don't interfere,
        // while keeping the spotlight hole interactive on `allowInteraction` steps.
        if (spotlightRect == null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClick = {}
                    )
            )
        } else if (containerSize.width > 0 && containerSize.height > 0) {
            val wDp = with(density) { containerSize.width.toDp() }
            val hDp = with(density) { containerSize.height.toDp() }
            val lDp = with(density) { spotlightRect.left.toDp() }
            val tDp = with(density) { spotlightRect.top.toDp() }
            val rDp = with(density) { spotlightRect.right.toDp() }
            val bDp = with(density) { spotlightRect.bottom.toDp() }
            val swallow: () -> Unit = {}

            // Top
            if (tDp.value > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(tDp)
                        .clickable(remember { MutableInteractionSource() }, null, onClick = swallow)
                )
            }
            // Bottom
            if (bDp < hDp) {
                Box(
                    Modifier
                        .offset(y = bDp)
                        .fillMaxWidth()
                        .height((hDp - bDp).coerceAtLeast(0.dp))
                        .clickable(remember { MutableInteractionSource() }, null, onClick = swallow)
                )
            }
            // Left
            if (lDp.value > 0f) {
                Box(
                    Modifier
                        .offset(y = tDp)
                        .width(lDp)
                        .height((bDp - tDp).coerceAtLeast(0.dp))
                        .clickable(remember { MutableInteractionSource() }, null, onClick = swallow)
                )
            }
            // Right
            if (rDp < wDp) {
                Box(
                    Modifier
                        .offset(x = rDp, y = tDp)
                        .width((wDp - rDp).coerceAtLeast(0.dp))
                        .height((bDp - tDp).coerceAtLeast(0.dp))
                        .clickable(remember { MutableInteractionSource() }, null, onClick = swallow)
                )
            }
            // On non-interactive steps, block clicks inside the spotlight too.
            if (step?.allowInteraction != true) {
                Box(
                    Modifier
                        .offset(x = lDp, y = tDp)
                        .width((rDp - lDp).coerceAtLeast(0.dp))
                        .height((bDp - tDp).coerceAtLeast(0.dp))
                        .clickable(remember { MutableInteractionSource() }, null, onClick = swallow)
                )
            }
        }

        // Animated mouse-pointer-style cursor pointing at the active target
        if (spotlightRect != null && !isComplete) {
            Box(
                modifier = Modifier
                    .offset {
                        IntOffset(
                            (pointerX.value + pulseOffset).roundToInt(),
                            (pointerY.value + pulseOffset).roundToInt()
                        )
                    }
                    .graphicsLayer { rotationZ = -90f }
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(accentColor)
                    .padding(5.dp),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Rounded.NearMe,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(20.dp)
                )
            }
        }

        // Instruction or completion tooltip card
        val tooltipModifier = if (isComplete || spotlightRect == null || containerSize.height <= 0) {
            Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        } else {
            val spaceBelow = containerSize.height - spotlightRect.bottom - gapPx - marginPx
            val estimatedH = if (tooltipSize.height > 0) tooltipSize.height.toFloat() else with(density) { 210.dp.toPx() }
            val placeBelow = spaceBelow >= estimatedH || spotlightRect.top < (containerSize.height - spotlightRect.bottom)
            val rawY = if (placeBelow) {
                spotlightRect.bottom + gapPx
            } else {
                spotlightRect.top - estimatedH - gapPx
            }
            val clampedY = rawY.coerceIn(marginPx, (containerSize.height - estimatedH - marginPx).coerceAtLeast(marginPx))
            Modifier
                .offset { IntOffset(0, clampedY.roundToInt()) }
                .padding(horizontal = 16.dp)
                .widthIn(max = 420.dp)
                .fillMaxWidth()
        }

        Box(
            modifier = Modifier
                .fillMaxSize(),
            contentAlignment = if (isComplete || spotlightRect == null) Alignment.Center else Alignment.TopCenter
        ) {
            RushModernCard(
                shape = RoundedCornerShape(20.dp),
                modifier = tooltipModifier
                    .onSizeChanged { tooltipSize = it }
            ) {
                Surface(
                    color = if (tokens.isDark) Color(0xFF1A1D24) else MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurface,
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f))
                ) {
                    if (isComplete) {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier.padding(18.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.CheckCircle,
                                    contentDescription = null,
                                    tint = Color(0xFF16A34A),
                                    modifier = Modifier.size(26.dp)
                                )
                                Column {
                                    Text(
                                        text = "Guide Complete",
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold
                                    )
                                    Text(
                                        text = guide.title,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                            Text(
                                text = "Checked off in Settings → Guidelines. You can repeat this guide anytime.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = { controller.repeatCurrentGuide() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.Replay, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Repeat")
                                }
                                Button(
                                    onClick = { controller.exitGuide() },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Done")
                                }
                            }
                        }
                    } else if (step != null) {
                        val totalSteps = guide.steps.size
                        val currentNum = controller.stepIndex + 1
                        Column(
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(16.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    text = "$currentNum / $totalSteps  •  ${guide.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = accentColor,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(
                                    onClick = { controller.exitGuide() },
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Exit guide",
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                            Text(
                                text = step.title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = step.instruction,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (spotlightRect == null && !step.fallbackHint.isNullOrBlank()) {
                                Surface(
                                    color = MaterialTheme.colorScheme.secondaryContainer,
                                    shape = RoundedCornerShape(10.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = step.fallbackHint,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                    )
                                }
                            }
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                TextButton(onClick = { controller.exitGuide() }) {
                                    Text("Exit")
                                }
                                Spacer(Modifier.weight(1f))
                                if (controller.stepIndex > 0) {
                                    OutlinedButton(onClick = { controller.previousStep() }) {
                                        Text("Back")
                                    }
                                }
                                Button(onClick = { controller.nextStep() }) {
                                    Text(if (currentNum == totalSteps) "Finish" else "Next")
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

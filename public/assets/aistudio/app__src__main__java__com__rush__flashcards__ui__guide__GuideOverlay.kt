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
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import kotlin.math.roundToInt

/**
 * Lightweight root-level walkthrough overlay drawn above Scaffold/NavHost ONLY when a guide is active.
 * Uses 4 flat scrim rectangles (no offscreen saveLayer), respects edge-to-edge safeDrawing insets,
 * consumes drags on non-interactive bands, and keeps the instruction card scrollable at large text scales.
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
    val layoutDirection = LocalLayoutDirection.current
    val tokens = LocalRushThemeTokens.current

    BackHandler(enabled = true) {
        if (controller.stepIndex > 0 || isComplete) {
            controller.previousStep()
        } else {
            controller.exitGuide(returnToOrigin = true)
        }
    }

    var containerSize by remember { mutableStateOf(IntSize.Zero) }
    var tooltipSize by remember { mutableStateOf(IntSize.Zero) }

    val safeInsets = WindowInsets.safeDrawing.asPaddingValues()
    val safeLeftPx = with(density) { safeInsets.calculateLeftPadding(layoutDirection).toPx() }
    val safeTopPx = with(density) { safeInsets.calculateTopPadding().toPx() }
    val safeRightPx = with(density) { safeInsets.calculateRightPadding(layoutDirection).toPx() }
    val safeBottomPx = with(density) { safeInsets.calculateBottomPadding().toPx() }

    val padPx = with(density) { 8.dp.toPx() }
    val marginPx = with(density) { 16.dp.toPx() }
    val gapPx = with(density) { 14.dp.toPx() }
    val pointerSizeDp = 30.dp
    val pointerSizePx = with(density) { pointerSizeDp.toPx() }

    val safeLeft = safeLeftPx + marginPx
    val safeTop = safeTopPx + marginPx
    val safeRight = (containerSize.width - safeRightPx - marginPx).coerceAtLeast(safeLeft)
    val safeBottom = (containerSize.height - safeBottomPx - marginPx).coerceAtLeast(safeTop)
    val safeHeightDp = with(density) { (safeBottom - safeTop).coerceAtLeast(180f).toDp() }

    val rawTarget: Rect? = controller.currentSpotlightRect()

    // Require target to have meaningful visible bounds inside safe viewport (no clipped edge slivers).
    val spotlightRect: Rect? = remember(rawTarget, containerSize, padPx, safeTopPx, safeBottomPx) {
        if (rawTarget == null || containerSize.width <= 0 || containerSize.height <= 0) {
            null
        } else {
            val minTop = safeTopPx
            val maxBottom = (containerSize.height - safeBottomPx).coerceAtLeast(minTop)
            val left = (rawTarget.left - padPx).coerceIn(0f, containerSize.width.toFloat())
            val top = (rawTarget.top - padPx).coerceIn(minTop, maxBottom)
            val right = (rawTarget.right + padPx).coerceIn(left, containerSize.width.toFloat())
            val bottom = (rawTarget.bottom + padPx).coerceIn(top, maxBottom)
            val visibleW = right - left
            val visibleH = bottom - top
            if (visibleW > 12f && visibleH > 12f) Rect(left, top, right, bottom) else null
        }
    }

    val scrimColor = Color.Black.copy(alpha = 0.62f)
    val accentColor = MaterialTheme.colorScheme.primary

    // Animated pointer glides between targets on the same screen and snaps cleanly across route changes.
    val pointerX = remember { Animatable(0f) }
    val pointerY = remember { Animatable(0f) }
    var pointerInitialized by remember(guide.id, controller.routeEpoch) { mutableStateOf(false) }

    LaunchedEffect(spotlightRect, safeLeft, safeTop, safeRight, safeBottom) {
        if (spotlightRect != null && containerSize.width > 0 && containerSize.height > 0) {
            // Place the pointer tip just outside the target so interactive buttons stay completely unobstructed.
            val preferBelow = spotlightRect.bottom + pointerSizePx + 6f <= safeBottom
            val preferRight = spotlightRect.right + pointerSizePx * 0.7f <= safeRight
            val targetX = if (preferRight) {
                spotlightRect.right - pointerSizePx * 0.18f
            } else {
                (spotlightRect.left - pointerSizePx * 0.85f).coerceAtLeast(safeLeft)
            }.coerceIn(safeLeft, (safeRight - pointerSizePx).coerceAtLeast(safeLeft))
            val targetY = if (preferBelow) {
                spotlightRect.bottom - pointerSizePx * 0.15f
            } else {
                (spotlightRect.top - pointerSizePx * 0.85f).coerceAtLeast(safeTop)
            }.coerceIn(safeTop, (safeBottom - pointerSizePx).coerceAtLeast(safeTop))

            if (!pointerInitialized) {
                pointerX.snapTo(targetX)
                pointerY.snapTo(targetY)
                pointerInitialized = true
            } else {
                pointerX.animateTo(targetX, tween(320, easing = FastOutSlowInEasing))
                pointerY.animateTo(targetY, tween(320, easing = FastOutSlowInEasing))
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
    ) {
        // 4 flat scrim bands with spotlight border (zero offscreen saveLayer).
        Canvas(modifier = Modifier.fillMaxSize()) {
            if (spotlightRect == null) {
                drawRect(color = scrimColor)
            } else {
                if (spotlightRect.top > 0f) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset.Zero,
                        size = Size(size.width, spotlightRect.top)
                    )
                }
                if (spotlightRect.bottom < size.height) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(0f, spotlightRect.bottom),
                        size = Size(size.width, size.height - spotlightRect.bottom)
                    )
                }
                if (spotlightRect.left > 0f) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(0f, spotlightRect.top),
                        size = Size(spotlightRect.left, spotlightRect.height)
                    )
                }
                if (spotlightRect.right < size.width) {
                    drawRect(
                        color = scrimColor,
                        topLeft = Offset(spotlightRect.right, spotlightRect.top),
                        size = Size(size.width - spotlightRect.right, spotlightRect.height)
                    )
                }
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

        // Consume BOTH taps and drags outside the spotlight so background lists cannot scroll underneath.
        if (spotlightRect == null) {
            Box(modifier = Modifier.fillMaxSize().swallowAllGestures())
        } else if (containerSize.width > 0 && containerSize.height > 0) {
            val wDp = with(density) { containerSize.width.toDp() }
            val hDp = with(density) { containerSize.height.toDp() }
            val lDp = with(density) { spotlightRect.left.toDp() }
            val tDp = with(density) { spotlightRect.top.toDp() }
            val rDp = with(density) { spotlightRect.right.toDp() }
            val bDp = with(density) { spotlightRect.bottom.toDp() }

            if (tDp.value > 0f) {
                Box(Modifier.fillMaxWidth().height(tDp).swallowAllGestures())
            }
            if (bDp < hDp) {
                Box(
                    Modifier
                        .offset(y = bDp)
                        .fillMaxWidth()
                        .height((hDp - bDp).coerceAtLeast(0.dp))
                        .swallowAllGestures()
                )
            }
            if (lDp.value > 0f) {
                Box(
                    Modifier
                        .offset(y = tDp)
                        .width(lDp)
                        .height((bDp - tDp).coerceAtLeast(0.dp))
                        .swallowAllGestures()
                )
            }
            if (rDp < wDp) {
                Box(
                    Modifier
                        .offset(x = rDp, y = tDp)
                        .width((wDp - rDp).coerceAtLeast(0.dp))
                        .height((bDp - tDp).coerceAtLeast(0.dp))
                        .swallowAllGestures()
                )
            }
            if (step?.allowInteraction != true) {
                Box(
                    Modifier
                        .offset(x = lDp, y = tDp)
                        .width((rDp - lDp).coerceAtLeast(0.dp))
                        .height((bDp - tDp).coerceAtLeast(0.dp))
                        .swallowAllGestures()
                )
            }
        }

        // Pointer animation exists ONLY while a target spotlight is visible (zero idle ticks).
        if (spotlightRect != null && !isComplete) {
            GuidePointerBadge(
                xProvider = { pointerX.value },
                yProvider = { pointerY.value },
                accentColor = accentColor,
                sizeDp = pointerSizeDp
            )
        }

        // Instruction or completion tooltip card constrained inside safeDrawing bounds.
        val tooltipModifier = if (isComplete || spotlightRect == null || containerSize.height <= 0) {
            Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 420.dp)
                .heightIn(max = safeHeightDp)
                .fillMaxWidth()
        } else {
            val spaceBelow = safeBottom - spotlightRect.bottom - gapPx
            val spaceAbove = spotlightRect.top - safeTop - gapPx
            val estimatedH = if (tooltipSize.height > 0) tooltipSize.height.toFloat() else with(density) { 200.dp.toPx() }
            val placeBelow = spaceBelow >= estimatedH || spaceBelow >= spaceAbove
            val rawY = if (placeBelow) {
                spotlightRect.bottom + gapPx
            } else {
                spotlightRect.top - estimatedH - gapPx
            }
            val maxTop = (safeBottom - estimatedH).coerceAtLeast(safeTop)
            val clampedY = rawY.coerceIn(safeTop, maxTop)
            Modifier
                .offset { IntOffset(0, clampedY.roundToInt()) }
                .padding(horizontal = 16.dp)
                .widthIn(max = 420.dp)
                .heightIn(max = safeHeightDp)
                .fillMaxWidth()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .then(
                    if (isComplete || spotlightRect == null) {
                        Modifier.windowInsetsPadding(WindowInsets.safeDrawing)
                    } else {
                        Modifier
                    }
                ),
            contentAlignment = if (isComplete || spotlightRect == null) Alignment.Center else Alignment.TopCenter
        ) {
            Surface(
                color = if (tokens.isDark) Color(0xFF1A1D24) else MaterialTheme.colorScheme.surface,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(20.dp),
                shadowElevation = 10.dp,
                border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
                modifier = tooltipModifier.onSizeChanged { tooltipSize = it }
            ) {
                if (isComplete) {
                    Column(
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(18.dp)
                            .semantics { liveRegion = LiveRegionMode.Polite }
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
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis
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
                                onClick = { controller.exitGuide(returnToOrigin = true) },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Done")
                            }
                        }
                    }
                } else if (step != null) {
                    val totalSteps = guide.steps.size
                    val currentNum = controller.stepIndex + 1
                    val progress = (currentNum.toFloat() / totalSteps.coerceAtLeast(1)).coerceIn(0f, 1f)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier
                            .verticalScroll(rememberScrollState())
                            .padding(start = 16.dp, end = 8.dp, top = 8.dp, bottom = 14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Text(
                                    text = "$currentNum / $totalSteps  •  ${guide.title}",
                                    style = MaterialTheme.typography.labelMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = accentColor,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false)
                                )
                                if (step.allowInteraction) {
                                    Surface(
                                        color = accentColor.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = "Try it",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = accentColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { controller.exitGuide(returnToOrigin = true) },
                                modifier = Modifier.size(48.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Exit guide",
                                    modifier = Modifier.size(20.dp)
                                )
                            }
                        }
                        LinearProgressIndicator(
                            progress = { progress },
                            color = accentColor,
                            trackColor = accentColor.copy(alpha = 0.16f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp)
                                .height(3.dp)
                                .clip(RoundedCornerShape(2.dp))
                        )
                        Column(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .semantics { liveRegion = LiveRegionMode.Polite }
                        ) {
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
                        }
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(end = 8.dp, top = 2.dp)
                        ) {
                            if (controller.stepIndex > 0) {
                                OutlinedButton(onClick = { controller.previousStep() }) {
                                    Text("Back")
                                }
                            }
                            Spacer(Modifier.weight(1f))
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

@Composable
private fun GuidePointerBadge(
    xProvider: () -> Float,
    yProvider: () -> Float,
    accentColor: Color,
    sizeDp: androidx.compose.ui.unit.Dp
) {
    val pulseTransition = rememberInfiniteTransition(label = "guide_pointer_pulse")
    val pulseOffset by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 6f,
        animationSpec = infiniteRepeatable(
            animation = tween(700, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pointer_bob"
    )

    Box(
        modifier = Modifier
            .offset {
                IntOffset(
                    (xProvider() + pulseOffset).roundToInt(),
                    (yProvider() + pulseOffset).roundToInt()
                )
            }
            .graphicsLayer { rotationZ = -90f }
            .size(sizeDp)
            .clip(CircleShape)
            .background(accentColor)
            .padding(5.dp),
        contentAlignment = Alignment.Center
    ) {
        Icon(
            imageVector = Icons.Rounded.NearMe,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimary,
            modifier = Modifier.size(18.dp)
        )
    }
}

private fun Modifier.swallowAllGestures(): Modifier = this
    .pointerInput(Unit) {
        awaitEachGesture {
            val down = awaitFirstDown(requireUnconsumed = false)
            down.consume()
            while (true) {
                val event = awaitPointerEvent()
                event.changes.forEach { it.consume() }
                if (event.changes.none { it.pressed }) break
            }
        }
    }

package com.rush.flashcards.ui.guide

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

private val NaturalPointerEasing = CubicBezierEasing(0.4f, 0.0f, 0.2f, 1.0f)

/**
 * Lightweight root-level walkthrough overlay drawn above ModalNavigationDrawer/Scaffold/NavHost
 * ONLY when a guide is active. Uses 4 flat scrim rectangles (no offscreen saveLayer), respects
 * edge-to-edge safeDrawing insets, consumes drags outside interactive cutouts, and glides the
 * pointer smoothly along a gentle curve across steps and screens.
 */
@Composable
fun GuideOverlay(
    controller: GuideController,
    modifier: Modifier = Modifier
) {
    val guide = controller.activeGuide ?: return
    val prompt = controller.currentPrompt()
    val isComplete = controller.isShowingCompletion
    val density = LocalDensity.current
    val layoutDirection = LocalLayoutDirection.current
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

    val scrimColor = Color.Black.copy(alpha = 0.60f)
    val accentColor = MaterialTheme.colorScheme.primary

    val pointerEdgeGapPx = with(density) { 8.dp.toPx() }
    val pointerClearancePx = with(density) { 6.dp.toPx() }

    // Compute tooltip vertical placement first so the pointer badge never sits beneath the instruction card.
    val tooltipEstimatedH = if (tooltipSize.height > 0) {
        tooltipSize.height.toFloat()
    } else {
        with(density) { 210.dp.toPx() }
    }
    val tooltipTopY: Float? = remember(spotlightRect, containerSize, tooltipEstimatedH, gapPx, safeTop, safeBottom, isComplete) {
        if (isComplete || spotlightRect == null || containerSize.height <= 0) {
            null
        } else {
            val spaceBelow = safeBottom - spotlightRect.bottom - gapPx
            val spaceAbove = spotlightRect.top - safeTop - gapPx
            val placeBelow = spaceBelow >= tooltipEstimatedH || spaceBelow >= spaceAbove
            val rawY = if (placeBelow) {
                spotlightRect.bottom + gapPx
            } else {
                spotlightRect.top - tooltipEstimatedH - gapPx
            }
            val maxTop = (safeBottom - tooltipEstimatedH).coerceAtLeast(safeTop)
            rawY.coerceIn(safeTop, maxTop)
        }
    }
    val tooltipPlaceBelow = spotlightRect != null && tooltipTopY != null && tooltipTopY >= spotlightRect.center.y

    val promptKey = remember(guide.id, controller.stepIndex, prompt?.title, prompt?.targetId) {
        "${guide.id}:${controller.stepIndex}:${prompt?.title.orEmpty()}:${prompt?.targetId.orEmpty()}"
    }

    // Continuous curved pointer flight state — never snaps across routes or steps.
    val flightProgress = remember { Animatable(1f) }
    var startOffset by remember { mutableStateOf(Offset.Zero) }
    var endOffset by remember { mutableStateOf(Offset.Zero) }
    var arcSign by remember { mutableFloatStateOf(1f) }
    var pointerInitialized by remember(guide.id) { mutableStateOf(false) }
    var lastAnimatedPromptKey by remember(guide.id) { mutableStateOf<String?>(null) }
    var bobDirection by remember { mutableStateOf(Offset(0f, 1f)) }

    // Subtle single expanding ring drawn on step arrival or when nudging a required nav step.
    val arrivalRing = remember { Animatable(1f) }

    LaunchedEffect(controller.nudgeToken) {
        if (controller.nudgeToken > 0 && spotlightRect != null) {
            arrivalRing.snapTo(0f)
            arrivalRing.animateTo(1f, tween(460, easing = FastOutSlowInEasing))
        }
    }

    LaunchedEffect(
        spotlightRect,
        promptKey,
        tooltipPlaceBelow,
        safeLeft,
        safeTop,
        safeRight,
        safeBottom
    ) {
        if (spotlightRect != null && containerSize.width > 0 && containerSize.height > 0) {
            val isStepTransition = lastAnimatedPromptKey != promptKey
            val destination = computeCenterAimedPointerOrigin(
                spotlight = spotlightRect,
                pointerSizePx = pointerSizePx,
                edgeGapPx = pointerEdgeGapPx,
                tooltipPlaceBelow = tooltipPlaceBelow,
                tooltipTopY = tooltipTopY,
                tooltipEstimatedH = tooltipEstimatedH,
                clearancePx = pointerClearancePx,
                safeLeft = safeLeft,
                safeTop = safeTop,
                safeRight = safeRight,
                safeBottom = safeBottom
            )

            // Gently pulse outward along the exact target-center axis so the arrow never overlaps element text.
            val badgeCenter = Offset(
                destination.x + pointerSizePx * 0.5f,
                destination.y + pointerSizePx * 0.5f
            )
            val outX = badgeCenter.x - spotlightRect.center.x
            val outY = badgeCenter.y - spotlightRect.center.y
            val outLen = hypot(outX, outY)
            bobDirection = if (outLen > 0.5f) {
                Offset(outX / outLen, outY / outLen)
            } else {
                Offset(0f, 1f)
            }

            if (!pointerInitialized) {
                val entryDist = with(density) { 52.dp.toPx() }
                val entryOffset = Offset(
                    (destination.x + bobDirection.x * entryDist)
                        .coerceIn(safeLeft, (safeRight - pointerSizePx).coerceAtLeast(safeLeft)),
                    (destination.y + bobDirection.y * entryDist)
                        .coerceIn(safeTop, (safeBottom - pointerSizePx).coerceAtLeast(safeTop))
                )
                startOffset = entryOffset
                endOffset = destination
                arcSign = 1f
                pointerInitialized = true
                lastAnimatedPromptKey = promptKey
                flightProgress.snapTo(0f)
                flightProgress.animateTo(1f, tween(560, easing = NaturalPointerEasing))
            } else {
                val currentPos = curvedPosition(startOffset, endOffset, flightProgress.value, arcSign)
                val dist = hypot(destination.x - currentPos.x, destination.y - currentPos.y)
                if (dist > 1.5f) {
                    startOffset = currentPos
                    endOffset = destination
                    arcSign = if (isStepTransition) {
                        if (destination.x >= currentPos.x) -1f else 1f
                    } else {
                        0f // Keep scroll/layout tracking straight and accurate.
                    }
                    val durationMs = if (isStepTransition) {
                        // Distance-aware natural pace (550ms–850ms) between steps.
                        (550f + dist * 0.28f).roundToInt().coerceIn(550, 850)
                    } else {
                        // Responsive smooth tracking when the highlighted element scrolls or resizes.
                        (180f + dist * 0.35f).roundToInt().coerceIn(180, 380)
                    }
                    flightProgress.snapTo(0f)
                    flightProgress.animateTo(
                        1f,
                        tween(
                            durationMillis = durationMs,
                            easing = if (isStepTransition) NaturalPointerEasing else FastOutSlowInEasing
                        )
                    )
                }
                lastAnimatedPromptKey = promptKey
            }

            if (isStepTransition) {
                arrivalRing.snapTo(0f)
                arrivalRing.animateTo(1f, tween(420, easing = FastOutSlowInEasing))
            }
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { containerSize = it }
    ) {
        // 4 flat scrim bands with spotlight border + arrival pulse ring (zero offscreen saveLayer).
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
                val ringProgress = arrivalRing.value
                if (ringProgress in 0.01f..0.99f) {
                    val expand = ringProgress * 14.dp.toPx()
                    drawRoundRect(
                        color = accentColor.copy(alpha = (1f - ringProgress) * 0.65f),
                        topLeft = Offset(spotlightRect.left - expand, spotlightRect.top - expand),
                        size = Size(spotlightRect.width + expand * 2f, spotlightRect.height + expand * 2f),
                        cornerRadius = CornerRadius(cornerPx + expand * 0.6f, cornerPx + expand * 0.6f),
                        style = Stroke(width = 2.dp.toPx())
                    )
                }

                drawRoundRect(
                    color = accentColor,
                    topLeft = Offset(spotlightRect.left, spotlightRect.top),
                    size = Size(spotlightRect.width, spotlightRect.height),
                    cornerRadius = CornerRadius(cornerPx, cornerPx),
                    style = Stroke(width = 2.5.dp.toPx())
                )
            }
        }

        // Consume BOTH taps and drags outside the spotlight so background lists/drawers stay put.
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
            if (prompt?.allowInteraction != true) {
                Box(
                    Modifier
                        .offset(x = lDp, y = tDp)
                        .width((rDp - lDp).coerceAtLeast(0.dp))
                        .height((bDp - tDp).coerceAtLeast(0.dp))
                        .swallowAllGestures()
                )
            }
        }

        // Pointer badge rendered only when a spotlight target is visible (zero idle ticks on completion/hidden).
        if (spotlightRect != null && !isComplete && pointerInitialized) {
            GuidePointerBadge(
                positionProvider = {
                    curvedPosition(startOffset, endOffset, flightProgress.value, arcSign)
                },
                targetCenter = spotlightRect.center,
                bobDirection = bobDirection,
                accentColor = accentColor,
                sizeDp = pointerSizeDp
            )
        }

        // Instruction or completion tooltip card constrained inside safeDrawing bounds.
        val tooltipModifier = if (isComplete || spotlightRect == null || tooltipTopY == null) {
            Modifier
                .align(Alignment.Center)
                .padding(horizontal = 20.dp, vertical = 16.dp)
                .widthIn(max = 420.dp)
                .heightIn(max = safeHeightDp)
                .fillMaxWidth()
        } else {
            Modifier
                .offset { IntOffset(0, tooltipTopY.roundToInt()) }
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
                                onClick = { controller.exitGuide() },
                                modifier = Modifier.weight(1f)
                            ) {
                                Text("Done")
                            }
                        }
                    }
                } else if (prompt != null) {
                    val totalSteps = guide.steps.size
                    val currentNum = controller.stepIndex + 1
                    val progress = (currentNum.toFloat() / totalSteps.coerceAtLeast(1)).coerceIn(0f, 1f)
                    Column(
                        verticalArrangement = Arrangement.spacedBy(9.dp),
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
                                if (prompt.allowInteraction) {
                                    Surface(
                                        color = accentColor.copy(alpha = 0.14f),
                                        shape = RoundedCornerShape(6.dp)
                                    ) {
                                        Text(
                                            text = if (prompt.isNavigationCue) "Navigate" else "Try it",
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = accentColor,
                                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                        )
                                    }
                                }
                            }
                            IconButton(
                                onClick = { controller.exitGuide() },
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
                        if (!prompt.locationLabel.isNullOrBlank()) {
                            Text(
                                text = prompt.locationLabel,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(end = 8.dp)
                            )
                        }
                        AnimatedContent(
                            targetState = prompt,
                            transitionSpec = {
                                fadeIn(tween(190)) togetherWith fadeOut(tween(120))
                            },
                            label = "guide_step_text"
                        ) { activePrompt ->
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .padding(end = 8.dp)
                                    .semantics { liveRegion = LiveRegionMode.Polite }
                            ) {
                                Text(
                                    text = activePrompt.title,
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = activePrompt.instruction,
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                                if (spotlightRect == null && !activePrompt.fallbackHint.isNullOrBlank()) {
                                    Surface(
                                        color = MaterialTheme.colorScheme.secondaryContainer,
                                        shape = RoundedCornerShape(10.dp),
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text(
                                            text = activePrompt.fallbackHint,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                        )
                                    }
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
                            if (prompt.isNavigationCue) {
                                OutlinedButton(onClick = { controller.nextStep() }) {
                                    Text("Follow highlight")
                                }
                            } else {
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

private fun computeCenterAimedPointerOrigin(
    spotlight: Rect,
    pointerSizePx: Float,
    edgeGapPx: Float,
    tooltipPlaceBelow: Boolean,
    tooltipTopY: Float?,
    tooltipEstimatedH: Float,
    clearancePx: Float,
    safeLeft: Float,
    safeTop: Float,
    safeRight: Float,
    safeBottom: Float
): Offset {
    val maxLeft = (safeRight - pointerSizePx).coerceAtLeast(safeLeft)
    val maxTop = (safeBottom - pointerSizePx).coerceAtLeast(safeTop)
    val centeredX = (spotlight.center.x - pointerSizePx * 0.5f).coerceIn(safeLeft, maxLeft)
    val centeredY = (spotlight.center.y - pointerSizePx * 0.5f).coerceIn(safeTop, maxTop)

    val topCandidate = Offset(centeredX, spotlight.top - pointerSizePx - edgeGapPx)
    val bottomCandidate = Offset(centeredX, spotlight.bottom + edgeGapPx)
    val rightCandidate = Offset(spotlight.right + edgeGapPx, centeredY)
    val leftCandidate = Offset(spotlight.left - pointerSizePx - edgeGapPx, centeredY)

    // Prefer placing the pointer directly across from the tooltip so the arrow aims dead-center without covering text.
    val ordered = if (tooltipPlaceBelow) {
        listOf(topCandidate, rightCandidate, leftCandidate, bottomCandidate)
    } else {
        listOf(bottomCandidate, rightCandidate, leftCandidate, topCandidate)
    }

    fun insideSafe(origin: Offset): Boolean =
        origin.x >= safeLeft && origin.x <= maxLeft && origin.y >= safeTop && origin.y <= maxTop

    fun clearsTooltip(origin: Offset): Boolean {
        val tTop = tooltipTopY ?: return true
        val tBottom = tTop + tooltipEstimatedH
        val pTop = origin.y
        val pBottom = origin.y + pointerSizePx
        return pBottom + clearancePx <= tTop || pTop - clearancePx >= tBottom
    }

    // 1. Inside safe viewport AND clear of tooltip card
    ordered.firstOrNull { insideSafe(it) && clearsTooltip(it) }?.let { return it }
    // 2. Inside safe viewport (for very tight cards/screens)
    ordered.firstOrNull { insideSafe(it) }?.let { return it }
    // 3. Fallback: clamped outside the primary corner facing away from screen edge
    val cornerX = if (spotlight.right + pointerSizePx * 0.8f <= safeRight) {
        spotlight.right - pointerSizePx * 0.1f
    } else {
        spotlight.left - pointerSizePx * 0.9f
    }
    val cornerY = if (tooltipPlaceBelow) {
        spotlight.top - pointerSizePx * 0.9f
    } else {
        spotlight.bottom - pointerSizePx * 0.1f
    }
    return Offset(cornerX.coerceIn(safeLeft, maxLeft), cornerY.coerceIn(safeTop, maxTop))
}

private fun curvedPosition(start: Offset, end: Offset, t: Float, arcSign: Float): Offset {
    val clamped = t.coerceIn(0f, 1f)
    val dx = end.x - start.x
    val dy = end.y - start.y
    val dist = hypot(dx, dy)
    val baseX = start.x + dx * clamped
    val baseY = start.y + dy * clamped
    if (dist < 1f || arcSign == 0f) return Offset(baseX, baseY)
    val arcHeight = (dist * 0.14f).coerceAtMost(48f)
    val bump = sin(clamped * PI).toFloat() * arcHeight * arcSign
    val nx = -dy / dist
    val ny = dx / dist
    return Offset(baseX + nx * bump, baseY + ny * bump)
}

@Composable
private fun GuidePointerBadge(
    positionProvider: () -> Offset,
    targetCenter: Offset,
    bobDirection: Offset,
    accentColor: Color,
    sizeDp: Dp
) {
    val density = LocalDensity.current
    val halfSizePx = with(density) { sizeDp.toPx() * 0.5f }
    val pulseTransition = rememberInfiniteTransition(label = "guide_pointer_pulse")
    val pulseAmount by pulseTransition.animateFloat(
        initialValue = 0f,
        targetValue = 5.5f,
        animationSpec = infiniteRepeatable(
            animation = tween(820, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pointer_bob"
    )

    Box(
        modifier = Modifier
            .offset {
                val base = positionProvider()
                IntOffset(
                    (base.x + bobDirection.x * pulseAmount).roundToInt(),
                    (base.y + bobDirection.y * pulseAmount).roundToInt()
                )
            }
            .graphicsLayer {
                // Aim the NearMe arrow (native top-right, -45 deg) directly toward the target box center.
                val base = positionProvider()
                val badgeCenterX = base.x + bobDirection.x * pulseAmount + halfSizePx
                val badgeCenterY = base.y + bobDirection.y * pulseAmount + halfSizePx
                val angleDeg = (atan2(targetCenter.y - badgeCenterY, targetCenter.x - badgeCenterX) * (180.0 / PI)).toFloat()
                rotationZ = angleDeg + 45f
            }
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

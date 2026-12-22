package com.rush.flashcards.ui.components

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.rush.flashcards.R
import com.rush.flashcards.domain.StudyTimerConfig
import com.rush.flashcards.domain.StudyTimerKind
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Lightweight, single-stream SoundPool wrapper for the bundled timer expiration pop sound.
 * Loaded once per study session and released when the reviewer leaves composition.
 */
private class TimerPopSoundPlayer(context: Context) {
    private val appContext = context.applicationContext
    private var soundPool: SoundPool? = null
    @Volatile
    private var soundId: Int = 0
    @Volatile
    private var loaded: Boolean = false
    private var lastStreamId: Int = 0

    @Volatile
    private var released: Boolean = false

    @Volatile
    private var activeCardKey: String? = null

    @Volatile
    private var pendingCardKey: String? = null

    init {
        runCatching {
            val attrs = AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build()
            val pool = SoundPool.Builder()
                .setMaxStreams(1)
                .setAudioAttributes(attrs)
                .build()
            pool.setOnLoadCompleteListener { _, sampleId, status ->
                if (released || status != 0 || sampleId != soundId) return@setOnLoadCompleteListener
                loaded = true
                val pending = pendingCardKey
                pendingCardKey = null
                if (pending != null && pending == activeCardKey) {
                    playLoadedStream()
                }
            }
            soundPool = pool
            soundId = pool.load(appContext, R.raw.timer_expire_pop, 1)
        }
    }

    fun setActiveCardKey(cardKey: String) {
        if (activeCardKey != cardKey) {
            // Cancel any pending async playback or active stream belonging to the previous card.
            pendingCardKey = null
            if (lastStreamId != 0) {
                runCatching { soundPool?.stop(lastStreamId) }
                lastStreamId = 0
            }
            activeCardKey = cardKey
        }
    }

    fun playPopOnce(cardKey: String) {
        if (released || activeCardKey != cardKey) return
        if (loaded && soundId != 0) {
            playLoadedStream()
        } else if (soundId != 0) {
            pendingCardKey = cardKey
        }
    }

    private fun playLoadedStream() {
        val pool = soundPool ?: return
        if (released || soundId == 0) return
        runCatching {
            if (lastStreamId != 0) {
                pool.stop(lastStreamId)
            }
            lastStreamId = pool.play(soundId, 1.0f, 1.0f, 1, 0, 1.0f)
        }
    }

    fun release() {
        released = true
        pendingCardKey = null
        activeCardKey = null
        runCatching {
            if (lastStreamId != 0) {
                soundPool?.stop(lastStreamId)
                lastStreamId = 0
            }
            soundPool?.release()
        }
        soundPool = null
        soundId = 0
        loaded = false
    }
}

/**
 * Draws a crisp, pop-animated red highlight border around the card/question container when
 * the countdown timer expires. Uses only edge strokes and a subtle graphicsLayer scale bump
 * so text remains fully readable and layout dimensions never shift.
 */
fun Modifier.timerExpirationBorder(
    isExpired: Boolean,
    expirationToken: Int,
    cornerRadius: Dp = 22.dp
): Modifier = composed {
    val tokens = LocalRushThemeTokens.current
    val alertColor = if (tokens.isDark) Color(0xFFFF5252) else Color(0xFFDC2626)

    val borderAlpha = remember { Animatable(0f) }
    val glowAlpha = remember { Animatable(0f) }
    val borderWidthDp = remember { Animatable(0f) }
    val popScale = remember { Animatable(1f) }
    var lastAnimatedToken by remember { mutableIntStateOf(0) }

    LaunchedEffect(isExpired, expirationToken) {
        if (!isExpired) {
            lastAnimatedToken = 0
            borderAlpha.snapTo(0f)
            glowAlpha.snapTo(0f)
            borderWidthDp.snapTo(0f)
            popScale.snapTo(1f)
            return@LaunchedEffect
        }
        if (expirationToken > 0 && expirationToken > lastAnimatedToken) {
            lastAnimatedToken = expirationToken
            // Brief noticeable pop-in pulse around edges without distorting layout.
            val popInBorder = launch { borderAlpha.animateTo(1f, tween(110, easing = FastOutSlowInEasing)) }
            val popInGlow = launch { glowAlpha.animateTo(0.55f, tween(110, easing = FastOutSlowInEasing)) }
            val popInWidth = launch { borderWidthDp.animateTo(4.0f, tween(110, easing = FastOutSlowInEasing)) }
            val popInScale = launch { popScale.animateTo(1.016f, tween(110, easing = FastOutSlowInEasing)) }
            popInBorder.join(); popInGlow.join(); popInWidth.join(); popInScale.join()

            val settleGlow = launch { glowAlpha.animateTo(0.18f, tween(200, easing = FastOutSlowInEasing)) }
            val settleWidth = launch { borderWidthDp.animateTo(2.4f, tween(200, easing = FastOutSlowInEasing)) }
            val settleScale = launch { popScale.animateTo(1.0f, tween(200, easing = FastOutSlowInEasing)) }
            settleGlow.join(); settleWidth.join(); settleScale.join()

            // Subtle second glow pulse for clear visual notification.
            val pulse2Up = launch { glowAlpha.animateTo(0.42f, tween(160, easing = FastOutSlowInEasing)) }
            val pulse2Scale = launch { popScale.animateTo(1.008f, tween(160, easing = FastOutSlowInEasing)) }
            pulse2Up.join(); pulse2Scale.join()

            val pulse2FadeGlow = launch { glowAlpha.animateTo(0f, tween(340, easing = FastOutSlowInEasing)) }
            val pulse2FadeAlpha = launch { borderAlpha.animateTo(0.82f, tween(340, easing = FastOutSlowInEasing)) }
            val pulse2FadeWidth = launch { borderWidthDp.animateTo(2.0f, tween(340, easing = FastOutSlowInEasing)) }
            val pulse2FadeScale = launch { popScale.animateTo(1.0f, tween(340, easing = FastOutSlowInEasing)) }
            pulse2FadeGlow.join(); pulse2FadeAlpha.join(); pulse2FadeWidth.join(); pulse2FadeScale.join()
        } else if (expirationToken == 0) {
            // Card was revisited after expiring earlier — show crisp edge without re-popping.
            borderAlpha.snapTo(0.78f)
            glowAlpha.snapTo(0f)
            borderWidthDp.snapTo(2.0f)
            popScale.snapTo(1f)
        }
    }

    this
        .graphicsLayer {
            val s = popScale.value
            scaleX = s
            scaleY = s
        }
        .drawWithContent {
            drawContent()
            val bAlpha = borderAlpha.value
            val gAlpha = glowAlpha.value
            if (bAlpha > 0.005f || gAlpha > 0.005f) {
                val radiusPx = cornerRadius.toPx()
                if (gAlpha > 0.005f) {
                    val glowStrokePx = 9.dp.toPx()
                    val halfGlow = glowStrokePx / 2f
                    drawRoundRect(
                        color = alertColor.copy(alpha = gAlpha),
                        topLeft = Offset(halfGlow * 0.25f, halfGlow * 0.25f),
                        size = Size(size.width - halfGlow * 0.5f, size.height - halfGlow * 0.5f),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = glowStrokePx)
                    )
                }
                if (bAlpha > 0.005f) {
                    val strokePx = borderWidthDp.value.dp.toPx().coerceAtLeast(1f)
                    val halfStroke = strokePx / 2f
                    drawRoundRect(
                        color = alertColor.copy(alpha = bAlpha),
                        topLeft = Offset(halfStroke, halfStroke),
                        size = Size(size.width - strokePx, size.height - strokePx),
                        cornerRadius = CornerRadius(radiusPx, radiusPx),
                        style = Stroke(width = strokePx)
                    )
                }
            }
        }
}

/**
 * Opaque dialog allowing the user to enter a custom countdown duration in seconds (1..600)
 * or restore the mode's default duration.
 */
@Composable
fun StudyTimerDurationDialog(
    kind: StudyTimerKind,
    currentDurationSec: Int,
    onDismiss: () -> Unit,
    onSave: (Int) -> Unit,
    onRestoreDefault: () -> Unit
) {
    var textValue by remember(kind, currentDurationSec) { mutableStateOf(currentDurationSec.toString()) }
    val parsedSeconds = remember(textValue) { StudyTimerConfig.parseCustomDurationInput(textValue) }
    val hasError = textValue.isNotBlank() && parsedSeconds == null

    RushDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "${kind.displayName} Timer",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Enter a countdown duration between ${StudyTimerConfig.MIN_DURATION_SEC} and ${StudyTimerConfig.MAX_DURATION_SEC} seconds.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = textValue,
                    onValueChange = { raw ->
                        if (raw.length <= 4 && raw.all { it.isDigit() }) {
                            textValue = raw
                        }
                    },
                    label = { Text("Seconds") },
                    singleLine = true,
                    isError = hasError,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    supportingText = {
                        Text(
                            if (hasError) {
                                "Enter a whole number from ${StudyTimerConfig.MIN_DURATION_SEC} to ${StudyTimerConfig.MAX_DURATION_SEC}."
                            } else {
                                "Default for ${kind.displayName}: ${StudyTimerConfig.formatDurationLabel(kind.defaultDurationSec)}"
                            }
                        )
                    },
                    modifier = Modifier.fillMaxWidth()
                )
                TextButton(
                    onClick = {
                        onRestoreDefault()
                        onDismiss()
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.RestartAlt,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("Restore default (${StudyTimerConfig.formatDurationLabel(kind.defaultDurationSec)})")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    parsedSeconds?.let {
                        onSave(it)
                        onDismiss()
                    }
                },
                enabled = parsedSeconds != null
            ) {
                Text("Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Cancel")
            }
        }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyTimerBar(
    cardKey: String,
    sessionKey: String,
    timerKind: StudyTimerKind,
    enabled: Boolean,
    durationSec: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectDuration: (Int) -> Unit,
    onRestoreDefault: () -> Unit,
    modifier: Modifier = Modifier,
    isAnswerRevealed: Boolean = false,
    onTimerExpired: (String) -> Unit = {},
    onExpiredStateChanged: (Boolean) -> Unit = {}
) {
    val context = LocalContext.current
    val safeDurationSec = StudyTimerConfig.validateDurationSec(durationSec)

    // Single SoundPool per study session, released cleanly when leaving the reviewer.
    val soundPlayer = remember(context) { TimerPopSoundPlayer(context) }
    DisposableEffect(soundPlayer) {
        onDispose { soundPlayer.release() }
    }

    // Non-snapshot session caches prevent write-during-composition side effects and avoid
    // repeated sound/animation triggers when navigating back to an already-expired card.
    val remainingByCard = remember(sessionKey) { HashMap<String, Int>() }
    val expiredByCard = remember(sessionKey) { HashSet<String>() }
    val soundPlayedKeys = remember(sessionKey) { HashSet<String>() }
    val lastDurationByCard = remember(sessionKey) { HashMap<String, Int>() }

    // Keyed intentionally without `enabled` so disabling & re-enabling preserves current card progress
    // and saved duration instead of resetting unexpectedly.
    var remainingSec by remember(cardKey, sessionKey, safeDurationSec) {
        val initial = StudyTimerConfig.computeInitialRemaining(
            isExpired = expiredByCard.contains(cardKey),
            isAnswerRevealed = isAnswerRevealed,
            savedRemainingSec = remainingByCard[cardKey],
            prevDurationSec = lastDurationByCard[cardKey],
            currentDurationSec = safeDurationSec
        )
        mutableIntStateOf(initial)
    }
    var isCardExpired by remember(cardKey, sessionKey, safeDurationSec) {
        val prevDuration = lastDurationByCard[cardKey]
        val durationChanged = prevDuration != null && prevDuration != safeDurationSec
        val expired = if (durationChanged && !isAnswerRevealed) {
            false
        } else {
            expiredByCard.contains(cardKey)
        }
        mutableStateOf(expired)
    }

    var showDurationMenu by remember { mutableStateOf(false) }
    var showCustomDialog by remember { mutableStateOf(false) }
    val latestOnTimerExpired by rememberUpdatedState(onTimerExpired)
    val latestOnExpiredStateChanged by rememberUpdatedState(onExpiredStateChanged)

    LaunchedEffect(cardKey, sessionKey, enabled, safeDurationSec, isAnswerRevealed) {
        soundPlayer.setActiveCardKey(cardKey)

        val prevDuration = lastDurationByCard[cardKey]
        val durationChanged = prevDuration != null && prevDuration != safeDurationSec
        lastDurationByCard[cardKey] = safeDurationSec

        if (durationChanged && !isAnswerRevealed) {
            expiredByCard.remove(cardKey)
            soundPlayedKeys.remove(cardKey)
            remainingByCard[cardKey] = safeDurationSec
            remainingSec = safeDurationSec
            isCardExpired = false
        } else if (!remainingByCard.containsKey(cardKey)) {
            remainingByCard[cardKey] = remainingSec
        }

        latestOnExpiredStateChanged(enabled && isCardExpired)

        if (!enabled || isAnswerRevealed || remainingSec <= 0 || isCardExpired) {
            return@LaunchedEffect
        }

        while (isActive && remainingSec > 0 && !isAnswerRevealed) {
            delay(1000L)
            if (!isActive || isAnswerRevealed) return@LaunchedEffect
            val next = (remainingSec - 1).coerceAtLeast(0)
            remainingSec = next
            remainingByCard[cardKey] = next
        }

        if (isActive && StudyTimerConfig.shouldFireExpiration(
                alreadyExpiredForKey = expiredByCard.contains(cardKey),
                alreadyPlayedSoundForKey = soundPlayedKeys.contains(cardKey),
                enabled = enabled,
                isAnswerRevealed = isAnswerRevealed,
                remainingSec = remainingSec
            )
        ) {
            isCardExpired = true
            expiredByCard.add(cardKey)
            soundPlayedKeys.add(cardKey)
            remainingByCard[cardKey] = 0
            soundPlayer.playPopOnce(cardKey)
            latestOnExpiredStateChanged(true)
            latestOnTimerExpired(cardKey)
        }
    }

    if (showCustomDialog) {
        StudyTimerDurationDialog(
            kind = timerKind,
            currentDurationSec = safeDurationSec,
            onDismiss = { showCustomDialog = false },
            onSave = onSelectDuration,
            onRestoreDefault = onRestoreDefault
        )
    }

    FlowRow(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        modifier = modifier
    ) {
        FilterChip(
            selected = enabled,
            onClick = { onToggleEnabled(!enabled) },
            modifier = Modifier.align(Alignment.CenterVertically),
            leadingIcon = {
                Icon(
                    if (enabled) Icons.Rounded.Timer else Icons.Rounded.TimerOff,
                    contentDescription = "Toggle ${timerKind.displayName} Timer",
                    modifier = Modifier.size(16.dp)
                )
            },
            label = {
                Text(
                    text = when {
                        !enabled -> "Timer Off"
                        isCardExpired || remainingSec == 0 -> "Time's up"
                        isAnswerRevealed -> "${StudyTimerConfig.formatDurationLabel(remainingSec)} (Stopped)"
                        else -> StudyTimerConfig.formatDurationLabel(remainingSec)
                    },
                    fontWeight = if (enabled && remainingSec <= 3 && !isAnswerRevealed) {
                        FontWeight.Bold
                    } else {
                        FontWeight.Medium
                    }
                )
            },
            colors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = if (isCardExpired || remainingSec == 0) {
                    MaterialTheme.colorScheme.errorContainer
                } else {
                    MaterialTheme.colorScheme.secondaryContainer
                },
                selectedLabelColor = if (isCardExpired || remainingSec == 0) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                selectedLeadingIconColor = if (isCardExpired || remainingSec == 0) {
                    MaterialTheme.colorScheme.onErrorContainer
                } else {
                    MaterialTheme.colorScheme.onSecondaryContainer
                },
                labelColor = MaterialTheme.colorScheme.onBackground,
                iconColor = MaterialTheme.colorScheme.onSurfaceVariant
            )
        )

        Box(modifier = Modifier.align(Alignment.CenterVertically)) {
            RushGlassSubSurface(
                shape = RoundedCornerShape(8.dp),
                modifier = Modifier
                    .heightIn(min = 36.dp)
                    .clickable { showDurationMenu = true }
            ) {
                Text(
                    text = "${timerKind.displayName} • ${StudyTimerConfig.formatDurationLabel(safeDurationSec)}",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                )
            }
            DropdownMenu(
                expanded = showDurationMenu,
                onDismissRequest = { showDurationMenu = false }
            ) {
                Text(
                    text = "${timerKind.displayName} Timer",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp)
                )
                HorizontalDivider()
                timerKind.presetsSec.forEach { sec ->
                    DropdownMenuItem(
                        text = { Text(StudyTimerConfig.formatDurationLabel(sec)) },
                        trailingIcon = if (sec == safeDurationSec) {
                            {
                                Icon(
                                    imageVector = Icons.Rounded.Check,
                                    contentDescription = "Selected",
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                        } else {
                            null
                        },
                        onClick = {
                            showDurationMenu = false
                            onSelectDuration(sec)
                        }
                    )
                }
                HorizontalDivider()
                DropdownMenuItem(
                    text = { Text("Custom duration...") },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    onClick = {
                        showDurationMenu = false
                        showCustomDialog = true
                    }
                )
                DropdownMenuItem(
                    text = {
                        Text("Restore default (${StudyTimerConfig.formatDurationLabel(timerKind.defaultDurationSec)})")
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = Icons.Rounded.RestartAlt,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    enabled = safeDurationSec != timerKind.defaultDurationSec,
                    onClick = {
                        showDurationMenu = false
                        onRestoreDefault()
                    }
                )
            }
        }
    }
}

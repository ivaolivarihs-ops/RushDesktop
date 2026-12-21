package com.rush.flashcards.ui.components

import android.media.AudioManager
import android.media.ToneGenerator
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TimerOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext

val TIMER_DURATIONS = listOf(10, 15, 20, 30, 40)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StudyTimerBar(
    cardKey: String,
    sessionKey: String,
    enabled: Boolean,
    durationSec: Int,
    onToggleEnabled: (Boolean) -> Unit,
    onSelectDuration: (Int) -> Unit,
    modifier: Modifier = Modifier,
    isAnswerRevealed: Boolean = false,
    onTimerExpired: () -> Unit = {}
) {
    val remainingByCard = remember(sessionKey) { mutableStateMapOf<String, Int>() }
    val expiredByCard = remember(sessionKey) { mutableStateMapOf<String, Boolean>() }
    val lastDurationByCard = remember(sessionKey) { mutableStateMapOf<String, Int>() }

    var remainingSec by remember(cardKey, sessionKey, enabled, durationSec) {
        val expired = expiredByCard[cardKey] == true
        val prevDuration = lastDurationByCard[cardKey]
        val initial = when {
            expired -> 0
            isAnswerRevealed -> remainingByCard[cardKey] ?: durationSec
            prevDuration != null && prevDuration != durationSec -> durationSec
            else -> remainingByCard[cardKey] ?: durationSec
        }
        lastDurationByCard[cardKey] = durationSec
        remainingByCard[cardKey] = initial
        mutableIntStateOf(initial)
    }
    var expiredFiredForKey by remember(cardKey, sessionKey, enabled, durationSec) {
        mutableStateOf(expiredByCard[cardKey] == true)
    }
    var showDurationMenu by remember { mutableStateOf(false) }
    val latestOnTimerExpired by rememberUpdatedState(onTimerExpired)

    LaunchedEffect(cardKey, sessionKey, enabled, durationSec, isAnswerRevealed) {
        if (!enabled || isAnswerRevealed || remainingSec <= 0 || expiredFiredForKey) {
            return@LaunchedEffect
        }
        while (remainingSec > 0 && !isAnswerRevealed) {
            delay(1000L)
            if (isAnswerRevealed) return@LaunchedEffect
            remainingSec = (remainingSec - 1).coerceAtLeast(0)
            remainingByCard[cardKey] = remainingSec
        }
        if (remainingSec == 0 && !isAnswerRevealed && !expiredFiredForKey) {
            expiredFiredForKey = true
            expiredByCard[cardKey] = true
            remainingByCard[cardKey] = 0
            latestOnTimerExpired()
            withContext(NonCancellable) {
                runCatching {
                    val tone = ToneGenerator(AudioManager.STREAM_NOTIFICATION, 55)
                    try {
                        tone.startTone(ToneGenerator.TONE_PROP_BEEP, 160)
                        delay(180L)
                    } finally {
                        tone.release()
                    }
                }
            }
        }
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
                        contentDescription = "Toggle Timer",
                        modifier = Modifier.size(16.dp)
                    )
                },
                label = {
                    Text(
                        when {
                            !enabled -> "Timer Off"
                            remainingSec == 0 -> "Time's up"
                            isAnswerRevealed -> "${remainingSec}s (Stopped)"
                            else -> "${remainingSec}s"
                        },
                        fontWeight = if (enabled && remainingSec <= 3 && !isAnswerRevealed) FontWeight.Bold else FontWeight.Medium
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = if (remainingSec == 0) {
                        MaterialTheme.colorScheme.errorContainer
                    } else {
                        MaterialTheme.colorScheme.secondaryContainer
                    },
                    selectedLabelColor = if (remainingSec == 0) {
                        MaterialTheme.colorScheme.onErrorContainer
                    } else {
                        MaterialTheme.colorScheme.onSecondaryContainer
                    },
                    selectedLeadingIconColor = if (remainingSec == 0) {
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
                        "${durationSec}s",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
                    )
                }
                DropdownMenu(expanded = showDurationMenu, onDismissRequest = { showDurationMenu = false }) {
                    TIMER_DURATIONS.forEach { sec ->
                        DropdownMenuItem(
                            text = { Text("$sec seconds") },
                            onClick = {
                                showDurationMenu = false
                                onSelectDuration(sec)
                            }
                        )
                    }
                }
        }
    }
}

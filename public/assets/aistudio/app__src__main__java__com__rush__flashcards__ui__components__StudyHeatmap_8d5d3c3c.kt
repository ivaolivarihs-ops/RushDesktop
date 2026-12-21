package com.rush.flashcards.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.time.temporal.TemporalAdjusters
import java.util.Locale

@Composable
fun StudyHeatmap(
    dailyCounts: Map<LocalDate, Int>,
    totalCardsInCollection: Int = 0,
    onTitleClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now() }
    var selectedYear by remember { mutableIntStateOf(today.year) }
    var selectedDate by remember { mutableStateOf(today) }

    val earliestYear = remember(dailyCounts, today) {
        (dailyCounts.keys.minOfOrNull { it.year } ?: today.year).coerceAtMost(today.year)
    }

    val yearStats = remember(dailyCounts, selectedYear, totalCardsInCollection, today) {
        DeckOrganizer.computeYearlyHeatmapStats(
            dailyCounts = dailyCounts,
            selectedYear = selectedYear,
            totalCardsInCollection = totalCardsInCollection,
            today = today
        )
    }

    val jan1 = remember(selectedYear) { LocalDate.of(selectedYear, 1, 1) }
    val dec31 = remember(selectedYear) { LocalDate.of(selectedYear, 12, 31) }
    val gridStartMonday = remember(jan1) {
        jan1.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    }
    val gridEndSunday = remember(dec31) {
        dec31.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
    }

    val weekMondays = remember(gridStartMonday, gridEndSunday) {
        buildList {
            var cur = gridStartMonday
            while (!cur.isAfter(gridEndSunday)) {
                add(cur)
                cur = cur.plusWeeks(1)
            }
        }
    }

    val scrollState = rememberScrollState()
    LaunchedEffect(selectedYear, weekMondays.size) {
        if (selectedYear == today.year) {
            scrollState.scrollTo(scrollState.maxValue)
        } else {
            scrollState.scrollTo(0)
        }
    }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy") }
    val selectedCount = if (selectedDate.isAfter(today)) 0 else (dailyCounts[selectedDate] ?: 0)
    val tokens = LocalRushThemeTokens.current
    val emptyCellColor = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }

    RushModernCard(
        shape = RoundedCornerShape(18.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = if (onTitleClick != null) {
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onTitleClick)
                            .padding(horizontal = 4.dp, vertical = 2.dp)
                    } else {
                        Modifier
                    }
                ) {
                    Text(
                        "Study Activity",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (onTitleClick != null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface
                    )
                    if (onTitleClick != null) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Open Statistics",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    val canPrev = selectedYear > earliestYear - 5
                    IconButton(
                        onClick = {
                            selectedYear -= 1
                            selectedDate = LocalDate.of(selectedYear, 1, 1)
                        },
                        enabled = canPrev,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Previous Year",
                            tint = if (canPrev) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                    Text(
                        text = selectedYear.toString(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    val canNext = selectedYear < today.year
                    IconButton(
                        onClick = {
                            if (selectedYear < today.year) {
                                selectedYear += 1
                                selectedDate = if (selectedYear == today.year) today else LocalDate.of(selectedYear, 1, 1)
                            }
                        },
                        enabled = canNext,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Next Year",
                            tint = if (canNext) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                }
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                HeatmapStatTile(
                    label = "Year",
                    value = yearStats.year.toString(),
                    modifier = Modifier.weight(1f)
                )
                HeatmapStatTile(
                    label = "Cards",
                    value = yearStats.totalCardsInCollection.toString(),
                    modifier = Modifier.weight(1f)
                )
                HeatmapStatTile(
                    label = "Active Days",
                    value = yearStats.activeStudyDays.toString(),
                    modifier = Modifier.weight(1f)
                )
                HeatmapStatTile(
                    label = "Streak",
                    value = "${yearStats.currentStreak}d",
                    modifier = Modifier.weight(1f)
                )
                HeatmapStatTile(
                    label = "Studied",
                    value = yearStats.cardsStudiedInYear.toString(),
                    modifier = Modifier.weight(1f)
                )
            }

            Row(modifier = Modifier.fillMaxWidth()) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(3.dp),
                    modifier = Modifier.padding(top = 18.dp, end = 6.dp)
                ) {
                    val dayLabels = listOf("M", "", "W", "", "F", "", "S")
                    dayLabels.forEach { label ->
                        Box(
                            contentAlignment = Alignment.CenterEnd,
                            modifier = Modifier.height(12.dp)
                        ) {
                            if (label.isNotEmpty()) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                }

                Column(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(scrollState)
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        var lastMonth = -1
                        weekMondays.forEach { weekMonday ->
                            val labelMonth = if (weekMonday.year == selectedYear) {
                                weekMonday.monthValue
                            } else if (weekMonday.plusDays(6).year == selectedYear) {
                                weekMonday.plusDays(6).monthValue
                            } else {
                                -1
                            }
                            val showMonth = labelMonth != -1 && labelMonth != lastMonth
                            if (showMonth) lastMonth = labelMonth

                            Box(modifier = Modifier.width(12.dp).height(15.dp)) {
                                if (showMonth) {
                                    val monthName = weekMonday.plusDays(if (weekMonday.year == selectedYear) 0 else 6)
                                        .month.getDisplayName(TextStyle.SHORT, Locale.getDefault())
                                    Text(
                                        text = monthName,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        softWrap = false,
                                        maxLines = 1,
                                        overflow = TextOverflow.Visible
                                    )
                                }
                            }
                        }
                    }

                    Spacer(Modifier.height(3.dp))

                    Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                        weekMondays.forEach { weekMonday ->
                            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                for (d in 0 until 7) {
                                    val cellDate = weekMonday.plusDays(d.toLong())
                                    val inSelectedYear = cellDate.year == selectedYear
                                    val isFuture = cellDate.isAfter(today)
                                    val count = if (!inSelectedYear || isFuture) 0 else (dailyCounts[cellDate] ?: 0)
                                    val isSelected = inSelectedYear && cellDate == selectedDate

                                    val bgColor = when {
                                        !inSelectedYear -> emptyCellColor.copy(alpha = if (tokens.isGlossy && tokens.isDark) 0.04f else 0.12f)
                                        isFuture -> emptyCellColor.copy(alpha = if (tokens.isGlossy && tokens.isDark) 0.08f else 0.25f)
                                        count == 0 -> emptyCellColor
                                        count <= 4 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.30f)
                                        count <= 14 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.55f)
                                        count <= 29 -> MaterialTheme.colorScheme.primary.copy(alpha = 0.78f)
                                        else -> MaterialTheme.colorScheme.primary
                                    }

                                    Box(
                                        modifier = Modifier
                                            .size(12.dp)
                                            .clip(RoundedCornerShape(3.dp))
                                            .background(bgColor)
                                            .then(
                                                if (isSelected) {
                                                    Modifier.border(
                                                        1.5.dp,
                                                        MaterialTheme.colorScheme.onSurface,
                                                        RoundedCornerShape(3.dp)
                                                    )
                                                } else {
                                                    Modifier
                                                }
                                            )
                                            .clickable(enabled = inSelectedYear && !isFuture) {
                                                selectedDate = cellDate
                                            }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    "${selectedDate.format(dateFormatter)}: $selectedCount card${if (selectedCount == 1) "" else "s"} studied",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Less", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf(0f, 0.30f, 0.55f, 0.78f, 1f).forEach { alpha ->
                        val c = if (alpha == 0f) emptyCellColor else MaterialTheme.colorScheme.primary.copy(alpha = alpha)
                        Box(modifier = Modifier.size(9.dp).clip(RoundedCornerShape(2.dp)).background(c))
                    }
                    Text("More", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun HeatmapStatTile(
    label: String,
    value: String,
    modifier: Modifier = Modifier
) {
    RushGlassSubSurface(
        shape = RoundedCornerShape(10.dp),
        modifier = modifier
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 8.dp, vertical = 8.dp)
        ) {
            Text(
                text = value,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center
            )
        }
    }
}

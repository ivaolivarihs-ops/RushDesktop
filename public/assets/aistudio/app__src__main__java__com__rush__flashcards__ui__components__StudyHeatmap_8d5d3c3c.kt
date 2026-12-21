package com.rush.flashcards.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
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

private val HEATMAP_CELL_SIZE = 12.dp
private val HEATMAP_CELL_GAP = 3.dp
private val HEATMAP_CELL_STEP = HEATMAP_CELL_SIZE + HEATMAP_CELL_GAP
private val HEATMAP_CORNER_RADIUS = 3.dp
private val HEATMAP_BORDER_STROKE = 1.5.dp
private val HEATMAP_GRID_HEIGHT = HEATMAP_CELL_SIZE * 7 + HEATMAP_CELL_GAP * 6

private class HeatmapCellData(
    val date: LocalDate,
    val inSelectedYear: Boolean,
    val isFuture: Boolean,
    val level: Int // -2 out-of-year, -1 future, 0 empty, 1..4 intensity
)

private class HeatmapGridData(
    val weekCount: Int,
    val cells: List<HeatmapCellData>,
    val monthLabels: List<Pair<Int, String>>
)

@Composable
fun StudyHeatmap(
    dailyCounts: Map<LocalDate, Int>,
    totalCardsInCollection: Int = 0,
    onTitleClick: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val today = remember { LocalDate.now() }
    var selectedYear by rememberSaveable { mutableIntStateOf(today.year) }
    var selectedDateEpoch by rememberSaveable { mutableLongStateOf(today.toEpochDay()) }
    val selectedDate = remember(selectedDateEpoch) { LocalDate.ofEpochDay(selectedDateEpoch) }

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

    val gridData = remember(dailyCounts, selectedYear, today) {
        val jan1 = LocalDate.of(selectedYear, 1, 1)
        val dec31 = LocalDate.of(selectedYear, 12, 31)
        val gridStartMonday = jan1.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
        val gridEndSunday = dec31.with(TemporalAdjusters.nextOrSame(DayOfWeek.SUNDAY))
        val locale = Locale.getDefault()

        val cells = ArrayList<HeatmapCellData>(54 * 7)
        val monthLabels = ArrayList<Pair<Int, String>>(12)
        var lastMonth = -1
        var weekIndex = 0
        var weekMonday = gridStartMonday

        while (!weekMonday.isAfter(gridEndSunday)) {
            val labelDate = if (weekMonday.year == selectedYear) {
                weekMonday
            } else {
                val weekSunday = weekMonday.plusDays(6)
                if (weekSunday.year == selectedYear) weekSunday else null
            }
            if (labelDate != null && labelDate.monthValue != lastMonth) {
                lastMonth = labelDate.monthValue
                monthLabels.add(weekIndex to labelDate.month.getDisplayName(TextStyle.SHORT, locale))
            }

            for (d in 0 until 7) {
                val cellDate = weekMonday.plusDays(d.toLong())
                val inSelectedYear = cellDate.year == selectedYear
                val isFuture = cellDate.isAfter(today)
                val count = if (!inSelectedYear || isFuture) 0 else (dailyCounts[cellDate] ?: 0)
                val level = when {
                    !inSelectedYear -> -2
                    isFuture -> -1
                    count == 0 -> 0
                    count <= 4 -> 1
                    count <= 14 -> 2
                    count <= 29 -> 3
                    else -> 4
                }
                cells.add(
                    HeatmapCellData(
                        date = cellDate,
                        inSelectedYear = inSelectedYear,
                        isFuture = isFuture,
                        level = level
                    )
                )
            }

            weekMonday = weekMonday.plusWeeks(1)
            weekIndex += 1
        }

        HeatmapGridData(
            weekCount = weekIndex,
            cells = cells,
            monthLabels = monthLabels
        )
    }

    val scrollState = rememberScrollState()
    var lastAutoScrolledYear by rememberSaveable { mutableStateOf<Int?>(null) }
    LaunchedEffect(selectedYear, gridData.weekCount) {
        if (lastAutoScrolledYear != selectedYear) {
            if (selectedYear == today.year) {
                scrollState.scrollTo(scrollState.maxValue)
            } else {
                scrollState.scrollTo(0)
            }
            lastAutoScrolledYear = selectedYear
        }
    }

    val dateFormatter = remember { DateTimeFormatter.ofPattern("MMM d, yyyy") }
    val selectedCount = if (selectedDate.isAfter(today)) 0 else (dailyCounts[selectedDate] ?: 0)
    val tokens = LocalRushThemeTokens.current
    val primaryColor = MaterialTheme.colorScheme.primary
    val onSurfaceColor = MaterialTheme.colorScheme.onSurface
    val emptyCellColor = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val outOfYearColor = remember(emptyCellColor, tokens.isGlossy, tokens.isDark) {
        emptyCellColor.copy(alpha = if (tokens.isGlossy && tokens.isDark) 0.04f else 0.12f)
    }
    val futureCellColor = remember(emptyCellColor, tokens.isGlossy, tokens.isDark) {
        emptyCellColor.copy(alpha = if (tokens.isGlossy && tokens.isDark) 0.08f else 0.25f)
    }
    val level1Color = remember(primaryColor) { primaryColor.copy(alpha = 0.30f) }
    val level2Color = remember(primaryColor) { primaryColor.copy(alpha = 0.55f) }
    val level3Color = remember(primaryColor) { primaryColor.copy(alpha = 0.78f) }
    val level4Color = primaryColor
    val gridWidth = remember(gridData.weekCount) {
        if (gridData.weekCount <= 0) 0.dp
        else HEATMAP_CELL_SIZE * gridData.weekCount + HEATMAP_CELL_GAP * (gridData.weekCount - 1)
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
                        color = if (onTitleClick != null) primaryColor else onSurfaceColor
                    )
                    if (onTitleClick != null) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Open Statistics",
                            tint = primaryColor,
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
                            selectedDateEpoch = LocalDate.of(selectedYear, 1, 1).toEpochDay()
                        },
                        enabled = canPrev,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowLeft,
                            contentDescription = "Previous Year",
                            tint = if (canPrev) onSurfaceColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
                        )
                    }
                    Text(
                        text = selectedYear.toString(),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = primaryColor
                    )
                    val canNext = selectedYear < today.year
                    IconButton(
                        onClick = {
                            if (selectedYear < today.year) {
                                selectedYear += 1
                                selectedDateEpoch = if (selectedYear == today.year) {
                                    today.toEpochDay()
                                } else {
                                    LocalDate.of(selectedYear, 1, 1).toEpochDay()
                                }
                            }
                        },
                        enabled = canNext,
                        modifier = Modifier.size(30.dp)
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.KeyboardArrowRight,
                            contentDescription = "Next Year",
                            tint = if (canNext) onSurfaceColor else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f)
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
                    verticalArrangement = Arrangement.spacedBy(HEATMAP_CELL_GAP),
                    modifier = Modifier.padding(top = 18.dp, end = 6.dp)
                ) {
                    val dayLabels = remember { listOf("M", "", "W", "", "F", "", "S") }
                    dayLabels.forEach { label ->
                        Box(
                            contentAlignment = Alignment.CenterEnd,
                            modifier = Modifier.height(HEATMAP_CELL_SIZE)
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
                    Box(
                        modifier = Modifier
                            .width(gridWidth)
                            .height(15.dp)
                    ) {
                        gridData.monthLabels.forEach { (weekIndex, monthName) ->
                            Text(
                                text = monthName,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                softWrap = false,
                                maxLines = 1,
                                overflow = TextOverflow.Visible,
                                modifier = Modifier.offset(x = HEATMAP_CELL_STEP * weekIndex)
                            )
                        }
                    }

                    Spacer(Modifier.height(HEATMAP_CELL_GAP))

                    Canvas(
                        modifier = Modifier
                            .width(gridWidth)
                            .height(HEATMAP_GRID_HEIGHT)
                            .semantics {
                                contentDescription = "Study activity heatmap for $selectedYear"
                            }
                            .pointerInput(gridData) {
                                val cellPx = HEATMAP_CELL_SIZE.toPx()
                                val stepPx = HEATMAP_CELL_STEP.toPx()
                                detectTapGestures { offset ->
                                    val col = (offset.x / stepPx).toInt()
                                    val row = (offset.y / stepPx).toInt()
                                    if (col in 0 until gridData.weekCount && row in 0 until 7) {
                                        val localX = offset.x - col * stepPx
                                        val localY = offset.y - row * stepPx
                                        if (localX in 0f..cellPx && localY in 0f..cellPx) {
                                            val cell = gridData.cells[col * 7 + row]
                                            if (cell.inSelectedYear && !cell.isFuture) {
                                                selectedDateEpoch = cell.date.toEpochDay()
                                            }
                                        }
                                    }
                                }
                            }
                    ) {
                        val cellPx = HEATMAP_CELL_SIZE.toPx()
                        val stepPx = HEATMAP_CELL_STEP.toPx()
                        val cornerPx = HEATMAP_CORNER_RADIUS.toPx()
                        val strokePx = HEATMAP_BORDER_STROKE.toPx()
                        val halfStroke = strokePx / 2f
                        val cellDrawSize = Size(cellPx, cellPx)
                        val borderDrawSize = Size(cellPx - strokePx, cellPx - strokePx)
                        val cellCorner = CornerRadius(cornerPx, cornerPx)
                        val borderStroke = Stroke(width = strokePx)
                        val cells = gridData.cells

                        for (col in 0 until gridData.weekCount) {
                            val x = col * stepPx
                            val colBase = col * 7
                            for (row in 0 until 7) {
                                val y = row * stepPx
                                val cell = cells[colBase + row]
                                val bgColor = when (cell.level) {
                                    -2 -> outOfYearColor
                                    -1 -> futureCellColor
                                    0 -> emptyCellColor
                                    1 -> level1Color
                                    2 -> level2Color
                                    3 -> level3Color
                                    else -> level4Color
                                }
                                drawRoundRect(
                                    color = bgColor,
                                    topLeft = Offset(x, y),
                                    size = cellDrawSize,
                                    cornerRadius = cellCorner
                                )
                                if (cell.inSelectedYear && cell.date.toEpochDay() == selectedDateEpoch) {
                                    drawRoundRect(
                                        color = onSurfaceColor,
                                        topLeft = Offset(x + halfStroke, y + halfStroke),
                                        size = borderDrawSize,
                                        cornerRadius = cellCorner,
                                        style = borderStroke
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
                    color = primaryColor,
                    fontWeight = FontWeight.Medium
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(3.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("Less", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    listOf(emptyCellColor, level1Color, level2Color, level3Color, level4Color).forEach { c ->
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

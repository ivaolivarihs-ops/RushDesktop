package com.rush.flashcards.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.DiagnosticQuestionResultEntity
import com.rush.flashcards.domain.DiagnosticCategoryLevel
import com.rush.flashcards.domain.DiagnosticCategoryPerformance
import com.rush.flashcards.domain.DiagnosticEngine
import com.rush.flashcards.domain.DiagnosticResultsReport
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.theme.LocalRushThemeTokens
import java.text.DateFormat
import java.util.Date

@Composable
fun DiagnosticResultsScreen(
    initialAssessmentId: String?,
    report: DiagnosticResultsReport?,
    isLoading: Boolean,
    categories: List<CategoryEntity>,
    onLoadReport: (String?) -> Unit,
    onAssignCategory: (assessmentId: String, cardId: String, categoryId: String) -> Unit,
    onOpenDeck: (String) -> Unit,
    onRetakeOrOpenIntro: () -> Unit,
    onNavigateHome: () -> Unit
) {
    LaunchedEffect(initialAssessmentId) {
        onLoadReport(initialAssessmentId)
    }

    var assigningQuestion by remember { mutableStateOf<DiagnosticQuestionResultEntity?>(null) }
    var showAnswerReview by remember { mutableStateOf(false) }
    val dateFmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    if (isLoading && report == null) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                CircularProgressIndicator()
                Text("Analyzing diagnostic results...", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        return
    }

    if (report == null) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(24.dp)) {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Icon(Icons.Rounded.Assessment, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(36.dp))
                    Text("No Completed Assessments Yet", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        "Complete your first Smart Weekly Diagnostic Assessment to view category mastery, discovery stats, and personalized recommendations.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(onClick = onRetakeOrOpenIntro) {
                        Text("Go to Diagnostic Overview")
                    }
                }
            }
        }
        return
    }

    val assessment = report.assessment

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        // Past assessment selector when history has 2+ runs
        if (report.allCompletedHistory.size > 1) {
            item {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    report.allCompletedHistory.forEachIndexed { idx, past ->
                        val selected = past.id == assessment.id
                        FilterChip(
                            selected = selected,
                            onClick = { onLoadReport(past.id) },
                            label = {
                                val prefix = if (idx == 0) "Latest" else "#${report.allCompletedHistory.size - idx}"
                                Text("$prefix • ${past.accuracyPercent}%")
                            }
                        )
                    }
                }
            }
        }

        // Overall Summary Card + Week-over-Week Trend
        item {
            val accColor = when {
                assessment.accuracyPercent >= 80 -> CramColors.Easy
                assessment.accuracyPercent >= 60 -> CramColors.Moderate
                else -> CramColors.Difficult
            }
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Weekly Diagnostic Summary",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = dateFmt.format(Date(assessment.completedAt ?: assessment.startedAt)),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "${assessment.accuracyPercent}%",
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = accColor
                        )
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        DiagnosticSummaryMetric(
                            label = "Correct",
                            value = "${assessment.correctCount}/${assessment.totalQuestions}",
                            valueColor = CramColors.Easy,
                            modifier = Modifier.weight(1f)
                        )
                        DiagnosticSummaryMetric(
                            label = "Incorrect",
                            value = "${assessment.incorrectCount}",
                            valueColor = CramColors.Difficult,
                            modifier = Modifier.weight(1f)
                        )
                        DiagnosticSummaryMetric(
                            label = "Unanswered",
                            value = "${assessment.unansweredCount}",
                            valueColor = CramColors.Moderate,
                            modifier = Modifier.weight(1f)
                        )
                    }

                    report.weekComparison?.let { cmp ->
                        val deltaSign = if (cmp.accuracyDelta >= 0) "+" else ""
                        val deltaColor = if (cmp.accuracyDelta >= 0) CramColors.Easy else CramColors.Difficult
                        RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Text(
                                    text = "Week-over-Week Trend (vs ${cmp.previousAccuracyPercent}%)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                Text(
                                    text = "$deltaSign${cmp.accuracyDelta}%",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = deltaColor
                                )
                            }
                        }
                    }
                }
            }
        }

        // Category Performance Analysis (strictly excludes Uncategorized items and marks <3 as Insufficient Data)
        item {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Category, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Category Performance",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    Text(
                        text = "Categories require at least ${DiagnosticEngine.MIN_CATEGORY_SAMPLE} questions to classify Weakness (<60%), Developing (60–79%), or Proficient (80–100%). Uncategorized items are excluded from weakness scoring.",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    if (report.categoryPerformances.isEmpty()) {
                        Text(
                            text = "No categorized questions appeared in this assessment yet.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        report.categoryPerformances.forEach { catPerf ->
                            CategoryPerformanceRow(catPerf)
                        }
                    }
                }
            }
        }

        // Difficulty Breakdown + Never Taken Discovery (kept separate from category weakness)
        item {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Pool & Discovery Breakdown",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    report.classificationBreakdowns.forEach { item ->
                        RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 12.dp, vertical = 10.dp)
                            ) {
                                Column {
                                    Text(
                                        text = item.classification.label,
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${item.correctCount}/${item.totalCount} correct • ${item.unansweredCount} timed out",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Text(
                                    text = "${item.accuracyPercent}%",
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        DiagnosticSummaryMetric(
                            label = "New Categorized",
                            value = "${assessment.discoveredCategorizedCount}",
                            valueColor = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.weight(1f)
                        )
                        DiagnosticSummaryMetric(
                            label = "Uncategorized",
                            value = "${report.uncategorizedResults.size}",
                            valueColor = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        // Uncategorized Questions Quick Assignment
        if (report.uncategorizedResults.isNotEmpty()) {
            item {
                RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Uncategorized Questions (${report.uncategorizedResults.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "${report.uncategorizedCorrectCount} correct, ${report.uncategorizedIncorrectCount} missed. Assign categories below to include them in future weakness analysis without changing deck or card text.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )

                        report.uncategorizedResults.forEach { q ->
                            RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = q.questionTextSnapshot,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${q.sourceDeckTitleSnapshot} • ${if (q.isCorrect) "Correct" else if (q.isUnanswered) "Unanswered" else "Incorrect"}",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { assigningQuestion = q },
                                        enabled = categories.isNotEmpty(),
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("Assign", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Recurring Mistakes
        if (report.recurringMistakes.isNotEmpty()) {
            item {
                RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Recurring Mistakes",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        report.recurringMistakes.forEach { mistake ->
                            RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clickable { onOpenDeck(mistake.deckId) }
                                        .padding(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = mistake.questionPreview,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.Medium,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = "${mistake.deckTitle}${mistake.categoryName?.let { " • $it" } ?: ""} • Missed ${mistake.missedCount}/${mistake.totalAppearances} times",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = CramColors.Difficult
                                        )
                                    }
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                                        contentDescription = "Open Deck",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        modifier = Modifier.size(18.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // Actionable Recommendations
        item {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                        Text(
                            text = "Recommended Review",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                    if (report.recommendations.isEmpty()) {
                        Text(
                            text = "Strong result — no decks require immediate follow-up from this diagnostic.",
                            style = MaterialTheme.typography.bodySmall,
                            color = CramColors.Easy
                        )
                    } else {
                        report.recommendations.forEach { rec ->
                            RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(12.dp)
                                ) {
                                    Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            text = rec.deckTitle,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                        Text(
                                            text = rec.reason,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (rec.level == DiagnosticCategoryLevel.WEAKNESS) CramColors.Difficult
                                            else MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    FilledTonalButton(
                                        onClick = { onOpenDeck(rec.deckId) },
                                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                                    ) {
                                        Text("Open Deck", style = MaterialTheme.typography.labelMedium)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Expandable Question-by-Question Review
        item {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Question Review (${report.results.size})",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        TextButton(onClick = { showAnswerReview = !showAnswerReview }) {
                            Text(if (showAnswerReview) "Hide" else "Show Answers")
                        }
                    }
                    if (showAnswerReview) {
                        report.results.forEach { q ->
                            val choices = DiagnosticEngine.decodeChoices(q.choicesJsonSnapshot)
                            val correctDisplay = DiagnosticEngine.formatCorrectAnswerDisplay(q.correctAnswerSnapshot, choices)
                            val statusText = when {
                                q.isCorrect -> "Correct"
                                q.isUnanswered -> "Unanswered (60s expired)"
                                else -> "Incorrect (picked ${q.selectedAnswer ?: "-"})"
                            }
                            val statusColor = when {
                                q.isCorrect -> CramColors.Easy
                                q.isUnanswered -> CramColors.Moderate
                                else -> CramColors.Difficult
                            }
                            RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                                Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "${q.orderIndex + 1}. ${q.questionTextSnapshot}",
                                        style = MaterialTheme.typography.bodySmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = statusText,
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = statusColor
                                    )
                                    Text(
                                        text = "Correct Answer: $correctDisplay",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    if (q.rationaleSnapshot.isNotBlank()) {
                                        Text(
                                            text = q.rationaleSnapshot,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        item {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(
                    onClick = onRetakeOrOpenIntro,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Diagnostic Home")
                }
                Button(
                    onClick = onNavigateHome,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Done")
                }
            }
        }
    }

    assigningQuestion?.let { target ->
        AlertDialog(
            onDismissRequest = { assigningQuestion = null },
            title = { Text("Assign Category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        text = target.questionTextSnapshot,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                    HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                    categories.filter { it.deletedAt == null }.forEach { cat ->
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable {
                                    onAssignCategory(assessment.id, target.cardId, cat.id)
                                    assigningQuestion = null
                                }
                                .padding(horizontal = 8.dp, vertical = 10.dp)
                        ) {
                            Text(
                                text = cat.name,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { assigningQuestion = null }) {
                    Text("Cancel")
                }
            }
        )
    }
}

@Composable
private fun DiagnosticSummaryMetric(
    label: String,
    value: String,
    valueColor: Color,
    modifier: Modifier = Modifier
) {
    RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = modifier) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(10.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp)
        ) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = valueColor)
        }
    }
}

@Composable
private fun CategoryPerformanceRow(catPerf: DiagnosticCategoryPerformance) {
    val tokens = LocalRushThemeTokens.current
    val trackColor = if (tokens.isGlossy && tokens.isDark) {
        Color.White.copy(alpha = 0.14f)
    } else {
        MaterialTheme.colorScheme.surfaceVariant
    }
    val levelColor = when (catPerf.level) {
        DiagnosticCategoryLevel.WEAKNESS -> CramColors.Difficult
        DiagnosticCategoryLevel.DEVELOPING -> CramColors.Moderate
        DiagnosticCategoryLevel.PROFICIENT -> CramColors.Easy
        DiagnosticCategoryLevel.INSUFFICIENT_DATA -> MaterialTheme.colorScheme.onSurfaceVariant
    }

    RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = catPerf.categoryName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "${catPerf.level.label} • ${catPerf.accuracyPercent}%",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Bold,
                    color = levelColor
                )
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(8.dp)
                    .clip(RoundedCornerShape(4.dp))
                    .background(trackColor)
            ) {
                if (catPerf.accuracyPercent > 0) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth((catPerf.accuracyPercent.coerceIn(0, 100)) / 100f)
                            .fillMaxHeight()
                            .clip(RoundedCornerShape(4.dp))
                            .background(levelColor)
                    )
                }
            }

            val subParts = buildList {
                add("${catPerf.correctCount}/${catPerf.totalCount} correct")
                if (catPerf.discoveredNewCount > 0) add("${catPerf.discoveredNewCount} newly discovered")
                catPerf.accuracyDelta?.let { d ->
                    val sign = if (d >= 0) "+" else ""
                    add("${sign}${d}% vs prior")
                }
            }
            Text(
                text = subParts.joinToString(" • "),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

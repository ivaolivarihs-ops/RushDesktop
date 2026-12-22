package com.rush.flashcards.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.DiagnosticAssessmentEntity
import com.rush.flashcards.domain.DiagnosticPoolPreview
import com.rush.flashcards.domain.HomeDiagnosticState
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.guide.guideTarget
import java.text.DateFormat
import java.util.Date

@Composable
fun DiagnosticIntroScreen(
    homeState: HomeDiagnosticState,
    poolPreview: DiagnosticPoolPreview?,
    completedHistory: List<DiagnosticAssessmentEntity>,
    isStarting: Boolean,
    onRefreshPreview: () -> Unit,
    onStartOrResume: () -> Unit,
    onOpenResults: (String?) -> Unit,
    onNavigateBack: () -> Unit
) {
    LaunchedEffect(Unit) {
        onRefreshPreview()
    }

    val dateFmt = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

    LazyColumn(
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
        modifier = Modifier.fillMaxSize()
    ) {
        item {
            RushModernCard(
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .guideTarget(GuideTargets.DIAGNOSTIC_INTRO_CARD)
            ) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Assessment,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(26.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Smart Weekly Diagnostic Assessment",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = homeState.statusBadgeText,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (homeState.isDue) MaterialTheme.colorScheme.error else CramColors.Easy
                            )
                        }
                    }

                    Text(
                        text = "Adaptive weekly evaluation reusing your Multiple Choice cards across decks without modifying your normal FSRS schedule. Identifies category weaknesses, tracks week-over-week growth, and discovers unattempted cards.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        DiagnosticRuleTile(
                            label = "Questions",
                            value = if (poolPreview != null) "${poolPreview.plannedTotal}" else "Up to 20",
                            sub = "Adaptive MCQs",
                            modifier = Modifier.weight(1f)
                        )
                        DiagnosticRuleTile(
                            label = "Timer",
                            value = "60s",
                            sub = "Per question",
                            modifier = Modifier.weight(1f)
                        )
                        DiagnosticRuleTile(
                            label = "Cadence",
                            value = "7 days",
                            sub = "Weekly check",
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
        }

        item {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Diagnostic Pool & Composition",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    if (poolPreview == null) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.padding(vertical = 8.dp)
                        ) {
                            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                            Text(
                                text = "Scanning eligible Multiple Choice cards...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    } else if (poolPreview.eligibleTotal == 0) {
                        RushGlassSubSurface(shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth()) {
                            Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(
                                    text = "No Eligible Multiple Choice Cards Found",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                val easyNote = if (poolPreview.excludedEasyCount > 0) {
                                    " (${poolPreview.excludedEasyCount} card(s) marked Easy are excluded from weekly diagnostics.)"
                                } else ""
                                Text(
                                    text = "Add Multiple Choice cards or open a deck to import MCQs before starting.$easyNote",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    } else {
                        if (poolPreview.eligibleTotal < poolPreview.targetTotal) {
                            Text(
                                text = "${poolPreview.plannedTotal} eligible Multiple Choice question(s) available (fewer than ${poolPreview.targetTotal}; all eligible will be included).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else {
                            Text(
                                text = "Target mix: 45% Difficult, 30% Moderate, 25% Never Taken (unfilled quotas redistribute automatically).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            DiagnosticRuleTile(
                                label = "Difficult",
                                value = "${poolPreview.plannedDifficult}",
                                sub = "${poolPreview.difficultAvailable} eligible",
                                valueColor = CramColors.Difficult,
                                modifier = Modifier.weight(1f)
                            )
                            DiagnosticRuleTile(
                                label = "Moderate",
                                value = "${poolPreview.plannedModerate}",
                                sub = "${poolPreview.moderateAvailable} eligible",
                                valueColor = CramColors.Moderate,
                                modifier = Modifier.weight(1f)
                            )
                            DiagnosticRuleTile(
                                label = "Never Taken",
                                value = "${poolPreview.plannedNeverTaken}",
                                sub = "${poolPreview.neverTakenAvailable} eligible",
                                valueColor = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.weight(1f)
                            )
                        }

                        val extraInfo = buildList {
                            if (poolPreview.excludedEasyCount > 0) {
                                add("${poolPreview.excludedEasyCount} Easy card(s) excluded")
                            }
                            if (poolPreview.uncategorizedAvailable > 0) {
                                add("${poolPreview.uncategorizedAvailable} uncategorized candidate(s)")
                            }
                        }
                        if (extraInfo.isNotEmpty()) {
                            Text(
                                text = extraInfo.joinToString(" • "),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        item {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                Button(
                    onClick = onStartOrResume,
                    enabled = !isStarting && (homeState.hasInProgressSession || (poolPreview?.eligibleTotal ?: 0) > 0),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 50.dp)
                ) {
                    if (isStarting) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                        Spacer(Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = if (homeState.hasInProgressSession) Icons.Rounded.PlayArrow else Icons.Rounded.Quiz,
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(
                        text = if (homeState.hasInProgressSession) {
                            "Resume Assessment (${homeState.inProgressAnsweredCount}/${homeState.inProgressTotalCount})"
                        } else {
                            "Start Weekly Diagnostic"
                        },
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold
                    )
                }

                if (completedHistory.isNotEmpty()) {
                    OutlinedButton(
                        onClick = { onOpenResults(completedHistory.first().id) },
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(min = 46.dp)
                    ) {
                        Icon(Icons.Rounded.Insights, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("View Latest Results (${completedHistory.first().accuracyPercent}%)")
                    }
                }

                TextButton(
                    onClick = onNavigateBack,
                    modifier = Modifier.align(Alignment.CenterHorizontally)
                ) {
                    Text("Back to Home")
                }
            }
        }

        if (completedHistory.isNotEmpty()) {
            item {
                Text(
                    text = "Past Assessments",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
            }
            items(completedHistory, key = { it.id }) { past ->
                val shape = RoundedCornerShape(14.dp)
                RushGlassSubSurface(
                    shape = shape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .clickable { onOpenResults(past.id) }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = dateFmt.format(Date(past.completedAt ?: past.startedAt)),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = "${past.correctCount}/${past.totalQuestions} correct • ${past.unansweredCount} unanswered",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = "${past.accuracyPercent}%",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = when {
                                past.accuracyPercent >= 80 -> CramColors.Easy
                                past.accuracyPercent >= 60 -> CramColors.Moderate
                                else -> CramColors.Difficult
                            }
                        )
                        Icon(
                            imageVector = Icons.AutoMirrored.Rounded.ArrowForward,
                            contentDescription = "Open Results",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DiagnosticRuleTile(
    label: String,
    value: String,
    sub: String,
    valueColor: androidx.compose.ui.graphics.Color = MaterialTheme.colorScheme.onSurface,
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
            Text(
                text = sub,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
}

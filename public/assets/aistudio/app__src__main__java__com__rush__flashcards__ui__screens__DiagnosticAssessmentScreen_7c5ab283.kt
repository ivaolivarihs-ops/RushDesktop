package com.rush.flashcards.ui.screens

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.rush.flashcards.data.local.entity.DiagnosticAssessmentStatus
import com.rush.flashcards.data.local.entity.DiagnosticClassification
import com.rush.flashcards.domain.DiagnosticEngine
import com.rush.flashcards.ui.DiagnosticActiveSessionState
import com.rush.flashcards.ui.components.CramColors
import com.rush.flashcards.ui.components.FormattedCardText
import com.rush.flashcards.ui.components.LocalCardImageRow
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import kotlinx.coroutines.delay
import java.io.File

@Composable
fun DiagnosticAssessmentScreen(
    assessmentId: String,
    sessionState: DiagnosticActiveSessionState,
    imageFileProvider: (String) -> File?,
    onLoadSession: (String) -> Unit,
    onSyncClock: (String) -> Unit,
    onSubmitAnswer: (assessmentId: String, questionResultId: String, choiceLabel: String) -> Unit,
    onExpireQuestion: (assessmentId: String, questionResultId: String) -> Unit,
    onAssessmentCompleted: (String) -> Unit,
    onExitSession: () -> Unit
) {
    LaunchedEffect(assessmentId) {
        onLoadSession(assessmentId)
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, assessmentId) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                onSyncClock(assessmentId)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
        }
    }

    val assessment = sessionState.assessment
    LaunchedEffect(assessment?.id, assessment?.status) {
        if (assessment != null && assessment.id == assessmentId && assessment.status == DiagnosticAssessmentStatus.COMPLETED) {
            onAssessmentCompleted(assessment.id)
        }
    }

    var showLeaveDialog by remember { mutableStateOf(false) }
    BackHandler {
        showLeaveDialog = true
    }

    val activeQuestion = sessionState.activeQuestion
    if (sessionState.isLoading || assessment == null || activeQuestion == null) {
        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                CircularProgressIndicator()
                Text(
                    text = "Preparing diagnostic question...",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        return
    }

    val choices = remember(activeQuestion.id, activeQuestion.choicesJsonSnapshot) {
        DiagnosticEngine.decodeChoices(activeQuestion.choicesJsonSnapshot)
    }
    var selectedChoiceLabel by remember(activeQuestion.id) { mutableStateOf<String?>(null) }
    var remainingMs by remember(activeQuestion.id, activeQuestion.questionDeadlineAt) {
        mutableLongStateOf(DiagnosticEngine.remainingTimeMs(activeQuestion, System.currentTimeMillis()))
    }
    var expiryDispatched by remember(activeQuestion.id) { mutableStateOf(false) }

    LaunchedEffect(activeQuestion.id, activeQuestion.questionDeadlineAt, sessionState.isSubmitting) {
        while (true) {
            val now = System.currentTimeMillis()
            val rem = DiagnosticEngine.remainingTimeMs(activeQuestion, now)
            remainingMs = rem
            if (rem <= 0L) {
                if (!expiryDispatched && !sessionState.isSubmitting) {
                    expiryDispatched = true
                    onExpireQuestion(assessmentId, activeQuestion.id)
                }
                break
            }
            delay(200L)
        }
    }

    val totalCount = assessment.totalQuestions.coerceAtLeast(1)
    val currentNumber = (activeQuestion.orderIndex + 1).coerceIn(1, totalCount)
    val progressFrac = currentNumber.toFloat() / totalCount.toFloat()
    val timerText = DiagnosticEngine.formatTimerText(remainingMs)
    val timerFraction = (remainingMs.toFloat() / DiagnosticEngine.QUESTION_DURATION_MS.toFloat()).coerceIn(0f, 1f)
    val isLowTime = remainingMs <= 10_000L
    val timerAccent = if (isLowTime) Color(0xFFE53935) else MaterialTheme.colorScheme.primary

    val frontFiles = remember(activeQuestion.cardId, sessionState.imagesByCard) {
        sessionState.imagesByCard[activeQuestion.cardId]
            .orEmpty()
            .filter { it.side == com.rush.flashcards.data.local.entity.CardSide.FRONT }
            .mapNotNull { imageFileProvider(it.fileName) }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Top status bar: question progress + isolated 60s timer + pause/exit button
        RushModernCard(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Question $currentNumber of $totalCount",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        val metaLine = buildString {
                            append(activeQuestion.sourceDeckTitleSnapshot)
                            activeQuestion.categoryNameSnapshot?.let { append(" • $it") }
                        }
                        Text(
                            text = metaLine,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = timerAccent.copy(alpha = 0.14f),
                            border = BorderStroke(1.dp, timerAccent.copy(alpha = 0.55f))
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(4.dp),
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Timer,
                                    contentDescription = "Question timer",
                                    tint = timerAccent,
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    text = timerText,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = timerAccent
                                )
                            }
                        }

                        IconButton(
                            onClick = { showLeaveDialog = true },
                            modifier = Modifier.size(34.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Close,
                                contentDescription = "Pause Diagnostic",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                LinearProgressIndicator(
                    progress = { progressFrac },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(3.dp))
                )

                LinearProgressIndicator(
                    progress = { timerFraction },
                    color = timerAccent,
                    trackColor = timerAccent.copy(alpha = 0.16f),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(3.dp)
                        .clip(RoundedCornerShape(2.dp))
                )
            }
        }

        // Question Stem + Options
        Column(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RushModernCard(shape = RoundedCornerShape(18.dp), modifier = Modifier.fillMaxWidth()) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    val classColor = when (activeQuestion.classificationSnapshot) {
                        DiagnosticClassification.DIFFICULT -> CramColors.Difficult
                        DiagnosticClassification.MODERATE -> CramColors.Moderate
                        DiagnosticClassification.NEVER_TAKEN -> MaterialTheme.colorScheme.primary
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = activeQuestion.classificationSnapshot.label.uppercase(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = classColor
                        )
                        if (activeQuestion.needsManualCategorization) {
                            Text(
                                text = "Uncategorized",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        } else if (activeQuestion.wasAutoCategorized) {
                            Text(
                                text = "Auto-categorized",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    FormattedCardText(
                        text = activeQuestion.questionTextSnapshot,
                        style = MaterialTheme.typography.titleMedium,
                        color = MaterialTheme.colorScheme.onSurface
                    )

                    if (frontFiles.isNotEmpty()) {
                        LocalCardImageRow(files = frontFiles)
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                choices.forEach { choice ->
                    val label = choice.label.trim().uppercase()
                    val isSelected = selectedChoiceLabel == label
                    val optionShape = RoundedCornerShape(14.dp)
                    val inputEnabled = !sessionState.isSubmitting && remainingMs > 0L

                    RushGlassSubSurface(
                        shape = optionShape,
                        highlighted = isSelected,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(optionShape)
                            .clickable(enabled = inputEnabled) {
                                selectedChoiceLabel = label
                            }
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 14.dp)
                        ) {
                            Box(
                                contentAlignment = Alignment.Center,
                                modifier = Modifier
                                    .size(30.dp)
                                    .clip(CircleShape)
                                    .background(
                                        if (isSelected) MaterialTheme.colorScheme.primary
                                        else MaterialTheme.colorScheme.surfaceVariant
                                    )
                            ) {
                                Text(
                                    text = label,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isSelected) MaterialTheme.colorScheme.onPrimary
                                    else MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Text(
                                text = choice.text,
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }
            }
        }

        // Primary advance button (no answer feedback shown during active assessment)
        val isLastQuestion = currentNumber >= totalCount
        Button(
            onClick = {
                val chosen = selectedChoiceLabel ?: return@Button
                if (!sessionState.isSubmitting && remainingMs > 0L) {
                    onSubmitAnswer(assessmentId, activeQuestion.id, chosen)
                }
            },
            enabled = selectedChoiceLabel != null && !sessionState.isSubmitting && remainingMs > 0L,
            shape = RoundedCornerShape(14.dp),
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 50.dp)
        ) {
            if (sessionState.isSubmitting) {
                CircularProgressIndicator(
                    modifier = Modifier.size(18.dp),
                    strokeWidth = 2.dp,
                    color = MaterialTheme.colorScheme.onPrimary
                )
                Spacer(Modifier.width(8.dp))
            }
            Text(
                text = if (isLastQuestion) "Finish Assessment" else "Next Question",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold
            )
        }
    }

    if (showLeaveDialog) {
        AlertDialog(
            onDismissRequest = { showLeaveDialog = false },
            title = { Text("Pause Diagnostic?") },
            text = {
                Text(
                    "Your answered questions are saved. While unfinished, the weekly diagnostic remains due on the Home screen and the active question timer continues in real time."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        showLeaveDialog = false
                        onExitSession()
                    }
                ) {
                    Text("Pause & Exit")
                }
            },
            dismissButton = {
                TextButton(onClick = { showLeaveDialog = false }) {
                    Text("Continue")
                }
            }
        )
    }
}

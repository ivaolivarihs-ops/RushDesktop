package com.rush.flashcards.ui.components

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardImageEntity
import com.rush.flashcards.data.local.entity.CardSide
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.domain.CardTypeDetector
import com.rush.flashcards.domain.ClozeParser
import com.rush.flashcards.domain.McqChoice
import com.rush.flashcards.domain.McqMetadata
import kotlinx.coroutines.delay
import java.io.File

private data class ClozeChipItem(
    val fullMatch: String,
    val index: Int,
    val answer: String,
    val start: Int,
    val end: Int
)

private val EDITOR_CLOZE_REGEX = Regex("""\{\{c(\d+)::([^}]*?)(?:::([^}]*?))?\}\}""")
private val MCQ_LABELS = listOf("A", "B", "C", "D", "E", "F", "G", "H")

@Composable
fun CardEditorDialog(
    existingCard: CardEntity?,
    currentDeckId: String,
    allDecks: List<DeckWithStats>,
    cardImages: List<CardImageEntity>,
    imageFileProvider: (String) -> File?,
    onSaveNew: (
        front: String,
        back: String,
        notes: String,
        frontImgUris: List<android.net.Uri>,
        backImgUris: List<android.net.Uri>,
        explicitCardType: CardType?,
        manualOverride: Boolean,
        mcqMetadata: McqMetadata?
    ) -> Unit,
    onAutoSaveExisting: (
        card: CardEntity,
        front: String,
        back: String,
        notes: String,
        deckId: String,
        resetScheduling: Boolean,
        explicitCardType: CardType?,
        manualOverride: Boolean?,
        mcqMetadata: McqMetadata?
    ) -> Unit,
    onAttachImageToExisting: (cardId: String, side: CardSide, uri: android.net.Uri) -> Unit,
    onRemoveExistingImage: (CardImageEntity) -> Unit,
    onSwapExistingImages: (cardId: String) -> Unit = {},
    onDismiss: () -> Unit
) {
    var frontValue by remember(existingCard?.id) {
        val text = existingCard?.front ?: ""
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    var backValue by remember(existingCard?.id) {
        val text = existingCard?.back ?: ""
        mutableStateOf(TextFieldValue(text, TextRange(text.length)))
    }
    var notes by remember(existingCard?.id) { mutableStateOf(existingCard?.notes ?: "") }
    var selectedDeckId by remember(existingCard?.id) { mutableStateOf(existingCard?.deckId ?: currentDeckId) }
    var resetScheduling by remember { mutableStateOf(false) }
    var activeField by remember { mutableStateOf(CardSide.FRONT) }
    var pendingFrontUris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var pendingBackUris by remember { mutableStateOf<List<android.net.Uri>>(emptyList()) }
    var saveStatus by remember { mutableStateOf(if (existingCard != null) "Saved" else "") }
    var showDeckDropdown by remember { mutableStateOf(false) }
    var showPreview by remember { mutableStateOf(false) }
    var imagesSwapped by remember(existingCard?.id) { mutableStateOf(false) }

    val initialManualOverride = remember(existingCard?.id) {
        CardTypeDetector.isManualOverride(existingCard?.typeMetadataJson)
    }
    var isManualOverride by remember(existingCard?.id) { mutableStateOf(initialManualOverride) }
    var selectedCardType by remember(existingCard?.id) {
        mutableStateOf(
            if (initialManualOverride) existingCard?.cardType else null
        )
    }

    val initialMcq = remember(existingCard?.id) {
        CardTypeDetector.parseMcqMetadata(existingCard?.typeMetadataJson)
    }
    var mcqQuestion by remember(existingCard?.id) {
        mutableStateOf(initialMcq?.question ?: (existingCard?.front ?: ""))
    }
    var mcqCorrectAnswer by remember(existingCard?.id) {
        mutableStateOf(initialMcq?.correctAnswer ?: (existingCard?.back ?: ""))
    }
    var mcqRationale by remember(existingCard?.id) {
        mutableStateOf(initialMcq?.rationale ?: (existingCard?.notes ?: ""))
    }
    var mcqChoiceTexts by remember(existingCard?.id) {
        val map = initialMcq?.choices?.associate { it.label.uppercase() to it.text }.orEmpty()
        val initialCount = maxOf(3, initialMcq?.choices?.size ?: 3).coerceIn(3, 8)
        mutableStateOf(MCQ_LABELS.take(initialCount).map { label -> map[label] ?: "" })
    }
    var mcqMetadataEdited by remember(existingCard?.id) { mutableStateOf(false) }

    val front = frontValue.text
    val back = backValue.text
    val hasCloze = remember(front) { ClozeParser.hasClozeSyntax(front) }

    val autoDetection = remember(front, back, notes, existingCard?.id) {
        CardTypeDetector.detect(
            front = front,
            back = back,
            notes = notes,
            explicitCardType = null,
            existingMetadataJson = existingCard?.typeMetadataJson,
            isClozeModel = ClozeParser.hasClozeSyntax(front),
            currentCardType = existingCard?.cardType ?: CardType.BASIC,
            manualOverride = false
        )
    }

    val effectiveCardType = selectedCardType ?: autoDetection.cardType

    // Sync MCQ editor fields when auto-detected or when switching to MULTIPLE_CHOICE without prior manual edits
    LaunchedEffect(effectiveCardType, autoDetection.mcqMetadata, mcqMetadataEdited) {
        if (effectiveCardType == CardType.MULTIPLE_CHOICE && !mcqMetadataEdited) {
            val detectedMeta = autoDetection.mcqMetadata
            if (detectedMeta != null) {
                if (detectedMeta.question.isNotBlank()) mcqQuestion = detectedMeta.question
                if (!detectedMeta.correctAnswer.isNullOrBlank()) mcqCorrectAnswer = detectedMeta.correctAnswer
                if (!detectedMeta.rationale.isNullOrBlank()) mcqRationale = detectedMeta.rationale
                if (detectedMeta.choices.isNotEmpty()) {
                    val byLabel = detectedMeta.choices.associate { it.label.uppercase() to it.text }
                    val count = maxOf(3, detectedMeta.choices.size).coerceIn(3, 8)
                    mcqChoiceTexts = MCQ_LABELS.take(count).map { l -> byLabel[l] ?: "" }
                }
            } else if (mcqQuestion.isBlank() && front.isNotBlank()) {
                mcqQuestion = front
            }
        }
    }

    fun buildCurrentMcqMetadata(): McqMetadata? {
        if (effectiveCardType != CardType.MULTIPLE_CHOICE) {
            return if (mcqMetadataEdited) {
                val choices = mcqChoiceTexts.mapIndexedNotNull { idx, txt ->
                    val clean = txt.trim()
                    if (clean.isNotEmpty()) McqChoice(MCQ_LABELS[idx], clean) else null
                }
                if (choices.isNotEmpty() || mcqQuestion.isNotBlank() || mcqCorrectAnswer.isNotBlank() || mcqRationale.isNotBlank()) {
                    McqMetadata(
                        question = mcqQuestion.trim().ifBlank { front.trim() },
                        choices = choices,
                        correctAnswer = mcqCorrectAnswer.trim().takeIf { it.isNotEmpty() } ?: back.trim().takeIf { it.isNotEmpty() },
                        rationale = mcqRationale.trim().takeIf { it.isNotEmpty() } ?: notes.trim().takeIf { it.isNotEmpty() }
                    )
                } else null
            } else {
                autoDetection.mcqMetadata
            }
        }

        val choices = mcqChoiceTexts.mapIndexedNotNull { idx, txt ->
            val clean = txt.trim()
            if (clean.isNotEmpty()) McqChoice(MCQ_LABELS[idx], clean) else null
        }
        val finalChoices = if (choices.isNotEmpty()) {
            choices
        } else {
            autoDetection.mcqMetadata?.choices ?: MCQ_LABELS.take(3).map { McqChoice(it, "") }
        }
        return McqMetadata(
            question = mcqQuestion.trim().ifBlank { front.trim() },
            choices = finalChoices,
            correctAnswer = mcqCorrectAnswer.trim().takeIf { it.isNotEmpty() } ?: back.trim().takeIf { it.isNotEmpty() },
            rationale = mcqRationale.trim().takeIf { it.isNotEmpty() } ?: notes.trim().takeIf { it.isNotEmpty() }
        )
    }

    val canSave = front.isNotBlank() && (back.isNotBlank() || hasCloze)

    val frontImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            if (existingCard != null) {
                onAttachImageToExisting(existingCard.id, CardSide.FRONT, uri)
            } else {
                pendingFrontUris = pendingFrontUris + uri
            }
        }
    }

    val backImagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) {
            if (existingCard != null) {
                onAttachImageToExisting(existingCard.id, CardSide.BACK, uri)
            } else {
                pendingBackUris = pendingBackUris + uri
            }
        }
    }

    if (existingCard != null) {
        LaunchedEffect(front, back, notes, selectedDeckId, selectedCardType, isManualOverride, mcqQuestion, mcqCorrectAnswer, mcqRationale, mcqChoiceTexts) {
            val builtMeta = buildCurrentMcqMetadata()
            val prevMeta = CardTypeDetector.parseMcqMetadata(existingCard.typeMetadataJson)
            val prevManual = CardTypeDetector.isManualOverride(existingCard.typeMetadataJson)
            val changed = front.trim() != existingCard.front ||
                back.trim() != existingCard.back ||
                notes.trim() != existingCard.notes ||
                selectedDeckId != existingCard.deckId ||
                isManualOverride != prevManual ||
                (isManualOverride && selectedCardType != existingCard.cardType) ||
                (mcqMetadataEdited && builtMeta != prevMeta)
            if (changed && canSave) {
                saveStatus = "Saving..."
                delay(700L)
                onAutoSaveExisting(
                    existingCard,
                    front,
                    back,
                    notes,
                    selectedDeckId,
                    false,
                    if (isManualOverride) selectedCardType else null,
                    isManualOverride,
                    builtMeta
                )
                saveStatus = "Saved"
            }
        }
    }

    fun applyFormatting(prefix: String, suffix: String = prefix) {
        val target = if (activeField == CardSide.FRONT) frontValue else backValue
        val selMin = minOf(target.selection.start, target.selection.end).coerceIn(0, target.text.length)
        val selMax = maxOf(target.selection.start, target.selection.end).coerceIn(0, target.text.length)
        val updated = if (selMax > selMin) {
            val selected = target.text.substring(selMin, selMax)
            val newText = target.text.substring(0, selMin) + prefix + selected + suffix + target.text.substring(selMax)
            TextFieldValue(newText, TextRange(selMin + prefix.length + selected.length + suffix.length))
        } else {
            val snippet = "${prefix}text$suffix"
            val newText = if (target.text.isBlank()) snippet else "${target.text} $snippet"
            TextFieldValue(newText, TextRange(newText.length))
        }
        if (activeField == CardSide.FRONT) frontValue = updated else backValue = updated
    }

    fun applyHighlightToCloze() {
        val selMin = minOf(frontValue.selection.start, frontValue.selection.end).coerceIn(0, front.length)
        val selMax = maxOf(frontValue.selection.start, frontValue.selection.end).coerceIn(0, front.length)
        val nextIdx = ClozeParser.nextClozeIndex(front)
        if (selMax > selMin) {
            val selectedText = front.substring(selMin, selMax)
            val clozeWrapped = "{{c$nextIdx::$selectedText}}"
            val newText = front.substring(0, selMin) + clozeWrapped + front.substring(selMax)
            frontValue = TextFieldValue(newText, TextRange(selMin + clozeWrapped.length))
        } else {
            val snippet = "{{c$nextIdx::term}}"
            val newText = if (front.isBlank()) snippet else "$front $snippet"
            frontValue = TextFieldValue(newText, TextRange(newText.length))
        }
        activeField = CardSide.FRONT
    }

    fun removeClozeItem(item: ClozeChipItem) {
        if (item.start >= 0 && item.end <= front.length) {
            val newText = front.substring(0, item.start) + item.answer + front.substring(item.end)
            frontValue = TextFieldValue(newText, TextRange((item.start + item.answer.length).coerceIn(0, newText.length)))
        }
    }

    val selStart = minOf(frontValue.selection.start, frontValue.selection.end).coerceIn(0, front.length)
    val selEnd = maxOf(frontValue.selection.start, frontValue.selection.end).coerceIn(0, front.length)
    val hasFrontSelection = selEnd > selStart

    val clozeItems = remember(front) {
        EDITOR_CLOZE_REGEX.findAll(front).map { m ->
            ClozeChipItem(
                fullMatch = m.value,
                index = m.groupValues[1].toIntOrNull() ?: 1,
                answer = m.groupValues[2],
                start = m.range.first,
                end = m.range.last + 1
            )
        }.toList()
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize().padding(12.dp),
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.background,
            contentColor = MaterialTheme.colorScheme.onBackground,
            tonalElevation = 4.dp
        ) {
            Column(modifier = Modifier.fillMaxSize()) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 10.dp)
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            if (existingCard == null) "New Card" else "Edit Card",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        if (saveStatus.isNotBlank()) {
                            Text(
                                saveStatus,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(
                            selected = showPreview,
                            onClick = { showPreview = !showPreview },
                            leadingIcon = { Icon(Icons.Rounded.Visibility, contentDescription = null, modifier = Modifier.size(16.dp)) },
                            label = { Text("Preview") },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                labelColor = MaterialTheme.colorScheme.onBackground,
                                iconColor = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        )
                        IconButton(onClick = onDismiss) {
                            Icon(
                                Icons.Rounded.Close,
                                contentDescription = "Close",
                                tint = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }

                HorizontalDivider()

                Column(
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier
                        .weight(1f)
                        .verticalScroll(rememberScrollState())
                        .padding(16.dp)
                ) {
                    // Card Type selector (Auto + manual override for BASIC, CLOZE, MULTIPLE_CHOICE)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            if (isManualOverride) "Card Type (Manual Override: ${effectiveCardType.label})"
                            else "Card Type (Auto: ${autoDetection.cardType.label})",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        ) {
                            val typeChipColors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                labelColor = MaterialTheme.colorScheme.onBackground
                            )
                            FilterChip(
                                selected = !isManualOverride,
                                onClick = {
                                    isManualOverride = false
                                    selectedCardType = null
                                },
                                label = { Text("Auto") },
                                colors = typeChipColors
                            )
                            CardType.entries.forEach { type ->
                                FilterChip(
                                    selected = isManualOverride && selectedCardType == type,
                                    onClick = {
                                        isManualOverride = true
                                        selectedCardType = type
                                        if (type == CardType.MULTIPLE_CHOICE && mcqQuestion.isBlank()) {
                                            mcqQuestion = front
                                        }
                                    },
                                    label = { Text(type.label) },
                                    colors = typeChipColors
                                )
                            }
                        }
                    }

                    // Compact toolbar with contextual Highlight-to-Cloze
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        val toolChipColors = AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.onBackground
                        )
                        if (hasFrontSelection) {
                            FilledTonalButton(
                                onClick = { applyHighlightToCloze() },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) {
                                Text("Cloze (c${ClozeParser.nextClozeIndex(front)})")
                            }
                        } else {
                            AssistChip(onClick = { applyHighlightToCloze() }, label = { Text("+ Cloze") }, colors = toolChipColors)
                        }
                        AssistChip(onClick = { applyFormatting("**") }, label = { Text("B", fontWeight = FontWeight.Bold) }, colors = toolChipColors)
                        AssistChip(onClick = { applyFormatting("*") }, label = { Text("I") }, colors = toolChipColors)
                        AssistChip(onClick = { applyFormatting("__") }, label = { Text("U") }, colors = toolChipColors)
                        AssistChip(onClick = { applyFormatting("`") }, label = { Text("Code") }, colors = toolChipColors)
                        AssistChip(
                            onClick = {
                                if (activeField == CardSide.FRONT) {
                                    val t = "$front\n• "
                                    frontValue = TextFieldValue(t, TextRange(t.length))
                                } else {
                                    val t = "$back\n• "
                                    backValue = TextFieldValue(t, TextRange(t.length))
                                }
                            },
                            label = { Text("• List") },
                            colors = toolChipColors
                        )
                    }

                    if (showPreview) {
                        val clozeIndices = remember(front) { ClozeParser.extractClozeIndices(front) }
                        RushModernCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Text(
                                    if (clozeIndices.isNotEmpty()) "Cloze Preview (c${clozeIndices.first()} of ${clozeIndices.size})" else "Preview (${effectiveCardType.label})",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.Bold
                                )
                                val previewFront = if (clozeIndices.isNotEmpty()) {
                                    ClozeParser.renderPrompt(front, clozeIndices.first())
                                } else {
                                    front.ifBlank { "(Question empty)" }
                                }
                                Text("Question", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                FormattedCardText(
                                    text = previewFront,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                                HorizontalDivider()
                                Text("Answer", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                if (clozeIndices.isNotEmpty()) {
                                    FormattedCardText(
                                        text = ClozeParser.renderRevealed(front, clozeIndices.first()),
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                }
                                if (back.isNotBlank()) {
                                    FormattedCardText(
                                        text = back,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = frontValue,
                        onValueChange = { activeField = CardSide.FRONT; frontValue = it },
                        label = { Text("Question") },
                        minLines = 3,
                        maxLines = 12,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (clozeItems.isNotEmpty()) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                        ) {
                            clozeItems.forEach { item ->
                                InputChip(
                                    selected = true,
                                    onClick = { removeClozeItem(item) },
                                    label = { Text("c${item.index}: ${item.answer}") },
                                    trailingIcon = {
                                        Icon(
                                            Icons.Rounded.Close,
                                            contentDescription = "Remove Cloze",
                                            modifier = Modifier.size(14.dp)
                                        )
                                    }
                                )
                            }
                        }
                    }

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedButton(
                                onClick = { frontImagePicker.launch("image/*") },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                            ) {
                                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Image")
                            }
                            if (existingCard == null && pendingFrontUris.isNotEmpty()) {
                                Text(
                                    "${pendingFrontUris.size} attached",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        IconButton(
                            onClick = {
                                val oldFront = frontValue
                                frontValue = backValue
                                backValue = oldFront
                                val oldUris = pendingFrontUris
                                pendingFrontUris = pendingBackUris
                                pendingBackUris = oldUris
                                if (existingCard != null) {
                                    imagesSwapped = !imagesSwapped
                                    onSwapExistingImages(existingCard.id)
                                }
                            }
                        ) {
                            Icon(
                                Icons.Rounded.SwapVert,
                                contentDescription = "Swap Front & Back",
                                tint = MaterialTheme.colorScheme.primary
                            )
                        }
                    }

                    val existingFrontImgs = cardImages.filter {
                        if (imagesSwapped) it.side == CardSide.BACK else it.side == CardSide.FRONT
                    }
                    if (existingFrontImgs.isNotEmpty()) {
                        existingFrontImgs.forEach { img ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val file = imageFileProvider(img.fileName)
                                if (file != null && file.exists()) {
                                    LocalBitmapImage(
                                        file = file,
                                        contentDescription = "Question image",
                                        modifier = Modifier.size(64.dp)
                                    )
                                }
                                Text(
                                    "Question image",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onRemoveExistingImage(img) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    OutlinedTextField(
                        value = backValue,
                        onValueChange = { activeField = CardSide.BACK; backValue = it },
                        label = { Text("Answer") },
                        minLines = 4,
                        maxLines = 14,
                        modifier = Modifier.fillMaxWidth()
                    )

                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = { backImagePicker.launch("image/*") },
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                        ) {
                            Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Image")
                        }
                        if (existingCard == null && pendingBackUris.isNotEmpty()) {
                            Text(
                                "${pendingBackUris.size} attached",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    val existingBackImgs = cardImages.filter {
                        if (imagesSwapped) it.side == CardSide.FRONT else it.side == CardSide.BACK
                    }
                    if (existingBackImgs.isNotEmpty()) {
                        existingBackImgs.forEach { img ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                val file = imageFileProvider(img.fileName)
                                if (file != null && file.exists()) {
                                    LocalBitmapImage(
                                        file = file,
                                        contentDescription = "Answer image",
                                        modifier = Modifier.size(64.dp)
                                    )
                                }
                                Text(
                                    "Answer image",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onBackground,
                                    modifier = Modifier.weight(1f)
                                )
                                IconButton(onClick = { onRemoveExistingImage(img) }) {
                                    Icon(Icons.Rounded.Delete, contentDescription = "Remove", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                }
                            }
                        }
                    }

                    if (effectiveCardType == CardType.MULTIPLE_CHOICE) {
                        RushModernCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.padding(12.dp)
                            ) {
                                Text(
                                    "Multiple Choice Metadata (A–H)",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                OutlinedTextField(
                                    value = mcqQuestion,
                                    onValueChange = { mcqQuestion = it; mcqMetadataEdited = true },
                                    label = { Text("MCQ Question Stem") },
                                    singleLine = false,
                                    maxLines = 4,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                mcqChoiceTexts.forEachIndexed { idx, choiceVal ->
                                    val label = MCQ_LABELS[idx]
                                    OutlinedTextField(
                                        value = choiceVal,
                                        onValueChange = { updatedText ->
                                            mcqMetadataEdited = true
                                            mcqChoiceTexts = mcqChoiceTexts.mapIndexed { i, cur ->
                                                if (i == idx) updatedText else cur
                                            }
                                        },
                                        label = { Text("Choice $label") },
                                        singleLine = true,
                                        modifier = Modifier.fillMaxWidth()
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (mcqChoiceTexts.size < MCQ_LABELS.size) {
                                        TextButton(
                                            onClick = {
                                                mcqMetadataEdited = true
                                                mcqChoiceTexts = mcqChoiceTexts + ""
                                            }
                                        ) {
                                            Text("+ Choice ${MCQ_LABELS[mcqChoiceTexts.size]}")
                                        }
                                    }
                                    if (mcqChoiceTexts.size > 3) {
                                        TextButton(
                                            onClick = {
                                                mcqMetadataEdited = true
                                                mcqChoiceTexts = mcqChoiceTexts.dropLast(1)
                                            }
                                        ) {
                                            Text("Remove Last")
                                        }
                                    }
                                }
                                OutlinedTextField(
                                    value = mcqCorrectAnswer,
                                    onValueChange = { mcqCorrectAnswer = it; mcqMetadataEdited = true },
                                    label = { Text("Correct Answer") },
                                    singleLine = true,
                                    modifier = Modifier.fillMaxWidth()
                                )
                                OutlinedTextField(
                                    value = mcqRationale,
                                    onValueChange = { mcqRationale = it; mcqMetadataEdited = true },
                                    label = { Text("Rationale (optional)") },
                                    minLines = 2,
                                    maxLines = 4,
                                    modifier = Modifier.fillMaxWidth()
                                )
                            }
                        }
                    }

                    OutlinedTextField(
                        value = notes,
                        onValueChange = { notes = it },
                        label = { Text("Notes (optional)") },
                        minLines = 2,
                        maxLines = 6,
                        modifier = Modifier.fillMaxWidth()
                    )

                    if (existingCard != null && allDecks.size > 1) {
                        Box {
                            val selectedTitle = allDecks.firstOrNull { it.deck.id == selectedDeckId }?.deck?.title ?: "Current Deck"
                            OutlinedButton(
                                onClick = { showDeckDropdown = true },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Deck: $selectedTitle")
                            }
                            DropdownMenu(expanded = showDeckDropdown, onDismissRequest = { showDeckDropdown = false }) {
                                allDecks.forEach { d ->
                                    DropdownMenuItem(
                                        text = { Text(d.deck.title) },
                                        onClick = {
                                            selectedDeckId = d.deck.id
                                            showDeckDropdown = false
                                        }
                                    )
                                }
                            }
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked = resetScheduling, onCheckedChange = { resetScheduling = it })
                            Text(
                                "Reset scheduling progress on save",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onBackground
                            )
                        }
                    }
                }

                HorizontalDivider()

                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                    modifier = Modifier.fillMaxWidth().padding(12.dp)
                ) {
                    if (existingCard == null) {
                        OutlinedButton(
                            onClick = onDismiss,
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                        ) { Text("Cancel") }
                        Button(
                            onClick = {
                                onSaveNew(
                                    front,
                                    back,
                                    notes,
                                    pendingFrontUris,
                                    pendingBackUris,
                                    if (isManualOverride) selectedCardType else null,
                                    isManualOverride,
                                    buildCurrentMcqMetadata()
                                )
                                onDismiss()
                            },
                            enabled = canSave
                        ) { Text("Create Card") }
                    } else {
                        Button(
                            onClick = {
                                onAutoSaveExisting(
                                    existingCard,
                                    front,
                                    back,
                                    notes,
                                    selectedDeckId,
                                    resetScheduling,
                                    if (isManualOverride) selectedCardType else null,
                                    isManualOverride,
                                    buildCurrentMcqMetadata()
                                )
                                onDismiss()
                            },
                            enabled = canSave
                        ) { Text("Done") }
                    }
                }
            }
        }
    }
}

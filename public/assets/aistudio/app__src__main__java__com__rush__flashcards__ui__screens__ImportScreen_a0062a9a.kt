package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.importer.*
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.repository.ApkgDuplicateStrategy
import com.rush.flashcards.ui.PendingApkgImport
import com.rush.flashcards.ui.ImportDuplicateReviewItem
import com.rush.flashcards.data.repository.ApkgImportSummary
import com.rush.flashcards.ui.QuizletBatchItemStatus
import com.rush.flashcards.ui.QuizletBulkImportState
import com.rush.flashcards.ui.QuizletFolderImportState
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rush.flashcards.data.export.DetectedPackageType
import com.rush.flashcards.ui.components.QuizletWebViewDialog
import com.rush.flashcards.ui.components.RushApkgIconBadge
import com.rush.flashcards.ui.components.RushFileIconBadge
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.guide.guideTarget
import com.rush.flashcards.ui.components.RushDialog

private enum class ImportTab(val label: String) {
    QUIZLET("Quizlet"),
    FILE("File"),
    TEXT("Text")
}

private enum class QuizletMode {
    SINGLE,
    FOLDER,
    BULK
}

@Composable
fun ImportScreen(
    isImporting: Boolean,
    allDecks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    quizletWebViewRequest: ImportResult.RequiresWebView?,
    quizletFolderWebViewRequest: QuizletFolderResult.RequiresWebView? = null,
    quizletFolderState: QuizletFolderImportState = QuizletFolderImportState(),
    quizletBulkState: QuizletBulkImportState = QuizletBulkImportState(),
    bulkRawText: String,
    bulkParseResult: BulkParseResult?,
    pendingApkgImport: PendingApkgImport? = null,
    apkgImportSummary: ApkgImportSummary? = null,
    importDuplicateReview: List<ImportDuplicateReviewItem> = emptyList(),
    onSetImportDuplicateKeep: (String, Boolean) -> Unit = { _, _ -> },
    onConfirmDuplicateImportReview: () -> Unit = {},
    onCancelDuplicateImportReview: () -> Unit = {},
    onToggleApkgDuplicate: (String, Boolean) -> Unit = { _, _ -> },
    onConfirmApkgImport: (Boolean, ApkgDuplicateStrategy, Boolean) -> Unit = { _, _, _ -> },
    onCancelApkgImport: () -> Unit = {},
    onDismissApkgSummary: () -> Unit = {},
    onImportQuizletUrl: (String, String?) -> Unit,
    onQuizletWebViewExtracted: (String, String?) -> Unit,
    onDismissQuizletWebView: () -> Unit,
    onValidateQuizletLinks: (String) -> Unit = {},
    onToggleQuizletDraftSelected: (String, Boolean) -> Unit = { _, _ -> },
    onRenameQuizletDraft: (String, String) -> Unit = { _, _ -> },
    onSetQuizletBulkDestination: (String?) -> Unit = {},
    onStartQuizletBulkImport: () -> Unit = {},
    onClearQuizletBulk: () -> Unit = {},
    onOpenQuizletWebViewForBlockedLink: (String, String?, String?) -> Unit = { _, _, _ -> },
    onOpenDeck: (String) -> Unit = {},
    onPickAnyFile: () -> Unit,
    onParseBulkText: (String, BulkFormat, SeparatorOption, Int, Int, Int?, Boolean) -> Unit,
    onConfirmBulkImport: (String?, String, String?, Boolean) -> Unit,
    onToggleBulkDuplicate: (Int, Boolean) -> Unit = { _, _ -> },
    onClearBulkPreview: () -> Unit,
    onLoadQuizletFolder: (String) -> Unit = {},
    onQuizletFolderWebViewExtracted: (String) -> Unit = {},
    onDismissQuizletFolderWebView: () -> Unit = {},
    onUpdateQuizletFolderTitle: (String) -> Unit = {},
    onToggleQuizletFolderSetSelected: (String, Boolean) -> Unit = { _, _ -> },
    onSelectAllQuizletFolderSets: (Boolean) -> Unit = {},
    onStartQuizletFolderImport: () -> Unit = {},
    onClearQuizletFolder: () -> Unit = {}
) {
    var selectedTab by remember { mutableStateOf(ImportTab.QUIZLET) }
    var quizletMode by remember { mutableStateOf(QuizletMode.SINGLE) }
    var quizletUrl by remember { mutableStateOf("") }
    var customDeckTitle by remember { mutableStateOf("") }
    var quizletFolderUrl by remember { mutableStateOf("") }
    var quizletBulkText by remember { mutableStateOf("") }

    var pastedText by remember(bulkRawText) { mutableStateOf(bulkRawText) }
    var formatOverride by remember { mutableStateOf(BulkFormat.AUTO) }
    var sepOverride by remember { mutableStateOf(SeparatorOption.AUTO) }
    var frontCol by remember { mutableIntStateOf(0) }
    var backCol by remember { mutableIntStateOf(1) }
    var hasHeader by remember { mutableStateOf(false) }
    val skipDuplicates = true
    var targetDeckId by remember { mutableStateOf<String?>(null) }
    var newDeckTitle by remember { mutableStateOf("") }
    var selectedCatId by remember { mutableStateOf<String?>(null) }

    val majorDecks = remember(allDecks) {
        allDecks.filter { it.deck.isMainDeck || it.deck.parentDeckId == null }
    }

    val tabChipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        labelColor = MaterialTheme.colorScheme.onBackground,
        iconColor = MaterialTheme.colorScheme.onSurfaceVariant
    )
    val subChipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        labelColor = MaterialTheme.colorScheme.onSurface
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .guideTarget(GuideTargets.IMPORT_SOURCE_TABS)
        ) {
            FilterChip(
                selected = selectedTab == ImportTab.QUIZLET,
                onClick = { selectedTab = ImportTab.QUIZLET },
                leadingIcon = { Icon(Icons.Rounded.Link, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("Quizlet") },
                colors = tabChipColors
            )
            FilterChip(
                selected = selectedTab == ImportTab.FILE,
                onClick = { selectedTab = ImportTab.FILE },
                leadingIcon = { Icon(Icons.Rounded.UploadFile, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("File") },
                colors = tabChipColors
            )
            FilterChip(
                selected = selectedTab == ImportTab.TEXT,
                onClick = { selectedTab = ImportTab.TEXT },
                leadingIcon = { Icon(Icons.Rounded.TextFields, contentDescription = null, modifier = Modifier.size(18.dp)) },
                label = { Text("Text") },
                colors = tabChipColors
            )
        }

        when (selectedTab) {
            ImportTab.QUIZLET -> {
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.horizontalScroll(rememberScrollState())
                        ) {
                            FilterChip(
                                selected = quizletMode == QuizletMode.SINGLE,
                                onClick = { quizletMode = QuizletMode.SINGLE },
                                label = { Text("Single Link") },
                                colors = subChipColors
                            )
                            FilterChip(
                                selected = quizletMode == QuizletMode.FOLDER,
                                onClick = { quizletMode = QuizletMode.FOLDER },
                                label = { Text("Quizlet Folder") },
                                colors = subChipColors
                            )
                            FilterChip(
                                selected = quizletMode == QuizletMode.BULK,
                                onClick = { quizletMode = QuizletMode.BULK },
                                label = { Text("Multiple Links") },
                                colors = subChipColors
                            )
                        }

                        if (quizletMode == QuizletMode.SINGLE) {
                            Text("Quizlet Link", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onSurface)
                            OutlinedTextField(
                                value = quizletUrl,
                                onValueChange = { quizletUrl = it },
                                label = { Text("Quizlet URL") },
                                placeholder = { Text("https://quizlet.com/...") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = customDeckTitle,
                                onValueChange = { customDeckTitle = it },
                                label = { Text("Deck Title (optional)") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Button(
                                onClick = { onImportQuizletUrl(quizletUrl, customDeckTitle.ifBlank { null }) },
                                enabled = !isImporting && quizletUrl.isNotBlank(),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                if (isImporting) {
                                    CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                    Spacer(Modifier.width(8.dp))
                                } else {
                                    Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(8.dp))
                                }
                                Text(if (isImporting) "Importing..." else "Import")
                            }
                        } else if (quizletMode == QuizletMode.FOLDER) {
                            Text("Quizlet Folder", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = quizletFolderUrl,
                                onValueChange = { quizletFolderUrl = it },
                                label = { Text("Quizlet Folder URL") },
                                placeholder = { Text("https://quizlet.com/user/.../folders/...") },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { onLoadQuizletFolder(quizletFolderUrl) },
                                    enabled = quizletFolderUrl.isNotBlank() && !quizletFolderState.isLoading && !quizletFolderState.isImporting,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    if (quizletFolderState.isLoading) {
                                        CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                        Spacer(Modifier.width(8.dp))
                                    } else {
                                        Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(6.dp))
                                    }
                                    Text(if (quizletFolderState.isLoading) "Loading..." else "Load Folder")
                                }
                                if (quizletFolderState.sets.isNotEmpty() || quizletFolderState.results.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = {
                                            quizletFolderUrl = ""
                                            onClearQuizletFolder()
                                        },
                                        enabled = !quizletFolderState.isLoading && !quizletFolderState.isImporting
                                    ) {
                                        Text("Clear")
                                    }
                                }
                            }
                        } else {
                            Text("Multiple Quizlet Links", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            OutlinedTextField(
                                value = quizletBulkText,
                                onValueChange = { quizletBulkText = it },
                                label = { Text("Quizlet URLs (one per line)") },
                                placeholder = { Text("https://quizlet.com/123456/...\nhttps://quizlet.com/789012/...") },
                                minLines = 4,
                                maxLines = 10,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                                Button(
                                    onClick = { onValidateQuizletLinks(quizletBulkText) },
                                    enabled = quizletBulkText.isNotBlank() && !quizletBulkState.isRunning,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Rounded.FactCheck, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Validate Links")
                                }
                                if (quizletBulkState.drafts.isNotEmpty() || quizletBulkState.results.isNotEmpty()) {
                                    OutlinedButton(
                                        onClick = {
                                            quizletBulkText = ""
                                            onClearQuizletBulk()
                                        },
                                        enabled = !quizletBulkState.isRunning
                                    ) {
                                        Text("Clear")
                                    }
                                }
                            }
                        }
                    }
                }

                if (quizletMode == QuizletMode.FOLDER && quizletFolderState.sets.isNotEmpty()) {
                    RushModernCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "Folder Preview (${quizletFolderState.sets.size} sets)",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            OutlinedTextField(
                                value = quizletFolderState.folderTitle,
                                onValueChange = onUpdateQuizletFolderTitle,
                                label = { Text("Main Deck Name") },
                                singleLine = true,
                                enabled = !quizletFolderState.isImporting,
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                TextButton(
                                    onClick = { onSelectAllQuizletFolderSets(true) },
                                    enabled = !quizletFolderState.isImporting
                                ) { Text("Select All") }
                                TextButton(
                                    onClick = { onSelectAllQuizletFolderSets(false) },
                                    enabled = !quizletFolderState.isImporting
                                ) { Text("Clear Selection") }
                            }
                            HorizontalDivider()
                            quizletFolderState.sets.forEach { item ->
                                RushGlassSubSurface(
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier.padding(10.dp)
                                    ) {
                                        Checkbox(
                                            checked = item.selected,
                                            enabled = !quizletFolderState.isImporting,
                                            onCheckedChange = { checked ->
                                                onToggleQuizletFolderSetSelected(item.setId, checked)
                                            }
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                item.title,
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface
                                            )
                                            val meta = buildString {
                                                append("Set #${item.setId}")
                                                item.cardCount?.let { append(" • $it cards") }
                                                item.existingDeckTitle?.let { append(" • Already imported as '$it'") }
                                            }
                                            Text(
                                                meta,
                                                style = MaterialTheme.typography.labelSmall,
                                                color = if (item.existingDeckTitle != null) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                    }
                                }
                            }
                            if (quizletFolderState.isImporting) {
                                val progress = if (quizletFolderState.totalToImport > 0) {
                                    quizletFolderState.currentIndex.toFloat() / quizletFolderState.totalToImport.toFloat()
                                } else 0f
                                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth())
                                Text(
                                    "Importing ${quizletFolderState.currentIndex} of ${quizletFolderState.totalToImport}: ${quizletFolderState.currentTitle}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                            val selectedFolderCount = quizletFolderState.sets.count { it.selected }
                            Button(
                                onClick = onStartQuizletFolderImport,
                                enabled = selectedFolderCount > 0 && !quizletFolderState.isImporting,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (quizletFolderState.isImporting) "Importing Folder..."
                                    else "Import $selectedFolderCount Set(s) into Main Deck"
                                )
                            }
                        }
                    }
                }

                if (quizletMode == QuizletMode.FOLDER && quizletFolderState.results.isNotEmpty()) {
                    val okCount = quizletFolderState.results.count { it.status == QuizletBatchItemStatus.SUCCESS }
                    val authCount = quizletFolderState.results.count { it.status == QuizletBatchItemStatus.AUTH_REQUIRED }
                    val failCount = quizletFolderState.results.count { it.status == QuizletBatchItemStatus.FAILED }
                    val dupCount = quizletFolderState.results.count { it.status == QuizletBatchItemStatus.SKIPPED_DUPLICATE }
                    RushModernCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Folder Import Results", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "$okCount imported • $authCount browser check • $failCount failed • $dupCount skipped",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            quizletFolderState.createdMainDeckId?.let { mainId ->
                                FilledTonalButton(onClick = { onOpenDeck(mainId) }, modifier = Modifier.fillMaxWidth()) {
                                    Icon(Icons.Rounded.Folder, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("Open Folder Main Deck")
                                }
                            }
                            HorizontalDivider()
                            quizletFolderState.results.forEach { res ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                ) {
                                    val icon = when (res.status) {
                                        QuizletBatchItemStatus.SUCCESS -> Icons.Rounded.CheckCircle
                                        QuizletBatchItemStatus.AUTH_REQUIRED -> Icons.Rounded.Language
                                        QuizletBatchItemStatus.FAILED -> Icons.Rounded.Error
                                        QuizletBatchItemStatus.SKIPPED_DUPLICATE -> Icons.Rounded.ContentCopy
                                    }
                                    val tint = when (res.status) {
                                        QuizletBatchItemStatus.SUCCESS -> MaterialTheme.colorScheme.primary
                                        QuizletBatchItemStatus.AUTH_REQUIRED -> MaterialTheme.colorScheme.tertiary
                                        QuizletBatchItemStatus.FAILED -> MaterialTheme.colorScheme.error
                                        QuizletBatchItemStatus.SKIPPED_DUPLICATE -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(res.subdeckTitle, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(res.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (res.status == QuizletBatchItemStatus.SUCCESS && res.createdDeckId != null) {
                                        TextButton(onClick = { onOpenDeck(res.createdDeckId) }) { Text("Open") }
                                    } else if (res.status == QuizletBatchItemStatus.AUTH_REQUIRED) {
                                        TextButton(
                                            onClick = {
                                                onOpenQuizletWebViewForBlockedLink(
                                                    res.url,
                                                    res.subdeckTitle,
                                                    quizletFolderState.createdMainDeckId
                                                )
                                            }
                                        ) { Text("Browser") }
                                    }
                                }
                            }
                        }
                    }
                }

                if (quizletMode == QuizletMode.BULK && quizletBulkState.drafts.isNotEmpty()) {
                    RushModernCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text(
                                "Validated Sets (${quizletBulkState.drafts.size})",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold
                            )
                            Text("Destination Major Deck", style = MaterialTheme.typography.labelLarge)
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            ) {
                                FilterChip(
                                    selected = quizletBulkState.destinationMainDeckId == null,
                                    onClick = { onSetQuizletBulkDestination(null) },
                                    label = { Text("Top-Level (Separate Decks)") },
                                    colors = subChipColors
                                )
                                majorDecks.forEach { d ->
                                    FilterChip(
                                        selected = quizletBulkState.destinationMainDeckId == d.deck.id,
                                        onClick = { onSetQuizletBulkDestination(d.deck.id) },
                                        label = { Text(d.deck.title) },
                                        colors = subChipColors
                                    )
                                }
                            }

                            HorizontalDivider()

                            quizletBulkState.drafts.forEach { draft ->
                                RushGlassSubSurface(
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Column(
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(10.dp)
                                    ) {
                                        Row(verticalAlignment = Alignment.CenterVertically) {
                                            Checkbox(
                                                checked = draft.selected,
                                                enabled = draft.isValid && !quizletBulkState.isRunning,
                                                onCheckedChange = { checked ->
                                                    onToggleQuizletDraftSelected(draft.id, checked)
                                                }
                                            )
                                            Column(modifier = Modifier.weight(1f)) {
                                                Text(
                                                    draft.url,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    maxLines = 2,
                                                    overflow = TextOverflow.Ellipsis,
                                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                                )
                                                val badgeText = when {
                                                    !draft.isValid -> "Invalid Quizlet URL"
                                                    draft.isDuplicateInBatch -> "Duplicate link in batch"
                                                    draft.existingDeckTitle != null -> "Already imported as '${draft.existingDeckTitle}'"
                                                    else -> "Ready • Set #${draft.setId ?: ""}"
                                                }
                                                val badgeColor = when {
                                                    !draft.isValid -> MaterialTheme.colorScheme.error
                                                    draft.isDuplicateInBatch || draft.existingDeckTitle != null -> MaterialTheme.colorScheme.tertiary
                                                    else -> MaterialTheme.colorScheme.primary
                                                }
                                                Text(badgeText, style = MaterialTheme.typography.labelSmall, color = badgeColor)
                                            }
                                        }
                                        if (draft.isValid) {
                                            OutlinedTextField(
                                                value = draft.subdeckTitle,
                                                onValueChange = { onRenameQuizletDraft(draft.id, it) },
                                                label = { Text("Subdeck Title") },
                                                singleLine = true,
                                                enabled = !quizletBulkState.isRunning,
                                                modifier = Modifier.fillMaxWidth()
                                            )
                                        }
                                    }
                                }
                            }

                            if (quizletBulkState.isRunning) {
                                val progress = if (quizletBulkState.totalToImport > 0) {
                                    quizletBulkState.currentIndex.toFloat() / quizletBulkState.totalToImport.toFloat()
                                } else 0f
                                LinearProgressIndicator(
                                    progress = { progress },
                                    modifier = Modifier.fillMaxWidth()
                                )
                                Text(
                                    "Importing ${quizletBulkState.currentIndex} of ${quizletBulkState.totalToImport}: ${quizletBulkState.currentTitle}",
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }

                            val selectedCount = quizletBulkState.drafts.count { it.selected }
                            Button(
                                onClick = onStartQuizletBulkImport,
                                enabled = selectedCount > 0 && !quizletBulkState.isRunning,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    if (quizletBulkState.isRunning) "Importing..."
                                    else "Import $selectedCount Selected Set(s)"
                                )
                            }
                        }
                    }
                }

                if (quizletMode == QuizletMode.BULK && quizletBulkState.results.isNotEmpty()) {
                    val okCount = quizletBulkState.results.count { it.status == QuizletBatchItemStatus.SUCCESS }
                    val authCount = quizletBulkState.results.count { it.status == QuizletBatchItemStatus.AUTH_REQUIRED }
                    val failCount = quizletBulkState.results.count { it.status == QuizletBatchItemStatus.FAILED }
                    val dupCount = quizletBulkState.results.count { it.status == QuizletBatchItemStatus.SKIPPED_DUPLICATE }

                    RushModernCard(modifier = Modifier.fillMaxWidth()) {
                        Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Import Results", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            Text(
                                "$okCount imported • $authCount browser check • $failCount failed • $dupCount skipped duplicate",
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                            HorizontalDivider()
                            quizletBulkState.results.forEach { res ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.fillMaxWidth().padding(vertical = 4.dp)
                                ) {
                                    val icon = when (res.status) {
                                        QuizletBatchItemStatus.SUCCESS -> Icons.Rounded.CheckCircle
                                        QuizletBatchItemStatus.AUTH_REQUIRED -> Icons.Rounded.Language
                                        QuizletBatchItemStatus.FAILED -> Icons.Rounded.Error
                                        QuizletBatchItemStatus.SKIPPED_DUPLICATE -> Icons.Rounded.ContentCopy
                                    }
                                    val tint = when (res.status) {
                                        QuizletBatchItemStatus.SUCCESS -> MaterialTheme.colorScheme.primary
                                        QuizletBatchItemStatus.AUTH_REQUIRED -> MaterialTheme.colorScheme.tertiary
                                        QuizletBatchItemStatus.FAILED -> MaterialTheme.colorScheme.error
                                        QuizletBatchItemStatus.SKIPPED_DUPLICATE -> MaterialTheme.colorScheme.onSurfaceVariant
                                    }
                                    Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(20.dp))
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(res.subdeckTitle, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                        Text(res.message, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (res.status == QuizletBatchItemStatus.SUCCESS && res.createdDeckId != null) {
                                        TextButton(onClick = { onOpenDeck(res.createdDeckId) }) { Text("Open") }
                                    } else if (res.status == QuizletBatchItemStatus.AUTH_REQUIRED) {
                                        TextButton(
                                            onClick = {
                                                onOpenQuizletWebViewForBlockedLink(
                                                    res.url,
                                                    res.subdeckTitle,
                                                    quizletBulkState.destinationMainDeckId
                                                )
                                            }
                                        ) { Text("Browser") }
                                    }
                                }
                            }
                        }
                    }
                }
            }

            ImportTab.FILE -> {
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Import File", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(
                            "Supports RUSH (.rush), Anki (.apkg), CSV, TSV, TXT, and JSON files.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Button(
                            onClick = onPickAnyFile,
                            enabled = !isImporting,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            if (isImporting) {
                                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp)
                                Spacer(Modifier.width(8.dp))
                                Text("Importing...")
                            } else {
                                Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Choose File")
                            }
                        }
                    }
                }
            }

            ImportTab.TEXT -> {
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Bulk Paste", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        OutlinedTextField(
                            value = pastedText,
                            onValueChange = { pastedText = it },
                            label = { Text("Paste cards (CSV, TSV, or TXT)") },
                            minLines = 5,
                            maxLines = 12,
                            modifier = Modifier.fillMaxWidth()
                        )
                        Button(
                            onClick = {
                                onParseBulkText(pastedText, formatOverride, sepOverride, frontCol, backCol, null, hasHeader)
                            },
                            enabled = pastedText.isNotBlank(),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Icon(Icons.Rounded.Preview, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Preview Cards")
                        }
                    }
                }
            }
        }

        if (bulkParseResult != null && (selectedTab == ImportTab.FILE || selectedTab == ImportTab.TEXT)) {
            RushModernCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Preview (${bulkParseResult.previewCards.size} cards)", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        IconButton(onClick = onClearBulkPreview) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear")
                        }
                    }

                    Text(
                        "Detected: ${bulkParseResult.detectedFormat.label} • ${bulkParseResult.detectedSeparator.label}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )

                    if (bulkParseResult.malformedRows.isNotEmpty()) {
                        Text(
                            "${bulkParseResult.malformedRows.size} malformed row(s) skipped",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                    if (bulkParseResult.duplicateCount > 0) {
                        Text(
                            "${bulkParseResult.duplicateCount} likely duplicate(s). Review each match below and choose which duplicates to keep.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        SeparatorOption.entries.forEach { opt ->
                            FilterChip(
                                selected = sepOverride == opt,
                                onClick = {
                                    sepOverride = opt
                                    onParseBulkText(pastedText, formatOverride, opt, frontCol, backCol, null, hasHeader)
                                },
                                label = { Text(opt.label) },
                                colors = subChipColors
                            )
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Checkbox(
                            checked = hasHeader,
                            onCheckedChange = {
                                hasHeader = it
                                onParseBulkText(pastedText, formatOverride, sepOverride, frontCol, backCol, null, it)
                            }
                        )
                        Text("First row is header", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                    }

                    if (bulkParseResult.columnCount >= 2) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            ColumnSelectorDropdown(
                                label = "Front Col",
                                headers = bulkParseResult.headers,
                                selected = frontCol,
                                onSelect = { col ->
                                    frontCol = col
                                    onParseBulkText(pastedText, formatOverride, sepOverride, col, backCol, null, hasHeader)
                                },
                                modifier = Modifier.weight(1f)
                            )
                            ColumnSelectorDropdown(
                                label = "Back Col",
                                headers = bulkParseResult.headers,
                                selected = backCol,
                                onSelect = { col ->
                                    backCol = col
                                    onParseBulkText(pastedText, formatOverride, sepOverride, frontCol, col, null, hasHeader)
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }

                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = targetDeckId == null,
                            onClick = { targetDeckId = null },
                            label = { Text("+ New Deck") },
                            colors = subChipColors
                        )
                        allDecks.forEach { d ->
                            FilterChip(
                                selected = targetDeckId == d.deck.id,
                                onClick = { targetDeckId = d.deck.id },
                                label = { Text(d.deck.title) },
                                colors = subChipColors
                            )
                        }
                    }

                    if (targetDeckId == null) {
                        OutlinedTextField(
                            value = newDeckTitle,
                            onValueChange = { newDeckTitle = it },
                            label = { Text("New Deck Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (categories.isNotEmpty()) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            ) {
                                FilterChip(
                                    selected = selectedCatId == null,
                                    onClick = { selectedCatId = null },
                                    label = { Text("No Category") },
                                    colors = subChipColors
                                )
                                categories.forEach { c ->
                                    FilterChip(
                                        selected = selectedCatId == c.id,
                                        onClick = { selectedCatId = c.id },
                                        label = { Text(c.name) },
                                        colors = subChipColors
                                    )
                                }
                            }
                        }
                    }

                    HorizontalDivider()

                    bulkParseResult.previewCards.take(15).forEach { row ->
                        Column(modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp)) {
                            Text(
                                "${row.rowNumber}. ${row.front}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 2
                            )
                            Text(
                                row.back,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 2
                            )
                        }
                    }
                    if (bulkParseResult.previewCards.size > 15) {
                        Text(
                            "...and ${bulkParseResult.previewCards.size - 15} more cards",
                            style = MaterialTheme.typography.labelSmall
                        )
                    }

                    bulkParseResult.previewCards.filter { it.isDuplicate }.forEach { row ->
                        val match = row.duplicateMatch
                        RushModernCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text("Possible duplicate • ${match?.similarityPercent ?: 80}% similar", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Import", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        Text(row.front, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                        Text(row.back, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Existing / earlier card", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                        Text(match?.matchedFront ?: "—", style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                        Text(match?.matchedBack ?: "—", style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = row.keepDuplicate,
                                        onCheckedChange = { onToggleBulkDuplicate(row.rowNumber, it) }
                                    )
                                    Text("Keep this duplicate and import it", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }

                    Button(
                        onClick = {
                            onConfirmBulkImport(targetDeckId, newDeckTitle, selectedCatId, skipDuplicates)
                        },
                        enabled = bulkParseResult.previewCards.isNotEmpty() && !isImporting,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        val importCount = bulkParseResult.previewCards.count { !it.isDuplicate || it.keepDuplicate }
                        Text("Import $importCount Cards")
                    }
                }
            }
        }
    }

    pendingApkgImport?.let { pending ->
        var includeProgress by remember(pending.uri) { mutableStateOf(true) }
        var duplicateStrategy by remember(pending.uri) { mutableStateOf(ApkgDuplicateStrategy.KEEP_EXISTING) }
        var includeCategorization by remember(pending.uri) { mutableStateOf(true) }
        val hasCatMetadata = pending.preview?.hasCategorizationMetadata == true
        val resolvedType = pending.preview?.detectedType ?: pending.detectedType
        val isRushPackage = resolvedType == DetectedPackageType.RUSH ||
            resolvedType == DetectedPackageType.APKJ ||
            pending.fileName.endsWith(".rush", ignoreCase = true) ||
            pending.fileName.endsWith(".apkj", ignoreCase = true) ||
            pending.fileName.endsWith(".rushfile", ignoreCase = true)
        RushDialog(
            onDismissRequest = onCancelApkgImport,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isRushPackage) RushFileIconBadge(size = 30.dp) else RushApkgIconBadge(size = 30.dp)
                    Text(if (isRushPackage) "RUSH Import Options" else "APKG Import Options")
                }
            },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text(
                        "File: ${pending.fileName}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (pending.isScanning) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text(
                            "Scanning package for cards and duplicates...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        pending.preview?.let { preview ->
                            val notesLabel = if (preview.noteCount > 0) " • ${preview.noteCount} note(s)" else ""
                            Text(
                                "${preview.totalCards} card(s) in ${preview.deckCount} deck(s)$notesLabel • ${preview.duplicateCount} duplicate(s) found",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (preview.duplicateCount > 0) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (preview.duplicates.isNotEmpty()) {
                                Text(
                                    "Review each match. Unchecked duplicates are skipped; checked duplicates import as separate cards.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.tertiary
                                )
                                preview.duplicates.forEach { duplicate ->
                                    RushModernCard(modifier = Modifier.fillMaxWidth()) {
                                        Column(
                                            verticalArrangement = Arrangement.spacedBy(6.dp),
                                            modifier = Modifier.padding(10.dp)
                                        ) {
                                            Text("Possible duplicate • ${duplicate.similarityPercent}% similar", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("Import", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                                    Text(duplicate.front, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                                    Text(duplicate.back, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                                }
                                                Column(modifier = Modifier.weight(1f)) {
                                                    Text("Existing / earlier card", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                                    Text(duplicate.matchedFront, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                                    Text(duplicate.matchedBack, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                                }
                                            }
                                            val keep = duplicate.key in pending.keepDuplicateKeys
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Checkbox(checked = keep, onCheckedChange = { onToggleApkgDuplicate(duplicate.key, it) })
                                                Text("Keep and import this duplicate separately", style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Text(
                        "Study Progress",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth().clickable { includeProgress = true }
                    ) {
                        RadioButton(selected = includeProgress, onClick = { includeProgress = true })
                        Column {
                            Text("Import with Progress", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Imports flashcards together with supported review history, intervals, due dates, and cloze deletions.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth().clickable { includeProgress = false }
                    ) {
                        RadioButton(selected = !includeProgress, onClick = { includeProgress = false })
                        Column {
                            Text("Import without Progress", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Imports flashcard content, formatting, media, and cloze deletions as new unreviewed cards.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    if (hasCatMetadata) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            "RUSH Categorization",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth().clickable { includeCategorization = true }
                        ) {
                            RadioButton(
                                selected = includeCategorization,
                                onClick = { includeCategorization = true }
                            )
                            Column {
                                Text("Include Categorization", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Applies bundled RUSH deck and card categories using case-insensitive matching without altering unrelated categories.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth().clickable { includeCategorization = false }
                        ) {
                            RadioButton(
                                selected = !includeCategorization,
                                onClick = { includeCategorization = false }
                            )
                            Column {
                                Text("Skip Categorization", fontWeight = FontWeight.SemiBold)
                                Text(
                                    "Imports cards and decks without applying bundled RUSH category assignments.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    if (pending.preview == null || pending.preview.duplicateCount > 0) {
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text(
                            if (pending.preview != null) {
                                "Duplicate Cards (${pending.preview.duplicateCount})"
                            } else {
                                "Duplicate Cards"
                            },
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold
                        )
                        ApkgDuplicateStrategy.entries.forEach { strategy ->
                            Row(
                                verticalAlignment = Alignment.Top,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { duplicateStrategy = strategy }
                            ) {
                                RadioButton(
                                    selected = duplicateStrategy == strategy,
                                    onClick = { duplicateStrategy = strategy }
                                )
                                Column {
                                    Text(strategy.label, fontWeight = FontWeight.SemiBold)
                                    Text(
                                        strategy.description,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    enabled = !pending.isScanning,
                    onClick = {
                        onConfirmApkgImport(
                            includeProgress,
                            duplicateStrategy,
                            if (hasCatMetadata) includeCategorization else true
                        )
                    }
                ) {
                    Text("Import")
                }
            },
            dismissButton = {
                TextButton(onClick = onCancelApkgImport) {
                    Text("Cancel")
                }
            }
        )
    }

    if (importDuplicateReview.isNotEmpty()) {
        RushDialog(
            onDismissRequest = onCancelDuplicateImportReview,
            title = { Text("Review Possible Duplicates (${importDuplicateReview.size})") },
            text = {
                Column(
                    modifier = Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Text("Each card matched at least 80% on both question and answer. Choose which flagged cards to keep.")
                    importDuplicateReview.forEach { duplicate ->
                        RushModernCard(modifier = Modifier.fillMaxWidth()) {
                            Column(
                                verticalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(10.dp)
                            ) {
                                Text("${duplicate.similarityPercent}% similar", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Import", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                                        Text(duplicate.importedFront, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                        Text(duplicate.importedBack, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text("Matching card", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.tertiary)
                                        Text(duplicate.matchedFront, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                        Text(duplicate.matchedBack, style = MaterialTheme.typography.bodySmall, maxLines = 4, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Checkbox(
                                        checked = duplicate.keep,
                                        onCheckedChange = { onSetImportDuplicateKeep(duplicate.id, it) }
                                    )
                                    Text("Keep and import this duplicate", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = onConfirmDuplicateImportReview) { Text("Continue Import") }
            },
            dismissButton = {
                TextButton(onClick = onCancelDuplicateImportReview) { Text("Cancel") }
            }
        )
    }

    apkgImportSummary?.let { summary ->
        val isRushSummary = summary.detectedType == DetectedPackageType.RUSH ||
            summary.detectedType == DetectedPackageType.APKJ
        RushDialog(
            onDismissRequest = onDismissApkgSummary,
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isRushSummary) RushFileIconBadge(size = 28.dp) else RushApkgIconBadge(size = 28.dp)
                    Text(if (isRushSummary) "RUSH Import Complete" else "APKG Import Complete")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Decks added: ${summary.decksAdded}")
                    Text("Cards added: ${summary.cardsAdded}")
                    if (summary.cardsUpdated > 0) {
                        Text("Cards updated: ${summary.cardsUpdated}")
                    }
                    if (summary.duplicatesSkipped > 0) {
                        Text("Duplicates skipped: ${summary.duplicatesSkipped}")
                    }
                    if (summary.reviewsImported > 0) {
                        Text("Reviews imported: ${summary.reviewsImported}")
                    }
                    if (summary.categoriesRestored > 0) {
                        Text("Categories restored: ${summary.categoriesRestored}")
                    }
                    if (summary.notesImported > 0) {
                        Text("Deck notes imported: ${summary.notesImported}")
                    }
                    if (summary.noteAttachmentsRestored > 0) {
                        Text("Note attachments restored: ${summary.noteAttachmentsRestored}")
                    }
                    summary.progressNote?.let { note ->
                        Text(
                            note,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = onDismissApkgSummary) { Text("OK") }
            }
        )
    }

    quizletWebViewRequest?.let { req ->
        QuizletWebViewDialog(
            url = req.url,
            setId = req.setId,
            onExtractedJson = { payload ->
                onQuizletWebViewExtracted(
                    payload,
                    req.fallbackTitle.ifBlank { customDeckTitle.ifBlank { null } }
                )
            },
            onDismiss = onDismissQuizletWebView
        )
    }

    quizletFolderWebViewRequest?.let { req ->
        QuizletWebViewDialog(
            url = req.url,
            setId = "",
            isFolder = true,
            onExtractedJson = { payload ->
                onQuizletFolderWebViewExtracted(payload)
            },
            onDismiss = onDismissQuizletFolderWebView
        )
    }
}

@Composable
private fun ColumnSelectorDropdown(
    label: String,
    headers: List<String>,
    selected: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier
) {
    var expanded by remember { mutableStateOf(false) }
    Box(modifier = modifier) {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text("$label: ${headers.getOrNull(selected) ?: "Col ${selected + 1}"}")
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            headers.forEachIndexed { idx, name ->
                DropdownMenuItem(
                    text = { Text("${idx + 1}: $name") },
                    onClick = { onSelect(idx); expanded = false }
                )
            }
        }
    }
}

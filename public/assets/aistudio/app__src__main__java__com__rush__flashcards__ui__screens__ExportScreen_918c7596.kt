package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rush.flashcards.data.drive.GoogleDriveBackupCoordinator
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.guide.guideTarget
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.ui.components.RushApkgIconBadge
import com.rush.flashcards.ui.components.RushFileIconBadge
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.components.RushDialog

@Composable
fun ExportScreen(
    allDecks: List<DeckWithStats>,
    onTriggerExport: (format: ExportFormat, deckIds: Set<String>?, suggestedFileName: String, includeProgress: Boolean) -> Unit
) {
    var selectedFormat by remember { mutableStateOf(ExportFormat.RUSH) }
    var exportAll by remember { mutableStateOf(true) }
    var selectedDeckIds by remember(allDecks) { mutableStateOf(allDecks.map { it.deck.id }.toSet()) }
    var pendingArchiveExport by remember { mutableStateOf<Triple<ExportFormat, Set<String>?, String>?>(null) }

    val chipColors = FilterChipDefaults.filterChipColors(
        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
        labelColor = MaterialTheme.colorScheme.onSurface
    )

    Column(
        verticalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp)
    ) {
        RushModernCard(
            modifier = Modifier
                .fillMaxWidth()
                .guideTarget(GuideTargets.EXPORT_SECTION)
        ) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Format",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                ) {
                    val orderedFormats = listOf(ExportFormat.RUSH, ExportFormat.APKG) +
                        ExportFormat.entries.filterNot { it == ExportFormat.RUSH || it == ExportFormat.APKG }
                    orderedFormats.forEach { fmt ->
                        FilterChip(
                            selected = selectedFormat == fmt,
                            onClick = { selectedFormat = fmt },
                            leadingIcon = when (fmt) {
                                ExportFormat.RUSH -> { { RushFileIconBadge(size = 18.dp) } }
                                ExportFormat.APKG -> { { RushApkgIconBadge(size = 18.dp) } }
                                else -> null
                            },
                            label = { Text(fmt.label) },
                            colors = chipColors
                        )
                    }
                }
                when (selectedFormat) {
                    ExportFormat.RUSH -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RushFileIconBadge(size = 32.dp)
                            Text(
                                "Native RUSH (.rush) archive preserving decks, subdecks, card types, categories, media, notes with attachments, and optional FSRS/Cram progress.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    ExportFormat.APKG -> {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            RushApkgIconBadge(size = 32.dp)
                            Text(
                                "Anki package (.apkg) with decks, media, cloze cards, RUSH categories, deck notes, and optional progress.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        Text(
                            when (selectedFormat) {
                                ExportFormat.CSV -> "Comma-separated values for spreadsheets and flashcard apps."
                                ExportFormat.TSV -> "Tab-separated values for text import."
                                ExportFormat.TXT -> "Plain text (Front [Tab] Back)."
                                ExportFormat.JSON -> "Structured JSON card export."
                                ExportFormat.RUSH, ExportFormat.APKG -> ""
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        RushModernCard(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    "Scope",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = exportAll,
                        onClick = { exportAll = true },
                        label = { Text("All (${allDecks.size})") },
                        colors = chipColors
                    )
                    FilterChip(
                        selected = !exportAll,
                        onClick = { exportAll = false },
                        label = { Text("Select Decks") },
                        colors = chipColors
                    )
                }

                if (!exportAll) {
                    HorizontalDivider()
                    if (allDecks.isEmpty()) {
                        Text(
                            "No decks available.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    } else {
                        allDecks.forEach { item ->
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Checkbox(
                                    checked = item.deck.id in selectedDeckIds,
                                    onCheckedChange = { checked ->
                                        selectedDeckIds = if (checked) {
                                            selectedDeckIds + item.deck.id
                                        } else {
                                            selectedDeckIds - item.deck.id
                                        }
                                    }
                                )
                                Text(
                                    "${item.deck.title} (${item.totalCards})",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(4.dp))
                Button(
                    onClick = {
                        val scopeIds = if (exportAll) null else selectedDeckIds
                        val baseName = if (exportAll) {
                            "rush-collection"
                        } else {
                            val first = allDecks.firstOrNull { it.deck.id in selectedDeckIds }?.deck?.title ?: "rush-decks"
                            first.replace(Regex("[^a-zA-Z0-9_-]"), "_")
                        }
                        val fileName = if (selectedFormat == ExportFormat.RUSH || selectedFormat == ExportFormat.APKG) {
                            GoogleDriveBackupCoordinator.buildStandardBackupFilename(
                                System.currentTimeMillis(),
                                extension = selectedFormat.extension
                            )
                        } else {
                            "$baseName.${selectedFormat.extension}"
                        }
                        if (selectedFormat == ExportFormat.RUSH || selectedFormat == ExportFormat.APKG) {
                            pendingArchiveExport = Triple(selectedFormat, scopeIds, fileName)
                        } else {
                            onTriggerExport(selectedFormat, scopeIds, fileName, true)
                        }
                    },
                    enabled = allDecks.isNotEmpty() && (exportAll || selectedDeckIds.isNotEmpty()),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                ) {
                    Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Export ${selectedFormat.label}")
                }
            }
        }
    }

    pendingArchiveExport?.let { (exportFormat, scopeIds, fileName) ->
        var includeProgress by remember { mutableStateOf(true) }
        val isRush = exportFormat == ExportFormat.RUSH
        RushDialog(
            onDismissRequest = { pendingArchiveExport = null },
            title = {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    if (isRush) RushFileIconBadge(size = 32.dp) else RushApkgIconBadge(size = 32.dp)
                    Text(if (isRush) "RUSH Export Options" else "APKG Export Options")
                }
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        verticalAlignment = Alignment.Top,
                        modifier = Modifier.fillMaxWidth().clickable { includeProgress = true }
                    ) {
                        RadioButton(selected = includeProgress, onClick = { includeProgress = true })
                        Column {
                            Text("Export with Progress", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Includes FSRS scheduling, Cram progress, review history, media, cloze/MCQ cards, categories, and notes.",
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
                            Text("Export without Progress", fontWeight = FontWeight.SemiBold)
                            Text(
                                "Exports flashcard content, formatting, media, categories, and notes only (excludes review history).",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    Text(
                        if (isRush) {
                            "Native .rush archive preserves full RUSH deck hierarchy, attachments, and metadata with SHA-256 verification."
                        } else {
                            "RUSH categories and deck notes are included automatically. Standard Anki apps ignore RUSH-specific extras."
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        "Selected: ${if (includeProgress) "Export with Progress" else "Export without Progress"}",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        pendingArchiveExport = null
                        onTriggerExport(exportFormat, scopeIds, fileName, includeProgress)
                    }
                ) { Text("Continue") }
            },
            dismissButton = {
                TextButton(onClick = { pendingArchiveExport = null }) { Text("Cancel") }
            }
        )
    }
}

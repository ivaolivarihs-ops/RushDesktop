package com.rush.flashcards.ui.screens

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.rush.flashcards.data.local.entity.DeckNoteEntity
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import com.rush.flashcards.data.local.entity.NoteTextAlign
import com.rush.flashcards.domain.NoteOutlineManager
import com.rush.flashcards.ui.components.DeckNotesNavigationPane
import com.rush.flashcards.ui.components.FormattedNoteText
import com.rush.flashcards.ui.components.MarkdownInlineVisualTransformation
import com.rush.flashcards.ui.components.NoteImageBlockCard
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.components.NoteDocumentAttachmentCard
import com.rush.flashcards.ui.guide.guideTarget
import com.rush.flashcards.ui.components.NoteDocumentInlineContent
import com.rush.flashcards.ui.components.NoteTableBlockCard
import com.rush.flashcards.ui.components.RichNoteFormattingToolbar
import com.rush.flashcards.ui.components.RushAdaptiveButtonRow
import com.rush.flashcards.ui.components.RushDialog
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.text.DateFormat
import java.util.Date

/**
 * In-memory companion cache for copied RUSH note tables so pasting back into any note
 * preserves resized column widths alongside the TSV system clipboard payload.
 */
private object NoteTableClipboardCache {
    var lastTsv: String? = null
    var lastColumnWidthsDp: List<Float> = emptyList()
}

@Composable
fun DeckNotesScreen(
    deckTitle: String,
    notes: List<DeckNoteEntity>,
    noteFileProvider: (String) -> File?,
    onNavigateBack: () -> Unit,
    onCreateBlankNote: (title: String, onCreated: (DeckNoteEntity) -> Unit) -> Unit,
    onSaveNote: suspend (noteId: String, title: String, document: NoteRichDocument) -> DeckNoteEntity?,
    onRenameNote: (noteId: String, newTitle: String) -> Unit,
    onDeleteNote: (noteId: String) -> Unit,
    onAddImageFromUri: suspend (Uri) -> NoteBlock?,
    onAddDocumentFromUri: suspend (Uri) -> NoteBlock?,
    onPasteBitmapImage: suspend (android.graphics.Bitmap) -> NoteBlock?
) {
    val scope = rememberCoroutineScope()
    val notesListState = rememberLazyListState()
    var selectedNoteId by remember { mutableStateOf<String?>(null) }
    var pendingCreatedNoteId by remember { mutableStateOf<String?>(null) }
    var showCreateNoteDialog by remember { mutableStateOf(false) }
    var renamingNoteTarget by remember { mutableStateOf<DeckNoteEntity?>(null) }
    var deletingNoteTarget by remember { mutableStateOf<DeckNoteEntity?>(null) }
    val documentPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            scope.launch {
                val block = runCatching { onAddDocumentFromUri(uri) }.getOrNull()
                if (block != null) {
                    val title = block.attachmentDisplayName?.substringBeforeLast('.')?.ifBlank { "Attached document" }
                        ?: "Attached document"
                    onCreateBlankNote(title) { note ->
                        pendingCreatedNoteId = note.id
                        scope.launch {
                            onSaveNote(note.id, note.title, NoteRichDocument(blocks = listOf(block)))
                        }
                    }
                }
            }
        }
    }

    val selectedNote = remember(notes, selectedNoteId) {
        notes.firstOrNull { it.id == selectedNoteId }
    }

    LaunchedEffect(notes, selectedNoteId, pendingCreatedNoteId) {
        val pending = pendingCreatedNoteId
        if (pending != null && notes.any { it.id == pending }) {
            selectedNoteId = pending
            pendingCreatedNoteId = null
        } else if (selectedNoteId != null && selectedNote == null) {
            selectedNoteId = null
        }
    }

    if (selectedNote != null) {
        NoteEditorView(
            note = selectedNote,
            noteFileProvider = noteFileProvider,
            onBackToList = { selectedNoteId = null },
            onSaveNote = onSaveNote,
            onDeleteNote = {
                onDeleteNote(selectedNote.id)
                selectedNoteId = null
            },
            onAddImageFromUri = onAddImageFromUri,
            onPasteBitmapImage = onPasteBitmapImage
        )
    } else {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            RushModernCard(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to deck")
                        }
                        Icon(
                            Icons.Rounded.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(24.dp)
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Deck Notes",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "$deckTitle • ${notes.size} note(s)",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }

                    RushAdaptiveButtonRow(
                        stackThresholdDp = 300.dp,
                        stackFontScaleThreshold = 1.3f,
                        spacing = 8.dp,
                        horizontalContent = {
                            Button(
                                onClick = { showCreateNoteDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .heightIn(min = 44.dp)
                                    .guideTarget(GuideTargets.NOTES_ADD_BTN)
                            ) {
                                Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Note")
                            }
                            Button(
                                onClick = {
                                    documentPicker.launch(
                                        arrayOf(
                                            "application/pdf",
                                            "application/msword",
                                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 44.dp)
                            ) {
                                Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Upload File")
                            }
                        },
                        verticalContent = {
                            Button(
                                onClick = { showCreateNoteDialog = true },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .heightIn(min = 44.dp)
                                    .guideTarget(GuideTargets.NOTES_ADD_BTN)
                            ) {
                                Icon(Icons.Rounded.NoteAdd, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Add Note")
                            }
                            Button(
                                onClick = {
                                    documentPicker.launch(
                                        arrayOf(
                                            "application/pdf",
                                            "application/msword",
                                            "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
                            ) {
                                Icon(Icons.Rounded.AttachFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Upload File")
                            }
                        }
                    )
                }
            }

            if (notes.isEmpty()) {
                RushModernCard(modifier = Modifier.fillMaxWidth()) {
                    Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxWidth().padding(24.dp)
                    ) {
                        Icon(
                            Icons.Rounded.MenuBook,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(40.dp)
                        )
                        Text(
                            text = "No notes for $deckTitle yet",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "Create offline study notes with headings, lists, tables, and images.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center
                        )
                    }
                }
            } else {
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    LazyColumn(
                        state = notesListState,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                        modifier = Modifier.fillMaxSize().padding(end = 8.dp)
                    ) {
                    itemsIndexed(notes, key = { _, n -> n.id }) { _, note ->
                        val doc = remember(note.contentJson) { NoteRichCodec.decode(note.contentJson) }
                        val imageCount = doc.blocks.count { it.type == NoteBlockType.IMAGE }
                        val fileCount = doc.blocks.count { it.type == NoteBlockType.DOCUMENT }
                        val tableCount = doc.blocks.count { it.type == NoteBlockType.TABLE }
                        val formattedDate = remember(note.updatedAt) {
                            DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                                .format(Date(note.updatedAt))
                        }

                        RushGlassSubSurface(
                            shape = RoundedCornerShape(16.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable { selectedNoteId = note.id }
                        ) {
                            Column(modifier = Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        text = note.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        modifier = Modifier.weight(1f)
                                    )
                                    var showCardMenu by remember(note.id) { mutableStateOf(false) }
                                    Box {
                                        IconButton(
                                            onClick = { showCardMenu = true },
                                            modifier = Modifier.size(32.dp)
                                        ) {
                                            Icon(
                                                Icons.Rounded.MoreVert,
                                                contentDescription = "Note options",
                                                modifier = Modifier.size(18.dp)
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = showCardMenu,
                                            onDismissRequest = { showCardMenu = false }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Rename") },
                                                leadingIcon = {
                                                    Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                                                },
                                                onClick = {
                                                    showCardMenu = false
                                                    renamingNoteTarget = note
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Rounded.DeleteOutline,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error,
                                                        modifier = Modifier.size(18.dp)
                                                    )
                                                },
                                                onClick = {
                                                    showCardMenu = false
                                                    deletingNoteTarget = note
                                                }
                                            )
                                        }
                                    }
                                }

                                if (note.plainTextPreview.isNotBlank()) {
                                    Text(
                                        text = note.plainTextPreview,
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 3,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }

                                val badges = buildList {
                                    add("Updated $formattedDate")
                                    if (fileCount > 0) add("$fileCount doc")
                                    if (imageCount > 0) add("$imageCount img")
                                    if (tableCount > 0) add("$tableCount table")
                                }
                                Text(
                                    text = badges.joinToString(" • "),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                    }
                    }
                    DeckNotesVerticalScrollbar(
                        listState = notesListState,
                        modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight()
                    )
                }
            }
        }
    }

    if (showCreateNoteDialog) {
        var titleDraft by remember { mutableStateOf("") }
        RushDialog(
            onDismissRequest = { showCreateNoteDialog = false },
            title = { Text("New Study Note") },
            text = {
                OutlinedTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    label = { Text("Note Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val finalTitle = titleDraft.trim().ifBlank { "Untitled Note" }
                        showCreateNoteDialog = false
                        onCreateBlankNote(finalTitle) { created ->
                            selectedNoteId = created.id
                        }
                    }
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showCreateNoteDialog = false }) { Text("Cancel") }
            }
        )
    }

    renamingNoteTarget?.let { target ->
        var newTitle by remember(target.id) { mutableStateOf(target.title) }
        RushDialog(
            onDismissRequest = { renamingNoteTarget = null },
            title = { Text("Rename Note") },
            text = {
                OutlinedTextField(
                    value = newTitle,
                    onValueChange = { newTitle = it },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    enabled = newTitle.isNotBlank(),
                    onClick = {
                        onRenameNote(target.id, newTitle.trim())
                        renamingNoteTarget = null
                    }
                ) { Text("Save") }
            },
            dismissButton = {
                TextButton(onClick = { renamingNoteTarget = null }) { Text("Cancel") }
            }
        )
    }

    deletingNoteTarget?.let { target ->
        RushDialog(
            onDismissRequest = { deletingNoteTarget = null },
            title = { Text("Delete Note?") },
            text = { Text("Permanently remove '${target.title}' and its note blocks from this deck?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteNote(target.id)
                        deletingNoteTarget = null
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deletingNoteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun NoteEditorView(
    note: DeckNoteEntity,
    noteFileProvider: (String) -> File?,
    onBackToList: () -> Unit,
    onSaveNote: suspend (noteId: String, title: String, document: NoteRichDocument) -> DeckNoteEntity?,
    onDeleteNote: () -> Unit,
    onAddImageFromUri: suspend (Uri) -> NoteBlock?,
    onPasteBitmapImage: suspend (android.graphics.Bitmap) -> NoteBlock?
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingPdfExport by remember { mutableStateOf<File?>(null) }
    val exportPdfLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { destination ->
        val source = pendingPdfExport
        pendingPdfExport = null
        if (destination != null && source?.isFile == true) {
            scope.launch {
                val copied = withContext(Dispatchers.IO) {
                    runCatching {
                        context.contentResolver.openOutputStream(destination)?.use { output ->
                            source.inputStream().use { input -> input.copyTo(output) }
                        } ?: error("Unable to write the selected destination.")
                    }
                }
                withContext(Dispatchers.Main) {
                    Toast.makeText(context, if (copied.isSuccess) "PDF exported" else "Could not export PDF", Toast.LENGTH_SHORT).show()
                }
            }
        }
    }

    // Read-only by default; Edit (from upper-right three-dot menu) enables editing, Save returns to read-only.
    var isEditing by remember(note.id) { mutableStateOf(false) }
    val isPreviewMode = !isEditing

    // Navigation Pane is hidden by default and controlled strictly separately from the three-dot menu.
    var isNavPaneOpen by remember(note.id) { mutableStateOf(false) }
    var showOverflowMenu by remember(note.id) { mutableStateOf(false) }

    var savedTitleBaseline by remember(note.id) { mutableStateOf(note.title) }
    var savedDocBaseline by remember(note.id) { mutableStateOf(NoteRichCodec.decode(note.contentJson)) }
    var titleDraft by remember(note.id) { mutableStateOf(note.title) }
    var docDraft by remember(note.id) { mutableStateOf(NoteRichCodec.decode(note.contentJson)) }

    // Keep baseline synced with external updates only when not actively editing.
    LaunchedEffect(note.id, note.title, note.contentJson) {
        if (!isEditing) {
            val decoded = NoteRichCodec.decode(note.contentJson)
            titleDraft = note.title
            docDraft = decoded
            savedTitleBaseline = note.title
            savedDocBaseline = decoded
        }
    }

    var activeBlockId by remember(note.id) { mutableStateOf(docDraft.blocks.firstOrNull()?.id) }
    var textSelections by remember(note.id) { mutableStateOf<Map<String, TextRange>>(emptyMap()) }
    var isSaving by remember(note.id) { mutableStateOf(false) }
    var showDeleteConfirm by remember(note.id) { mutableStateOf(false) }
    var showUnsavedChangesDialog by remember(note.id) { mutableStateOf(false) }
    var showTableSizeDialog by remember(note.id) { mutableStateOf(false) }

    val hasUnsavedChanges = remember(isEditing, titleDraft, docDraft, savedTitleBaseline, savedDocBaseline) {
        isEditing && (titleDraft != savedTitleBaseline || docDraft != savedDocBaseline)
    }

    val listState = rememberLazyListState()
    val outlineItems = remember(docDraft.blocks) {
        NoteOutlineManager.extractOutline(docDraft.blocks)
    }
    var isSearchVisible by remember(note.id) { mutableStateOf(false) }
    var noteSearch by remember(note.id) { mutableStateOf("") }
    var selectedNoteSearchMatch by remember(note.id) { mutableIntStateOf(0) }
    val noteSearchMatches = remember(docDraft.blocks, noteSearch) {
        if (noteSearch.isBlank()) emptyList() else docDraft.blocks.flatMapIndexed { blockIndex, block ->
            val text = when (block.type) {
                NoteBlockType.DOCUMENT -> ""
                NoteBlockType.TABLE -> block.tableRows.joinToString(" ") { it.joinToString(" | ") }
                else -> MarkdownInlineVisualTransformation.filter(androidx.compose.ui.text.AnnotatedString(block.text)).text.text
            }
            buildList {
                var from = 0
                while (from <= text.length - noteSearch.length) {
                    val start = text.indexOf(noteSearch, from, ignoreCase = true)
                    if (start < 0) break
                    add(blockIndex to start)
                    from = start + noteSearch.length
                }
            }
        }
    }
    LaunchedEffect(noteSearchMatches, selectedNoteSearchMatch) {
        val match = noteSearchMatches.getOrNull(selectedNoteSearchMatch)
        if (match != null) listState.animateScrollToItem(match.first)
    }

    var clickedHeadingOverride by remember(note.id) { mutableStateOf<String?>(null) }
    var highlightedHeadingId by remember(note.id) { mutableStateOf<String?>(null) }
    var isProgrammaticScroll by remember(note.id) { mutableStateOf(false) }

    LaunchedEffect(highlightedHeadingId) {
        if (highlightedHeadingId != null) {
            kotlinx.coroutines.delay(2_600L)
            highlightedHeadingId = null
        }
    }

    LaunchedEffect(listState.isScrollInProgress, isProgrammaticScroll) {
        if (listState.isScrollInProgress && !isProgrammaticScroll) {
            clickedHeadingOverride = null
        }
    }

    val scrollActiveHeadingId by remember(docDraft.blocks) {
        derivedStateOf {
            val visibleIndices = listState.layoutInfo.visibleItemsInfo.map { it.index }
            NoteOutlineManager.resolveActiveHeadingId(
                blocks = docDraft.blocks,
                firstVisibleBlockIndex = listState.firstVisibleItemIndex,
                visibleBlockIndices = visibleIndices
            )
        }
    }

    val activeHeadingId = remember(clickedHeadingOverride, scrollActiveHeadingId, outlineItems) {
        val overrideId = clickedHeadingOverride
        if (overrideId != null && outlineItems.any { it.blockId == overrideId }) {
            overrideId
        } else {
            scrollActiveHeadingId
        }
    }

    suspend fun saveCurrentNote(exitToReadOnly: Boolean): Boolean {
        if (isSaving) return false
        isSaving = true
        val normalizedTitle = titleDraft.trim().ifBlank {
            savedTitleBaseline.ifBlank { "Untitled Note" }
        }
        val savedEntity = onSaveNote(note.id, normalizedTitle, docDraft)
        if (savedEntity != null) {
            val decodedSaved = NoteRichCodec.decode(savedEntity.contentJson)
            titleDraft = savedEntity.title
            docDraft = decodedSaved
            savedTitleBaseline = savedEntity.title
            savedDocBaseline = decodedSaved
        } else {
            titleDraft = normalizedTitle
            isSaving = false
            return false
        }
        isSaving = false
        if (exitToReadOnly) {
            isEditing = false
        }
        return true
    }

    fun discardUnsavedAndExit() {
        titleDraft = savedTitleBaseline
        docDraft = savedDocBaseline
        isEditing = false
        showUnsavedChangesDialog = false
        onBackToList()
    }

    fun handleAttemptBack() {
        if (hasUnsavedChanges) {
            showUnsavedChangesDialog = true
        } else {
            isEditing = false
            onBackToList()
        }
    }

    BackHandler {
        handleAttemptBack()
    }

    fun insertBlocksAfterActive(newBlocks: List<NoteBlock>) {
        if (newBlocks.isEmpty() || !isEditing) return
        val idx = docDraft.blocks.indexOfFirst { it.id == activeBlockId }
        val updated = if (idx >= 0) {
            docDraft.blocks.toMutableList().apply { addAll(idx + 1, newBlocks) }
        } else {
            docDraft.blocks + newBlocks
        }
        docDraft = docDraft.copy(blocks = updated)
        activeBlockId = newBlocks.last().id
    }

    fun moveBlock(blockId: String, delta: Int) {
        if (!isEditing) return
        val blocks = docDraft.blocks
        val idx = blocks.indexOfFirst { it.id == blockId }
        val target = idx + delta
        if (idx >= 0 && target in blocks.indices) {
            val mutable = blocks.toMutableList()
            val item = mutable.removeAt(idx)
            mutable.add(target, item)
            docDraft = docDraft.copy(blocks = mutable)
        }
    }

    fun removeBlock(blockId: String) {
        if (!isEditing || docDraft.blocks.size <= 1) return
        val idx = docDraft.blocks.indexOfFirst { it.id == blockId }
        val remaining = docDraft.blocks.filterNot { it.id == blockId }
        docDraft = docDraft.copy(blocks = remaining)
        if (activeBlockId == blockId) {
            activeBlockId = remaining.getOrNull((idx - 1).coerceAtLeast(0))?.id ?: remaining.firstOrNull()?.id
        }
    }

    fun copyTableToClipboard(rows: List<List<String>>, columnWidthsDp: List<Float>) {
        val tsv = NoteOutlineManager.serializeTableToClipboard(rows)
        if (tsv.isEmpty()) return
        NoteTableClipboardCache.lastTsv = tsv
        NoteTableClipboardCache.lastColumnWidthsDp = columnWidthsDp
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        clipboard.setPrimaryClip(ClipData.newPlainText("RUSH Table", tsv))
    }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null && isEditing) {
            scope.launch {
                val block = onAddImageFromUri(uri)
                if (block != null) {
                    insertBlocksAfterActive(listOf(block))
                }
            }
        }
    }

    val activeBlockIndex = docDraft.blocks.indexOfFirst { it.id == activeBlockId }
    val activeBlock = docDraft.blocks.getOrNull(activeBlockIndex)

    fun applyStyleToActiveSelection(targetType: NoteBlockType, headingLevel: Int = 1) {
        if (!isEditing) return
        val targetBlock = activeBlock?.takeIf { isEditableTextBlock(it.type) }
            ?: docDraft.blocks.lastOrNull { isEditableTextBlock(it.type) }
        if (targetBlock == null) {
            val fresh = NoteBlock(
                type = targetType,
                headingLevel = if (targetType == NoteBlockType.HEADING) headingLevel else 1,
                text = ""
            )
            docDraft = docDraft.copy(blocks = docDraft.blocks + fresh)
            activeBlockId = fresh.id
            return
        }
        val sel = textSelections[targetBlock.id] ?: TextRange(targetBlock.text.length)
        val result = NoteOutlineManager.applyBlockStyleToSelection(
            blocks = docDraft.blocks,
            targetBlockId = targetBlock.id,
            selectionStart = sel.start,
            selectionEnd = sel.end,
            targetType = targetType,
            headingLevel = headingLevel
        )
        docDraft = docDraft.copy(blocks = result.blocks)
        activeBlockId = result.focusedBlockId
        textSelections = textSelections + (
            result.focusedBlockId to TextRange(result.selectionStart, result.selectionEnd)
        )
    }

    fun updateActiveTextBlock(transform: (NoteBlock) -> NoteBlock) {
        if (!isEditing) return
        val targetId = activeBlockId ?: docDraft.blocks.lastOrNull { isEditableTextBlock(it.type) }?.id
        if (targetId == null) {
            val fresh = transform(NoteBlock(type = NoteBlockType.PARAGRAPH, text = ""))
            docDraft = docDraft.copy(blocks = docDraft.blocks + fresh)
            activeBlockId = fresh.id
            return
        }
        docDraft = docDraft.copy(
            blocks = docDraft.blocks.map { block ->
                if (block.id == targetId && isEditableTextBlock(block.type)) transform(block) else block
            }
        )
    }

    fun insertPastedText(
        pastedText: String,
        targetBlockId: String? = activeBlockId,
        selection: TextRange? = targetBlockId?.let { textSelections[it] }
    ) {
        if (pastedText.isEmpty()) return
        val targetBlock = docDraft.blocks.firstOrNull {
            it.id == targetBlockId && isEditableTextBlock(it.type)
        }
        val align = targetBlock?.align ?: NoteTextAlign.LEFT
        val tableRows = NoteOutlineManager.parseTableFromClipboard(pastedText)
        val markdownDetected = NoteOutlineManager.containsMarkdownSyntax(pastedText)
        val normalizedClipboard = normalizeClipboardLineEndings(pastedText).trim('\n')
        val cachedColumnWidths = if (tableRows != null && NoteTableClipboardCache.lastTsv == normalizedClipboard) {
            NoteTableClipboardCache.lastColumnWidthsDp
        } else {
            emptyList()
        }
        val parsedBlocks = when {
            tableRows != null -> listOf(
                NoteBlock(
                    type = NoteBlockType.TABLE,
                    tableRows = tableRows,
                    tableColumnWidthsDp = cachedColumnWidths
                )
            )
            markdownDetected -> NoteOutlineManager.parsePastedTextIntoBlocks(pastedText, align)
            else -> emptyList()
        }
        val isStructuredPaste = tableRows != null || parsedBlocks.any { it.type != NoteBlockType.PARAGRAPH } ||
            parsedBlocks.size > 1

        if (targetBlock == null) {
            val blocksToInsert = parsedBlocks.ifEmpty {
                listOf(NoteBlock(type = NoteBlockType.PARAGRAPH, text = pastedText, align = align))
            }
            insertBlocksAfterActive(blocksToInsert)
            return
        }

        val safeSelection = selection ?: TextRange(targetBlock.text.length)
        val start = safeSelection.min.coerceIn(0, targetBlock.text.length)
        val end = safeSelection.max.coerceIn(start, targetBlock.text.length)

        if (isStructuredPaste && parsedBlocks.isNotEmpty()) {
            val prefix = targetBlock.text.substring(0, start)
            val suffix = targetBlock.text.substring(end)
            val replacement = buildList {
                if (prefix.isNotEmpty()) add(targetBlock.copy(text = prefix))
                addAll(parsedBlocks)
                if (suffix.isNotEmpty()) add(targetBlock.copy(text = suffix))
            }
            val blockIndex = docDraft.blocks.indexOfFirst { it.id == targetBlock.id }
            if (blockIndex >= 0) {
                val updated = docDraft.blocks.toMutableList().apply {
                    removeAt(blockIndex)
                    addAll(blockIndex, replacement)
                }
                docDraft = docDraft.copy(blocks = updated)
                val focusBlock = replacement.getOrNull(if (prefix.isNotEmpty()) 1 else 0)
                activeBlockId = focusBlock?.id ?: replacement.lastOrNull()?.id
                focusBlock?.let { textSelections = textSelections + (it.id to TextRange(it.text.length)) }
            }
            return
        }

        val insertedText = if (markdownDetected) {
            NoteOutlineManager.normalizeInlineMarkdown(pastedText)
        } else {
            pastedText
        }
        val nextText = targetBlock.text.substring(0, start) + insertedText + targetBlock.text.substring(end)
        docDraft = docDraft.copy(
            blocks = docDraft.blocks.map { if (it.id == targetBlock.id) it.copy(text = nextText) else it }
        )
        activeBlockId = targetBlock.id
        textSelections = textSelections + (targetBlock.id to TextRange(start + insertedText.length))
    }

    fun handlePasteFromClipboard() {
        if (!isEditing) return
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
        val clip = clipboard.primaryClip ?: return
        if (clip.itemCount == 0) return
        val item = clip.getItemAt(0)
        val clipUri = item.uri
        if (clipUri != null) {
            val mime = context.contentResolver.getType(clipUri).orEmpty()
            if (mime.startsWith("image/", ignoreCase = true)) {
                scope.launch {
                    val decoded = withContext(Dispatchers.IO) {
                        runCatching {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                                val src = ImageDecoder.createSource(context.contentResolver, clipUri)
                                ImageDecoder.decodeBitmap(src)
                            } else {
                                @Suppress("DEPRECATION")
                                MediaStore.Images.Media.getBitmap(context.contentResolver, clipUri)
                            }
                        }.getOrNull()
                    }
                    val block = if (decoded != null) {
                        onPasteBitmapImage(decoded).also { decoded.recycle() }
                    } else {
                        onAddImageFromUri(clipUri)
                    }
                    if (block != null) {
                        insertBlocksAfterActive(listOf(block))
                    }
                }
                return
            }
        }
        val pastedText = item.coerceToText(context)?.toString().orEmpty()
        if (pastedText.isEmpty()) return
        val targetBlock = docDraft.blocks.firstOrNull { it.id == activeBlockId && isEditableTextBlock(it.type) }
        val selection = targetBlock?.let { textSelections[it.id] ?: TextRange(it.text.length) }
        insertPastedText(pastedText, targetBlock?.id, selection)
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        // Clean Top Bar:
        // Left: Back navigation (separate)
        // Center: Document title (clean borderless Docs-style title)
        // Right: Save (only when editing) | Navigation Pane toggle (separate) | Three-dot action menu (Edit & Delete)
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            IconButton(
                onClick = { handleAttemptBack() },
                modifier = Modifier.size(40.dp)
            ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back to notes")
            }

            if (isEditing) {
                BasicTextField(
                    value = titleDraft,
                    onValueChange = { titleDraft = it },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp, vertical = 6.dp),
                    decorationBox = { innerTextField ->
                        Box(modifier = Modifier.fillMaxWidth()) {
                            if (titleDraft.isEmpty()) {
                                Text(
                                    text = "Untitled Note",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                                )
                            }
                            innerTextField()
                        }
                    }
                )
            } else {
                Text(
                    text = titleDraft.ifBlank { "Untitled Note" },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 6.dp)
                )
            }

            if (isEditing) {
                Button(
                    onClick = {
                        scope.launch {
                            saveCurrentNote(exitToReadOnly = true)
                        }
                    },
                    enabled = !isSaving,
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(if (isSaving) "Saving..." else "Save", maxLines = 1)
                }
            }

            IconButton(
                onClick = { isSearchVisible = !isSearchVisible; if (!isSearchVisible) noteSearch = "" },
                modifier = Modifier.size(38.dp)
            ) {
                Icon(Icons.Rounded.Search, contentDescription = if (isSearchVisible) "Close note search" else "Search note")
            }

            // Navigation Pane toggle — strictly separate from the three-dot action menu
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = if (isNavPaneOpen) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
                modifier = Modifier.size(38.dp)
            ) {
                IconButton(
                    onClick = { isNavPaneOpen = !isNavPaneOpen },
                    modifier = Modifier.fillMaxSize()
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.FormatListBulleted,
                        contentDescription = if (isNavPaneOpen) "Close navigation pane" else "Open navigation pane",
                        tint = if (isNavPaneOpen) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        modifier = Modifier.size(20.dp)
                    )
                }
            }

            // Upper-right three-dot action menu containing Edit and Delete (no navigation controls inside)
            Box {
                IconButton(
                    onClick = { showOverflowMenu = true },
                    modifier = Modifier
                        .size(38.dp)
                        .guideTarget(GuideTargets.NOTES_MORE_MENU)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.MoreVert,
                        contentDescription = "Note actions",
                        tint = MaterialTheme.colorScheme.onSurface,
                        modifier = Modifier.size(20.dp)
                    )
                }
                DropdownMenu(
                    expanded = showOverflowMenu,
                    onDismissRequest = { showOverflowMenu = false }
                ) {
                    if (!isEditing) {
                        DropdownMenuItem(
                            text = { Text("Edit") },
                            leadingIcon = {
                                Icon(Icons.Rounded.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                showOverflowMenu = false
                                isEditing = true
                            }
                        )
                    } else {
                        DropdownMenuItem(
                            text = { Text(if (isSaving) "Saving..." else "Save & Finish Editing") },
                            enabled = !isSaving,
                            leadingIcon = {
                                Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                            },
                            onClick = {
                                showOverflowMenu = false
                                scope.launch {
                                    saveCurrentNote(exitToReadOnly = true)
                                }
                            }
                        )
                    }
                    DropdownMenuItem(
                        text = { Text("Delete", color = MaterialTheme.colorScheme.error) },
                        leadingIcon = {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(18.dp)
                            )
                        },
                        onClick = {
                            showOverflowMenu = false
                            showDeleteConfirm = true
                        }
                    )
                }
            }
        }

        if (isSearchVisible) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                OutlinedTextField(
                    value = noteSearch,
                    onValueChange = { noteSearch = it; selectedNoteSearchMatch = 0 },
                    singleLine = true,
                    placeholder = { Text("Search note") },
                    modifier = Modifier.widthIn(min = 150.dp, max = 220.dp).heightIn(max = 58.dp),
                    textStyle = MaterialTheme.typography.bodySmall
                )
                Text(
                    "${if (noteSearchMatches.isEmpty()) 0 else selectedNoteSearchMatch + 1} of ${noteSearchMatches.size}",
                    style = MaterialTheme.typography.labelSmall,
                    modifier = Modifier.padding(horizontal = 6.dp)
                )
                IconButton(
                    onClick = { if (noteSearchMatches.size > 1) selectedNoteSearchMatch = (selectedNoteSearchMatch - 1 + noteSearchMatches.size) % noteSearchMatches.size },
                    enabled = noteSearchMatches.size > 1
                ) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match") }
                IconButton(
                    onClick = { if (noteSearchMatches.size > 1) selectedNoteSearchMatch = (selectedNoteSearchMatch + 1) % noteSearchMatches.size },
                    enabled = noteSearchMatches.size > 1
                ) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match") }
                IconButton(onClick = { noteSearch = ""; selectedNoteSearchMatch = 0; isSearchVisible = false }) {
                    Icon(Icons.Rounded.Close, contentDescription = "Close note search")
                }
            }
        }

        // Subtle document status bar
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 6.dp)
        ) {
            Text(
                text = when {
                    isSaving -> "Saving..."
                    hasUnsavedChanges -> "Editing • Unsaved changes"
                    isEditing -> "Editing"
                    else -> "Read-only"
                },
                style = MaterialTheme.typography.labelSmall,
                fontWeight = if (hasUnsavedChanges) FontWeight.SemiBold else FontWeight.Normal,
                color = if (hasUnsavedChanges) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
            )
            val outlineSummary = if (outlineItems.isNotEmpty()) {
                "${outlineItems.size} heading(s)"
            } else {
                "${docDraft.blocks.size} section(s)"
            }
            Text(
                text = outlineSummary,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        if (isEditing) {
            RichNoteFormattingToolbar(
                activeBlock = activeBlock,
                onSetHeading = { level ->
                    applyStyleToActiveSelection(NoteBlockType.HEADING, headingLevel = level)
                },
                onSetParagraph = {
                    applyStyleToActiveSelection(NoteBlockType.PARAGRAPH)
                },
                onSetListType = { listType ->
                    applyStyleToActiveSelection(listType)
                },
                onSetAlignment = { align ->
                    val targetId = activeBlockId
                    if (targetId != null) {
                        docDraft = docDraft.copy(
                            blocks = docDraft.blocks.map { block ->
                                if (block.id == targetId && (isEditableTextBlock(block.type) || block.type == NoteBlockType.IMAGE)) {
                                    block.copy(align = align)
                                } else {
                                    block
                                }
                            }
                        )
                    }
                },
                onWrapInlineStyle = { marker ->
                    updateActiveTextBlock { block ->
                        val sel = textSelections[block.id] ?: TextRange(block.text.length)
                        val start = sel.min.coerceIn(0, block.text.length)
                        val end = sel.max.coerceIn(start, block.text.length)
                        val updated = if (start < end) {
                            val inner = block.text.substring(start, end)
                            block.text.substring(0, start) + marker + inner + marker + block.text.substring(end)
                        } else {
                            block.text + marker + "text" + marker
                        }
                        block.copy(text = updated)
                    }
                },
                onAddTable = { showTableSizeDialog = true },
                onPickImage = { imagePicker.launch("image/*") },
                onPasteFromClipboard = { handlePasteFromClipboard() },
                canMoveActiveUp = activeBlockIndex > 0,
                canMoveActiveDown = activeBlockIndex in 0 until docDraft.blocks.lastIndex,
                canRemoveActive = activeBlock != null && docDraft.blocks.size > 1,
                onMoveActiveUp = { activeBlockId?.let { moveBlock(it, -1) } },
                onMoveActiveDown = { activeBlockId?.let { moveBlock(it, 1) } },
                onRemoveActive = { activeBlockId?.let { removeBlock(it) } }
            )
        }

        val numberedOrdinals = remember(docDraft.blocks) {
            buildMap {
                var counter = 0
                docDraft.blocks.forEach { block ->
                    if (block.type == NoteBlockType.NUMBERED_LIST) {
                        counter += 1
                        put(block.id, counter)
                    } else {
                        counter = 0
                    }
                }
            }
        }

        val noteAppearsEmpty = remember(docDraft.blocks) {
            docDraft.blocks.all { block ->
                isEditableTextBlock(block.type) && block.text.isBlank()
            }
        }

        // Continuous Docs-like document canvas
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            LazyColumn(
                state = listState,
                contentPadding = PaddingValues(start = 8.dp, end = 18.dp, top = 10.dp, bottom = 10.dp),
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.fillMaxSize().padding(end = 8.dp)
            ) {
                itemsIndexed(docDraft.blocks, key = { _, block -> block.id }) { index, block ->
                    val itemNumber = numberedOrdinals[block.id] ?: 1
                    val blockMatches = noteSearchMatches.filter { it.first == index }.map { it.second }
                    val activeMatchInBlock = noteSearchMatches.getOrNull(selectedNoteSearchMatch)
                        ?.takeIf { it.first == index }?.let { blockMatches.indexOf(it.second) }
                    val isSearchTargetBlock = activeMatchInBlock != null

                    when (block.type) {
                        NoteBlockType.HEADING,
                        NoteBlockType.PARAGRAPH,
                        NoteBlockType.BULLET_LIST,
                        NoteBlockType.NUMBERED_LIST,
                        NoteBlockType.BLOCKQUOTE,
                        NoteBlockType.CODE_BLOCK -> {
                            val textStyle = when (block.type) {
                                NoteBlockType.HEADING -> when (block.headingLevel) {
                                    1 -> MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.Bold)
                                    2 -> MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold)
                                    else -> MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.SemiBold)
                                }
                                else -> MaterialTheme.typography.bodyLarge
                            }
                            val resolvedAlign = when (block.align) {
                                NoteTextAlign.LEFT -> TextAlign.Start
                                NoteTextAlign.CENTER -> TextAlign.Center
                                NoteTextAlign.RIGHT -> TextAlign.End
                            }
                            val prefix = when (block.type) {
                                NoteBlockType.BULLET_LIST -> "• "
                                NoteBlockType.NUMBERED_LIST -> "$itemNumber. "
                                else -> ""
                            }
                            val topPadding = when {
                                block.type == NoteBlockType.HEADING && block.headingLevel == 1 -> if (index == 0) 2.dp else 14.dp
                                block.type == NoteBlockType.HEADING && block.headingLevel == 2 -> if (index == 0) 2.dp else 10.dp
                                block.type == NoteBlockType.HEADING -> if (index == 0) 2.dp else 8.dp
                                block.type == NoteBlockType.BULLET_LIST || block.type == NoteBlockType.NUMBERED_LIST -> 2.dp
                                else -> 3.dp
                            }
                            val bottomPadding = when (block.type) {
                                NoteBlockType.HEADING -> 4.dp
                                NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST -> 2.dp
                                else -> 4.dp
                            }
                            val listIndent = if (block.type == NoteBlockType.BULLET_LIST || block.type == NoteBlockType.NUMBERED_LIST) {
                                10.dp
                            } else {
                                0.dp
                            }

                            val isHeadingNavHighlighted =
                                block.type == NoteBlockType.HEADING && highlightedHeadingId == block.id
                            val headingBgColor by androidx.compose.animation.animateColorAsState(
                                targetValue = when {
                                    isHeadingNavHighlighted -> MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)
                                    isSearchTargetBlock -> Color(0xFFFFB74D).copy(alpha = 0.22f)
                                    blockMatches.isNotEmpty() -> Color(0xFFFFF176).copy(alpha = 0.16f)
                                    else -> Color.Transparent
                                },
                                animationSpec = androidx.compose.animation.core.tween(durationMillis = 300),
                                label = "heading_nav_highlight"
                            )

                            if (isPreviewMode) {
                                SelectionContainer {
                                    Row(
                                        verticalAlignment = Alignment.Top,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(start = listIndent, top = topPadding, bottom = bottomPadding)
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(headingBgColor)
                                            .padding(
                                                horizontal = if (isHeadingNavHighlighted) 6.dp else 0.dp,
                                                vertical = if (isHeadingNavHighlighted) 4.dp else 0.dp
                                            )
                                    ) {
                                        if (isHeadingNavHighlighted) {
                                            Box(
                                                modifier = Modifier
                                                    .width(3.dp)
                                                    .height(22.dp)
                                                    .padding(top = 2.dp)
                                                    .clip(RoundedCornerShape(2.dp))
                                                    .background(MaterialTheme.colorScheme.primary)
                                            )
                                            Spacer(Modifier.width(6.dp))
                                        }
                                        if (prefix.isNotEmpty()) {
                                            Text(
                                                text = prefix,
                                                style = textStyle,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary
                                            )
                                        }
                                        FormattedNoteText(
                                            text = block.text,
                                            style = textStyle,
                                            color = MaterialTheme.colorScheme.onBackground,
                                            textAlign = block.align,
                                            searchQuery = noteSearch,
                                            searchMatchStarts = blockMatches,
                                            selectedSearchMatch = activeMatchInBlock,
                                            modifier = Modifier.weight(1f)
                                        )
                                    }
                                }
                            } else {
                                val isActiveText = activeBlockId == block.id
                                var fieldValue by remember(block.id) {
                                    mutableStateOf(
                                        TextFieldValue(
                                            text = block.text,
                                            selection = textSelections[block.id] ?: TextRange(block.text.length)
                                        )
                                    )
                                }
                                LaunchedEffect(block.text, textSelections[block.id]) {
                                    val desiredSel = textSelections[block.id]
                                    if (fieldValue.text != block.text) {
                                        val safeSel = desiredSel?.let {
                                            TextRange(
                                                it.start.coerceIn(0, block.text.length),
                                                it.end.coerceIn(0, block.text.length)
                                            )
                                        } ?: TextRange(block.text.length)
                                        fieldValue = TextFieldValue(text = block.text, selection = safeSel)
                                    } else if (desiredSel != null && fieldValue.selection != desiredSel) {
                                        val safeSel = TextRange(
                                            desiredSel.start.coerceIn(0, block.text.length),
                                            desiredSel.end.coerceIn(0, block.text.length)
                                        )
                                        fieldValue = fieldValue.copy(selection = safeSel)
                                    }
                                }

                                // Seamless borderless Docs-style text block (no boxed container)
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(top = topPadding, bottom = bottomPadding)
                                        .background(
                                            when {
                                                isSearchTargetBlock -> Color(0xFFFFB74D).copy(alpha = 0.22f)
                                                blockMatches.isNotEmpty() -> Color(0xFFFFF176).copy(alpha = 0.18f)
                                                else -> Color.Transparent
                                            },
                                            RoundedCornerShape(4.dp)
                                        )
                                ) {
                                    // Subtle 2dp indicator on the active block only
                                    Box(
                                        modifier = Modifier
                                            .width(2.5.dp)
                                            .height(if (block.type == NoteBlockType.HEADING) 22.dp else 18.dp)
                                            .padding(top = 2.dp)
                                            .clip(RoundedCornerShape(2.dp))
                                            .background(
                                                if (isActiveText) MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                                                else Color.Transparent
                                            )
                                    )
                                    Spacer(Modifier.width(6.dp + listIndent))
                                    if (prefix.isNotEmpty()) {
                                        Text(
                                            text = prefix,
                                            style = textStyle,
                                            fontWeight = FontWeight.Bold,
                                            color = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.padding(end = 2.dp)
                                        )
                                    }
                                    BasicTextField(
                                        value = fieldValue,
                                        onValueChange = { nextVal ->
                                            val selectionReplaced = fieldValue.selection.start != fieldValue.selection.end
                                            val textDelta = nextVal.text.length - fieldValue.text.length
                                            val likelyPaste = selectionReplaced || kotlin.math.abs(textDelta) >= 3
                                            val clipboardText = if (likelyPaste && nextVal.text != fieldValue.text) {
                                                readClipboardText(context)
                                            } else null
                                            if (clipboardText != null &&
                                                NoteOutlineManager.containsMarkdownSyntax(clipboardText) &&
                                                NoteOutlineManager.matchesClipboardPaste(
                                                    previousText = fieldValue.text,
                                                    currentText = nextVal.text,
                                                    selectionStart = fieldValue.selection.start,
                                                    selectionEnd = fieldValue.selection.end,
                                                    clipboardText = clipboardText
                                                )
                                            ) {
                                                insertPastedText(clipboardText, block.id, fieldValue.selection)
                                                return@BasicTextField
                                            }

                                            if (nextVal.text.length < fieldValue.text.length) {
                                                val markerSafeEdit = NoteOutlineManager.sanitizeMarkerBoundaryBackspace(
                                                    oldText = fieldValue.text,
                                                    newText = nextVal.text,
                                                    newCursorOffset = nextVal.selection.start
                                                )
                                                if (markerSafeEdit != null) {
                                                    val safeValue = TextFieldValue(
                                                        text = markerSafeEdit.text,
                                                        selection = TextRange(markerSafeEdit.cursorOffset)
                                                    )
                                                    fieldValue = safeValue
                                                    textSelections = textSelections + (block.id to safeValue.selection)
                                                    docDraft = docDraft.copy(
                                                        blocks = docDraft.blocks.map {
                                                            if (it.id == block.id) it.copy(text = safeValue.text) else it
                                                        }
                                                    )
                                                    return@BasicTextField
                                                }
                                            }

                                            // Detect pasted table directly into an active text field
                                            if (nextVal.text.length - block.text.length >= 3) {
                                                val parsedTable = NoteOutlineManager.parseTableFromClipboard(nextVal.text)
                                                if (parsedTable != null && block.text.isBlank()) {
                                                    val currentIdx = docDraft.blocks.indexOfFirst { it.id == block.id }
                                                    if (currentIdx >= 0) {
                                                        val newTable = NoteBlock(
                                                            type = NoteBlockType.TABLE,
                                                            tableRows = parsedTable
                                                        )
                                                        val mutable = docDraft.blocks.toMutableList()
                                                        mutable[currentIdx] = newTable
                                                        docDraft = docDraft.copy(blocks = mutable)
                                                        activeBlockId = newTable.id
                                                        return@BasicTextField
                                                    }
                                                }
                                            }

                                            // Pressing Enter in a Heading seamlessly creates a Paragraph below
                                            if (block.type == NoteBlockType.HEADING &&
                                                nextVal.text.length == block.text.length + 1 &&
                                                nextVal.text.contains('\n')
                                            ) {
                                                val newlineIdx = nextVal.text.indexOf('\n')
                                                val headingPart = nextVal.text.substring(0, newlineIdx)
                                                val nextParagraphText = nextVal.text.substring(newlineIdx + 1)
                                                val newParagraph = NoteBlock(
                                                    type = NoteBlockType.PARAGRAPH,
                                                    text = nextParagraphText,
                                                    align = block.align
                                                )
                                                val currentIdx = docDraft.blocks.indexOfFirst { it.id == block.id }
                                                if (currentIdx >= 0) {
                                                    val mutable = docDraft.blocks.toMutableList()
                                                    mutable[currentIdx] = block.copy(text = headingPart)
                                                    mutable.add(currentIdx + 1, newParagraph)
                                                    docDraft = docDraft.copy(blocks = mutable)
                                                    activeBlockId = newParagraph.id
                                                    textSelections = textSelections + (newParagraph.id to TextRange(0))
                                                    return@BasicTextField
                                                }
                                            }

                                            if (block.type == NoteBlockType.PARAGRAPH) {
                                                val parsedHeading = NoteOutlineManager.parseMarkdownHeadingPrefix(nextVal.text)
                                                if (parsedHeading != null) {
                                                    val removedChars = (nextVal.text.length - parsedHeading.strippedText.length)
                                                        .coerceAtLeast(0)
                                                    val selStart = (nextVal.selection.start - removedChars)
                                                        .coerceIn(0, parsedHeading.strippedText.length)
                                                    val selEnd = (nextVal.selection.end - removedChars)
                                                        .coerceIn(0, parsedHeading.strippedText.length)
                                                    val adjustedVal = TextFieldValue(
                                                        text = parsedHeading.strippedText,
                                                        selection = TextRange(selStart, selEnd)
                                                    )
                                                    fieldValue = adjustedVal
                                                    textSelections = textSelections + (block.id to adjustedVal.selection)
                                                    docDraft = docDraft.copy(
                                                        blocks = docDraft.blocks.map {
                                                            if (it.id == block.id) {
                                                                it.copy(
                                                                    type = NoteBlockType.HEADING,
                                                                    headingLevel = parsedHeading.level,
                                                                    text = parsedHeading.strippedText
                                                                )
                                                            } else {
                                                                it
                                                            }
                                                        }
                                                    )
                                                    return@BasicTextField
                                                }

                                                if (nextVal.text.contains('\n') && nextVal.text.length - block.text.length >= 2) {
                                                    val pastedBlocks = NoteOutlineManager.parsePastedTextIntoBlocks(
                                                        pastedText = nextVal.text,
                                                        align = block.align
                                                    )
                                                    if (pastedBlocks.any { it.type == NoteBlockType.HEADING }) {
                                                        val currentIdx = docDraft.blocks.indexOfFirst { it.id == block.id }
                                                        if (currentIdx >= 0) {
                                                            val mutable = docDraft.blocks.toMutableList()
                                                            mutable.removeAt(currentIdx)
                                                            mutable.addAll(currentIdx, pastedBlocks)
                                                            docDraft = docDraft.copy(blocks = mutable)
                                                            activeBlockId = pastedBlocks.last().id
                                                            return@BasicTextField
                                                        }
                                                    }
                                                }
                                            }

                                            fieldValue = nextVal
                                            textSelections = textSelections + (block.id to nextVal.selection)
                                            docDraft = docDraft.copy(
                                                blocks = docDraft.blocks.map {
                                                    if (it.id == block.id) it.copy(text = nextVal.text) else it
                                                }
                                            )
                                        },
                                        textStyle = textStyle.copy(
                                            textAlign = resolvedAlign,
                                            color = MaterialTheme.colorScheme.onBackground
                                        ),
                                        visualTransformation = MarkdownInlineVisualTransformation,
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier
                                            .weight(1f)
                                            .defaultMinSize(minHeight = 26.dp)
                                            .onFocusChanged { focusState ->
                                                if (focusState.isFocused) activeBlockId = block.id
                                            },
                                        decorationBox = { innerTextField ->
                                            Box(modifier = Modifier.fillMaxWidth()) {
                                                if (fieldValue.text.isEmpty() && (isActiveText || docDraft.blocks.size == 1)) {
                                                    Text(
                                                        text = when (block.type) {
                                                            NoteBlockType.HEADING -> "Heading ${block.headingLevel}"
                                                            NoteBlockType.BULLET_LIST -> "List item"
                                                            NoteBlockType.NUMBERED_LIST -> "Numbered item"
                                                            else -> "Start writing your note..."
                                                        },
                                                        style = textStyle.copy(textAlign = resolvedAlign),
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f),
                                                        modifier = Modifier.fillMaxWidth()
                                                    )
                                                }
                                                innerTextField()
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        NoteBlockType.TABLE -> {
                            if (isPreviewMode) {
                                SelectionContainer {
                                    NoteTableBlockCard(
                                        block = block,
                                        onRowsChange = {},
                                        searchQuery = noteSearch,
                                        onRemoveBlock = {},
                                        isPreviewMode = true,
                                        isActive = false,
                                        modifier = Modifier.background(
                                            if (isSearchTargetBlock) Color(0xFFFFB74D).copy(alpha = 0.22f)
                                            else if (blockMatches.isNotEmpty()) Color(0xFFFFF176).copy(alpha = 0.18f)
                                            else Color.Transparent,
                                            RoundedCornerShape(4.dp)
                                        ),
                                        onCopyTable = { rows, widths -> copyTableToClipboard(rows, widths) }
                                    )
                                }
                            } else {
                                NoteTableBlockCard(
                                    block = block,
                                    onRowsChange = { updatedRows ->
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.map {
                                                if (it.id == block.id) it.copy(tableRows = updatedRows) else it
                                            }
                                        )
                                    },
                                    searchQuery = noteSearch,
                                    onRemoveBlock = { removeBlock(block.id) },
                                    isPreviewMode = false,
                                    isActive = activeBlockId == block.id,
                                    modifier = Modifier.background(
                                        if (isSearchTargetBlock) Color(0xFFFFB74D).copy(alpha = 0.22f)
                                        else if (blockMatches.isNotEmpty()) Color(0xFFFFF176).copy(alpha = 0.18f)
                                        else Color.Transparent,
                                        RoundedCornerShape(4.dp)
                                    ),
                                    onSelectBlock = { activeBlockId = block.id },
                                    onColumnWidthsChange = { updatedWidths ->
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.map {
                                                if (it.id == block.id) it.copy(tableColumnWidthsDp = updatedWidths) else it
                                            }
                                        )
                                    },
                                    onCopyTable = { rows, widths -> copyTableToClipboard(rows, widths) },
                                    canMoveUp = index > 0,
                                    canMoveDown = index < docDraft.blocks.lastIndex,
                                    onMoveUp = { moveBlock(block.id, -1) },
                                    onMoveDown = { moveBlock(block.id, 1) }
                                )
                            }
                        }

                        NoteBlockType.IMAGE -> {
                            val file = block.attachmentFileName?.let(noteFileProvider)
                            NoteImageBlockCard(
                                block = block,
                                imageFile = file,
                                onCaptionChange = { caption ->
                                    if (isEditing) {
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.map {
                                                if (it.id == block.id) it.copy(text = caption) else it
                                            }
                                        )
                                    }
                                },
                                onRemoveBlock = { removeBlock(block.id) },
                                isPreviewMode = isPreviewMode,
                                isSelected = isEditing && activeBlockId == block.id,
                                onSelectBlock = { activeBlockId = block.id },
                                onWidthFractionChange = { updatedFraction ->
                                    if (isEditing) {
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.map {
                                                if (it.id == block.id) {
                                                    it.copy(displayWidthFraction = updatedFraction.coerceIn(0.28f, 1.0f))
                                                } else {
                                                    it
                                                }
                                            }
                                        )
                                    }
                                },
                                onAlignmentChange = { align ->
                                    if (isEditing) {
                                        docDraft = docDraft.copy(
                                            blocks = docDraft.blocks.map {
                                                if (it.id == block.id) it.copy(align = align) else it
                                            }
                                        )
                                    }
                                },
                                canMoveUp = index > 0,
                                canMoveDown = index < docDraft.blocks.lastIndex,
                                onMoveUp = if (isEditing) ({ moveBlock(block.id, -1) }) else null,
                                onMoveDown = if (isEditing) ({ moveBlock(block.id, 1) }) else null
                            )
                        }

                        NoteBlockType.DIVIDER -> {
                            HorizontalDivider(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.outlineVariant
                            )
                        }

                        NoteBlockType.DOCUMENT -> {
                            val attachmentFile = block.attachmentFileName?.let(noteFileProvider)
                            val exportOriginal: () -> Unit = {
                                attachmentFile?.takeIf { it.isFile }?.let { source ->
                                    pendingPdfExport = source
                                    exportPdfLauncher.launch(block.attachmentDisplayName?.takeIf { it.endsWith(".pdf", true) } ?: "document.pdf")
                                }
                            }
                            val saveRichContent: (String) -> Unit = { encoded ->
                                val updated = docDraft.copy(
                                    blocks = docDraft.blocks.map { current ->
                                        if (current.id == block.id) current.copy(text = encoded) else current
                                    }
                                )
                                docDraft = updated
                                scope.launch {
                                    val saved = onSaveNote(note.id, titleDraft, updated)
                                    if (saved != null) {
                                        val savedDocument = NoteRichCodec.decode(saved.contentJson)
                                        docDraft = savedDocument
                                        savedDocBaseline = savedDocument
                                        savedTitleBaseline = saved.title
                                        titleDraft = saved.title
                                    }
                                }
                            }
                            if (isPreviewMode) {
                                NoteDocumentInlineContent(
                                    block = block,
                                    documentFile = attachmentFile,
                                    fileName = block.attachmentDisplayName?.takeIf { it.isNotBlank() } ?: block.attachmentFileName.orEmpty(),
                                    mimeType = block.attachmentMimeType.orEmpty(),
                                    attachmentFileProvider = noteFileProvider,
                                    searchQuery = noteSearch,
                                    onAddImageFromUri = onAddImageFromUri,
                                    onExportOriginal = exportOriginal,
                                    onSaveRichContent = saveRichContent
                                )
                            } else {
                                NoteDocumentAttachmentCard(
                                    block = block,
                                    documentFile = attachmentFile,
                                    attachmentFileProvider = noteFileProvider,
                                    onAddImageFromUri = onAddImageFromUri,
                                    onExportOriginal = exportOriginal,
                                    onSaveRichContent = saveRichContent,
                                    onRemoveBlock = { removeBlock(block.id) },
                                    isPreviewMode = false,
                                    canMoveUp = index > 0,
                                    canMoveDown = index < docDraft.blocks.lastIndex,
                                    onMoveUp = { moveBlock(block.id, -1) },
                                    onMoveDown = { moveBlock(block.id, 1) }
                                )
                            }
                        }
                    }
                }

                if (isPreviewMode && noteAppearsEmpty) {
                    item(key = "read_only_empty_hint") {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 32.dp)
                        ) {
                            Text(
                                text = "This note is currently empty.",
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = "Notes open in read-only mode to prevent accidental changes. Open the menu (⋮) in the upper-right and tap Edit to start writing.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                textAlign = TextAlign.Center
                            )
                        }
                    }
                }

                // Natural Docs-like clickable page tail to continue writing without boxed footer buttons
                if (isEditing) {
                    item(key = "docs_canvas_tail") {
                        Box(
                            contentAlignment = Alignment.TopStart,
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(140.dp)
                                .clickable(
                                    interactionSource = remember { MutableInteractionSource() },
                                    indication = null
                                ) {
                                    val last = docDraft.blocks.lastOrNull()
                                    if (last != null && last.type == NoteBlockType.PARAGRAPH && last.text.isEmpty()) {
                                        activeBlockId = last.id
                                    } else {
                                        val nextParagraph = NoteBlock(type = NoteBlockType.PARAGRAPH, text = "")
                                        docDraft = docDraft.copy(blocks = docDraft.blocks + nextParagraph)
                                        activeBlockId = nextParagraph.id
                                    }
                                }
                                .padding(top = 12.dp, start = 8.dp)
                        ) {
                            Text(
                                text = "Tap to add a paragraph...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                            )
                        }
                    }
                }
            }

            DeckNotesVerticalScrollbar(
                listState = listState,
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .fillMaxHeight()
                    .padding(end = 2.dp, top = 6.dp, bottom = 6.dp)
            )

            // Collapsible Word-style Navigation Pane overlay docked on the right side.
            // Explicitly qualified so Kotlin resolves top-level AnimatedVisibility inside Box.
            androidx.compose.animation.AnimatedVisibility(
                visible = isNavPaneOpen,
                enter = fadeIn(),
                exit = fadeOut(),
                modifier = Modifier.matchParentSize()
            ) {
                Box(
                    modifier = Modifier
                        .fillMaxSize()
                        .background(Color.Black.copy(alpha = 0.22f))
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            isNavPaneOpen = false
                        }
                )
            }

            androidx.compose.animation.AnimatedVisibility(
                visible = isNavPaneOpen,
                enter = slideInHorizontally(initialOffsetX = { it }) + fadeIn(),
                exit = slideOutHorizontally(targetOffsetX = { it }) + fadeOut(),
                modifier = Modifier.align(Alignment.CenterEnd)
            ) {
                DeckNotesNavigationPane(
                    outlineItems = outlineItems,
                    activeHeadingId = activeHeadingId,
                    onSelectHeading = { item ->
                        clickedHeadingOverride = item.blockId
                        highlightedHeadingId = item.blockId
                        activeBlockId = item.blockId
                        scope.launch {
                            if (item.blockIndex in docDraft.blocks.indices) {
                                isProgrammaticScroll = true
                                try {
                                    listState.animateScrollToItem(item.blockIndex)
                                } finally {
                                    isProgrammaticScroll = false
                                }
                            }
                        }
                    },
                    onClose = { isNavPaneOpen = false },
                    modifier = Modifier
                        .fillMaxHeight()
                        .widthIn(min = 220.dp, max = 280.dp)
                        .fillMaxWidth(0.72f)
                )
            }
        }
    }

    if (showUnsavedChangesDialog) {
        RushDialog(
            onDismissRequest = { showUnsavedChangesDialog = false },
            title = { Text("Unsaved Changes") },
            text = { Text("You have unsaved edits in '${titleDraft.ifBlank { note.title }}'. What would you like to do?") },
            confirmButton = {
                Button(
                    enabled = !isSaving,
                    onClick = {
                        scope.launch {
                            val saved = saveCurrentNote(exitToReadOnly = true)
                            if (saved) {
                                showUnsavedChangesDialog = false
                                onBackToList()
                            }
                        }
                    }
                ) {
                    Text(if (isSaving) "Saving..." else "Save")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TextButton(
                        onClick = { showUnsavedChangesDialog = false }
                    ) {
                        Text("Cancel")
                    }
                    TextButton(
                        onClick = { discardUnsavedAndExit() }
                    ) {
                        Text("Discard", color = MaterialTheme.colorScheme.error)
                    }
                }
            }
        )
    }

    if (showTableSizeDialog) {
        var rowCount by remember { mutableIntStateOf(2) }
        var colCount by remember { mutableIntStateOf(2) }
        RushDialog(
            onDismissRequest = { showTableSizeDialog = false },
            title = { Text("Insert Table") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Rows", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { if (rowCount > 1) rowCount-- },
                                enabled = rowCount > 1,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("-") }
                            Text("$rowCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = { if (rowCount < 12) rowCount++ },
                                enabled = rowCount < 12,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("+") }
                        }
                    }
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text("Columns", style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = { if (colCount > 1) colCount-- },
                                enabled = colCount > 1,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("-") }
                            Text("$colCount", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                            OutlinedButton(
                                onClick = { if (colCount < 8) colCount++ },
                                enabled = colCount < 8,
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp)
                            ) { Text("+") }
                        }
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        val header = List(colCount) { idx -> "Column ${idx + 1}" }
                        val bodyRows = List((rowCount - 1).coerceAtLeast(0)) { List(colCount) { "" } }
                        insertBlocksAfterActive(
                            listOf(
                                NoteBlock(
                                    type = NoteBlockType.TABLE,
                                    tableRows = listOf(header) + bodyRows
                                )
                            )
                        )
                        showTableSizeDialog = false
                    }
                ) { Text("Add Table") }
            },
            dismissButton = {
                TextButton(onClick = { showTableSizeDialog = false }) { Text("Cancel") }
            }
        )
    }

    if (showDeleteConfirm) {
        RushDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete Note?") },
            text = { Text("Permanently remove '${titleDraft.ifBlank { note.title }}' from this deck?") },
            confirmButton = {
                TextButton(
                    onClick = {
                        showDeleteConfirm = false
                        onDeleteNote()
                    }
                ) { Text("Delete", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun DeckNotesVerticalScrollbar(listState: LazyListState, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val layout = listState.layoutInfo
    val totalItems = layout.totalItemsCount
    val viewportPx = (layout.viewportEndOffset - layout.viewportStartOffset).coerceAtLeast(1)
    val visibleItems = layout.visibleItemsInfo
    val averageItemPx = visibleItems.map { it.size }.average().toFloat().takeIf { it > 0f } ?: viewportPx.toFloat()
    val estimatedContentPx = (averageItemPx * totalItems).coerceAtLeast(viewportPx.toFloat())
    val minThumbPx = with(density) { 44.dp.toPx() }.coerceAtMost(viewportPx.toFloat())
    val thumbHeightPx = (viewportPx * viewportPx / estimatedContentPx).coerceIn(minThumbPx, viewportPx.toFloat())
    val scrollRangePx = (estimatedContentPx - viewportPx).coerceAtLeast(0f)
    val thumbRangePx = (viewportPx - thumbHeightPx).coerceAtLeast(0f)
    val currentScrollPx = (listState.firstVisibleItemIndex * averageItemPx + listState.firstVisibleItemScrollOffset)
        .coerceIn(0f, scrollRangePx)
    val thumbTopPx = if (scrollRangePx > 0f) currentScrollPx / scrollRangePx * thumbRangePx else 0f

    var isDragging by remember { mutableStateOf(false) }
    var dragThumbTopPx by remember { mutableFloatStateOf(0f) }
    val latestScrollRange by rememberUpdatedState(scrollRangePx)
    val latestThumbRange by rememberUpdatedState(thumbRangePx)
    val latestAvgItemPx by rememberUpdatedState(averageItemPx)
    val latestTotalItems by rememberUpdatedState(totalItems)
    val latestThumbTop by rememberUpdatedState(thumbTopPx)

    if (totalItems <= 0 || scrollRangePx <= 1f) return

    val activeThumbTop = if (isDragging) dragThumbTopPx.coerceIn(0f, thumbRangePx) else thumbTopPx
    val thumbWidth = if (isDragging) 7.dp else 5.dp

    Box(
        modifier = modifier
            .width(36.dp)
            .pointerInput(listState) {
                detectVerticalDragGestures(
                    onDragStart = { startOffset ->
                        isDragging = true
                        val maxThumb = latestThumbRange.coerceAtLeast(0f)
                        dragThumbTopPx = (startOffset.y - thumbHeightPx / 2f).coerceIn(0f, maxThumb)
                        if (maxThumb > 0f && latestScrollRange > 0f && latestAvgItemPx > 0f) {
                            val targetScroll = (dragThumbTopPx / maxThumb * latestScrollRange).toInt()
                            val targetIndex = (targetScroll / latestAvgItemPx).toInt().coerceIn(0, (latestTotalItems - 1).coerceAtLeast(0))
                            val targetOffset = (targetScroll - targetIndex * latestAvgItemPx).toInt().coerceAtLeast(0)
                            scope.launch { listState.scrollToItem(targetIndex, targetOffset) }
                        }
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onVerticalDrag = { change, dragAmount ->
                        change.consume()
                        val maxThumb = latestThumbRange.coerceAtLeast(0f)
                        if (maxThumb > 0f && latestScrollRange > 0f && latestAvgItemPx > 0f) {
                            dragThumbTopPx = (dragThumbTopPx + dragAmount).coerceIn(0f, maxThumb)
                            val targetScroll = (dragThumbTopPx / maxThumb * latestScrollRange).toInt()
                            val targetIndex = (targetScroll / latestAvgItemPx).toInt().coerceIn(0, (latestTotalItems - 1).coerceAtLeast(0))
                            val targetOffset = (targetScroll - targetIndex * latestAvgItemPx).toInt().coerceAtLeast(0)
                            scope.launch { listState.scrollToItem(targetIndex, targetOffset) }
                        }
                    }
                )
            }
    ) {
        Box(
            Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 3.dp)
                .width(if (isDragging) 4.dp else 3.dp)
                .fillMaxHeight()
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDragging) 0.16f else 0.10f), RoundedCornerShape(4.dp))
        )
        Box(
            Modifier
                .align(Alignment.TopEnd)
                .padding(end = 2.dp)
                .offset { androidx.compose.ui.unit.IntOffset(0, activeThumbTop.toInt()) }
                .width(thumbWidth)
                .height(with(density) { thumbHeightPx.toDp() })
                .background(
                    MaterialTheme.colorScheme.primary.copy(alpha = if (isDragging) 0.95f else 0.72f),
                    RoundedCornerShape(4.dp)
                )
        )
    }
}

private fun readClipboardText(context: Context): String? {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return null
    val clip = clipboard.primaryClip ?: return null
    if (clip.itemCount == 0) return null
    return runCatching { clip.getItemAt(0).coerceToText(context)?.toString() }.getOrNull()
}

private fun normalizeClipboardLineEndings(text: String): String =
    text.replace("\r\n", "\n").replace('\r', '\n')

private fun isEditableTextBlock(type: NoteBlockType): Boolean =
    type == NoteBlockType.HEADING ||
        type == NoteBlockType.PARAGRAPH ||
        type == NoteBlockType.BULLET_LIST ||
        type == NoteBlockType.NUMBERED_LIST ||
        type == NoteBlockType.BLOCKQUOTE ||
        type == NoteBlockType.CODE_BLOCK

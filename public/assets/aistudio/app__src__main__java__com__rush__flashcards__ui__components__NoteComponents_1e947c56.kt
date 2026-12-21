package com.rush.flashcards.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.RectF
import android.graphics.pdf.PdfRenderer
import android.content.ClipboardManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.TextRecognizer
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.FormatAlignLeft
import androidx.compose.material.icons.automirrored.rounded.FormatAlignRight
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.rush.flashcards.data.local.entity.NoteBlock
import com.rush.flashcards.data.local.entity.NoteBlockType
import com.rush.flashcards.data.local.entity.NoteTextAlign
import com.rush.flashcards.data.importer.InAppDocumentPreviewContent
import com.rush.flashcards.data.importer.NoteDocumentParser
import com.rush.flashcards.domain.NoteOutlineItem
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.data.local.entity.NoteRichDocument
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.io.File
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * Renders inline lightweight markup (`**bold**`, `*italic*`, `__underline__`) inside Note blocks
 * while honoring the active light/dark theme text color and paragraph alignment.
 */
@Composable
fun FormattedNoteText(
    text: String,
    style: TextStyle,
    color: Color,
    textAlign: NoteTextAlign = NoteTextAlign.LEFT,
    searchQuery: String = "",
    searchMatchStarts: List<Int> = emptyList(),
    selectedSearchMatch: Int? = null,
    modifier: Modifier = Modifier
) {
    val baseAnnotated = remember(text) {
        MarkdownInlineVisualTransformation.filter(AnnotatedString(text)).text
    }
    val trimmedQuery = remember(searchQuery) { searchQuery.trim() }
    val resolvedSearchStarts = remember(baseAnnotated, trimmedQuery, searchMatchStarts) {
        if (searchMatchStarts.isNotEmpty() || trimmedQuery.isEmpty()) searchMatchStarts else buildList {
            var startAt = 0
            while (startAt <= baseAnnotated.length - trimmedQuery.length) {
                val start = baseAnnotated.text.indexOf(trimmedQuery, startAt, ignoreCase = true)
                if (start < 0) break
                add(start)
                startAt = start + trimmedQuery.length
            }
        }
    }
    val annotated = remember(baseAnnotated, trimmedQuery, resolvedSearchStarts, selectedSearchMatch) {
        if (trimmedQuery.isEmpty() || resolvedSearchStarts.isEmpty()) baseAnnotated else buildAnnotatedString {
            append(baseAnnotated)
            resolvedSearchStarts.forEachIndexed { index, start ->
                val end = start + trimmedQuery.length
                if (start >= 0 && end <= length) {
                    addStyle(
                        SpanStyle(background = if (index == selectedSearchMatch) Color(0xFFFFA726) else Color(0xFFFFF176)),
                        start,
                        end
                    )
                }
            }
        }
    }
    val resolvedAlign = when (textAlign) {
        NoteTextAlign.LEFT -> TextAlign.Start
        NoteTextAlign.CENTER -> TextAlign.Center
        NoteTextAlign.RIGHT -> TextAlign.End
    }
    Text(
        text = annotated,
        style = style,
        color = color,
        textAlign = resolvedAlign,
        modifier = modifier
    )
}

/** Hides recognized emphasis markers in editable note fields while keeping cursor offsets mapped. */
object MarkdownInlineVisualTransformation : VisualTransformation {
    private data class EmphasisSpan(
        val start: Int,
        val contentStart: Int,
        val contentEnd: Int,
        val end: Int,
        val bold: Boolean,
        val italic: Boolean,
        val underline: Boolean = false
    )

    override fun filter(text: AnnotatedString): TransformedText {
        val source = text.text
        val spans = findEmphasisSpans(source)
        if (spans.isEmpty()) return TransformedText(text, OffsetMapping.Identity)

        val hidden = BooleanArray(source.length)
        spans.forEach { span ->
            for (index in span.start until span.contentStart) hidden[index] = true
            for (index in span.contentEnd until span.end) hidden[index] = true
        }

        val originalToTransformed = IntArray(source.length + 1)
        val transformedToOriginal = mutableListOf(0)
        val builder = AnnotatedString.Builder()
        var transformedIndex = 0
        for (index in source.indices) {
            originalToTransformed[index] = transformedIndex
            if (hidden[index]) {
                transformedToOriginal[transformedIndex] = index + 1
            } else {
                if (transformedIndex == 0) transformedToOriginal[0] = index
                builder.append(source[index])
                transformedIndex++
                transformedToOriginal.add(index + 1)
            }
        }
        originalToTransformed[source.length] = transformedIndex

        spans.forEach { span ->
            val start = originalToTransformed[span.contentStart]
            val end = originalToTransformed[span.contentEnd]
            if (start < end) {
                builder.addStyle(
                    SpanStyle(
                        fontWeight = if (span.bold) FontWeight.Bold else null,
                        fontStyle = if (span.italic) FontStyle.Italic else null,
                        textDecoration = if (span.underline) TextDecoration.Underline else null
                    ),
                    start,
                    end
                )
            }
        }

        val transformed = builder.toAnnotatedString()
        val offsetMapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int =
                originalToTransformed[offset.coerceIn(0, source.length)]

            override fun transformedToOriginal(offset: Int): Int =
                transformedToOriginal[offset.coerceIn(0, transformedToOriginal.lastIndex)]
        }
        return TransformedText(transformed, offsetMapping)
    }

    private fun findEmphasisSpans(text: String): List<EmphasisSpan> {
        val spans = mutableListOf<EmphasisSpan>()
        var index = 0
        while (index < text.length) {
            if (text[index] == '_' && text.startsWith("__", index) && !isEscaped(text, index)) {
                val contentStart = index + 2
                val close = findClosingMarker(text, contentStart, "__")
                if (close != null) {
                    val content = text.substring(contentStart, close)
                    val before = text.getOrNull(index - 1)
                    val after = text.getOrNull(close + 2)
                    val safeBoundaries = !before.isWordCharacter() && !after.isWordCharacter()
                    if (content.isNotBlank() && !content.first().isWhitespace() && !content.last().isWhitespace() &&
                        safeBoundaries
                    ) {
                        spans += EmphasisSpan(
                            start = index,
                            contentStart = contentStart,
                            contentEnd = close,
                            end = close + 2,
                            bold = false,
                            italic = false,
                            underline = true
                        )
                        index = close + 2
                        continue
                    }
                }
                index += 2
                continue
            }
            if (text[index] != '*' || isEscaped(text, index)) {
                index++
                continue
            }

            val marker = when {
                text.startsWith("***", index) -> "***"
                text.startsWith("**", index) -> "**"
                else -> "*"
            }
            val contentStart = index + marker.length
            val close = findClosingMarker(text, contentStart, marker)
            if (close == null) {
                index += marker.length
                continue
            }

            val content = text.substring(contentStart, close)
            val before = text.getOrNull(index - 1)
            val after = text.getOrNull(close + marker.length)
            val safeItalicBoundaries = marker != "*" ||
                (!before.isWordCharacter() && !after.isWordCharacter())
            if (content.isBlank() || content.first().isWhitespace() || content.last().isWhitespace() ||
                !safeItalicBoundaries
            ) {
                index = close + marker.length
                continue
            }

            spans += EmphasisSpan(
                start = index,
                contentStart = contentStart,
                contentEnd = close,
                end = close + marker.length,
                bold = marker.length >= 2,
                italic = marker.length == 1 || marker.length == 3
            )
            index = close + marker.length
        }
        return spans
    }

    private fun findClosingMarker(text: String, from: Int, marker: String): Int? {
        var cursor = from
        while (cursor < text.length) {
            val found = text.indexOf(marker, cursor)
            if (found < 0) return null
            if (!isEscaped(text, found) &&
                (marker != "*" || !text.startsWith("**", found)) &&
                text.substring(from, found).isNotBlank() &&
                !text[found - 1].isWhitespace()
            ) {
                return found
            }
            cursor = found + marker.length
        }
        return null
    }

    private fun isEscaped(text: String, index: Int): Boolean {
        var slashCount = 0
        var cursor = index - 1
        while (cursor >= 0 && text[cursor] == '\\') {
            slashCount++
            cursor--
        }
        return slashCount % 2 == 1
    }

    private fun Char?.isWordCharacter(): Boolean = this?.let { it.isLetterOrDigit() || it == '_' } == true
}

/**
 * Clean Google Docs-style formatting toolbar docked above the continuous note editor canvas.
 * Controls paragraph/heading styles (Normal, H1, H2, H3), inline emphasis, lists, alignment,
 * paste/table/image/document insertion, and optional block reordering/removal.
 */
@Composable
fun RichNoteFormattingToolbar(
    activeBlock: NoteBlock?,
    onSetHeading: (Int) -> Unit,
    onSetParagraph: () -> Unit,
    onSetListType: (NoteBlockType) -> Unit,
    onSetAlignment: (NoteTextAlign) -> Unit,
    onWrapInlineStyle: (marker: String) -> Unit,
    onAddTable: () -> Unit,
    onPickImage: () -> Unit,
    onImportDocument: (() -> Unit)? = null,
    onPasteFromClipboard: () -> Unit,
    canMoveActiveUp: Boolean = false,
    canMoveActiveDown: Boolean = false,
    canRemoveActive: Boolean = false,
    onMoveActiveUp: (() -> Unit)? = null,
    onMoveActiveDown: (() -> Unit)? = null,
    onRemoveActive: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.48f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f)),
        modifier = modifier.fillMaxWidth()
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(2.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp)
        ) {
            val isParagraph = activeBlock?.type == NoteBlockType.PARAGRAPH
            val isHeading1 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 1
            val isHeading2 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 2
            val isHeading3 = activeBlock?.type == NoteBlockType.HEADING && activeBlock.headingLevel == 3
            val isBullet = activeBlock?.type == NoteBlockType.BULLET_LIST
            val isNumbered = activeBlock?.type == NoteBlockType.NUMBERED_LIST

            ToolbarChipButton("Normal", selected = isParagraph, onClick = onSetParagraph)
            ToolbarChipButton("H1", selected = isHeading1, onClick = { onSetHeading(1) })
            ToolbarChipButton("H2", selected = isHeading2, onClick = { onSetHeading(2) })
            ToolbarChipButton("H3", selected = isHeading3, onClick = { onSetHeading(3) })

            VerticalDivider(modifier = Modifier.heightIn(min = 24.dp).height(24.dp).padding(horizontal = 4.dp))

            IconButton(onClick = { onWrapInlineStyle("**") }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.FormatBold, contentDescription = "Bold", modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = { onWrapInlineStyle("*") }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.FormatItalic, contentDescription = "Italic", modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = { onWrapInlineStyle("__") }, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.FormatUnderlined, contentDescription = "Underline", modifier = Modifier.size(20.dp))
            }

            VerticalDivider(modifier = Modifier.heightIn(min = 24.dp).height(24.dp).padding(horizontal = 4.dp))

            ToolbarIconToggle(
                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                contentDescription = "Bulleted list",
                selected = isBullet,
                onClick = { onSetListType(NoteBlockType.BULLET_LIST) }
            )
            ToolbarIconToggle(
                icon = Icons.Rounded.FormatListNumbered,
                contentDescription = "Numbered list",
                selected = isNumbered,
                onClick = { onSetListType(NoteBlockType.NUMBERED_LIST) }
            )

            VerticalDivider(modifier = Modifier.heightIn(min = 24.dp).height(24.dp).padding(horizontal = 4.dp))

            ToolbarIconToggle(
                icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                contentDescription = "Align left",
                selected = activeBlock?.align == NoteTextAlign.LEFT,
                onClick = { onSetAlignment(NoteTextAlign.LEFT) }
            )
            ToolbarIconToggle(
                icon = Icons.Rounded.FormatAlignCenter,
                contentDescription = "Align center",
                selected = activeBlock?.align == NoteTextAlign.CENTER,
                onClick = { onSetAlignment(NoteTextAlign.CENTER) }
            )
            ToolbarIconToggle(
                icon = Icons.AutoMirrored.Rounded.FormatAlignRight,
                contentDescription = "Align right",
                selected = activeBlock?.align == NoteTextAlign.RIGHT,
                onClick = { onSetAlignment(NoteTextAlign.RIGHT) }
            )

            VerticalDivider(modifier = Modifier.heightIn(min = 24.dp).height(24.dp).padding(horizontal = 4.dp))

            IconButton(onClick = onPasteFromClipboard, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.ContentPaste, contentDescription = "Paste", modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onAddTable, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.TableChart, contentDescription = "Insert table", modifier = Modifier.size(20.dp))
            }
            IconButton(onClick = onPickImage, modifier = Modifier.size(44.dp)) {
                Icon(Icons.Rounded.Image, contentDescription = "Insert image", modifier = Modifier.size(20.dp))
            }
            if (onImportDocument != null) {
                IconButton(onClick = onImportDocument, modifier = Modifier.size(44.dp)) {
                    Icon(Icons.Rounded.AttachFile, contentDescription = "Attach PDF or Word", modifier = Modifier.size(20.dp))
                }
            }

            if (onMoveActiveUp != null || onMoveActiveDown != null || onRemoveActive != null) {
                VerticalDivider(modifier = Modifier.heightIn(min = 24.dp).height(24.dp).padding(horizontal = 4.dp))
                if (onMoveActiveUp != null) {
                    IconButton(
                        onClick = onMoveActiveUp,
                        enabled = canMoveActiveUp,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move section up", modifier = Modifier.size(20.dp))
                    }
                }
                if (onMoveActiveDown != null) {
                    IconButton(
                        onClick = onMoveActiveDown,
                        enabled = canMoveActiveDown,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move section down", modifier = Modifier.size(20.dp))
                    }
                }
                if (onRemoveActive != null) {
                    IconButton(
                        onClick = onRemoveActive,
                        enabled = canRemoveActive,
                        modifier = Modifier.size(44.dp)
                    ) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove selected block",
                            tint = if (canRemoveActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun ToolbarChipButton(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier
            .heightIn(min = 44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                color = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp)
            )
        }
    }
}

@Composable
private fun ToolbarIconToggle(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    contentDescription: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        shape = RoundedCornerShape(8.dp),
        color = if (selected) MaterialTheme.colorScheme.primaryContainer else Color.Transparent,
        modifier = Modifier
            .size(44.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Icon(
                imageVector = icon,
                contentDescription = contentDescription,
                tint = if (selected) MaterialTheme.colorScheme.onPrimaryContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(20.dp)
            )
        }
    }
}

private const val DEFAULT_TABLE_COL_WIDTH_DP = 132f
private const val MIN_TABLE_COL_WIDTH_DP = 68f
private const val MAX_TABLE_COL_WIDTH_DP = 360f

/**
 * Docs-like inline table component embedded directly within the document flow (no outer card box).
 * Supports borderless inline cell editing, draggable column borders for live width adjustment,
 * structured table copy/paste preserving formatting, and a contextual action bar shown only when active.
 */
@Composable
fun NoteTableBlockCard(
    block: NoteBlock,
    onRowsChange: (List<List<String>>) -> Unit,
    searchQuery: String = "",
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
    isActive: Boolean = false,
    onSelectBlock: () -> Unit = {},
    onColumnWidthsChange: (List<Float>) -> Unit = {},
    onCopyTable: ((rows: List<List<String>>, columnWidthsDp: List<Float>) -> Unit)? = null,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val rows = if (block.tableRows.isEmpty()) {
        listOf(listOf("Column 1", "Column 2"), listOf("", ""))
    } else {
        block.tableRows
    }
    val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: 1

    val resolvedWidths = remember(block.tableColumnWidthsDp, colCount) {
        List(colCount) { idx ->
            block.tableColumnWidthsDp.getOrNull(idx)
                ?.coerceIn(MIN_TABLE_COL_WIDTH_DP, MAX_TABLE_COL_WIDTH_DP)
                ?: DEFAULT_TABLE_COL_WIDTH_DP
        }
    }

    var liveWidths by remember(block.id, colCount) { mutableStateOf(resolvedWidths) }
    LaunchedEffect(resolvedWidths) {
        liveWidths = resolvedWidths
    }
    val currentWidths by rememberUpdatedState(liveWidths)
    val latestOnColumnWidthsChange by rememberUpdatedState(onColumnWidthsChange)
    var draggingColIndex by remember(block.id) { mutableIntStateOf(-1) }
    var showCopiedBadge by remember(block.id) { mutableStateOf(false) }
    var showPreviewCopyBar by remember(block.id) { mutableStateOf(false) }

    LaunchedEffect(showCopiedBadge) {
        if (showCopiedBadge) {
            kotlinx.coroutines.delay(1400)
            showCopiedBadge = false
        }
    }

    val density = LocalDensity.current
    val gridBorderColor = if (isActive && !isPreviewMode) {
        MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
    } else {
        MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)
    }

    Column(
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
            .clickable(enabled = !isActive || isPreviewMode) {
                if (isPreviewMode) {
                    showPreviewCopyBar = !showPreviewCopyBar
                } else {
                    onSelectBlock()
                }
            }
    ) {
        // Minimal contextual action bar shown only when active in Edit mode, or toggled in Preview to copy
        if (!isPreviewMode && isActive) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.65f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.6f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    TextButton(
                        onClick = { onRowsChange(rows + listOf(List(colCount) { "" })) },
                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                    ) { Text("+Row", style = MaterialTheme.typography.labelSmall) }
                    if (rows.size > 1) {
                        TextButton(
                            onClick = { onRowsChange(rows.dropLast(1)) },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                        ) { Text("-Row", style = MaterialTheme.typography.labelSmall) }
                    }
                    TextButton(
                        onClick = {
                            onRowsChange(rows.map { r -> r + "" })
                            onColumnWidthsChange(liveWidths + DEFAULT_TABLE_COL_WIDTH_DP)
                        },
                        contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                    ) { Text("+Col", style = MaterialTheme.typography.labelSmall) }
                    if (colCount > 1) {
                        TextButton(
                            onClick = {
                                onRowsChange(rows.map { r -> if (r.size > 1) r.dropLast(1) else r })
                                onColumnWidthsChange(liveWidths.dropLast(1))
                            },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                        ) { Text("-Col", style = MaterialTheme.typography.labelSmall) }
                    }
                    if (onCopyTable != null) {
                        VerticalDivider(modifier = Modifier.height(16.dp).padding(horizontal = 3.dp))
                        TextButton(
                            onClick = {
                                onCopyTable(rows, liveWidths)
                                showCopiedBadge = true
                            },
                            contentPadding = PaddingValues(horizontal = 7.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = if (showCopiedBadge) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                                contentDescription = "Copy table",
                                modifier = Modifier.size(14.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(if (showCopiedBadge) "Copied" else "Copy", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                    VerticalDivider(modifier = Modifier.height(16.dp).padding(horizontal = 3.dp))
                    if (onMoveUp != null) {
                        IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up", modifier = Modifier.size(15.dp))
                        }
                    }
                    if (onMoveDown != null) {
                        IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(26.dp)) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down", modifier = Modifier.size(15.dp))
                        }
                    }
                    IconButton(onClick = onRemoveBlock, modifier = Modifier.size(26.dp)) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove table",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }
            }
        } else if (isPreviewMode && showPreviewCopyBar && onCopyTable != null) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.End,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            onCopyTable(rows, liveWidths)
                            showCopiedBadge = true
                        }
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Icon(
                            imageVector = if (showCopiedBadge) Icons.Rounded.Check else Icons.Rounded.ContentCopy,
                            contentDescription = "Copy table",
                            modifier = Modifier.size(14.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            text = if (showCopiedBadge) "Table copied" else "Copy table",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            }
        }

        // Seamless Docs-like inline table grid with draggable column borders
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            Column(
                modifier = Modifier
                    .border(1.dp, gridBorderColor, RoundedCornerShape(4.dp))
                    .clip(RoundedCornerShape(4.dp))
            ) {
                rows.forEachIndexed { rIdx, row ->
                    val normalizedRow = if (row.size < colCount) row + List(colCount - row.size) { "" } else row
                    if (rIdx > 0) {
                        HorizontalDivider(
                            thickness = 0.75.dp,
                            color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f)
                        )
                    }
                    Row(
                        modifier = Modifier
                            .height(IntrinsicSize.Min)
                            .background(
                                if (rIdx == 0) MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.42f)
                                else Color.Transparent
                            )
                    ) {
                        normalizedRow.forEachIndexed { cIdx, cellValue ->
                            val colWidthDp = (liveWidths.getOrNull(cIdx) ?: DEFAULT_TABLE_COL_WIDTH_DP).dp
                            val isHeaderRow = rIdx == 0
                            val cellTextStyle = MaterialTheme.typography.bodySmall.copy(
                                fontWeight = if (isHeaderRow) FontWeight.SemiBold else FontWeight.Normal,
                                color = MaterialTheme.colorScheme.onSurface
                            )

                            Box(
                                contentAlignment = Alignment.TopStart,
                                modifier = Modifier
                                    .width(colWidthDp)
                                    .fillMaxHeight()
                                    .padding(horizontal = 9.dp, vertical = 7.dp)
                            ) {
                                if (isPreviewMode) {
                                    FormattedNoteText(
                                        text = cellValue.ifBlank { " " },
                                        style = cellTextStyle,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        searchQuery = searchQuery
                                    )
                                } else {
                                    BasicTextField(
                                        value = cellValue,
                                        onValueChange = { updatedText ->
                                            val updated = rows.mapIndexed { ri, r ->
                                                val padded = if (r.size < colCount) r + List(colCount - r.size) { "" } else r
                                                if (ri == rIdx) {
                                                    padded.mapIndexed { ci, oldVal -> if (ci == cIdx) updatedText else oldVal }
                                                } else {
                                                    padded
                                                }
                                            }
                                            onRowsChange(updated)
                                        },
                                        textStyle = cellTextStyle,
                                        visualTransformation = MarkdownInlineVisualTransformation,
                                        cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .defaultMinSize(minHeight = 20.dp)
                                            .onFocusChanged { focus ->
                                                if (focus.isFocused) onSelectBlock()
                                            },
                                        decorationBox = { innerTextField ->
                                            Box(modifier = Modifier.fillMaxWidth()) {
                                                if (cellValue.isEmpty() && isHeaderRow) {
                                                    Text(
                                                        text = "Col ${cIdx + 1}",
                                                        style = cellTextStyle,
                                                        color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                                                    )
                                                }
                                                innerTextField()
                                            }
                                        }
                                    )
                                }
                            }

                            // Column divider — draggable in Edit mode to resize column widths naturally
                            val isLastColumn = cIdx == colCount - 1
                            val isDraggingThisCol = draggingColIndex == cIdx
                            if (!isPreviewMode) {
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .width(if (isLastColumn) 10.dp else 12.dp)
                                        .fillMaxHeight()
                                        .pointerInput(block.id, cIdx, colCount) {
                                            detectHorizontalDragGestures(
                                                onDragStart = {
                                                    onSelectBlock()
                                                    draggingColIndex = cIdx
                                                },
                                                onDragEnd = {
                                                    draggingColIndex = -1
                                                    latestOnColumnWidthsChange(currentWidths)
                                                },
                                                onDragCancel = {
                                                    draggingColIndex = -1
                                                    latestOnColumnWidthsChange(currentWidths)
                                                },
                                                onHorizontalDrag = { change, dragAmount ->
                                                    change.consume()
                                                    val deltaDp = with(density) { dragAmount.toDp().value }
                                                    val updated = currentWidths.toMutableList()
                                                    if (cIdx in updated.indices) {
                                                        updated[cIdx] = (updated[cIdx] + deltaDp)
                                                            .coerceIn(MIN_TABLE_COL_WIDTH_DP, MAX_TABLE_COL_WIDTH_DP)
                                                        liveWidths = updated
                                                    }
                                                }
                                            )
                                        }
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .width(if (isDraggingThisCol) 2.5.dp else 0.75.dp)
                                            .fillMaxHeight()
                                            .background(
                                                when {
                                                    isDraggingThisCol -> MaterialTheme.colorScheme.primary
                                                    isLastColumn -> Color.Transparent
                                                    else -> MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.85f)
                                                }
                                            )
                                    )
                                }
                            } else if (!isLastColumn) {
                                Box(
                                    modifier = Modifier
                                        .width(0.75.dp)
                                        .fillMaxHeight()
                                        .background(MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.75f))
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

private const val MIN_IMAGE_WIDTH_FRACTION = 0.28f
private const val MAX_IMAGE_WIDTH_FRACTION = 1.0f

/**
 * Docs-like inline image displayed directly inside the document flow without boxed card wrappers.
 * In Edit mode, tapping selects the image to reveal corner and side-edge drag handles for resizing
 * (preserving aspect ratio) plus alignment (Left / Center / Right) and fullscreen zoom controls.
 */
@Composable
fun NoteImageBlockCard(
    block: NoteBlock,
    imageFile: File?,
    onCaptionChange: (String) -> Unit,
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
    isSelected: Boolean = false,
    onSelectBlock: () -> Unit = {},
    onWidthFractionChange: (Float) -> Unit = {},
    onAlignmentChange: (NoteTextAlign) -> Unit = {},
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var showZoomDialog by remember { mutableStateOf(false) }
    val loadedBitmap by produceState<ImageBitmap?>(initialValue = null, key1 = imageFile?.absolutePath) {
        value = withContext(Dispatchers.IO) {
            if (imageFile == null || !imageFile.exists()) return@withContext null
            runCatching { decodeSampledBitmap(imageFile, maxDim = 1600)?.asImageBitmap() }.getOrNull()
        }
    }

    val aspectRatio = remember(block.imageWidth, block.imageHeight, loadedBitmap) {
        when {
            block.imageWidth > 0 && block.imageHeight > 0 ->
                (block.imageWidth.toFloat() / block.imageHeight.toFloat()).coerceIn(0.4f, 3.0f)
            loadedBitmap != null && loadedBitmap!!.height > 0 ->
                (loadedBitmap!!.width.toFloat() / loadedBitmap!!.height.toFloat()).coerceIn(0.4f, 3.0f)
            else -> 1.5f
        }
    }

    val persistedFraction = block.displayWidthFraction.coerceIn(MIN_IMAGE_WIDTH_FRACTION, MAX_IMAGE_WIDTH_FRACTION)
    var liveFraction by remember(block.id) { mutableFloatStateOf(persistedFraction) }
    LaunchedEffect(persistedFraction) {
        liveFraction = persistedFraction
    }
    val currentFraction by rememberUpdatedState(liveFraction)
    val currentAlign by rememberUpdatedState(block.align)
    val latestOnWidthFractionChange by rememberUpdatedState(onWidthFractionChange)

    val horizontalAlignment = when (block.align) {
        NoteTextAlign.LEFT -> Alignment.Start
        NoteTextAlign.CENTER -> Alignment.CenterHorizontally
        NoteTextAlign.RIGHT -> Alignment.End
    }
    val captionTextAlign = when (block.align) {
        NoteTextAlign.LEFT -> TextAlign.Start
        NoteTextAlign.CENTER -> TextAlign.Center
        NoteTextAlign.RIGHT -> TextAlign.End
    }

    Column(
        horizontalAlignment = horizontalAlignment,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 8.dp)
    ) {
        // Floating minimal image toolbar shown only when selected in Edit mode
        if (!isPreviewMode && isSelected) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.72f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f))
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                ) {
                    ToolbarIconToggle(
                        icon = Icons.AutoMirrored.Rounded.FormatAlignLeft,
                        contentDescription = "Align image left",
                        selected = block.align == NoteTextAlign.LEFT,
                        onClick = { onAlignmentChange(NoteTextAlign.LEFT) }
                    )
                    ToolbarIconToggle(
                        icon = Icons.Rounded.FormatAlignCenter,
                        contentDescription = "Align image center",
                        selected = block.align == NoteTextAlign.CENTER,
                        onClick = { onAlignmentChange(NoteTextAlign.CENTER) }
                    )
                    ToolbarIconToggle(
                        icon = Icons.AutoMirrored.Rounded.FormatAlignRight,
                        contentDescription = "Align image right",
                        selected = block.align == NoteTextAlign.RIGHT,
                        onClick = { onAlignmentChange(NoteTextAlign.RIGHT) }
                    )
                    Text(
                        text = "${(liveFraction * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 6.dp)
                    )
                    if (loadedBitmap != null) {
                        IconButton(onClick = { showZoomDialog = true }, modifier = Modifier.size(30.dp)) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Expand image", modifier = Modifier.size(17.dp))
                        }
                    }
                    if (onMoveUp != null) {
                        IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                        }
                    }
                    if (onMoveDown != null) {
                        IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                        }
                    }
                    IconButton(onClick = onRemoveBlock, modifier = Modifier.size(30.dp)) {
                        Icon(
                            Icons.Rounded.DeleteOutline,
                            contentDescription = "Remove image",
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }

        BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
            val density = LocalDensity.current
            val availableWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val targetWidth = (maxWidth * liveFraction).coerceAtLeast(96.dp)
            val boxAlignment = when (block.align) {
                NoteTextAlign.LEFT -> Alignment.CenterStart
                NoteTextAlign.CENTER -> Alignment.Center
                NoteTextAlign.RIGHT -> Alignment.CenterEnd
            }

            fun applySignedDelta(signedDeltaPx: Float) {
                val multiplier = if (currentAlign == NoteTextAlign.CENTER) 1.5f else 1.0f
                val fractionDelta = (signedDeltaPx * multiplier) / availableWidthPx
                liveFraction = (currentFraction + fractionDelta)
                    .coerceIn(MIN_IMAGE_WIDTH_FRACTION, MAX_IMAGE_WIDTH_FRACTION)
            }

            Box(
                contentAlignment = boxAlignment,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(
                    modifier = Modifier
                        .width(targetWidth)
                        .then(
                            if (!isPreviewMode && isSelected) {
                                Modifier.border(
                                    width = 1.5.dp,
                                    color = MaterialTheme.colorScheme.primary,
                                    shape = RoundedCornerShape(6.dp)
                                )
                            } else {
                                Modifier
                            }
                        )
                ) {
                    if (loadedBitmap != null) {
                        Image(
                            bitmap = loadedBitmap!!,
                            contentDescription = block.text.ifBlank { block.attachmentDisplayName ?: "Note image" },
                            contentScale = ContentScale.Fit,
                            filterQuality = FilterQuality.High,
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(aspectRatio)
                                .clip(RoundedCornerShape(6.dp))
                                .clickable {
                                    if (isPreviewMode) {
                                        showZoomDialog = true
                                    } else {
                                        onSelectBlock()
                                    }
                                }
                        )
                    } else {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(112.dp)
                                .clickable { if (!isPreviewMode) onSelectBlock() }
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Text(
                                    "Image unavailable offline",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }

                    // Interactive corner & side-edge resize handles when selected in Edit mode
                    if (!isPreviewMode && isSelected) {
                        ImageResizeHandle(
                            alignment = Alignment.TopStart,
                            horizontalSign = -1f,
                            verticalSign = -1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageResizeHandle(
                            alignment = Alignment.TopEnd,
                            horizontalSign = 1f,
                            verticalSign = -1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageResizeHandle(
                            alignment = Alignment.BottomStart,
                            horizontalSign = -1f,
                            verticalSign = 1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageResizeHandle(
                            alignment = Alignment.BottomEnd,
                            horizontalSign = 1f,
                            verticalSign = 1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageEdgeResizeHandle(
                            alignment = Alignment.CenterStart,
                            horizontalSign = -1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                        ImageEdgeResizeHandle(
                            alignment = Alignment.CenterEnd,
                            horizontalSign = 1f,
                            onSignedDrag = { delta -> applySignedDelta(delta) },
                            onDragFinished = { latestOnWidthFractionChange(currentFraction) }
                        )
                    }
                }
            }
        }

        // Clean borderless caption inline under the image
        if (isPreviewMode) {
            if (block.text.isNotBlank()) {
                Text(
                    text = block.text,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = captionTextAlign,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp)
                )
            }
        } else if (isSelected || block.text.isNotBlank()) {
            BasicTextField(
                value = block.text,
                onValueChange = onCaptionChange,
                singleLine = true,
                textStyle = MaterialTheme.typography.bodySmall.copy(
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = captionTextAlign
                ),
                cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 2.dp)
                    .onFocusChanged { if (it.isFocused) onSelectBlock() },
                decorationBox = { innerTextField ->
                    Box(
                        contentAlignment = when (block.align) {
                            NoteTextAlign.LEFT -> Alignment.CenterStart
                            NoteTextAlign.CENTER -> Alignment.Center
                            NoteTextAlign.RIGHT -> Alignment.CenterEnd
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (block.text.isEmpty()) {
                            Text(
                                text = "Add a caption...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f)
                            )
                        }
                        innerTextField()
                    }
                }
            )
        }
    }

    if (showZoomDialog && loadedBitmap != null) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }
        Dialog(
            onDismissRequest = { showZoomDialog = false },
            properties = DialogProperties(usePlatformDefaultWidth = false)
        ) {
            Surface(
                color = Color.Black.copy(alpha = 0.94f),
                modifier = Modifier.fillMaxSize()
            ) {
                Box(modifier = Modifier.fillMaxSize()) {
                    Image(
                        bitmap = loadedBitmap!!,
                        contentDescription = block.attachmentDisplayName ?: "Zoomed note image",
                        contentScale = ContentScale.Fit,
                        filterQuality = FilterQuality.High,
                        modifier = Modifier
                            .fillMaxSize()
                            .pointerInput(Unit) {
                                detectTransformGestures { _, pan, zoom, _ ->
                                    val newScale = (scale * zoom).coerceIn(1f, 4f)
                                    scale = newScale
                                    if (newScale > 1f) {
                                        offsetX += pan.x
                                        offsetY += pan.y
                                    } else {
                                        offsetX = 0f
                                        offsetY = 0f
                                    }
                                }
                            }
                            .graphicsLayer {
                                scaleX = scale
                                scaleY = scale
                                translationX = offsetX
                                translationY = offsetY
                            }
                            .padding(16.dp)
                    )
                    IconButton(
                        onClick = { showZoomDialog = false },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .padding(16.dp)
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close", tint = Color.White)
                    }
                }
            }
        }
    }
}

@Composable
private fun BoxScope.ImageResizeHandle(
    alignment: Alignment,
    horizontalSign: Float,
    verticalSign: Float,
    onSignedDrag: (Float) -> Unit,
    onDragFinished: () -> Unit
) {
    val latestOnSignedDrag by rememberUpdatedState(onSignedDrag)
    val latestOnDragFinished by rememberUpdatedState(onDragFinished)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(alignment)
            .size(26.dp)
            .pointerInput(alignment, horizontalSign, verticalSign) {
                detectDragGestures(
                    onDragEnd = { latestOnDragFinished() },
                    onDragCancel = { latestOnDragFinished() }
                ) { change, dragAmount ->
                    change.consume()
                    val signedDelta = if (kotlin.math.abs(dragAmount.x) >= kotlin.math.abs(dragAmount.y)) {
                        dragAmount.x * horizontalSign
                    } else {
                        dragAmount.y * verticalSign
                    }
                    latestOnSignedDrag(signedDelta)
                }
            }
    ) {
        Box(
            modifier = Modifier
                .size(11.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary)
                .border(1.5.dp, MaterialTheme.colorScheme.onPrimary, CircleShape)
        )
    }
}

@Composable
private fun BoxScope.ImageEdgeResizeHandle(
    alignment: Alignment,
    horizontalSign: Float,
    onSignedDrag: (Float) -> Unit,
    onDragFinished: () -> Unit
) {
    val latestOnSignedDrag by rememberUpdatedState(onSignedDrag)
    val latestOnDragFinished by rememberUpdatedState(onDragFinished)
    Box(
        contentAlignment = Alignment.Center,
        modifier = Modifier
            .align(alignment)
            .width(20.dp)
            .height(38.dp)
            .pointerInput(alignment, horizontalSign) {
                detectHorizontalDragGestures(
                    onDragEnd = { latestOnDragFinished() },
                    onDragCancel = { latestOnDragFinished() }
                ) { change, dragAmount ->
                    change.consume()
                    latestOnSignedDrag(dragAmount * horizontalSign)
                }
            }
    ) {
        Box(
            modifier = Modifier
                .width(4.dp)
                .height(22.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(MaterialTheme.colorScheme.primary)
                .border(0.75.dp, MaterialTheme.colorScheme.onPrimary, RoundedCornerShape(2.dp))
        )
    }
}

/**
 * Lightweight inline document attachment strip embedded directly in the document flow
 * without heavy outer card wrappers; tapping the attachment opens the in-app document viewer.
 */
@Composable
fun NoteDocumentInlineContent(
    block: NoteBlock,
    documentFile: File?,
    fileName: String,
    mimeType: String,
    attachmentFileProvider: (String) -> File?,
    searchQuery: String,
    onAddImageFromUri: suspend (Uri) -> NoteBlock?,
    onExportOriginal: () -> Unit,
    onSaveRichContent: (String) -> Unit
) {
    val isPdf = mimeType.contains("pdf", true) || fileName.endsWith(".pdf", true)
    var showEditor by remember(block.id) { mutableStateOf(false) }
    var openFullscreenOnShow by remember(block.id) { mutableStateOf(false) }
    var blocks by remember(documentFile, fileName, block.text) { mutableStateOf<List<NoteBlock>?>(null) }
    var parseError by remember(documentFile, fileName) { mutableStateOf<String?>(null) }
    var pdfMatches by remember(documentFile, searchQuery) { mutableStateOf<List<PdfSearchHit>>(emptyList()) }
    var isSearchingPdf by remember(documentFile) { mutableStateOf(false) }
    var selectedPdfMatch by remember(documentFile) { mutableIntStateOf(0) }
    val trimmedQuery = remember(searchQuery) { searchQuery.trim() }
    LaunchedEffect(documentFile, fileName, mimeType, block.text) {
        if (!isPdf) {
            val result = withContext(Dispatchers.IO) {
                val embedded = block.text.trim().let { it.startsWith("{") && it.contains("\"blocks\"") }
                if (embedded) NoteRichCodec.decode(block.text).blocks to null
                else {
                    val parsed = NoteDocumentParser.parseDocumentForInAppViewing(documentFile, fileName, mimeType)
                    parsed.blocks to parsed.errorMessage
                }
            }
            blocks = result.first
            parseError = result.second
        }
    }

    LaunchedEffect(documentFile, trimmedQuery, isPdf) {
        if (isPdf && documentFile?.isFile == true && trimmedQuery.isNotEmpty()) {
            isSearchingPdf = true
            pdfMatches = withContext(Dispatchers.IO) {
                searchPdfFile(documentFile, trimmedQuery)
            }
            isSearchingPdf = false
        } else {
            isSearchingPdf = false
            pdfMatches = emptyList()
        }
        selectedPdfMatch = 0
    }

    val matches = remember(blocks, trimmedQuery) {
        findDocumentTextMatches(blocks.orEmpty(), trimmedQuery)
    }
    var selectedTextMatch by remember(documentFile) { mutableIntStateOf(0) }
    val documentScrollState = rememberLazyListState()
    LaunchedEffect(matches) {
        selectedTextMatch = 0
        matches.firstOrNull()?.let { documentScrollState.animateScrollToItem(it.first) }
    }
    LaunchedEffect(matches, selectedTextMatch) {
        matches.getOrNull(selectedTextMatch)?.let { documentScrollState.animateScrollToItem(it.first) }
    }

    Surface(
        shape = RoundedCornerShape(12.dp),
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.20f),
        border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth().padding(12.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                Icon(
                    if (isPdf) Icons.Rounded.PictureAsPdf else Icons.Rounded.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Text(fileName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (!isPdf) {
                    TextButton(onClick = { openFullscreenOnShow = false; showEditor = true }, contentPadding = PaddingValues(horizontal = 8.dp)) { Text("Edit") }
                }
                if (documentFile?.exists() == true) {
                    IconButton(onClick = onExportOriginal, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Rounded.FileDownload, contentDescription = "Download $fileName", modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(
                    onClick = {
                        openFullscreenOnShow = true
                        showEditor = true
                    },
                    modifier = Modifier.size(36.dp)
                ) {
                    Icon(Icons.Rounded.Fullscreen, contentDescription = "Open full screen", modifier = Modifier.size(20.dp))
                }
            }

            if (trimmedQuery.isNotEmpty()) {
                val total = if (isPdf) pdfMatches.size else matches.size
                val selected = if (isPdf) selectedPdfMatch else selectedTextMatch
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                    if (isPdf && isSearchingPdf) {
                        CircularProgressIndicator(
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(14.dp).padding(end = 6.dp)
                        )
                    } else {
                        Text(
                            text = "${if (total == 0) 0 else selected + 1} of $total",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (total == 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(end = 4.dp)
                        )
                    }
                    IconButton(
                        onClick = {
                            if (total > 1) {
                                if (isPdf) selectedPdfMatch = (selectedPdfMatch - 1 + total) % total
                                else selectedTextMatch = (selectedTextMatch - 1 + total) % total
                            }
                        },
                        enabled = total > 1,
                        modifier = Modifier.size(32.dp)
                    ) { Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous document match") }
                    IconButton(
                        onClick = {
                            if (total > 1) {
                                if (isPdf) selectedPdfMatch = (selectedPdfMatch + 1) % total
                                else selectedTextMatch = (selectedTextMatch + 1) % total
                            }
                        },
                        enabled = total > 1,
                        modifier = Modifier.size(32.dp)
                    ) { Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next document match") }
                }
            }

            if (isPdf) {
                if (documentFile?.isFile == true) {
                    LazyPdfDocumentViewer(
                        pdfFile = documentFile,
                        searchMatches = pdfMatches,
                        selectedSearchMatch = selectedPdfMatch,
                        modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)
                    )
                } else Text("This PDF attachment is missing.", color = MaterialTheme.colorScheme.error)
            } else {
                val contentBlocks = blocks
                when {
                    parseError != null -> Text(parseError!!, color = MaterialTheme.colorScheme.error)
                    contentBlocks == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                    contentBlocks.isEmpty() -> Text("No readable document content was found.", style = MaterialTheme.typography.bodyMedium)
                    else -> Box(modifier = Modifier.fillMaxWidth().heightIn(max = 560.dp)) {
                        LazyColumn(
                            state = documentScrollState,
                            contentPadding = PaddingValues(end = 22.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            itemsIndexed(contentBlocks, key = { index, item -> "${item.id}-$index" }) { index, item ->
                                val starts = matches.filter { it.first == index }.map { it.second }
                                val selectedLocal = matches.getOrNull(selectedTextMatch)?.takeIf { it.first == index }
                                    ?.let { starts.indexOf(it.second) }
                                val lineStyle = MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.4f)
                                when (item.type) {
                                    NoteBlockType.HEADING -> FormattedNoteText(
                                        item.text,
                                        when (item.headingLevel) {
                                            1 -> MaterialTheme.typography.headlineSmall
                                            2 -> MaterialTheme.typography.titleLarge
                                            else -> MaterialTheme.typography.titleMedium
                                        },
                                        MaterialTheme.colorScheme.onSurface,
                                        item.align,
                                        trimmedQuery,
                                        starts,
                                        selectedLocal
                                    )
                                    NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Text(if (item.type == NoteBlockType.BULLET_LIST) "•" else "${index + 1}.", style = lineStyle)
                                        FormattedNoteText(item.text, lineStyle, MaterialTheme.colorScheme.onSurface, item.align, trimmedQuery, starts, selectedLocal)
                                    }
                                    NoteBlockType.TABLE -> NoteTableBlockCard(
                                        block = item,
                                        onRowsChange = {},
                                        searchQuery = trimmedQuery,
                                        onRemoveBlock = {},
                                        isPreviewMode = true
                                    )
                                    NoteBlockType.IMAGE -> {
                                        val imageFile = item.attachmentFileName?.let(attachmentFileProvider)
                                        val image by produceState<Bitmap?>(null, imageFile) {
                                            value = withContext(Dispatchers.IO) {
                                                imageFile?.takeIf { it.isFile }?.let { decodeSampledBitmap(it, maxDim = 1024) }
                                            }
                                        }
                                        image?.let { bitmap ->
                                            Image(bitmap.asImageBitmap(), item.attachmentDisplayName ?: "Document image", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxWidth().heightIn(max = 420.dp))
                                        }
                                    }
                                    NoteBlockType.DIVIDER -> HorizontalDivider()
                                    else -> FormattedNoteText(item.text, lineStyle, MaterialTheme.colorScheme.onSurface, item.align, trimmedQuery, starts, selectedLocal)
                                }
                            }
                        }
                        DocumentVerticalScrollbar(
                            listState = documentScrollState,
                            totalItems = contentBlocks.size,
                            showPageLabel = false,
                            modifier = Modifier
                                .align(Alignment.CenterEnd)
                                .fillMaxHeight()
                                .padding(end = 2.dp, top = 4.dp, bottom = 4.dp)
                        )
                    }
                }
            }
        }
    }

    if (showEditor) {
        DocumentAttachmentViewer(
            file = documentFile,
            fileName = fileName,
            mimeType = mimeType,
            savedRichContent = block.text,
            attachmentFileProvider = attachmentFileProvider,
            onAddImageFromUri = onAddImageFromUri,
            onExportOriginal = onExportOriginal,
            onDismiss = { showEditor = false; openFullscreenOnShow = false },
            onSaveRichContent = onSaveRichContent,
            initialFullscreen = openFullscreenOnShow,
            initialSearchQuery = searchQuery
        )
    }
}

@Composable
fun NoteDocumentAttachmentCard(
    block: NoteBlock,
    documentFile: File?,
    attachmentFileProvider: (String) -> File?,
    onAddImageFromUri: suspend (Uri) -> NoteBlock?,
    onExportOriginal: () -> Unit,
    onSaveRichContent: (String) -> Unit,
    onRemoveBlock: () -> Unit,
    isPreviewMode: Boolean = false,
    canMoveUp: Boolean = false,
    canMoveDown: Boolean = false,
    onMoveUp: (() -> Unit)? = null,
    onMoveDown: (() -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    val fileName = block.attachmentDisplayName?.takeIf { it.isNotBlank() } ?: block.attachmentFileName.orEmpty()
    val isPdf = block.attachmentMimeType?.contains("pdf", ignoreCase = true) == true ||
        fileName.endsWith(".pdf", ignoreCase = true)
    var showFullViewer by remember(block.id) { mutableStateOf(false) }

    Column(
        verticalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = 6.dp)
    ) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f),
            border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)),
            modifier = Modifier.fillMaxWidth().clickable(enabled = documentFile?.exists() == true) { showFullViewer = true }
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp)
            ) {
                Icon(
                    imageVector = if (isPdf) Icons.Rounded.PictureAsPdf else Icons.Rounded.Description,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(22.dp)
                )
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                    Text(
                        text = fileName.ifBlank { "Attached Document" },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    val sizeText = formatAttachmentSize(block.attachmentSizeBytes)
                    val kindLabel = if (isPdf) "PDF" else fileName.substringAfterLast('.', "DOC").uppercase()
                    Text(
                        text = "$kindLabel • $sizeText",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                    if (!isPreviewMode) {
                        if (onMoveUp != null) {
                            IconButton(onClick = onMoveUp, enabled = canMoveUp, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Move up", modifier = Modifier.size(16.dp))
                            }
                        }
                        if (onMoveDown != null) {
                            IconButton(onClick = onMoveDown, enabled = canMoveDown, modifier = Modifier.size(26.dp)) {
                                Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Move down", modifier = Modifier.size(16.dp))
                            }
                        }
                        IconButton(onClick = onRemoveBlock, modifier = Modifier.size(28.dp)) {
                            Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = "Remove attachment",
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }
                }
            }
        }

        if (showFullViewer) {
            DocumentAttachmentViewer(
                file = documentFile,
                fileName = fileName,
                mimeType = block.attachmentMimeType.orEmpty(),
                savedRichContent = block.text,
                attachmentFileProvider = attachmentFileProvider,
                onAddImageFromUri = onAddImageFromUri,
                onExportOriginal = onExportOriginal,
                onDismiss = { showFullViewer = false },
                onSaveRichContent = onSaveRichContent
            )
        }
    }
}

private fun findDocumentTextMatches(blocks: List<NoteBlock>, rawQuery: String): List<Pair<Int, Int>> {
    val q = rawQuery.trim()
    if (q.isEmpty()) return emptyList()
    return blocks.flatMapIndexed { blockIndex, block ->
        val text = when (block.type) {
            NoteBlockType.DOCUMENT, NoteBlockType.IMAGE, NoteBlockType.DIVIDER -> ""
            NoteBlockType.TABLE -> block.tableRows.joinToString("\n") { row ->
                row.joinToString(" | ") { cell ->
                    MarkdownInlineVisualTransformation.filter(AnnotatedString(cell)).text.text
                }
            }
            else -> MarkdownInlineVisualTransformation.filter(AnnotatedString(block.text)).text.text
        }
        if (text.length < q.length) emptyList() else buildList {
            var from = 0
            while (from <= text.length - q.length) {
                val start = text.indexOf(q, from, ignoreCase = true)
                if (start < 0) break
                add(blockIndex to start)
                from = start + q.length
            }
        }
    }
}

private fun blockSearchableText(block: NoteBlock): String = when (block.type) {
    NoteBlockType.DOCUMENT, NoteBlockType.IMAGE, NoteBlockType.DIVIDER -> ""
    NoteBlockType.TABLE -> block.tableRows.joinToString("\n") { row ->
        row.joinToString(" | ") { cell ->
            MarkdownInlineVisualTransformation.filter(AnnotatedString(cell)).text.text
        }
    }
    else -> MarkdownInlineVisualTransformation.filter(AnnotatedString(block.text)).text.text
}

@Composable
private fun DocumentAttachmentViewer(
    file: File?,
    fileName: String,
    mimeType: String,
    savedRichContent: String,
    attachmentFileProvider: (String) -> File?,
    onAddImageFromUri: suspend (Uri) -> NoteBlock?,
    onExportOriginal: () -> Unit,
    onDismiss: () -> Unit,
    onSaveRichContent: (String) -> Unit,
    initialFullscreen: Boolean = false,
    initialSearchQuery: String = ""
) {
    val isPdf = mimeType.contains("pdf", true) || fileName.endsWith(".pdf", true)
    var parsed by remember(file, fileName, savedRichContent) { mutableStateOf<InAppDocumentPreviewContent?>(null) }
    var isEditing by remember(file, fileName) { mutableStateOf(false) }
    var changedBlocks by remember(file, fileName, savedRichContent) { mutableStateOf<List<NoteBlock>>(emptyList()) }
    var search by remember(file, fileName) { mutableStateOf(initialSearchQuery) }
    var currentMatch by remember { mutableIntStateOf(0) }
    var pdfMatches by remember(file) { mutableStateOf<List<PdfSearchHit>>(emptyList()) }
    var isSearchingPdf by remember(file) { mutableStateOf(false) }
    var isSearchVisible by remember(file, fileName) { mutableStateOf(initialSearchQuery.isNotBlank()) }
    var isFullscreen by remember(file, fileName) { mutableStateOf(initialFullscreen) }
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    BackHandler(enabled = isFullscreen) {
        isFullscreen = false
        if (search.isNotBlank()) isSearchVisible = true
    }
    var activeEditBlockIndex by remember(file, savedRichContent) { mutableIntStateOf(0) }
    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri != null) scope.launch {
            val image = runCatching { onAddImageFromUri(uri) }.getOrNull()
            if (image != null) {
                val insertionIndex = (activeEditBlockIndex + 1).coerceIn(0, changedBlocks.size)
                changedBlocks = changedBlocks.toMutableList().also { it.add(insertionIndex, image) }
                activeEditBlockIndex = insertionIndex
            }
        }
    }
    val scrollState = rememberLazyListState()
    val pdfListState = rememberLazyListState()

    LaunchedEffect(file, fileName, mimeType, savedRichContent) {
        val embedded = savedRichContent.trim().let { it.startsWith("{") && it.contains("\"blocks\"") }
        if (embedded) {
            parsed = withContext(Dispatchers.IO) {
                val document = NoteRichCodec.decode(savedRichContent)
                InAppDocumentPreviewContent(fileName, fileName.substringAfterLast('.', "DOC").uppercase(), document.blocks)
            }
            changedBlocks = parsed?.blocks.orEmpty()
        } else if (!isPdf) {
            parsed = withContext(Dispatchers.IO) {
                NoteDocumentParser.parseDocumentForInAppViewing(file, fileName, mimeType)
            }
            changedBlocks = parsed?.blocks.orEmpty()
        }
    }

    val trimmedSearch = remember(search) { search.trim() }
    val textByBlock = remember(changedBlocks) { changedBlocks.map(::blockSearchableText) }
    val matches = remember(changedBlocks, trimmedSearch) {
        findDocumentTextMatches(changedBlocks, trimmedSearch)
    }

    LaunchedEffect(matches, currentMatch) {
        if (matches.isNotEmpty()) {
            scrollState.animateScrollToItem(matches[currentMatch.coerceIn(matches.indices)].first)
        }
    }
    LaunchedEffect(file, trimmedSearch, isPdf) {
        if (isPdf && trimmedSearch.isNotEmpty() && file != null) {
            isSearchingPdf = true
            pdfMatches = withContext(Dispatchers.IO) { searchPdfFile(file, trimmedSearch) }
            isSearchingPdf = false
        } else {
            isSearchingPdf = false
            pdfMatches = emptyList()
        }
        currentMatch = 0
    }
    val totalMatches = if (isPdf) pdfMatches.size else matches.size

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(0.dp),
            color = MaterialTheme.colorScheme.background,
            modifier = Modifier.fillMaxSize()
        ) {
            Column(Modifier.fillMaxSize()) {
                if (isFullscreen) {
                    // Compact non-overlapping fullscreen header: keeps Search Bar always visible + Download + Exit Fullscreen
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        tonalElevation = 2.dp,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(2.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(start = 8.dp, end = 4.dp, top = 4.dp, bottom = 4.dp)
                        ) {
                            DocumentSearchBarRow(
                                query = search,
                                onQueryChange = {
                                    search = it
                                    currentMatch = 0
                                },
                                currentMatch = currentMatch,
                                totalMatches = totalMatches,
                                isSearching = isPdf && isSearchingPdf,
                                onPrevious = {
                                    if (totalMatches > 1) currentMatch = (currentMatch - 1 + totalMatches) % totalMatches
                                },
                                onNext = {
                                    if (totalMatches > 1) currentMatch = (currentMatch + 1) % totalMatches
                                },
                                onClear = {
                                    search = ""
                                    currentMatch = 0
                                },
                                compact = true,
                                modifier = Modifier.weight(1f)
                            )
                            if (file?.exists() == true) {
                                IconButton(
                                    onClick = onExportOriginal,
                                    modifier = Modifier.size(38.dp)
                                ) {
                                    Icon(Icons.Rounded.FileDownload, contentDescription = "Download $fileName", modifier = Modifier.size(20.dp))
                                }
                            }
                            IconButton(
                                onClick = {
                                    isFullscreen = false
                                    if (search.isNotBlank()) isSearchVisible = true
                                },
                                modifier = Modifier.size(38.dp)
                            ) {
                                Icon(Icons.Rounded.FullscreenExit, contentDescription = "Exit full screen", modifier = Modifier.size(22.dp))
                            }
                        }
                    }
                    HorizontalDivider()
                } else {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(2.dp),
                        modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 8.dp, bottom = 8.dp)
                    ) {
                        Text(fileName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        if (!isPdf) {
                            TextButton(onClick = { isEditing = !isEditing }) { Text(if (isEditing) "Cancel" else "Edit") }
                        }
                        IconButton(onClick = {
                            isSearchVisible = !isSearchVisible
                            if (!isSearchVisible) {
                                search = ""
                                currentMatch = 0
                            }
                        }) {
                            Icon(Icons.Rounded.Search, contentDescription = if (isSearchVisible) "Close search" else "Search document")
                        }
                        if (file?.exists() == true) {
                            IconButton(onClick = onExportOriginal) {
                                Icon(Icons.Rounded.FileDownload, contentDescription = "Download $fileName")
                            }
                        }
                        IconButton(onClick = { isFullscreen = true }) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Enter full screen")
                        }
                        IconButton(onClick = onDismiss) { Icon(Icons.Rounded.Close, contentDescription = "Close document") }
                    }
                    if (isSearchVisible) {
                        DocumentSearchBarRow(
                            query = search,
                            onQueryChange = {
                                search = it
                                currentMatch = 0
                            },
                            currentMatch = currentMatch,
                            totalMatches = totalMatches,
                            isSearching = isPdf && isSearchingPdf,
                            onPrevious = {
                                if (totalMatches > 1) currentMatch = (currentMatch - 1 + totalMatches) % totalMatches
                            },
                            onNext = {
                                if (totalMatches > 1) currentMatch = (currentMatch + 1) % totalMatches
                            },
                            onClear = {
                                search = ""
                                currentMatch = 0
                            },
                            modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 8.dp, bottom = 8.dp)
                        )
                    }
                    HorizontalDivider()
                }
                if (isPdf) {
                    if (file != null && file.exists()) {
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            LazyPdfDocumentViewer(
                                pdfFile = file,
                                searchMatches = pdfMatches,
                                selectedSearchMatch = currentMatch,
                                listState = pdfListState,
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    } else Text("This PDF attachment is missing.", modifier = Modifier.padding(16.dp))
                } else {
                    val content = parsed
                    if (content == null) {
                        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                    } else if (content.errorMessage != null) {
                        Text(content.errorMessage, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(18.dp))
                    } else {
                        if (isEditing && !isFullscreen) {
                            Surface(
                                color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.45f),
                                shape = RoundedCornerShape(8.dp),
                                modifier = Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp, bottom = 8.dp)
                            ) {
                                Text(
                                    "RUSH saves supported text, lists, and tables with this attachment. The original file remains preserved for formatting RUSH cannot edit.",
                                    style = MaterialTheme.typography.bodySmall,
                                    modifier = Modifier.padding(10.dp)
                                )
                            }
                        }
                        if (isEditing && !isFullscreen) {
                            val activeBlock = changedBlocks.getOrNull(activeEditBlockIndex)
                            fun updateActiveBlock(transform: (NoteBlock) -> NoteBlock) {
                                val current = changedBlocks.getOrNull(activeEditBlockIndex) ?: return
                                changedBlocks = changedBlocks.toMutableList().also {
                                    it[activeEditBlockIndex] = transform(current)
                                }
                            }
                            RichNoteFormattingToolbar(
                                activeBlock = activeBlock,
                                onSetHeading = { level -> updateActiveBlock { it.copy(type = NoteBlockType.HEADING, headingLevel = level) } },
                                onSetParagraph = { updateActiveBlock { it.copy(type = NoteBlockType.PARAGRAPH) } },
                                onSetListType = { type -> updateActiveBlock { it.copy(type = type) } },
                                onSetAlignment = { alignment -> updateActiveBlock { it.copy(align = alignment) } },
                                onWrapInlineStyle = { marker ->
                                    updateActiveBlock { block ->
                                        val value = block.text
                                        block.copy(text = if (value.startsWith(marker) && value.endsWith(marker) && value.length >= marker.length * 2) {
                                            value.removePrefix(marker).removeSuffix(marker)
                                        } else "$marker$value$marker")
                                    }
                                },
                                onAddTable = {
                                    val position = (activeEditBlockIndex + 1).coerceIn(0, changedBlocks.size)
                                    changedBlocks = changedBlocks.toMutableList().also {
                                        it.add(position, NoteBlock(type = NoteBlockType.TABLE, tableRows = listOf(listOf("Column 1", "Column 2"), listOf("", ""))))
                                    }
                                    activeEditBlockIndex = position
                                },
                                onPickImage = { imagePicker.launch("image/*") },
                                onPasteFromClipboard = {
                                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                                    val pasted = clipboard?.primaryClip?.takeIf { it.itemCount > 0 }
                                        ?.getItemAt(0)?.coerceToText(context)?.toString().orEmpty()
                                    if (pasted.isNotEmpty()) updateActiveBlock { it.copy(text = it.text + pasted) }
                                },
                                canMoveActiveUp = activeEditBlockIndex > 0,
                                canMoveActiveDown = activeEditBlockIndex < changedBlocks.lastIndex,
                                canRemoveActive = changedBlocks.size > 1 && activeBlock != null,
                                onMoveActiveUp = {
                                    if (activeEditBlockIndex > 0) {
                                        val list = changedBlocks.toMutableList()
                                        val item = list.removeAt(activeEditBlockIndex)
                                        list.add(activeEditBlockIndex - 1, item)
                                        changedBlocks = list
                                        activeEditBlockIndex--
                                    }
                                },
                                onMoveActiveDown = {
                                    if (activeEditBlockIndex < changedBlocks.lastIndex) {
                                        val list = changedBlocks.toMutableList()
                                        val item = list.removeAt(activeEditBlockIndex)
                                        list.add(activeEditBlockIndex + 1, item)
                                        changedBlocks = list
                                        activeEditBlockIndex++
                                    }
                                },
                                onRemoveActive = {
                                    if (changedBlocks.size > 1 && activeEditBlockIndex in changedBlocks.indices) {
                                        changedBlocks = changedBlocks.toMutableList().also { it.removeAt(activeEditBlockIndex) }
                                        activeEditBlockIndex = activeEditBlockIndex.coerceAtMost(changedBlocks.lastIndex)
                                    }
                                },
                                modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 6.dp, bottom = 6.dp)
                            )
                        }
                        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                            SelectionContainer {
                                LazyColumn(
                                    state = scrollState,
                                    contentPadding = PaddingValues(start = if (isFullscreen) 14.dp else 18.dp, end = 24.dp, top = if (isFullscreen) 10.dp else 16.dp, bottom = 16.dp),
                                    verticalArrangement = Arrangement.spacedBy(12.dp),
                                    modifier = Modifier.fillMaxSize()
                                ) {
                                itemsIndexed(changedBlocks, key = { index, block -> "${block.id}_$index" }) { index, block ->
                                    val blockMatchStarts = matches.filter { it.first == index }.map { it.second }
                                    val activeInBlock = matches.getOrNull(currentMatch)
                                        ?.takeIf { it.first == index }
                                        ?.let { hit -> blockMatchStarts.indexOf(hit.second).takeIf { it >= 0 } }
                                    val highlighted = highlightSearch(textByBlock.getOrElse(index) { block.text }, trimmedSearch, blockMatchStarts, activeInBlock)
                                if (isEditing && !isFullscreen && block.type in setOf(NoteBlockType.HEADING, NoteBlockType.PARAGRAPH, NoteBlockType.BULLET_LIST, NoteBlockType.NUMBERED_LIST, NoteBlockType.BLOCKQUOTE, NoteBlockType.CODE_BLOCK)) {
                                    BasicTextField(
                                        value = block.text,
                                        onValueChange = { text -> changedBlocks = changedBlocks.toMutableList().also { it[index] = block.copy(text = text) } },
                                        textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface, lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.35f),
                                        visualTransformation = MarkdownInlineVisualTransformation,
                                        modifier = Modifier.fillMaxWidth().padding(top = 6.dp, bottom = 6.dp).onFocusChanged { if (it.isFocused) activeEditBlockIndex = index },
                                    )
                                } else {
                                    when (block.type) {
                                        NoteBlockType.HEADING -> Text(highlighted, style = when (block.headingLevel) { 1 -> MaterialTheme.typography.headlineSmall; 2 -> MaterialTheme.typography.titleLarge; else -> MaterialTheme.typography.titleMedium }, textAlign = when(block.align) { NoteTextAlign.CENTER -> TextAlign.Center; NoteTextAlign.RIGHT -> TextAlign.End; else -> TextAlign.Start })
                                        NoteBlockType.BULLET_LIST -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            Text("•", style = MaterialTheme.typography.bodyLarge)
                                            Text(highlighted, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.35f))
                                        }
                                        NoteBlockType.NUMBERED_LIST -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            val itemNumber = changedBlocks.take(index).count { it.type == NoteBlockType.NUMBERED_LIST } + 1
                                            Text("$itemNumber.", style = MaterialTheme.typography.bodyLarge)
                                            Text(highlighted, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.35f))
                                        }
                                        NoteBlockType.TABLE -> Column(Modifier.horizontalScroll(rememberScrollState())) {
                                            val selectedBlockMatch = matches.getOrNull(currentMatch)?.takeIf { it.first == index }?.second
                                            var tableOffset = 0
                                            block.tableRows.forEachIndexed { rowIndex, row ->
                                                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                                    row.forEachIndexed { columnIndex, cell ->
                                                        val strippedCell = MarkdownInlineVisualTransformation.filter(AnnotatedString(cell)).text.text
                                                        if (isEditing && !isFullscreen) {
                                                            BasicTextField(
                                                                value = cell,
                                                                onValueChange = { updatedCell ->
                                                                    val rows = block.tableRows.map { it.toMutableList() }.toMutableList()
                                                                    rows.getOrNull(rowIndex)?.set(columnIndex, updatedCell)
                                                                    changedBlocks = changedBlocks.toMutableList().also {
                                                                        it[index] = block.copy(tableRows = rows.map { cells -> cells.toList() })
                                                                    }
                                                                },
                                                                textStyle = MaterialTheme.typography.bodyMedium.copy(color = MaterialTheme.colorScheme.onSurface, lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.35f),
                                                                modifier = Modifier.widthIn(min = 100.dp).padding(top = 5.dp, bottom = 5.dp).onFocusChanged { if (it.isFocused) activeEditBlockIndex = index }
                                                            )
                                                        } else {
                                                            val cellStarts = if (trimmedSearch.isEmpty()) emptyList() else {
                                                                blockMatchStarts
                                                                    .filter { it >= tableOffset && it + trimmedSearch.length <= tableOffset + strippedCell.length }
                                                                    .map { it - tableOffset }
                                                            }
                                                            val selectedCellMatch = selectedBlockMatch?.let { cellStarts.indexOf(it - tableOffset) }
                                                                ?.takeIf { it >= 0 }
                                                            Text(
                                                                highlightSearch(strippedCell, trimmedSearch, cellStarts, selectedCellMatch),
                                                                style = MaterialTheme.typography.bodyMedium.copy(lineHeight = MaterialTheme.typography.bodyMedium.lineHeight * 1.35f),
                                                                modifier = Modifier.widthIn(min = 100.dp).padding(top = 5.dp, bottom = 5.dp)
                                                            )
                                                        }
                                                        tableOffset += strippedCell.length
                                                        if (columnIndex < row.lastIndex) tableOffset += 3
                                                    }
                                                }
                                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                                if (rowIndex < block.tableRows.lastIndex) tableOffset += 1
                                            }
                                        }
                                        NoteBlockType.IMAGE -> {
                                            val imageFile = block.attachmentFileName?.let(attachmentFileProvider)
                                            val imageBitmap by produceState<Bitmap?>(initialValue = null, key1 = imageFile) {
                                                value = withContext(Dispatchers.IO) {
                                                    imageFile?.takeIf { it.isFile && it.exists() }?.let { decodeSampledBitmap(it, maxDim = 1280) }
                                                }
                                            }
                                            val bitmap = imageBitmap
                                            if (bitmap != null) {
                                                Image(
                                                    bitmap = bitmap.asImageBitmap(),
                                                    contentDescription = block.attachmentDisplayName ?: "Document page image",
                                                    contentScale = ContentScale.Fit,
                                                    modifier = Modifier.fillMaxWidth().heightIn(max = 540.dp)
                                                )
                                            } else {
                                                Text("Converted page image is missing.", color = MaterialTheme.colorScheme.error)
                                            }
                                        }
                                        else -> Text(highlighted, style = MaterialTheme.typography.bodyLarge.copy(lineHeight = MaterialTheme.typography.bodyLarge.lineHeight * 1.45f), textAlign = when(block.align) { NoteTextAlign.CENTER -> TextAlign.Center; NoteTextAlign.RIGHT -> TextAlign.End; else -> TextAlign.Start })
                                    }
                                }
                                }
                            }
                            }
                            DocumentVerticalScrollbar(
                                listState = scrollState,
                                totalItems = changedBlocks.size,
                                showPageLabel = false,
                                modifier = Modifier
                                    .align(Alignment.CenterEnd)
                                    .fillMaxHeight()
                                    .padding(end = 2.dp, top = 6.dp, bottom = 6.dp)
                            )
                        }
                    }
                    if (isEditing && !isFullscreen) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.End) {
                            TextButton(onClick = { isEditing = false; parsed?.let { changedBlocks = it.blocks } }) { Text("Discard") }
                            Button(onClick = {
                                val encoded = com.rush.flashcards.data.local.entity.NoteRichCodec.encode(
                                    com.rush.flashcards.data.local.entity.NoteRichDocument(blocks = changedBlocks)
                                )
                                onSaveRichContent(encoded)
                                parsed = parsed?.copy(blocks = changedBlocks)
                                isEditing = false
                            }) { Text("Save changes") }
                        }
                    }
                }
            }
        }
    }
}

private fun highlightSearch(text: String, query: String, starts: List<Int>, selectedLocalIndex: Int?): AnnotatedString {
    val q = query.trim()
    val formatted = MarkdownInlineVisualTransformation.filter(AnnotatedString(text)).text
    if (q.isEmpty() || starts.isEmpty()) return formatted
    return buildAnnotatedString {
        append(formatted)
        var offset = 0
        starts.forEachIndexed { index, start ->
            if (start < offset || start + q.length > formatted.length) return@forEachIndexed
            val isSelected = index == selectedLocalIndex
            addStyle(
                SpanStyle(
                    background = if (isSelected) Color(0xFFFFA726) else Color(0xFFFFF176).copy(alpha = 0.72f),
                    fontWeight = if (isSelected) FontWeight.SemiBold else null,
                    color = if (isSelected) Color(0xFF1A1A1A) else Color.Unspecified
                ),
                start,
                start + q.length
            )
            offset = start + q.length
        }
    }
}

@Composable
private fun DocumentSearchBarRow(
    query: String,
    onQueryChange: (String) -> Unit,
    currentMatch: Int,
    totalMatches: Int,
    isSearching: Boolean = false,
    onPrevious: () -> Unit,
    onNext: () -> Unit,
    onClear: () -> Unit,
    compact: Boolean = false,
    modifier: Modifier = Modifier
) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
        modifier = modifier
    ) {
        if (compact) {
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                border = BorderStroke(0.75.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.8f)),
                modifier = Modifier.weight(1f).height(40.dp)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxSize().padding(start = 10.dp, end = 4.dp)
                ) {
                    Icon(
                        Icons.Rounded.Search,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (query.isEmpty()) {
                            Text(
                                text = "Search document...",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                        BasicTextField(
                            value = query,
                            onValueChange = onQueryChange,
                            singleLine = true,
                            textStyle = MaterialTheme.typography.bodySmall.copy(color = MaterialTheme.colorScheme.onSurface),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    if (query.isNotEmpty()) {
                        IconButton(onClick = onClear, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(15.dp))
                        }
                    }
                }
            }
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = onQueryChange,
                singleLine = true,
                placeholder = { Text("Search document", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                trailingIcon = {
                    if (query.isNotEmpty()) {
                        IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
                            Icon(Icons.Rounded.Close, contentDescription = "Clear search", modifier = Modifier.size(18.dp))
                        }
                    }
                },
                modifier = Modifier.weight(1f).heightIn(min = 48.dp, max = 56.dp)
            )
        }
        if (query.trim().isNotEmpty()) {
            if (isSearching) {
                CircularProgressIndicator(
                    strokeWidth = 2.dp,
                    modifier = Modifier.padding(start = 6.dp, end = 4.dp).size(15.dp)
                )
            } else {
                Text(
                    text = "${if (totalMatches == 0) 0 else currentMatch + 1} of $totalMatches",
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.Medium,
                    color = if (totalMatches == 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 4.dp, end = 2.dp)
                )
            }
        }
        IconButton(onClick = onPrevious, enabled = totalMatches > 1, modifier = Modifier.size(if (compact) 34.dp else 38.dp)) {
            Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match", modifier = Modifier.size(if (compact) 18.dp else 22.dp))
        }
        IconButton(onClick = onNext, enabled = totalMatches > 1, modifier = Modifier.size(if (compact) 34.dp else 38.dp)) {
            Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match", modifier = Modifier.size(if (compact) 18.dp else 22.dp))
        }
    }
}

@Composable
private fun DocumentVerticalScrollbar(
    listState: LazyListState,
    totalItems: Int,
    showPageLabel: Boolean,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()
    var isDragging by remember { mutableStateOf(false) }
    var dragFraction by remember { mutableFloatStateOf(0f) }

    val scrollMetrics by remember(listState, totalItems) {
        derivedStateOf {
            val info = listState.layoutInfo
            val visible = info.visibleItemsInfo
            val count = max(totalItems, info.totalItemsCount)
            if (visible.isEmpty() || count <= 0) {
                Triple(0f, 1f, false)
            } else {
                val viewport = (info.viewportEndOffset - info.viewportStartOffset).coerceAtLeast(1).toFloat()
                val avgItemSize = visible.sumOf { it.size }.toFloat() / visible.size.toFloat()
                val estimatedContent = (avgItemSize * count).coerceAtLeast(viewport)
                val scrollable = estimatedContent > viewport + 24f || count > visible.size
                if (!scrollable) {
                    Triple(0f, 1f, false)
                } else {
                    val estimatedOffset = (listState.firstVisibleItemIndex * avgItemSize + listState.firstVisibleItemScrollOffset).coerceAtLeast(0f)
                    val maxOffset = (estimatedContent - viewport).coerceAtLeast(1f)
                    val ratio = (estimatedOffset / maxOffset).coerceIn(0f, 1f)
                    val thumbRatio = (viewport / estimatedContent).coerceIn(0.08f, 0.92f)
                    Triple(ratio, thumbRatio, true)
                }
            }
        }
    }

    val currentScrollFraction = scrollMetrics.first
    val thumbFraction = scrollMetrics.second
    val isScrollable = scrollMetrics.third
    if (!isScrollable && !isDragging) return

    val activeFraction = if (isDragging) dragFraction else currentScrollFraction
    val currentTotalItems by rememberUpdatedState(totalItems.coerceAtLeast(1))
    val thumbWidth by animateDpAsState(targetValue = if (isDragging) 8.dp else 5.dp, label = "doc_scrollbar_width")

    BoxWithConstraints(
        contentAlignment = Alignment.TopEnd,
        modifier = modifier
            .width(36.dp)
            .pointerInput(listState) {
                detectVerticalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        val trackHeight = size.height.toFloat().coerceAtLeast(1f)
                        val fraction = (offset.y / trackHeight).coerceIn(0f, 1f)
                        dragFraction = fraction
                        val maxIndex = (currentTotalItems - 1).coerceAtLeast(0)
                        val targetIndex = (fraction * maxIndex).roundToInt().coerceIn(0, maxIndex)
                        scope.launch { listState.scrollToItem(targetIndex) }
                    },
                    onDragEnd = { isDragging = false },
                    onDragCancel = { isDragging = false },
                    onVerticalDrag = { change, _ ->
                        change.consume()
                        val trackHeight = size.height.toFloat().coerceAtLeast(1f)
                        val fraction = (change.position.y / trackHeight).coerceIn(0f, 1f)
                        dragFraction = fraction
                        val maxIndex = (currentTotalItems - 1).coerceAtLeast(0)
                        val targetIndex = (fraction * maxIndex).roundToInt().coerceIn(0, maxIndex)
                        scope.launch { listState.scrollToItem(targetIndex) }
                    }
                )
            }
    ) {
        val trackHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
        val minThumbPx = with(density) { 44.dp.toPx() }
        val thumbHeightPx = (trackHeightPx * thumbFraction).coerceIn(minThumbPx, trackHeightPx)
        val travelPx = (trackHeightPx - thumbHeightPx).coerceAtLeast(0f)
        val thumbTopPx = (travelPx * activeFraction).coerceIn(0f, travelPx)

        // Subtle track indicator when dragging for precise touch feedback
        Box(
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .padding(end = 3.dp)
                .width(if (isDragging) 4.dp else 2.dp)
                .fillMaxHeight()
                .background(
                    MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDragging) 0.14f else 0.05f),
                    RoundedCornerShape(4.dp)
                )
        )

        // Thumb
        Box(
            modifier = Modifier
                .offset { androidx.compose.ui.unit.IntOffset(0, thumbTopPx.roundToInt()) }
                .padding(end = 1.dp)
                .width(thumbWidth)
                .height(with(density) { thumbHeightPx.toDp() })
                .background(
                    color = if (isDragging) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(6.dp)
                )
        )

        if (showPageLabel && isDragging && currentTotalItems > 1) {
            val activePage = ((activeFraction * (currentTotalItems - 1)).roundToInt() + 1).coerceIn(1, currentTotalItems)
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.inverseSurface.copy(alpha = 0.92f),
                shadowElevation = 2.dp,
                modifier = Modifier
                    .offset { androidx.compose.ui.unit.IntOffset(-with(density) { 42.dp.toPx() }.roundToInt(), thumbTopPx.roundToInt()) }
            ) {
                Text(
                    text = "$activePage / $currentTotalItems",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.inverseOnSurface,
                    maxLines = 1,
                    modifier = Modifier.padding(start = 8.dp, end = 8.dp, top = 4.dp, bottom = 4.dp)
                )
            }
        }
    }
}

/**
 * Lazy page-by-page PDF renderer backed by Android's built-in PdfRenderer and a bounded LRU bitmap cache
 * so multi-page PDFs stay responsive offline without large memory spikes.
 */
@Composable
private fun LazyPdfDocumentViewer(
    pdfFile: File,
    searchMatches: List<PdfSearchHit> = emptyList(),
    selectedSearchMatch: Int = 0,
    listState: LazyListState = rememberLazyListState(),
    modifier: Modifier = Modifier
) {
    val session = remember(pdfFile.absolutePath) {
        PdfRendererHolder.open(pdfFile)
    }
    DisposableEffect(session) {
        onDispose {
            session?.close()
        }
    }
    LaunchedEffect(searchMatches, selectedSearchMatch) {
        searchMatches.getOrNull(selectedSearchMatch)?.let { listState.animateScrollToItem(it.pageIndex) }
    }

    if (session == null || session.pageCount <= 0) {
        Surface(
            shape = RoundedCornerShape(10.dp),
            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
            modifier = modifier.fillMaxWidth()
        ) {
            Text(
                text = "RUSH could not render this PDF. It may be corrupted or password protected.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(12.dp)
            )
        }
        return
    }
    val pdfSession = session

    Box(modifier = modifier.fillMaxWidth()) {
        LazyColumn(
            state = listState,
            contentPadding = PaddingValues(start = 10.dp, end = 24.dp, top = 10.dp, bottom = 10.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(pdfSession.pageCount, key = { it }) { pageIndex ->
                val pageMatchesWithGlobal = searchMatches.mapIndexedNotNull { gIdx, hit ->
                    if (hit.pageIndex == pageIndex) gIdx to hit else null
                }
                val selectedLocalIndex = pageMatchesWithGlobal
                    .indexOfFirst { it.first == selectedSearchMatch }
                    .takeIf { it >= 0 }
                PdfRenderedPageCard(
                    session = pdfSession,
                    pageIndex = pageIndex,
                    matches = pageMatchesWithGlobal.map { it.second },
                    selectedMatchIndex = selectedLocalIndex
                )
            }
        }
        DocumentVerticalScrollbar(
            listState = listState,
            totalItems = pdfSession.pageCount,
            showPageLabel = true,
            modifier = Modifier
                .align(Alignment.CenterEnd)
                .fillMaxHeight()
                .padding(end = 2.dp, top = 6.dp, bottom = 6.dp)
        )
    }
}

@Composable
private fun PdfRenderedPageCard(
    session: PdfRendererHolder,
    pageIndex: Int,
    matches: List<PdfSearchHit> = emptyList(),
    selectedMatchIndex: Int? = null
) {
    val density = LocalDensity.current
    var zoom by remember(session, pageIndex) { mutableFloatStateOf(1f) }
    var panX by remember(session, pageIndex) { mutableFloatStateOf(0f) }
    var panY by remember(session, pageIndex) { mutableFloatStateOf(0f) }
    BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
        val targetWidthPx = remember(maxWidth, density) {
            val rawPx = with(density) { maxWidth.toPx() }
            rawPx.toInt().coerceIn(720, 1800)
        }
        val pageBitmap by produceState<Bitmap?>(initialValue = null, key1 = session, key2 = pageIndex, key3 = targetWidthPx) {
            value = session.renderPage(pageIndex, targetWidthPx)
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
            Text(
                text = "Page ${pageIndex + 1}",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            val bmp = pageBitmap
            if (bmp != null && bmp.height > 0) {
                val ratio = (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.4f, 2.2f)
                BoxWithConstraints(
                    modifier = Modifier.fillMaxWidth().aspectRatio(ratio)
                        .background(Color.White, RoundedCornerShape(8.dp)).clip(RoundedCornerShape(8.dp))
                        .border(0.75.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(8.dp))
                        .clipToBounds()
                        .pointerInput(pageIndex) {
                            detectTransformGestures { _, pan, zoomChange, _ ->
                                zoom = (zoom * zoomChange).coerceIn(1f, 4f)
                                if (zoom > 1f) {
                                    panX += pan.x
                                    panY += pan.y
                                } else {
                                    panX = 0f
                                    panY = 0f
                                }
                            }
                        }
                ) {
                    val pageContainerWidth = this.maxWidth
                    val pageContainerHeight = this.maxHeight
                    Box(Modifier.fillMaxSize().graphicsLayer(scaleX = zoom, scaleY = zoom, translationX = panX, translationY = panY)) {
                        Image(bitmap = bmp.asImageBitmap(), contentDescription = "PDF page ${pageIndex + 1}", contentScale = ContentScale.Fit, filterQuality = FilterQuality.High, modifier = Modifier.fillMaxSize())
                        matches.forEachIndexed { index, hit ->
                            val rect = hit.bounds
                            if (rect != null && hit.pageWidth > 0 && hit.pageHeight > 0) {
                                val isActiveHit = index == selectedMatchIndex
                                Box(
                                    Modifier.offset(x = pageContainerWidth * (rect.left / hit.pageWidth), y = pageContainerHeight * (rect.top / hit.pageHeight))
                                        .size(width = pageContainerWidth * (rect.width() / hit.pageWidth), height = pageContainerHeight * (rect.height() / hit.pageHeight))
                                        .background(if (isActiveHit) Color(0xFFFFA726).copy(alpha = 0.56f) else Color(0xFFFFF176).copy(alpha = 0.36f))
                                        .then(
                                            if (isActiveHit) Modifier.border(1.5.dp, Color(0xFFEF6C00))
                                            else Modifier
                                        )
                                )
                            } else if (index == selectedMatchIndex) {
                                Box(
                                    Modifier.fillMaxSize()
                                        .border(2.5.dp, Color(0xFFEF6C00), RoundedCornerShape(8.dp))
                                )
                            }
                        }
                    }
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f),
                    modifier = Modifier.fillMaxWidth().height(220.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp), strokeWidth = 2.5.dp)
                    }
                }
            }
        }
    }
}

private data class PdfSearchHit(
    val pageIndex: Int,
    val bounds: RectF?,
    val pageWidth: Int,
    val pageHeight: Int
)

private suspend fun searchPdfFile(file: File, query: String): List<PdfSearchHit> {
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return emptyList()
    val session = PdfRendererHolder.open(file) ?: return emptyList()
    return try {
        val hits = session.searchText(trimmed)
        if (hits.isNotEmpty()) hits else withContext(Dispatchers.IO) {
            // Reliable stream-based fallback when API 35 searchText is unavailable and ML Kit OCR returns 0 hits
            val streamSegments = NoteDocumentParser.extractPdfTextFromStreams(file)
            if (streamSegments.isEmpty()) return@withContext emptyList()
            val maxPageIdx = (session.pageCount - 1).coerceAtLeast(0)
            val fallbackHits = mutableListOf<PdfSearchHit>()
            streamSegments.forEachIndexed { segIdx, segText ->
                var from = 0
                while (from <= segText.length - trimmed.length) {
                    val found = segText.indexOf(trimmed, from, ignoreCase = true)
                    if (found < 0) break
                    val approxPage = if (maxPageIdx == 0) 0 else {
                        ((segIdx.toFloat() / streamSegments.size.coerceAtLeast(1)) * (maxPageIdx + 1))
                            .toInt()
                            .coerceIn(0, maxPageIdx)
                    }
                    fallbackHits.add(PdfSearchHit(pageIndex = approxPage, bounds = null, pageWidth = 0, pageHeight = 0))
                    from = found + trimmed.length
                }
            }
            fallbackHits
        }
    } finally {
        session.close()
    }
}

private class PdfRendererHolder private constructor(
    private val pfd: ParcelFileDescriptor,
    private val renderer: PdfRenderer
) {
    private val mutex = Mutex()
    private val maxCacheBytes: Int = run {
        val heapBytes = Runtime.getRuntime().maxMemory().coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
        (heapBytes / 8).coerceIn(4 * 1024 * 1024, 24 * 1024 * 1024)
    }
    private val pageCache = object : LruCache<Int, Bitmap>(maxCacheBytes) {
        override fun sizeOf(key: Int, value: Bitmap): Int = value.allocationByteCount.coerceAtLeast(1)
    }
    @Volatile
    private var isClosed = false

    val pageCount: Int = renderer.pageCount

    suspend fun searchText(query: String): List<PdfSearchHit> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (isClosed || trimmed.isEmpty()) return@withContext emptyList()
        mutex.withLock {
            if (isClosed) return@withLock emptyList()
            val results = mutableListOf<PdfSearchHit>()
            val recognizer = runCatching {
                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
            }.getOrNull()
            try {
                for (pageIndex in 0 until pageCount) {
                    if (isClosed) break
                    runCatching {
                        val page = renderer.openPage(pageIndex)
                        try {
                            val pageWidth = page.width.coerceAtLeast(1)
                            val pageHeight = page.height.coerceAtLeast(1)
                            if (Build.VERSION.SDK_INT >= 35) {
                                val method = page.javaClass.getMethod("searchText", String::class.java)
                                val pageMatches = method.invoke(page, trimmed) as? List<*> ?: emptyList<Any>()
                                pageMatches.forEach matchLoop@{ match ->
                                    val bounds = match?.javaClass?.getMethod("getBounds")?.invoke(match) as? List<*> ?: return@matchLoop
                                    bounds.filterIsInstance<RectF>().forEach { rect ->
                                        if (rect.width() > 0f && rect.height() > 0f && results.none {
                                                it.pageIndex == pageIndex && it.bounds == rect
                                            }
                                        ) results.add(PdfSearchHit(pageIndex, RectF(rect), pageWidth, pageHeight))
                                    }
                                }
                            }
                            if (recognizer != null && results.none { it.pageIndex == pageIndex }) {
                                val bitmapWidth = pageWidth.coerceAtMost(1400).coerceAtLeast(1)
                                val bitmapHeight = (pageHeight.toFloat() * bitmapWidth / pageWidth).toInt().coerceIn(1, 2600)
                                val bitmap = Bitmap.createBitmap(bitmapWidth, bitmapHeight, Bitmap.Config.ARGB_8888)
                                try {
                                    bitmap.eraseColor(android.graphics.Color.WHITE)
                                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                    val recognized = recognizePdfPage(recognizer, bitmap)
                                    val scaleX = pageWidth.toFloat() / bitmapWidth
                                    val scaleY = pageHeight.toFloat() / bitmapHeight
                                    var pageLineHits = 0
                                    recognized.textBlocks.flatMap { it.lines }.forEach { line ->
                                        val lineText = line.text
                                        val lineBounds = line.boundingBox ?: return@forEach
                                        var from = 0
                                        while (from <= lineText.length - trimmed.length) {
                                            val matchStart = lineText.indexOf(trimmed, from, ignoreCase = true)
                                            if (matchStart < 0) break
                                            val leftRatio = matchStart.toFloat() / lineText.length.coerceAtLeast(1)
                                            val rightRatio = (matchStart + trimmed.length).toFloat() / lineText.length.coerceAtLeast(1)
                                            val hitBounds = RectF(
                                                lineBounds.left + lineBounds.width() * leftRatio,
                                                lineBounds.top.toFloat(),
                                                lineBounds.left + lineBounds.width() * rightRatio,
                                                lineBounds.bottom.toFloat()
                                            )
                                            results.add(
                                                PdfSearchHit(
                                                    pageIndex,
                                                    RectF(hitBounds.left * scaleX, hitBounds.top * scaleY, hitBounds.right * scaleX, hitBounds.bottom * scaleY),
                                                    pageWidth,
                                                    pageHeight
                                                )
                                            )
                                            pageLineHits++
                                            from = matchStart + trimmed.length
                                        }
                                    }
                                    // Catch multi-line phrase matches (e.g. "Diabetes\nMellitus") missed by line-level scan
                                    if (pageLineHits == 0 && trimmed.contains(' ')) {
                                        val normalizedPage = recognized.text.replace(Regex("\\s+"), " ")
                                        var from = 0
                                        while (from <= normalizedPage.length - trimmed.length) {
                                            val matchStart = normalizedPage.indexOf(trimmed, from, ignoreCase = true)
                                            if (matchStart < 0) break
                                            results.add(PdfSearchHit(pageIndex, null, pageWidth, pageHeight))
                                            from = matchStart + trimmed.length
                                        }
                                    }
                                } finally {
                                    bitmap.recycle()
                                }
                            }
                        } finally {
                            page.close()
                        }
                    }
                }
            } finally {
                recognizer?.close()
            }
            results
        }
    }

    private suspend fun recognizePdfPage(recognizer: TextRecognizer, bitmap: Bitmap): com.google.mlkit.vision.text.Text =
        suspendCancellableCoroutine { continuation ->
            recognizer.process(InputImage.fromBitmap(bitmap, 0))
                .addOnSuccessListener { if (continuation.isActive) continuation.resume(it) }
                .addOnFailureListener { if (continuation.isActive) continuation.resumeWithException(it) }
        }

    suspend fun renderPage(pageIndex: Int, targetWidthPx: Int): Bitmap? = withContext(Dispatchers.IO) {
        if (isClosed) return@withContext null
        pageCache.get(pageIndex)?.let { return@withContext it }
        mutex.withLock {
            if (isClosed) return@withLock null
            pageCache.get(pageIndex)?.let { return@withLock it }
            runCatching {
                val page = renderer.openPage(pageIndex)
                try {
                    val safeWidth = page.width.coerceAtLeast(1)
                    val safeHeight = page.height.coerceAtLeast(1)
                    val width = targetWidthPx.coerceIn(540, 1800)
                    val height = ((safeHeight.toFloat() / safeWidth.toFloat()) * width).toInt().coerceIn(320, 2200)
                    val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                    bitmap.eraseColor(android.graphics.Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    pageCache.put(pageIndex, bitmap)
                    bitmap
                } finally {
                    page.close()
                }
            }.getOrNull()
        }
    }

    fun close() {
        isClosed = true
        runCatching { pageCache.evictAll() }
        runCatching { renderer.close() }
        runCatching { pfd.close() }
    }

    companion object {
        fun open(file: File): PdfRendererHolder? {
            if (!file.exists()) return null
            return runCatching {
                val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
                val renderer = PdfRenderer(pfd)
                PdfRendererHolder(pfd, renderer)
            }.getOrNull()
        }
    }
}

private fun decodeSampledBitmap(file: File, maxDim: Int): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val longest = max(bounds.outWidth, bounds.outHeight)
    var sampleSize = 1
    while (longest / sampleSize > maxDim * 2) {
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
    return BitmapFactory.decodeFile(file.absolutePath, opts)
}

private fun formatAttachmentSize(bytes: Long): String {
    if (bytes <= 0L) return "Offline"
    val kb = bytes / 1024.0
    if (kb < 1024.0) return "${kb.toInt().coerceAtLeast(1)} KB"
    return String.format(java.util.Locale.US, "%.1f MB", kb / 1024.0)
}

/**
 * Word-style hierarchical Navigation Pane displaying Heading 1, 2, and 3 sections.
 * Supports duplicate heading names via stable [NoteOutlineItem.blockId] keys and highlights
 * whichever heading matches the currently viewed section.
 */
@Composable
fun DeckNotesNavigationPane(
    outlineItems: List<NoteOutlineItem>,
    activeHeadingId: String?,
    onSelectHeading: (NoteOutlineItem) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        shape = RoundedCornerShape(topStart = 18.dp, bottomStart = 18.dp),
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.98f),
        tonalElevation = 6.dp,
        shadowElevation = 12.dp,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Column(
            modifier = Modifier
                .fillMaxHeight()
                .padding(horizontal = 12.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "Navigation",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        text = if (outlineItems.isEmpty()) "Document outline"
                        else "${outlineItems.size} heading(s)",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(onClick = onClose, modifier = Modifier.size(32.dp)) {
                    Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = "Close navigation pane",
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.7f))

            if (outlineItems.isEmpty()) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp)
                ) {
                    Text(
                        text = "No headings yet.\n\nFormat text as Heading 1, 2, or 3 (or start a line with #, ##, or ###) to build an interactive outline.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                ) {
                    itemsIndexed(
                        items = outlineItems,
                        key = { _, item -> item.blockId }
                    ) { _, item ->
                        val isActive = item.blockId == activeHeadingId
                        val indentDp = when (item.level) {
                            1 -> 8.dp
                            2 -> 20.dp
                            else -> 32.dp
                        }
                        val levelBadge = when (item.level) {
                            1 -> "H1"
                            2 -> "H2"
                            else -> "H3"
                        }
                        val titleStyle = when (item.level) {
                            1 -> MaterialTheme.typography.bodyMedium.copy(fontWeight = FontWeight.Bold)
                            2 -> MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.SemiBold)
                            else -> MaterialTheme.typography.bodySmall.copy(fontWeight = FontWeight.Normal)
                        }
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (isActive) {
                                MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.78f)
                            } else {
                                Color.Transparent
                            },
                            border = if (isActive) {
                                BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.75f))
                            } else {
                                null
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(10.dp))
                                .clickable { onSelectHeading(item) }
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(
                                        start = indentDp,
                                        end = 8.dp,
                                        top = 8.dp,
                                        bottom = 8.dp
                                    )
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(3.dp)
                                        .height(if (item.level == 1) 18.dp else 14.dp)
                                        .clip(RoundedCornerShape(2.dp))
                                        .background(
                                            if (isActive) MaterialTheme.colorScheme.primary
                                            else MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.65f)
                                        )
                                )
                                Text(
                                    text = levelBadge,
                                    style = MaterialTheme.typography.labelSmall,
                                    fontWeight = FontWeight.Bold,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.primary
                                    } else {
                                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.75f)
                                    }
                                )
                                Text(
                                    text = item.title,
                                    style = titleStyle,
                                    color = if (isActive) {
                                        MaterialTheme.colorScheme.onPrimaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.onSurface
                                    },
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

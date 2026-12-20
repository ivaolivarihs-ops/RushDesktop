package com.rush.flashcards.ui.components

import android.graphics.BitmapFactory
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

@Composable
fun FormattedCardText(
    text: String,
    style: TextStyle = MaterialTheme.typography.bodyLarge,
    color: Color = LocalContentColor.current,
    modifier: Modifier = Modifier
) {
    val annotated = remember(text) { parseFormattedCardText(text) }
    Text(
        text = annotated,
        style = style,
        color = color,
        modifier = modifier
    )
}

private fun normalizeCardFormatting(raw: String): String {
    if (!raw.contains('<') && !raw.contains('&')) return raw
    return raw
        .replace(Regex("""<br\s*/?>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""</?(?:p|div|li)[^>]*>""", RegexOption.IGNORE_CASE), "\n")
        .replace(Regex("""<(b|strong)>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "**$2**")
        .replace(Regex("""<(i|em)>(.*?)</\1>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "*$2*")
        .replace(Regex("""<u>(.*?)</u>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "__$1__")
        .replace(Regex("""<code>(.*?)</code>""", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)), "`$1`")
        .replace(Regex("<[^>]+>"), "")
        .replace("&nbsp;", " ")
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&#39;", "'")
        .replace(Regex("\n{3,}"), "\n\n")
        .trim()
}

fun parseFormattedCardText(input: String): AnnotatedString {
    val normalized = normalizeCardFormatting(input)
    val tokenRegex = Regex("""(\*\*(.+?)\*\*|__(.+?)__|\*(.+?)\*|`(.+?)`)""")
    return buildAnnotatedString {
        var cursor = 0
        for (match in tokenRegex.findAll(normalized)) {
            if (match.range.first > cursor) {
                append(normalized.substring(cursor, match.range.first))
            }
            val bold = match.groups[2]?.value
            val underline = match.groups[3]?.value
            val italic = match.groups[4]?.value
            val code = match.groups[5]?.value

            when {
                bold != null -> {
                    val start = length
                    append(bold)
                    addStyle(SpanStyle(fontWeight = FontWeight.Bold), start, length)
                }
                underline != null -> {
                    val start = length
                    append(underline)
                    addStyle(SpanStyle(textDecoration = TextDecoration.Underline), start, length)
                }
                italic != null -> {
                    val start = length
                    append(italic)
                    addStyle(SpanStyle(fontStyle = FontStyle.Italic), start, length)
                }
                code != null -> {
                    val start = length
                    append(code)
                    addStyle(
                        SpanStyle(
                            fontFamily = FontFamily.Monospace,
                            background = Color(0x22888888)
                        ),
                        start,
                        length
                    )
                }
            }
            cursor = match.range.last + 1
        }
        if (cursor < normalized.length) {
            append(normalized.substring(cursor))
        }
    }
}

@Composable
fun LocalCardImageRow(
    files: List<File>,
    modifier: Modifier = Modifier
) {
    if (files.isEmpty()) return
    var expandedFile by remember { mutableStateOf<File?>(null) }

    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = modifier.fillMaxWidth()
    ) {
        files.filter { it.exists() }.forEach { file ->
            LocalBitmapImage(
                file = file,
                contentDescription = "Card image",
                modifier = Modifier
                    .height(110.dp)
                    .weight(1f, fill = false)
                    .widthIn(min = 88.dp, max = 180.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .clickable { expandedFile = file }
            )
        }
    }

    expandedFile?.let { file ->
        Dialog(onDismissRequest = { expandedFile = null }) {
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = MaterialTheme.colorScheme.surface
            ) {
                Box(modifier = Modifier.padding(12.dp)) {
                    LocalBitmapImage(
                        file = file,
                        contentDescription = "Expanded card image",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .fillMaxWidth()
                            .heightIn(max = 460.dp)
                            .clip(RoundedCornerShape(12.dp))
                    )
                    IconButton(
                        onClick = { expandedFile = null },
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.8f), RoundedCornerShape(50))
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Close")
                    }
                }
            }
        }
    }
}

@Composable
fun LocalBitmapImage(
    file: File,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    contentScale: ContentScale = ContentScale.Crop
) {
    val bitmap by produceState<ImageBitmap?>(initialValue = null, key1 = file.absolutePath, key2 = file.lastModified()) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                if (file.exists()) BitmapFactory.decodeFile(file.absolutePath)?.asImageBitmap() else null
            }.getOrNull()
        }
    }

    if (bitmap != null) {
        Image(
            bitmap = bitmap!!,
            contentDescription = contentDescription,
            contentScale = contentScale,
            filterQuality = FilterQuality.High,
            modifier = modifier
        )
    } else {
        Box(
            contentAlignment = Alignment.Center,
            modifier = modifier.background(MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Text("Image", style = MaterialTheme.typography.labelSmall)
        }
    }
}

package com.rush.flashcards.ui.screens

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.ActivityLogEntity
import com.rush.flashcards.data.local.entity.ActivityType
import com.rush.flashcards.ui.components.DeckCard
import com.rush.flashcards.ui.components.RushApkgIconBadge
import com.rush.flashcards.ui.components.RushFileIconBadge
import com.rush.flashcards.ui.components.RushGlassSubSurface
import com.rush.flashcards.ui.components.RushModernCard
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import com.rush.flashcards.ui.components.RushDialog

@Composable
fun RecentlyStudiedScreen(
    recentDecks: List<DeckWithStats>,
    activityLogs: List<ActivityLogEntity> = emptyList(),
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    onClearActivity: () -> Unit = {},
    isMoveModeActive: Boolean = false,
    blockedDeckIds: Set<String> = emptySet(),
    onStartMoveDecks: ((Set<String>) -> Unit)? = null
) {
    var showConfirmClear by remember { mutableStateOf(false) }
    val dateFormatter = remember { SimpleDateFormat("MMM d, yyyy • h:mm a", Locale.getDefault()) }
    val hasAnyActivity = activityLogs.isNotEmpty() || recentDecks.isNotEmpty()

    Column(modifier = Modifier.fillMaxSize()) {
        if (hasAnyActivity) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Rounded.History, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Text(
                        "Recent Activity",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
                OutlinedButton(
                    onClick = { showConfirmClear = true },
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = MaterialTheme.colorScheme.onBackground)
                ) {
                    Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Clear Activity")
                }
            }
        }

        if (!hasAnyActivity) {
            Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(24.dp)) {
                Text(
                    "No recent activity yet.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                if (activityLogs.isNotEmpty()) {
                    items(activityLogs, key = { "log_${it.id}" }) { log ->
                        ActivityLogCard(
                            log = log,
                            formattedTime = dateFormatter.format(Date(log.timestamp)),
                            onOpenDeck = log.deckId?.let { id -> { onOpenDeck(id) } }
                        )
                    }
                }

                if (recentDecks.isNotEmpty()) {
                    item {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "Recently Studied Decks (${recentDecks.size})",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                    }
                    items(recentDecks, key = { "rd_${it.deck.id}" }) { item ->
                        DeckCard(
                            item = item,
                            onOpenDeck = { onOpenDeck(item.deck.id) },
                            onStudyDeck = { onStudyDeck(item.deck.id) },
                            onToggleFavorite = { onToggleFavorite(item.deck.id, item.deck.isFavorite) },
                            onMoveDeck = if (!isMoveModeActive && onStartMoveDecks != null) {
                                { onStartMoveDecks(setOf(item.deck.id)) }
                            } else null,
                            isMoveBlocked = isMoveModeActive && item.deck.id in blockedDeckIds
                        )
                    }
                }
            }
        }
    }

    if (showConfirmClear) {
        RushDialog(
            onDismissRequest = { showConfirmClear = false },
            title = { Text("Clear Recent Activity?") },
            text = {
                Text(
                    "This clears the Recent Activity feed. All Statistics, Heatmap streaks, review history, and FSRS/Cram scheduling remain intact."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showConfirmClear = false
                        onClearActivity()
                    }
                ) { Text("Clear Activity") }
            },
            dismissButton = {
                TextButton(onClick = { showConfirmClear = false }) { Text("Cancel") }
            }
        )
    }
}

@Composable
private fun ActivityLogCard(
    log: ActivityLogEntity,
    formattedTime: String,
    onOpenDeck: (() -> Unit)?
) {
    val (icon, typeLabel) = when (log.type) {
        ActivityType.CARD_ADDED -> Icons.Rounded.AddBox to "Card Added"
        ActivityType.CARD_EDITED -> Icons.Rounded.Edit to "Card Edited"
        ActivityType.CARD_DELETED -> Icons.Rounded.Delete to "Card Deleted"
        ActivityType.CARD_MOVED -> Icons.Rounded.DriveFileMove to "Card Moved"
        ActivityType.DECK_CREATED -> Icons.Rounded.CreateNewFolder to "Deck Created"
        ActivityType.SUBDECK_CREATED -> Icons.Rounded.FolderCopy to "Subdeck Created"
        ActivityType.DECK_MOVED -> Icons.Rounded.DriveFileMove to "Deck Moved"
        ActivityType.DECK_RENAMED -> Icons.Rounded.DriveFileRenameOutline to "Deck Renamed"
        ActivityType.IMPORTED -> Icons.Rounded.Download to "Imported"
        ActivityType.APKG_IMPORTED -> Icons.Rounded.Archive to "Package Imported"
        ActivityType.APKG_EXPORTED -> Icons.Rounded.UploadFile to "Package Exported"
        ActivityType.BACKUP_SYNCED -> Icons.Rounded.CloudDone to "Backup Synced"
    }
    val usesArchiveIcon = log.type == ActivityType.APKG_IMPORTED ||
        log.type == ActivityType.APKG_EXPORTED ||
        log.type == ActivityType.BACKUP_SYNCED
    val isLegacyApkgEntry = log.itemName.endsWith(".apkg", ignoreCase = true) ||
        log.details.contains("APKG", ignoreCase = false)

    val cardShape = RoundedCornerShape(18.dp)
    RushModernCard(
        shape = cardShape,
        modifier = Modifier
            .fillMaxWidth()
            .clip(cardShape)
            .then(if (onOpenDeck != null) Modifier.clickable(onClick = onOpenDeck) else Modifier)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.padding(12.dp)
        ) {
            if (usesArchiveIcon) {
                if (isLegacyApkgEntry) {
                    RushApkgIconBadge(size = 36.dp)
                } else {
                    RushFileIconBadge(size = 36.dp)
                }
            } else {
                RushGlassSubSurface(
                    shape = RoundedCornerShape(10.dp),
                    highlighted = true,
                    modifier = Modifier.size(36.dp)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        Icon(
                            imageVector = icon,
                            contentDescription = typeLabel,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
            }

            Column(
                verticalArrangement = Arrangement.spacedBy(2.dp),
                modifier = Modifier.weight(1f)
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = typeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = formattedTime,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Text(
                    text = log.itemName,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (!log.deckPath.isNullOrBlank()) {
                    Text(
                        text = log.deckPath,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!log.details.isNullOrBlank()) {
                    Text(
                        text = log.details,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

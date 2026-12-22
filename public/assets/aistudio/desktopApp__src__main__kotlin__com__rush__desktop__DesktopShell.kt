package com.rush.desktop

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.awt.ComposeWindow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.rush.flashcards.data.export.ExportFormat
import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardStatus
import com.rush.flashcards.data.local.entity.ReviewRating
import com.rush.flashcards.domain.SyncDevicePlatform
import com.rush.flashcards.domain.SyncResolutionChoice
import kotlinx.coroutines.delay
import java.awt.FileDialog
import java.io.File

@Composable
fun DesktopShell(state: DesktopAppState, window: ComposeWindow) {
    // Tick study timer cleanly while running on desktop.
    LaunchedEffect(state.isTimerRunning, state.timerRemainingSeconds) {
        if (state.isTimerRunning) {
            delay(1_000L)
            state.tickTimerSecond()
        }
    }

    val study = state.studySession
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .onPreviewKeyEvent { ev ->
                if (ev.type != KeyEventType.KeyDown || study == null) return@onPreviewKeyEvent false
                when (ev.key) {
                    Key.Spacebar -> {
                        if (!study.isAnswerShown) state.revealAnswer() else state.rateCurrentCard(ReviewRating.GOOD)
                        true
                    }
                    Key.One -> { if (study.isAnswerShown) state.rateCurrentCard(ReviewRating.AGAIN); true }
                    Key.Two -> { if (study.isAnswerShown) state.rateCurrentCard(ReviewRating.HARD); true }
                    Key.Three -> { if (study.isAnswerShown) state.rateCurrentCard(ReviewRating.GOOD); true }
                    Key.Four -> { if (study.isAnswerShown) state.rateCurrentCard(ReviewRating.EASY); true }
                    Key.DirectionLeft -> { state.stepCard(-1); true }
                    Key.DirectionRight -> { state.stepCard(1); true }
                    Key.Escape -> { state.exitStudy(); true }
                    else -> false
                }
            }
    ) {
        Row(modifier = Modifier.fillMaxSize()) {
            // Persistent Desktop Sidebar
            DesktopSidebar(state, window)
            VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            // Main Workspace
            Column(modifier = Modifier.weight(1f).fillMaxHeight()) {
                DesktopTopBar(state, window)
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        study != null -> DesktopStudyPane(state, study)
                        state.navItem == DesktopNavItem.HOME -> DesktopHomePane(state)
                        state.navItem == DesktopNavItem.DECKS -> DesktopDecksMasterDetailPane(state)
                        state.navItem == DesktopNavItem.NOTES -> DesktopNotesThreePane(state)
                        state.navItem == DesktopNavItem.STATS -> DesktopStatsPane(state)
                        state.navItem == DesktopNavItem.SETTINGS -> DesktopSettingsPane(state)
                    }
                }
                state.statusMessage?.let { msg ->
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(msg, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                            TextButton(onClick = { state.statusMessage = null }) { Text("Dismiss") }
                        }
                    }
                }
            }
        }

        // Cross-Platform Data Conflict & Version Selection Prompt
        state.pendingSyncConflict?.let { conflict ->
            DesktopSyncConflictDialog(
                conflict = conflict,
                state = state,
                onResolve = { state.resolveSyncConflict(it) },
                onDismiss = { state.dismissSyncConflict() }
            )
        }
    }
}

@Composable
private fun DesktopSidebar(state: DesktopAppState, window: ComposeWindow) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        modifier = Modifier.width(232.dp).fillMaxHeight()
    ) {
        Column(modifier = Modifier.fillMaxSize().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp)
            ) {
                Icon(Icons.Rounded.Bolt, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Column {
                    Text("RUSH", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text("Windows Desktop", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            DesktopNavItem.entries.forEach { item ->
                val selected = state.studySession == null && state.navItem == item
                val icon = when (item) {
                    DesktopNavItem.HOME -> Icons.Rounded.Home
                    DesktopNavItem.DECKS -> Icons.Rounded.Style
                    DesktopNavItem.NOTES -> Icons.Rounded.Description
                    DesktopNavItem.STATS -> Icons.Rounded.BarChart
                    DesktopNavItem.SETTINGS -> Icons.Rounded.Settings
                }
                NavigationDrawerItem(
                    label = { Text(item.label) },
                    selected = selected,
                    onClick = {
                        state.exitStudy()
                        state.navItem = item
                    },
                    icon = { Icon(icon, contentDescription = null) },
                    shape = RoundedCornerShape(10.dp)
                )
            }

            Spacer(Modifier.weight(1f))
            HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))

            OutlinedButton(
                onClick = {
                    val file = chooseFile(window, "Import RUSH Archive", FileDialog.LOAD, "rush")
                    if (file != null) state.importRushFile(file)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.FileUpload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Import .rush")
            }
            OutlinedButton(
                onClick = {
                    val file = chooseFile(window, "Export RUSH Archive", FileDialog.SAVE, "rush")
                    if (file != null) state.exportAllToRush(file)
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Rounded.FileDownload, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("Export .rush")
            }
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.fillMaxWidth().clickable {
                    if (!state.prefs.driveFolderId.isNullOrBlank()) state.syncWithGoogleDrive(manual = true)
                    else state.navItem = DesktopNavItem.SETTINGS
                }
            ) {
                Row(
                    modifier = Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Icon(
                        if (state.isSyncing) Icons.Rounded.Sync else Icons.Rounded.CloudQueue,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (state.pendingSyncConflict != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
                    )
                    Column {
                        Text(state.syncStatusLabel, style = MaterialTheme.typography.labelMedium, maxLines = 1)
                        Text(
                            if (state.prefs.driveFolderId.isNullOrBlank()) "Connect Drive" else "Click to sync",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopTopBar(state: DesktopAppState, window: ComposeWindow) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text(
            state.studySession?.let { "${it.deckTitle} · ${it.mode.label}" } ?: state.navItem.label,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.weight(1f)
        )
        OutlinedTextField(
            value = state.searchQuery,
            onValueChange = { state.searchQuery = it },
            placeholder = { Text("Search decks or cards...") },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            singleLine = true,
            modifier = Modifier.width(280.dp)
        )
        IconButton(onClick = { state.syncWithGoogleDrive(manual = true) }, enabled = !state.isSyncing && !state.prefs.driveFolderId.isNullOrBlank()) {
            Icon(Icons.Rounded.Sync, contentDescription = "Sync now")
        }
        Button(onClick = {
            val target = state.selectedDeckId ?: state.activeDecks.firstOrNull()?.id
            if (target != null) state.startStudy(target, DesktopStudyMode.RECALL)
            else {
                state.createDeck("Quick Deck")
                state.navItem = DesktopNavItem.DECKS
            }
        }) {
            Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(4.dp))
            Text("Study Due")
        }
    }
}

@Composable
private fun DesktopHomePane(state: DesktopAppState) {
    val decks = state.activeDecks.filter {
        state.searchQuery.isBlank() || it.title.contains(state.searchQuery, ignoreCase = true)
    }
    val totalCards = state.payload.cards.count { it.deletedAt == null }
    val totalReviews = state.payload.reviewHistory.count { it.deletedAt == null }
    val totalDue = decks.sumOf { state.dueCountForDeck(it.id) }
    var newDeckTitle by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(20.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
            SummaryMetricCard("Decks", decks.size.toString(), Icons.Rounded.Style, Modifier.weight(1f))
            SummaryMetricCard("Cards", totalCards.toString(), Icons.Rounded.CreditCard, Modifier.weight(1f))
            SummaryMetricCard("Due Today", totalDue.toString(), Icons.Rounded.Schedule, Modifier.weight(1f))
            SummaryMetricCard("Total Reviews", totalReviews.toString(), Icons.Rounded.CheckCircle, Modifier.weight(1f))
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            OutlinedTextField(
                value = newDeckTitle,
                onValueChange = { newDeckTitle = it },
                placeholder = { Text("Create a new deck...") },
                singleLine = true,
                modifier = Modifier.width(340.dp)
            )
            Button(onClick = {
                if (newDeckTitle.isNotBlank()) {
                    state.createDeck(newDeckTitle)
                    newDeckTitle = ""
                }
            }) { Text("Create Deck") }
        }

        Text("Your Decks", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (decks.isEmpty()) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
            ) {
                Text(
                    "No decks yet. Create one above, import a .rush archive from Android, or connect Google Drive in Settings.",
                    modifier = Modifier.padding(24.dp),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(decks, key = { it.id }) { deck ->
                    val cardCount = state.cardsForDeck(deck.id).size
                    val dueCount = state.dueCountForDeck(deck.id)
                    Surface(
                        color = MaterialTheme.colorScheme.surface,
                        shape = RoundedCornerShape(12.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.fillMaxWidth().clickable {
                            state.selectedDeckId = deck.id
                            state.navItem = DesktopNavItem.DECKS
                        }
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (deck.isPinned) Icons.Rounded.PushPin else Icons.Rounded.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.width(12.dp))
                            Column(modifier = Modifier.weight(1f)) {
                                Text(deck.title, fontWeight = FontWeight.SemiBold)
                                Text(
                                    "$cardCount cards · $dueCount due",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            TextButton(onClick = { state.startStudy(deck.id, DesktopStudyMode.CRAM) }) { Text("Cram") }
                            Button(onClick = { state.startStudy(deck.id, DesktopStudyMode.RECALL) }) { Text("Recall") }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SummaryMetricCard(label: String, value: String, icon: androidx.compose.ui.graphics.vector.ImageVector, modifier: Modifier) {
    Surface(
        color = MaterialTheme.colorScheme.surface,
        shape = RoundedCornerShape(14.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = modifier
    ) {
        Row(modifier = Modifier.padding(18.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column {
                Text(value, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DesktopDecksMasterDetailPane(state: DesktopAppState) {
    val decks = state.activeDecks
    val selectedDeck = decks.firstOrNull { it.id == state.selectedDeckId } ?: decks.firstOrNull()
    val cards = selectedDeck?.let { d ->
        state.cardsForDeck(d.id).filter {
            state.searchQuery.isBlank() ||
                it.front.contains(state.searchQuery, ignoreCase = true) ||
                it.back.contains(state.searchQuery, ignoreCase = true)
        }
    }.orEmpty()
    val selectedCard = cards.firstOrNull { it.id == state.selectedCardId }

    var frontDraft by remember(selectedCard?.id) { mutableStateOf(selectedCard?.front.orEmpty()) }
    var backDraft by remember(selectedCard?.id) { mutableStateOf(selectedCard?.back.orEmpty()) }
    var notesDraft by remember(selectedCard?.id) { mutableStateOf(selectedCard?.notes.orEmpty()) }
    var newFront by remember { mutableStateOf("") }
    var newBack by remember { mutableStateOf("") }

    Row(modifier = Modifier.fillMaxSize()) {
        // Left Column: Deck Tree
        Column(modifier = Modifier.width(240.dp).fillMaxHeight().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Decks", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(decks, key = { it.id }) { deck ->
                    val active = deck.id == selectedDeck?.id
                    Surface(
                        color = if (active) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().clickable { state.selectedDeckId = deck.id }
                    ) {
                        Row(modifier = Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(deck.title, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            Text("${state.cardsForDeck(deck.id).size}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Middle Column: Cards Table + Quick Add
        Column(modifier = Modifier.weight(1f).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (selectedDeck == null) {
                Text("Select or create a deck to manage cards.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(selectedDeck.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    TextButton(onClick = { state.togglePinDeck(selectedDeck.id) }) { Text(if (selectedDeck.isPinned) "Unpin" else "Pin") }
                    TextButton(onClick = { state.deleteDeck(selectedDeck.id) }) { Text("Delete") }
                    Button(onClick = { state.startStudy(selectedDeck.id, DesktopStudyMode.RECALL) }) { Text("Study") }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(newFront, { newFront = it }, placeholder = { Text("Front...") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(newBack, { newBack = it }, placeholder = { Text("Back...") }, singleLine = true, modifier = Modifier.weight(1f))
                    Button(onClick = {
                        state.createCard(selectedDeck.id, newFront, newBack)
                        newFront = ""
                        newBack = ""
                    }) { Text("Add") }
                }
                LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.weight(1f)) {
                    items(cards, key = { it.id }) { card ->
                        val active = card.id == selectedCard?.id
                        Surface(
                            color = if (active) MaterialTheme.colorScheme.surfaceVariant else MaterialTheme.colorScheme.surface,
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                            modifier = Modifier.fillMaxWidth().clickable { state.selectedCardId = card.id }
                        ) {
                            Row(modifier = Modifier.padding(12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                Text(card.front, maxLines = 2, overflow = TextOverflow.Ellipsis, fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                                Text(card.back, maxLines = 2, overflow = TextOverflow.Ellipsis, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)

        // Right Column: Live Card Inspector / Editor
        Column(modifier = Modifier.width(300.dp).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Card Inspector", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            if (selectedCard == null) {
                Text("Select a card to edit its front, back, rationale, or metadata.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                OutlinedTextField(frontDraft, { frontDraft = it }, label = { Text("Front") }, modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp))
                OutlinedTextField(backDraft, { backDraft = it }, label = { Text("Back") }, modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp))
                OutlinedTextField(notesDraft, { notesDraft = it }, label = { Text("Notes / Rationale") }, modifier = Modifier.fillMaxWidth().heightIn(min = 84.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = { state.updateCard(selectedCard.id, frontDraft, backDraft, notesDraft) }, modifier = Modifier.weight(1f)) {
                        Text("Save")
                    }
                    OutlinedButton(onClick = { state.deleteCard(selectedCard.id) }) { Text("Delete") }
                }
                Text(
                    "Reviews: ${selectedCard.reviewCount} · Lapses: ${selectedCard.lapses} · Interval: ${"%.1f".format(selectedCard.intervalDays)}d",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun DesktopNotesThreePane(state: DesktopAppState) {
    val activeDeck = state.activeDecks.firstOrNull { it.id == state.selectedDeckId } ?: state.activeDecks.firstOrNull()
    val notes = state.notesForDeck(activeDeck?.id)
    val selectedNote = notes.firstOrNull { it.id == state.selectedNoteId } ?: notes.firstOrNull()
    var titleDraft by remember(selectedNote?.id) { mutableStateOf(selectedNote?.title.orEmpty()) }
    var bodyDraft by remember(selectedNote?.id) { mutableStateOf(selectedNote?.let { state.noteToEditableText(it) }.orEmpty()) }

    Row(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.width(240.dp).fillMaxHeight().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Notes", style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
                TextButton(onClick = {
                    val deckId = activeDeck?.id ?: return@TextButton
                    state.createNote(deckId, "New Note")
                }) { Text("+ New") }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(notes, key = { it.id }) { note ->
                    Surface(
                        color = if (note.id == selectedNote?.id) MaterialTheme.colorScheme.surfaceVariant else Color.Transparent,
                        shape = RoundedCornerShape(8.dp),
                        modifier = Modifier.fillMaxWidth().clickable { state.selectedNoteId = note.id }
                    ) {
                        Text(note.title, modifier = Modifier.padding(10.dp), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(modifier = Modifier.weight(1f).fillMaxHeight().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            if (selectedNote == null) {
                Text("Select or create a deck note to write study outlines.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                OutlinedTextField(titleDraft, { titleDraft = it }, label = { Text("Note Title") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(
                    bodyDraft,
                    { bodyDraft = it },
                    label = { Text("Content (# Heading, - Bullet, > Quote)") },
                    modifier = Modifier.fillMaxWidth().weight(1f)
                )
                Button(onClick = { state.saveNotePlainText(selectedNote.id, titleDraft, bodyDraft) }) { Text("Save Note") }
            }
        }
        VerticalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Column(modifier = Modifier.width(220.dp).fillMaxHeight().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Outline", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            val headings = bodyDraft.split("\n").filter { it.startsWith("# ") || it.startsWith("## ") }
            if (headings.isEmpty()) {
                Text("Use # or ## headings to build a live outline.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            } else {
                headings.forEach { h ->
                    Text(h.trimStart('#', ' '), style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun DesktopStudyPane(state: DesktopAppState, session: DesktopStudySession) {
    val card = session.currentCard
    Column(
        modifier = Modifier
            .fillMaxSize()
            .then(if (state.isTimerExpired) Modifier.border(3.dp, Color(0xFFEF4444)) else Modifier)
            .padding(28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween
    ) {
        // Top Study Header + Single-Button Card Timer
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            TextButton(onClick = { state.exitStudy() }) { Text("← Back to Decks") }
            Text("${(session.currentIndex + 1).coerceAtMost(session.queue.size)} / ${session.queue.size}", fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = {
                    if (state.isTimerExpired) state.resetTimer()
                    else state.isTimerRunning = !state.isTimerRunning
                }) {
                    Icon(
                        if (state.isTimerRunning) Icons.Rounded.Pause else Icons.Rounded.Timer,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = if (state.isTimerExpired) Color(0xFFEF4444) else MaterialTheme.colorScheme.primary
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("${state.timerRemainingSeconds}s")
                }
                TextButton(onClick = {
                    state.timerSecondsLimit = when (state.timerSecondsLimit) {
                        15 -> 30
                        30 -> 60
                        60 -> 90
                        else -> 15
                    }
                    state.resetTimer()
                }) { Text("Set ${state.timerSecondsLimit}s") }
            }
        }

        if (card == null || session.isFinished) {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(max = 560.dp)
            ) {
                Column(modifier = Modifier.padding(32.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF16A34A), modifier = Modifier.size(48.dp))
                    Text("Session Complete", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Reviewed ${session.reviewedCount} card(s) in ${session.deckTitle}.")
                    Button(onClick = { state.exitStudy() }) { Text("Done") }
                }
            }
            Spacer(Modifier.height(1.dp))
        } else {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.widthIn(max = 760.dp).fillMaxWidth().weight(1f, fill = false).padding(vertical = 20.dp)
            ) {
                Column(modifier = Modifier.padding(36.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
                    Text(card.front, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
                    if (session.isAnswerShown) {
                        HorizontalDivider()
                        Text(card.back, style = MaterialTheme.typography.titleLarge)
                        if (card.notes.isNotBlank()) {
                            Text(card.notes, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!session.isAnswerShown) {
                    Button(onClick = { state.revealAnswer() }, modifier = Modifier.width(240.dp)) {
                        Text("Show Answer (Space)")
                    }
                } else {
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedButton(onClick = { state.rateCurrentCard(ReviewRating.AGAIN) }) { Text("1 · Again") }
                        OutlinedButton(onClick = { state.rateCurrentCard(ReviewRating.HARD) }) { Text("2 · Hard") }
                        Button(onClick = { state.rateCurrentCard(ReviewRating.GOOD) }) { Text("3 · Good") }
                        OutlinedButton(onClick = { state.rateCurrentCard(ReviewRating.EASY) }) { Text("4 · Easy") }
                    }
                }
                Text("Shortcuts: Space = Reveal/Good · 1–4 = Rate · ←/→ = Navigate · Esc = Exit", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DesktopStatsPane(state: DesktopAppState) {
    val activeCards = state.payload.cards.filter { it.deletedAt == null }
    val mastered = activeCards.count { it.status == CardStatus.REVIEW && it.intervalDays >= 21.0 }
    val learning = activeCards.count { it.status == CardStatus.LEARNING || it.status == CardStatus.RELEARNING }
    val reviews = state.payload.reviewHistory.filter { it.deletedAt == null }
    Column(modifier = Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp), modifier = Modifier.fillMaxWidth()) {
            SummaryMetricCard("Total Cards", activeCards.size.toString(), Icons.Rounded.CreditCard, Modifier.weight(1f))
            SummaryMetricCard("Learning", learning.toString(), Icons.Rounded.AutoStories, Modifier.weight(1f))
            SummaryMetricCard("Mastered (21d+)", mastered.toString(), Icons.Rounded.Verified, Modifier.weight(1f))
            SummaryMetricCard("Reviews Logged", reviews.size.toString(), Icons.Rounded.Timeline, Modifier.weight(1f))
        }
        Surface(
            color = MaterialTheme.colorScheme.surface,
            shape = RoundedCornerShape(14.dp),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(modifier = Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Sync & Library Overview", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text("Device ID: ${state.prefs.deviceName} (${state.prefs.deviceId.take(18)}…)", style = MaterialTheme.typography.bodySmall)
                Text("Last Synced: ${state.formatTimestamp(state.prefs.lastSyncedAtMs)}", style = MaterialTheme.typography.bodySmall)
                Text("Local Storage: ${DesktopPaths.appDataRoot.absolutePath}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}

@Composable
private fun DesktopSettingsPane(state: DesktopAppState) {
    var clientId by remember(state.prefs.googleDesktopClientId) { mutableStateOf(state.prefs.googleDesktopClientId) }
    var driveFolder by remember(state.prefs.driveFolderUrl) { mutableStateOf(state.prefs.driveFolderUrl.orEmpty()) }
    var backupsExpanded by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Appearance", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                        DesktopThemeId.entries.take(4).forEach { theme ->
                            FilterChip(selected = state.currentTheme == theme, onClick = { state.setTheme(theme) }, label = { Text(theme.displayName, maxLines = 1) })
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        DesktopThemeId.entries.drop(4).forEach { theme ->
                            FilterChip(selected = state.currentTheme == theme, onClick = { state.setTheme(theme) }, label = { Text(theme.displayName, maxLines = 1) })
                        }
                    }
                }
            }
        }

        item {
            Surface(
                color = MaterialTheme.colorScheme.surface,
                shape = RoundedCornerShape(14.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("Google Drive Backup & Cross-Platform Sync", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        "Connect the same RUSH Google Drive folder used on your Android phone for automatic two-way sync via RUSH/Sync/ and recoverable backups in RUSH/Backups/.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        clientId,
                        { clientId = it },
                        label = { Text("Google Desktop OAuth Client ID (or set RUSH_GOOGLE_DESKTOP_CLIENT_ID)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    OutlinedTextField(
                        driveFolder,
                        { driveFolder = it },
                        label = { Text("Shared Google Drive Folder URL or ID") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(
                            onClick = { state.connectGoogleDrive(clientId, driveFolder) },
                            enabled = !state.isSyncing
                        ) { Text(if (state.prefs.driveFolderId.isNullOrBlank()) "Connect & Sign In" else "Reconnect") }
                        if (!state.prefs.driveFolderId.isNullOrBlank()) {
                            OutlinedButton(onClick = { state.syncWithGoogleDrive(manual = true) }, enabled = !state.isSyncing) { Text("Sync Now") }
                            TextButton(onClick = { state.disconnectGoogleDrive() }) { Text("Disconnect") }
                        }
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Switch(checked = state.prefs.autoSyncEnabled, onCheckedChange = { enabled -> state.updatePrefs { it.copy(autoSyncEnabled = enabled) } })
                        Text("Auto-sync changes in the background")
                    }
                    TextButton(onClick = { backupsExpanded = !backupsExpanded }) {
                        Text(if (backupsExpanded) "Hide Available Backups (${state.availableDriveBackups.size})" else "Show Available Backups (${state.availableDriveBackups.size})")
                    }
                    if (backupsExpanded) {
                        state.availableDriveBackups.forEach { file ->
                            Text("• ${file.name} (${state.formatTimestamp(file.modifiedAtMs)})", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DesktopSyncConflictDialog(
    conflict: DesktopSyncConflict,
    state: DesktopAppState,
    onResolve: (SyncResolutionChoice) -> Unit,
    onDismiss: () -> Unit
) {
    val plan = conflict.plan
    val remoteLabel = when (plan.remoteMeta.platform) {
        SyncDevicePlatform.ANDROID -> "Phone"
        SyncDevicePlatform.WINDOWS -> "Other Desktop"
        SyncDevicePlatform.UNKNOWN -> "Remote"
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Rounded.CompareArrows, contentDescription = null) },
        title = { Text("Which version of your RUSH data would you like to use?") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Both this PC and $remoteLabel (${plan.remoteMeta.deviceName}) modified the same item(s) before syncing. " +
                        if (plan.isRemoteNewer) "The $remoteLabel version appears more recent." else "This PC's version appears more recent."
                )
                Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(10.dp), modifier = Modifier.fillMaxWidth()) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("This PC · ${state.formatTimestamp(plan.localMeta.lastModifiedAt)}", fontWeight = FontWeight.SemiBold)
                        Text("${plan.localDeckCount} decks · ${plan.localCardCount} cards · ${plan.localReviewCount} reviews", style = MaterialTheme.typography.bodySmall)
                        HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
                        Text("$remoteLabel · ${state.formatTimestamp(plan.remoteMeta.lastModifiedAt)}", fontWeight = FontWeight.SemiBold)
                        Text("${plan.remoteDeckCount} decks · ${plan.remoteCardCount} cards · ${plan.remoteReviewCount} reviews", style = MaterialTheme.typography.bodySmall)
                    }
                }
                Text(
                    "A recoverable safety backup will be saved in RUSH/Backups before any replacement.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Button(onClick = { onResolve(SyncResolutionChoice.USE_REMOTE) }, modifier = Modifier.fillMaxWidth()) {
                    Text(if (plan.remoteMeta.platform == SyncDevicePlatform.ANDROID) "Use Phone Version" else "Use Remote Version")
                }
                OutlinedButton(onClick = { onResolve(SyncResolutionChoice.KEEP_LOCAL) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Keep This Device's Version")
                }
                if (plan.nonConflictingLocalChanges > 0 || plan.nonConflictingRemoteChanges > 0) {
                    TextButton(onClick = { onResolve(SyncResolutionChoice.MERGE_NON_CONFLICTING) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Merge Non-Conflicting")
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Decide Later") } }
    )
}

private fun chooseFile(window: ComposeWindow, title: String, mode: Int, extension: String): File? {
    val dialog = FileDialog(window, title, mode)
    dialog.setFilenameFilter { _, name -> name.lowercase().endsWith(".$extension") }
    dialog.isVisible = true
    val dir = dialog.directory ?: return null
    val name = dialog.file ?: return null
    val chosen = File(dir, name)
    return if (mode == FileDialog.SAVE && !chosen.name.lowercase().endsWith(".$extension")) {
        File(dir, "${chosen.name}.$extension")
    } else chosen
}

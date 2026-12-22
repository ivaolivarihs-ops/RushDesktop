package com.rush.flashcards.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.ui.components.DeckCard
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.guide.guideTarget
import com.rush.flashcards.ui.components.RushDialog

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun CategoriesScreen(
    categories: List<CategoryEntity>,
    selectedCategoryDecks: List<DeckWithStats>,
    selectedCategoryId: String?,
    onSelectCategory: (String?) -> Unit,
    onCreateCategory: (String) -> Unit,
    onCreateCategoryWithLevel: ((String, String?, CategoryLevel) -> Unit)? = null,
    onRenameCategory: (String, String) -> Unit,
    onDeleteCategory: (CategoryEntity) -> Unit,
    onOpenDeck: (String) -> Unit,
    onStudyDeck: (String) -> Unit,
    onToggleFavorite: (String, Boolean) -> Unit,
    isMoveModeActive: Boolean = false,
    blockedDeckIds: Set<String> = emptySet(),
    onStartMoveDecks: ((Set<String>) -> Unit)? = null,
    onDeleteDecksBatch: (List<String>) -> Unit = {}
) {
    var showCreate by remember { mutableStateOf(false) }
    var renameTarget by remember { mutableStateOf<CategoryEntity?>(null) }
    var deleteTarget by remember { mutableStateOf<CategoryEntity?>(null) }
    var menuCategoryId by remember { mutableStateOf<String?>(null) }
    var searchInput by remember { mutableStateOf("") }
    var debouncedQuery by remember { mutableStateOf("") }
    var selectedLevelFilter by remember { mutableStateOf<CategoryLevel?>(null) }
    var selectedDeckIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showBulkDeleteDialog by remember { mutableStateOf(false) }
    val categoriesById = remember(categories) { categories.associateBy { it.id } }

    LaunchedEffect(isMoveModeActive, selectedCategoryId) {
        if (isMoveModeActive || selectedCategoryId == null) {
            selectedDeckIds = emptySet()
        }
    }

    LaunchedEffect(searchInput) {
        delay(200)
        debouncedQuery = searchInput.trim()
    }
    val visibleCategories = remember(categories, debouncedQuery, selectedLevelFilter) {
        categories.filter { cat ->
            val levelMatches = selectedLevelFilter == null || cat.level == selectedLevelFilter
            val queryMatches = debouncedQuery.isBlank() || cat.name.contains(debouncedQuery, ignoreCase = true)
            levelMatches && queryMatches
        }
    }
    val isDeckSelectionMode = !isMoveModeActive && selectedCategoryId != null && selectedDeckIds.isNotEmpty()

    Scaffold(
        containerColor = Color.Transparent,
        contentColor = MaterialTheme.colorScheme.onBackground,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            if (!isMoveModeActive) {
                FloatingActionButton(
                    onClick = { showCreate = true }
                ) {
                    Icon(Icons.Rounded.Add, contentDescription = "Add Category")
                }
            }
        }
    ) { padding ->
        Column(modifier = Modifier.fillMaxSize().padding(padding)) {
            if (isDeckSelectionMode) {
                Surface(
                    tonalElevation = 3.dp,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(onClick = { selectedDeckIds = emptySet() }) {
                                Icon(Icons.Rounded.Close, contentDescription = "Cancel Selection")
                            }
                            Text(
                                "${selectedDeckIds.size} selected",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            IconButton(
                                onClick = {
                                    val chosen = selectedDeckIds
                                    selectedDeckIds = emptySet()
                                    onStartMoveDecks?.invoke(chosen)
                                },
                                enabled = onStartMoveDecks != null
                            ) {
                                Icon(Icons.Rounded.DriveFileMove, contentDescription = "Move Selected")
                            }
                            IconButton(onClick = { showBulkDeleteDialog = true }) {
                                Icon(Icons.Rounded.Delete, contentDescription = "Delete Selected", tint = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
            }
            LazyColumn(
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.weight(1f).fillMaxWidth()
            ) {
                if (selectedCategoryId != null) {
                    val activeCat = categories.firstOrNull { it.id == selectedCategoryId }
                    item {
                        OutlinedButton(onClick = { onSelectCategory(null) }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("All Major Categories")
                        }
                        Spacer(Modifier.height(8.dp))
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Text(
                                activeCat?.name ?: "Category",
                                style = MaterialTheme.typography.titleLarge,
                                color = MaterialTheme.colorScheme.onBackground,
                                modifier = Modifier.weight(1f)
                            )
                            if (activeCat != null && !isMoveModeActive) {
                                IconButton(onClick = { renameTarget = activeCat }) {
                                    Icon(
                                        Icons.Rounded.Edit,
                                        contentDescription = "Rename Category",
                                        tint = MaterialTheme.colorScheme.onBackground
                                    )
                                }
                                IconButton(onClick = { deleteTarget = activeCat }) {
                                    Icon(
                                        Icons.Rounded.Delete,
                                        contentDescription = "Delete Category",
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }
                        }
                    }
                    items(selectedCategoryDecks, key = { it.deck.id }) { deck ->
                        val isSelected = deck.deck.id in selectedDeckIds
                        val isBlocked = isMoveModeActive && deck.deck.id in blockedDeckIds
                        DeckCard(
                            item = deck,
                            onOpenDeck = {
                                if (isDeckSelectionMode) {
                                    selectedDeckIds = if (isSelected) selectedDeckIds - deck.deck.id else selectedDeckIds + deck.deck.id
                                } else {
                                    onOpenDeck(deck.deck.id)
                                }
                            },
                            onStudyDeck = { onStudyDeck(deck.deck.id) },
                            onToggleFavorite = { onToggleFavorite(deck.deck.id, deck.deck.isFavorite) },
                            onMoveDeck = if (!isMoveModeActive && onStartMoveDecks != null) {
                                { onStartMoveDecks(setOf(deck.deck.id)) }
                            } else null,
                            isSelectionMode = isDeckSelectionMode,
                            isSelected = isSelected,
                            isMoveBlocked = isBlocked,
                            onLongPress = if (isMoveModeActive) null else {
                                { selectedDeckIds = if (isSelected) selectedDeckIds - deck.deck.id else selectedDeckIds + deck.deck.id }
                            }
                        )
                    }
                } else {
                    item {
                        Column(
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                            modifier = Modifier.guideTarget(GuideTargets.CATEGORIES_SECTION)
                        ) {
                            OutlinedTextField(
                                value = searchInput,
                                onValueChange = { searchInput = it },
                                placeholder = { Text("Search categories...") },
                                leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
                                singleLine = true,
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            )
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                            ) {
                                FilterChip(
                                    selected = selectedLevelFilter == null,
                                    onClick = { selectedLevelFilter = null },
                                    label = { Text("All") }
                                )
                                FilterChip(
                                    selected = selectedLevelFilter == CategoryLevel.PROGRAM,
                                    onClick = { selectedLevelFilter = CategoryLevel.PROGRAM },
                                    label = { Text("Programs") }
                                )
                                FilterChip(
                                    selected = selectedLevelFilter == CategoryLevel.COURSE,
                                    onClick = { selectedLevelFilter = CategoryLevel.COURSE },
                                    label = { Text("Courses") }
                                )
                                FilterChip(
                                    selected = selectedLevelFilter == CategoryLevel.TOPIC,
                                    onClick = { selectedLevelFilter = CategoryLevel.TOPIC },
                                    label = { Text("Topics") }
                                )
                            }
                        }
                    }
                    items(visibleCategories, key = { it.id }) { cat ->
                        val cardShape = RoundedCornerShape(18.dp)
                        val levelLabel = when (cat.level) {
                            CategoryLevel.PROGRAM -> "Program"
                            CategoryLevel.COURSE -> "Course / Subject"
                            CategoryLevel.TOPIC -> "Topic"
                            CategoryLevel.GENERAL -> "Category"
                        }
                        val parentName = cat.parentCategoryId?.let { categoriesById[it]?.name }
                        RushModernCard(
                            shape = cardShape,
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(cardShape)
                                .combinedClickable(
                                    onClick = { onSelectCategory(cat.id) },
                                    onLongClick = { if (!isMoveModeActive) menuCategoryId = cat.id }
                                )
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.padding(start = 16.dp, top = 12.dp, bottom = 12.dp, end = 8.dp).fillMaxWidth()
                            ) {
                                Icon(Icons.Rounded.Folder, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                Spacer(Modifier.width(12.dp))
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        cat.name,
                                        style = MaterialTheme.typography.titleMedium,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = if (!parentName.isNullOrBlank()) "$levelLabel • Under $parentName" else levelLabel,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                if (!isMoveModeActive) {
                                    Box {
                                        IconButton(onClick = { menuCategoryId = cat.id }) {
                                            Icon(
                                                Icons.Rounded.MoreVert,
                                                contentDescription = "Category Options",
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant
                                            )
                                        }
                                        DropdownMenu(
                                            expanded = menuCategoryId == cat.id,
                                            onDismissRequest = { menuCategoryId = null }
                                        ) {
                                            DropdownMenuItem(
                                                text = { Text("Rename Category") },
                                                leadingIcon = { Icon(Icons.Rounded.Edit, contentDescription = null) },
                                                onClick = {
                                                    menuCategoryId = null
                                                    renameTarget = cat
                                                }
                                            )
                                            DropdownMenuItem(
                                                text = { Text("Delete Category", color = MaterialTheme.colorScheme.error) },
                                                leadingIcon = {
                                                    Icon(
                                                        Icons.Rounded.Delete,
                                                        contentDescription = null,
                                                        tint = MaterialTheme.colorScheme.error
                                                    )
                                                },
                                                onClick = {
                                                    menuCategoryId = null
                                                    deleteTarget = cat
                                                }
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showBulkDeleteDialog && selectedDeckIds.isNotEmpty()) {
        RushDialog(
            onDismissRequest = { showBulkDeleteDialog = false },
            title = { Text("Delete ${selectedDeckIds.size} Deck(s)?") },
            text = { Text("Selected decks, their subdecks, and their flashcards will be moved to Trash.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteDecksBatch(selectedDeckIds.toList())
                        selectedDeckIds = emptySet()
                        showBulkDeleteDialog = false
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { showBulkDeleteDialog = false }) { Text("Cancel") } }
        )
    }

    if (showCreate) {
        var name by remember { mutableStateOf("") }
        var selectedLevel by remember { mutableStateOf(CategoryLevel.PROGRAM) }
        var selectedParentId by remember { mutableStateOf<String?>(null) }
        val eligibleParents = remember(categories, selectedLevel) {
            when (selectedLevel) {
                CategoryLevel.COURSE -> categories.filter { it.level == CategoryLevel.PROGRAM }
                CategoryLevel.TOPIC -> categories.filter { it.level == CategoryLevel.COURSE }
                else -> emptyList()
            }
        }
        val cleanName = name.trim()
        val isDuplicate = cleanName.isNotEmpty() && categories.any {
            it.level == selectedLevel &&
                it.parentCategoryId == selectedParentId &&
                it.name.trim().equals(cleanName, ignoreCase = true)
        }
        RushDialog(
            onDismissRequest = { showCreate = false },
            title = { Text("Create Study Category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            CategoryLevel.PROGRAM to "Program",
                            CategoryLevel.COURSE to "Course",
                            CategoryLevel.TOPIC to "Topic",
                            CategoryLevel.GENERAL to "General"
                        ).forEach { (lvl, lbl) ->
                            FilterChip(
                                selected = selectedLevel == lvl,
                                onClick = {
                                    selectedLevel = lvl
                                    selectedParentId = null
                                },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    if (eligibleParents.isNotEmpty()) {
                        Text(
                            text = if (selectedLevel == CategoryLevel.COURSE) "Parent Program (optional)" else "Parent Course / Subject (optional)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(
                            modifier = Modifier.heightIn(max = 120.dp).verticalScroll(rememberScrollState())
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                modifier = Modifier.fillMaxWidth().clickable { selectedParentId = null }
                            ) {
                                RadioButton(selected = selectedParentId == null, onClick = { selectedParentId = null })
                                Text("None")
                            }
                            eligibleParents.forEach { p ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth().clickable { selectedParentId = p.id }
                                ) {
                                    RadioButton(selected = selectedParentId == p.id, onClick = { selectedParentId = p.id })
                                    Text(p.name)
                                }
                            }
                        }
                    }
                    OutlinedTextField(
                        value = name,
                        onValueChange = { name = it },
                        label = { Text("Category Name") },
                        singleLine = true,
                        isError = isDuplicate,
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isDuplicate) {
                        Text(
                            text = "'$cleanName' already exists in this scope.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = cleanName.isNotEmpty() && !isDuplicate,
                    onClick = {
                        if (onCreateCategoryWithLevel != null) {
                            onCreateCategoryWithLevel(cleanName, selectedParentId, selectedLevel)
                        } else {
                            onCreateCategory(cleanName)
                        }
                        showCreate = false
                    }
                ) { Text("Create") }
            },
            dismissButton = { TextButton(onClick = { showCreate = false }) { Text("Cancel") } }
        )
    }

    renameTarget?.let { target ->
        var newName by remember(target) { mutableStateOf(target.name) }
        RushDialog(
            onDismissRequest = { renameTarget = null },
            title = { Text("Rename Category") },
            text = { OutlinedTextField(value = newName, onValueChange = { newName = it }) },
            confirmButton = {
                TextButton(onClick = { onRenameCategory(target.id, newName); renameTarget = null }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renameTarget = null }) { Text("Cancel") } }
        )
    }

    deleteTarget?.let { target ->
        RushDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("Delete Category?") },
            text = {
                Text(
                    "Delete \"${target.name}\"? Your decks, subdecks, flashcards, and review history will NOT be deleted — any decks in this category will remain intact with no category assigned."
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onDeleteCategory(target)
                        deleteTarget = null
                    },
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
                ) {
                    Text("Delete")
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("Cancel") }
            }
        )
    }
}

package com.rush.flashcards.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddCircleOutline
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.shape.RoundedCornerShape
import com.rush.flashcards.data.local.dao.DeckWithStats
import com.rush.flashcards.data.local.entity.CategoryEntity
import com.rush.flashcards.data.local.entity.CategoryLevel
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.guide.guideTarget
import com.rush.flashcards.domain.DeckOrganizer
import com.rush.flashcards.ui.components.RushModernCard
import com.rush.flashcards.ui.components.RushDialog

@Composable
fun CreateScreen(
    allDecks: List<DeckWithStats>,
    categories: List<CategoryEntity>,
    onCreateDeck: (title: String, description: String, categoryId: String?, parentDeckId: String?, isMainDeck: Boolean) -> Unit,
    onCreateCategory: (String) -> Unit,
    onCreateDeckCategorized: ((title: String, description: String, categoryId: String?, parentDeckId: String?, isMainDeck: Boolean, programCategoryId: String?, courseCategoryId: String?, topicCategoryId: String?) -> Unit)? = null,
    onCreateCategoryWithLevel: ((String, String?, CategoryLevel) -> Unit)? = null
) {
    var deckTitle by remember { mutableStateOf("") }
    var deckDesc by remember { mutableStateOf("") }
    var isMainDeck by remember { mutableStateOf(true) }
    var selectedParentId by remember { mutableStateOf<String?>(null) }
    var selectedProgramId by remember { mutableStateOf<String?>(null) }
    var selectedCourseId by remember { mutableStateOf<String?>(null) }
    var selectedTopicId by remember { mutableStateOf<String?>(null) }
    var showNewCatDialog by remember { mutableStateOf(false) }
    val categoriesById = remember(categories) { categories.associateBy { it.id } }

    val allDeckEntities = remember(allDecks) { allDecks.map { it.deck } }
    val mainDecks = allDecks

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
                .guideTarget(GuideTargets.CREATE_MAIN_SECTION)
        ) {
            val chipColors = FilterChipDefaults.filterChipColors(
                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                labelColor = MaterialTheme.colorScheme.onSurface
            )
            Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "New Deck",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = isMainDeck,
                        onClick = { isMainDeck = true; selectedParentId = null },
                        label = { Text("Main Deck") },
                        colors = chipColors
                    )
                    FilterChip(
                        selected = !isMainDeck && selectedParentId != null,
                        onClick = {
                            isMainDeck = false
                            if (selectedParentId == null) selectedParentId = mainDecks.firstOrNull()?.deck?.id
                        },
                        enabled = mainDecks.isNotEmpty(),
                        label = { Text("Subdeck") },
                        colors = chipColors
                    )
                    FilterChip(
                        selected = !isMainDeck && selectedParentId == null,
                        onClick = { isMainDeck = false; selectedParentId = null },
                        label = { Text("Standard") },
                        colors = chipColors
                    )
                }

                if (!isMainDeck && mainDecks.isNotEmpty()) {
                    Text(
                        text = selectedParentId?.let {
                            "Destination: ${DeckOrganizer.buildDeckPathLabel(it, allDeckEntities)}"
                        } ?: "Destination: Top-level",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        FilterChip(
                            selected = selectedParentId == null,
                            onClick = { selectedParentId = null },
                            label = { Text("No Parent") },
                            colors = chipColors
                        )
                        mainDecks.forEach { m ->
                            FilterChip(
                                selected = selectedParentId == m.deck.id,
                                onClick = { selectedParentId = m.deck.id },
                                label = { Text(DeckOrganizer.buildDeckPathLabel(m.deck.id, allDeckEntities)) },
                                colors = chipColors
                            )
                        }
                    }
                }

                OutlinedTextField(
                    value = deckTitle,
                    onValueChange = { deckTitle = it },
                    label = { Text(if (isMainDeck) "Main Deck Title" else "Deck Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = deckDesc,
                    onValueChange = { deckDesc = it },
                    label = { Text("Description (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )

                val programCats = remember(categories) { categories.filter { it.level == CategoryLevel.PROGRAM } }
                val courseCats = remember(categories, selectedProgramId) {
                    categories.filter {
                        it.level == CategoryLevel.COURSE &&
                            (selectedProgramId == null || it.parentCategoryId == null || it.parentCategoryId == selectedProgramId)
                    }
                }
                val topicCats = remember(categories, selectedCourseId) {
                    categories.filter {
                        (it.level == CategoryLevel.TOPIC || it.level == CategoryLevel.GENERAL) &&
                            (selectedCourseId == null || it.parentCategoryId == null || it.parentCategoryId == selectedCourseId)
                    }
                }

                Text(
                    text = "Program",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = selectedProgramId == null,
                        onClick = { selectedProgramId = null },
                        label = { Text("None") },
                        colors = chipColors
                    )
                    programCats.forEach { cat ->
                        FilterChip(
                            selected = selectedProgramId == cat.id,
                            onClick = { selectedProgramId = cat.id },
                            label = { Text(cat.name) },
                            colors = chipColors
                        )
                    }
                }

                Text(
                    text = "Course / Subject",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = selectedCourseId == null,
                        onClick = { selectedCourseId = null },
                        label = { Text("None") },
                        colors = chipColors
                    )
                    courseCats.forEach { cat ->
                        FilterChip(
                            selected = selectedCourseId == cat.id,
                            onClick = {
                                selectedCourseId = cat.id
                                if (selectedProgramId == null && cat.parentCategoryId != null) {
                                    selectedProgramId = cat.parentCategoryId
                                }
                            },
                            label = { Text(cat.name) },
                            colors = chipColors
                        )
                    }
                }

                Text(
                    text = "Topic",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Row(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                ) {
                    FilterChip(
                        selected = selectedTopicId == null,
                        onClick = { selectedTopicId = null },
                        label = { Text("None") },
                        colors = chipColors
                    )
                    topicCats.forEach { cat ->
                        FilterChip(
                            selected = selectedTopicId == cat.id,
                            onClick = {
                                selectedTopicId = cat.id
                                if (selectedCourseId == null && cat.parentCategoryId != null) {
                                    selectedCourseId = cat.parentCategoryId
                                    val parentProg = categoriesById[cat.parentCategoryId]?.parentCategoryId
                                    if (selectedProgramId == null && parentProg != null) {
                                        selectedProgramId = parentProg
                                    }
                                }
                            },
                            label = { Text(cat.name) },
                            colors = chipColors
                        )
                    }
                    AssistChip(
                        onClick = { showNewCatDialog = true },
                        leadingIcon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null, modifier = Modifier.size(16.dp)) },
                        label = { Text("New Category") },
                        colors = AssistChipDefaults.assistChipColors(
                            labelColor = MaterialTheme.colorScheme.onSurface,
                            leadingIconContentColor = MaterialTheme.colorScheme.primary
                        )
                    )
                }

                Button(
                    onClick = {
                        val legacyCatId = selectedTopicId ?: selectedCourseId ?: selectedProgramId
                        if (onCreateDeckCategorized != null) {
                            onCreateDeckCategorized(
                                deckTitle,
                                deckDesc,
                                legacyCatId,
                                selectedParentId,
                                isMainDeck,
                                selectedProgramId,
                                selectedCourseId,
                                selectedTopicId
                            )
                        } else {
                            onCreateDeck(deckTitle, deckDesc, legacyCatId, selectedParentId, isMainDeck)
                        }
                        deckTitle = ""
                        deckDesc = ""
                    },
                    enabled = deckTitle.isNotBlank(),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth().heightIn(min = 46.dp)
                ) {
                    Icon(Icons.Rounded.AddCircleOutline, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Create")
                }
            }
        }
    }

    if (showNewCatDialog) {
        var catName by remember { mutableStateOf("") }
        var catLevel by remember { mutableStateOf(CategoryLevel.PROGRAM) }
        val parentForNew = when (catLevel) {
            CategoryLevel.COURSE -> selectedProgramId
            CategoryLevel.TOPIC -> selectedCourseId
            else -> null
        }
        RushDialog(
            onDismissRequest = { showNewCatDialog = false },
            title = { Text("New Study Category") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
                    ) {
                        listOf(
                            CategoryLevel.PROGRAM to "Program",
                            CategoryLevel.COURSE to "Course",
                            CategoryLevel.TOPIC to "Topic"
                        ).forEach { (lvl, lbl) ->
                            FilterChip(
                                selected = catLevel == lvl,
                                onClick = { catLevel = lvl },
                                label = { Text(lbl) }
                            )
                        }
                    }
                    OutlinedTextField(
                        value = catName,
                        onValueChange = { catName = it },
                        label = { Text("Category Name") },
                        singleLine = true
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val trimmed = catName.trim()
                        if (onCreateCategoryWithLevel != null) {
                            onCreateCategoryWithLevel(trimmed, parentForNew, catLevel)
                        } else {
                            onCreateCategory(trimmed)
                        }
                        showNewCatDialog = false
                    },
                    enabled = catName.isNotBlank()
                ) { Text("Create") }
            },
            dismissButton = {
                TextButton(onClick = { showNewCatDialog = false }) { Text("Cancel") }
            }
        )
    }
}

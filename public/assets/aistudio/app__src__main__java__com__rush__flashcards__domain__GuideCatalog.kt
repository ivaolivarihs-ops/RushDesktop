package com.rush.flashcards.domain

import com.rush.flashcards.ui.navigation.RushRoutes

/**
 * Organized categories for the interactive Guidelines hub inside Settings.
 */
enum class GuideCategory(val displayName: String) {
    GETTING_STARTED("Getting Started"),
    STUDYING("Studying"),
    ASSESSMENT_INSIGHTS("Assessment & Insights"),
    NOTES_MEDIA("Notes & Media"),
    DATA_SYNC("Data & Sync")
}

/**
 * Active UI element target identifiers registered via `Modifier.guideTarget(...)`.
 * Registration is a complete no-op whenever no interactive guide is active or another target is focused.
 */
object GuideTargets {
    // Global chrome (MainActivity)
    const val TOP_MENU = "top_menu"
    const val TOP_SYNC_STATUS = "top_sync_status"
    const val TOP_UNDO = "top_undo"
    const val TOP_REDO = "top_redo"
    const val TOP_SEARCH = "top_search"

    // Navigation Drawer destinations (MainActivity)
    const val DRAWER_HOME = "drawer_home"
    const val DRAWER_CATEGORIES = "drawer_categories"
    const val DRAWER_HISTORY = "drawer_history"
    const val DRAWER_IMPORT = "drawer_import"
    const val DRAWER_CREATE = "drawer_create"
    const val DRAWER_EXPORT = "drawer_export"
    const val DRAWER_SETTINGS = "drawer_settings"

    val globalTargets: Set<String> = setOf(
        TOP_MENU,
        TOP_SYNC_STATUS,
        TOP_UNDO,
        TOP_REDO,
        TOP_SEARCH
    )

    val drawerTargets: Set<String> = setOf(
        DRAWER_HOME,
        DRAWER_CATEGORIES,
        DRAWER_HISTORY,
        DRAWER_IMPORT,
        DRAWER_CREATE,
        DRAWER_EXPORT,
        DRAWER_SETTINGS
    )

    // Home screen
    const val HOME_HEATMAP = "home_heatmap"
    const val HOME_DIAGNOSTIC_CARD = "home_diagnostic_card"
    const val HOME_IMPORT_BTN = "home_import_btn"
    const val HOME_CREATE_BTN = "home_create_btn"
    const val HOME_EXPORT_BTN = "home_export_btn"
    const val HOME_DECKS_GRID = "home_decks_grid"

    // Create screen
    const val CREATE_MAIN_SECTION = "create_main_section"

    // Categories screen
    const val CATEGORIES_SECTION = "categories_section"

    // Deck Detail screen
    const val DECK_NOTES_BTN = "deck_notes_btn"
    const val DECK_FORMAT_SELECTOR = "deck_format_selector"
    const val DECK_STUDY_MODE = "deck_study_mode"

    // Reviewer screen
    const val REVIEWER_TIMER_BTN = "reviewer_timer_btn"
    const val REVIEWER_CONTROLS = "reviewer_controls"

    // Deck Notes screen
    const val NOTES_ADD_BTN = "notes_add_btn"
    const val NOTES_MORE_MENU = "notes_more_menu"

    // Diagnostic intro
    const val DIAGNOSTIC_INTRO_CARD = "diagnostic_intro_card"

    // Statistics / Learning History
    const val STATS_CATEGORICAL_SECTION = "stats_categorical_section"
    const val STATS_CATEGORY_TABS = "stats_category_tabs"

    // Import & Export screens
    const val IMPORT_SOURCE_TABS = "import_source_tabs"
    const val EXPORT_SECTION = "export_section"

    // Settings screen
    const val SETTINGS_DRIVE_CARD = "settings_drive_card"

    fun drawerTargetFor(route: String?): String? = when {
        route == null -> null
        GuideCatalog.matchesRouteTemplate(route, RushRoutes.HOME) -> DRAWER_HOME
        GuideCatalog.matchesRouteTemplate(route, RushRoutes.CATEGORIES) -> DRAWER_CATEGORIES
        GuideCatalog.matchesRouteTemplate(route, RushRoutes.HISTORY) -> DRAWER_HISTORY
        GuideCatalog.matchesRouteTemplate(route, RushRoutes.IMPORT) -> DRAWER_IMPORT
        GuideCatalog.matchesRouteTemplate(route, RushRoutes.CREATE) -> DRAWER_CREATE
        GuideCatalog.matchesRouteTemplate(route, RushRoutes.EXPORT) -> DRAWER_EXPORT
        GuideCatalog.matchesRouteTemplate(route, RushRoutes.SETTINGS) -> DRAWER_SETTINGS
        else -> null
    }
}

/**
 * Defines a single step inside an interactive feature walkthrough.
 *
 * @param matchRoutes Route templates where this step's target is valid (defaults to `setOf(route)`).
 * @param autoAdvanceOnRoutes Exact route templates that auto-advance this step when the user navigates there.
 */
data class GuideStep(
    val id: String,
    val title: String,
    val instruction: String,
    val route: String,
    val matchRoutes: Set<String> = setOf(route),
    val targetId: String? = null,
    val allowInteraction: Boolean = false,
    val autoAdvanceOnRoutes: Set<String> = emptySet(),
    val fallbackHint: String? = null
)

/**
 * Complete definition of one major-feature interactive guide.
 */
data class GuideDefinition(
    val id: String,
    val title: String,
    val summary: String,
    val learns: String,
    val intro: String,
    val category: GuideCategory,
    val startRoute: String,
    val steps: List<GuideStep>
)

/**
 * Pure catalog, route-matching, label, and completion-persistence helpers for the 9 major RUSH guides.
 * Preserves existing guide IDs where matched so earned completion checkmarks remain intact without DB migration.
 */
object GuideCatalog {
    const val COMPLETED_GUIDES_SETTING_KEY = "completed_guides_csv"

    val REVIEWER_ROUTES: Set<String> = setOf(
        RushRoutes.REVIEWER,
        RushRoutes.REVIEW_MAIN_DECK,
        RushRoutes.REVIEW_CRAM
    )

    val RECALL_REVIEWER_ROUTES: Set<String> = setOf(
        RushRoutes.REVIEWER,
        RushRoutes.REVIEW_MAIN_DECK
    )

    val guides: List<GuideDefinition> = listOf(
        GuideDefinition(
            id = "home_deck_org",
            title = "Home & Deck Organization",
            summary = "Navigate decks, counters, selection, reordering, and search.",
            learns = "Deck counters, zero-shift selection, drag reorder, Move Mode, and Search.",
            intro = "Learn how to browse, select, move, and find your decks on Home.",
            category = GuideCategory.GETTING_STARTED,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "home_grid",
                    title = "Deck Cards & Counters",
                    instruction = "Each deck shows New, Learning, and Review counts. Long-press a deck to select it without resizing, or hold and drag to reorder.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    fallbackHint = "Create or import a deck first to see deck cards here, then tap Next."
                ),
                GuideStep(
                    id = "home_move",
                    title = "Selection & Move Mode",
                    instruction = "When decks are selected, use the floating top bar to Move or Delete multiple decks at once without shifting the grid.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    fallbackHint = "Long-press any deck whenever you want to multi-select or move it."
                ),
                GuideStep(
                    id = "home_search",
                    title = "Global Search",
                    instruction = "Tap Search anytime to locate decks, subdecks, or specific flashcards instantly.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_SEARCH
                ),
                GuideStep(
                    id = "home_undo_redo",
                    title = "Undo & Redo Deck Changes",
                    instruction = "Made an accidental move, edit, or delete? Use Undo and Redo in the top bar to revert safely.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_UNDO
                )
            )
        ),
        GuideDefinition(
            id = "create_decks_cards",
            title = "Creating Decks & Cards",
            summary = "Build folders, subdecks, Basic, Cloze, and MCQ cards.",
            learns = "Main vs Subdecks, category assignment, highlight-to-cloze, and Swap.",
            intro = "Learn how to create structured decks and rich flashcards.",
            category = GuideCategory.GETTING_STARTED,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "create_from_home",
                    title = "Tap Create on Home",
                    instruction = "Start right from Home — tap Create to add a new deck or folder.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_CREATE_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.CREATE)
                ),
                GuideStep(
                    id = "create_types",
                    title = "Choose Deck Type & Categories",
                    instruction = "Pick Main Deck (folder), Subdeck, or Standard deck. Optionally assign a Program, Course, and Topic before creating.",
                    route = RushRoutes.CREATE,
                    targetId = GuideTargets.CREATE_MAIN_SECTION
                ),
                GuideStep(
                    id = "create_cloze",
                    title = "Adding Cards Inside a Deck",
                    instruction = "Open any deck to add Basic, Cloze, or Multiple Choice cards. Highlight text and tap Cloze for {{c1::blanks}}, use **bold**/*italic*/__underline__, or Swap Front & Back.",
                    route = RushRoutes.CREATE,
                    targetId = null
                )
            )
        ),
        GuideDefinition(
            id = "categories_move",
            title = "Categories",
            summary = "Organize decks with Program → Course → Topic tiers.",
            learns = "Searching, tier filters, and creating subject hierarchies for Statistics.",
            intro = "Keep subjects structured so progress tracking stays accurate.",
            category = GuideCategory.GETTING_STARTED,
            startRoute = RushRoutes.CATEGORIES,
            steps = listOf(
                GuideStep(
                    id = "cat_overview",
                    title = "Search & Filter Tiers",
                    instruction = "Filter by All, Programs, Courses, or Topics here to browse your subject hierarchy.",
                    route = RushRoutes.CATEGORIES,
                    targetId = GuideTargets.CATEGORIES_SECTION,
                    fallbackHint = "Return to All Major Categories to search and filter tiers."
                ),
                GuideStep(
                    id = "cat_add",
                    title = "Build Your Hierarchy",
                    instruction = "Tap the + button to add Programs, Courses, and Topics. Assign them when creating or editing decks so Statistics tracks each subject cleanly.",
                    route = RushRoutes.CATEGORIES,
                    targetId = null
                )
            )
        ),
        GuideDefinition(
            id = "study_modes",
            title = "Studying: Flashcards, MCQ, Recall & Cram",
            summary = "Run Recall (FSRS) or Cram with built-in card timers.",
            learns = "Format selector, FSRS ratings, Cram scoring, single-button timer, and card Undo.",
            intro = "Master the complete RUSH study flow from deck setup to card review.",
            category = GuideCategory.STUDYING,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "study_open_deck",
                    title = "Open a Deck",
                    instruction = "Tap any deck card on Home to open its study options and card list.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.DECK_DETAIL),
                    fallbackHint = "Create a deck with cards first, or tap Next to review the study options."
                ),
                GuideStep(
                    id = "study_format",
                    title = "Choose Flashcards or MCQ",
                    instruction = "Select Flashcards (Basic/Cloze) or Multiple Choice first — due counts update separately for each format.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = GuideTargets.DECK_FORMAT_SELECTOR,
                    fallbackHint = "Open a deck with cards to choose Flashcards or Multiple Choice."
                ),
                GuideStep(
                    id = "study_mode",
                    title = "Start Recall or Cram",
                    instruction = "Recall schedules future reviews with FSRS. Cram lets you practice freely by difficulty and scores Right, Wrong, and Skipped.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = GuideTargets.DECK_STUDY_MODE,
                    fallbackHint = "Pick Recall for spaced repetition or Cram for rapid practice."
                ),
                GuideStep(
                    id = "study_ratings",
                    title = "Reveal & Rate Cards",
                    instruction = "In Recall, tap Show Answer, then rate Again, Hard, Good, or Easy. FSRS calculates your next review interval automatically.",
                    route = RushRoutes.REVIEWER,
                    matchRoutes = RECALL_REVIEWER_ROUTES,
                    targetId = GuideTargets.REVIEWER_CONTROLS,
                    allowInteraction = true,
                    fallbackHint = "Start a Recall session to reveal an answer and rate it with FSRS."
                ),
                GuideStep(
                    id = "study_timer",
                    title = "Card Timer & Previous Card",
                    instruction = "Tap the timer button to toggle on/off, or long-press it to set independent Flashcard (15s) and MCQ (40s) durations. Tap the top-bar Undo arrow to revisit your previous card.",
                    route = RushRoutes.REVIEWER,
                    matchRoutes = REVIEWER_ROUTES,
                    targetId = GuideTargets.REVIEWER_TIMER_BTN,
                    fallbackHint = "Inside Recall or Cram, tap the timer to toggle or long-press to adjust duration."
                )
            )
        ),
        GuideDefinition(
            id = "weekly_diagnostic",
            title = "Smart Weekly Diagnostic",
            summary = "Measure weekly readiness and spot weak categories.",
            learns = "45/30/25 question mix, isolated 60s timer, and Results weakness tags.",
            intro = "See how RUSH identifies your weakest topics without affecting FSRS.",
            category = GuideCategory.ASSESSMENT_INSIGHTS,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "diag_card",
                    title = "Open the Weekly Diagnostic",
                    instruction = "When due, this card highlights with a red edge. Tap it to start your diagnostic or view your latest results.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DIAGNOSTIC_CARD,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(
                        RushRoutes.DIAGNOSTIC_INTRO,
                        RushRoutes.DIAGNOSTIC_RESULTS
                    )
                ),
                GuideStep(
                    id = "diag_mix",
                    title = "Adaptive Question Mix",
                    instruction = "Selects up to 20 Multiple Choice cards: 45% Difficult, 30% Moderate, and 25% Never Taken — without changing normal FSRS schedules.",
                    route = RushRoutes.DIAGNOSTIC_INTRO,
                    matchRoutes = setOf(RushRoutes.DIAGNOSTIC_INTRO, RushRoutes.DIAGNOSTIC_RESULTS),
                    targetId = GuideTargets.DIAGNOSTIC_INTRO_CARD,
                    fallbackHint = "Completed diagnostics display your latest results here until next week."
                ),
                GuideStep(
                    id = "diag_results",
                    title = "60s Timer & Weak Categories",
                    instruction = "Each question uses an isolated 60-second timer. After finishing, Results highlight weak categories and let you tag uncategorized cards.",
                    route = RushRoutes.DIAGNOSTIC_INTRO,
                    matchRoutes = setOf(RushRoutes.DIAGNOSTIC_INTRO, RushRoutes.DIAGNOSTIC_RESULTS),
                    targetId = null
                )
            )
        ),
        GuideDefinition(
            id = "stats_progress",
            title = "Statistics & Learning Progress",
            summary = "Track study activity, Programs, Courses, and deck health.",
            learns = "Programs vs Courses tabs, drill-down without double-counting, and sorting.",
            intro = "Learn how to open Statistics and read your categorical progress.",
            category = GuideCategory.ASSESSMENT_INSIGHTS,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "stats_from_home",
                    title = "Open Study Activity",
                    instruction = "Tap the Study Activity heading on Home to open Statistics and your learning progress directly.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_HEATMAP,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.HISTORY)
                ),
                GuideStep(
                    id = "stats_tabs",
                    title = "Programs & Courses Tabs",
                    instruction = "Switch between Programs and Courses. Tap any tile to drill down to its Courses and direct Decks without double-counting.",
                    route = RushRoutes.HISTORY,
                    targetId = GuideTargets.STATS_CATEGORY_TABS
                ),
                GuideStep(
                    id = "stats_cards",
                    title = "Sort Progress",
                    instruction = "Use the sort arrow beside Categorical Learning Progress to surface your lowest- or highest-progress areas first.",
                    route = RushRoutes.HISTORY,
                    targetId = GuideTargets.STATS_CATEGORICAL_SECTION
                )
            )
        ),
        GuideDefinition(
            id = "deck_notes",
            title = "Deck Notes & Documents",
            summary = "Attach study notes, DOCX files, and inline PDFs to decks.",
            learns = "Book icon access, Add Note / Upload File, and read-only protection.",
            intro = "Keep offline study notes and handouts organized inside each deck.",
            category = GuideCategory.NOTES_MEDIA,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "notes_pick_deck",
                    title = "Open Any Deck",
                    instruction = "Tap a deck on Home to access its attached offline notes and files.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.DECK_DETAIL),
                    fallbackHint = "Create a deck first, or tap Next to review the Notes controls."
                ),
                GuideStep(
                    id = "notes_entry",
                    title = "Open Deck Notes",
                    instruction = "Tap the Book icon below the ⋮ menu to open offline notes for this deck.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = GuideTargets.DECK_NOTES_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.DECK_NOTES),
                    fallbackHint = "Inside any deck, tap the Book icon below the ⋮ menu."
                ),
                GuideStep(
                    id = "notes_add",
                    title = "Create Notes & Upload Files",
                    instruction = "Tap Add Note for rich text, tables, and images, or Upload File to attach PDF, DOC, or DOCX documents.",
                    route = RushRoutes.DECK_NOTES,
                    targetId = GuideTargets.NOTES_ADD_BTN,
                    fallbackHint = "Inside Deck Notes, use Add Note or Upload File at the top."
                ),
                GuideStep(
                    id = "notes_edit",
                    title = "Read-Only Protection",
                    instruction = "Notes open read-only so you never edit by accident. Inside a note, tap ⋮ → Edit when you are ready to write.",
                    route = RushRoutes.DECK_NOTES,
                    targetId = GuideTargets.NOTES_MORE_MENU,
                    fallbackHint = "Open any note from the list to find its top-right ⋮ → Edit menu."
                )
            )
        ),
        GuideDefinition(
            id = "import_export",
            title = "Import & Export",
            summary = "Move decks via Quizlet, .rush, .apkg, or text paste.",
            learns = "Import sources, category/duplicate prompts, and full .rush archives.",
            intro = "Bring decks into RUSH or export complete backups with media and progress.",
            category = GuideCategory.DATA_SYNC,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "imp_from_home",
                    title = "Tap Import on Home",
                    instruction = "Start right from Home — tap Import to bring decks in from Quizlet, .rush, .apkg, or pasted text.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_IMPORT_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.IMPORT)
                ),
                GuideStep(
                    id = "imp_sources",
                    title = "Choose an Import Source",
                    instruction = "Select Quizlet (single link, folder, or bulk), File (.rush, .apkg, .apkj), or Text paste.",
                    route = RushRoutes.IMPORT,
                    targetId = GuideTargets.IMPORT_SOURCE_TABS
                ),
                GuideStep(
                    id = "imp_apkg",
                    title = "Categories & Duplicate Safety",
                    instruction = "When importing an .apkg with categories, RUSH asks whether to include or skip them, and flags duplicate notes safely.",
                    route = RushRoutes.IMPORT,
                    targetId = null
                ),
                GuideStep(
                    id = "exp_from_home",
                    title = "Tap Export on Home",
                    instruction = "Back on Home, tap Export whenever you want to save or share decks as archives.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_EXPORT_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.EXPORT)
                ),
                GuideStep(
                    id = "exp_rush",
                    title = "Export Archives",
                    instruction = "Choose .rush to keep decks, images, categories, notes, attachments, and optional FSRS/Cram progress in a single file.",
                    route = RushRoutes.EXPORT,
                    targetId = GuideTargets.EXPORT_SECTION
                )
            )
        ),
        GuideDefinition(
            id = "drive_sync",
            title = "Google Drive Sync & Backup",
            summary = "Set up rolling sync and manual backup snapshots safely.",
            learns = "RUSH/Sync vs RUSH/Backups folders, cloud status icon, and restore modes.",
            intro = "Connect your Google Drive folder and understand sync versus backups.",
            category = GuideCategory.DATA_SYNC,
            startRoute = RushRoutes.SETTINGS,
            steps = listOf(
                GuideStep(
                    id = "drive_connect",
                    title = "Connect Google Drive",
                    instruction = "Tap Show Drive to expand this section and paste your Drive folder link. RUSH separates auto-sync (RUSH/Sync) from manual backups (RUSH/Backups).",
                    route = RushRoutes.SETTINGS,
                    targetId = GuideTargets.SETTINGS_DRIVE_CARD,
                    fallbackHint = "Scroll to Google Drive Backup & Sync in Settings to connect your folder."
                ),
                GuideStep(
                    id = "drive_status",
                    title = "Top-Bar Sync Indicator",
                    instruction = "Tap the cloud icon in the top bar anytime to inspect sync state, pull remote changes, or confirm uploads.",
                    route = RushRoutes.SETTINGS,
                    matchRoutes = setOf(RushRoutes.SETTINGS, RushRoutes.HOME),
                    targetId = GuideTargets.TOP_SYNC_STATUS
                ),
                GuideStep(
                    id = "drive_restore",
                    title = "Safe Restore & Mass Import",
                    instruction = "Expand Available Backups inside Google Drive to browse snapshots. Manual backups never overwrite auto-sync — choose Merge or Restore & Replace when recovering.",
                    route = RushRoutes.SETTINGS,
                    targetId = GuideTargets.SETTINGS_DRIVE_CARD
                )
            )
        )
    )

    fun groupedByCategory(): List<Pair<GuideCategory, List<GuideDefinition>>> =
        GuideCategory.entries.mapNotNull { category ->
            val items = guides.filter { it.category == category }
            if (items.isEmpty()) null else category to items
        }

    fun findById(guideId: String): GuideDefinition? =
        guides.firstOrNull { it.id == guideId }

    fun displayNameForRoute(route: String?): String = when {
        route == null -> "App"
        matchesRouteTemplate(route, RushRoutes.HOME) -> "Home"
        matchesRouteTemplate(route, RushRoutes.ALL_DECKS) -> "Decks"
        matchesRouteTemplate(route, RushRoutes.CATEGORIES) -> "Categories"
        matchesRouteTemplate(route, RushRoutes.FAVORITES) -> "Favorites"
        matchesRouteTemplate(route, RushRoutes.RECENTLY_STUDIED) -> "Recent Activity"
        matchesRouteTemplate(route, RushRoutes.HISTORY) -> "Stats"
        matchesRouteTemplate(route, RushRoutes.IMPORT) -> "Import"
        matchesRouteTemplate(route, RushRoutes.CREATE) -> "Create"
        matchesRouteTemplate(route, RushRoutes.EXPORT) -> "Export"
        matchesRouteTemplate(route, RushRoutes.TRASH) -> "Trash"
        matchesRouteTemplate(route, RushRoutes.SETTINGS) -> "Settings"
        matchesRouteTemplate(route, RushRoutes.SEARCH) -> "Search"
        matchesRouteTemplate(route, RushRoutes.DECK_DETAIL) -> "Deck"
        matchesRouteTemplate(route, RushRoutes.DECK_NOTES) -> "Deck Notes"
        matchesRouteTemplate(route, RushRoutes.DIAGNOSTIC_INTRO) -> "Diagnostic"
        matchesRouteTemplate(route, RushRoutes.DIAGNOSTIC_SESSION) -> "Diagnostic"
        matchesRouteTemplate(route, RushRoutes.DIAGNOSTIC_RESULTS) -> "Diagnostic Results"
        REVIEWER_ROUTES.any { matchesRouteTemplate(route, it) } -> "Reviewer"
        else -> "RUSH"
    }

    /**
     * Exact segment-by-segment route template comparison (ignoring query parameters) so
     * `"deck/{deckId}/notes"` never falsely matches `"deck/{deckId}"`.
     */
    fun matchesRouteTemplate(actualRoute: String?, template: String): Boolean {
        if (actualRoute.isNullOrBlank()) return false
        val actualSegments = actualRoute.substringBefore('?').trim('/').split('/').filter { it.isNotEmpty() }
        val templateSegments = template.substringBefore('?').trim('/').split('/').filter { it.isNotEmpty() }
        if (actualSegments.size != templateSegments.size) return false
        return actualSegments.indices.all { idx ->
            val actual = actualSegments[idx]
            val expected = templateSegments[idx]
            actual == expected || (expected.startsWith('{') && expected.endsWith('}'))
        }
    }

    fun matchesStepRoute(actualRoute: String?, step: GuideStep): Boolean =
        step.matchRoutes.any { template -> matchesRouteTemplate(actualRoute, template) }

    fun parseCompletedIds(rawValue: String?): Set<String> {
        if (rawValue.isNullOrBlank()) return emptySet()
        val validIds = guides.map { it.id }.toSet()
        return rawValue
            .split(',')
            .map { it.trim() }
            .filter { it.isNotEmpty() && it in validIds }
            .toSet()
    }

    fun encodeCompletedIds(ids: Set<String>): String =
        ids.filter { it.isNotBlank() }.sorted().joinToString(",")

    fun markCompleted(current: Set<String>, guideId: String): Set<String> =
        if (findById(guideId) != null) current + guideId else current
}

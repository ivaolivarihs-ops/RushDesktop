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

    val globalTargets: Set<String> = setOf(
        TOP_MENU,
        TOP_SYNC_STATUS,
        TOP_UNDO,
        TOP_REDO,
        TOP_SEARCH
    )

    // Home screen
    const val HOME_HEATMAP = "home_heatmap"
    const val HOME_DIAGNOSTIC_CARD = "home_diagnostic_card"
    const val HOME_CREATE_BTN = "home_create_btn"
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
}

/**
 * Defines a single step inside an interactive walkthrough.
 *
 * @param matchRoutes Route templates where this step's target is valid (defaults to `setOf(route)`).
 * @param autoAdvanceOnRoutes Exact base route templates that auto-advance this step when the user navigates there.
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
 * Complete definition of one interactive feature guide.
 */
data class GuideDefinition(
    val id: String,
    val title: String,
    val summary: String,
    val learns: String,
    val category: GuideCategory,
    val startRoute: String,
    val steps: List<GuideStep>
)

/**
 * Pure catalog, route-matching, and completion-persistence helpers for all 11 interactive RUSH guides.
 * Stores completed guide IDs in `app_settings` using a compact CSV key (no DB migration needed).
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
            summary = "Navigate decks, counters, favorites, and multi-select.",
            learns = "Long-press selection, bulk Move/Delete, drag reorder, and card counters.",
            category = GuideCategory.GETTING_STARTED,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "home_menu",
                    title = "Navigation Menu",
                    instruction = "Tap Menu to open Home, Decks, Categories, Favorites, Recent Activity, Stats, Import, Create, Export, Trash, or Settings.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_MENU
                ),
                GuideStep(
                    id = "home_grid",
                    title = "Deck Cards & Selection",
                    instruction = "Cards show New / Learning / Review counts. Long-press any deck to select it without resizing, or hold and drag to reorder.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    fallbackHint = "Create or import a deck first to see it here, then tap Next."
                ),
                GuideStep(
                    id = "home_actions",
                    title = "Quick Actions",
                    instruction = "Use Import, Create, or Export on Home to add or back up decks. Tap Create now to jump straight in, or tap Next.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_CREATE_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.CREATE)
                ),
                GuideStep(
                    id = "home_search",
                    title = "Global Search",
                    instruction = "Tap Search anytime to find decks, subdecks, or flashcards instantly.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_SEARCH
                )
            )
        ),
        GuideDefinition(
            id = "create_decks_cards",
            title = "Creating Decks, Subdecks & Cards",
            summary = "Create folders, decks, Cloze blanks, and Multiple Choice.",
            learns = "Main vs Subdecks, 3-tier categories, highlight-to-cloze, and Swap.",
            category = GuideCategory.GETTING_STARTED,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "create_open",
                    title = "Open Create",
                    instruction = "Tap Create to add a new Main Deck, Subdeck, or Standard deck.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_CREATE_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.CREATE)
                ),
                GuideStep(
                    id = "create_types",
                    title = "Deck Type & Categories",
                    instruction = "Choose Main Deck (folder), Subdeck, or Standard deck, then optionally assign a Program, Course, and Topic.",
                    route = RushRoutes.CREATE,
                    targetId = GuideTargets.CREATE_MAIN_SECTION
                ),
                GuideStep(
                    id = "create_cloze",
                    title = "Adding Cards Inside a Deck",
                    instruction = "After creating or opening a deck, add Basic, Cloze, or Multiple Choice cards. Highlight text and tap Cloze for {{c1::blanks}}, use **bold**/*italic*/__underline__, or Swap Front & Back.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = null,
                    fallbackHint = "Card editing lives inside each Deck Detail screen, not on Create."
                )
            )
        ),
        GuideDefinition(
            id = "categories_move",
            title = "3-Tier Categories & Move Mode",
            summary = "Organize Program → Course → Topic and move items safely.",
            learns = "Filtering category tiers, adding categories, and Move Mode.",
            category = GuideCategory.GETTING_STARTED,
            startRoute = RushRoutes.CATEGORIES,
            steps = listOf(
                GuideStep(
                    id = "cat_overview",
                    title = "Category Search & Tiers",
                    instruction = "Filter by All, Programs, Courses, or Topics here, and tap + to build your subject hierarchy for Statistics.",
                    route = RushRoutes.CATEGORIES,
                    targetId = GuideTargets.CATEGORIES_SECTION,
                    fallbackHint = "Return to All Major Categories to search and filter category tiers."
                ),
                GuideStep(
                    id = "cat_move",
                    title = "Interactive Move Mode",
                    instruction = "Long-press decks on Home (or open a deck's ⋮ menu) and choose Move to drop them into any Main Deck.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    fallbackHint = "Once you have decks, long-press one and tap Move."
                ),
                GuideStep(
                    id = "cat_undo",
                    title = "Instant Undo / Redo",
                    instruction = "Moved or edited the wrong item? Tap Undo or Redo in the top bar to revert safely.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_UNDO
                )
            )
        ),
        GuideDefinition(
            id = "study_modes",
            title = "Recall & Cram Study Modes",
            summary = "Pick Flashcards or MCQ and study with Recall or Cram.",
            learns = "Format selector, FSRS Recall vs Cram scoring, and Undo navigation.",
            category = GuideCategory.STUDYING,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "study_open_deck",
                    title = "Open a Deck",
                    instruction = "Tap a deck on Home to open its study options and card list.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.DECK_DETAIL),
                    fallbackHint = "Create a deck with cards first, or tap Next to review the controls."
                ),
                GuideStep(
                    id = "study_format",
                    title = "Choose Format",
                    instruction = "Pick Flashcards (Basic/Cloze) or Multiple Choice first — card counts update separately.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = GuideTargets.DECK_FORMAT_SELECTOR,
                    fallbackHint = "Open a deck with cards to see the Flashcards and Multiple Choice selector."
                ),
                GuideStep(
                    id = "study_mode",
                    title = "Launch Recall or Cram",
                    instruction = "Recall schedules reviews with FSRS. Cram lets you practice by difficulty and tracks Right, Wrong, and Skipped.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = GuideTargets.DECK_STUDY_MODE,
                    fallbackHint = "Pick Recall for spaced repetition or Cram for rapid practice."
                ),
                GuideStep(
                    id = "study_prev_next",
                    title = "Revisit Previous Cards",
                    instruction = "While studying, tap the top-bar Undo arrow to step back to earlier cards without losing progress.",
                    route = RushRoutes.REVIEWER,
                    matchRoutes = REVIEWER_ROUTES,
                    targetId = GuideTargets.TOP_UNDO,
                    fallbackHint = "Start a Recall or Cram session to use the top-bar Undo arrow to step back."
                )
            )
        ),
        GuideDefinition(
            id = "timer_controls",
            title = "Study Timer Controls",
            summary = "Toggle and edit timers directly on the study screen.",
            learns = "Tap on/off, long-press duration menu, independent modes, and pop alert.",
            category = GuideCategory.STUDYING,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "timer_tap",
                    title = "Tap to Enable or Disable",
                    instruction = "Inside Recall or Cram, tap the timer button right on the card screen to turn it on or off without erasing your saved duration.",
                    route = RushRoutes.REVIEWER,
                    matchRoutes = REVIEWER_ROUTES,
                    targetId = GuideTargets.REVIEWER_TIMER_BTN,
                    fallbackHint = "Open any deck and start Recall or Cram to edit the timer right on the card screen."
                ),
                GuideStep(
                    id = "timer_longpress",
                    title = "Long-Press for Duration",
                    instruction = "Long-press that same timer button to pick a preset, enter a custom time (1–600s), or restore the default.",
                    route = RushRoutes.REVIEWER,
                    matchRoutes = REVIEWER_ROUTES,
                    targetId = GuideTargets.REVIEWER_TIMER_BTN,
                    fallbackHint = "When time reaches 0, the red edge border and pop sound trigger together."
                ),
                GuideStep(
                    id = "timer_independent",
                    title = "Independent Mode Timers",
                    instruction = "Flashcards (default 15s) and Multiple Choice (default 40s) save separate durations right from the reviewer — no Settings trip needed.",
                    route = RushRoutes.REVIEWER,
                    matchRoutes = REVIEWER_ROUTES,
                    targetId = null
                )
            )
        ),
        GuideDefinition(
            id = "fsrs_controls",
            title = "FSRS Scheduling & Review Controls",
            summary = "Understand ratings, intervals, and safe Undo/Redo.",
            learns = "Again/Hard/Good/Easy scheduling, reversing a rating, and edit history.",
            category = GuideCategory.STUDYING,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "fsrs_ratings",
                    title = "Reveal & Rate Honestly",
                    instruction = "In Recall, tap Show Answer, then rate Again, Hard, Good, or Easy. FSRS schedules your next review from memory stability.",
                    route = RushRoutes.REVIEWER,
                    matchRoutes = RECALL_REVIEWER_ROUTES,
                    targetId = GuideTargets.REVIEWER_CONTROLS,
                    allowInteraction = true,
                    fallbackHint = "Open a deck in Recall mode to reveal an answer and rate it with FSRS."
                ),
                GuideStep(
                    id = "fsrs_reverse",
                    title = "Undo a Card Rating",
                    instruction = "Picked the wrong rating? While studying, tap the Undo arrow in the top bar to step back and re-rate that card.",
                    route = RushRoutes.REVIEWER,
                    matchRoutes = REVIEWER_ROUTES,
                    targetId = GuideTargets.TOP_UNDO,
                    fallbackHint = "Inside any study session, the top-bar Undo arrow lets you revisit your previous card."
                ),
                GuideStep(
                    id = "fsrs_redo",
                    title = "Global Undo & Redo",
                    instruction = "Outside the reviewer, Undo and Redo cover deck/card edits, favorites, moves, deletes, and category updates.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_REDO
                )
            )
        ),
        GuideDefinition(
            id = "weekly_diagnostic",
            title = "Smart Weekly Diagnostic",
            summary = "Spot weak categories automatically each week.",
            learns = "45/30/25 question mix, 60s timer, weakness labels, and recommendations.",
            category = GuideCategory.ASSESSMENT_INSIGHTS,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "diag_card",
                    title = "Weekly Diagnostic Card",
                    instruction = "When due, this card highlights with a red alert edge. Tap it to open your diagnostic or latest results.",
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
                    title = "Smart Question Mix",
                    instruction = "Picks up to 20 Multiple Choice cards: 45% Difficult, 30% Moderate, and 25% Never Taken — without altering FSRS schedules.",
                    route = RushRoutes.DIAGNOSTIC_INTRO,
                    matchRoutes = setOf(RushRoutes.DIAGNOSTIC_INTRO, RushRoutes.DIAGNOSTIC_RESULTS),
                    targetId = GuideTargets.DIAGNOSTIC_INTRO_CARD,
                    fallbackHint = "If you already completed this week's diagnostic, results appear here until the next cycle."
                ),
                GuideStep(
                    id = "diag_results",
                    title = "60s Timer & Weaknesses",
                    instruction = "Each question uses an isolated 60s timer. After finishing, Results highlight weak categories and let you tag uncategorized cards.",
                    route = RushRoutes.DIAGNOSTIC_INTRO,
                    matchRoutes = setOf(RushRoutes.DIAGNOSTIC_INTRO, RushRoutes.DIAGNOSTIC_RESULTS),
                    targetId = null
                )
            )
        ),
        GuideDefinition(
            id = "stats_progress",
            title = "Statistics & Categorical Progress",
            summary = "Read heatmaps, Programs/Courses tabs, and deck health.",
            learns = "Activity heatmap, Program → Course → Deck drill-down, and sorting.",
            category = GuideCategory.ASSESSMENT_INSIGHTS,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "stats_heatmap",
                    title = "Open Full Statistics",
                    instruction = "Tap the Study Activity title here on Home anytime to jump straight into Statistics.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_HEATMAP,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.HISTORY)
                ),
                GuideStep(
                    id = "stats_tabs",
                    title = "Programs & Courses Tabs",
                    instruction = "Switch between Programs and Courses. Tap a tile to drill down to its Courses and direct Decks without double-counting.",
                    route = RushRoutes.HISTORY,
                    targetId = GuideTargets.STATS_CATEGORY_TABS
                ),
                GuideStep(
                    id = "stats_cards",
                    title = "Categorical Progress & Sorting",
                    instruction = "Use the sort arrow beside Categorical Learning Progress to jump to your lowest- or highest-progress areas first.",
                    route = RushRoutes.HISTORY,
                    targetId = GuideTargets.STATS_CATEGORICAL_SECTION
                )
            )
        ),
        GuideDefinition(
            id = "deck_notes",
            title = "Deck Notes & Document Viewer",
            summary = "Attach study notes, DOCX files, and view PDFs inline.",
            learns = "Book icon access, read-only vs Edit mode, rich blocks, and PDF viewer.",
            category = GuideCategory.NOTES_MEDIA,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "notes_pick_deck",
                    title = "Open Any Deck",
                    instruction = "Tap a deck on Home first to access the offline notes attached to it.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    allowInteraction = true,
                    autoAdvanceOnRoutes = setOf(RushRoutes.DECK_DETAIL),
                    fallbackHint = "Create a deck first, or tap Next to review the Notes controls."
                ),
                GuideStep(
                    id = "notes_entry",
                    title = "Open Deck Notes",
                    instruction = "Tap the Book icon below the ⋮ menu to view or create offline notes for this deck.",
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
                    instruction = "Notes open read-only so you never edit by accident. Inside a note, tap ⋮ → Edit to start writing.",
                    route = RushRoutes.DECK_NOTES,
                    targetId = GuideTargets.NOTES_MORE_MENU,
                    fallbackHint = "Open any note from the list to see its top-right ⋮ → Edit menu."
                )
            )
        ),
        GuideDefinition(
            id = "import_export",
            title = "Import & Export (.rush, .apkg, Quizlet)",
            summary = "Move decks in or out with full media and progress intact.",
            learns = "Quizlet links/folders, bulk paste, .apkg categories, and native .rush.",
            category = GuideCategory.DATA_SYNC,
            startRoute = RushRoutes.IMPORT,
            steps = listOf(
                GuideStep(
                    id = "imp_sources",
                    title = "Choose an Import Source",
                    instruction = "Pick Quizlet (single, folder, or bulk links), File (.rush, .apkg, .apkj), or Text paste.",
                    route = RushRoutes.IMPORT,
                    targetId = GuideTargets.IMPORT_SOURCE_TABS
                ),
                GuideStep(
                    id = "imp_apkg",
                    title = "Category & Duplicate Handling",
                    instruction = "When an .apkg includes categories, RUSH asks whether to include or skip them, and flags duplicate notes safely.",
                    route = RushRoutes.IMPORT,
                    targetId = null
                ),
                GuideStep(
                    id = "exp_rush",
                    title = "Export Native .rush Archives",
                    instruction = "Choose .rush to keep cards, images, categories, notes, attachments, and optional FSRS/Cram progress in one file.",
                    route = RushRoutes.EXPORT,
                    targetId = GuideTargets.EXPORT_SECTION
                )
            )
        ),
        GuideDefinition(
            id = "drive_sync",
            title = "Google Drive Sync & Backups",
            summary = "Understand rolling sync vs manual backup snapshots.",
            learns = "RUSH/Sync vs RUSH/Backups folders, status icon, and safe restoring.",
            category = GuideCategory.DATA_SYNC,
            startRoute = RushRoutes.SETTINGS,
            steps = listOf(
                GuideStep(
                    id = "drive_connect",
                    title = "Connect Google Drive",
                    instruction = "Paste your folder link here. RUSH separates rolling auto-sync (RUSH/Sync) from manual backups (RUSH/Backups).",
                    route = RushRoutes.SETTINGS,
                    targetId = GuideTargets.SETTINGS_DRIVE_CARD,
                    fallbackHint = "Scroll to Google Drive Backup & Sync in Settings to connect your folder."
                ),
                GuideStep(
                    id = "drive_status",
                    title = "Top-Bar Sync Indicator",
                    instruction = "Tap the cloud icon anytime to inspect sync state, pull remote updates, or confirm your latest upload.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_SYNC_STATUS
                ),
                GuideStep(
                    id = "drive_restore",
                    title = "Restore or Mass Import",
                    instruction = "Manual backups never overwrite auto-sync. Choose Merge or Restore & Replace when recovering a snapshot.",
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

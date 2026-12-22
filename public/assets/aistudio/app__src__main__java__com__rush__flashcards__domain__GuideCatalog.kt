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
 * Well-known UI element target identifiers registered via `Modifier.guideTarget(...)`.
 * Registration is a no-op whenever no interactive guide is active.
 */
object GuideTargets {
    // Global chrome (MainActivity)
    const val TOP_MENU = "top_menu"
    const val TOP_SYNC_STATUS = "top_sync_status"
    const val TOP_UNDO = "top_undo"
    const val TOP_REDO = "top_redo"
    const val TOP_SEARCH = "top_search"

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
    const val DECK_MORE_MENU = "deck_more_menu"

    // Reviewer screen
    const val REVIEWER_TIMER_BTN = "reviewer_timer_btn"
    const val REVIEWER_CARD_AREA = "reviewer_card_area"
    const val REVIEWER_CONTROLS = "reviewer_controls"

    // Deck Notes screen
    const val NOTES_ADD_BTN = "notes_add_btn"
    const val NOTES_ATTACH_BTN = "notes_attach_btn"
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
    const val SETTINGS_TIMER_CARD = "settings_timer_card"
    const val SETTINGS_DRIVE_CARD = "settings_drive_card"
}

/**
 * Defines a single step inside an interactive walkthrough.
 */
data class GuideStep(
    val id: String,
    val title: String,
    val instruction: String,
    val route: String,
    val targetId: String? = null,
    val allowInteraction: Boolean = false,
    val autoAdvanceOnRoute: String? = null,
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
 * Pure catalog and completion-persistence helpers for all 11 interactive RUSH guides.
 * Stores completed guide IDs in `app_settings` using a compact CSV key (no DB migration needed).
 */
object GuideCatalog {
    const val COMPLETED_GUIDES_SETTING_KEY = "completed_guides_csv"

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
                    instruction = "Tap Menu to jump between Home, Decks, Categories, Stats, Import, Create, Export, Trash, and Settings.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_MENU
                ),
                GuideStep(
                    id = "home_grid",
                    title = "Deck Grid & Counters",
                    instruction = "Each card shows New / Learning / Review counts. Long-press any deck to select it without resizing, or drag after holding to reorder.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    fallbackHint = "Create or import a deck first to see it here, then tap Next."
                ),
                GuideStep(
                    id = "home_actions",
                    title = "Quick Actions",
                    instruction = "Use Import, Create, or Export right below Favorites to add or back up decks fast.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_CREATE_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoute = RushRoutes.CREATE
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
            summary = "Create folders, cards, Cloze blanks, and Multiple Choice.",
            learns = "Main vs Subdecks, highlight-to-cloze, formatting, and Front/Back swap.",
            category = GuideCategory.GETTING_STARTED,
            startRoute = RushRoutes.HOME,
            steps = listOf(
                GuideStep(
                    id = "create_open",
                    title = "Open Create",
                    instruction = "Tap Create to add a new Main Deck, Subdeck, or flashcard.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_CREATE_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoute = RushRoutes.CREATE
                ),
                GuideStep(
                    id = "create_types",
                    title = "Deck & Card Options",
                    instruction = "Main Decks act as folders for Subdecks. Pick Basic, Cloze, or Multiple Choice when adding cards.",
                    route = RushRoutes.CREATE,
                    targetId = GuideTargets.CREATE_MAIN_SECTION
                ),
                GuideStep(
                    id = "create_cloze",
                    title = "Highlight-to-Cloze & Formatting",
                    instruction = "In the card editor, highlight any phrase and tap Cloze to wrap it as {{c1::text}}. Use **bold**, *italic*, __underline__, or tap Swap to flip Front and Back.",
                    route = RushRoutes.CREATE,
                    targetId = null
                )
            )
        ),
        GuideDefinition(
            id = "categories_move",
            title = "3-Tier Categories & Move Mode",
            summary = "Organize Program → Course → Topic and move items safely.",
            learns = "Creating category tiers, assigning decks, and interactive Move Mode.",
            category = GuideCategory.GETTING_STARTED,
            startRoute = RushRoutes.CATEGORIES,
            steps = listOf(
                GuideStep(
                    id = "cat_overview",
                    title = "Category Hierarchy",
                    instruction = "Build Programs, Courses, and Topics here so Statistics tracks progress cleanly by subject.",
                    route = RushRoutes.CATEGORIES,
                    targetId = GuideTargets.CATEGORIES_SECTION
                ),
                GuideStep(
                    id = "cat_move",
                    title = "Interactive Move Mode",
                    instruction = "Long-press decks on Home (or use a deck's ⋮ menu) and choose Move to navigate and drop them into any Main Deck.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DECKS_GRID,
                    fallbackHint = "Once you have decks, long-press one and tap the Move icon."
                ),
                GuideStep(
                    id = "cat_undo",
                    title = "Instant Undo / Redo",
                    instruction = "Made a mistake moving or editing? Use Undo and Redo in the top bar to revert safely.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_UNDO
                )
            )
        ),
        GuideDefinition(
            id = "study_modes",
            title = "Recall & Cram Study Modes",
            summary = "Pick Flashcards or MCQ and study with Recall or Cram.",
            learns = "Format selector, FSRS Recall vs Cram scoring, and Previous/Next review.",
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
                    autoAdvanceOnRoute = RushRoutes.DECK_DETAIL,
                    fallbackHint = "Create a deck with cards first, or tap Next to review the controls."
                ),
                GuideStep(
                    id = "study_format",
                    title = "Choose Format",
                    instruction = "Pick Flashcards (Basic/Cloze) or Multiple Choice first — counts update separately for each format.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = GuideTargets.DECK_FORMAT_SELECTOR,
                    fallbackHint = "Open a deck to see the Flashcards and Multiple Choice selector."
                ),
                GuideStep(
                    id = "study_mode",
                    title = "Launch Recall or Cram",
                    instruction = "Recall schedules reviews with FSRS. Cram lets you practice freely by difficulty and tracks Right, Wrong, and Skipped.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = GuideTargets.DECK_STUDY_MODE,
                    fallbackHint = "Choose Recall for spaced repetition or Cram for rapid practice."
                ),
                GuideStep(
                    id = "study_prev_next",
                    title = "Reversible Navigation",
                    instruction = "While studying, use Previous/Next (or the top-bar Undo arrow) to revisit earlier cards without losing progress.",
                    route = RushRoutes.REVIEWER,
                    targetId = GuideTargets.TOP_UNDO
                )
            )
        ),
        GuideDefinition(
            id = "timer_controls",
            title = "Reviewer Timer Controls",
            summary = "Use the single timer button without extra clutter.",
            learns = "Tap on/off, long-press duration menu, independent modes, and pop alert.",
            category = GuideCategory.STUDYING,
            startRoute = RushRoutes.SETTINGS,
            steps = listOf(
                GuideStep(
                    id = "timer_settings",
                    title = "Independent Mode Timers",
                    instruction = "Flashcards (default 15s) and Multiple Choice (default 40s) store separate timer settings. Disabling never erases your saved duration.",
                    route = RushRoutes.SETTINGS,
                    targetId = GuideTargets.SETTINGS_TIMER_CARD,
                    fallbackHint = "Scroll to Study Timers in Settings to adjust Flashcards and MCQ independently."
                ),
                GuideStep(
                    id = "timer_tap",
                    title = "Tap to Enable or Disable",
                    instruction = "Inside any study session, normal-tap the timer button to turn it on or off while keeping your saved seconds.",
                    route = RushRoutes.REVIEWER,
                    targetId = GuideTargets.REVIEWER_TIMER_BTN,
                    fallbackHint = "Start a Recall or Cram session to see the single timer chip at the top."
                ),
                GuideStep(
                    id = "timer_longpress",
                    title = "Long-Press for Duration",
                    instruction = "Long-press that same timer button to pick a preset, enter a custom duration (1–600s), or restore the default.",
                    route = RushRoutes.REVIEWER,
                    targetId = GuideTargets.REVIEWER_TIMER_BTN,
                    fallbackHint = "When time hits 0, the red border pops together with the pop sound."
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
                    title = "Rate Every Card Honestly",
                    instruction = "In Recall, rate Again (relearn soon), Hard, Good, or Easy. FSRS calculates the next interval based on your memory stability.",
                    route = RushRoutes.REVIEWER,
                    targetId = GuideTargets.REVIEWER_CONTROLS,
                    fallbackHint = "Open a deck in Recall mode to see the 4 FSRS rating buttons after revealing an answer."
                ),
                GuideStep(
                    id = "fsrs_reverse",
                    title = "Undo a Card Rating",
                    instruction = "Tapped the wrong rating? Use the Undo arrow in the top bar while studying to step back and update that card.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_UNDO
                ),
                GuideStep(
                    id = "fsrs_redo",
                    title = "Global Redo",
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
                    instruction = "When due, this card shows a red edge alert without changing your theme. Tap it to check your weakest areas.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_DIAGNOSTIC_CARD,
                    allowInteraction = true,
                    autoAdvanceOnRoute = RushRoutes.DIAGNOSTIC_INTRO
                ),
                GuideStep(
                    id = "diag_mix",
                    title = "Smart Question Mix",
                    instruction = "It picks up to 20 Multiple Choice cards: 45% Difficult, 30% Moderate, and 25% Never Taken — without altering FSRS schedules.",
                    route = RushRoutes.DIAGNOSTIC_INTRO,
                    targetId = GuideTargets.DIAGNOSTIC_INTRO_CARD
                ),
                GuideStep(
                    id = "diag_results",
                    title = "60s Timer & Weaknesses",
                    instruction = "Each question has an isolated 60-second timer. After finishing, Results highlight weak categories and let you tag uncategorized cards.",
                    route = RushRoutes.DIAGNOSTIC_INTRO,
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
                    title = "Study Activity Heatmap",
                    instruction = "Tap the Study Activity title on Home anytime to jump straight into full Statistics.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.HOME_HEATMAP,
                    allowInteraction = true,
                    autoAdvanceOnRoute = RushRoutes.HISTORY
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
                    id = "notes_entry",
                    title = "Open Deck Notes",
                    instruction = "Open any deck and tap the Book icon below the ⋮ menu to view or create offline notes attached to that deck.",
                    route = RushRoutes.DECK_DETAIL,
                    targetId = GuideTargets.DECK_NOTES_BTN,
                    allowInteraction = true,
                    autoAdvanceOnRoute = RushRoutes.DECK_NOTES,
                    fallbackHint = "Open any deck first to see the Book icon below its ⋮ menu."
                ),
                GuideStep(
                    id = "notes_add",
                    title = "Create Notes & Attach Files",
                    instruction = "Use Add Note for rich text, tables, and images, or attach PDF/DOC/DOCX files. DOCX imports into editable blocks while keeping the original file.",
                    route = RushRoutes.DECK_NOTES,
                    targetId = GuideTargets.NOTES_ADD_BTN,
                    fallbackHint = "Inside Deck Notes, tap Add Note or the paperclip icon to attach documents."
                ),
                GuideStep(
                    id = "notes_edit",
                    title = "Read-Only Protection",
                    instruction = "Notes open read-only so you never edit by accident while reading. Open ⋮ → Edit to start writing.",
                    route = RushRoutes.DECK_NOTES,
                    targetId = GuideTargets.NOTES_MORE_MENU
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
                    instruction = "Import Quizlet sets or folders, paste delimited text/CSV, or pick a .rush, .apkg, or .apkj file.",
                    route = RushRoutes.IMPORT,
                    targetId = GuideTargets.IMPORT_SOURCE_TABS
                ),
                GuideStep(
                    id = "imp_apkg",
                    title = "Category & Duplicate Handling",
                    instruction = "When an .apkg includes categories, RUSH asks whether to include or skip them. Duplicate notes and cards are detected safely.",
                    route = RushRoutes.IMPORT,
                    targetId = null
                ),
                GuideStep(
                    id = "exp_rush",
                    title = "Export Native .rush Archives",
                    instruction = "Use Export to create a single self-contained .rush file keeping cards, images, categories, notes, attachments, and FSRS/Cram progress.",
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
                    instruction = "Sign in and pick a folder here. RUSH separates rolling auto-sync (RUSH/Sync) from manual backups (RUSH/Backups).",
                    route = RushRoutes.SETTINGS,
                    targetId = GuideTargets.SETTINGS_DRIVE_CARD,
                    fallbackHint = "Scroll to Google Drive Backup & Sync in Settings to connect your account."
                ),
                GuideStep(
                    id = "drive_status",
                    title = "Top-Bar Sync Indicator",
                    instruction = "Tap the cloud icon anytime to inspect sync state, pull remote updates, or confirm your latest backup uploaded safely.",
                    route = RushRoutes.HOME,
                    targetId = GuideTargets.TOP_SYNC_STATUS
                ),
                GuideStep(
                    id = "drive_restore",
                    title = "Restore or Mass Import",
                    instruction = "Manual backup snapshots never overwrite auto-sync. You can choose Merge or Restore & Replace when recovering a backup.",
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

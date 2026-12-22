# ARCHITECTURE.md — RUSH Android App (`com.rush.flashcards`)

## 1. Active Project Structure
The Gradle project (`settings.gradle.kts` -> `include(":app")`) builds solely from `:app` (using root `build.gradle.kts`, `gradle.properties`, `gradle/libs.versions.toml`, and `gradle/wrapper/gradle-wrapper.properties`; `gradlew`, `gradlew.bat`, `gradle-wrapper.jar`, `app/debug.keystore`, and `.github/` workflows are not present in the workspace):
```text
app/
├── build.gradle.kts                  # Android application module (compileSdk 35, minSdk 26, targetSdk 35)
└── src/
    ├── main/
    │   ├── AndroidManifest.xml       # RushApplication, MainActivity, 7 theme-matched <activity-alias> launcher icons, FileProvider (${applicationId}.fileprovider)
    │   ├── java/com/rush/flashcards/
    │   │   ├── RushApplication.kt    # Manual singleton graph (Database, ImageStorage, Repository, DriveCoordinator)
    │   │   ├── MainActivity.kt       # Single-Activity Compose host, ModalNavigationDrawer (Rounded icons), NavHost, Undo/Redo & Move UI
    │   │   ├── data/
    │   │   │   ├── backup/           # ApkjFormat.kt, ApkjBackupManager.kt (Native .rush ZIP v4 + SHA-256 manifest, v1-v3/.apkj/.rushfile compat)
    │   │   │   ├── drive/            # GoogleDriveApiClient, AuthHelper, BackupCoordinator (staged RUSH/Sync + RUSH/Backups), LinkParser, Models, RushSyncMetadata
    │   │   │   ├── export/           # ApkgPackageManager.kt (.rush/.apkg routing + anki2/anki21b), DeckExporter.kt (.rush/.apkg/CSV/TSV/TXT)
    │   │       │   ├── importer/         # QuizletImporter.kt, BulkImporter.kt, NoteDocumentParser.kt (DOCX/DOC/PDF)
    │   │       │   ├── local/            # RushDatabase.kt (v15), CardImageStorage.kt, NoteAttachmentStorage.kt, dao/* (incl. SyncRecordStateDao), entity/* (incl. SyncRecordStateEntity)
    │   │       │   └── repository/       # RushRepository.kt (Room transactions, flows, tracked mutations, undo/redo, Cram/Diagnostic, notes, cross-platform sync helpers)
    │   │       ├── domain/
    │   │       │   ├── CrossPlatformSyncEngine.kt # Pure-Kotlin 3-way sync, delta builder/applier, conflict planner, media SHA-256 dedup
    │   │       │   ├── AnalyticsEngine.kt        # Dashboard, heatmap, retention & per-deck mastery calculations
    │   │       │   ├── CardTypeDetector.kt       # Automatic & manual BASIC / CLOZE / MULTIPLE_CHOICE, resolveEffectiveCardType & filter matching
    │   │       │   ├── ClozeParser.kt            # {{c1::answer::hint}} parser and prompt/reveal formatter
    │   │       │   ├── DeckOrganizer.kt          # Hierarchy paths, sorting, filtered study queues, mode stats, cycle detection
    │   │       │   ├── DestinationIndex.kt       # Precomputed DestinationSearchIndex for fast move filtering
    │   │       │   ├── DiagnosticEngine.kt       # Weighted 45/30/25 MCQ diagnostic selection, OfflineCategoryClassifier, MIN_CATEGORY_SAMPLE=3 & timestamp timer
    │   │       │   ├── FsrsScheduler.kt          # FSRS spaced-repetition interval/stability/difficulty engine
    │   │       │   ├── InteractiveMoveSession.kt # Active String-ID move state & InteractiveMoveValidator
    │   │       │   ├── StudyEventHook.kt         # Extension hook interface for study lifecycle events
    │   │       │   ├── UndoRedoManager.kt        # @Serializable undo/redo stack, grouped edits, recursion guard & JSON helpers
    │   │       │   └── util/RushJson.kt          # Shared Kotlinx Serialization Json codec singletons (ignoreUnknown, defaults, coerced, lenient, pretty)
    │   │       └── ui/
    │   │           ├── RushViewModel.kt          # Central AndroidViewModel exposing active StateFlows (dead full-table flows removed), Undo/Redo, Diagnostic, Deck Notes & UI actions
    │   │           ├── navigation/RushRoutes.kt  # Route constants & argument builders (including ?cardType=, deck notes & diagnostic routes)
    │   │           ├── screens/                  # 18 Compose screens (Home, DeckDetail, DeckNotesScreen, Reviewer with shared ReviewerTopChrome & full MCQ reveal, DiagnosticIntro/Assessment/Results, Import, etc.)
    │   │           ├── components/               # CardEditorDialog, DeckCard, NoteComponents (sampled images, byte-bounded PdfRenderer LruCache, 44dp toolbar targets), RushDialog (opaque RushDialog, RushAdaptiveButtonRow, RushOrganizerDialog, RushProgressTile), RushSurface (cached APKG badge bitmap, low-RAM sheen guard), RushIcons, etc.
    │   │           └── theme/                    # Color.kt, Theme.kt (7 themes + LocalRushEffectiveFontScale), RushThemePreferences.kt (synchronous cold-start theme cache), RushLauncherIconManager.kt (dynamic activity-alias switching)
    │   │   ├── assets/rush_apkg_icon.webp    # Dedicated RUSH APKG export/import icon asset
    │   │   └── res/                          # Vector XML <adaptive-icon> sets (foreground/background/monochrome per theme), ic_rush_file_icon.xml, legacy mipmaps, 7 in-app icons (ic_rush_icon_*.png), themes.xml, file_paths.xml
    └── test/java/com/rush/flashcards/        # 24 JVM unit test files in source tree (incl. ThemeTest, DiagnosticEngineTest & DeckNotesAndApkgTest)
```
*Note:* Root directories `main/`, `test/`, `RUSH/`, `RUSH-Android/`, `RUSH-Flashcards/`, `rush_manual_move_feature/`, `rush_move_mode_system/`, root `AnalyticsEngine.kt`, `rush_move_mode.patch`, and `.zip` archives are historical snapshots/artifacts not included in Gradle compilation. *(Note: Implementation details below reflect static code inspection; build/test execution was not run in this environment.)*

---

## 2. Database Schema (`RushDatabase`, Version 15) & Migrations
Database file: `rush_flashcards.db`. Type converters in `Converters.kt` map enums (`DeckSourceType`, `CardStatus`, `ReviewRating`, `CramDifficulty`, `StudyMode`, `CardType`, `ActivityType`, `DiagnosticAssessmentStatus`, `DiagnosticClassification`, `CategoryLevel`, `CramSessionStatus`, `CramEvaluation`) to `String` (with `StudyCardFilter` also defined in `Converters.kt` for study-format filtering: `FLASHCARDS`, `MCQ`).

### Entities & Relationships
1. **`categories` (`CategoryEntity`)**: `id` (PK), `name`, `parentCategoryId` (nullable self-ref), `level` (`PROGRAM`/`COURSE`/`TOPIC`/`GENERAL`), `description`, `colorHex`, `sortOrder`, `createdAt`, `updatedAt`, `deletedAt`.
2. **`decks` (`DeckEntity`)**: `id` (PK), `title`, `description`, `categoryId` (FK -> `categories.id` `SET_NULL`), `programCategoryId` (indexed), `courseCategoryId` (indexed), `topicCategoryId` (indexed), `parentDeckId` (indexed nullable self-ref), `isMainDeck`, `coverIcon`, `sourceType` (`LOCAL`/`QUIZLET`/`BACKUP`), `sourceUrl`, `isPinned`, `isFavorite`, `isArchived`, `sortOrder`, `activityClearedAt`, `createdAt`, `updatedAt`, `lastStudiedAt`, `deletedAt`.
3. **`cards` (`CardEntity`)**: `id` (PK), `deckId` (FK -> `decks.id` `CASCADE`), `front`, `back`, `notes`, `categoryId` (FK -> `categories.id` `SET_NULL`), `cardType` (`BASIC`/`CLOZE`/`MULTIPLE_CHOICE`), `typeMetadataJson` (JSON envelope for `manualOverride` and `McqMetadata`), `isFavorite`, `cramDifficulty` (`NONE`/`EASY`/`MODERATE`/`DIFFICULT`), `cramReviewCount`, `lastCramStudiedAt`, `status` (`NEW`/`LEARNING`/`REVIEW`/`RELEARNING`), `difficulty`, `stability`, `intervalDays`, `previousIntervalDays`, `learningStepIndex`, `reviewCount`, `correctCount`, `lapses`, `lastReviewedAt`, `dueAt`, `sortOrder`, `createdAt`, `updatedAt`, `deletedAt`.
4. **`card_images` (`CardImageEntity`)**: `id` (PK), `cardId` (FK -> `cards.id` `CASCADE`), `side` (`FRONT`/`BACK`), `fileName` (stored via `CardImageStorage`), `mimeType`, `sortOrder`, `createdAt`.
5. **`review_history` (`ReviewHistoryEntity`)**: `id` (PK), `cardId` (FK -> `cards.id` `CASCADE`), `deckId` (FK -> `decks.id` `CASCADE`), `rating` (`AGAIN`/`HARD`/`GOOD`/`EASY`), `previousIntervalDays`, `newIntervalDays`, `dueAt`, `difficultyAfter`, `stabilityAfter`, `reviewedAt`, `sessionId`, `durationMs`, `reviewType`, `schedulerVersion`, `parameterSetId`, `deletedAt`.
6. **`app_settings` (`AppSettingsEntity`)**: `key` (PK), `value` (`theme_mode`, `text_scale`, `timer_flashcard_enabled`, `timer_flashcard_seconds`, `timer_mcq_enabled`, `timer_mcq_seconds`, `diagnostic_last_completed_at`, Drive sync keys).
7. **`activity_logs` (`ActivityLogEntity`)**: `id` (PK), `type` (`ActivityType`), `itemName`, `deckId`, `deckPath`, `details`, `timestamp`.
8. **`diagnostic_assessments` (`DiagnosticAssessmentEntity`)**: `id` (PK), `startedAt`, `completedAt`, `status` (`IN_PROGRESS`/`COMPLETED`/`ABANDONED`), `currentQuestionIndex`, `totalQuestions`, `correctCount`, `incorrectCount`, `unansweredCount`, `accuracyPercent`, `difficultCount`, `moderateCount`, `neverTakenCount`, `discoveredCategorizedCount`, `discoveredUncategorizedCount`, `totalDurationMs`, `updatedAt`.
9. **`diagnostic_question_results` (`DiagnosticQuestionResultEntity`)**: `id` (PK), `assessmentId` (FK -> `diagnostic_assessments.id` `CASCADE`), `orderIndex`, `cardId`, `sourceDeckId`, `sourceDeckTitleSnapshot`, `questionTextSnapshot`, `choicesJsonSnapshot`, `correctAnswerSnapshot`, `rationaleSnapshot`, `selectedAnswer`, `isCorrect`, `isUnanswered`, `responseTimeMs`, `classificationSnapshot`, `categoryIdSnapshot`, `categoryNameSnapshot`, `wasPreviouslyAttempted`, `previousDiagnosticAppearances`, `wasAutoCategorized`, `needsManualCategorization`, `questionStartedAt`, `questionDeadlineAt`, `answeredAt`.
10. **`deck_notes` (`DeckNoteEntity`)**: `id` (PK), `deckId` (FK -> `decks.id` `CASCADE`), `title`, `contentJson` (`NoteRichDocument` serialized blocks: headings, paragraphs, lists, tables, images, documents), `plainTextPreview`, `contentHash` (canonical SHA-256 deduplication key), `sortOrder`, `createdAt`, `updatedAt`, `deletedAt`.
11. **`cram_sessions` (`CramSessionEntity`)** & **`cram_question_states` (`CramQuestionStateEntity`)**: Persistent Flashcard & MCQ Cram session state (`cardFilterKey`, score counters, queue order JSON) and per-card question states (`UNIQUE(sessionId, cardId)`, `selectedChoiceLabel`, `isRationaleRevealed`, `evaluation`, `isSkipped`).
12. **`fsrs_parameter_sets` (`FsrsParameterSetEntity`)**: Versioned FSRS-6 parameter sets (`default_fsrs6_v1`).
13. **`sync_record_state` (`SyncRecordStateEntity`)**: Cross-platform 3-way sync baseline ledger with composite PK `(entityType, entityId)`, `updatedAt`, `deletedAt`, `contentHash`, `lastSyncedAt`.

### Registered DAOs on `RushDatabase`
`CategoryDao`, `DeckDao`, `CardDao`, `CardImageDao`, `ReviewHistoryDao`, `SettingsDao`, `ActivityLogDao`, `DiagnosticDao`, `NoteDao`, `CramSessionDao`, `FsrsParameterSetDao`, `SyncRecordStateDao`.

### Migration Chain (`MIGRATION_2_3` -> `MIGRATION_14_15`)
- **`2 -> 3`**: Adds `decks.parentDeckId` (indexed) and `decks.isMainDeck`.
- **`3 -> 4`**: Adds `cards.cramDifficulty` (indexed).
- **`4 -> 5`**: Adds `cards.cramReviewCount` and `cards.lastCramStudiedAt`.
- **`5 -> 6`**: Adds `decks.sortOrder` and `decks.activityClearedAt`.
- **`6 -> 7`**: Creates `activity_logs` table.
- **`7 -> 8`**: Adds composite indexes (`index_cards_deck_deleted_sort`, `index_cards_deleted_status_due`, `index_history_deleted_reviewed`, `index_categories_deleted_name`) and cleans up legacy `"Uncategorized"` category rows.
- **`8 -> 9`**: Adds `cards.categoryId` (FK `SET_NULL`), `cards.cardType` (default `'BASIC'`), `cards.typeMetadataJson`, and indexes `index_cards_categoryId`, `index_cards_cardType`, `index_cards_category_deleted`, `index_categories_parentCategoryId`.
- **`9 -> 10`**: Safely ensures `categories.parentCategoryId` exists via `PRAGMA table_info(categories)`, creates `diagnostic_assessments` and `diagnostic_question_results` with indexes and `CASCADE` on `assessmentId`.
- **`10 -> 11`**: Creates `deck_notes` table with foreign key `CASCADE` on `decks.id` and indexes (`index_deck_notes_deckId`, `index_deck_notes_deckId_deletedAt`, `index_deck_notes_contentHash`).
- **`11 -> 12`**: Creates `cram_sessions` and `cram_question_states` with `UNIQUE(sessionId, cardId)` and `CASCADE` foreign keys.
- **`12 -> 13`**: Adds `reviewType`, `schedulerVersion`, and `parameterSetId` columns to `review_history`, creates `fsrs_parameter_sets`, and seeds `default_fsrs6_v1`.
- **`13 -> 14`**: Adds `categories.level` (default `'GENERAL'`), `decks.{programCategoryId, courseCategoryId, topicCategoryId}` with indexes, and `cram_question_states.isSkipped` (default `0`).
- **`14 -> 15`**: Additive migration creating `sync_record_state` and indexes for cross-platform 3-way sync baseline tracking (zero changes to existing user tables).

## 2b. Standalone Windows Desktop Module (`desktopApp/`)
Independent Compose Multiplatform (JVM Desktop) Gradle project (`desktopApp/settings.gradle.kts`, `desktopApp/build.gradle.kts`) reusing pure-Kotlin sources from `../app/src/main/java` (`domain/**`, `data/local/entity/**` via `androidx.room:room-common:2.6.1`, `ApkjFormat.kt`, `GoogleDriveLinkParser.kt`, `RushSyncMetadata.kt`, `data/importer/**`, `DeckExporter.kt`) so Android `:app` CI stays completely isolated. Uses `%LOCALAPPDATA%\RUSH\` for atomic storage (`rush_library.json`, `sync_base_index.json`, `media/`, `attachments/`, `backups/`), RFC 8252 loopback OAuth + PKCE (`RUSH_GOOGLE_DESKTOP_CLIENT_ID` env var or Settings input), Java Sound API timer pop chime, native Windows `FileDialog` import/export, and the same `RUSH/Sync/` (`rush_sync_latest.rush` + `sync_state.json`) & `RUSH/Backups/` layout as Android. Packaged via `jpackage` (`.msi`/`.exe`) in `.github/workflows/windows.yml`.

---

## 3. Navigation & Screen Relationships (`RushRoutes` & `MainActivity`)
`MainActivity` hosts a `ModalNavigationDrawer` (using `Icons.Rounded.*` and `Icons.AutoMirrored.Rounded.*` across drawer items, top app bar actions, and `SyncStatusTopBarButton`) wrapping a `Scaffold` with top-bar Undo/Redo triggers (`canUndo` / `canRedo` bound to `vm::undo` and `vm::redo`), persistent `InteractiveMoveTopBanner` and `InteractiveMoveBottomBar` overlays, and a Compose `NavHost` (`startDestination = RushRoutes.HOME`):
- **Drawer Top-Level Routes:**
  - `home` (`HomeScreen`): Dashboard overview, study stats, `StudyHeatmap`, `SmartWeeklyDiagnosticCard` (with outer-only red border/glow when due or unfinished), pinned/recent decks, and quick navigation actions.
  - `all_decks` (`AllDecksScreen`): Full deck tree browser, reordering, multi-select move/delete.
  - `categories` (`CategoriesScreen`): Category CRUD and filtered deck browsing.
  - `favorites` (`FavoritesScreen`): Starred decks and favorite cards search.
  - `recently_studied` (`RecentlyStudiedScreen`): Recent study sessions & activity log feed.
  - `history` (`LearningHistoryScreen`): `StudyHeatmap`, collection learning progress, review recommendations, Categorical Learning Progress (`Programs` and `Courses` tabs only, `Programs` default, 2-column grids, bare `ArrowDownward`/`ArrowUpward` `ProgressSortOrder` sorting, opaque `ProgramCoursesOrganizerDialog` → `CourseDecksOrganizerDialog` with Back navigation, `topLevelDeckCount` deduplication, and `resolveCategoryDeckHierarchy` displaying a single representative main deck once at top + direct children only without grandchildren; underlying Room Topic data preserved), Study Improvement & Performance (with battery-health grid cards for `Needs More Attention` and `Performing Well`), `Least Reviewed` major decks/subdecks (study coverage), `Most Repeated` major decks/subdecks (study frequency), and review history management, styled with `RushModernCard` and `RushGlassSubSurface` rounded containers.
  - `import` (`ImportScreen`): `.rush`/`.apkg`/`.apkj`/`.rushfile` file picker, Quizlet single/bulk/folder importer (`QuizletWebViewDialog`), and bulk text/CSV parser.
  - `create` (`CreateScreen`): New deck/subdeck creation flow.
  - `export` (`ExportScreen`): Multi-deck export defaulting to `.rush` (`ExportFormat.RUSH`), plus `.apkg`, CSV, TSV, JSON, or TXT.
  - `trash` (`TrashScreen`): Soft-deleted decks, cards, and categories with restore/permanent delete.
  - `settings` (`SettingsScreen`): Collapsible dynamic-icon Theme Gallery (`Hide` / `Show Themes` with animated expand/collapse and active summary), live preview card, 7 themes (including Deep Burgundy / Rose, Muted Violet / Dark Purple, Dark Glassy Gloss with monochrome white typography hierarchy, and Light Glossy Pink), text scale, independent Flashcards (15s) & Multiple Choice (40s) Study Timers with custom duration & restore default, FSRS scheduling parameters, and Google Drive backup/sync controls.
- **Contextual / Parameterized Routes:**
  - `search` (`SearchScreen`): Global search across decks and cards.
  - `deck/{deckId}` (`DeckDetailScreen`): Deck header (with `MenuBook` notes trigger placed directly below `MoreVert`), subdeck list, paginated card list (`activeDeckCards`), two-step `StudyFormatSelector` (`Flashcards` vs `Multiple Choice` using `RushIcons` and `DeckModeStats`) paired with `Recall` / `Cram` mode launchers, `CardEditorDialog`, front/back swap, and move mode triggers.
  - `deck/{deckId}/notes` (`DeckNotesScreen`): Per-deck offline study notes library and rich block editor supporting headings, inline formatting, alignment, lists, editable tables, aspect-ratio images, clipboard text/image paste, DOC/DOCX extraction, and lazy `PdfRenderer` viewing.
  - `review/{deckId}?cardType={cardType}` (`ReviewerScreen`): Single-deck FSRS recall study session with optional `StudyCardFilter` and interactive MCQ or Flashcard/Cloze rendering.
  - `review_main/{deckId}?cardType={cardType}` (`ReviewerScreen`): Recursive subtree FSRS recall study session across a deck and all nested subdecks with optional `StudyCardFilter`.
  - `review_cram/{deckId}/{filter}?cardType={cardType}` (`ReviewerScreen`): Non-destructive Cram session filtered by `CramDifficulty` (`ALL`, `NONE`, `EASY`, `MODERATE`, `DIFFICULT`) and optional `StudyCardFilter`.
  - `diagnostic/intro` (`DiagnosticIntroScreen`): Weekly diagnostic readiness preview, 45/30/25 weighted pool breakdown, start/resume launch, and past assessment history.
  - `diagnostic/session` (`DiagnosticAssessmentScreen`): Isolated 60s countdown per MCQ question (`01:00` -> `00:01`) persisted by deadline timestamp across background/process death, pause dialog, and auto-submit on completion.
  - `diagnostic/results?assessmentId={assessmentId}` (`DiagnosticResultsScreen`): Assessment accuracy, week-over-week trend, `MIN_CATEGORY_SAMPLE = 3` category performance bars, difficulty/discovery breakdown, quick manual category assignment for uncategorized items, recurring mistakes, Open Deck recommendations, and expandable answer review.

---

## 4. Core Workflows & Component Dependencies
```text
RushApplication
 ├── RushDatabase (Room v11) & CardImageStorage + NoteAttachmentStorage
 ├── RushRepository (transactions, Flow aggregation, tracked batch ops, applyUndo/applyRedo, diagnostic lifecycle, notes CRUD, import/export)
 └── GoogleDriveBackupCoordinator (connectivity/mutation observer, Drive REST v3 sync)
       └── RushViewModel (StateFlows, paging, UndoRedoManager, InteractiveMoveSession, Deck Notes)
             └── MainActivity -> Compose Screens & Components (RushIcons + Icons.Rounded)
```
- **Spaced Repetition, Cram & Two-Step Flashcards/MCQ Study Flow (`FsrsScheduler`, `DeckOrganizer`, `CardTypeDetector`, `DeckDetailScreen`, `ReviewerScreen`, `UndoRedoManager`):**
  - `DeckDetailScreen` computes `DeckModeStats` (`totalCards`, `flashcardCount`, `mcqCount`, and per-format due/new/cram counts), resolves a non-null `StudyCardFilter` via `DeckOrganizer.resolveEffectiveStudyCardFilter(...)`, renders `StudyFormatSelector` (`Flashcards` vs `Multiple Choice` with `RushIcons`), and launches `Recall` or `Cram` filtered to that format.
  - `DeckOrganizer.filterCardsByStudyType`, `buildStudyQueue`, `buildCombinedRecursiveQueue`, `buildCramQueue`, and `nextDueTimestamp` filter cards via `CardTypeDetector.matchesStudyFilter(card, cardFilter)` (matching explicit `CardType.MULTIPLE_CHOICE` and un-overridden legacy `BASIC` MCQs for `MCQ`, and `BASIC`/`CLOZE`/manual overrides for `FLASHCARDS`).
  - `ReviewerScreen` resolves MCQ rendering via `resolveReviewerMcqMetadata(card)` -> `CardTypeDetector.resolveEffectiveCardType(card)`:
    - When effective type is `MULTIPLE_CHOICE` with non-empty choices (explicit MCQ or legacy auto-detected `BASIC` MCQ), renders interactive choice cards (`A`..`H`), evaluates user selection (`Correct!`, `Incorrect`, or `Answer Revealed` banner with green/red feedback), displays the resolved correct answer, and after answering (`if (isAnswered)`) reveals `buildMcqBackRevealSections(...)` (`Answer Details`, `Rationale`, `Notes`, and `backFiles`).
    - When `manualOverride = true` forces `CardType.BASIC` or `CardType.CLOZE`, `resolveEffectiveCardType(card)` prevents MCQ rendering even if residual `McqMetadata` or `A./B./C.` text exists.
  - `FsrsScheduler` computes next `stability`, `difficulty`, `intervalDays`, and `dueAt` for `AGAIN`/`HARD`/`GOOD`/`EASY` ratings, persisting `ReviewHistoryEntity` (and supporting reversible `recordOrReplaceReview` when navigating backward) and recording a `ReviewAction` in `UndoRedoManager`.
  - Both Flashcard and Multiple Choice Cram sessions run through persistent `CramSessionEngine` / `CramSessionEntity` (`cardFilterKey`), immediately scoring MCQ selections via `applyChoiceSelection`, supporting Flashcard and MCQ manual RIGHT/WRONG grading via `applyManualEvaluation`, tracking skipped/unanswered cards separately (`isSkipped`, `skippedCount`) via `markQuestionSkippedIfUnevaluated`, deduplicating by `cardId` on revisits/edits, and presenting `CramResultsScreen`.
  - `ReviewerScreen` maintains reversible per-card state snapshots (`SessionCardUiSnapshot`) across Previous/Next navigation without duplicating or mutating queue order and safely guards `index == 0`, while `StudyTimerBar` + `StudyTimerConfig` run independent persisted countdown timers (`Flashcards` default `15s` enabled; `Multiple Choice` default `40s` enabled; disabling preserves saved duration). A single timer chip handles normal tap (enable/disable) and long press (duration menu/custom dialog/restore default). On expiration at `0`, the timer stops without auto-skipping or force-revealing, plays trimmed PCM WAV `res/raw/timer_expire_pop.wav` (48 kHz mono, 285 ms) once via a session-scoped `SoundPool`, and simultaneously triggers `Modifier.timerExpirationBorder` (frame-0 red pop edge pulse on the card container).
- **Expanded Undo/Redo Stack (`UndoRedoManager`, `RushViewModel`, `RushRepository`):**
  - `UndoRedoManager` tracks `@Serializable` `UndoableAction` entries (`ReviewAction`, `ToggleDeckFavorite`, `ToggleCardFavorite`, `SoftDeleteDeck`, `SoftDeleteCard`, `CreateCard`, `UpdateCards`, `MoveCards`, `CreateDeck`, `UpdateDecks`, `SoftDeleteDecksBatch`, `SoftDeleteCardsBatch`, `CategoryMutation`) up to `maxHistory = 50`.
  - `recordGrouped` merges rapid consecutive edits sharing a `groupKey` within `windowMs` (`1500L` default) for `UpdateCards`, `UpdateDecks`, and `CategoryMutation` while preserving the initial `before` state and latest `after` state.
  - `RushViewModel.undo()` and `redo()` execute `repo.applyUndo(action)` and `repo.applyRedo(action)` inside `db.withTransaction` while guarded by `withoutRecording` / `beginApplying()` / `endApplying()`. `UndoRedoManager.serializeState()` and `restoreSerializedState(...)` are implemented on the manager, but persistence across app restarts is not wired into `RushViewModel` / `AppSettingsEntity`.
- **Card Processing & Type Detection (`CardTypeDetector`, `ClozeParser`, `CardImageStorage`):**
  - `CardTypeDetector.detect` evaluates: (1) manual override flag, (2) structured MCQ fields, (3) consecutive `A.`, `B.`, `C.` (`..H.`) inline/multiline choices, (4) `ClozeParser.hasClozeSyntax(front)` (`{{cN::...}}`), defaulting otherwise to `BASIC`.
  - `ClozeParser` renders masked prompts (`[...]`) and revealed answers during review.
- **Offline Notes Per Deck (`DeckNoteEntity`, `NoteDao`, `NoteAttachmentStorage`, `NoteDocumentParser`, `DeckNotesScreen`, `NoteComponents`):**
  - `DeckDetailScreen` exposes a Book icon (`Icons.Rounded.MenuBook`) directly beneath `MoreVert` opening `DeckNotesScreen` for that deck.
  - Supports multiple rich notes stored offline in `deck_notes`, debounced auto-save, SHA-256 content-addressed media/document deduplication in `NoteAttachmentStorage`, `PdfRenderer` + bounded `LruCache` lazy inline/fullscreen PDF viewer, DOCX/DOC extraction preserving original documents (`NoteDocumentParser`), and clipboard text/image pasting.
- **Interactive Move Mode (`InteractiveMoveSession`, `DestinationSearchIndex`, `LightweightDestinationPicker`):**
  - Users initiate `startMoveDecks` or `startMoveCards` in `RushViewModel`, navigate freely across `Home`, `AllDecks`, or `DeckDetail` (or pick directly via `LightweightDestinationPickerSheet`), and commit atomically via `RushRepository.moveDecksToParentTracked` / `moveCardsToDeckTracked` with cycle prevention (`DeckOrganizer.collectDescendantDeckIdsIndexed`).
- **Import, Export & Google Drive Sync:**
  - `ApkjBackupManager` writes/restores native `.rush` (`RUSH_NATIVE_ARCHIVE` v4) ZIP archives (`manifest.json` including `categoryCount`, `categorizedDeckCount`, `programCount`, `courseCount`, `topicCount`; `payload.json` embedding full 3-tier `CategoryEntity` definitions + deck `programCategoryId`/`courseCategoryId`/`topicCategoryId` + legacy `categoryId` + `cramQuestionStates.isSkipped`; `images/*`; `note_attachments/*`) with SHA-256 verification and lightweight `readManifest(...)` inspection, while continuing to read legacy v1–v3 `.rush`, `.apkj` (`RUSH_APKJ_ARCHIVE`), and `.rushfile` (`RUSH_FULL_ARCHIVE`) packages.
  - `RushRepository.mergeCategoriesInTransaction(...)` (used across `importRushArchive`, `restoreFromPayload`, `restoreFromRushSyncPayload`, and `restoreFullBackup`) reads `CategoryDao.getAllIncludingDeletedOnce()`, merges topologically parent-first with level preservation, prevents duplicate creation per `(parentCategoryId, level)`, restores soft-deleted local categories in-place when referenced, remaps deck/card category links, and backfills missing links so `AnalyticsEngine.buildCategoryProgress()` stays accurate.
  - `ApkgPackageManager` detects and routes `.rush` vs `.apkg` packages (`DetectedPackageType.RUSH` / `APKG` / `APKJ`), reads/writes Anki `.apkg` archives (supporting legacy SQLite `collection.anki2` and Zstd-compressed `collection.anki21b` via `zstd-jni`), bundles `rush_apkg_icon.webp`, automatically exports RUSH categorization (`rush_categories_meta.json`) and deck-scoped notes (`rush_notes_meta.json` + `rush_notes_media/*`), and surfaces `Include Categorization` vs `Skip Categorization` on APKG import when metadata is present.
  - `GoogleDriveBackupCoordinator` validates `.rush` archives locally (`RushRepository.validateRushArchiveFile`) before Drive upload, stages auto-sync uploads to a hidden `.rush_sync_staging_*.tmp` file inside `RUSH/Sync`, verifies size and MD5 checksum, and atomically promotes to `RUSH/Sync/rush_sync_latest.rush` while keeping manual `RUSH/Backups/HH-mm-ss_DD-MM-YYYY RUSH Backup.rush` snapshots isolated. Legacy `.apkg` companion `.rushmeta.json` handling remains intact strictly for backward compatibility.

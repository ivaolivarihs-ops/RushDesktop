# CHANGELOG.md — RUSH Project Change Log

## Entry Format
Use the following structure when recording future updates:
```markdown
## [YYYY-MM-DD] — <Short Feature / Fix Title>
- **Summary:** Concise description of what changed and why.
- **Affected Files:** List of created, modified, or deleted paths under `app/src/`.
- **Database / Migration Impact:** None, or describe schema version bump and `Migration(x, y)`.
- **CI Build Fix:** Fixed raw multiline string literal at `NoteComponents.kt:1082` (replaced unescaped newline in empty-outline message with `\n\n`) and audited all 19 modified/created `.kt` files for zero unescaped single-line string newlines.
- **Verification:** Unit tests added/updated and build checks performed.
```

---

## [2026-12-22] — Windows Desktop Companion & Cross-Platform Two-Way Sync
- **Summary:**
  1. **Shared 3-Way Cross-Platform Sync Engine (`CrossPlatformSyncEngine.kt`, `SyncRecordStateEntity.kt`, `SyncRecordStateDao.kt`, `RushDatabase.kt` v15):** Added pure-Kotlin 3-way sync planner, delta builder/applier (`SyncDelta`), manifest codec (`sync_state.json`), media SHA-256 deduplication (`missingMediaHashes`), tombstone deletion propagation, and device-local setting isolation (`isSyncableSettingKey`) backed by additive Room `MIGRATION_14_15` (`sync_record_state` table). Zero changes to existing Android tables.
  2. **Android Sync & Conflict Resolution (`GoogleDriveApiClient.kt`, `GoogleDriveModels.kt`, `GoogleDriveBackupCoordinator.kt`, `RushRepository.kt`, `RushViewModel.kt`, `MainActivity.kt`):** Added `findFileIdByName` for locating `sync_state.json`, fixed `uploadOrUpdateFile` argument mismatches, published `sync_state.json` on Android auto-sync pushes, wired `CrossPlatformSyncEngine` into Drive sync, and added the root-level opaque `RushDialog` (**"Which version of your RUSH data would you like to use?"**) with **Use Desktop Version**, **Keep This Device's Version**, and **Merge Non-Conflicting** (always saving a recoverable safety backup to `RUSH/Backups/` first).
  3. **Standalone Windows Compose Multiplatform Desktop App (`desktopApp/`):** Added independent Gradle project reusing pure-Kotlin Android sources (`domain/**`, `data/local/entity/**` via `androidx.room:room-common:2.6.1`, `ApkjFormat.kt`, `GoogleDriveLinkParser.kt`, `RushSyncMetadata.kt`, `data/importer/**`, `DeckExporter.kt`). Features persistent left sidebar, master-detail Decks/Cards editor, 3-pane Notes + live outline, keyboard-first Reviewer (`Space`, `1–4`, `←`/`→`, `Esc`) with single-button timer + pop chime + red edge warning, Stats, native `FileDialog` import/export, all 7 RUSH themes, RFC 8252 loopback OAuth + PKCE (no hardcoded secrets), and the matching **"Which version of your RUSH data would you like to use?"** conflict prompt.
  4. **Tests & Windows CI (`CrossPlatformSyncEngineTest.kt`, `.github/workflows/windows.yml`, `PATH-MAP`):** Added 10 JVM unit test scenarios covering Windows→Android, Android→Windows, tombstones, FSRS/history dedup, categories/notes/media, disjoint auto-merge, same-card conflict & all 3 resolutions, offline deltas, idempotency, and legacy empty-base/local-setting isolation. Added `windows-latest` CI workflow reconstructing via unhashed `PATH-MAP` matching to run tests and package `.msi`/`.exe`.
- **Affected Files:** `CrossPlatformSyncEngine.kt`, `SyncRecordStateEntity.kt`, `SyncRecordStateDao.kt`, `RushDatabase.kt`, `RushRepository.kt`, `GoogleDriveApiClient.kt`, `GoogleDriveModels.kt`, `GoogleDriveBackupCoordinator.kt`, `RushViewModel.kt`, `MainActivity.kt`, `CrossPlatformSyncEngineTest.kt`, `desktopApp/*` (10 files), `.github/workflows/windows.yml`, `PATH-MAP`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** Room `14 -> 15` (`MIGRATION_14_15`, additive `sync_record_state` table only).
- **Verification:** Python Kotlin lexer delimiter check, import/signature audit, `PATH-MAP` completeness check, zero-secret scan, exact conflict dialog copy verification, and web build/lint run. JDK/Gradle/Android/Windows toolchains are unavailable here, so builds and tests must run in GitHub Actions or local Android Studio / JDK 17.

---

## [2026-12-21] — Center-Aimed Guide Pointer, Home-First Guidelines, Compact Text Size & Expandable Drive Settings
- **Summary:**
  1. **Center-Aimed Interactive Guide Pointer (`GuideOverlay.kt`):** Replaced the fixed `-90°` corner arrow placement with tooltip-aware anchor selection (`computeCenterAimedPointerOrigin`) positioned just outside the highlighted box without covering target text or the instruction card. Rotated `Icons.Rounded.NearMe` continuously via `atan2(dy, dx) + 45f` inside `graphicsLayer` so the arrow tip points straight toward `spotlightRect.center` from any side and during animations, pulsed gently outward along the exact center axis, and distinguished step transitions (`550–850 ms` curved glide + arrival ring) from in-step scroll/layout tracking (`180–380 ms` straight glide).
  2. **Home-First Interactive Guidelines (`GuideCatalog.kt`, `HomeScreen.kt`, `GuideCatalogTest.kt`):** Added `GuideTargets.HOME_IMPORT_BTN` and `GuideTargets.HOME_EXPORT_BTN` and attached them to both horizontal and vertical Home action buttons. Updated `create_decks_cards` (`HOME_CREATE_BTN`), `stats_progress` (`HOME_HEATMAP`), and `import_export` (`HOME_IMPORT_BTN` / `HOME_EXPORT_BTN`) to start directly on `Home` using live interactive controls, while keeping menu-only features (`categories_move`, `drive_sync`) routed through the upper-left three-line Menu → Drawer without teleporting. Updated Drive guide copy to match the expandable panel.
  3. **Compact Text Size Card (`SettingsScreen.kt`):** Tightened padding (`14.dp × 10.dp`), combined icon, `"Text Size"`, percentage badge, and compact `Reset` button onto a single header row, reduced `Slider` height to `32.dp`, and tightened the `FlowRow` preset chips while keeping the full `0.85f..1.35f` range and all 4 presets (`Smaller`, `Default`, `Larger`, `XL`) unchanged.
  4. **Expandable Google Drive Backup & Sync (`SettingsScreen.kt`):** Extracted `SettingsExpandToggleButton` matching Theme Customization's `FilledTonalButton` + `AnimatedVisibility` pattern and reused it for Theme, Google Drive Backup & Sync (`isDrivePanelExpanded`), and the nested Available Backups list (`isBackupsListExpanded`). Hoisted `selectedIds` above the inner `AnimatedVisibility` so checkbox choices persist across collapse/expand, and capped scrollable list height (`320.dp`) when more than 4 backups are present. Zero Drive logic or sync behavior changed.
- **Affected Files:** `app/src/main/java/com/rush/flashcards/domain/GuideCatalog.kt`, `app/src/main/java/com/rush/flashcards/ui/guide/GuideController.kt`, `app/src/main/java/com/rush/flashcards/ui/guide/GuideOverlay.kt`, `app/src/main/java/com/rush/flashcards/ui/screens/HomeScreen.kt`, `app/src/main/java/com/rush/flashcards/ui/screens/SettingsScreen.kt`, `app/src/test/java/com/rush/flashcards/GuideCatalogTest.kt`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None.
- **CI Test Fix:** Fixed `GuideController.onRouteChanged` calling `nextStep()` after mutating `currentRoute`, which caused `nextStep()` to see a navigation cue and block auto-advancement (`GuideCatalogTest.kt:80`). Extracted `advanceStep(guide)` so `autoAdvanceOnRoutes` advances directly while manual `Next` still never teleports.
- **Verification:** Static Python checks (Kotlin delimiter balance + simulated `GuideController` auto-advance trace) plus web build/lint run; Android Gradle re-run must be performed in GitHub Actions or Android Studio.

---

## [2026-12-21] — Configurable Independent Study Timers (Flashcards 15s / MCQ 40s), Pop Sound & Red Expiration Border
- **Summary:**
  1. **`StudyTimerConfig.kt` (new pure domain model):** Added `StudyTimerKind` (`FLASHCARD` default `15s` enabled, `MULTIPLE_CHOICE` default `40s` enabled), independent `app_settings` keys (`timer_flashcard_enabled`, `timer_flashcard_seconds`, `timer_mcq_enabled`, `timer_mcq_seconds`), validated custom duration parsing (`1..600s`), duration-preserving toggle helpers, default reset helpers, and single-fire expiration guards.
  2. **Bundled Pop Sound (`res/raw/timer_expire_pop.mp3`):** Bundled the provided bubble-pop MP3 (28 KB, byte-identical copy) and replaced `ToneGenerator` with a session-scoped `TimerPopSoundPlayer` (`SoundPool`, single stream, released via `DisposableEffect.onDispose`, cancelled on card switch so stale loads never play on the next card).
  3. **`StudyTimerBar.kt` & `Modifier.timerExpirationBorder`:** Added preset menu with active checkmark, opaque `RushDialog` custom duration editor (`StudyTimerDurationDialog`), Restore Default action, non-snapshot session caches to avoid write-during-composition, and a smooth draw-phase red pop border + subtle `graphicsLayer` scale pulse (`1f → 1.016f → 1f`) that triggers only on expiration without background tinting or layout distortion. Zero `itemVerticalAlignment` on `FlowRow`.
  4. **`RushViewModel.kt`, `MainActivity.kt`, `ReviewerScreen.kt`, `SettingsScreen.kt`:** Wired independent timer preferences per active card type (`isMcqCard`) across `REVIEWER`, `REVIEW_MAIN_DECK`, `REVIEW_CRAM`, and added a `"Study Timers"` card in `SettingsScreen`. Expiration stops at `0`, plays pop once, and shows the red border alert **without** auto-skipping or force-revealing the answer/rationale.
  5. **`StudyTimerConfigTest.kt`:** Added 9 JVM unit tests covering defaults, malformed fallbacks, disable/re-enable duration preservation, independence, restore default, custom validation, single-fire expiration guard, remaining-time computation, and duration formatting.
- **Affected Files:** `app/src/main/res/raw/timer_expire_pop.mp3`, `app/src/main/java/com/rush/flashcards/domain/StudyTimerConfig.kt`, `app/src/main/java/com/rush/flashcards/ui/components/StudyTimerBar.kt`, `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`, `app/src/main/java/com/rush/flashcards/MainActivity.kt`, `app/src/main/java/com/rush/flashcards/ui/screens/ReviewerScreen.kt`, `app/src/main/java/com/rush/flashcards/ui/screens/SettingsScreen.kt`, `app/src/test/java/com/rush/flashcards/StudyTimerConfigTest.kt`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`, `PATH-MAP`
- **Database / Migration Impact:** None (reuses existing `app_settings` table).
- **Verification:** Python static checks (delimiter balance, imports, banned `itemVerticalAlignment`/`AlertDialog`/`ToneGenerator`, resource presence, MP3 byte parity, zero dangling legacy timer symbols) and all 4 ZIP archives verified (`testzip() == None`). JDK/Gradle/Android SDK are unavailable here, so `:app:testDebugUnitTest`, compilation, audio playback, and on-device animation must be verified via GitHub Actions or Android Studio.

---

## [2026-12-21] — Deck / All Decks / Categories Double System-Bar Inset Fix
- **Summary:** Fixed the huge top gap and premature bottom scroll cut-off line caused by nested `Scaffold`s receiving unconsumed system-bar insets inside `MainActivity`'s outer `Scaffold`. Added `.consumeWindowInsets(innerPadding)` on `NavHost` in `MainActivity.kt` and `contentWindowInsets = WindowInsets(0, 0, 0, 0)` on the nested `Scaffold`s in `DeckDetailScreen.kt`, `AllDecksScreen.kt`, and `CategoriesScreen.kt`.
- **Affected Files:** `app/src/main/java/com/rush/flashcards/MainActivity.kt`, `app/src/main/java/com/rush/flashcards/ui/screens/DeckDetailScreen.kt`, `app/src/main/java/com/rush/flashcards/ui/screens/AllDecksScreen.kt`, `app/src/main/java/com/rush/flashcards/ui/screens/CategoriesScreen.kt`, `CHANGELOG.md`
- **Database / Migration Impact:** None.
- **Verification:** Verified `androidx.compose.foundation.layout.*` imports cover `consumeWindowInsets` and `WindowInsets`; all 4 ZIP archives rebuilt and verified (`testzip() == None`).

---

## [2026-12-21] — Scroll & Frame-Rate Fixes (Idle Sync Spinner, Backdrop Cache & Heatmap ImageBitmap)
- **Summary:**
  1. **`MainActivity.kt` (`SyncStatusTopBarButton`):** Gated `rememberInfiniteTransition` strictly behind `syncState == SyncState.SYNCING` and drove rotation via `Modifier.graphicsLayer { rotationZ = angleState.value }`. Previously, the infinite spin animation ran permanently at 60–120 Hz even when idle, keeping the Compose frame clock active across every screen.
  2. **`RushSurface.kt` (`RushAmbientBackdrop`, `RushModernCard`, `RushGlassSubSurface`):** Moved the full-screen radial glow from `drawWithContent` (on top of the scrolling app) to cached `drawWithCache { onDrawBehind { ... } }` behind content, and cached fill/border/sheen gradient `Brush` objects with `remember` + `drawWithCache` so zero `Brush` allocations occur per scroll frame.
  3. **`StudyHeatmap.kt`:** Pre-rendered the 371-cell rounded-rect grid once into a cached `ImageBitmap` (`CanvasDrawScope`, guarded at 4096 px max dim) so scrolling performs a **single texture blit** + 1 optional selected-date border instead of 371 path draws per frame, precomputed `epochDay`/`indexByEpochDay`, and added `Modifier.graphicsLayer()` on the scroll container.
- **Affected Files:** `app/src/main/java/com/rush/flashcards/MainActivity.kt`, `app/src/main/java/com/rush/flashcards/ui/components/RushSurface.kt`, `app/src/main/java/com/rush/flashcards/ui/components/StudyHeatmap.kt`, `CHANGELOG.md`
- **Database / Migration Impact:** None.
- **Verification:** Static Kotlin delimiter/import/API checks passed across all 3 modified files; all 4 ZIP archives rebuilt and verified (`testzip() == None`). Note: Android debug APKs (`assembleDebug`) are inherently slower than release builds — testing on a release build will show the true runtime frame rate.

---

## [2026-12-21] — Phases 1–5: Crash Safety, Shared Primitives, Responsive Text/Opaque Dialogs, Consolidation & Performance
- **Summary:**
  1. **Phase 1 — Low-RAM & Crash Safety (`NoteComponents.kt`, `RushSurface.kt`, `RushViewModel.kt`, `RushRepository.kt`):**
     - Replaced unsampled `BitmapFactory.decodeFile(...)` note image decodes with `decodeSampledBitmap(...)` (`maxDim` 1024/1280) and changed the PDF renderer cache from a count-based `LruCache(6)` to a byte-bounded `LruCache` sized to `(heapBytes / 8).coerceIn(4MB, 24MB)`.
     - Enlarged note rich-text toolbar touch targets to `44dp` (`20dp` icons).
     - Added thread-safe process-wide `RushApkgIconBitmapCache` for `RushApkgIconBadge`.
     - Removed dead full-table `StateFlow`s (`allCards`, `allCardImages`, `allHistory`) and unused legacy Topic organizer plumbing (`selectedCourseTopics`, `loadTopicsForCourse`, `getTopicsForCourse`) while keeping all Room Topic entities and data intact.
  2. **Phase 2 — Shared Primitives & `RushJson` (`RushJson.kt`, `RushDialog.kt`):**
     - Added `com.rush.flashcards.domain.util.RushJson` with 5 reusable `Json` codec presets (`ignoreUnknown`, `defaults`, `coerced`, `lenient`, `pretty`).
     - Added `com.rush.flashcards.ui.components.RushDialog`, `rushOpaqueDialogContainerColor()`, `RushAdaptiveButtonRow`, `RushOrganizerDialog`, and `RushProgressTile`.
  3. **Phase 3 — Responsive Text/Layout Sweep & Opaque Dialogs:**
     - Added `LocalRushEffectiveFontScale` in `Theme.kt`.
     - Eliminated text clipping and fixed clipping heights under large font/display scales (without shrinking fonts or hiding overflow) across `DeckCard`, `InteractiveMoveBar`, `StudyTimerBar`, `StudyHeatmap`, `HomeScreen`, `DeckNotesScreen`, `DeckDetailScreen`, `LightweightDestinationPicker`, `LearningHistoryScreen`, `ReviewerScreen`, `DiagnosticAssessmentScreen`, `DiagnosticResultsScreen`, `SettingsScreen`, and `ImportScreen` (replacing constrained rows with `FlowRow` / `RushAdaptiveButtonRow` and `heightIn(min = ...)`).
     - Migrated all 41 screen and `MainActivity` `AlertDialog(` calls to opaque `RushDialog(`.
     - Added missing `TextAlign` import in `ReviewerScreen.kt` and replaced local `@Composable` `FlowRow` wrappers with function-level `@OptIn(ExperimentalLayoutApi::class)` in `StudyTimerBar.kt` and `SettingsScreen.kt`.
  4. **Phase 4 — Consolidation & Dead Code Removal:**
     - Consolidated all 14 duplicate `Json { ... }` allocations across 12 files to `RushJson.*`.
     - Deleted the 9 unwired legacy `Long`-ID move files (`DeckReorderDao`, `MoveOperationsDao`, `domain/move/*`, `ui/move/*`, `ui/components/MoveListItems.kt`).
     - Extracted shared `ReviewerTopChrome` in `ReviewerScreen.kt` for both `ReviewerScreen` and `PersistentMcqCramReviewer`.
  5. **Phase 5 — Scoped StateFlows & Low-RAM Overdraw Reduction:**
     - Moved 31 route-only / reviewer-only / diagnostic-only `collectAsState()` declarations out of root `RushAppShell` in `MainActivity.kt` into their individual `composable(...)` routes (50 → 19 root collections) and removed the dangling `selectedCourseTopics` / `onRequestCourseTopics` wiring.
     - Added `rememberIsLowRamDevice()` in `RushSurface.kt` to skip extra glossy sheen `drawWithContent` passes on low-RAM devices and Android < 10 (API < 29).
- **Database / Migration Impact:** None (Room v14 schema and all Topic records preserved).
- **CI Build Fix:** Removed `itemVerticalAlignment` from `FlowRow(...)` in `StudyTimerBar.kt` and `ReviewerScreen.kt` (`composeBom = 2024.09.03` / Compose Foundation 1.7.x does not define that parameter) and moved vertical centering to `Modifier.align(Alignment.CenterVertically)` on direct `FlowRow` children.
- **Verification:** Static Python verifier passed across all 124 `.kt` files (0 bracket mismatches, 0 duplicate imports, 0 misplaced imports, 0 dangling removed symbols, 0 leftover `Json {` builders, 0 unmigrated `AlertDialog(` calls outside `RushDialog.kt`, 0 missing imports, 0 `itemVerticalAlignment` references). Android Gradle build and JVM unit tests were **not** executed locally (JDK, Gradle, and Android SDK are not installed in this container).

---

## [2026-12-21] — Categorical Learning Progress Redesign (Programs → Courses → Direct Decks & Progress Sorting)
- **Summary:**
  1. **Simplified Category Navigation (`LearningHistoryScreen.kt`):**
     - Replaced `All` / `Programs` / `Courses` / `Topics` tabs with **only** `Programs` and `Courses`, making **`Programs`** the default selected tab and displaying it first.
     - Preserved all underlying Room Topic/General category records and assignments (no deletions or migrations; `AnalyticsEngine.resolveTopicEntitiesForCourse` and `buildCourseTopicProgressItems` remain intact for compatibility).
  2. **Programs → Courses → Direct Decks Grid Organizers (`LearningHistoryScreen.kt`, `AnalyticsEngine.kt`):**
     - Rendered both `Programs` and `Courses` tabs as uniform 2-column grids displaying category name, learning progress %, segmented progress bar, studied/total cards, `L / D / R` counts, and **top-level deck count**.
     - Added `AnalyticsEngine.resolveCourseEntitiesForProgram` and `buildProgramCourseProgressItems` plus opaque rounded `ProgramCoursesOrganizerDialog` so clicking a Program opens a 2-column grid of its Courses (including empty Courses at `0%`) without cross-program mixing.
     - Replaced the Topic organizer flow inside Categorical Learning Progress with opaque rounded `CourseDecksOrganizerDialog` so clicking a Course (from either the `Courses` tab or a Program's Courses grid) immediately shows its directly associated decks, with intuitive Back navigation (`Icons.AutoMirrored.Rounded.ArrowBack`, footer `Back`, and `BackHandler`) back to the Program organizer when drilled in from a Program.
  3. **Top-Level Deck Inclusion & Non-Duplicated Representative Main Deck (`AnalyticsEngine.kt`, `LearningHistoryScreen.kt`):**
     - Added `topLevelDeckIds` / `topLevelDeckCount` on `CategoryLearningProgress` (defaulting to `deckIds` for existing callers/tests) so Programs and Courses count direct/top-level decks only while deduplicating unique cards via `distinctBy { it.id }`.
     - Added `CategoryDeckHierarchy` and `AnalyticsEngine.resolveCategoryDeckHierarchy` (DB-driven via `isMainDeck`, `parentDeckId`, and category IDs — no fragile name matching). When a Course has a single representative main deck, `CourseDecksOrganizerDialog` displays it **once at the top** as `"Primary Deck"` and lists only its **direct child decks** (`parentDeckId == mainDeck.id`) beneath it — never repeating the main deck and never expanding grandchildren. When no single representative main deck exists, it displays top-level decks only.
     - Updated `matchingDecksForCategory` in Details dialogs to prefer `topLevelDeckIds`.
  4. **Learning Progress Percentage Sorting (`AnalyticsEngine.kt`, `LearningHistoryScreen.kt`):**
     - Added `ProgressSortOrder`, `AnalyticsEngine.sortCategoryProgress`, and `AnalyticsEngine.sortDeckSummariesByProgress`.
     - Added compact `ProgressSortArrowsToggle` using bare `Icons.Rounded.ArrowDownward` (highest progress first, default) and `Icons.Rounded.ArrowUpward` (lowest progress first) without horizontal lines or extra decoration, wired across Programs, Courses (tab & inside Program organizer), and displayed decks/direct children.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/domain/AnalyticsEngine.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/LearningHistoryScreen.kt`
  - `app/src/test/java/com/rush/flashcards/AnalyticsEngineTest.kt`
  - `FEATURE_STATUS.md`
  - `ARCHITECTURE.md`
  - `CHANGELOG.md`
- **Database / Migration Impact:** None (reuses Room v14 entities and preserves all existing Topic records/assignments).
- **Verification:** Added 4 unit tests in `AnalyticsEngineTest.kt` covering Program→Course isolation, `topLevelDeckCount`/card deduplication, representative main deck hierarchy (no duplicate main deck, no grandchildren), and progress-percentage sorting. Static Kotlin delimiter/string/import/wiring checks and Python simulations of the new tests passed. Android Gradle build and JVM unit tests were **not** executed locally (JDK, Gradle, and Android SDK are not installed in this container).

---

## [2026-12-21] — Click-Based Opaque Course Organizer, Compact Deck Counters & Cram Scoring Fix
- **Root Causes Fixed:**
  1. **Cram Scoring Always Zero (`CramSessionDao.kt`, `ReviewerScreen.kt`, `CramSessionEngineTest.kt`):**
     - `CramQuestionStateEntity` defines `ForeignKey(..., onDelete = ForeignKey.CASCADE)` referencing `cram_sessions(id)`, while `CramSessionDao.upsertSession` / `upsertSessions` used `@Insert(onConflict = OnConflictStrategy.REPLACE)`. In SQLite, `INSERT OR REPLACE` deletes and re-inserts the parent row on primary key conflict, firing `ON DELETE CASCADE` and wiping all saved `cram_question_states` rows on every session update (causing `completeCramSession` to read an empty list and finalize RIGHT/WRONG/score/accuracy as `0`). Replaced with Room `@Upsert` (`INSERT ... ON CONFLICT DO UPDATE`), matching `NoteDao`.
     - In `PersistentMcqCramReviewer`, tapping an MCQ choice previously passed `autoEval` directly into `onSelectChoice`, auto-scoring before rationale reveal and manual confirmation. Now passes `autoEvaluation = null` so scores update exactly once when the user marks RIGHT or WRONG (and fixed the redundant `isMcqCard && mcqMetadata != null` warning in `ReviewerScreen.kt`).
  2. **Transparent Organizer & Long-Press Requirement (`LearningHistoryScreen.kt`, `AnalyticsEngine.kt`):**
     - `CourseTopicsOrganizerDialog` wrapped its content in `RushModernCard`, which renders semi-transparent glass gradients on glossy themes (including the default Black Glossy theme), allowing the screen behind the dialog to bleed through. Replaced with a 100% opaque rounded `Surface` (`RoundedCornerShape(24.dp)`, `tonalElevation = 0.dp`, `shadowElevation = 12.dp`) and opaque rounded `Surface` grid tiles for both light and dark themes, plus opaque `containerColor` on `selectedCategoryProgress` and `selectedDetail` `AlertDialog`s.
     - Replaced `combinedClickable` long-press on Course category cards with normal single `clickable` opening `CourseTopicsOrganizerDialog` consistently across all Courses (hint updated to `"Tap for N topic(s)"` / `"Tap for decks"`).
     - Hardened `AnalyticsEngine.resolveTopicEntitiesForCourse` and `CourseTopicsOrganizerDialog` against redundant self-named `GENERAL` child duplicates, and displayed associated Course decks directly in a 2-column grid when a Course has no subordinate Topics.
     - Fixed the redundant `cat.categoryId != null` compiler warning in `LearningHistoryScreen.kt`.
  3. **Expanding Subdeck Cards & Counter Format (`DeckCard.kt`, `DeckDetailScreen.kt`):**
     - Added shared `CompactDeckCounters` composable displaying color-coded single-line `0 / 0 / 0` counters (Blue New / Orange Learning / Green Review) and reused it in both `DeckCard` (Subdecks) and `MainDeckGridTile` (Home major decks).
     - Constrained `DeckCard` metadata row with `fillMaxWidth()`, `maxLines = 1`, `softWrap = false`, and `weight(1f, fill = false)` on category path, and removed `scaleX = 1.02f` / `scaleY = 1.02f` horizontal scaling during Subdeck drag/long-press in `DeckDetailScreen.kt`.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/data/local/dao/CramSessionDao.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/ReviewerScreen.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/LearningHistoryScreen.kt`
  - `app/src/main/java/com/rush/flashcards/domain/AnalyticsEngine.kt`
  - `app/src/main/java/com/rush/flashcards/ui/components/DeckCard.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/DeckDetailScreen.kt`
  - `app/src/test/java/com/rush/flashcards/CramSessionEngineTest.kt`
  - `app/src/test/java/com/rush/flashcards/AnalyticsEngineTest.kt`
  - `CHANGELOG.md`
- **Database / Migration Impact:** None (schema v14 unchanged; `@Upsert` only changes conflict resolution from `DELETE+INSERT` to `UPDATE`).
- **Verification:** SQLite `INSERT OR REPLACE` cascade deletion root cause reproduced via Python `sqlite3`, plus static Kotlin delimiter/string-literal/import/wiring checks and Python logic simulations on modified unit tests. Android Gradle build and JVM unit tests were **not** executed locally (JDK, Gradle, and Android SDK are not installed in this container).

## [2026-12-20] — Global Reverse Navigation Controller & Exact Two-Column Topic Organizer Grid
- **Root Causes Fixed:**
  1. **Session Reset & Stale Reverse Ownership (`ReviewerScreen.kt`, `MainActivity.kt`):** Recall/non-persistent Cram previously keyed `sessionId`, `activeQueue`, `index`, and `promptStates` on raw `cards` list equality, so Room emitting updated FSRS fields could reset the active session and clear state. Global `onClearPreviousAction` lacked owner scoping, allowing a disposing reviewer route to clear a newly registered route's Reverse button. `PersistentMcqCramReviewer` depended on async Room `currentIndex` round-trips, causing rapid double-Reverse to read a stale index.
  2. **Duplicated Practice Writes on Revisit (`ReviewerScreen.kt`):** Reversing back and tapping Next re-invoked `onRecordCramPractice`. Added per-session `practicedCardIds` deduplication and kept Reverse strictly side-effect-free (no FSRS write, score update, or skip flag).
  3. **3-Column Tablet Layout & Multi-Course Legacy Topic Counts (`LearningHistoryScreen.kt`, `AnalyticsEngine.kt`):** `CourseTopicsOrganizerDialog` switched to 3 columns when `maxWidth >= 560.dp`. Replaced with a real two-column `LazyVerticalGrid(columns = GridCells.Fixed(2))` inside a `RoundedCornerShape(24.dp)` popup with `BackHandler` dismissal, and scoped `deckIds`/`deckCount` strictly to `courseId` in `buildCourseTopicProgressItems` even for legacy shared topics.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/domain/SessionNavigationController.kt` (NEW)
  - `app/src/test/java/com/rush/flashcards/SessionNavigationControllerTest.kt` (NEW)
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/ReviewerScreen.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/LearningHistoryScreen.kt`
  - `app/src/main/java/com/rush/flashcards/domain/AnalyticsEngine.kt`
  - `CHANGELOG.md`
- **Database / Migration Impact:** None (uses existing Room schema v14 relationships).
- **Verification:** Python static Kotlin delimiter/string-literal/import/wiring checks passed on all modified/created `.kt` files; Android Gradle build and JVM unit tests were **not** executed in this container (JDK, Gradle, and Android SDK are not installed).

## [2026-12-20] — Fix Course Long-Press Topic Organizer (Room Wiring, Legacy Topics, Press Feedback & Packaging Sync)
- **Root Causes Fixed:**
  1. **Stale `rush-android-project.zip`:** Verified that `rush-android-project.zip` did not include the previous `LearningHistoryScreen.kt` organizer changes (`has_organizer=False`), causing pushed builds from that archive to lack the feature entirely. Synced all updated files into both `rush-changes-only.zip` and `rush-android-project.zip`.
  2. **Cross-Course Deck Fallback Bug (`LearningHistoryScreen.kt`):** Removed `.ifEmpty { categoryMatches }` from `matchingDecksForCategory` so a Course-scoped Topic lookup can never leak decks from another Course.
  3. **Dropped Legacy / Empty Topics (`AnalyticsEngine.kt`, `CategoryDao.kt`, `RushRepository.kt`, `RushViewModel.kt`):** Added `CategoryDao.observeTopicsByCourse` / `getTopicsByCourseOnce` querying Room `categories.parentCategoryId = :courseId` (including `GENERAL`-level legacy child topics allowed by `DeckDetailScreen`), exposed `RushRepository.getTopicsForCourse` + `RushViewModel.selectedCourseTopics` keyed by `courseId`, and added shared `AnalyticsEngine.resolveTopicEntitiesForCourse` + `buildCourseTopicProgressItems` so empty topics show `0%` progress and legacy `categoryId` fallback links are preserved without cross-course mixing.
  4. **Press & Long-Press Gesture Feedback (`LearningHistoryScreen.kt`):** Added explicit `MutableInteractionSource`, `LocalIndication.current`, `highlighted` border/fill, and subtle press scale across the entire Course card surface and Topic organizer tiles, keyed `CourseTopicsOrganizerDialog` by `course.categoryId` to prevent flashing another Course's topics/scroll state, and enabled explicit `dismissOnBackPress` / `dismissOnClickOutside`.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/data/local/dao/CategoryDao.kt`
  - `app/src/main/java/com/rush/flashcards/data/repository/RushRepository.kt`
  - `app/src/main/java/com/rush/flashcards/domain/AnalyticsEngine.kt`
  - `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/LearningHistoryScreen.kt`
  - `app/src/test/java/com/rush/flashcards/AnalyticsEngineTest.kt`
  - `CHANGELOG.md`
- **Database / Migration Impact:** None (uses existing Room schema v14 `categories.parentCategoryId` and `decks.{courseCategoryId, topicCategoryId, categoryId}` columns).
- **Verification:** Python static Kotlin delimiter/string-literal/import/wiring checks passed on all modified `.kt` files; Android Gradle build and JVM unit tests were **not** executed in this container (JDK, Gradle, and Android SDK are not installed).

## [2026-12-20] — Top-Bar Reverse Button Reuse & Course Long-Press Topic Grid Organizer
- **Summary:**
  1. **Original Top-Bar Reverse Button (`MainActivity.kt`, `ReviewerScreen.kt`):** Reused the existing `TopAppBar` Undo/Reverse `IconButton` (`Icons.AutoMirrored.Rounded.Undo`) on `REVIEWER`, `REVIEW_MAIN_DECK`, and `REVIEW_CRAM` routes to return to the immediately preceding card in Recall and Cram (Flashcards + MCQ) while preserving card state, answer visibility, selection, evaluation, and `StudyTimerBar` timer state. Removed the duplicate bottom `"Previous"` / `"Previous Card"` buttons across Recall, non-persistent Cram, persistent Cram, and the Recall completion screen. Stopped Recall completion from immediately triggering `onRefreshDue()` (which could wipe the queue before reversing back from the last card), serialized rapid Recall re-ratings with a `Mutex` + `latestHistoryIdByPrompt`, and kept global `vm::undo` unchanged on all non-reviewer routes.
  2. **Long-Press Course Topic Grid Organizer (`AnalyticsEngine.kt`, `LearningHistoryScreen.kt`, `AnalyticsEngineTest.kt`):** Added backward-compatible `deckIds` and `courseCategoryIds` fields to `CategoryLearningProgress` so Topics stay strictly scoped to their owning Course (including inherited subdecks). In `Categorical Learning Progress`, hid course-owned Topics from the default `All` view (keeping `Programs`, `Courses`, and `Topics` filter chips intact), added long-press (`combinedClickable`) on Course items with a subtle `"Hold for N topics"` hint, and built a lightweight responsive `CourseTopicsOrganizerDialog` grid showing each Topic's segmented progress bar, studied count, mastery breakdown, and deck count. Tapping a Topic linked to a single deck dismisses the organizer and navigates straight to that deck; multi-deck or long-pressed Topics open the scoped Topic deck breakdown dialog.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/ReviewerScreen.kt`
  - `app/src/main/java/com/rush/flashcards/domain/AnalyticsEngine.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/LearningHistoryScreen.kt`
  - `app/src/test/java/com/rush/flashcards/AnalyticsEngineTest.kt`
  - `CHANGELOG.md`
- **Database / Migration Impact:** None (reuses existing Room schema v14 and relationships).
- **Verification:** Python static Kotlin delimiter/string-literal/import checks run on all modified `.kt` files; Android Gradle build and JVM unit tests were **not** executed in this container (JDK, Gradle, and Android SDK are unavailable).

## [2026-12-20] — Cram Scoring, Reversible Navigation, Timer Auto-Reveal, 3-Tier Categorization, Study Indicators & `.rush` v4 Compatibility
- **Summary:**
  1. **Unified Flashcard & MCQ Cram Scoring (`CramSessionEngine`, `ReviewerScreen`, `RushViewModel`, `RushRepository`, `DeckDetailScreen`, `MainActivity`):** Fixed Cram scoring remaining zero by routing both Flashcard and Multiple Choice Cram through persistent `CramSessionEntity` (`cardFilterKey`) and `CramQuestionStateEntity` (`isSkipped`), scoring MCQ selections immediately via `applyChoiceSelection`, supporting Flashcard & MCQ RIGHT/WRONG grading via `applyManualEvaluation`, tracking skipped/unanswered items separately via `markQuestionSkippedIfUnevaluated`, deduplicating by `cardId` on revisits/edits, and presenting `CramResultsScreen` for both formats.
  2. **Reversible Previous-Question Navigation (`ReviewerScreen`, `RushRepository`, `RushViewModel`):** Added snapshot-backed Previous/Next navigation (`SessionCardUiSnapshot`) across Recall and Cram (Flashcards + MCQ) restoring card, answer visibility, selected choice, rationale reveal, FSRS rating (`recordOrReplaceReview`), and Cram evaluation without duplicating cards, advancing the queue accidentally, or crashing at `index == 0`.
  3. **Cram Timer Expiration & Automatic Answer Reveal (`StudyTimerBar`, `ReviewerScreen`):** Paused countdown on answer/rationale reveal and triggered automatic answer/rationale reveal once when the per-question timer reaches `0` without auto-skipping (`onTimeExpired`), allowing full review before advancing or skipping.
  4. **3-Tier Deck Categorization (`Program -> Course/Subject -> Topic -> Deck`):** Added `CategoryLevel` (`PROGRAM`, `COURSE`, `TOPIC`, `GENERAL`), duplicate prevention per `(parentCategoryId, level)`, deck tier links (`programCategoryId`, `courseCategoryId`, `topicCategoryId` with legacy `categoryId` fallback), `DeckOrganizer.buildDeckCategorizationLabel`, `AnalyticsEngine.buildCategoryProgress` level rollups (`studiedCards`, `learnedCards`, `difficultCards`, `needsReviewCards`), and UI selectors/filters in `CategoriesScreen`, `CreateScreen`, `AllDecksScreen`, `DeckDetailScreen`, `DeckCard`, and `LearningHistoryScreen`.
  5. **Study Indicators (`New / Learning / Review`):** Tracked `newCards`, `learningCards` (`LEARNING` + `RELEARNING`), and `reviewCards` (`REVIEW`) across `DeckWithStats` and `DeckModeStats`, displayed cleanly alongside Due on `DeckCard`, `MainDeckGridTile`, and `DeckDetailScreen`.
  6. **`.rush` v4 Compatibility & Staged Google Drive Sync Validation:** Bumped `ApkjManifest` to `CURRENT_VERSION = 4` (`MIN_SUPPORTED_VERSION = 1`, `programCount`, `courseCount`, `topicCount`) with full backward-compatible reading of legacy v1–v3 `.rush`/`.apkj`/`.rushfile` packages, added pre-upload archive validation (`RushRepository.validateRushArchiveFile`), and staged `RUSH/Sync` uploads through a hidden temp file with size/MD5 verification and atomic promotion to `rush_sync_latest.rush` isolated from `RUSH/Backups`.
- **Follow-Up Audit Hardening:**
  - `RushViewModel.kt`: Serialized all persistent Cram Room writes through `cramWriteMutex` (`Mutex`) and prevented stale `IN_PROGRESS` write-backs from reverting a `COMPLETED` session (eliminating finish-vs-skip race on the final card).
  - `CramSessionEngine.kt`: Cleared `evaluation`/`evaluatedAt` when `selectedChoiceLabel` is explicitly set to `null` while preserving manual evaluations when `autoEvaluation == null`.
  - `StudyTimerBar.kt`: Preserved per-card remaining seconds and expired status per `sessionKey` so revisiting a timed-out or manually stopped card shows `"Time's up"` or the stopped second count instead of resetting to full `durationSec`, and never re-fires expiration.
  - `ReviewerScreen.kt`: Broke down `"Skipped / Unanswered"` into separate skipped and unanswered counts in the `CramResultsScreen` summary banner.
  - `RushRepository.kt`: Excluded soft-deleted categories (`deletedAt != null`) from duplicate checks in `createCategory` and `renameCategory`.
  - `DeckDetailScreen.kt`: Cleared conflicting child Course/Topic selections when switching to a different Program or Course in the Categorize Deck dialog.
  - `CramSessionEngineTest.kt`: Added test verifying null-choice clearing and unkeyed MCQ manual evaluation preservation.
- **Database / Migration Impact:** Bumped `RushDatabase` `version = 13` -> `14` (`MIGRATION_13_14` adding `categories.level`, `decks.{programCategoryId, courseCategoryId, topicCategoryId}` + indexes, and `cram_question_states.isSkipped`).
- **Verification:** Extended unit tests (`CramSessionEngineTest`, `AnalyticsEngineTest`, `DeckOrganizerTest`, `ApkjBackupManagerTest`, `GoogleDriveBackupCoordinatorTest`) and ran Python static delimiter/string-literal/import audits across modified Kotlin files; **no Gradle build or JVM test execution was run** in this container (JDK, Gradle, and Android SDK are not installed).

## [2026-12-19] — Separate Google Drive Sync & Manual Backup Folders (`RUSH/Sync` & `RUSH/Backups`)
- **Summary:** Separated Google Drive automatic sync and manual snapshot backups into dedicated `RUSH/Sync` and `RUSH/Backups` subfolders with persisted reusable folder IDs (`KEY_ROOT_FOLDER_ID`, `KEY_SYNC_FOLDER_ID`, `KEY_BACKUPS_FOLDER_ID`) while keeping single-file self-contained `.rush` v3 sync (embedded categories, FSRS metadata, notes, and media with zero `.rushmeta.json` sidecar). Automatic sync (`syncNow(isAuto = true)`) updates `RUSH/Sync/rush_sync_latest.rush` in place using `computeSyncContentDigest` deduplication (ignoring volatile ZIP timestamps and `BACKUP_SYNCED` activity logs), migrates stale legacy `KEY_SYNC_FILE_ID` values on upgrade, and isolates sync discovery strictly to `RUSH/Sync` + legacy rolling sync files. Manual Backup (`backupNow()`) creates timestamped `.rush` snapshots inside `RUSH/Backups` using exact `HH-mm-ss_DD-MM-YYYY RUSH Backup.rush` naming with collision suffixes, never overwriting previous backups. Added session-level folder verification (`hierarchyVerifiedThisSession`), trashed/missing folder recovery, writable duplicate-folder preference, and parent validation while preserving legacy root backup discovery, restore, mass import, and account selection.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/data/drive/{GoogleDriveModels.kt,GoogleDriveApiClient.kt,GoogleDriveBackupCoordinator.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/screens/SettingsScreen.kt`
  - `app/src/test/java/com/rush/flashcards/GoogleDriveBackupCoordinatorTest.kt`
  - `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` version unchanged; settings keys persisted via `app_settings`).
- **Verification:** Python static `PATH-MAP` reconstruction, Kotlin delimiter/call-site checks, and updated web unit tests/lint/build; **no Android Gradle build or JUnit execution run** in this container (no JDK/Gradle/Android SDK installed).

## [2026-12-19] — Self-Contained `.rush` Sync with Embedded Deck Categories (No Sidecar JSON)
- **Summary:** Eliminated the separate `.rushmeta.json` sidecar upload during `.rush` Google Drive sync/backup and embedded complete deck category counts (`categoryCount`, `categorizedDeckCount`) directly in `.rush` `manifest.json` alongside the existing full `CategoryEntity` definitions and deck/card `categoryId` links in `payload.json` (no payload duplication, no DB migration, format stays v3). Unified category merging across `importRushArchive`, `restoreFromPayload`, `restoreFromRushSyncPayload`, and `restoreFullBackup` via `mergeCategoriesInTransaction(...)` (topological parent-first ordering, sibling same-name preservation across distinct parents, in-place restoration of soft-deleted local categories via `CategoryDao.getAllIncludingDeletedOnce()`, deck/card `categoryId` remapping, and missing-category backfill for existing active decks) and fixed `restoreFromApkgSyncBackup`/`validateAndInspectApkgBackup` to always treat `.rush`'s embedded `payload.json` as authoritative so Categorical Learning Progress / Statistics always reflects imported decks. Applied matching manifest, legacy-archive fallback, and topological category-merge hardening on Web (`src/utils/rushfileEngine.ts`, `src/components/ExportImportViews.tsx`).
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/data/backup/{ApkjFormat.kt,ApkjBackupManager.kt}`
  - `app/src/main/java/com/rush/flashcards/data/local/dao/CategoryDao.kt`
  - `app/src/main/java/com/rush/flashcards/data/drive/{RushSyncMetadata.kt,GoogleDriveBackupCoordinator.kt}`
  - `app/src/main/java/com/rush/flashcards/data/repository/RushRepository.kt`
  - `app/src/test/java/com/rush/flashcards/{ApkjBackupManagerTest.kt,RushSyncMetadataTest.kt,AnalyticsEngineTest.kt}`
  - `src/utils/{rushfileEngine.ts,rushfileEngine.test.ts}`, `src/components/ExportImportViews.tsx`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` version unchanged; `.rush` `CURRENT_VERSION = 3`, `MIN_SUPPORTED_VERSION = 1`).
- **Verification:** Web `node:test` suite, TypeScript lint, production build, and Python static Kotlin delimiter/call-site audits run; **no Android Gradle build or JUnit execution run** in this container (no JDK/Gradle/Android SDK installed).

## [2026-12-19] — Global Black Glossy Icon, Branding & Default Theme Update
- **Summary:** Adopted the attached **Black Glossy** (`dark_glassy_gloss`) adaptive vector XML (`ic_launcher_*_dark_glossy_black`) as the official default icon and theme for RUSH and `.rush` files across Android and web, replacing Soft Apricot as the default. Updated `AndroidManifest.xml` (`.MainActivityDarkGlassyGloss` enabled by default), `mipmap-anydpi-v26/{ic_launcher.xml,ic_launcher_round.xml}`, `res/drawable/ic_rush_file_icon.xml`, `res/drawable/ic_launcher_background.xml`, all 7 Compose-compatible `res/drawable-anydpi-v26/ic_rush_icon_*.xml` vectors, `res/values/themes.xml`, `RushLauncherIconManager`, `Theme.kt` (`Black Glossy`, default fallback `DARK_GLASSY_GLOSS`), `RushThemePreferences`, `MainActivity`, `RushSurface`, and `ThemeTest`.
- **Affected Files:**
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/res/mipmap-anydpi-v26/{ic_launcher.xml,ic_launcher_round.xml}`
  - `app/src/main/res/drawable/{ic_rush_file_icon.xml,ic_launcher_background.xml,ic_adaptive_bg_dark_glassy_gloss.xml}`
  - `app/src/main/res/drawable-anydpi-v26/{ic_adaptive_fg_dark_glassy_gloss.xml,ic_rush_icon_*.xml}`
  - `app/src/main/res/values/themes.xml`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/components/RushSurface.kt`
  - `app/src/main/java/com/rush/flashcards/ui/theme/{Theme.kt,RushLauncherIconManager.kt,RushThemePreferences.kt}`
  - `app/src/test/java/com/rush/flashcards/ThemeTest.kt`
- **Database / Migration Impact:** None.
- **Verification:** Web SVG/vector generation, unit tests, lint, build, and headless Chromium visual checks run; **no Android Gradle build or JUnit execution run** in this container.

## [2026-12-19] — Native `.rush` Default Format, 35 Adaptive Launcher Icon XMLs & `.rush` File Icon
- **Summary:**
  - **Native `.rush` Default Format (`RUSH_NATIVE_ARCHIVE` v3):** Replaced `.apkg` / `.apkj` as the default native RUSH file format for exports, backups, sharing, and Google Drive sync (`rush_sync_latest.rush` rolling sync + `YYYY-MM-DD hh-mm-ss AM/PM RUSH.rush` dated backups). Reused and extended `ApkjFormat` (`FORMAT_ID = "RUSH_NATIVE_ARCHIVE"`, `CURRENT_VERSION = 3`), `ApkjBackupManager` (metadata flags including `includeProgress`, SHA-256 `RushAttachmentDigest` entries, binary note attachments, decks/subdecks, `BASIC`/`CLOZE`/`MULTIPLE_CHOICE` cards, categories + hierarchy + assignments, FSRS/cram progress + `reviewHistory`, `cardImages`, `deckNotes`, diagnostic sessions, cram sessions, activity logs, and non-sync settings), `DeckExporter` (`ExportFormat.RUSH` first), `ApkgPackageManager` (`DetectedPackageType.RUSH`), `RushSyncMetadata`, and `GoogleDriveBackupCoordinator`.
  - **Preserved `.apkg` & Legacy Compatibility:** Kept `.apkg` import/export (including Anki SQLite `collection.anki2`, Zstd `collection.anki21b`, `rush_categories_meta.json`, and `rush_notes_meta.json`) alongside legacy `.apkj` (`RUSH_APKJ_ARCHIVE`) and `.rushfile` (`RUSH_FULL_ARCHIVE`) archive imports.
  - **35 Adaptive Launcher Icon XMLs & Vector `.rush` File Badge:** Mapped all 35 attached XML adaptive launcher assets (foreground, background, monochrome, and round/standard mipmap configs across all 7 RUSH themes) into `PATH-MAP`, updated `AndroidManifest.xml`, added `res/drawable/ic_rush_file_icon.xml`, and added `RushFileIconBadge` in `RushSurface.kt` across `ExportScreen`, `ImportScreen`, `DeckDetailScreen`, `SettingsScreen`, and `RecentlyStudiedScreen`.
- **Affected Files:**
  - `app/src/main/AndroidManifest.xml`, `app/src/main/res/drawable/ic_rush_file_icon.xml`, `app/src/main/res/mipmap-anydpi-v26/{ic_launcher.xml,ic_launcher_round.xml}`, 35 theme adaptive launcher XMLs (`ic_launcher_*`), and `PATH-MAP_b789603b.txt`
  - `app/src/main/java/com/rush/flashcards/data/backup/{ApkjFormat.kt,ApkjBackupManager.kt}`
  - `app/src/main/java/com/rush/flashcards/data/export/{ApkgPackageManager.kt,DeckExporter.kt}`
  - `app/src/main/java/com/rush/flashcards/data/drive/{GoogleDriveModels.kt,GoogleDriveApiClient.kt,RushSyncMetadata.kt,GoogleDriveBackupCoordinator.kt}`
  - `app/src/main/java/com/rush/flashcards/data/repository/RushRepository.kt`
  - `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`
  - `app/src/main/java/com/rush/flashcards/ui/components/{RushIcons.kt,RushSurface.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{ExportScreen.kt,ImportScreen.kt,DeckDetailScreen.kt,SettingsScreen.kt,RecentlyStudiedScreen.kt}`
  - `app/src/test/java/com/rush/flashcards/{ApkjBackupManagerTest.kt,ApkgPackageManagerTest.kt,DeckExporterTest.kt,RushSyncMetadataTest.kt,GoogleDriveBackupCoordinatorTest.kt}`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `README.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 12`).
- **Verification:** Reconstructed full Android workspace via `.github/workflows/build-android-apk.yml` `PATH-MAP` script (241 files), validated all 69 XML resources and 129 Kotlin files with 0 missing imports/resources; verified web app `.rush` unit tests (`14/14` passing), Vite build + `tsc --noEmit`, and Playwright Chromium export/import round-trips. **Android Gradle build (`assembleDebug`) and JUnit suite (`testDebugUnitTest`) were not run locally** because JDK, Gradle, and the Android SDK are not installed in this container (CI runs via `.github/workflows/build-android-apk.yml`).

---

## [2026-12-17] — MCQ Cram White Selection, Manual RIGHT/WRONG Evaluation, Session Recovery & Results; Read-Only Deck Notes & Word-Style Navigation Pane
- **Summary:**
  - **MCQ Cram Selection & Manual Evaluation:** Removed automatic green/red highlighting when selecting an answer or revealing rationale in Multiple Choice Cram; selected options now display a crisp white outline, white outer glow, and selection dot that remain visible after revealing rationale. Added **WRONG** (left, red) and **RIGHT** (right, green) manual evaluation buttons after rationale reveal, applying red/green evaluation styling only after manual evaluation and allowing evaluation changes without duplicate scoring records.
  - **Persistent MCQ Cram Session Recovery & Results:** Added Room persistence (`cram_sessions` and `cram_question_states` with `UNIQUE(sessionId, cardId)`), `CramSessionEngine`, backup/sync payload support (`ApkjPayload`, `RushSyncPayload`), and a **CONTINUE** / **RESET** recovery popup when starting Multiple Choice Cram with an unfinished session for that deck/difficulty filter scope. **CONTINUE** restores exact queue order, index, selected answer, rationale visibility, prior evaluations, and score; **RESET** starts fresh from 0; completed sessions never trigger recovery. Added the Cram Results screen showing Total Questions, Correct, Wrong, Final Score (`X/100`), and Accuracy percentage (counting only manually evaluated answers), with **REVIEW ANSWERS** (including inline RIGHT/WRONG re-evaluation), **RESTART**, and **BACK TO DECK**.
  - **Deck Notes Read-Only Editing & Word-Style Navigation Pane:** Switched Deck Notes to open in read-only mode by default (`isPreviewMode = true`), removed 350ms debounced/dispose auto-save overwrites, locked title/captions/tables/attachment deletions in read-only mode, added explicit **Edit** and **Save** actions (returning to read-only after saving), and added an Unsaved Changes (**Save** / **Discard** / **Cancel**) guard on exit. Added `NoteOutlineManager` and a collapsible right-docked `DeckNotesNavigationPane` (hidden by default, toggled from the right side of the Notes top bar) with strict Markdown `# ` / `## ` / `### ` heading detection on typing or pasting (never misclassifying ordinary paragraphs or `#hashtags`), hierarchical H1–H3 indentation, duplicate-heading safety via `NoteBlock.id`, click-to-scroll, live outline updates, and active-section highlighting.
- **Affected Files (Created / Modified / Deleted):**
  - **Created:**
    - `app/src/main/java/com/rush/flashcards/data/local/entity/CramSessionEntity.kt`
    - `app/src/main/java/com/rush/flashcards/data/local/dao/CramSessionDao.kt`
    - `app/src/main/java/com/rush/flashcards/domain/CramSessionEngine.kt`
    - `app/src/main/java/com/rush/flashcards/domain/NoteOutlineManager.kt`
    - `app/src/test/java/com/rush/flashcards/CramSessionEngineTest.kt`
    - `app/src/test/java/com/rush/flashcards/NoteOutlineManagerTest.kt`
  - **Modified:**
    - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
    - `app/src/main/java/com/rush/flashcards/data/backup/ApkjBackupManager.kt`
    - `app/src/main/java/com/rush/flashcards/data/backup/ApkjFormat.kt`
    - `app/src/main/java/com/rush/flashcards/data/drive/RushSyncMetadata.kt`
    - `app/src/main/java/com/rush/flashcards/data/local/RushDatabase.kt`
    - `app/src/main/java/com/rush/flashcards/data/local/entity/Converters.kt`
    - `app/src/main/java/com/rush/flashcards/data/repository/RushRepository.kt`
    - `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`
    - `app/src/main/java/com/rush/flashcards/ui/components/NoteComponents.kt`
    - `app/src/main/java/com/rush/flashcards/ui/navigation/RushRoutes.kt`
    - `app/src/main/java/com/rush/flashcards/ui/screens/DeckDetailScreen.kt`
    - `app/src/main/java/com/rush/flashcards/ui/screens/DeckNotesScreen.kt`
    - `app/src/main/java/com/rush/flashcards/ui/screens/ReviewerScreen.kt`
    - `CHANGELOG.md`
  - **Deleted:** None
- **Database / Migration Impact:** Bumped `RushDatabase` `version = 11` -> `12` with `MIGRATION_11_12` creating `cram_sessions` and `cram_question_states` (`CASCADE` foreign keys and `UNIQUE` index on `(sessionId, cardId)`).
- **Verification:** Added JVM unit tests (`CramSessionEngineTest`, `NoteOutlineManagerTest`) and verified delimiter balance, Room `MIGRATION_11_12` schema parity, route/ViewModel/screen signatures, and ZIP archive integrity via Python static checks; **Android Gradle build and JUnit test execution were not run** because JDK, Gradle, and the Android SDK are not installed in this container.

---

## [2026-12-17] — Rounded App Icons, APKG Icon & Categorization/Notes Packaging, Full MCQ Answer Reveal & Offline Deck Notes
- **Summary:** Standardized Material icons across all screens and UI components to crisp `Icons.Rounded.*` and `Icons.AutoMirrored.Rounded.*` alongside uniform `2.0f`-stroke `RushIcons`. Integrated exact APKG icon asset (`app/src/main/assets/rush_apkg_icon.webp`) via `RushApkgIconBadge` and `.apkg` archive bundling; upgraded APKG export/backup to automatically include RUSH categorization (`rush_categories_meta.json`: category hierarchy, decks, cards) and deck-scoped notes + `rush_notes_media/*` without prompting on export, while showing `Include Categorization` vs `Skip Categorization` on APKG import only when categorization metadata is detected. Enhanced `ReviewerScreen` post-answer MCQ reveal (`buildMcqBackRevealSections`) to show distinct `Answer Details`, `Rationale`, `Notes`, and back-side images cleanly below unchanged green/red option highlights. Added Offline Notes Per Deck (`RushDatabase` v11 `deck_notes`, `MIGRATION_10_11`, `NoteDao`, `NoteAttachmentStorage` SHA-256 deduplication, `NoteDocumentParser` DOCX/DOC/PDF extraction, `NoteComponents` with lazy `PdfRenderer` + bounded `LruCache` viewer and editable tables/images, `DeckNotesScreen`, and `Icons.Rounded.MenuBook` entry point directly below `MoreVert` on `DeckDetailScreen`).
- **Affected Files:**
  - `app/src/main/assets/rush_apkg_icon.webp`, `app/src/main/res/xml/file_paths.xml`
  - `app/src/main/java/com/rush/flashcards/RushApplication.kt`, `MainActivity.kt`, `ui/RushViewModel.kt`, `ui/navigation/RushRoutes.kt`
  - `app/src/main/java/com/rush/flashcards/data/local/{RushDatabase.kt,NoteAttachmentStorage.kt,dao/NoteDao.kt,entity/DeckNoteEntity.kt}`
  - `app/src/main/java/com/rush/flashcards/data/{export/ApkgPackageManager.kt,importer/NoteDocumentParser.kt,backup/ApkjFormat.kt,backup/ApkjBackupManager.kt,drive/RushSyncMetadata.kt,repository/RushRepository.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/components/{RushIcons.kt,RushSurface.kt,NoteComponents.kt,CardEditorDialog.kt,DeckCard.kt,FormattedCardText.kt,InteractiveMoveBar.kt,LightweightDestinationPicker.kt,MoveListItems.kt,MoveModeContainer.kt,QuizletWebViewDialog.kt,StudyHeatmap.kt,StudyTimerBar.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{DeckDetailScreen.kt,DeckNotesScreen.kt,ReviewerScreen.kt,ImportScreen.kt,ExportScreen.kt,AllDecksScreen.kt,CategoriesScreen.kt,CreateScreen.kt,FavoritesScreen.kt,HomeScreen.kt,LearningHistoryScreen.kt,RecentlyStudiedScreen.kt,SettingsScreen.kt,TrashScreen.kt}`
  - `app/src/test/java/com/rush/flashcards/{ApkgCategoryAndDuplicateTest.kt,DeckNotesAndApkgTest.kt}`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** Bumped `RushDatabase` `version = 10` -> `11` with `MIGRATION_10_11` creating `deck_notes` (`CASCADE` FK to `decks.id` and `deckId`, `deletedAt`, `contentHash` indexes).
- **Verification:** Static Kotlin/XML checks, asset SHA-256 verification, and Vite/TypeScript build & lint verification completed; **no Android Gradle build (`assembleDebug`) or JUnit test execution (`testDebugUnitTest`) was run** in this Node-only environment.

---

## [2026-12-16] — Smart Weekly Diagnostic Assessment, Isolated 60s Timer, Offline Category Classifier & Home Red Due Border
- **Summary:** Implemented the end-to-end Smart Weekly Diagnostic Assessment reusing existing Multiple Choice flashcards (`CardTypeDetector.resolveEffectiveCardType`). Added Room v10 tables (`diagnostic_assessments`, `diagnostic_question_results`) + `MIGRATION_9_10`, `DiagnosticEngine` (45% Difficult / 30% Moderate / 25% Never Taken adaptive mix with dynamic shortfall redistribution, Easy exclusion, <20 handling, pool rotation, `OfflineCategoryClassifier` keyword matcher without duplicate categories, `MIN_CATEGORY_SAMPLE = 3` category performance scoring separated from uncategorized misses, week-over-week trends, recurring mistakes, and deck recommendations), an isolated timestamp-persisted 60s countdown timer (`01:00` -> `00:01`) that marks expired questions Unanswered on resume without altering `StudyTimerBar`/RECALL/CRAM, the `HomeScreen` `Smart Weekly Diagnostic Assessment` card directly beneath `StudyHeatmap` with an outer-only red due border cleared solely upon completion, three diagnostic Compose screens (`DiagnosticIntroScreen`, `DiagnosticAssessmentScreen`, `DiagnosticResultsScreen` with one-tap uncategorized assignment and Open Deck review links), `.apkj` + Google Drive sync support (`RushSyncMetadata`, `ApkjFormat`), and JVM unit tests (`DiagnosticEngineTest`).
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/data/local/RushDatabase.kt` (v10, `MIGRATION_9_10`)
  - `app/src/main/java/com/rush/flashcards/data/local/entity/{Converters.kt,DiagnosticEntity.kt}`
  - `app/src/main/java/com/rush/flashcards/data/local/dao/{CardDao.kt,DiagnosticDao.kt}`
  - `app/src/main/java/com/rush/flashcards/data/backup/{ApkjFormat.kt,ApkjBackupManager.kt}`
  - `app/src/main/java/com/rush/flashcards/data/drive/RushSyncMetadata.kt`
  - `app/src/main/java/com/rush/flashcards/data/repository/RushRepository.kt`
  - `app/src/main/java/com/rush/flashcards/domain/DiagnosticEngine.kt`
  - `app/src/main/java/com/rush/flashcards/ui/{RushViewModel.kt,navigation/RushRoutes.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{HomeScreen.kt,DiagnosticIntroScreen.kt,DiagnosticAssessmentScreen.kt,DiagnosticResultsScreen.kt}`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/test/java/com/rush/flashcards/DiagnosticEngineTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** Bumped `RushDatabase` `version = 9` -> `10` with `MIGRATION_9_10` (ensures `categories.parentCategoryId` if missing, adds `diagnostic_assessments` and `diagnostic_question_results` with indexes and `CASCADE` on `assessmentId`).
- **Verification:** Static Kotlin syntax, import/signature checks, and JSZip bundle verification completed; **no Android Gradle build (`assembleDebug`) or JUnit test execution (`testDebugUnitTest`) was run** in this environment.

---

## [2026-12-16] — Zero-Flash Saved Theme Startup, Updated Exterior/Soft Apricot Icons, Adaptive Launcher Sizing & Dark Theme White Typography
- **Summary:** Eliminated the brief Soft Apricot flash on cold start by adding synchronous SharedPreferences persistence (`RushThemePreferences`) alongside Room `app_settings`, gating `MainActivity`'s first Compose render via `RushViewModel.isThemeReady`, and setting the window background & status bar contrast in `MainActivity.onCreate` before `setContent` using the cached theme. Replaced the old foreground icon (`media_a582fc72...`) completely across all launcher and adaptive resources: `ic_rush_icon_soft_apricot.png` now uses the specified Soft Apricot artwork (`step_341_media_6.webp`), and exterior launcher assets (`mipmap-{mdpi..xxxhdpi}/{ic_launcher,ic_launcher_round,ic_launcher_foreground}.png` + seamless warm-apricot `ic_launcher_background.xml`) now use `media_4ad7c7f61e0ae8e9c19ef41af5adea4b.png` filling the launcher aperture cleanly with no white borders. Also preserved full dark-theme white typography contrast, `RushGlassSubSurface` styling across Statistics/DeckDetail/Reviewer/Settings/Import, and an empty overwrite stub at `ui/components/MoveListItems.kt` alongside `ui/move/MoveListItems.kt`.
- **Affected Files:**
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`
  - `app/src/main/java/com/rush/flashcards/ui/theme/{Theme.kt,RushThemePreferences.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/components/{RushSurface.kt,CardEditorDialog.kt,DeckCard.kt,DifficultyIndicatorBar.kt,InteractiveMoveBar.kt,LightweightDestinationPicker.kt,QuizletWebViewDialog.kt,StudyHeatmap.kt,StudyTimerBar.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/move/MoveListItems.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{DeckDetailScreen.kt,LearningHistoryScreen.kt,ReviewerScreen.kt,ImportScreen.kt,SettingsScreen.kt,CreateScreen.kt,ExportScreen.kt}`
  - `app/src/main/res/mipmap-anydpi-v26/{ic_launcher.xml,ic_launcher_round.xml}`
  - `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/{ic_launcher,ic_launcher_round,ic_launcher_foreground}.png`
  - `app/src/main/res/drawable/{ic_adaptive_launcher_*.xml,ic_adaptive_bg_*.xml}`
  - `app/src/main/res/drawable-nodpi/ic_adaptive_fg_*.png`
  - `app/src/test/java/com/rush/flashcards/ThemeTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`).
- **Verification:** Static Kotlin bracket/import checks, XML parsing on manifest and adaptive icon resources, `identify` PNG verification, and JSZip archive tests completed; **no Android Gradle build or JUnit test execution was run** in this environment.

---

## [2026-12-15] — Themes, Per-Theme Bespoke Icons, Dynamic Launcher Switching, Collapsible Panel, and Dark Glassy White Hierarchy
- **Summary:** Replaced the legacy violet launcher icons with the light Soft Apricot icon as default (`ic_rush_icon_soft_apricot.png` + `mipmap-*`), added all 7 custom theme-matched rounded squircle icons (`ic_rush_icon_{soft_apricot,light_glossy_pink,platinum_slate,deep_burgundy,muted_violet,dark_amethyst,dark_glassy_gloss}.png`), updated `RushIconStyle` and `RushBrandIcon` across the Theme Gallery, live preview card, navigation drawer, and Home bar, added `<activity-alias>` launcher switching in `AndroidManifest.xml` + `RushLauncherIconManager` wired into `RushViewModel.setThemeMode`, added 4 new themes including a monochrome smoked-glass `Dark Glassy Gloss` theme with bright/soft/muted white typography & icon hierarchy (zero blue/violet tint), made `SettingsScreen` Theme Customization smoothly collapsible via a `Hide` / `Show Themes` button, and modernized cards, transparent screen `Scaffold`s, backdrops, and rounded shapes using `RushAmbientBackdrop` and `RushModernCard`.
- **Affected Files:**
  - `app/src/main/AndroidManifest.xml`
  - `app/src/main/java/com/rush/flashcards/ui/theme/{Color.kt,Theme.kt,RushLauncherIconManager.kt}`
  - `app/src/main/java/com/rush/flashcards/ui/RushViewModel.kt`
  - `app/src/main/java/com/rush/flashcards/ui/components/{RushSurface.kt,DeckCard.kt}`
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/{HomeScreen,SettingsScreen,DeckDetailScreen,ReviewerScreen,AllDecksScreen,CategoriesScreen,CreateScreen,ExportScreen,ImportScreen,RecentlyStudiedScreen,SearchScreen,TrashScreen}.kt`
  - `app/src/main/res/drawable/{ic_rush_icon_soft_apricot.png,ic_rush_icon_light_glossy_pink.png,ic_rush_icon_platinum_slate.png,ic_rush_icon_deep_burgundy.png,ic_rush_icon_muted_violet.png,ic_rush_icon_dark_amethyst.png,ic_rush_icon_dark_glassy_gloss.png,ic_launcher_background.xml}`
  - `app/src/main/res/mipmap-{mdpi,hdpi,xhdpi,xxhdpi,xxxhdpi}/{ic_launcher,ic_launcher_round,ic_launcher_foreground}.png`
  - `app/src/test/java/com/rush/flashcards/ThemeTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`).
- **Verification:** Static Kotlin/XML inspection across all modified files and visual/transparency inspection of all generated PNG icon assets completed; **no Gradle build or unit test execution was run** in this environment.

---

## [2026-12-15] — RUSH Statistics Targeted Upgrade (Coverage, Frequency & Battery-Health Grid Cards)
- **Summary:** Upgraded `AnalyticsEngine` and `LearningHistoryScreen` while keeping `StudyHeatmap`, `Learning Progress`, `Recommended to Review`, and `Categorical Learning Progress` completely untouched. Added zero-activity deck retention, explicit `availableCards`/`attemptedCards`/`unstudiedCards` tracking across Recall and Cram, separate study coverage (`coveragePercent`) for `Least Reviewed Major Decks` / `Least Reviewed Subdecks`, peer-normalized study frequency (`activityPercent`) for `Most Repeated Major Decks` / `Most Repeated Subdecks`, minimum Recall attempt threshold (`MIN_REVIEWS_FOR_PERFORMANCE = 3`) with `INSUFFICIENT_DATA`/`UNSTUDIED` categories so low-attempt or unstudied decks are never misclassified as strong or weak, and responsive battery-health rounded card grids displaying short `deck.title` names with direct navigation to `deck.id`.
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/domain/AnalyticsEngine.kt`
  - `app/src/main/java/com/rush/flashcards/ui/screens/LearningHistoryScreen.kt`
  - `app/src/test/java/com/rush/flashcards/AnalyticsEngineTest.kt`
  - `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`).
- **Verification:** Static source inspection completed across modified files; **no Gradle build (`assembleDebug`) or unit test execution (`testDebugUnitTest`) was run** in this environment (`java`/`gradle` are not installed).

---

## [2026-12-15] — Interactive MCQ Reviewer Classification Guard, Rounded Icons & Two-Step Study Format Documentation
- **Summary:** Hardened `ReviewerScreen` MCQ classification via `resolveReviewerMcqMetadata(card)` -> `CardTypeDetector.resolveEffectiveCardType(card)` so explicit MCQs and un-overridden legacy `BASIC` MCQs render interactively while manually overridden `BASIC` or `CLOZE` cards (`manualOverride = true`) cannot render as MCQs; updated `StudyCardFilterNavigationTest` with format-filter and legacy/override MCQ classification tests; switched `MainActivity` drawer, top app bar, and sync status icons to `Icons.Rounded.*` / `Icons.AutoMirrored.Rounded.*`; and synchronized project documentation with the active `:app` codebase (including two-step `StudyFormatSelector`, `RushIcons`, interactive `ReviewerScreen` MCQ UI, and explicit missing wrapper/CI file reporting).
- **Affected Files:**
  - `app/src/main/java/com/rush/flashcards/ui/screens/ReviewerScreen.kt` (added `resolveReviewerMcqMetadata(card)` backed by `CardTypeDetector.resolveEffectiveCardType(card)` so manually overridden `BASIC`/`CLOZE` cards never render as MCQs)
  - `app/src/test/java/com/rush/flashcards/StudyCardFilterNavigationTest.kt` (updated `resolveEffectiveStudyCardFilter` assertions for non-null `StudyCardFilter` preservation and added `resolveReviewerMcqMetadata` / `CardTypeDetector.resolveEffectiveCardType` tests for legacy MCQs and manual `BASIC`/`CLOZE` overrides)
  - `app/src/main/java/com/rush/flashcards/MainActivity.kt` (replaced `Icons.Filled.*` / `Icons.AutoMirrored.Filled.*` imports and call sites with `Icons.Rounded.*` / `Icons.AutoMirrored.Rounded.*`)
  - `GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md` (synchronized documentation with active implementation and repository inventory)
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`; known `MIGRATION_8_9` concern preserved as documented).
- **Verification:** Static source inspection completed across `ReviewerScreen.kt`, `CardTypeDetector.kt`, `StudyCardFilterNavigationTest.kt`, `MainActivity.kt`, `DeckOrganizer.kt`, `DeckDetailScreen.kt`, `RushIcons.kt`, and `app/build.gradle.kts`. Updated unit tests in `StudyCardFilterNavigationTest.kt` (21 total test files in `app/src/test/java/com/rush/flashcards/`) were verified statically but **no Gradle build or unit test execution was run** in this environment.

---

## [2026-12-15] — Documentation Synchronization for Expanded Undo/Redo & Flashcards/MCQ Study Filtering
- **Summary:** Synchronized `GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, and `CHANGELOG.md` with the current workspace (`RUSH-ede889b92500ddaf5d4e6a2954b6336708466abe`), documenting the expanded `UndoRedoManager` action set, grouped recording, and transactional undo/redo wiring alongside `StudyCardFilter` (`FLASHCARDS` / `MCQ`) deck stats, route query filtering, and queue filtering. Explicitly recorded that these features are present in the codebase but not build/runtime-verified, that Undo/Redo persistence across app restarts is incomplete, and that the `MIGRATION_8_9` index/column concern remains preserved.
- **Affected Files:**
  - `GEMINI.md`
  - `ARCHITECTURE.md`
  - `FEATURE_STATUS.md`
  - `CHANGELOG.md`
- **Database / Migration Impact:** None (`RushDatabase` remains at `version = 9`); known `MIGRATION_8_9` concern (`index_categories_parentCategoryId` without preceding `ALTER TABLE categories ADD COLUMN parentCategoryId`) preserved as documented.
- **Verification:** Static source inspection completed; **no tests were executed and no Gradle build was run** in this environment.

---

## [Baseline: Commit `ede889b92500ddaf5d4e6a2954b6336708466abe`] — Persistent Project Reference & Consolidated `:app` Baseline
- **Summary:** Established the persistent project documentation system (`GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, `CHANGELOG.md`) at the repository root after auditing the `ede889b9` Android Studio archive. Recorded the consolidated `:app` module architecture, Room v9 schema, Card Type Detection system, and Interactive Move Mode implementation without altering application source code.
- **Affected Files (Documentation Added/Updated):**
  - `GEMINI.md`
  - `ARCHITECTURE.md`
  - `FEATURE_STATUS.md`
  - `CHANGELOG.md`
- **Database / Migration Impact:** Baseline documented at `RushDatabase` `version = 9` (`MIGRATION_2_3` through `MIGRATION_8_9`); no schema changes introduced in this documentation update.
- **Verification:** Archive structure and active `:app` sources verified via static inspection; **no Gradle build or test execution was run** in this environment.

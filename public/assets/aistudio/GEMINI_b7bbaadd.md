# GEMINI.md — Persistent RUSH Development Instructions

## 1. Future Inspection Rules (Mandatory)
1. **Read Docs First:** Always read `GEMINI.md`, `ARCHITECTURE.md`, `FEATURE_STATUS.md`, and `CHANGELOG.md` before starting any new task.
2. **Never Bulk-Scan:** Never automatically inspect the entire project or non-canonical archive directories for every update.
3. **Targeted Inspection Only:** Inspect only the specific files directly related to the requested feature/fix and their immediate dependencies.
4. **Reuse Documented Findings:** Rely on `ARCHITECTURE.md` for module layout, schema, navigation routes, and component relationships instead of re-deriving them.
5. **Skip Unchanged Files:** Do not repeatedly inspect files that have not changed since they were documented.
6. **Expand Only When Needed:** Broaden inspection only when a dependency is unclear, documentation is outdated, or a potential conflict is discovered.
7. **Keep Docs Synchronized:** Update `ARCHITECTURE.md`, `FEATURE_STATUS.md`, and `CHANGELOG.md` (and `GEMINI.md` if conventions change) whenever implementation changes make them outdated.
8. **Optimize for Conciseness:** Keep documentation crisp, factual, and free of speculation so future context usage stays minimal.

---

## 2. Canonical Project & Build Rules
- **Active Module:** `:app` (`app/src/main/` contains 84 production files; `app/src/test/java/com/rush/flashcards/` contains 21 JVM unit test files).
- **Do Not Touch Stale Copies:** Ignore `main/`, `test/`, `RUSH/`, `RUSH-Android/`, `RUSH-Flashcards/`, `rush_manual_move_feature/`, `rush_move_mode_system/`, root `AnalyticsEngine.kt`, `rush_move_mode.patch`, and embedded `.zip` archives unless explicitly asked to clean up the repository.
- **Tech Stack & Tooling:**
  - Kotlin `2.0.20`, AGP `8.5.2`, KSP `2.0.20-1.0.25`, `compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`, JVM `17`.
  - Jetpack Compose (BOM `2024.09.03`), Material 3, Material Icons Extended, Navigation Compose `2.8.2`.
  - Room `2.6.1` (`RushDatabase`, schema `version = 9`), OkHttp `4.12.0`, Kotlinx Serialization `1.7.3`, Coroutines `1.9.0`, `zstd-jni:1.5.6-6`.
- **Missing Wrapper & CI Files:** The repository includes `gradle/wrapper/gradle-wrapper.properties` and `gradle/libs.versions.toml`, but does **not** contain `gradlew`, `gradlew.bat`, `gradle/wrapper/gradle-wrapper.jar`, `app/debug.keystore`, or `.github/` workflows. Do not invent or assume missing wrapper binaries or workflows.
- **Dependency Wiring:** Dependencies are manually instantiated in `RushApplication` (`database`, `imageStorage`, `repository`, `driveBackupCoordinator`) and passed into `RushViewModel` (`AndroidViewModel`). Do not introduce Hilt/Dagger unless explicitly requested.
- **Verification Caveat:** Codebase changes documented in this workspace are **present in the codebase via static inspection only**; no Gradle build or test execution was performed in this environment.

---

## 3. Coding Conventions & Architectural Constraints
- **Identifier Types:** All primary/foreign entity IDs (`CategoryEntity`, `DeckEntity`, `CardEntity`, `CardImageEntity`, `ReviewHistoryEntity`, `ActivityLogEntity`) are `String` UUIDs (`UUID.randomUUID().toString()`). Never introduce `Long` IDs into active Room entities, DAOs, or UI state.
- **Offline-First & Low-RAM (4 GB Device) Safety:**
  - Chunk SQLite `IN (...)` batch queries/updates to `<= 500` IDs (`chunked(500)`).
  - Run analytics, destination indexing, search filtering, and archive parsing on `Dispatchers.Default` or `Dispatchers.IO`—never on the main UI thread.
  - Use paginated card loading (`RushViewModel.ensureDeckCardsLoaded` / `loadMoreDeckCards`, default `pageSize = 60`) for large decks.
- **Soft-Delete Invariant:** `CategoryEntity`, `DeckEntity`, `CardEntity`, and `ReviewHistoryEntity` use `deletedAt: Long?` for Trash recovery. All active queries must exclude soft-deleted rows (`deletedAt IS NULL`).
- **Database Migrations:** Any schema change to Room entities requires bumping `@Database(version = ...)` in `RushDatabase.kt` and adding an explicit `Migration(from, to)` in `RushDatabase.getInstance()`. Preserve the known `MIGRATION_8_9` index/column caveat unless explicitly addressing migrations.
- **Card Classification, Study Format Filtering & Iconography:**
  - Route card creation/editing classification through `CardTypeDetector.detect(...)` / `classifyManually(...)` and effective-type resolution through `CardTypeDetector.resolveEffectiveCardType(card)` so manual `BASIC`/`CLOZE` overrides (`manualOverride = true` in `typeMetadataJson`) are never misclassified or rendered as `MULTIPLE_CHOICE`.
  - Route study-format selection through `StudyCardFilter` (`FLASHCARDS`, `MCQ`), `DeckOrganizer.resolveEffectiveStudyCardFilter(...)`, `DeckOrganizer.computeDeckModeStats(...)`, `DeckDetailScreen` (`StudyFormatSelector`), `ReviewerScreen` (`resolveReviewerMcqMetadata`), and `RushRoutes` `?cardType=` query parameters.
  - Use rounded Material icons (`Icons.Rounded.*` / `Icons.AutoMirrored.Rounded.*`) and standalone curved glyphs in `RushIcons` rather than `Icons.Filled.*` or boxed icon tiles.
- **Undo/Redo Guardrails:**
  - Record reversible domain snapshots via `UndoRedoManager.record(...)` or `UndoRedoManager.recordGrouped(...)` (with `groupKey` and `windowMs`), execute undo/redo inside `UndoRedoManager.withoutRecording { ... }` / `beginApplying()` / `endApplying()`, and keep `@Serializable` `UndoableAction` / `UndoRedoSerializedState` backward-compatible.
  - Note that `UndoRedoManager.serializeState()` and `restoreSerializedState(raw)` exist on `UndoRedoManager`, while persistence across app restarts is currently incomplete.

---

## 4. Preserving Existing Functionality & Anti-Rewrite Rules
- **Independent Hierarchical Decks:** Every deck/subdeck is an independent `DeckEntity` linked via `parentDeckId`. Editing, moving, or deleting a deck must never corrupt unrelated decks, and cycle detection (`DeckOrganizer.collectDescendantDeckIdsIndexed` / `InteractiveMoveValidator`) must always validate reparenting.
- **Unified Backup Naming & Sync Compatibility:** Preserve `GoogleDriveBackupCoordinator.buildStandardBackupFilename(...)` (`YYYY-MM-DD hh-mm-ss AM/PM RUSH.apkg`), `.rushmeta.json` (`RushSyncMetadata`), and idempotent UUID `.apkj` restores.
- **No Unnecessary Rewrites:** Do not rewrite working screens, repositories, or engines when a targeted change suffices. Do not reformat unrelated files or modify untouched functionality.

# RUSH — Offline-First Android Flashcard & Study App

RUSH (`com.rush.flashcards`) is a native Android application built with Kotlin, Jetpack Compose, Material 3, and Room SQLite. Inspired by Quizlet and AnkiDroid, it prioritizes independent hierarchical decks, persistent learning history, portable native `.rush` archives (with full `.apkg`, `.apkj`, and `.rushfile` compatibility), optional Google Drive backup & sync, and full offline functionality on low-RAM Android devices.

## Project Layout
This repository uses the standard single-module Android Gradle structure (`include(":app")`):
- `app/src/main/java/com/rush/flashcards/`: Production Kotlin source code (`data`, `domain`, `ui`).
- `app/src/main/res/` & `app/src/main/AndroidManifest.xml`: App resources, theme-matched vector `<adaptive-icon>` launcher icons, `.rush` vector file badge (`ic_rush_file_icon.xml`), file provider paths, and manifest.
- `app/src/test/java/com/rush/flashcards/`: JVM unit test suites (24 test classes).
- `gradle/libs.versions.toml` & `gradle/wrapper/gradle-wrapper.properties`: Gradle version catalog and wrapper properties.
- **CI Status:** Automated Android APK build workflow is configured at `.github/workflows/build-android-apk.yml`.

## Key Features
- **Independent Hierarchical Decks & Room SQLite Storage (Schema v12)**: Every deck and subdeck has a unique UUID (`parentDeckId` self-referencing hierarchy); editing, moving, or deleting one deck never affects unrelated decks.
- **Spaced Repetition (FSRS) & Cram Study Modes**: Full FSRS scheduling (`NEW`, `LEARNING`, `REVIEW`, `RELEARNING`) alongside non-destructive Cram / Quick Study sessions with persistent session recovery.
- **Navigation-Based Multi-Select Move Mode**: Pre-indexed O(1)/O(N) destination registry (`DestinationSearchIndex`) and debounced bottom-sheet picker (`LightweightDestinationPickerSheet`) for moving decks, subdecks, or flashcards without UI stalls on 4 GB RAM devices.
- **Native `.rush` Format & Preserved `.apkg` Import/Export**: Exports, backs up, syncs, and shares in native `.rush` (`RUSH_NATIVE_ARCHIVE` v3) preserving full metadata, card types, FSRS/cram progress, categories, deck notes, and binary attachments with SHA-256 verification, while retaining full Anki `.apkg` (SQLite `collection.anki2` and Zstd `collection.anki21b`), `.apkj`, and `.rushfile` compatibility.
- **Unified Backup Naming & Google Drive Sync**: Generates standard local-time filenames (`YYYY-MM-DD hh-mm-ss AM/PM RUSH.rush` and rolling `rush_sync_latest.rush`) across manual exports, local snapshots, and Google Drive auto-sync with `.rushmeta.json` companion manifests.
- **Quizlet & Bulk Text/CSV Import**: Imports public Quizlet sets (with HTTP 403 anti-bot fallback) and bulk CSV/TSV/Anki text files with Cloze deletion (`{{c1::...}}`) and inline image support.
- **Study Analytics, Soft-Delete Trash & Undo/Redo**: Daily review heatmap, per-deck accuracy/retention breakdowns, reversible soft-delete trash, and in-session undo/redo.

## Documentation
- [Architecture](ARCHITECTURE.md)
- [Build Instructions (Android Studio & CLI)](BUILD_INSTRUCTIONS.md)
- [Feature Status](FEATURE_STATUS.md)
- [Changelog](CHANGELOG.md)
- [Developer & Agent Guidelines](GEMINI.md)

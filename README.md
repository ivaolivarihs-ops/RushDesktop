# RUSH Changes-Only Package Notes

This package contains **only** the modified and newly added files from the RUSH Flashcards & Deck Notes web application update, preserving original project paths so it can be extracted directly into the repository root.

## Contents

### Modified Files (5)
- `package.json` — Added `jszip` (`^3.10.2`).
- `bun.lock` — Updated lockfile for `jszip`.
- `index.html` — Synced title, meta/OpenGraph tags, and fonts.
- `src/index.css` — RUSH semantic theme tokens and surface/scrollbar styling.
- `src/App.tsx` — Responsive app shell, persistence bootstrap, routing, and state handlers.

### Newly Added Files (21)
- `CHANGELOG.md`
- `README.md`
- `.github/workflows/build-android-apk.yml`
- `src/types/rush.ts`
- `src/data/themes.ts`
- `src/data/seedData.ts`
- `src/utils/sha256.ts`
- `src/utils/noteCodec.ts`
- `src/utils/documentSearch.ts`
- `src/utils/documentSearch.test.ts`
- `src/utils/rushfileEngine.ts`
- `src/utils/rushfileEngine.test.ts`
- `src/utils/storage.ts`
- `src/components/RushSurface.tsx`
- `src/components/DraggableFastScrollbar.tsx`
- `src/components/DocumentViewerModal.tsx`
- `src/components/NoteEditorView.tsx`
- `src/components/DeckNotesView.tsx`
- `src/components/ExportImportViews.tsx`
- `src/components/DeckDetailView.tsx`
- `src/components/ReviewerView.tsx`
- `src/components/SecondaryViews.tsx`

### Deleted Files (0)
- None.

### Excluded (Unchanged or Generated)
Unchanged template files (`.env.example`, `.gitignore`, `metadata.json`, `tsconfig.json`, `vite.config.ts`, `src/main.tsx`) and generated directories (`node_modules/`, `dist/`, `.playwright-cli/`, `.aistudio/`) are excluded from `rush-changes-only.zip` (`rush-full-repo.zip` includes the full repository sources plus Android assets and `.github/workflows/build-android-apk.yml`).

## `.rush` Native Format Overview (v2)
- Archive type: ZIP (`.rush` default; `.apkg`, `.rushfile`, and `.apkj` also supported)
- Format ID: `RUSH_NATIVE_ARCHIVE` (`formatVersion: 2`, `minReaderVersion: 1`; compatible with legacy `RUSH_FULL_ARCHIVE` and `RUSH_APKJ_ARCHIVE`)
- Entries:
  - `manifest.json` — Version metadata, counts, card-type breakdown, payload SHA-256, and attachment manifest (paths, MIME types, sizes, SHA-256 digests).
  - `payload.json` — Categories, decks, cards (`BASIC` / `CLOZE` / `MULTIPLE_CHOICE`), card images, optional review history, and rich Deck Notes JSON.
  - `media/note_attachments/*` and `media/card_images/*` — Original binary PDF/DOC/DOCX files and images (deduplicated by `fileName`).
  - `rush_apkg_icon.webp` — Export icon entry when generating `.apkg` packages.

## Official Icon & Default Theme (`Black Glossy`)
- The official default RUSH identity across web and Android is **Black Glossy** (`dark_glassy_gloss`), built directly from the attached vector XML adaptive launcher icons (`#1C1C20` → `#000000` curved glossy dome with high-contrast silver/chrome emblem).
- Web theme icons live under `public/assets/rush-icons/<theme>.svg`, and the matching Black Glossy `.rush` archive icon lives at `public/assets/rush-icons/rush_file_icon.svg` (paired with Android `app/src/main/res/drawable/ic_rush_file_icon.xml`).
- Soft Apricot remains selectable as an optional alternate theme inside Settings but is no longer the default anywhere.

## Verification & Build
After extracting into the repository root:

```bash
npm install
npx tsx --test src/utils/rushfileEngine.test.ts src/utils/documentSearch.test.ts src/utils/fsrsScheduler.test.ts src/utils/syncEngine.test.ts
npm run lint
npm run build
```

## Windows Desktop (`.exe`) & Cross-Device Sync
See [`docs/WINDOWS_DESKTOP.md`](docs/WINDOWS_DESKTOP.md) for the Electron desktop wrapper, `.rush` v1–v4 compatibility guarantees, FSRS-6 deterministic replay, conflict-resolution dialog, Google Drive folder contract (`RUSH/Sync` & `RUSH/Backups`), and GitHub Actions build workflow (`.github/workflows/build-windows-exe.yml`).

> **Note on Gradle & Windows Packaging:** While this Linux web workspace container does not have JDK/Gradle or Windows `electron-builder` runtimes installed locally, both `.github/workflows/build-android-apk.yml` and `.github/workflows/build-windows-exe.yml` build the Android APK and Windows `.exe` artifacts automatically on GitHub Actions.


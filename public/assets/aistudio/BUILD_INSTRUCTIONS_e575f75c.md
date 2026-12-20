# Building the RUSH Android APK

## Prerequisites
- **Android Studio** (Koala / Ladybug or newer) or **Gradle 8.7+**
- **JDK 17** (Temurin / OpenJDK 17)
- **Android SDK Platform 35** (`compileSdk = 35`, `minSdk = 26`, `targetSdk = 35`)

## Option 1: Build via Android Studio
1. Extract the project ZIP and open the root folder containing `settings.gradle.kts` and `app/` in Android Studio.
2. Allow Gradle to sync and resolve dependencies from `gradle/libs.versions.toml` and `app/build.gradle.kts`.
3. Select **Build → Build Bundle(s) / APK(s) → Build APK(s)**.
4. Locate the debug APK at `app/build/outputs/apk/debug/app-debug.apk`.

## Option 2: Build via Command Line
Because `gradlew`, `gradlew.bat`, and `gradle/wrapper/gradle-wrapper.jar` are not bundled in this repository (only `gradle/wrapper/gradle-wrapper.properties` and `gradle/libs.versions.toml` are included), run a locally installed **Gradle 8.7+** distribution with **JDK 17** and **Android SDK 35** configured:
```bash
gradle testDebugUnitTest --no-daemon --console=plain
gradle assembleDebug --no-daemon --console=plain
```

## CI / GitHub Actions Status
GitHub Actions CI is configured via `.github/workflows/build-android-apk.yml`. It triggers on pushes to any branch, pull requests, and manual `workflow_dispatch` runs. It automatically builds from either:
- A standard Android repository layout (`settings.gradle.kts` + `app/build.gradle.kts` at repo root — provided by `rush-android-project.zip`), or
- A flattened AI Studio repository layout (`public/assets/aistudio/` + `PATH-MAP*.txt` — provided by `rush-changes-only.zip` and `rush-full-repo.zip`).

The workflow sets up JDK 17, Android SDK API 35, and Gradle 8.7, generates `app/debug.keystore` and `app/proguard-rules.pro` if absent, runs `:app:testDebugUnitTest` and `:app:assembleDebug`, and uploads `rush-android-debug-apk` as a workflow artifact.

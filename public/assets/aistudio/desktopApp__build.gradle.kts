import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm") version "2.0.20"
    kotlin("plugin.serialization") version "2.0.20"
    id("org.jetbrains.compose") version "1.7.0"
    id("org.jetbrains.kotlin.plugin.compose") version "2.0.20"
}

group = "com.rush.desktop"
version = "1.0.0"

kotlin {
    jvmToolchain(17)
}

// Reuse pure-Kotlin RUSH Android sources directly so FSRS-6, .rush v4 models,
// CrossPlatformSyncEngine, CardTypeDetector, ClozeParser, Cram, Notes, and Importers
// remain 100% single-source-of-truth between Android and Windows Desktop.
sourceSets {
    main {
        kotlin {
            srcDir("src/main/kotlin")
            srcDir("../app/src/main/java")
            include("com/rush/desktop/**")
            include("com/rush/flashcards/data/local/dao/DaoProjections.kt")
            include("com/rush/flashcards/domain/**")
            include("com/rush/flashcards/data/local/entity/**")
            include("com/rush/flashcards/data/backup/ApkjFormat.kt")
            include("com/rush/flashcards/data/drive/GoogleDriveLinkParser.kt")
            include("com/rush/flashcards/data/drive/RushSyncMetadata.kt")
            include("com/rush/flashcards/data/importer/**")
            include("com/rush/flashcards/data/export/DeckExporter.kt")
            exclude("com/rush/flashcards/data/importer/NoteDocumentParser.kt")
            exclude("com/rush/flashcards/domain/GuideCatalog.kt")
        }
        resources {
            srcDir("src/main/resources")
            srcDir("../app/src/main/res/raw")
            include("timer_expire_pop.wav")
        }
    }
    test {
        kotlin {
            srcDir("../app/src/test/java")
            include("com/rush/flashcards/CrossPlatformSyncEngineTest.kt")
        }
    }
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(compose.materialIconsExtended)

    // Pure-JVM Room annotation jar so shared @Entity/@PrimaryKey/@ForeignKey classes compile without Android SDK.
    implementation("androidx.room:room-common:2.6.1")

    implementation("org.jetbrains.kotlinx:kotlinx-serialization-json:1.7.3")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-core:1.9.0")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-swing:1.9.0")
    implementation("com.squareup.okhttp3:okhttp:4.12.0")

    testImplementation("junit:junit:4.13.2")
}

compose.desktop {
    application {
        mainClass = "com.rush.desktop.MainKt"
        nativeDistributions {
            targetFormats(TargetFormat.Msi, TargetFormat.Exe, TargetFormat.Deb, TargetFormat.Dmg)
            packageName = "RUSH"
            packageVersion = "1.0.0"
            description = "RUSH — Cross-Platform Spaced Repetition Flashcards"
            vendor = "RUSH"
            modules("java.net.http", "java.desktop", "java.naming", "java.sql", "jdk.crypto.ec")
            windows {
                menuGroup = "RUSH"
                perUserInstall = true
                shortcut = true
                upgradeUuid = "A8F7E3D2-5C41-4E2B-9A10-1F2E3D4C5B6A"
            }
        }
    }
}

package com.rush.desktop

import com.rush.flashcards.domain.util.RushJson
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import java.io.File
import java.util.UUID

@Serializable
data class DesktopPrefs(
    val themeId: String = "BLACK_GLOSSY",
    val textScale: Float = 1.0f,
    val windowWidthDp: Int = 1280,
    val windowHeightDp: Int = 800,
    val windowPosX: Int = -1,
    val windowPosY: Int = -1,
    val isMaximized: Boolean = false,
    val deviceId: String = "windows_${UUID.randomUUID()}",
    val deviceName: String = runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrDefault("Windows PC"),
    val googleDesktopClientId: String = "",
    val driveFolderId: String? = null,
    val driveFolderName: String? = null,
    val driveFolderUrl: String? = null,
    val driveSyncFolderId: String? = null,
    val driveBackupsFolderId: String? = null,
    val driveSyncFileId: String? = null,
    val driveSyncStateFileId: String? = null,
    val autoSyncEnabled: Boolean = true,
    val lastSyncRevision: Long = 0L,
    val lastSyncedAtMs: Long = 0L,
    val lastSyncedFileSignature: String? = null
)

object DesktopPaths {
    val appDataRoot: File by lazy {
        val os = System.getProperty("os.name").orEmpty().lowercase()
        val base = when {
            os.contains("win") -> System.getenv("LOCALAPPDATA")?.let { File(it) }
                ?: File(System.getProperty("user.home"), "AppData/Local")
            os.contains("mac") -> File(System.getProperty("user.home"), "Library/Application Support")
            else -> System.getenv("XDG_DATA_HOME")?.let { File(it) }
                ?: File(System.getProperty("user.home"), ".local/share")
        }
        File(base, "RUSH").apply { mkdirs() }
    }

    val prefsFile: File get() = File(appDataRoot, "desktop_prefs.json")
    val storeFile: File get() = File(appDataRoot, "rush_library.json")
    val syncBaseFile: File get() = File(appDataRoot, "sync_base_index.json")
    val tokenFile: File get() = File(appDataRoot, "oauth_tokens.json")
    val mediaDir: File get() = File(appDataRoot, "media").apply { mkdirs() }
    val attachmentsDir: File get() = File(appDataRoot, "attachments").apply { mkdirs() }
    val localBackupsDir: File get() = File(appDataRoot, "backups").apply { mkdirs() }
    val tempDir: File get() = File(appDataRoot, "tmp").apply { mkdirs() }
}

object DesktopPrefsStore {
    private val json = RushJson.pretty

    fun load(): DesktopPrefs {
        val file = DesktopPaths.prefsFile
        if (!file.exists()) {
            val fresh = DesktopPrefs()
            save(fresh)
            return fresh
        }
        return runCatching { json.decodeFromString<DesktopPrefs>(file.readText(Charsets.UTF_8)) }
            .getOrElse { DesktopPrefs() }
    }

    fun save(prefs: DesktopPrefs) {
        val target = DesktopPaths.prefsFile
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(json.encodeToString(prefs), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }
}

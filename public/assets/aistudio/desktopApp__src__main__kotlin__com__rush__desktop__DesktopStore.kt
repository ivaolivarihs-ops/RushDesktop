package com.rush.desktop

import com.rush.flashcards.data.backup.ApkjManifest
import com.rush.flashcards.data.backup.ApkjPayload
import com.rush.flashcards.data.backup.ExportScope
import com.rush.flashcards.data.backup.RushAttachmentDigest
import com.rush.flashcards.data.local.entity.NoteRichCodec
import com.rush.flashcards.domain.CrossPlatformSyncEngine
import com.rush.flashcards.domain.SyncRecordIndexEntry
import com.rush.flashcards.domain.util.RushJson
import kotlinx.serialization.encodeToString
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * Atomic local store + .rush v4 ZIP archive reader/writer fully compatible with Android RUSH.
 */
object DesktopStore {
    private val json = RushJson.coerced

    fun loadPayload(): ApkjPayload {
        val file = DesktopPaths.storeFile
        if (!file.exists()) return ApkjPayload()
        return runCatching { json.decodeFromString<ApkjPayload>(file.readText(Charsets.UTF_8)) }
            .getOrElse { ApkjPayload() }
    }

    fun savePayload(payload: ApkjPayload) {
        val target = DesktopPaths.storeFile
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(json.encodeToString(payload), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }

    fun loadBaseIndex(): Map<String, SyncRecordIndexEntry> {
        val file = DesktopPaths.syncBaseFile
        if (!file.exists()) return emptyMap()
        return runCatching {
            json.decodeFromString<List<SyncRecordIndexEntry>>(file.readText(Charsets.UTF_8))
                .associateBy { it.key }
        }.getOrDefault(emptyMap())
    }

    fun saveBaseIndex(entries: List<SyncRecordIndexEntry>) {
        val target = DesktopPaths.syncBaseFile
        val tmp = File(target.parentFile, "${target.name}.tmp")
        tmp.writeText(json.encodeToString(entries), Charsets.UTF_8)
        if (!tmp.renameTo(target)) {
            target.writeBytes(tmp.readBytes())
            tmp.delete()
        }
    }

    fun writeSafetyBackup(payload: ApkjPayload, nowMs: Long = System.currentTimeMillis()): File {
        val fmt = SimpleDateFormat("HH-mm-ss_dd-MM-yyyy", Locale.US)
        val out = File(DesktopPaths.localBackupsDir, "${fmt.format(Date(nowMs))} RUSH Safety Backup.rush")
        writeRushArchive(payload, out)
        return out
    }

    fun writeRushArchive(payload: ApkjPayload, destFile: File, scope: ExportScope = ExportScope.FULL): ApkjManifest {
        val payloadBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
        val payloadSha = sha256Hex(payloadBytes)
        val digests = mutableListOf<RushAttachmentDigest>()
        val stagedFiles = mutableListOf<Pair<String, File>>()

        val addedImages = mutableSetOf<String>()
        payload.cardImages.forEach { img ->
            val safe = sanitizeName(img.fileName) ?: return@forEach
            if (addedImages.add(safe)) {
                val f = File(DesktopPaths.mediaDir, safe)
                if (f.isFile) {
                    val path = "images/$safe"
                    stagedFiles += path to f
                    digests += RushAttachmentDigest(path, safe, sha256Hex(f), f.length())
                }
            }
        }

        val addedNotes = mutableSetOf<String>()
        payload.deckNotes.forEach { note ->
            val doc = NoteRichCodec.decode(note.contentJson)
            NoteRichCodec.extractAttachmentFileNames(doc).forEach { raw ->
                val safe = sanitizeName(raw) ?: return@forEach
                if (addedNotes.add(safe)) {
                    val f = File(DesktopPaths.attachmentsDir, safe)
                    if (f.isFile) {
                        val path = "note_attachments/$safe"
                        stagedFiles += path to f
                        digests += RushAttachmentDigest(path, safe, sha256Hex(f), f.length())
                    }
                }
            }
        }

        val manifest = ApkjManifest(
            format = ApkjManifest.FORMAT_ID,
            formatVersion = ApkjManifest.CURRENT_VERSION,
            minReaderVersion = ApkjManifest.MIN_SUPPORTED_VERSION,
            scope = scope,
            deckCount = payload.decks.count { it.deletedAt == null },
            cardCount = payload.cards.count { it.deletedAt == null },
            historyCount = payload.reviewHistory.count { it.deletedAt == null },
            noteCount = payload.deckNotes.count { it.deletedAt == null },
            attachmentCount = digests.size,
            includeProgress = true,
            payloadSha256 = payloadSha,
            attachments = digests,
            parameterSetCount = payload.fsrsParameterSets.size,
            categoryCount = payload.categories.count { it.deletedAt == null }
        )

        val tmp = File(destFile.parentFile ?: DesktopPaths.tempDir, "${destFile.name}.tmp")
        ZipOutputStream(FileOutputStream(tmp)).use { zos ->
            zos.putNextEntry(ZipEntry(ApkjManifest.MANIFEST_ENTRY))
            zos.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
            zos.closeEntry()

            zos.putNextEntry(ZipEntry(ApkjManifest.PAYLOAD_ENTRY))
            zos.write(payloadBytes)
            zos.closeEntry()

            stagedFiles.forEach { (archivePath, file) ->
                zos.putNextEntry(ZipEntry(archivePath))
                FileInputStream(file).use { it.copyTo(zos) }
                zos.closeEntry()
            }
        }
        if (destFile.exists()) destFile.delete()
        if (!tmp.renameTo(destFile)) {
            destFile.writeBytes(tmp.readBytes())
            tmp.delete()
        }
        return manifest
    }

    fun readRushArchive(archiveFile: File): Pair<ApkjManifest?, ApkjPayload> {
        var manifestJson: String? = null
        var payloadJson: String? = null
        ZipInputStream(FileInputStream(archiveFile)).use { zis ->
            var entry = zis.nextEntry
            while (entry != null) {
                val name = entry.name
                when {
                    name == ApkjManifest.MANIFEST_ENTRY -> manifestJson = zis.readBytes().toString(Charsets.UTF_8)
                    name == ApkjManifest.PAYLOAD_ENTRY -> payloadJson = zis.readBytes().toString(Charsets.UTF_8)
                    name.startsWith("images/") && !entry.isDirectory -> {
                        val safe = sanitizeName(name.removePrefix("images/"))
                        if (safe != null) {
                            File(DesktopPaths.mediaDir, safe).writeBytes(zis.readBytes())
                        }
                    }
                    name.startsWith("note_attachments/") && !entry.isDirectory -> {
                        val safe = sanitizeName(name.removePrefix("note_attachments/"))
                        if (safe != null) {
                            File(DesktopPaths.attachmentsDir, safe).writeBytes(zis.readBytes())
                        }
                    }
                }
                zis.closeEntry()
                entry = zis.nextEntry
            }
        }
        val manifest = manifestJson?.let { runCatching { json.decodeFromString<ApkjManifest>(it) }.getOrNull() }
        val payloadRaw = payloadJson ?: error("Archive is missing payload.json")
        val payload = json.decodeFromString<ApkjPayload>(payloadRaw)
        return manifest to payload
    }

    fun knownMediaHashes(): Set<String> {
        val result = mutableSetOf<String>()
        DesktopPaths.mediaDir.listFiles()?.filter { it.isFile }?.forEach { result += sha256Hex(it) }
        DesktopPaths.attachmentsDir.listFiles()?.filter { it.isFile }?.forEach { result += sha256Hex(it) }
        return result
    }

    private fun sanitizeName(raw: String): String? {
        val base = raw.substringAfterLast('/').substringAfterLast('\\').trim()
        return base.takeIf { it.isNotBlank() && !it.contains("..") }
    }

    fun sha256Hex(bytes: ByteArray): String =
        MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

    fun sha256Hex(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buf = ByteArray(16 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n <= 0) break
                digest.update(buf, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun buildBaseIndexList(payload: ApkjPayload): List<SyncRecordIndexEntry> =
        CrossPlatformSyncEngine.buildRecordIndex(payload)
}

package com.rush.flashcards

import com.rush.flashcards.data.export.ApkgPackageManager
import com.rush.flashcards.data.export.DetectedPackageType
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkgPackageManagerTest {

    private val manager = ApkgPackageManager()

    private fun buildZipBytes(vararg entries: Pair<String, String>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            for ((name, content) in entries) {
                zos.putNextEntry(ZipEntry(name))
                zos.write(content.toByteArray(Charsets.UTF_8))
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    @Test
    fun `detectPackageType recognizes apkg by collection anki21 entry regardless of filename`() {
        val bytes = buildZipBytes("collection.anki21" to "sqlite-placeholder", "media" to "{}")
        val detected = manager.detectPackageType(ByteArrayInputStream(bytes))
        assertEquals(DetectedPackageType.APKG, detected)
    }

    @Test
    fun `detectPackageType recognizes apkg by collection anki21b entry`() {
        val bytes = buildZipBytes("collection.anki21b" to "zstd-placeholder", "media" to "{}")
        val detected = manager.detectPackageType(ByteArrayInputStream(bytes))
        assertEquals(DetectedPackageType.APKG, detected)
    }

    @Test
    fun `detectPackageType recognizes rush native archive by manifest format`() {
        val bytes = buildZipBytes(
            "manifest.json" to """{"format":"RUSH_NATIVE_ARCHIVE","formatVersion":3}""",
            "payload.json" to "{}"
        )
        val detected = manager.detectPackageType(ByteArrayInputStream(bytes))
        assertEquals(DetectedPackageType.RUSH, detected)
    }

    @Test
    fun `detectPackageType recognizes apkj backup by manifest json entry`() {
        val bytes = buildZipBytes("manifest.json" to "{}", "payload.json" to "{}")
        val detected = manager.detectPackageType(ByteArrayInputStream(bytes))
        assertEquals(DetectedPackageType.APKJ, detected)
    }

    @Test
    fun `detectPackageType returns TEXT_OR_OTHER for plain text or csv streams`() {
        val csv = "front,back\nHello,World\n".toByteArray(Charsets.UTF_8)
        val detected = manager.detectPackageType(ByteArrayInputStream(csv))
        assertEquals(DetectedPackageType.TEXT_OR_OTHER, detected)
    }

    @Test
    fun `htmlToRushText preserves formatting and strips sound tags`() {
        val html = "<b>Term</b><br><i>Hint</i> [sound:audio.mp3]"
        val rush = manager.htmlToRushText(html)
        assertTrue(rush.contains("**Term**"))
        assertTrue(rush.contains("*Hint*"))
        assertFalse(rush.contains("sound:"))
    }
}

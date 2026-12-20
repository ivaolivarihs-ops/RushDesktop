package com.rush.flashcards

import com.github.luben.zstd.Zstd
import com.rush.flashcards.data.export.ApkgPackageManager
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files

class Anki21bSupportTest {

    @Test
    fun `decompressZstdIfNeeded decompresses zstd payload`() {
        val tempDir = Files.createTempDirectory("anki21b_zstd_test").toFile()
        try {
            val original = "SQLite format 3\u0000 sample anki21b content".repeat(200).toByteArray(Charsets.UTF_8)
            val compressed = Zstd.compress(original)
            val zstFile = File(tempDir, "collection.anki21b")
            zstFile.writeBytes(compressed)

            assertTrue(ApkgPackageManager.isZstdCompressed(zstFile))
            val outFile = ApkgPackageManager.decompressZstdIfNeeded(zstFile, tempDir)
            assertEquals(original.toList(), outFile.readBytes().toList())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun `parseMediaMap decodes zstd-compressed protobuf MediaEntries`() {
        val tempDir = Files.createTempDirectory("anki21b_media_test").toFile()
        try {
            fun encodeEntry(name: String): ByteArray {
                val nameBytes = name.toByteArray(Charsets.UTF_8)
                val inner = ByteArrayOutputStream().apply {
                    write(0x0A)
                    write(nameBytes.size)
                    write(nameBytes)
                }.toByteArray()
                return ByteArrayOutputStream().apply {
                    write(0x0A)
                    write(inner.size)
                    write(inner)
                }.toByteArray()
            }

            val protoBytes = encodeEntry("heart.png") + encodeEntry("lung.webp")
            val mediaFile = File(tempDir, "media")
            mediaFile.writeBytes(Zstd.compress(protoBytes))

            val map = ApkgPackageManager.parseMediaMap(mediaFile, tempDir)
            assertEquals(mapOf("0" to "heart.png", "1" to "lung.webp"), map)
        } finally {
            tempDir.deleteRecursively()
        }
    }
}

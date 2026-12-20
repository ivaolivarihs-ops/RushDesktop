package com.rush.flashcards.data.local

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import kotlin.math.max

class CardImageStorage(private val context: Context) {
    private val imageDir: File by lazy {
        File(context.filesDir, "card_images").apply { mkdirs() }
    }

    fun getFile(fileName: String): File = File(imageDir, fileName)

    /**
     * Copies and resizes/compresses an image from a device gallery/storage Uri
     * into app-private storage (max 1600px longest side, WebP 85% quality).
     */
    fun saveFromUri(uri: Uri): String {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
            ?: throw IllegalArgumentException("Unable to open image URI")

        val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size)
            ?: throw IllegalArgumentException("Unsupported image format")

        val scaled = scaleDownIfNeeded(decoded, maxDimension = 1600)
        val fileName = "${UUID.randomUUID()}.webp"
        val destFile = getFile(fileName)

        FileOutputStream(destFile).use { fos ->
            val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Bitmap.CompressFormat.WEBP_LOSSY
            } else {
                @Suppress("DEPRECATION")
                Bitmap.CompressFormat.WEBP
            }
            scaled.compress(format, 85, fos)
        }
        if (scaled !== decoded) decoded.recycle()
        scaled.recycle()
        return fileName
    }


    fun saveFromUrl(imageUrl: String): String? {
        return runCatching {
            val conn = (URL(imageUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 10_000
                readTimeout = 15_000
                instanceFollowRedirects = true
                setRequestProperty("User-Agent", "Mozilla/5.0")
            }
            val rawBytes = conn.inputStream.use { it.readBytes() }
            val decoded = BitmapFactory.decodeByteArray(rawBytes, 0, rawBytes.size) ?: return null
            val scaled = scaleDownIfNeeded(decoded, maxDimension = 1600)
            val fileName = "${UUID.randomUUID()}.webp"
            val destFile = getFile(fileName)
            FileOutputStream(destFile).use { fos ->
                val format = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                    Bitmap.CompressFormat.WEBP_LOSSY
                } else {
                    @Suppress("DEPRECATION")
                    Bitmap.CompressFormat.WEBP
                }
                scaled.compress(format, 85, fos)
            }
            if (scaled !== decoded) decoded.recycle()
            scaled.recycle()
            fileName
        }.getOrNull()
    }

    fun deleteFile(fileName: String) {
        runCatching { getFile(fileName).delete() }
    }

    fun cleanupUnreferenced(referencedFileNames: Set<String>) {
        runCatching {
            imageDir.listFiles()?.forEach { file ->
                if (file.isFile && file.name !in referencedFileNames) {
                    file.delete()
                }
            }
        }
    }

    private fun scaleDownIfNeeded(bitmap: Bitmap, maxDimension: Int): Bitmap {
        val w = bitmap.width
        val h = bitmap.height
        val longest = max(w, h)
        if (longest <= maxDimension) return bitmap
        val ratio = maxDimension.toFloat() / longest.toFloat()
        val newW = (w * ratio).toInt().coerceAtLeast(1)
        val newH = (h * ratio).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
    }
}

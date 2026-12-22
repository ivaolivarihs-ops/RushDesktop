package com.rush.desktop

import com.rush.flashcards.domain.util.RushJson
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.io.File
import java.io.FileOutputStream
import java.net.URLEncoder
import java.time.Instant
import java.util.concurrent.TimeUnit

data class DesktopDriveFolder(val id: String, val name: String)

data class DesktopDriveFile(
    val id: String,
    val name: String,
    val sizeBytes: Long,
    val modifiedAtMs: Long,
    val md5Checksum: String?
)

data class DesktopDriveHierarchy(
    val root: DesktopDriveFolder,
    val sync: DesktopDriveFolder,
    val backups: DesktopDriveFolder
)

/**
 * Pure-JVM Google Drive v3 client sharing the exact RUSH/Sync + RUSH/Backups layout as Android.
 */
class DesktopDriveClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()
) {
    private val json = RushJson.lenient
    private val apiBase = "https://www.googleapis.com/drive/v3"
    private val uploadBase = "https://www.googleapis.com/upload/drive/v3"
    private val jsonMedia = "application/json; charset=utf-8".toMediaType()
    private val octetMedia = "application/octet-stream".toMediaType()

    private fun enc(v: String) = URLEncoder.encode(v, Charsets.UTF_8.name())

    private fun exec(request: Request): String {
        client.newCall(request).execute().use { resp ->
            val body = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                error("Google Drive API HTTP ${resp.code}: ${body.take(240)}")
            }
            return body
        }
    }

    fun ensureHierarchy(selectedFolderId: String, accessToken: String): DesktopDriveHierarchy {
        val selected = verifyFolder(selectedFolderId, accessToken)
        val root = if (selected.name.equals("RUSH", ignoreCase = true)) {
            selected
        } else {
            findOrCreateFolder(selected.id, "RUSH", accessToken)
        }
        val sync = findOrCreateFolder(root.id, "Sync", accessToken)
        val backups = findOrCreateFolder(root.id, "Backups", accessToken)
        return DesktopDriveHierarchy(root, sync, backups)
    }

    private fun verifyFolder(folderId: String, accessToken: String): DesktopDriveFolder {
        val url = "$apiBase/files/${enc(folderId)}?fields=${enc("id,name,mimeType,trashed")}&supportsAllDrives=true"
        val body = exec(Request.Builder().url(url).header("Authorization", "Bearer $accessToken").get().build())
        val obj = json.parseToJsonElement(body).jsonObject
        require(obj["trashed"]?.jsonPrimitive?.booleanOrNull != true) { "Drive folder is in Trash." }
        return DesktopDriveFolder(
            id = obj["id"]?.jsonPrimitive?.contentOrNull ?: folderId,
            name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "RUSH"
        )
    }

    private fun findOrCreateFolder(parentId: String, name: String, accessToken: String): DesktopDriveFolder {
        val q = "'$parentId' in parents and name = '${escapeQuery(name)}' and mimeType = 'application/vnd.google-apps.folder' and trashed = false"
        val url = "$apiBase/files?q=${enc(q)}&fields=${enc("files(id,name)")}&pageSize=5&supportsAllDrives=true&includeItemsFromAllDrives=true"
        val body = exec(Request.Builder().url(url).header("Authorization", "Bearer $accessToken").get().build())
        val existing = json.parseToJsonElement(body).jsonObject["files"]?.jsonArray?.firstOrNull()?.jsonObject
        if (existing != null) {
            return DesktopDriveFolder(
                existing["id"]!!.jsonPrimitive.content,
                existing["name"]?.jsonPrimitive?.contentOrNull ?: name
            )
        }
        val meta = buildJsonObject {
            put("name", name)
            put("mimeType", "application/vnd.google-apps.folder")
            putJsonArray("parents") { add(kotlinx.serialization.json.JsonPrimitive(parentId)) }
        }.toString()
        val createUrl = "$apiBase/files?fields=${enc("id,name")}&supportsAllDrives=true"
        val createdBody = exec(
            Request.Builder()
                .url(createUrl)
                .header("Authorization", "Bearer $accessToken")
                .post(meta.toRequestBody(jsonMedia))
                .build()
        )
        val created = json.parseToJsonElement(createdBody).jsonObject
        return DesktopDriveFolder(
            created["id"]!!.jsonPrimitive.content,
            created["name"]?.jsonPrimitive?.contentOrNull ?: name
        )
    }

    fun listRushFiles(folderId: String, accessToken: String): List<DesktopDriveFile> {
        val q = "'$folderId' in parents and trashed = false"
        val url = "$apiBase/files?q=${enc(q)}&fields=${enc("files(id,name,size,modifiedTime,md5Checksum)")}&orderBy=${enc("modifiedTime desc")}&pageSize=100&supportsAllDrives=true&includeItemsFromAllDrives=true"
        val body = exec(Request.Builder().url(url).header("Authorization", "Bearer $accessToken").get().build())
        val arr = json.parseToJsonElement(body).jsonObject["files"]?.jsonArray ?: return emptyList()
        return arr.mapNotNull { el ->
            val obj = el.jsonObject
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val lower = name.lowercase()
            if (!lower.endsWith(".rush") && !lower.endsWith(".apkj") && !lower.endsWith(".apkg")) return@mapNotNull null
            val mod = obj["modifiedTime"]?.jsonPrimitive?.contentOrNull?.let {
                runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
            } ?: 0L
            DesktopDriveFile(
                id = id,
                name = name,
                sizeBytes = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L,
                modifiedAtMs = mod,
                md5Checksum = obj["md5Checksum"]?.jsonPrimitive?.contentOrNull
            )
        }
    }

    fun findFileIdByName(folderId: String, fileName: String, accessToken: String): String? {
        val q = "'$folderId' in parents and name = '${escapeQuery(fileName)}' and trashed = false"
        val url = "$apiBase/files?q=${enc(q)}&fields=${enc("files(id,name)")}&pageSize=5&supportsAllDrives=true&includeItemsFromAllDrives=true"
        val body = exec(Request.Builder().url(url).header("Authorization", "Bearer $accessToken").get().build())
        return json.parseToJsonElement(body).jsonObject["files"]?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
    }

    fun downloadFile(fileId: String, destFile: File, accessToken: String): File {
        val url = "$apiBase/files/${enc(fileId)}?alt=media&supportsAllDrives=true"
        val req = Request.Builder().url(url).header("Authorization", "Bearer $accessToken").get().build()
        client.newCall(req).execute().use { resp ->
            if (!resp.isSuccessful) error("Download failed: HTTP ${resp.code}")
            val body = resp.body ?: error("Empty Drive download response")
            FileOutputStream(destFile).use { out -> body.byteStream().copyTo(out) }
        }
        return destFile
    }

    fun uploadOrUpdateFile(
        folderId: String,
        existingFileId: String?,
        fileName: String,
        localFile: File,
        accessToken: String,
        mediaType: String = "application/octet-stream"
    ): DesktopDriveFile {
        val metaJson = if (existingFileId == null) {
            buildJsonObject {
                put("name", fileName)
                putJsonArray("parents") { add(kotlinx.serialization.json.JsonPrimitive(folderId)) }
            }.toString()
        } else {
            buildJsonObject { put("name", fileName) }.toString()
        }
        val bodyMedia = if (mediaType.contains("json")) jsonMedia else octetMedia
        val multipart = MultipartBody.Builder()
            .setType("multipart/related".toMediaType())
            .addPart(metaJson.toRequestBody(jsonMedia))
            .addPart(localFile.asRequestBody(bodyMedia))
            .build()
        val fields = enc("id,name,size,modifiedTime,md5Checksum")
        val reqBuilder = Request.Builder().header("Authorization", "Bearer $accessToken")
        val req = if (existingFileId == null) {
            reqBuilder.url("$uploadBase/files?uploadType=multipart&fields=$fields&supportsAllDrives=true").post(multipart).build()
        } else {
            reqBuilder.url("$uploadBase/files/${enc(existingFileId)}?uploadType=multipart&fields=$fields&supportsAllDrives=true").patch(multipart).build()
        }
        val obj = json.parseToJsonElement(exec(req)).jsonObject
        val mod = obj["modifiedTime"]?.jsonPrimitive?.contentOrNull?.let {
            runCatching { Instant.parse(it).toEpochMilli() }.getOrNull()
        } ?: System.currentTimeMillis()
        return DesktopDriveFile(
            id = obj["id"]!!.jsonPrimitive.content,
            name = obj["name"]?.jsonPrimitive?.contentOrNull ?: fileName,
            sizeBytes = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: localFile.length(),
            modifiedAtMs = mod,
            md5Checksum = obj["md5Checksum"]?.jsonPrimitive?.contentOrNull
        )
    }

    private fun escapeQuery(raw: String): String = raw.replace("\\", "\\\\").replace("'", "\\'")
}

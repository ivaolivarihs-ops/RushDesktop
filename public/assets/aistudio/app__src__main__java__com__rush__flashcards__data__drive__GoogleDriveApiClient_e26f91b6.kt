package com.rush.flashcards.data.drive

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.RandomAccessFile
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.Instant
import java.util.concurrent.TimeUnit
import kotlin.math.min
import com.rush.flashcards.domain.util.RushJson

class GoogleDriveApiClient(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(25, TimeUnit.SECONDS)
        .readTimeout(180, TimeUnit.SECONDS)
        .writeTimeout(180, TimeUnit.SECONDS)
        .build(),
    private val json: Json = RushJson.ignoreUnknown
) {
    companion object {
        private const val DRIVE_API_BASE = "https://www.googleapis.com/drive/v3"
        private const val DRIVE_UPLOAD_BASE = "https://www.googleapis.com/upload/drive/v3"
        private const val FOLDER_MIME = "application/vnd.google-apps.folder"
        private const val RESUMABLE_THRESHOLD_BYTES = 4L * 1024L * 1024L
        private const val RESUMABLE_CHUNK_BYTES = 8 * 1024 * 1024 // 8 MiB (multiple of 256 KiB)
        private val JSON_MEDIA_TYPE = "application/json; charset=UTF-8".toMediaType()
        private val OCTET_MEDIA_TYPE = "application/octet-stream".toMediaType()

        fun md5Hex(file: File): String {
            val md = MessageDigest.getInstance("MD5")
            val buf = ByteArray(65_536)
            FileInputStream(file).use { fis ->
                while (true) {
                    val read = fis.read(buf)
                    if (read <= 0) break
                    md.update(buf, 0, read)
                }
            }
            return md.digest().joinToString("") { "%02x".format(it) }
        }
    }

    fun verifyFolder(folderId: String, accessToken: String): DriveFolderInfo {
        val url = "$DRIVE_API_BASE/files/${encode(folderId)}" +
            "?fields=id,name,mimeType,trashed,capabilities(canAddChildren)&supportsAllDrives=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val body = executeForString(request)
        val obj = json.parseToJsonElement(body).jsonObject
        val mime = obj["mimeType"]?.jsonPrimitive?.contentOrNull
        val trashed = obj["trashed"]?.jsonPrimitive?.booleanOrNull ?: false
        if (trashed) {
            throw DriveApiException.NotFound("This Google Drive folder is in the Trash.")
        }
        if (mime != FOLDER_MIME) {
            throw DriveApiException.ApiError("The pasted link does not point to a Google Drive folder.")
        }
        val canEdit = obj["capabilities"]?.jsonObject?.get("canAddChildren")?.jsonPrimitive?.booleanOrNull ?: true
        return DriveFolderInfo(
            id = obj["id"]?.jsonPrimitive?.contentOrNull ?: folderId,
            name = obj["name"]?.jsonPrimitive?.contentOrNull ?: "RUSH Backups",
            canEdit = canEdit
        )
    }

    /**
     * Finds a non-trashed folder with the given [name] inside [parentFolderId] (or Drive root when null).
     * When duplicate folders exist with the same name, deterministically picks the earliest created folder
     * instead of creating another duplicate. Creates the folder only when none exists.
     */
    fun findOrCreateFolder(
        name: String,
        parentFolderId: String?,
        accessToken: String
    ): DriveFolderInfo {
        val escapedName = name.replace("\\", "\\\\").replace("'", "\\'")
        val parentClause = if (!parentFolderId.isNullOrBlank()) {
            "'$parentFolderId' in parents"
        } else {
            "'root' in parents"
        }
        val query = "mimeType = '$FOLDER_MIME' and name = '$escapedName' and $parentClause and trashed = false"
        val searchUrl = "$DRIVE_API_BASE/files" +
            "?q=${encode(query)}" +
            "&fields=${encode("files(id,name,createdTime,capabilities(canAddChildren))")}" +
            "&orderBy=${encode("createdTime")}" +
            "&pageSize=20" +
            "&supportsAllDrives=true&includeItemsFromAllDrives=true"

        val searchRequest = Request.Builder()
            .url(searchUrl)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val searchBody = executeForString(searchRequest)
        val existingFiles = json.parseToJsonElement(searchBody).jsonObject["files"]?.jsonArray
        val existingObjects = existingFiles?.map { it.jsonObject }.orEmpty()
        val firstMatch = existingObjects.firstOrNull { obj ->
            obj["capabilities"]?.jsonObject?.get("canAddChildren")?.jsonPrimitive?.booleanOrNull != false
        } ?: existingObjects.firstOrNull()
        if (firstMatch != null) {
            val id = firstMatch["id"]?.jsonPrimitive?.contentOrNull
            if (!id.isNullOrBlank()) {
                val canEdit = firstMatch["capabilities"]?.jsonObject?.get("canAddChildren")?.jsonPrimitive?.booleanOrNull ?: true
                return DriveFolderInfo(
                    id = id,
                    name = firstMatch["name"]?.jsonPrimitive?.contentOrNull ?: name,
                    canEdit = canEdit
                )
            }
        }

        val metadataJson = buildJsonObject {
            put("name", name)
            put("mimeType", FOLDER_MIME)
            if (!parentFolderId.isNullOrBlank()) {
                putJsonArray("parents") { add(kotlinx.serialization.json.JsonPrimitive(parentFolderId)) }
            }
        }.toString()

        val createRequest = Request.Builder()
            .url("$DRIVE_API_BASE/files?fields=${encode("id,name,capabilities(canAddChildren)")}&supportsAllDrives=true")
            .header("Authorization", "Bearer $accessToken")
            .post(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()

        val createBody = executeForString(createRequest)
        val created = json.parseToJsonElement(createBody).jsonObject
        val createdId = created["id"]?.jsonPrimitive?.contentOrNull
            ?: throw DriveApiException.ApiError("Google Drive did not return an ID for folder '$name'.")
        val canEdit = created["capabilities"]?.jsonObject?.get("canAddChildren")?.jsonPrimitive?.booleanOrNull ?: true
        return DriveFolderInfo(
            id = createdId,
            name = created["name"]?.jsonPrimitive?.contentOrNull ?: name,
            canEdit = canEdit
        )
    }

    /**
     * Ensures the dedicated `RUSH/Sync` and `RUSH/Backups` folder hierarchy exists.
     * If [parentBaseFolderId] already points to a folder named `RUSH`, that folder is reused
     * directly to avoid creating a nested `RUSH/RUSH` structure.
     */
    fun ensureRushFolderHierarchy(
        parentBaseFolderId: String?,
        accessToken: String,
        rootName: String = GoogleDriveBackupCoordinator.RUSH_ROOT_FOLDER_NAME,
        syncName: String = GoogleDriveBackupCoordinator.RUSH_SYNC_FOLDER_NAME,
        backupsName: String = GoogleDriveBackupCoordinator.RUSH_BACKUPS_FOLDER_NAME
    ): DriveFolderHierarchy {
        val rootFolder = if (!parentBaseFolderId.isNullOrBlank()) {
            val baseInfo = verifyFolder(parentBaseFolderId, accessToken)
            if (baseInfo.name.trim().equals(rootName, ignoreCase = true)) {
                baseInfo
            } else {
                findOrCreateFolder(rootName, baseInfo.id, accessToken)
            }
        } else {
            findOrCreateFolder(rootName, null, accessToken)
        }
        val syncFolder = findOrCreateFolder(syncName, rootFolder.id, accessToken)
        val backupsFolder = findOrCreateFolder(backupsName, rootFolder.id, accessToken)
        return DriveFolderHierarchy(
            rootFolder = rootFolder,
            syncFolder = syncFolder,
            backupsFolder = backupsFolder
        )
    }

    fun listBackupFiles(
        folderId: String,
        accessToken: String,
        folderRole: DriveFolderRole = DriveFolderRole.LEGACY
    ): List<DriveBackupFile> {
        val query = "'$folderId' in parents and trashed = false"
        val allObjects = mutableListOf<JsonObject>()
        var pageToken: String? = null

        do {
            val urlBuilder = StringBuilder("$DRIVE_API_BASE/files")
                .append("?q=").append(encode(query))
                .append("&fields=").append(encode("nextPageToken,files(id,name,mimeType,size,modifiedTime,md5Checksum,trashed,parents)"))
                .append("&orderBy=").append(encode("modifiedTime desc"))
                .append("&pageSize=200")
                .append("&supportsAllDrives=true&includeItemsFromAllDrives=true")
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.append("&pageToken=").append(encode(pageToken))
            }

            val request = Request.Builder()
                .url(urlBuilder.toString())
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()

            val body = executeForString(request)
            val root = json.parseToJsonElement(body).jsonObject
            root["files"]?.jsonArray?.forEach { el ->
                allObjects.add(el.jsonObject)
            }
            pageToken = root["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (!pageToken.isNullOrBlank())

        if (allObjects.isEmpty()) return emptyList()

        val metaFileIdsByName = mutableMapOf<String, String>()
        allObjects.forEach { obj ->
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
            if (name.lowercase().endsWith(RushSyncMetadata.COMPANION_SUFFIX)) {
                metaFileIdsByName[name] = id
            }
        }

        return allObjects.mapNotNull { obj ->
            val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@mapNotNull null
            val lowerName = name.lowercase()
            val backupType = when {
                lowerName.endsWith(".rush") || lowerName.endsWith(".apkj") -> DriveBackupFileType.RUSH
                lowerName.endsWith(".apkg") -> DriveBackupFileType.APKG
                else -> return@mapNotNull null
            }

            val size = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
            val modStr = obj["modifiedTime"]?.jsonPrimitive?.contentOrNull
            val modMs = modStr?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() } ?: 0L
            val md5 = obj["md5Checksum"]?.jsonPrimitive?.contentOrNull
            val trashed = obj["trashed"]?.jsonPrimitive?.booleanOrNull ?: false
            val parentIds = obj["parents"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
            val companionName = RushSyncMetadata.companionFilenameFor(name)
            DriveBackupFile(
                id = id,
                name = name,
                type = backupType,
                sizeBytes = size,
                modifiedAtMs = modMs,
                md5Checksum = md5,
                companionMetaFileId = metaFileIdsByName[companionName],
                folderRole = folderRole,
                isTrashed = trashed,
                parentIds = parentIds
            )
        }
    }

    fun listCompanionMetaFiles(folderId: String, accessToken: String): Map<String, String> {
        val query = "'$folderId' in parents and trashed = false"
        val map = mutableMapOf<String, String>()
        var pageToken: String? = null
        do {
            val urlBuilder = StringBuilder("$DRIVE_API_BASE/files")
                .append("?q=").append(encode(query))
                .append("&fields=").append(encode("nextPageToken,files(id,name)"))
                .append("&pageSize=200")
                .append("&supportsAllDrives=true&includeItemsFromAllDrives=true")
            if (!pageToken.isNullOrBlank()) {
                urlBuilder.append("&pageToken=").append(encode(pageToken))
            }
            val request = Request.Builder()
                .url(urlBuilder.toString())
                .header("Authorization", "Bearer $accessToken")
                .get()
                .build()
            val body = executeForString(request)
            val root = json.parseToJsonElement(body).jsonObject
            root["files"]?.jsonArray?.forEach { el ->
                val obj = el.jsonObject
                val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: return@forEach
                if (name.lowercase().endsWith(RushSyncMetadata.COMPANION_SUFFIX)) {
                    map[name] = id
                }
            }
            pageToken = root["nextPageToken"]?.jsonPrimitive?.contentOrNull
        } while (!pageToken.isNullOrBlank())
        return map
    }

    fun findFileIdByName(
        folderId: String,
        fileName: String,
        accessToken: String
    ): String? {
        val escapedName = fileName.replace("\\", "\\\\").replace("'", "\\'")
        val query = "'$folderId' in parents and name = '$escapedName' and trashed = false"
        val url = "$DRIVE_API_BASE/files?q=${encode(query)}&fields=${encode("files(id,name)")}&pageSize=5&supportsAllDrives=true&includeItemsFromAllDrives=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        val body = executeForString(request)
        val root = json.parseToJsonElement(body).jsonObject
        return root["files"]?.jsonArray?.firstOrNull()?.jsonObject?.get("id")?.jsonPrimitive?.contentOrNull
    }

    fun uploadOrUpdateFile(
        folderId: String,
        existingFileId: String?,
        fileName: String,
        localFile: File,
        accessToken: String,
        mediaType: String = "application/octet-stream"
    ): DriveBackupFile {
        val metadataJson = if (existingFileId == null) {
            buildJsonObject {
                put("name", fileName)
                putJsonArray("parents") { add(kotlinx.serialization.json.JsonPrimitive(folderId)) }
            }.toString()
        } else {
            buildJsonObject {
                put("name", fileName)
            }.toString()
        }

        val bodyMediaType = if (mediaType.contains("json")) JSON_MEDIA_TYPE else OCTET_MEDIA_TYPE
        val fileLength = localFile.length()

        val responseBody = if (fileLength > RESUMABLE_THRESHOLD_BYTES) {
            uploadResumable(
                existingFileId = existingFileId,
                metadataJson = metadataJson,
                localFile = localFile,
                fileLength = fileLength,
                contentType = bodyMediaType,
                accessToken = accessToken
            )
        } else {
            val multipart = MultipartBody.Builder()
                .setType("multipart/related".toMediaType())
                .addPart(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
                .addPart(localFile.asRequestBody(bodyMediaType))
                .build()

            val fields = encode("id,name,size,modifiedTime,md5Checksum,trashed,parents")
            val reqBuilder = Request.Builder()
                .header("Authorization", "Bearer $accessToken")

            val request = if (existingFileId == null) {
                reqBuilder
                    .url("$DRIVE_UPLOAD_BASE/files?uploadType=multipart&fields=$fields&supportsAllDrives=true")
                    .post(multipart)
                    .build()
            } else {
                reqBuilder
                    .url("$DRIVE_UPLOAD_BASE/files/${encode(existingFileId)}?uploadType=multipart&fields=$fields&supportsAllDrives=true")
                    .patch(multipart)
                    .build()
            }
            executeForString(request)
        }

        val obj = json.parseToJsonElement(responseBody).jsonObject
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: existingFileId.orEmpty()
        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: fileName
        val size = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: fileLength
        val modStr = obj["modifiedTime"]?.jsonPrimitive?.contentOrNull
        val modMs = modStr?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: System.currentTimeMillis()
        val md5 = obj["md5Checksum"]?.jsonPrimitive?.contentOrNull
        val trashed = obj["trashed"]?.jsonPrimitive?.booleanOrNull ?: false
        val parentIds = obj["parents"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val uploadedType = if (name.lowercase().endsWith(".apkg")) {
            DriveBackupFileType.APKG
        } else {
            DriveBackupFileType.RUSH
        }
        return DriveBackupFile(
            id = id,
            name = name,
            type = uploadedType,
            sizeBytes = size,
            modifiedAtMs = modMs,
            md5Checksum = md5,
            isTrashed = trashed,
            parentIds = parentIds
        )
    }

    private fun uploadResumable(
        existingFileId: String?,
        metadataJson: String,
        localFile: File,
        fileLength: Long,
        contentType: MediaType,
        accessToken: String
    ): String {
        val fields = encode("id,name,size,modifiedTime,md5Checksum,trashed,parents")
        val initUrl = if (existingFileId == null) {
            "$DRIVE_UPLOAD_BASE/files?uploadType=resumable&fields=$fields&supportsAllDrives=true"
        } else {
            "$DRIVE_UPLOAD_BASE/files/${encode(existingFileId)}?uploadType=resumable&fields=$fields&supportsAllDrives=true"
        }
        val initBuilder = Request.Builder()
            .url(initUrl)
            .header("Authorization", "Bearer $accessToken")
            .header("X-Upload-Content-Type", contentType.toString())
            .header("X-Upload-Content-Length", fileLength.toString())
        val initBody = metadataJson.toRequestBody(JSON_MEDIA_TYPE)
        val initRequest = if (existingFileId == null) {
            initBuilder.post(initBody).build()
        } else {
            initBuilder.patch(initBody).build()
        }

        val sessionUri: String = try {
            client.newCall(initRequest).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = extractErrorMessage(raw).ifBlank { response.message }
                    mapHttpErrorIfNeeded(response.code, detail)
                }
                response.header("Location")
                    ?: throw DriveApiException.ApiError("Google Drive did not return a resumable upload session URI.")
            }
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException.Network("Network error starting resumable upload: ${e.localizedMessage}", e)
        }

        var offset = 0L
        while (offset < fileLength) {
            val chunkSize = min(RESUMABLE_CHUNK_BYTES.toLong(), fileLength - offset).toInt()
            val rangeEnd = offset + chunkSize - 1L
            val chunkBody = object : RequestBody() {
                override fun contentType(): MediaType = contentType
                override fun contentLength(): Long = chunkSize.toLong()
                override fun writeTo(sink: BufferedSink) {
                    val buf = ByteArray(65_536)
                    RandomAccessFile(localFile, "r").use { raf ->
                        raf.seek(offset)
                        var remaining = chunkSize
                        while (remaining > 0) {
                            val toRead = min(buf.size, remaining)
                            val read = raf.read(buf, 0, toRead)
                            if (read <= 0) break
                            sink.write(buf, 0, read)
                            remaining -= read
                        }
                    }
                }
            }

            val putReq = Request.Builder()
                .url(sessionUri)
                .header("Content-Range", "bytes $offset-$rangeEnd/$fileLength")
                .put(chunkBody)
                .build()

            try {
                client.newCall(putReq).execute().use { response ->
                    val raw = response.body?.string().orEmpty()
                    when (response.code) {
                        308 -> {
                            val rangeHeader = response.header("Range")
                            val serverAckEnd = rangeHeader
                                ?.substringAfter("bytes=", "")
                                ?.substringAfter("-", "")
                                ?.toLongOrNull()
                            offset = if (serverAckEnd != null) serverAckEnd + 1L else offset + chunkSize
                        }
                        in 200..299 -> {
                            return raw
                        }
                        else -> {
                            val detail = extractErrorMessage(raw).ifBlank { response.message }
                            mapHttpErrorIfNeeded(response.code, detail)
                        }
                    }
                }
            } catch (e: DriveApiException) {
                throw e
            } catch (e: IOException) {
                throw DriveApiException.Network("Network error during resumable upload: ${e.localizedMessage}", e)
            }
        }

        throw DriveApiException.ApiError("Resumable upload ended without completion metadata from Google Drive.")
    }

    fun renameFile(
        fileId: String,
        newName: String,
        accessToken: String
    ): DriveBackupFile {
        val metadataJson = buildJsonObject {
            put("name", newName)
        }.toString()
        val fields = encode("id,name,size,modifiedTime,md5Checksum,trashed,parents")
        val request = Request.Builder()
            .url("$DRIVE_API_BASE/files/${encode(fileId)}?fields=$fields&supportsAllDrives=true")
            .header("Authorization", "Bearer $accessToken")
            .patch(metadataJson.toRequestBody(JSON_MEDIA_TYPE))
            .build()
        val responseBody = executeForString(request)
        val obj = json.parseToJsonElement(responseBody).jsonObject
        val id = obj["id"]?.jsonPrimitive?.contentOrNull ?: fileId
        val name = obj["name"]?.jsonPrimitive?.contentOrNull ?: newName
        val size = obj["size"]?.jsonPrimitive?.contentOrNull?.toLongOrNull() ?: 0L
        val modStr = obj["modifiedTime"]?.jsonPrimitive?.contentOrNull
        val modMs = modStr?.let { runCatching { Instant.parse(it).toEpochMilli() }.getOrNull() }
            ?: System.currentTimeMillis()
        val md5 = obj["md5Checksum"]?.jsonPrimitive?.contentOrNull
        val trashed = obj["trashed"]?.jsonPrimitive?.booleanOrNull ?: false
        val parentIds = obj["parents"]?.jsonArray?.mapNotNull { it.jsonPrimitive.contentOrNull }.orEmpty()
        val uploadedType = if (name.lowercase().endsWith(".apkg")) {
            DriveBackupFileType.APKG
        } else {
            DriveBackupFileType.RUSH
        }
        return DriveBackupFile(
            id = id,
            name = name,
            type = uploadedType,
            sizeBytes = size,
            modifiedAtMs = modMs,
            md5Checksum = md5,
            isTrashed = trashed,
            parentIds = parentIds
        )
    }

    fun deleteOrTrashFile(fileId: String, accessToken: String) {
        val deleteReq = Request.Builder()
            .url("$DRIVE_API_BASE/files/${encode(fileId)}?supportsAllDrives=true")
            .header("Authorization", "Bearer $accessToken")
            .delete()
            .build()
        try {
            client.newCall(deleteReq).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (response.isSuccessful || response.code == 404) return
                if (response.code == 403) {
                    val trashJson = buildJsonObject { put("trashed", true) }.toString()
                    val trashReq = Request.Builder()
                        .url("$DRIVE_API_BASE/files/${encode(fileId)}?supportsAllDrives=true")
                        .header("Authorization", "Bearer $accessToken")
                        .patch(trashJson.toRequestBody(JSON_MEDIA_TYPE))
                        .build()
                    executeForString(trashReq)
                    return
                }
                val detail = extractErrorMessage(raw).ifBlank { response.message }
                mapHttpErrorIfNeeded(response.code, detail)
            }
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException.Network("Network error removing temporary Drive file: ${e.localizedMessage}", e)
        }
    }

    fun listStagingFiles(folderId: String, accessToken: String): List<String> {
        val query = "'$folderId' in parents and trashed = false and name contains '.rush_sync_staging_'"
        val url = "$DRIVE_API_BASE/files?q=${encode(query)}&fields=${encode("files(id,name)")}&pageSize=100&supportsAllDrives=true&includeItemsFromAllDrives=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()
        val body = executeForString(request)
        val root = json.parseToJsonElement(body).jsonObject
        return root["files"]?.jsonArray?.mapNotNull { el ->
            el.jsonObject["id"]?.jsonPrimitive?.contentOrNull
        }.orEmpty()
    }

    fun downloadFile(fileId: String, destFile: File, accessToken: String): File {
        val url = "$DRIVE_API_BASE/files/${encode(fileId)}?alt=media&supportsAllDrives=true"
        val request = Request.Builder()
            .url(url)
            .header("Authorization", "Bearer $accessToken")
            .get()
            .build()

        val tempFile = File(destFile.parentFile ?: destFile.absoluteFile.parentFile, "${destFile.name}.download.tmp")
        try {
            client.newCall(request).execute().use { response ->
                mapHttpErrorIfNeeded(response.code, response.message)
                val body = response.body ?: throw DriveApiException.ApiError("Empty response body from Google Drive")
                FileOutputStream(tempFile).use { fos ->
                    body.byteStream().use { input ->
                        input.copyTo(fos, bufferSize = 65_536)
                    }
                }
            }
            if (destFile.exists()) destFile.delete()
            if (!tempFile.renameTo(destFile)) {
                tempFile.copyTo(destFile, overwrite = true)
                tempFile.delete()
            }
            return destFile
        } catch (e: DriveApiException) {
            tempFile.delete()
            throw e
        } catch (e: IOException) {
            tempFile.delete()
            throw DriveApiException.Network("Network error during Google Drive download: ${e.localizedMessage}", e)
        }
    }

    private fun executeForString(request: Request): String {
        try {
            client.newCall(request).execute().use { response ->
                val raw = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    val detail = extractErrorMessage(raw).ifBlank { response.message }
                    mapHttpErrorIfNeeded(response.code, detail)
                }
                return raw
            }
        } catch (e: DriveApiException) {
            throw e
        } catch (e: IOException) {
            throw DriveApiException.Network("Network error: ${e.localizedMessage}", e)
        }
    }

    private fun mapHttpErrorIfNeeded(code: Int, detail: String) {
        when (code) {
            in 200..299 -> return
            401 -> throw DriveApiException.Unauthorized("Google Drive authorization expired ($detail)")
            403 -> throw DriveApiException.Forbidden("Access denied: $detail")
            404 -> throw DriveApiException.NotFound("Folder or file not found in Google Drive ($detail)")
            else -> throw DriveApiException.ApiError("Google Drive error ($code): $detail")
        }
    }

    private fun extractErrorMessage(rawJson: String): String {
        return runCatching {
            val obj = json.parseToJsonElement(rawJson).jsonObject
            obj["error"]?.jsonObject?.get("message")?.jsonPrimitive?.contentOrNull.orEmpty()
        }.getOrDefault("")
    }

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}

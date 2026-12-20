package com.rush.flashcards.data.drive

object GoogleDriveLinkParser {

    private val FOLDER_PATH_REGEX = Regex("""drive\.google\.com/(?:drive/(?:u/\d+/)?(?:mobile/)?folders/|folderview\?id=|open\?id=)([a-zA-Z0-9_-]{10,})""")
    private val ID_PARAM_REGEX = Regex("""[?&]id=([a-zA-Z0-9_-]{10,})""")
    private val RAW_ID_REGEX = Regex("""^[a-zA-Z0-9_-]{10,}$""")

    /**
     * Extracts a Google Drive folder ID from a pasted Google Drive folder URL or raw folder ID.
     * Returns null if the input is blank, is a non-folder Google Workspace link (e.g. Docs/Sheets),
     * or does not match a valid Drive folder ID pattern.
     */
    fun extractFolderId(input: String): String? {
        val trimmed = input.trim()
        if (trimmed.isBlank()) return null

        // Reject non-folder Google Docs/Sheets/Slides/Form URLs
        if (trimmed.contains("docs.google.com/", ignoreCase = true) ||
            trimmed.contains("drive.google.com/file/", ignoreCase = true)
        ) {
            return null
        }

        FOLDER_PATH_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }

        if (trimmed.contains("drive.google.com", ignoreCase = true)) {
            ID_PARAM_REGEX.find(trimmed)?.groupValues?.getOrNull(1)?.let { return it }
        }

        if (RAW_ID_REGEX.matches(trimmed)) {
            return trimmed
        }

        return null
    }

    fun canonicalFolderUrl(folderId: String): String =
        "https://drive.google.com/drive/folders/$folderId"
}

package com.rush.flashcards

import com.rush.flashcards.data.drive.GoogleDriveLinkParser
import org.junit.Assert.*
import org.junit.Test

class GoogleDriveLinkParserTest {

    @Test
    fun `extracts folder id from standard drive folder link`() {
        val url = "https://drive.google.com/drive/folders/1AbCdEfGhIjKlMnOpQrStUvWxYz1234"
        assertEquals("1AbCdEfGhIjKlMnOpQrStUvWxYz1234", GoogleDriveLinkParser.extractFolderId(url))
    }

    @Test
    fun `extracts folder id from sharing url with query parameters and user index`() {
        val url = "https://drive.google.com/drive/u/0/folders/1AbCdEfGhIjKlMnOpQrStUvWxYz1234?usp=sharing"
        assertEquals("1AbCdEfGhIjKlMnOpQrStUvWxYz1234", GoogleDriveLinkParser.extractFolderId(url))
    }

    @Test
    fun `extracts folder id from open id url`() {
        val url = "https://drive.google.com/open?id=1AbCdEfGhIjKlMnOpQrStUvWxYz1234"
        assertEquals("1AbCdEfGhIjKlMnOpQrStUvWxYz1234", GoogleDriveLinkParser.extractFolderId(url))
    }

    @Test
    fun `accepts raw folder id`() {
        val raw = "1AbCdEfGhIjKlMnOpQrStUvWxYz1234"
        assertEquals(raw, GoogleDriveLinkParser.extractFolderId(raw))
    }

    @Test
    fun `rejects non folder docs or file urls and blank input`() {
        assertNull(GoogleDriveLinkParser.extractFolderId(""))
        assertNull(GoogleDriveLinkParser.extractFolderId("https://docs.google.com/document/d/1AbCdEfGhIjKlMnOpQrStUvWxYz1234/edit"))
        assertNull(GoogleDriveLinkParser.extractFolderId("https://drive.google.com/file/d/1AbCdEfGhIjKlMnOpQrStUvWxYz1234/view"))
    }
}

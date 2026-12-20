package com.rush.flashcards

import com.rush.flashcards.data.importer.QuizletImporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class QuizletImporterTest {

    private val importer = QuizletImporter()

    @Test
    fun `extractSetId and isValidQuizletUrl validate Quizlet set links`() {
        val valid1 = "https://quizlet.com/987654321/anatomy-cranial-nerves-flash-cards/"
        val valid2 = "https://www.quizlet.com/ph/123456/nursing-pharmacology-flash-cards/?x=1"
        val invalid = "https://example.com/not-quizlet"

        assertTrue(importer.isValidQuizletUrl(valid1))
        assertTrue(importer.isValidQuizletUrl(valid2))
        assertFalse(importer.isValidQuizletUrl(invalid))

        assertEquals("987654321", importer.extractSetId(valid1))
        assertEquals("123456", importer.extractSetId(valid2))
        assertNull(importer.extractSetId(invalid))
    }

    @Test
    fun `extractFallbackTitle parses readable title from Quizlet slug`() {
        val url = "https://quizlet.com/987654321/anatomy-cranial-nerves-flash-cards/"
        assertEquals("Anatomy Cranial Nerves", importer.extractFallbackTitle(url))
    }

    @Test
    fun `isQuizletFolderUrl and extractFolderFallbackTitle handle folder links`() {
        val folderUrl = "https://quizlet.com/user/IvanJohn00/folders/finals-brunner-based-ms-lec?i=5i1dgu&x=1xqt"
        assertTrue(importer.isQuizletFolderUrl(folderUrl))
        assertFalse(importer.isQuizletFolderUrl("https://quizlet.com/123456/sample-flash-cards/"))
        assertEquals("Finals Brunner Based Ms Lec", importer.extractFolderFallbackTitle(folderUrl))
    }
}

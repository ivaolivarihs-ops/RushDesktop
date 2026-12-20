package com.rush.flashcards

import com.rush.flashcards.data.backup.*
import com.rush.flashcards.data.local.entity.*
import org.junit.Assert.*
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.security.MessageDigest
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class ApkjBackupManagerTest {

    private val manager = ApkjBackupManager()

    @Test
    fun `round trip archive preserves FSRS state, Cram progress, subdecks, favorites, and review history`() {
        val cat = CategoryEntity(id = "cat-1", name = "Anatomy")
        val mainDeck = DeckEntity(id = "deck-main", title = "Neuroscience", categoryId = "cat-1", isMainDeck = true)
        val subDeck = DeckEntity(
            id = "deck-1",
            title = "Cranial Nerves",
            categoryId = "cat-1",
            parentDeckId = "deck-main",
            isFavorite = true
        )
        val card = CardEntity(
            id = "card-1",
            deckId = "deck-1",
            front = "CN I",
            back = "Olfactory",
            isFavorite = true,
            cramDifficulty = CramDifficulty.MODERATE,
            cramReviewCount = 4,
            lastCramStudiedAt = 8888888L,
            status = CardStatus.REVIEW,
            difficulty = 4.2,
            stability = 12.5,
            intervalDays = 12.0,
            previousIntervalDays = 4.0,
            learningStepIndex = 2,
            reviewCount = 3,
            correctCount = 3,
            lapses = 1,
            lastReviewedAt = 7777777L,
            dueAt = 9999999L
        )
        val history = ReviewHistoryEntity(
            id = "hist-1",
            cardId = "card-1",
            deckId = "deck-1",
            rating = ReviewRating.GOOD,
            previousIntervalDays = 4.0,
            newIntervalDays = 12.0,
            dueAt = 9999999L,
            difficultyAfter = 4.2,
            stabilityAfter = 12.5,
            sessionId = "sess-1"
        )
        val payload = ApkjPayload(
            categories = listOf(cat),
            decks = listOf(mainDeck, subDeck),
            cards = listOf(card),
            reviewHistory = listOf(history),
            settings = listOf(AppSettingsEntity("theme_mode", "dark"))
        )

        val bytes = manager.writeToByteArray(payload, ExportScope.FULL)
        val inspected = manager.readFromByteArray(bytes)

        assertEquals(ApkjManifest.FORMAT_ID, inspected.manifest.format)
        assertEquals(2, inspected.payload.decks.size)
        val restoredSub = inspected.payload.decks.first { it.id == "deck-1" }
        assertEquals("deck-main", restoredSub.parentDeckId)

        val restoredCard = inspected.payload.cards.first()
        assertEquals(12.5, restoredCard.stability, 0.001)
        assertEquals(9999999L, restoredCard.dueAt)
        assertEquals(CramDifficulty.MODERATE, restoredCard.cramDifficulty)
        assertEquals(4, restoredCard.cramReviewCount)
        assertEquals(8888888L, restoredCard.lastCramStudiedAt)
        assertEquals(ReviewRating.GOOD, inspected.payload.reviewHistory.first().rating)
    }

    @Test
    fun `filterPayloadForDecks preserves card categories, parent categories, and scoped notes`() {
        val parentCat = CategoryEntity(id = "cat-root", name = "Sciences")
        val cardCat = CategoryEntity(id = "cat-card", name = "Neuro", parentCategoryId = "cat-root")
        val unrelatedCat = CategoryEntity(id = "cat-other", name = "History")

        val deck1 = DeckEntity(id = "d1", title = "Biology")
        val deck2 = DeckEntity(id = "d2", title = "World History", categoryId = "cat-other")
        val card1 = CardEntity(id = "c1", deckId = "d1", front = "Synapse", back = "Gap", categoryId = "cat-card")
        val card2 = CardEntity(id = "c2", deckId = "d2", front = "1776", back = "USA")
        val note1 = DeckNoteEntity(id = "n1", deckId = "d1", title = "Neuro Notes", contentJson = "{}")
        val note2 = DeckNoteEntity(id = "n2", deckId = "d2", title = "History Notes", contentJson = "{}")

        val fullPayload = ApkjPayload(
            categories = listOf(parentCat, cardCat, unrelatedCat),
            decks = listOf(deck1, deck2),
            cards = listOf(card1, card2),
            deckNotes = listOf(note1, note2)
        )

        val scoped = manager.filterPayloadForDecks(fullPayload, setOf("d1"))
        assertEquals(listOf("d1"), scoped.decks.map { it.id })
        assertEquals(listOf("c1"), scoped.cards.map { it.id })
        assertEquals(listOf("n1"), scoped.deckNotes.map { it.id })
        assertEquals(setOf("cat-root", "cat-card"), scoped.categories.map { it.id }.toSet())
    }

    @Test
    fun `native rush archive supports includeProgress false and legacy RUSH_APKJ_ARCHIVE format`() {
        val card = CardEntity(
            id = "c-mcq",
            deckId = "d-1",
            front = "Which nerve innervates deltoid?",
            back = "Axillary nerve",
            cardType = CardType.MULTIPLE_CHOICE,
            typeMetadataJson = """{"mcq":{"choices":[{"label":"A","text":"Axillary"}],"correctLabel":"A"}}""",
            cramDifficulty = CramDifficulty.EASY,
            cramReviewCount = 3,
            status = CardStatus.REVIEW,
            stability = 9.0,
            reviewCount = 5
        )
        val payload = ApkjPayload(
            decks = listOf(DeckEntity(id = "d-1", title = "Anatomy")),
            cards = listOf(card),
            reviewHistory = listOf(
                ReviewHistoryEntity(
                    id = "h-1",
                    cardId = "c-mcq",
                    deckId = "d-1",
                    rating = ReviewRating.EASY,
                    previousIntervalDays = 2.0,
                    newIntervalDays = 9.0,
                    dueAt = 1000L,
                    difficultyAfter = 3.0,
                    stabilityAfter = 9.0,
                    sessionId = "s-1"
                )
            )
        )

        val noProgressBytes = manager.writeToByteArray(payload, ExportScope.SELECTED_DECKS, includeProgress = false)
        val noProgressInspected = manager.readFromByteArray(noProgressBytes)
        assertEquals(ApkjManifest.FORMAT_ID, noProgressInspected.manifest.format)
        assertFalse(noProgressInspected.manifest.includeProgress)
        assertTrue(noProgressInspected.payload.reviewHistory.isEmpty())
        assertEquals(CardStatus.NEW, noProgressInspected.payload.cards.first().status)
        assertEquals(CardType.MULTIPLE_CHOICE, noProgressInspected.payload.cards.first().cardType)
        assertNotNull(noProgressInspected.payload.cards.first().typeMetadataJson)

        val legacyBytes = manager.writeToByteArray(
            payload,
            ExportScope.FULL,
            formatId = ApkjManifest.LEGACY_APKJ_FORMAT_ID
        )
        val legacyInspected = manager.readFromByteArray(legacyBytes)
        assertEquals(ApkjManifest.LEGACY_APKJ_FORMAT_ID, legacyInspected.manifest.format)
        assertEquals(1, legacyInspected.payload.cards.size)
    }

    @Test
    fun `manifest embeds categoryCount and categorizedDeckCount and readManifest reads without unpacking media`() {
        val parent = CategoryEntity(id = "cat-parent", name = "Medicine", colorHex = "#A53860", sortOrder = 0)
        val child = CategoryEntity(
            id = "cat-child",
            name = "Pharmacology",
            parentCategoryId = "cat-parent",
            description = "Drug mechanisms",
            colorHex = "#DA627D",
            sortOrder = 1
        )
        val trashed = CategoryEntity(id = "cat-trash", name = "Old", deletedAt = 1234L)
        val deck1 = DeckEntity(id = "d-cat", title = "Cardiac Drugs", categoryId = "cat-child")
        val deck2 = DeckEntity(id = "d-uncat", title = "Misc Notes", categoryId = null)

        val payload = ApkjPayload(
            categories = listOf(parent, child, trashed),
            decks = listOf(deck1, deck2),
            cards = listOf(CardEntity(id = "c-1", deckId = "d-cat", front = "Q", back = "A", categoryId = "cat-child"))
        )

        val bytes = manager.writeToByteArray(payload, ExportScope.FULL)
        val manifestOnly = manager.readManifest(bytes.inputStream())
        assertNotNull(manifestOnly)
        assertEquals(2, manifestOnly!!.categoryCount)
        assertEquals(1, manifestOnly.categorizedDeckCount)

        val inspected = manager.readFromByteArray(bytes)
        assertEquals(2, inspected.manifest.categoryCount)
        assertEquals(1, inspected.manifest.categorizedDeckCount)
        val restoredChild = inspected.payload.categories.first { it.id == "cat-child" }
        assertEquals("cat-parent", restoredChild.parentCategoryId)
        assertEquals("Drug mechanisms", restoredChild.description)
        assertEquals("#DA627D", restoredChild.colorHex)
        assertEquals("cat-child", inspected.payload.decks.first { it.id == "d-cat" }.categoryId)
    }

    @Test
    fun `v4 manifest tracks Program Course Topic counts and filterPayloadForDecks preserves tiered ancestors`() {
        val program = CategoryEntity(id = "p1", name = "Nursing", level = CategoryLevel.PROGRAM)
        val course = CategoryEntity(id = "c1", name = "Pediatrics", parentCategoryId = "p1", level = CategoryLevel.COURSE)
        val topic = CategoryEntity(id = "t1", name = "Immunizations", parentCategoryId = "c1", level = CategoryLevel.TOPIC)
        val deck = DeckEntity(
            id = "d1",
            title = "Childhood Vaccines",
            programCategoryId = "p1",
            courseCategoryId = "c1",
            topicCategoryId = "t1"
        )
        val payload = ApkjPayload(
            categories = listOf(program, course, topic),
            decks = listOf(deck),
            cards = listOf(CardEntity(id = "card1", deckId = "d1", front = "MMR", back = "12 months"))
        )

        val scoped = manager.filterPayloadForDecks(payload, setOf("d1"))
        assertEquals(setOf("p1", "c1", "t1"), scoped.categories.map { it.id }.toSet())

        val bytes = manager.writeToByteArray(payload, ExportScope.FULL)
        val inspected = manager.readFromByteArray(bytes)
        assertEquals(4, inspected.manifest.formatVersion)
        assertEquals(1, inspected.manifest.programCount)
        assertEquals(1, inspected.manifest.courseCount)
        assertEquals(1, inspected.manifest.topicCount)
        val restoredDeck = inspected.payload.decks.single()
        assertEquals("p1", restoredDeck.programCategoryId)
        assertEquals("c1", restoredDeck.courseCategoryId)
        assertEquals("t1", restoredDeck.topicCategoryId)
    }

    @Test
    fun `readFromByteArray loads legacy v3 rush archive missing new v4 category and cram fields`() {
        val legacyPayloadJson = """
            {
              "categories": [{"id": "cat-legacy", "name": "Anatomy"}],
              "decks": [{"id": "d-legacy", "title": "Muscles", "categoryId": "cat-legacy"}],
              "cards": [{"id": "c-legacy", "deckId": "d-legacy", "front": "Biceps", "back": "Flexion"}],
              "cramSessions": [{"id": "cs-legacy", "deckId": "d-legacy", "difficultyFilterKey": "ALL", "status": "COMPLETED"}],
              "cramQuestionStates": [{"id": "cqs-legacy", "sessionId": "cs-legacy", "cardId": "c-legacy", "orderIndex": 0, "evaluation": "RIGHT"}]
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)
        val sha = MessageDigest.getInstance("SHA-256")
            .digest(legacyPayloadJson)
            .joinToString("") { "%02x".format(it) }
        val legacyManifestJson = """
            {
              "format": "RUSH_NATIVE_ARCHIVE",
              "formatVersion": 3,
              "minReaderVersion": 1,
              "scope": "FULL",
              "deckCount": 1,
              "cardCount": 1,
              "payloadSha256": "$sha"
            }
        """.trimIndent().toByteArray(Charsets.UTF_8)

        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            zos.putNextEntry(ZipEntry(ApkjManifest.MANIFEST_ENTRY))
            zos.write(legacyManifestJson)
            zos.closeEntry()
            zos.putNextEntry(ZipEntry(ApkjManifest.PAYLOAD_ENTRY))
            zos.write(legacyPayloadJson)
            zos.closeEntry()
        }

        val inspected = manager.readFromByteArray(baos.toByteArray())
        assertEquals(3, inspected.manifest.formatVersion)
        assertEquals(CategoryLevel.GENERAL, inspected.payload.categories.single().level)
        assertNull(inspected.payload.decks.single().programCategoryId)
        assertEquals("MCQ", inspected.payload.cramSessions.single().cardFilterKey)
        assertFalse(inspected.payload.cramQuestionStates.single().isSkipped)
    }
}

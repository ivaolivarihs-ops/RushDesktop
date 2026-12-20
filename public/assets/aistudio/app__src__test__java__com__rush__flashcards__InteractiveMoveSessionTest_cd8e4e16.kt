package com.rush.flashcards

import com.rush.flashcards.data.local.entity.DeckEntity
import com.rush.flashcards.domain.DestinationSearchIndex
import com.rush.flashcards.domain.InteractiveMoveSession
import com.rush.flashcards.domain.InteractiveMoveValidator
import com.rush.flashcards.domain.MoveItemType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class InteractiveMoveSessionTest {

    private fun sampleDecks(): List<DeckEntity> = listOf(
        DeckEntity(id = "main_bio", title = "Biology", isMainDeck = true, parentDeckId = null),
        DeckEntity(id = "sub_cell", title = "Cell Biology", isMainDeck = false, parentDeckId = "main_bio"),
        DeckEntity(id = "sub_organelles", title = "Organelles", isMainDeck = false, parentDeckId = "sub_cell"),
        DeckEntity(id = "main_chem", title = "Chemistry", isMainDeck = true, parentDeckId = null),
        DeckEntity(id = "sub_organic", title = "Organic Chemistry", isMainDeck = false, parentDeckId = "main_chem")
    )

    @Test
    fun `formatSessionHeader formats singular and plural decks and flashcards`() {
        assertEquals(
            "Moving 1 deck",
            InteractiveMoveValidator.formatSessionHeader(
                InteractiveMoveSession(MoveItemType.DECKS, setOf("main_bio"))
            )
        )
        assertEquals(
            "Moving 3 decks",
            InteractiveMoveValidator.formatSessionHeader(
                InteractiveMoveSession(MoveItemType.DECKS, setOf("a", "b", "c"))
            )
        )
        assertEquals(
            "Moving 1 flashcard",
            InteractiveMoveValidator.formatSessionHeader(
                InteractiveMoveSession(MoveItemType.CARDS, setOf("c1"), sourceDeckId = "sub_cell")
            )
        )
        assertEquals(
            "Moving 12 flashcards",
            InteractiveMoveValidator.formatSessionHeader(
                InteractiveMoveSession(MoveItemType.CARDS, (1..12).map { "c$it" }.toSet(), sourceDeckId = "sub_cell")
            )
        )
    }

    @Test
    fun `moving decks prevents cycles into self or nested descendants and allows valid parents or Home`() {
        val index = DestinationSearchIndex.buildFromDecks(sampleDecks())
        val session = InteractiveMoveSession(
            itemType = MoveItemType.DECKS,
            selectedIds = setOf("main_bio"),
            sourceDeckId = null,
            currentBrowsingDeckId = null
        )

        val blocked = InteractiveMoveValidator.computeBlockedDeckIds(session, index)
        assertEquals(setOf("main_bio", "sub_cell", "sub_organelles"), blocked)

        // Already at Home
        val atHome = InteractiveMoveValidator.validateMoveDestination(session, null, index)
        assertFalse(atHome.canMoveHere)
        assertTrue(atHome.isSameOrigin)

        // Cannot move into self
        val intoSelf = InteractiveMoveValidator.validateMoveDestination(session, "main_bio", index)
        assertFalse(intoSelf.canMoveHere)

        // Cannot move into direct or deeply nested subdeck
        val intoChild = InteractiveMoveValidator.validateMoveDestination(session, "sub_cell", index)
        assertFalse(intoChild.canMoveHere)
        val intoGrandchild = InteractiveMoveValidator.validateMoveDestination(session, "sub_organelles", index)
        assertFalse(intoGrandchild.canMoveHere)

        // Can move into Chemistry or Organic Chemistry
        assertTrue(InteractiveMoveValidator.validateMoveDestination(session, "main_chem", index).canMoveHere)
        assertTrue(InteractiveMoveValidator.validateMoveDestination(session, "sub_organic", index).canMoveHere)
    }

    @Test
    fun `moving nested subdeck to Home is valid while moving to its current parent is blocked`() {
        val index = DestinationSearchIndex.buildFromDecks(sampleDecks())
        val session = InteractiveMoveSession(
            itemType = MoveItemType.DECKS,
            selectedIds = setOf("sub_cell"),
            sourceDeckId = "main_bio",
            currentBrowsingDeckId = "main_bio"
        )

        // Same parent deck
        val sameParent = InteractiveMoveValidator.validateMoveDestination(session, "main_bio", index)
        assertFalse(sameParent.canMoveHere)
        assertTrue(sameParent.isSameOrigin)

        // Navigating to Home allows promoting subdeck to top level
        val toHome = InteractiveMoveValidator.validateMoveDestination(session, null, index)
        assertTrue(toHome.canMoveHere)
    }

    @Test
    fun `moving flashcards requires opening a non-source destination deck`() {
        val index = DestinationSearchIndex.buildFromDecks(sampleDecks())
        val session = InteractiveMoveSession(
            itemType = MoveItemType.CARDS,
            selectedIds = setOf("card_1", "card_2"),
            sourceDeckId = "sub_cell",
            currentBrowsingDeckId = null
        )

        // At Home: flashcards cannot be dropped directly onto Home
        val atHome = InteractiveMoveValidator.validateMoveDestination(session, null, index)
        assertFalse(atHome.canMoveHere)

        // At source deck: already in this deck
        val atSource = InteractiveMoveValidator.validateMoveDestination(session, "sub_cell", index)
        assertFalse(atSource.canMoveHere)
        assertTrue(atSource.isSameOrigin)

        // At any other deck/subdeck: valid destination
        assertTrue(InteractiveMoveValidator.validateMoveDestination(session, "main_bio", index).canMoveHere)
        assertTrue(InteractiveMoveValidator.validateMoveDestination(session, "sub_organic", index).canMoveHere)
    }
}

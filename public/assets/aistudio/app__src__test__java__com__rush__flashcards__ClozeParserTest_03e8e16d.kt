package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.domain.ClozeParser
import org.junit.Assert.*
import org.junit.Test

class ClozeParserTest {

    @Test
    fun `extracts cloze indices and renders prompt and revealed text`() {
        val text = "The {{c1::mitochondria}} produces {{c2::ATP::energy}}."
        assertTrue(ClozeParser.hasClozeSyntax(text))
        assertEquals(listOf(1, 2), ClozeParser.extractClozeIndices(text))
        assertEquals(3, ClozeParser.nextClozeIndex(text))

        assertEquals("The [...] produces ATP.", ClozeParser.renderPrompt(text, 1))
        assertEquals("The mitochondria produces [energy].", ClozeParser.renderPrompt(text, 2))
        assertEquals("The **mitochondria** produces **ATP**.", ClozeParser.renderRevealed(text))
    }

    @Test
    fun `expands multi-cloze card into separate study items`() {
        val card = CardEntity(
            id = "c1",
            deckId = "d1",
            front = "{{c1::Sodium}} and {{c2::Potassium}} regulate action potentials",
            back = "Ion channels"
        )
        val expanded = ClozeParser.expandCardsForStudy(listOf(card))
        assertEquals(2, expanded.size)
        assertEquals(1, expanded[0].activeClozeIndex)
        assertEquals(2, expanded[1].activeClozeIndex)
    }
}

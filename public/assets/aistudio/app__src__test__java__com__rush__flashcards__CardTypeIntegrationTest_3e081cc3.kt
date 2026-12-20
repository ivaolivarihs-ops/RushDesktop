package com.rush.flashcards

import com.rush.flashcards.data.local.entity.CardEntity
import com.rush.flashcards.data.local.entity.CardType
import com.rush.flashcards.domain.CardTypeDetector
import com.rush.flashcards.domain.McqChoice
import com.rush.flashcards.domain.McqMetadata
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CardTypeIntegrationTest {

    @Test
    fun automaticBasicDetection_plainQuestionAndAnswer() {
        val front = "What is the primary pacemaker of the heart?"
        val back = "Sinoatrial (SA) node"
        val res = CardTypeDetector.detect(front = front, back = back, notes = "Cardiac physiology")

        assertEquals(CardType.BASIC, res.cardType)
        assertFalse(res.isManualOverride)
        assertNull(res.mcqMetadata)
    }

    @Test
    fun automaticClozeDetection_clozeSyntaxInFront() {
        val front = "The {{c1::SA node}} initiates cardiac impulses at {{c2::60–100}} bpm."
        val back = "SA node; 60–100 bpm"
        val res = CardTypeDetector.detect(front = front, back = back)

        assertEquals(CardType.CLOZE, res.cardType)
        assertFalse(res.isManualOverride)
    }

    @Test
    fun validThreeChoiceMcqDetection_extractsQuestionChoicesAnswerAndRationale() {
        val front = """
            Which vessel carries oxygenated blood from the lungs to the left atrium?
            A. Pulmonary artery
            B. Pulmonary vein
            C. Superior vena cava
        """.trimIndent()
        val back = "B. Pulmonary vein"
        val notes = "Pulmonary veins return oxygenated blood to the left atrium."

        val res = CardTypeDetector.detect(front = front, back = back, notes = notes)

        assertEquals(CardType.MULTIPLE_CHOICE, res.cardType)
        assertNotNull(res.mcqMetadata)
        val meta = res.mcqMetadata as McqMetadata
        assertEquals("Which vessel carries oxygenated blood from the lungs to the left atrium?", meta.question)
        assertEquals(listOf("A", "B", "C"), meta.choices.map { it.label })
        assertEquals("Pulmonary vein", meta.choices[1].text)
        assertEquals("B. Pulmonary vein", meta.correctAnswer)
        assertEquals(notes, meta.rationale)
    }

    @Test
    fun optionalChoicesDThroughH_detectedWhenConsecutiveFromA() {
        val front = """
            Select the option:
            A. Choice A
            B. Choice B
            C. Choice C
            D. Choice D
            E. Choice E
            F. Choice F
            G. Choice G
            H. Choice H
        """.trimIndent()
        val res = CardTypeDetector.detect(front = front, back = "D. Choice D")

        assertEquals(CardType.MULTIPLE_CHOICE, res.cardType)
        assertNotNull(res.mcqMetadata)
        val meta = res.mcqMetadata as McqMetadata
        assertEquals(8, meta.choices.size)
        assertEquals("H", meta.choices.last().label)
        assertEquals("Choice H", meta.choices.last().text)
    }

    @Test
    fun invalidOrIncompleteMcqPatterns_fallBackToBasicOrCloze() {
        // Only two choices (A and B) -> not a valid >= 3 consecutive MCQ
        val twoChoicesFront = """
            Pick one:
            A. First
            B. Second
        """.trimIndent()
        val twoRes = CardTypeDetector.detect(front = twoChoicesFront, back = "A. First")
        assertEquals(CardType.BASIC, twoRes.cardType)

        // Skipped label (A, B, D without C) -> not consecutive from A
        val skippedFront = """
            Pick one:
            A. First
            B. Second
            D. Fourth
        """.trimIndent()
        val skippedRes = CardTypeDetector.detect(front = skippedFront, back = "A. First")
        assertEquals(CardType.BASIC, skippedRes.cardType)
    }

    @Test
    fun manualClassificationAndOverridePersistence_notReplacedBySubsequentAutoDetection() {
        val mcqFront = """
            Stem:
            A. Opt 1
            B. Opt 2
            C. Opt 3
        """.trimIndent()
        val card = CardEntity(
            id = "card-1",
            deckId = "deck-1",
            front = mcqFront,
            back = "Opt 1",
            cardType = CardType.BASIC
        )
        val manuallyOverridden = CardTypeDetector.classifyManually(card, CardType.BASIC)
        assertEquals(CardType.BASIC, manuallyOverridden.cardType)
        assertTrue(CardTypeDetector.isManualOverride(manuallyOverridden.typeMetadataJson))

        // Subsequent automatic detection (explicitCardType = null) must preserve BASIC override
        val afterEdit = CardTypeDetector.detect(
            front = mcqFront,
            back = "Opt 1",
            notes = "Updated note",
            existingMetadataJson = manuallyOverridden.typeMetadataJson,
            currentCardType = manuallyOverridden.cardType
        )
        assertEquals(CardType.BASIC, afterEdit.cardType)
        assertTrue(afterEdit.isManualOverride)
    }

    @Test
    fun editingContentWithoutLosingMcqMetadata_preservesChoicesAnswerAndRationale() {
        val initialMeta = McqMetadata(
            question = "Original stem?",
            choices = listOf(
                McqChoice("A", "Alpha"),
                McqChoice("B", "Beta"),
                McqChoice("C", "Gamma")
            ),
            correctAnswer = "C",
            rationale = "Gamma is the third letter."
        )
        val encoded = CardTypeDetector.encodeMetadata(initialMeta, manualOverride = false)
        val updatedFront = """
            Original stem? (revised)
            A. Alpha
            B. Beta
            C. Gamma
        """.trimIndent()
        val afterEdit = CardTypeDetector.detect(
            front = updatedFront,
            back = "C",
            notes = "Gamma is the third letter.",
            existingMetadataJson = encoded,
            currentCardType = CardType.MULTIPLE_CHOICE
        )

        assertEquals(CardType.MULTIPLE_CHOICE, afterEdit.cardType)
        val parsed = CardTypeDetector.parseMcqMetadata(afterEdit.metadataJson)
        assertNotNull(parsed)
        val meta = parsed as McqMetadata
        assertEquals("C", meta.correctAnswer)
        assertEquals("Gamma is the third letter.", meta.rationale)
        assertEquals(3, meta.choices.size)
    }
}

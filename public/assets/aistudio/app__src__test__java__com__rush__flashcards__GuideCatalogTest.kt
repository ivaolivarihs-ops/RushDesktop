package com.rush.flashcards

import com.rush.flashcards.domain.GuideCatalog
import com.rush.flashcards.domain.GuideCategory
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.navigation.RushRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideCatalogTest {

    @Test
    fun catalog_containsElevenUniqueGuidesWithSteps() {
        val guides = GuideCatalog.guides
        assertEquals(11, guides.size)
        assertEquals(guides.size, guides.map { it.id }.toSet().size)
        guides.forEach { guide ->
            assertTrue("Guide ${guide.id} must have title", guide.title.isNotBlank())
            assertTrue("Guide ${guide.id} must have steps", guide.steps.isNotEmpty())
            assertEquals(guide.steps.size, guide.steps.map { it.id }.toSet().size)
            assertFalse("startRoute must be directly navigable for ${guide.id}", guide.startRoute.contains('{'))
            assertNotNull(GuideCatalog.findById(guide.id))
        }
    }

    @Test
    fun groupedByCategory_coversAllFiveCategories() {
        val grouped = GuideCatalog.groupedByCategory()
        assertEquals(GuideCategory.entries.size, grouped.size)
        assertEquals(GuideCatalog.guides.size, grouped.sumOf { it.second.size })
    }

    @Test
    fun matchesRouteTemplate_usesExactPathWithoutPrefixCollisions() {
        assertTrue(GuideCatalog.matchesRouteTemplate("deck/abc", RushRoutes.DECK_DETAIL))
        assertTrue(GuideCatalog.matchesRouteTemplate("deck/{deckId}", RushRoutes.DECK_DETAIL))
        assertFalse(GuideCatalog.matchesRouteTemplate("deck/{deckId}/notes", RushRoutes.DECK_DETAIL))
        assertTrue(GuideCatalog.matchesRouteTemplate("deck/{deckId}/notes", RushRoutes.DECK_NOTES))
        assertTrue(GuideCatalog.matchesRouteTemplate("review/{deckId}?cardType=MCQ", RushRoutes.REVIEWER))
        assertTrue(GuideCatalog.matchesRouteTemplate("diagnostic_results?assessmentId=1", RushRoutes.DIAGNOSTIC_RESULTS))
        assertFalse(GuideCatalog.matchesRouteTemplate("home", RushRoutes.SETTINGS))
    }

    @Test
    fun timerGuide_pointsDirectlyToReviewerAndNeverToSettings() {
        val timerGuide = GuideCatalog.findById("timer_controls")
        assertNotNull(timerGuide)
        assertEquals(RushRoutes.HOME, timerGuide!!.startRoute)
        assertTrue(timerGuide.steps.none { it.route == RushRoutes.SETTINGS })
        assertTrue(timerGuide.steps.any { it.targetId == GuideTargets.REVIEWER_TIMER_BTN })
    }

    @Test
    fun dynamicRouteSteps_provideFallbackHintsAndValidMatches() {
        val allGuides = GuideCatalog.guides
        allGuides.forEach { guide ->
            guide.steps.forEach { step ->
                assertTrue("Step ${step.id} must have matchRoutes", step.matchRoutes.isNotEmpty())
                assertTrue("Step ${step.id} route must be in matchRoutes", step.route in step.matchRoutes)
                if (step.route.contains('{') && step.targetId != null) {
                    assertFalse(
                        "Parameterized step ${step.id} with targetId should include a fallbackHint",
                        step.fallbackHint.isNullOrBlank()
                    )
                }
            }
        }
        val deckNotesGuide = GuideCatalog.findById("deck_notes")!!
        assertFalse("deck_notes first step must be directly navigable", deckNotesGuide.steps.first().route.contains('{'))
    }

    @Test
    fun completionPersistence_roundTripsFiltersUnknownAndAllowsRepeat() {
        val initial = GuideCatalog.parseCompletedIds(null)
        assertTrue(initial.isEmpty())

        val step1 = GuideCatalog.markCompleted(initial, "home_deck_org")
        val step2 = GuideCatalog.markCompleted(step1, "timer_controls")
        val ignored = GuideCatalog.markCompleted(step2, "nonexistent_guide")
        assertEquals(setOf("home_deck_org", "timer_controls"), ignored)

        val encoded = GuideCatalog.encodeCompletedIds(ignored)
        val parsed = GuideCatalog.parseCompletedIds("$encoded,bogus_id, ")
        assertEquals(setOf("home_deck_org", "timer_controls"), parsed)

        // Marking an already-completed guide remains idempotent (repeating never breaks state).
        assertEquals(parsed, GuideCatalog.markCompleted(parsed, "timer_controls"))
    }
}

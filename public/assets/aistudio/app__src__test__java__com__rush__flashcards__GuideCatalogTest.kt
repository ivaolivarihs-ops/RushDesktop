package com.rush.flashcards

import com.rush.flashcards.domain.GuideCatalog
import com.rush.flashcards.domain.GuideCategory
import org.junit.Assert.assertEquals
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

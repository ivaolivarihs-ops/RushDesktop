package com.rush.flashcards

import com.rush.flashcards.domain.GuideCatalog
import com.rush.flashcards.domain.GuideCategory
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.guide.GuideController
import com.rush.flashcards.ui.navigation.RushRoutes
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GuideCatalogTest {

    @Test
    fun catalog_containsNineFocusedMajorGuides() {
        val guides = GuideCatalog.guides
        assertEquals(9, guides.size)
        assertEquals(guides.size, guides.map { it.id }.toSet().size)
        guides.forEach { guide ->
            assertTrue("Guide ${guide.id} must have title", guide.title.isNotBlank())
            assertTrue("Guide ${guide.id} must have intro", guide.intro.isNotBlank())
            assertTrue("Guide ${guide.id} must have steps", guide.steps.isNotEmpty())
            assertEquals(guide.steps.size, guide.steps.map { it.id }.toSet().size)
            assertFalse("startRoute must be directly navigable for ${guide.id}", guide.startRoute.contains('{'))
            assertNotNull(GuideTargets.drawerTargetFor(guide.startRoute))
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
    fun matchesRouteTemplate_usesExactSegmentsWithoutPrefixCollisions() {
        assertTrue(GuideCatalog.matchesRouteTemplate("deck/abc", RushRoutes.DECK_DETAIL))
        assertTrue(GuideCatalog.matchesRouteTemplate("deck/{deckId}", RushRoutes.DECK_DETAIL))
        assertFalse(GuideCatalog.matchesRouteTemplate("deck/{deckId}/notes", RushRoutes.DECK_DETAIL))
        assertTrue(GuideCatalog.matchesRouteTemplate("deck/{deckId}/notes", RushRoutes.DECK_NOTES))
        assertTrue(GuideCatalog.matchesRouteTemplate("review/{deckId}?cardType=MCQ", RushRoutes.REVIEWER))
        assertTrue(GuideCatalog.matchesRouteTemplate("diagnostic_results?assessmentId=1", RushRoutes.DIAGNOSTIC_RESULTS))
        assertFalse(GuideCatalog.matchesRouteTemplate("home", RushRoutes.SETTINGS))
    }

    @Test
    fun homeFirstGuides_startDirectlyOnHomeUsingRealControls() {
        val homeFirstIds = listOf(
            "home_deck_org",
            "create_decks_cards",
            "study_modes",
            "weekly_diagnostic",
            "stats_progress",
            "deck_notes",
            "import_export"
        )
        homeFirstIds.forEach { id ->
            val guide = GuideCatalog.findById(id)!!
            assertEquals("Guide $id should start on Home", RushRoutes.HOME, guide.startRoute)
            assertEquals("Step 0 of $id should be on Home", RushRoutes.HOME, guide.steps.first().route)
        }

        val controller = GuideController(onGuideCompleted = {})
        controller.onRouteChanged(RushRoutes.HOME)

        controller.startGuide("create_decks_cards")
        val createPrompt = controller.currentPrompt()!!
        assertFalse(createPrompt.isNavigationCue)
        assertEquals(GuideTargets.HOME_CREATE_BTN, createPrompt.targetId)
        controller.onRouteChanged(RushRoutes.CREATE)
        assertEquals(GuideTargets.CREATE_MAIN_SECTION, controller.currentPrompt()!!.targetId)

        controller.onRouteChanged(RushRoutes.HOME)
        controller.startGuide("stats_progress")
        val statsPrompt = controller.currentPrompt()!!
        assertFalse(statsPrompt.isNavigationCue)
        assertEquals(GuideTargets.HOME_HEATMAP, statsPrompt.targetId)
        controller.onRouteChanged(RushRoutes.HISTORY)
        assertEquals(GuideTargets.STATS_CATEGORY_TABS, controller.currentPrompt()!!.targetId)

        controller.onRouteChanged(RushRoutes.HOME)
        controller.startGuide("import_export")
        val importPrompt = controller.currentPrompt()!!
        assertFalse(importPrompt.isNavigationCue)
        assertEquals(GuideTargets.HOME_IMPORT_BTN, importPrompt.targetId)
        controller.onRouteChanged(RushRoutes.IMPORT)
        assertEquals(GuideTargets.IMPORT_SOURCE_TABS, controller.currentPrompt()!!.targetId)
        assertTrue(GuideCatalog.findById("import_export")!!.steps.any { it.targetId == GuideTargets.HOME_EXPORT_BTN })
    }

    @Test
    fun guidedNavigation_teachesMenuAndDrawerForNonHomeFeaturesWithoutTeleporting() {
        val controller = GuideController(onGuideCompleted = {})
        controller.onRouteChanged(RushRoutes.HOME)
        controller.startGuide("categories_move")

        val menuPrompt = controller.currentPrompt()!!
        assertTrue(menuPrompt.isNavigationCue)
        assertEquals(GuideTargets.TOP_MENU, menuPrompt.targetId)
        assertTrue(menuPrompt.allowInteraction)

        // Tapping Next during a required navigation step never teleports.
        controller.nextStep()
        assertEquals(0, controller.stepIndex)
        assertEquals(RushRoutes.HOME, controller.currentRoute)

        // Opening the drawer shifts the cue to the Categories menu row once settled.
        controller.onDrawerStateChanged(targetOpen = true, settledOpen = true)
        val drawerPrompt = controller.currentPrompt()!!
        assertTrue(drawerPrompt.isNavigationCue)
        assertEquals(GuideTargets.DRAWER_CATEGORIES, drawerPrompt.targetId)
        assertTrue(drawerPrompt.isWideDrawerTarget)

        // Reaching Categories transitions smoothly into the real feature steps.
        controller.onDrawerStateChanged(targetOpen = false, settledOpen = false)
        controller.onRouteChanged(RushRoutes.CATEGORIES)
        val featurePrompt = controller.currentPrompt()!!
        assertFalse(featurePrompt.isNavigationCue)
        assertEquals(GuideTargets.CATEGORIES_SECTION, featurePrompt.targetId)
    }

    @Test
    fun studyGuide_bundlesTimersAndFsrsAndExcludesRetiredStandaloneGuides() {
        assertEquals(null, GuideCatalog.findById("timer_controls"))
        assertEquals(null, GuideCatalog.findById("fsrs_controls"))
        val studyGuide = GuideCatalog.findById("study_modes")!!
        assertTrue(studyGuide.steps.any { it.targetId == GuideTargets.REVIEWER_TIMER_BTN })
        assertTrue(studyGuide.steps.any { it.targetId == GuideTargets.REVIEWER_CONTROLS })
    }

    @Test
    fun dynamicRouteSteps_provideFallbackHints() {
        GuideCatalog.guides.forEach { guide ->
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
    }

    @Test
    fun completionPersistence_roundTripsFiltersRetiredIdsAndAllowsRepeat() {
        val parsed = GuideCatalog.parseCompletedIds("home_deck_org,timer_controls,fsrs_controls,study_modes, ")
        assertEquals(setOf("home_deck_org", "study_modes"), parsed)

        val encoded = GuideCatalog.encodeCompletedIds(parsed)
        assertEquals("home_deck_org,study_modes", encoded)
        assertEquals(parsed, GuideCatalog.markCompleted(parsed, "study_modes"))
    }
}

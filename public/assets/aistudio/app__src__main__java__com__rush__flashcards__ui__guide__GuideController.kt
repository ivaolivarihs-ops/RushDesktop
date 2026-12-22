package com.rush.flashcards.ui.guide

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.rush.flashcards.domain.GuideCatalog
import com.rush.flashcards.domain.GuideDefinition
import com.rush.flashcards.domain.GuideStep

/**
 * Lightweight in-memory state holder for the active interactive walkthrough.
 * Tracks UI target coordinates ONLY while a guide is running so normal app usage has zero overhead.
 */
@Stable
class GuideController(
    private val onNavigateToRoute: (String) -> Unit,
    private val onGuideCompleted: (String) -> Unit
) {
    var activeGuide by mutableStateOf<GuideDefinition?>(null)
        private set

    var stepIndex by mutableIntStateOf(0)
        private set

    var isShowingCompletion by mutableStateOf(false)
        private set

    val targetBounds = mutableStateMapOf<String, Rect>()

    val isActive: Boolean
        get() = activeGuide != null

    val currentStep: GuideStep?
        get() = activeGuide?.steps?.getOrNull(stepIndex)

    fun startGuide(guideId: String) {
        val guide = GuideCatalog.findById(guideId) ?: return
        targetBounds.clear()
        activeGuide = guide
        stepIndex = 0
        isShowingCompletion = false
        val firstRoute = guide.steps.firstOrNull()?.route ?: guide.startRoute
        if (isDirectNavigableRoute(firstRoute)) {
            onNavigateToRoute(firstRoute)
        }
    }

    fun repeatCurrentGuide() {
        val guide = activeGuide ?: return
        stepIndex = 0
        isShowingCompletion = false
        val firstRoute = guide.steps.firstOrNull()?.route ?: guide.startRoute
        if (isDirectNavigableRoute(firstRoute)) {
            onNavigateToRoute(firstRoute)
        }
    }

    fun nextStep() {
        val guide = activeGuide ?: return
        if (isShowingCompletion) {
            exitGuide()
            return
        }
        if (stepIndex < guide.steps.lastIndex) {
            val nextIdx = stepIndex + 1
            stepIndex = nextIdx
            val nextRoute = guide.steps[nextIdx].route
            if (isDirectNavigableRoute(nextRoute)) {
                onNavigateToRoute(nextRoute)
            }
        } else {
            isShowingCompletion = true
            onGuideCompleted(guide.id)
        }
    }

    fun previousStep() {
        val guide = activeGuide ?: return
        if (isShowingCompletion) {
            isShowingCompletion = false
            stepIndex = guide.steps.lastIndex
            val prevRoute = guide.steps[stepIndex].route
            if (isDirectNavigableRoute(prevRoute)) {
                onNavigateToRoute(prevRoute)
            }
            return
        }
        if (stepIndex > 0) {
            val prevIdx = stepIndex - 1
            stepIndex = prevIdx
            val prevRoute = guide.steps[prevIdx].route
            if (isDirectNavigableRoute(prevRoute)) {
                onNavigateToRoute(prevRoute)
            }
        }
    }

    fun exitGuide() {
        activeGuide = null
        stepIndex = 0
        isShowingCompletion = false
        targetBounds.clear()
    }

    /**
     * Auto-advances when the user taps a real UI control and navigates to the step's expected route.
     */
    fun onRouteChanged(route: String?) {
        val step = currentStep ?: return
        if (isShowingCompletion || route.isNullOrBlank()) return
        val expected = step.autoAdvanceOnRoute ?: return
        if (route == expected || route.startsWith(expected.substringBefore('?'))) {
            nextStep()
        }
    }

    fun updateTargetBounds(targetId: String, bounds: Rect) {
        if (!isActive) return
        if (bounds.width <= 0f || bounds.height <= 0f) return
        targetBounds[targetId] = bounds
    }

    companion object {
        /**
         * Dynamic parameterized routes (deck/{deckId}, review/{deckId}) require a user-selected deck,
         * so the walkthrough lets the user navigate there organically or displays a fallback hint.
         */
        fun isDirectNavigableRoute(route: String): Boolean = !route.contains('{')
    }
}

val LocalGuideController = compositionLocalOf<GuideController?> { null }

/**
 * Registers a UI element's root-window bounds for interactive walkthrough highlighting.
 * Becomes a complete no-op when no guide is active.
 */
@Composable
fun Modifier.guideTarget(targetId: String): Modifier {
    val controller = LocalGuideController.current
    if (controller == null || !controller.isActive) return this
    return this.onGloballyPositioned { coords ->
        if (coords.isAttached) {
            controller.updateTargetBounds(targetId, coords.boundsInRoot())
        }
    }
}

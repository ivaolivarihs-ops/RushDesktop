package com.rush.flashcards.ui.guide

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import com.rush.flashcards.domain.GuideCatalog
import com.rush.flashcards.domain.GuideDefinition
import com.rush.flashcards.domain.GuideStep
import com.rush.flashcards.domain.GuideTargets
import com.rush.flashcards.ui.navigation.RushRoutes
import kotlin.math.abs

/**
 * Lightweight in-memory state holder for the active interactive walkthrough.
 * Tracks bounds ONLY for the single currently active step target so normal app usage has zero overhead.
 */
@Stable
class GuideController(
    private val onNavigateToRoute: (String) -> Unit,
    private val onReturnToOrigin: (String) -> Unit,
    private val onGuideCompleted: (String) -> Unit
) {
    var activeGuide by mutableStateOf<GuideDefinition?>(null)
        private set

    var stepIndex by mutableIntStateOf(0)
        private set

    var isShowingCompletion by mutableStateOf(false)
        private set

    var currentRoute by mutableStateOf<String?>(null)
        private set

    var originRoute by mutableStateOf<String?>(null)
        private set

    // Monotonic counter incremented when the active route changes so pointer animations snap cleanly.
    var routeEpoch by mutableIntStateOf(0)
        private set

    private var suppressNextAutoAdvance: Boolean = false

    private val targetBounds = mutableStateMapOf<String, ScopedBounds>()

    private data class ScopedBounds(val route: String?, val rect: Rect)

    val isActive: Boolean
        get() = activeGuide != null

    val currentStep: GuideStep?
        get() = activeGuide?.steps?.getOrNull(stepIndex)

    fun startGuide(guideId: String) {
        val guide = GuideCatalog.findById(guideId) ?: return
        originRoute = currentRoute
        targetBounds.clear()
        suppressNextAutoAdvance = false
        activeGuide = guide
        stepIndex = 0
        isShowingCompletion = false
        val firstStep = guide.steps.firstOrNull()
        val firstStepRoute = firstStep?.route
        val alreadyMatches = firstStep != null && GuideCatalog.matchesStepRoute(currentRoute, firstStep)
        if (!alreadyMatches) {
            val destination = when {
                firstStepRoute != null && isDirectNavigableRoute(firstStepRoute) -> firstStepRoute
                isDirectNavigableRoute(guide.startRoute) -> guide.startRoute
                else -> null
            }
            if (destination != null && !GuideCatalog.matchesRouteTemplate(currentRoute, destination)) {
                suppressNextAutoAdvance = true
                onNavigateToRoute(destination)
            }
        }
    }

    fun repeatCurrentGuide() {
        val guide = activeGuide ?: return
        targetBounds.clear()
        suppressNextAutoAdvance = false
        stepIndex = 0
        isShowingCompletion = false
        val firstStep = guide.steps.firstOrNull()
        val firstStepRoute = firstStep?.route
        val alreadyMatches = firstStep != null && GuideCatalog.matchesStepRoute(currentRoute, firstStep)
        if (!alreadyMatches) {
            val destination = when {
                firstStepRoute != null && isDirectNavigableRoute(firstStepRoute) -> firstStepRoute
                isDirectNavigableRoute(guide.startRoute) -> guide.startRoute
                else -> null
            }
            if (destination != null && !GuideCatalog.matchesRouteTemplate(currentRoute, destination)) {
                suppressNextAutoAdvance = true
                onNavigateToRoute(destination)
            }
        }
    }

    fun nextStep() {
        val guide = activeGuide ?: return
        if (isShowingCompletion) {
            exitGuide(returnToOrigin = true)
            return
        }
        if (stepIndex < guide.steps.lastIndex) {
            val nextIdx = stepIndex + 1
            stepIndex = nextIdx
            val nextStep = guide.steps[nextIdx]
            if (!GuideCatalog.matchesStepRoute(currentRoute, nextStep) && isDirectNavigableRoute(nextStep.route)) {
                suppressNextAutoAdvance = true
                onNavigateToRoute(nextStep.route)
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
            val prevStep = guide.steps[stepIndex]
            if (!GuideCatalog.matchesStepRoute(currentRoute, prevStep) && isDirectNavigableRoute(prevStep.route)) {
                suppressNextAutoAdvance = true
                onNavigateToRoute(prevStep.route)
            }
            return
        }
        if (stepIndex > 0) {
            val prevIdx = stepIndex - 1
            stepIndex = prevIdx
            val prevStep = guide.steps[prevIdx]
            if (!GuideCatalog.matchesStepRoute(currentRoute, prevStep) && isDirectNavigableRoute(prevStep.route)) {
                suppressNextAutoAdvance = true
                onNavigateToRoute(prevStep.route)
            }
        }
    }

    fun exitGuide(returnToOrigin: Boolean = false) {
        val origin = originRoute
        val routeNow = currentRoute
        activeGuide = null
        stepIndex = 0
        isShowingCompletion = false
        originRoute = null
        suppressNextAutoAdvance = false
        targetBounds.clear()
        if (returnToOrigin && origin == RushRoutes.SETTINGS && routeNow != RushRoutes.SETTINGS) {
            val inProtectedSession = routeNow != null && (
                routeNow in GuideCatalog.REVIEWER_ROUTES ||
                    GuideCatalog.matchesRouteTemplate(routeNow, RushRoutes.DECK_NOTES) ||
                    GuideCatalog.matchesRouteTemplate(routeNow, RushRoutes.DIAGNOSTIC_SESSION)
                )
            if (!inProtectedSession) {
                onReturnToOrigin(origin)
            }
        }
    }

    /**
     * Tracks the current navigation route, clears screen-local bounds on transitions,
     * and auto-advances when the user taps a live control to enter an expected route.
     */
    fun onRouteChanged(route: String?) {
        val changed = route != currentRoute
        if (changed) {
            currentRoute = route
            routeEpoch += 1
            // Drop stale non-global target bounds when leaving a screen.
            val staleKeys = targetBounds.keys.filter { it !in GuideTargets.globalTargets }
            staleKeys.forEach { targetBounds.remove(it) }
        }

        if (!isActive || isShowingCompletion || route.isNullOrBlank()) return
        if (suppressNextAutoAdvance) {
            suppressNextAutoAdvance = false
            return
        }
        val step = currentStep ?: return
        if (step.autoAdvanceOnRoutes.any { expected -> GuideCatalog.matchesRouteTemplate(route, expected) }) {
            nextStep()
        }
    }

    fun shouldTrackTarget(targetId: String): Boolean {
        if (!isActive || isShowingCompletion) return false
        val step = currentStep ?: return false
        if (step.targetId != targetId) return false
        return GuideCatalog.matchesStepRoute(currentRoute, step)
    }

    fun isCurrentTarget(targetId: String): Boolean = shouldTrackTarget(targetId)

    fun currentSpotlightRect(): Rect? {
        if (!isActive || isShowingCompletion) return null
        val step = currentStep ?: return null
        val id = step.targetId ?: return null
        if (!GuideCatalog.matchesStepRoute(currentRoute, step)) return null
        val entry = targetBounds[id] ?: return null
        if (id !in GuideTargets.globalTargets && entry.route != currentRoute) return null
        return entry.rect
    }

    fun updateTargetBounds(targetId: String, bounds: Rect) {
        if (!shouldTrackTarget(targetId)) return
        if (bounds.width <= 0f || bounds.height <= 0f) return
        val existing = targetBounds[targetId]
        if (existing != null && existing.route == currentRoute && rectsAlmostEqual(existing.rect, bounds)) {
            return
        }
        targetBounds[targetId] = ScopedBounds(route = currentRoute, rect = bounds)
    }

    companion object {
        private const val EPSILON_PX = 0.5f

        /**
         * Dynamic parameterized routes (deck/{deckId}, review/{deckId}) require a user-selected deck,
         * so the walkthrough lets the user navigate there organically or displays a fallback hint.
         */
        fun isDirectNavigableRoute(route: String): Boolean = !route.contains('{')

        private fun rectsAlmostEqual(a: Rect, b: Rect): Boolean =
            abs(a.left - b.left) < EPSILON_PX &&
                abs(a.top - b.top) < EPSILON_PX &&
                abs(a.right - b.right) < EPSILON_PX &&
                abs(a.bottom - b.bottom) < EPSILON_PX
    }
}

val LocalGuideController = compositionLocalOf<GuideController?> { null }

/**
 * Registers a UI element's root-window bounds ONLY when it is the active walkthrough step's target,
 * and scrolls it into view automatically if it sits offscreen in a scrollable container.
 * Becomes a complete no-op when no guide is active.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.guideTarget(targetId: String): Modifier {
    val controller = LocalGuideController.current
    if (controller == null || !controller.isActive) return this
    val isFocused = controller.isCurrentTarget(targetId)
    if (!isFocused) return this

    val bringIntoViewRequester = remember(targetId) { BringIntoViewRequester() }
    val stepKey = controller.currentStep?.id
    LaunchedEffect(stepKey, targetId) {
        runCatching { bringIntoViewRequester.bringIntoView() }
    }

    return this
        .bringIntoViewRequester(bringIntoViewRequester)
        .onGloballyPositioned { coords ->
            if (coords.isAttached) {
                controller.updateTargetBounds(targetId, coords.boundsInRoot())
            }
        }
}

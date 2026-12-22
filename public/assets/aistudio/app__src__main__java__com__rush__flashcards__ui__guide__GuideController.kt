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
import kotlin.math.abs

/**
 * Presentation model rendered by GuideOverlay for either a live navigation cue
 * (teaching the user how to reach the next screen without teleporting) or a feature step.
 */
data class ActiveGuidePrompt(
    val title: String,
    val instruction: String,
    val locationLabel: String?,
    val targetId: String?,
    val allowInteraction: Boolean,
    val isNavigationCue: Boolean,
    val isWideDrawerTarget: Boolean,
    val fallbackHint: String?
)

/**
 * Read-only, non-teleporting walkthrough controller.
 * Observes `currentRoute` and navigation drawer state so users learn how to reach each feature themselves.
 */
@Stable
class GuideController(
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

    // Drawer target state switches instructions immediately; settled state prevents chasing mid-slide coordinates.
    var isDrawerTargetOpen by mutableStateOf(false)
        private set

    var isDrawerSettledOpen by mutableStateOf(false)
        private set

    // Incremented when user taps Next during a required navigation cue to pulse the spotlight gently.
    var nudgeToken by mutableIntStateOf(0)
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
        targetBounds.clear()
        suppressNextAutoAdvance = false
        activeGuide = guide
        stepIndex = 0
        isShowingCompletion = false
        nudgeToken = 0
    }

    fun repeatCurrentGuide() {
        if (activeGuide == null) return
        targetBounds.clear()
        suppressNextAutoAdvance = false
        stepIndex = 0
        isShowingCompletion = false
        nudgeToken = 0
    }

    /**
     * Resolves what the overlay should currently show:
     * - If the user is not yet on the step's directly navigable screen, guides them via Menu -> Drawer item.
     * - Otherwise displays the feature step itself.
     */
    fun currentPrompt(): ActiveGuidePrompt? {
        val guide = activeGuide ?: return null
        if (isShowingCompletion) return null
        val step = currentStep ?: return null

        val onStepRoute = GuideCatalog.matchesStepRoute(currentRoute, step)
        if (!onStepRoute && isDirectNavigableRoute(step.route)) {
            val destTarget = GuideTargets.drawerTargetFor(step.route)
            val fromLabel = GuideCatalog.displayNameForRoute(currentRoute)
            val toLabel = GuideCatalog.displayNameForRoute(step.route)
            if (destTarget != null) {
                return if (!isDrawerTargetOpen) {
                    ActiveGuidePrompt(
                        title = "Open the Menu",
                        instruction = "Tap Menu at the top left, then choose $toLabel to continue this guide.",
                        locationLabel = "On $fromLabel  →  Go to $toLabel",
                        targetId = GuideTargets.TOP_MENU,
                        allowInteraction = true,
                        isNavigationCue = true,
                        isWideDrawerTarget = false,
                        fallbackHint = null
                    )
                } else {
                    ActiveGuidePrompt(
                        title = "Select $toLabel",
                        instruction = "Tap $toLabel in the menu to open it yourself.",
                        locationLabel = "Menu Open  →  Go to $toLabel",
                        targetId = if (isDrawerSettledOpen) destTarget else null,
                        allowInteraction = true,
                        isNavigationCue = true,
                        isWideDrawerTarget = true,
                        fallbackHint = null
                    )
                }
            }
        }

        val currentLabel = GuideCatalog.displayNameForRoute(currentRoute)
        val stepLabel = GuideCatalog.displayNameForRoute(step.route)
        val locationLabel = if (onStepRoute) {
            "On $currentLabel"
        } else {
            "On $currentLabel  →  Open $stepLabel"
        }

        return ActiveGuidePrompt(
            title = step.title,
            instruction = step.instruction,
            locationLabel = locationLabel,
            targetId = step.targetId,
            allowInteraction = step.allowInteraction,
            isNavigationCue = false,
            isWideDrawerTarget = false,
            fallbackHint = step.fallbackHint
        )
    }

    fun nextStep() {
        val guide = activeGuide ?: return
        if (isShowingCompletion) {
            exitGuide()
            return
        }
        val prompt = currentPrompt()
        if (prompt?.isNavigationCue == true) {
            // Never teleport — nudge the user toward the highlighted navigation control instead.
            nudgeToken += 1
            return
        }
        advanceStep(guide)
    }

    private fun advanceStep(guide: GuideDefinition) {
        if (stepIndex < guide.steps.lastIndex) {
            suppressNextAutoAdvance = false
            stepIndex += 1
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
            suppressNextAutoAdvance = true
            return
        }
        if (stepIndex > 0) {
            stepIndex -= 1
            suppressNextAutoAdvance = true
        }
    }

    fun exitGuide() {
        activeGuide = null
        stepIndex = 0
        isShowingCompletion = false
        suppressNextAutoAdvance = false
        nudgeToken = 0
        targetBounds.clear()
    }

    fun onDrawerStateChanged(targetOpen: Boolean, settledOpen: Boolean) {
        val changed = targetOpen != isDrawerTargetOpen || settledOpen != isDrawerSettledOpen
        if (!changed) return
        isDrawerTargetOpen = targetOpen
        isDrawerSettledOpen = settledOpen
        if (!settledOpen) {
            GuideTargets.drawerTargets.forEach { targetBounds.remove(it) }
        }
    }

    /**
     * Tracks current navigation route, clears stale screen-local target bounds,
     * and auto-advances when the user taps a live control to enter an expected route.
     */
    fun onRouteChanged(route: String?) {
        val changed = route != currentRoute
        if (changed) {
            currentRoute = route
            val staleKeys = targetBounds.keys.filter {
                it !in GuideTargets.globalTargets && it !in GuideTargets.drawerTargets
            }
            staleKeys.forEach { targetBounds.remove(it) }
        }

        if (!isActive || isShowingCompletion || route.isNullOrBlank()) return
        if (suppressNextAutoAdvance) {
            suppressNextAutoAdvance = false
            return
        }
        val guide = activeGuide ?: return
        val step = currentStep ?: return
        if (step.autoAdvanceOnRoutes.any { expected -> GuideCatalog.matchesRouteTemplate(route, expected) }) {
            // Advance directly because currentRoute already transitioned to the destination route.
            advanceStep(guide)
        }
    }

    fun isCurrentTarget(targetId: String): Boolean {
        if (!isActive || isShowingCompletion) return false
        val prompt = currentPrompt() ?: return false
        if (prompt.targetId != targetId) return false
        if (prompt.isNavigationCue) return true
        val step = currentStep ?: return false
        return GuideCatalog.matchesStepRoute(currentRoute, step)
    }

    fun currentSpotlightRect(): Rect? {
        val prompt = currentPrompt() ?: return null
        val id = prompt.targetId ?: return null
        if (!prompt.isNavigationCue) {
            val step = currentStep ?: return null
            if (!GuideCatalog.matchesStepRoute(currentRoute, step)) return null
        }
        val entry = targetBounds[id] ?: return null
        val isGlobalOrDrawer = id in GuideTargets.globalTargets || id in GuideTargets.drawerTargets
        if (!isGlobalOrDrawer && entry.route != currentRoute) return null
        return entry.rect
    }

    fun updateTargetBounds(targetId: String, bounds: Rect) {
        if (!isCurrentTarget(targetId)) return
        if (bounds.width <= 0f || bounds.height <= 0f) return
        val existing = targetBounds[targetId]
        if (existing != null && existing.route == currentRoute && rectsAlmostEqual(existing.rect, bounds)) {
            return
        }
        targetBounds[targetId] = ScopedBounds(route = currentRoute, rect = bounds)
    }

    companion object {
        private const val EPSILON_PX = 0.5f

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
 * Registers a UI element's root-window bounds ONLY when it is the active prompt's target,
 * and scrolls it into view automatically if it sits offscreen in a scrollable container.
 * Becomes a complete no-op when no guide is active.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.guideTarget(targetId: String): Modifier {
    val controller = LocalGuideController.current
    if (controller == null || !controller.isActive) return this
    if (!controller.isCurrentTarget(targetId)) return this

    val bringIntoViewRequester = remember(targetId) { BringIntoViewRequester() }
    val stepKey = controller.currentPrompt()?.title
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

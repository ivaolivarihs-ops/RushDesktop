package com.rush.flashcards.domain

/**
 * Independent study timer configurations for Flashcards (Basic/Cloze) and Multiple Choice.
 * Each mode stores its own enabled flag and saved duration in app_settings so toggling one
 * mode off never erases its saved duration or affects the other mode.
 */
enum class StudyTimerKind(
    val displayName: String,
    val enabledSettingKey: String,
    val durationSettingKey: String,
    val defaultEnabled: Boolean,
    val defaultDurationSec: Int,
    val presetsSec: List<Int>
) {
    FLASHCARD(
        displayName = "Flashcards",
        enabledSettingKey = "timer_flashcard_enabled",
        durationSettingKey = "timer_flashcard_seconds",
        defaultEnabled = true,
        defaultDurationSec = 15,
        presetsSec = listOf(5, 10, 15, 20, 30, 45, 60, 90, 120)
    ),
    MULTIPLE_CHOICE(
        displayName = "Multiple Choice",
        enabledSettingKey = "timer_mcq_enabled",
        durationSettingKey = "timer_mcq_seconds",
        defaultEnabled = true,
        defaultDurationSec = 40,
        presetsSec = listOf(10, 15, 20, 30, 40, 60, 90, 120, 180)
    )
}

data class StudyTimerPreference(
    val enabled: Boolean,
    val durationSec: Int
)

data class StudyTimerPreferences(
    val flashcard: StudyTimerPreference = StudyTimerPreference(
        enabled = StudyTimerKind.FLASHCARD.defaultEnabled,
        durationSec = StudyTimerKind.FLASHCARD.defaultDurationSec
    ),
    val multipleChoice: StudyTimerPreference = StudyTimerPreference(
        enabled = StudyTimerKind.MULTIPLE_CHOICE.defaultEnabled,
        durationSec = StudyTimerKind.MULTIPLE_CHOICE.defaultDurationSec
    )
) {
    fun forKind(kind: StudyTimerKind): StudyTimerPreference = when (kind) {
        StudyTimerKind.FLASHCARD -> flashcard
        StudyTimerKind.MULTIPLE_CHOICE -> multipleChoice
    }

    fun forCard(isMcq: Boolean): StudyTimerPreference =
        if (isMcq) multipleChoice else flashcard

    fun withPreference(kind: StudyTimerKind, preference: StudyTimerPreference): StudyTimerPreferences =
        when (kind) {
            StudyTimerKind.FLASHCARD -> copy(flashcard = preference)
            StudyTimerKind.MULTIPLE_CHOICE -> copy(multipleChoice = preference)
        }
}

object StudyTimerConfig {
    const val MIN_DURATION_SEC = 1
    const val MAX_DURATION_SEC = 600

    fun validateDurationSec(seconds: Int): Int =
        seconds.coerceIn(MIN_DURATION_SEC, MAX_DURATION_SEC)

    fun parseCustomDurationInput(input: String): Int? {
        val trimmed = input.trim()
        if (trimmed.isEmpty()) return null
        val parsed = trimmed.toIntOrNull() ?: return null
        return parsed.takeIf { it in MIN_DURATION_SEC..MAX_DURATION_SEC }
    }

    fun resolveEnabled(rawValue: String?, kind: StudyTimerKind): Boolean {
        val trimmed = rawValue?.trim()?.lowercase()
        return when (trimmed) {
            "true" -> true
            "false" -> false
            else -> kind.defaultEnabled
        }
    }

    fun resolveDurationSec(rawValue: String?, kind: StudyTimerKind): Int {
        val parsed = rawValue?.trim()?.toIntOrNull()
        return parsed?.takeIf { it in MIN_DURATION_SEC..MAX_DURATION_SEC }
            ?: kind.defaultDurationSec
    }

    fun parsePreferences(settings: Map<String, String>): StudyTimerPreferences =
        StudyTimerPreferences(
            flashcard = StudyTimerPreference(
                enabled = resolveEnabled(settings[StudyTimerKind.FLASHCARD.enabledSettingKey], StudyTimerKind.FLASHCARD),
                durationSec = resolveDurationSec(settings[StudyTimerKind.FLASHCARD.durationSettingKey], StudyTimerKind.FLASHCARD)
            ),
            multipleChoice = StudyTimerPreference(
                enabled = resolveEnabled(settings[StudyTimerKind.MULTIPLE_CHOICE.enabledSettingKey], StudyTimerKind.MULTIPLE_CHOICE),
                durationSec = resolveDurationSec(settings[StudyTimerKind.MULTIPLE_CHOICE.durationSettingKey], StudyTimerKind.MULTIPLE_CHOICE)
            )
        )

    /**
     * Enables or disables the timer without modifying the saved duration.
     */
    fun applyToggle(current: StudyTimerPreference, enabled: Boolean): StudyTimerPreference =
        current.copy(enabled = enabled)

    /**
     * Updates the saved duration (clamped to valid bounds) without modifying the enabled state.
     */
    fun applyDuration(current: StudyTimerPreference, seconds: Int): StudyTimerPreference =
        current.copy(durationSec = validateDurationSec(seconds))

    /**
     * Restores the kind's default duration without modifying the enabled state.
     */
    fun resetDuration(current: StudyTimerPreference, kind: StudyTimerKind): StudyTimerPreference =
        current.copy(durationSec = kind.defaultDurationSec)

    /**
     * Computes initial remaining seconds for a card timer when entering or updating state.
     */
    fun computeInitialRemaining(
        isExpired: Boolean,
        isAnswerRevealed: Boolean,
        savedRemainingSec: Int?,
        prevDurationSec: Int?,
        currentDurationSec: Int
    ): Int {
        val validDuration = validateDurationSec(currentDurationSec)
        val durationChanged = prevDurationSec != null && prevDurationSec != validDuration
        return when {
            durationChanged && !isAnswerRevealed -> validDuration
            isExpired -> 0
            isAnswerRevealed -> (savedRemainingSec ?: validDuration).coerceIn(0, validDuration)
            else -> (savedRemainingSec ?: validDuration).coerceIn(0, validDuration)
        }
    }

    /**
     * Guard preventing repeated sound playback when a card stays at 0s or is revisited.
     */
    fun shouldFireExpiration(
        alreadyExpiredForKey: Boolean,
        alreadyPlayedSoundForKey: Boolean,
        enabled: Boolean,
        isAnswerRevealed: Boolean,
        remainingSec: Int
    ): Boolean = enabled && !isAnswerRevealed && remainingSec == 0 && !alreadyExpiredForKey && !alreadyPlayedSoundForKey

    fun formatDurationLabel(seconds: Int): String {
        val safe = seconds.coerceAtLeast(0)
        if (safe < 60) return "${safe}s"
        val minutes = safe / 60
        val rem = safe % 60
        return if (rem == 0) "${minutes}m" else "${minutes}m ${rem}s"
    }
}

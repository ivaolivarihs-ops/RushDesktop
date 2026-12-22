package com.rush.flashcards

import com.rush.flashcards.domain.StudyTimerConfig
import com.rush.flashcards.domain.StudyTimerKind
import com.rush.flashcards.domain.StudyTimerPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StudyTimerConfigTest {

    @Test
    fun defaults_areEnabledWith15sFlashcardsAnd40sMcq() {
        val prefs = StudyTimerConfig.parsePreferences(emptyMap())
        assertTrue(prefs.flashcard.enabled)
        assertEquals(15, prefs.flashcard.durationSec)
        assertTrue(prefs.multipleChoice.enabled)
        assertEquals(40, prefs.multipleChoice.durationSec)
    }

    @Test
    fun parsePreferences_fallsBackOnMalformedOrOutOfRangeValues() {
        val prefs = StudyTimerConfig.parsePreferences(
            mapOf(
                StudyTimerKind.FLASHCARD.enabledSettingKey to "not_a_bool",
                StudyTimerKind.FLASHCARD.durationSettingKey to "0",
                StudyTimerKind.MULTIPLE_CHOICE.enabledSettingKey to "",
                StudyTimerKind.MULTIPLE_CHOICE.durationSettingKey to "9999"
            )
        )
        assertTrue(prefs.flashcard.enabled)
        assertEquals(15, prefs.flashcard.durationSec)
        assertTrue(prefs.multipleChoice.enabled)
        assertEquals(40, prefs.multipleChoice.durationSec)
    }

    @Test
    fun disablingAndReEnabling_preservesCustomSavedDuration() {
        val initial = StudyTimerPreference(enabled = true, durationSec = 25)
        val disabled = StudyTimerConfig.applyToggle(initial, false)
        assertFalse(disabled.enabled)
        assertEquals(25, disabled.durationSec)

        val reEnabled = StudyTimerConfig.applyToggle(disabled, true)
        assertTrue(reEnabled.enabled)
        assertEquals(25, reEnabled.durationSec)
    }

    @Test
    fun flashcardAndMcqPreferences_areCompletelyIndependent() {
        val base = StudyTimerConfig.parsePreferences(emptyMap())
        val updatedFlash = base.withPreference(
            StudyTimerKind.FLASHCARD,
            StudyTimerConfig.applyDuration(
                StudyTimerConfig.applyToggle(base.flashcard, false),
                28
            )
        )
        assertFalse(updatedFlash.flashcard.enabled)
        assertEquals(28, updatedFlash.flashcard.durationSec)
        assertTrue(updatedFlash.multipleChoice.enabled)
        assertEquals(40, updatedFlash.multipleChoice.durationSec)

        val updatedMcq = updatedFlash.withPreference(
            StudyTimerKind.MULTIPLE_CHOICE,
            StudyTimerConfig.applyDuration(updatedFlash.multipleChoice, 75)
        )
        assertFalse(updatedMcq.flashcard.enabled)
        assertEquals(28, updatedMcq.flashcard.durationSec)
        assertTrue(updatedMcq.multipleChoice.enabled)
        assertEquals(75, updatedMcq.multipleChoice.durationSec)
    }

    @Test
    fun restoreDefault_resetsDurationWithoutChangingEnabledState() {
        val disabledCustom = StudyTimerPreference(enabled = false, durationSec = 55)
        val resetFlash = StudyTimerConfig.resetDuration(disabledCustom, StudyTimerKind.FLASHCARD)
        assertFalse(resetFlash.enabled)
        assertEquals(15, resetFlash.durationSec)

        val resetMcq = StudyTimerConfig.resetDuration(disabledCustom, StudyTimerKind.MULTIPLE_CHOICE)
        assertFalse(resetMcq.enabled)
        assertEquals(40, resetMcq.durationSec)
    }

    @Test
    fun parseCustomDurationInput_validatesBoundsStrictly() {
        assertEquals(1, StudyTimerConfig.parseCustomDurationInput("1"))
        assertEquals(42, StudyTimerConfig.parseCustomDurationInput(" 42 "))
        assertEquals(600, StudyTimerConfig.parseCustomDurationInput("600"))
        assertNull(StudyTimerConfig.parseCustomDurationInput(""))
        assertNull(StudyTimerConfig.parseCustomDurationInput("0"))
        assertNull(StudyTimerConfig.parseCustomDurationInput("-5"))
        assertNull(StudyTimerConfig.parseCustomDurationInput("601"))
        assertNull(StudyTimerConfig.parseCustomDurationInput("15.5"))
        assertNull(StudyTimerConfig.parseCustomDurationInput("abc"))
    }

    @Test
    fun shouldFireExpiration_triggersStrictlyOnceAndNeverWhenDisabledOrRevealed() {
        assertTrue(
            StudyTimerConfig.shouldFireExpiration(
                alreadyExpiredForKey = false,
                alreadyPlayedSoundForKey = false,
                enabled = true,
                isAnswerRevealed = false,
                remainingSec = 0
            )
        )
        assertFalse(
            StudyTimerConfig.shouldFireExpiration(
                alreadyExpiredForKey = true,
                alreadyPlayedSoundForKey = false,
                enabled = true,
                isAnswerRevealed = false,
                remainingSec = 0
            )
        )
        assertFalse(
            StudyTimerConfig.shouldFireExpiration(
                alreadyExpiredForKey = false,
                alreadyPlayedSoundForKey = true,
                enabled = true,
                isAnswerRevealed = false,
                remainingSec = 0
            )
        )
        assertFalse(
            StudyTimerConfig.shouldFireExpiration(
                alreadyExpiredForKey = false,
                alreadyPlayedSoundForKey = false,
                enabled = false,
                isAnswerRevealed = false,
                remainingSec = 0
            )
        )
        assertFalse(
            StudyTimerConfig.shouldFireExpiration(
                alreadyExpiredForKey = false,
                alreadyPlayedSoundForKey = false,
                enabled = true,
                isAnswerRevealed = true,
                remainingSec = 0
            )
        )
        assertFalse(
            StudyTimerConfig.shouldFireExpiration(
                alreadyExpiredForKey = false,
                alreadyPlayedSoundForKey = false,
                enabled = true,
                isAnswerRevealed = false,
                remainingSec = 3
            )
        )
    }

    @Test
    fun computeInitialRemaining_resetsOnDurationChangeAndPreservesExpiredCard() {
        assertEquals(
            15,
            StudyTimerConfig.computeInitialRemaining(
                isExpired = false,
                isAnswerRevealed = false,
                savedRemainingSec = null,
                prevDurationSec = null,
                currentDurationSec = 15
            )
        )
        assertEquals(
            0,
            StudyTimerConfig.computeInitialRemaining(
                isExpired = true,
                isAnswerRevealed = false,
                savedRemainingSec = 0,
                prevDurationSec = 15,
                currentDurationSec = 15
            )
        )
        assertEquals(
            30,
            StudyTimerConfig.computeInitialRemaining(
                isExpired = true,
                isAnswerRevealed = false,
                savedRemainingSec = 0,
                prevDurationSec = 15,
                currentDurationSec = 30
            )
        )
    }

    @Test
    fun formatDurationLabel_formatsCompactReadableStrings() {
        assertEquals("15s", StudyTimerConfig.formatDurationLabel(15))
        assertEquals("40s", StudyTimerConfig.formatDurationLabel(40))
        assertEquals("1m", StudyTimerConfig.formatDurationLabel(60))
        assertEquals("1m 30s", StudyTimerConfig.formatDurationLabel(90))
    }
}

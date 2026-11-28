package com.mhw.phone.helpers

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class KeyFeedbackTest {
    @Test
    fun mediumToneKeepsTheEarlierFixedVolumeAndLevelsRoundTrip() {
        assertEquals(80, toneVolumeFor(FEEDBACK_MEDIUM))
        listOf(FEEDBACK_LOW, FEEDBACK_MEDIUM, FEEDBACK_HIGH).forEach { assertEquals(it, toneLevelOf(toneVolumeFor(it))) }
        assertTrue(toneVolumeFor(FEEDBACK_LOW) < toneVolumeFor(FEEDBACK_MEDIUM))
        assertTrue(toneVolumeFor(FEEDBACK_MEDIUM) < toneVolumeFor(FEEDBACK_HIGH))
    }

    @Test
    fun anyStoredVolumeShowsAsTheNearestLevel() {
        assertEquals(FEEDBACK_LOW, toneLevelOf(0))
        assertEquals(FEEDBACK_MEDIUM, toneLevelOf(75))
        assertEquals(FEEDBACK_HIGH, toneLevelOf(500))
    }

    @Test
    fun levelsUseTickClickAndHeavyClickWithMediumTheUsualKeyClick() {
        assertEquals(android.os.VibrationEffect.EFFECT_TICK, keyEffect(FEEDBACK_LOW))
        assertEquals(android.os.VibrationEffect.EFFECT_CLICK, keyEffect(FEEDBACK_MEDIUM))
        assertEquals(android.os.VibrationEffect.EFFECT_HEAVY_CLICK, keyEffect(FEEDBACK_HIGH))
        assertEquals(android.os.VibrationEffect.EFFECT_CLICK, keyEffect(7)) // a hand-edited import
    }

    @Test
    fun olderPhonesStrongerVibrationIsLongerAndHarderAndUnknownLevelsAreMedium() {
        val (lowMs, lowAmp) = keyVibration(FEEDBACK_LOW)
        val (mediumMs, mediumAmp) = keyVibration(FEEDBACK_MEDIUM)
        val (highMs, highAmp) = keyVibration(FEEDBACK_HIGH)
        assertTrue(lowMs < mediumMs && mediumMs < highMs)
        assertTrue(lowAmp < mediumAmp && mediumAmp < highAmp && highAmp <= 255)
        assertEquals(keyVibration(FEEDBACK_MEDIUM), keyVibration(7)) // a hand-edited import
    }
}

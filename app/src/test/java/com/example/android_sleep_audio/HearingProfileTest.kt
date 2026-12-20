package com.example.android_sleep_audio

import com.example.android_sleep_audio.audio.Equalizer
import com.example.android_sleep_audio.audio.HearingProfile
import com.example.android_sleep_audio.service.totalEq
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HearingProfileTest {

    @Test
    fun youngOrOffIsFlat() {
        assertEquals(Equalizer.FLAT, HearingProfile.compensationDb(0))
        assertEquals(Equalizer.FLAT, HearingProfile.compensationDb(18))
    }

    @Test
    fun thresholdShiftFollowsIso7029Formula() {
        // ΔH = α (age − 18)²; at 4 kHz α ≈ (0.0160 + 0.0090) / 2 = 0.0125 → 60 years: 0.0125 · 42² ≈ 22 dB.
        assertEquals(22.05f, HearingProfile.thresholdShiftDb(60, 4000f), 0.01f)
        assertTrue(HearingProfile.thresholdShiftDb(70, 8000f) > HearingProfile.thresholdShiftDb(50, 8000f))
        assertTrue(HearingProfile.thresholdShiftDb(60, 8000f) > HearingProfile.thresholdShiftDb(60, 500f))
    }

    @Test
    fun compensationKeepsHighsAndLowersLowsWithoutBoosting() {
        val curve = HearingProfile.compensationDb(60)
        assertEquals(Equalizer.BAND_COUNT, curve.size)
        assertTrue("cut-only", curve.all { it <= 0f && it >= -HearingProfile.MAX_TILT_DB })
        assertEquals("8 kHz kept", 0f, curve[8])
        assertEquals("16 kHz kept", 0f, curve[9])
        assertTrue("lows lowered", curve[0] < -5f)
        // Rises (or stays) from low to high frequencies.
        assertTrue(curve.zipWithNext().all { (a, b) -> a <= b })
    }

    @Test
    fun olderMeansMoreTilt() {
        val at40 = HearingProfile.compensationDb(40)
        val at70 = HearingProfile.compensationDb(70)
        assertTrue(at70[3] <= at40[3])
    }

    @Test
    fun totalCombinesEqClarityAndAgeAndStaysCutOnly() {
        val total = totalEq(Equalizer.Preset.SLEEP.bandsDb, clarity = true, hearingAge = 80)
        assertEquals(
            Equalizer.combine(Equalizer.Preset.SLEEP.bandsDb, Equalizer.CLARITY, HearingProfile.compensationDb(80)),
            total,
        )
        assertTrue(total.all { it in Equalizer.MIN_BAND_DB..0f })
        assertEquals(Equalizer.FLAT, totalEq(Equalizer.FLAT, clarity = false, hearingAge = 0))
    }

    @Test
    fun clarityKeepsPresenceRangeAtFullLevel() {
        val presence = Equalizer.BAND_CENTERS_HZ.indices.filter { Equalizer.BAND_CENTERS_HZ[it] in 1000..4000 }
        assertTrue(presence.all { Equalizer.CLARITY[it] == 0f })
        assertTrue(Equalizer.CLARITY.all { it <= 0f })
    }
}

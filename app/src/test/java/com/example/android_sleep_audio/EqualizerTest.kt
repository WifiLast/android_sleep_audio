package com.example.android_sleep_audio

import com.example.android_sleep_audio.audio.AudioSettings
import com.example.android_sleep_audio.audio.Equalizer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EqualizerTest {

    @Test
    fun presetsAreCompleteAndCutOnly() {
        Equalizer.Preset.entries.forEach { preset ->
            assertEquals(preset.name, Equalizer.BAND_COUNT, preset.bandsDb.size)
            assertTrue(preset.name, preset.bandsDb.all { it in Equalizer.MIN_BAND_DB..Equalizer.MAX_BAND_DB })
            assertEquals(preset.name, preset.bandsDb, Equalizer.normalize(preset.bandsDb))
        }
    }

    @Test
    fun normalizeClampsSnapsAndPads() {
        val result = Equalizer.normalize(listOf(3f, -100f, -2.3f, -2.8f))
        assertEquals(listOf(0f, -24f, -2.5f, -3f, 0f, 0f, 0f, 0f, 0f, 0f), result)
    }

    @Test
    fun settingsNeverAmplify() {
        val clamped = AudioSettings(gainDb = 5f, eqDb = List(10) { 4f }).clamped()
        assertEquals(0f, clamped.gainDb)
        assertEquals(Equalizer.FLAT, clamped.eqDb)
    }

    @Test
    fun encodeDecodeRoundTripAndBadInput() {
        val bands = Equalizer.Preset.SLEEP.bandsDb
        assertEquals(bands, Equalizer.decode(Equalizer.encode(bands)))
        assertEquals(Equalizer.FLAT, Equalizer.decode(null))
        assertEquals(Equalizer.FLAT, Equalizer.decode("garbage"))
    }

    @Test
    fun presetDetection() {
        assertEquals(Equalizer.Preset.DARK, Equalizer.presetFor(Equalizer.Preset.DARK.bandsDb))
        assertNull(Equalizer.presetFor(List(10) { -1f }))
    }

    @Test
    fun cutoffsAscendAndStayAudible() {
        val cutoffs = Equalizer.BAND_CUTOFFS_HZ
        assertTrue(cutoffs.zipWithNext().all { (a, b) -> a < b })
        assertTrue(cutoffs.last() <= 20000f)
    }
}

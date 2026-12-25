package io.github.wifilast.sleepaudio

import io.github.wifilast.sleepaudio.audio.AudioEngine
import io.github.wifilast.sleepaudio.audio.InactivityTimer
import io.github.wifilast.sleepaudio.audio.SleepTimer
import org.junit.Assert.assertEquals
import org.junit.Test

class SleepTimerTest {

    private val minute = 60_000L

    @Test
    fun noFadeBeforeTheLastTenMinutes() {
        assertEquals(0f, SleepTimer.fadeOffsetDb(remainingMs = 25 * minute, totalMs = 30 * minute))
        assertEquals(0f, SleepTimer.fadeOffsetDb(remainingMs = 10 * minute, totalMs = 30 * minute))
    }

    @Test
    fun fadesLinearlyToFullDepth() {
        assertEquals(-15f, SleepTimer.fadeOffsetDb(5 * minute, 30 * minute), 0.01f)
        assertEquals(-SleepTimer.FADE_DEPTH_DB, SleepTimer.fadeOffsetDb(0, 30 * minute))
        assertEquals(-SleepTimer.FADE_DEPTH_DB, SleepTimer.fadeOffsetDb(-5_000, 30 * minute))
    }

    @Test
    fun shortTimerFadesOverItsWholeLength() {
        assertEquals(0f, SleepTimer.fadeOffsetDb(5 * minute, 5 * minute))
        assertEquals(-15f, SleepTimer.fadeOffsetDb(150_000, 5 * minute), 0.01f)
    }

    @Test
    fun defaultFadeEndsAtTheQuietestLevelForAnyFineVolume() {
        listOf(0f, -25f, -51.5f, -60f).forEach { gain ->
            val depth = SleepTimer.depthToFloorDb(gain)
            val end = gain + SleepTimer.fadeOffsetDb(0, 30 * minute, depth)
            assertEquals("fine volume $gain", AudioEngine.MIN_GAIN_DB, end, 0.001f)
            // Halfway through the fade window it is halfway down, in dB.
            assertEquals(gain - depth / 2, gain + SleepTimer.fadeOffsetDb(5 * minute, 30 * minute, depth), 0.01f)
        }
        assertEquals(0f, SleepTimer.depthToFloorDb(-60f))
    }

    @Test
    fun inactivityTimerUsesTheGivenDepth() {
        val timer = InactivityTimer()
        timer.arm(15 * minute, now = 0, userActive = false)
        assertEquals(-35f, timer.fadeOffsetDb(now = 15 * minute, depthDb = 35f))
    }

    @Test
    fun fadeOnlyEverAttenuates() {
        (0..90).forEach { m ->
            val offset = SleepTimer.fadeOffsetDb(m * minute, 90 * minute)
            assert(offset <= 0f && offset >= -SleepTimer.FADE_DEPTH_DB)
        }
    }
}

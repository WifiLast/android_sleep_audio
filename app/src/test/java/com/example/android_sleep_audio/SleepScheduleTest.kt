package com.example.android_sleep_audio

import com.example.android_sleep_audio.audio.Equalizer
import com.example.android_sleep_audio.audio.InactivityTimer
import com.example.android_sleep_audio.audio.ScheduleConfig
import com.example.android_sleep_audio.audio.ScheduleOverrides
import com.example.android_sleep_audio.audio.SleepSchedule
import com.example.android_sleep_audio.audio.SleepTimer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SleepScheduleTest {

    private val nightly = ScheduleConfig() // 21:00–07:00
    private fun at(h: Int, m: Int = 0) = h * 60 + m

    @Test
    fun defaultWindowIsNineToSeven() {
        assertFalse(SleepSchedule.isActive(nightly, at(20, 59)))
        assertTrue(SleepSchedule.isActive(nightly, at(21)))
        assertTrue(SleepSchedule.isActive(nightly, at(23, 30)))
        assertTrue(SleepSchedule.isActive(nightly, at(0)))
        assertTrue(SleepSchedule.isActive(nightly, at(6, 59)))
        assertFalse(SleepSchedule.isActive(nightly, at(7)))
        assertFalse(SleepSchedule.isActive(nightly, at(12)))
    }

    @Test
    fun sameDayWindowAndDisabled() {
        val nap = ScheduleConfig(startMinute = at(13), endMinute = at(15))
        assertTrue(SleepSchedule.isActive(nap, at(14)))
        assertFalse(SleepSchedule.isActive(nap, at(15)))
        assertFalse(SleepSchedule.isActive(nightly.copy(enabled = false), at(23)))
        assertFalse(SleepSchedule.isActive(ScheduleConfig(startMinute = 0, endMinute = 0), at(3)))
    }

    @Test
    fun resolveAppliesSleepEqAndNightModeOnlyWhenActive() {
        val dayEq = Equalizer.Preset.VOICE.bandsDb
        val off = SleepSchedule.resolve(dayEq, false, nightly, active = false, ScheduleOverrides())
        assertEquals(dayEq, off.eqDb)
        assertFalse(off.nightMode)

        val on = SleepSchedule.resolve(dayEq, false, nightly, active = true, ScheduleOverrides())
        assertEquals(Equalizer.Preset.SLEEP.bandsDb, on.eqDb)
        assertTrue(on.nightMode)
    }

    @Test
    fun manualOverridesWinDuringSleepHours() {
        val overrides = ScheduleOverrides(eqDb = Equalizer.Preset.DARK.bandsDb, nightMode = false)
        val sound = SleepSchedule.resolve(Equalizer.FLAT, false, nightly, active = true, overrides)
        assertEquals(Equalizer.Preset.DARK.bandsDb, sound.eqDb)
        assertFalse(sound.nightMode)
    }

    @Test
    fun optionsCanBeSwitchedOffIndividually() {
        val eqOnly = nightly.copy(applyNightMode = false)
        val sound = SleepSchedule.resolve(Equalizer.FLAT, false, eqOnly, active = true, ScheduleOverrides())
        assertEquals(Equalizer.Preset.SLEEP.bandsDb, sound.eqDb)
        assertFalse(sound.nightMode)
    }

    @Test
    fun inactivityTimerWaitsWhileUserIsActive() {
        val timer = InactivityTimer()
        timer.arm(durationMs = 15 * MIN, now = 0, userActive = true)
        assertTrue(timer.armed)
        assertFalse(timer.counting)
        assertEquals(0f, timer.fadeOffsetDb(now = 60 * MIN))

        timer.onInactive(now = 1_000)
        assertTrue(timer.counting)
        assertEquals(1_000 + 15 * MIN, timer.endsAt)
    }

    @Test
    fun activityResetsTheCountdownAndTheFade() {
        val timer = InactivityTimer()
        timer.arm(15 * MIN, now = 0, userActive = false)
        assertTrue(timer.fadeOffsetDb(now = 12 * MIN) < 0f) // fading in the last 10 min

        timer.onActive()
        assertFalse(timer.counting)
        assertEquals(0f, timer.fadeOffsetDb(now = 12 * MIN))

        timer.onInactive(now = 20 * MIN) // full duration again from the last activity
        assertEquals(35 * MIN, timer.endsAt)
        assertFalse(timer.isFinished(now = 34 * MIN))
        assertTrue(timer.isFinished(now = 35 * MIN))
        assertEquals(-SleepTimer.FADE_DEPTH_DB, timer.fadeOffsetDb(now = 35 * MIN))
    }

    @Test
    fun cancelledTimerIgnoresActivity() {
        val timer = InactivityTimer()
        timer.arm(15 * MIN, now = 0, userActive = true)
        timer.cancel()
        timer.onInactive(now = 5)
        assertFalse(timer.armed)
        assertFalse(timer.counting)
    }

    private companion object {
        const val MIN = 60_000L
    }
}

package io.github.wifilast.sleepaudio

import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.onNodeWithContentDescription
import io.github.wifilast.sleepaudio.audio.SleepTimer
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.wifilast.sleepaudio.audio.AudioEngine
import io.github.wifilast.sleepaudio.audio.AudioSettings
import io.github.wifilast.sleepaudio.audio.Equalizer
import androidx.compose.ui.test.assertIsSelected
import io.github.wifilast.sleepaudio.audio.EngineMode
import io.github.wifilast.sleepaudio.audio.EngineStatus
import io.github.wifilast.sleepaudio.service.AudioControlService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.After
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import androidx.compose.ui.test.performScrollTo
import io.github.wifilast.sleepaudio.audio.ScheduleConfig
import io.github.wifilast.sleepaudio.audio.HearingProfile
import io.github.wifilast.sleepaudio.audio.SoundType
import androidx.compose.ui.test.onAllNodesWithText
import io.github.wifilast.sleepaudio.audio.SleepSchedule
import io.github.wifilast.sleepaudio.data.SettingsStore
import org.junit.runner.RunWith

/** Runs on a real device: checks the effect attaches and the gain follows the controls. */
@RunWith(AndroidJUnit4::class)
class SleepAudioDeviceTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

    private lateinit var savedSchedule: ScheduleConfig
    private var wasRunning = false

    /** Tests run at any time of day, so the sleep-hours schedule is off unless a test sets it. */
    @Before
    fun disableSchedule() {
        savedSchedule = SettingsStore(context).schedule
        // Extra quiet is on by default, so the launched activity starts the service itself.
        wasRunning = SettingsStore(context).enabled
        if (wasRunning) waitFor("auto-started on launch") { AudioControlService.state.value.running }
        compose.runOnUiThread {
            AudioControlService.stop(context)
            AudioControlService.setSchedule(context, savedSchedule.copy(enabled = false))
        }
        waitFor("service stopped before test") { !AudioControlService.state.value.running }
    }

    /** Puts the user's schedule and on/off state back exactly as they were. */
    @After
    fun restoreUserState() {
        compose.runOnUiThread {
            AudioControlService.stop(context)
            AudioControlService.setSchedule(context, savedSchedule)
        }
        waitFor("service stopped after test") { !AudioControlService.state.value.running }
        if (wasRunning) {
            compose.runOnUiThread { AudioControlService.start(context) }
            waitFor("user's service restored") { AudioControlService.state.value.running }
        }
    }

    /**
     * The global effect must sit on every output that is currently playing (e.g. Bluetooth
     * A2DP), not only on the speaker output. Meaningful when something is playing.
     */
    @Test
    fun globalEffectIsOnEveryActiveOutput() {
        compose.runOnUiThread {
            AudioControlService.setMode(context, EngineMode.GLOBAL)
            AudioControlService.start(context)
        }
        waitFor("service running") { AudioControlService.state.value.running }
        Thread.sleep(500)

        val threads = shell("dumpsys media.audio_flinger").split(Regex("(?m)^Output thread ")).drop(1)
        val active = threads.filter { "Standby: no" in it }
        active.forEach { thread ->
            val name = thread.substringAfter("name ").substringBefore(",")
            val devices = Regex("Output devices: (.*)").find(thread)?.groupValues?.get(1)
            val hasEffect = "DynamicsProcessing" in thread
            Log.i(TAG, "active output $name -> $devices, DynamicsProcessing=$hasEffect")
            assertTrue("DynamicsProcessing on active output $name ($devices)", hasEffect)
        }
        if (active.isEmpty()) Log.i(TAG, "nothing playing; no active output to check")
    }

    @Test
    fun clarityAndAgeShapeTheAppliedEqualizer() {
        val saved = AudioControlService.state.value
        compose.runOnUiThread {
            AudioControlService.setMode(context, EngineMode.GLOBAL)
            AudioControlService.setEq(context, Equalizer.FLAT)
            AudioControlService.setClarity(context, false)
            AudioControlService.setHearingAge(context, 0)
            AudioControlService.start(context)
        }
        waitFor("service running") { AudioControlService.state.value.running }
        waitFor("flat total") { AudioControlService.state.value.totalEqDb == Equalizer.FLAT }

        compose.onNodeWithText("Equalizer").performClick()
        compose.onNodeWithContentDescription("Clarity").performScrollTo().performClick()
        waitFor("clarity applied") { AudioControlService.state.value.totalEqDb == Equalizer.CLARITY }

        compose.onNodeWithContentDescription("Adjust for my age").performScrollTo().performClick()
        waitFor("age 50 applied") { AudioControlService.state.value.hearingAge == 50 }
        val expected = Equalizer.combine(Equalizer.CLARITY, HearingProfile.compensationDb(50))
        waitFor("clarity + age total") { AudioControlService.state.value.totalEqDb == expected }
        assertTrue("never louder", AudioControlService.state.value.totalEqDb.all { it <= 0f })
        assertEquals("user EQ untouched", Equalizer.FLAT, AudioControlService.state.value.eqDb)

        compose.runOnUiThread {
            AudioControlService.setClarity(context, saved.clarity)
            AudioControlService.setHearingAge(context, saved.hearingAge)
            AudioControlService.setEq(context, saved.eqDb)
        }
    }

    @Test
    fun generatedSoundPlaysThroughTheEffectAndStops() {
        val saved = AudioControlService.state.value
        compose.runOnUiThread {
            AudioControlService.setMode(context, EngineMode.GLOBAL)
            AudioControlService.setSoundLevel(context, -40f) // as quiet as possible during the test
            AudioControlService.setSoundMinutes(context, 15)
        }
        compose.onNodeWithText("Sounds").performClick()
        compose.onNodeWithContentDescription("Play Pink noise").performScrollTo().performClick()
        waitFor("pink noise playing") { AudioControlService.state.value.sound == SoundType.PINK_NOISE }
        assertTrue("Extra quiet turned on for the sound", AudioControlService.state.value.running)
        val remaining = AudioControlService.state.value.soundEndsAtElapsed - android.os.SystemClock.elapsedRealtime()
        assertTrue("stops by itself after ~15 min", remaining in (14 * 60_000L)..(15 * 60_000L))

        Thread.sleep(800)
        val playback = shell("dumpsys audio")
        val ourPid = android.os.Process.myPid()
        assertTrue(
            "our AudioTrack is playing",
            playback.lines().any { "u/pid:" in it && "/$ourPid " in it && "state:started" in it },
        )
        val flinger = shell("dumpsys media.audio_flinger")
        val active = flinger.split(Regex("(?m)^Output thread ")).drop(1).filter { "Standby: no" in it }
        active.forEach { thread ->
            Log.i(
                TAG,
                "sound test output ${thread.substringAfter("name ").substringBefore(",")}: " +
                    "${Regex("Output devices: (.*)").find(thread)?.groupValues?.get(1)} " +
                    "flags=${Regex("AudioStreamOut: \\S+ flags (.*)").find(thread)?.groupValues?.get(1)} " +
                    "ourTrack=${Regex("(?m)^\\s+\\d+\\s+\\S+\\s+$ourPid/").containsMatchIn(thread)} " +
                    "DynamicsProcessing=${"DynamicsProcessing" in thread}",
            )
        }
        assertTrue("effect on every active output", active.all { "DynamicsProcessing" in it })

        compose.onAllNodesWithText("Stop")[0].performScrollTo().performClick()
        waitFor("sound stopped") { AudioControlService.state.value.sound == null }

        compose.runOnUiThread {
            AudioControlService.setSoundLevel(context, saved.soundLevelDb)
            AudioControlService.setSoundMinutes(context, saved.soundMinutes)
        }
    }

    @Test
    fun extraQuietIsOnByDefault() {
        // Settings saved before defaults v2 (enabled = false) are switched on once.
        val prefs = context.getSharedPreferences("sleep_audio_settings", android.content.Context.MODE_PRIVATE)
        val before = prefs.all
        try {
            prefs.edit().clear().putBoolean("enabled", false).commit()
            assertTrue("migrated to on", SettingsStore(context).enabled)
            prefs.edit().clear().commit()
            assertTrue("fresh install on", SettingsStore(context).enabled)
            assertTrue("clarity on by default", SettingsStore(context).clarity)
            assertTrue("timer only fades by default", !SettingsStore(context).timerPausesPlayback)
        } finally {
            prefs.edit().clear().apply {
                before.forEach { (key, value) ->
                    when (value) {
                        is Boolean -> putBoolean(key, value)
                        is Int -> putInt(key, value)
                        is Float -> putFloat(key, value)
                        is String -> putString(key, value)
                    }
                }
            }.commit()
        }
    }

    @Test
    fun sleepHoursApplySleepEqAndNightModeWithManualOverride() {
        val saved = AudioControlService.state.value
        val now = SleepSchedule.minuteOfDayNow()
        val window = savedSchedule.copy(
            enabled = true,
            startMinute = (now + 24 * 60 - 60) % (24 * 60),
            endMinute = (now + 60) % (24 * 60),
            applySleepEq = true,
            applyNightMode = true,
        )
        compose.runOnUiThread {
            AudioControlService.setMode(context, EngineMode.GLOBAL)
            AudioControlService.setEq(context, Equalizer.FLAT)
            AudioControlService.setNightMode(context, false)
            AudioControlService.setSchedule(context, window)
            AudioControlService.start(context)
        }
        waitFor("sleep hours active") { AudioControlService.state.value.scheduleActive }
        waitFor("sleep EQ applied") { AudioControlService.state.value.eqDb == Equalizer.Preset.SLEEP.bandsDb }
        waitFor("night mode automatic") { AudioControlService.state.value.nightMode }
        compose.onNodeWithText("On automatically during sleep hours").performScrollTo().assertExists()

        // A manual change during sleep hours wins, without touching the daytime settings.
        compose.onNodeWithContentDescription("Night mode").performScrollTo().performClick()
        waitFor("night mode overridden off") { !AudioControlService.state.value.nightMode }
        assertEquals("daytime EQ kept", Equalizer.FLAT, SettingsStore(context).eqDb)

        // Leaving sleep hours restores the daytime settings.
        compose.runOnUiThread { AudioControlService.setSchedule(context, window.copy(enabled = false)) }
        waitFor("daytime EQ back") { AudioControlService.state.value.eqDb == Equalizer.FLAT }
        assertTrue("daytime night mode back", !AudioControlService.state.value.nightMode)

        compose.runOnUiThread { AudioControlService.stop(context) }
        waitFor("service stopped after fade") { !AudioControlService.state.value.running }
        compose.runOnUiThread {
            AudioControlService.setEq(context, saved.eqDb)
            AudioControlService.setNightMode(context, saved.nightMode)
        }
    }

    @Test
    fun globalEffectAttachesAndGainIsApplied() {
        val engine = AudioEngine { }
        try {
            engine.start(EngineMode.GLOBAL, AudioSettings(-20f))
            assertEquals("Global effect status", EngineStatus.Global, engine.status)
            assertEquals(listOf(-20f), engine.appliedGainsDb())

            engine.setGain(-35.5f)
            assertEquals(listOf(-35.5f), engine.appliedGainsDb())

            engine.setGain(+12f) // must never amplify
            assertEquals(listOf(0f), engine.appliedGainsDb())
        } finally {
            engine.stop()
        }
    }

    @Test
    fun equalizerBandsAreAppliedAndCutOnly() {
        val engine = AudioEngine { }
        try {
            engine.start(EngineMode.GLOBAL, AudioSettings(-20f, Equalizer.Preset.SLEEP.bandsDb))
            assertEquals(listOf(Equalizer.Preset.SLEEP.bandsDb), engine.appliedEqDb())

            // Boosts are clamped to 0 dB and over-deep cuts to the minimum, like the volume rule.
            val requested = listOf(6f, -30f, -3.5f, 0f, -1f, -2f, -3f, -4f, -5f, -6f)
            engine.apply(AudioSettings(-20f, requested))
            assertEquals(
                listOf(listOf(0f, Equalizer.MIN_BAND_DB, -3.5f, 0f, -1f, -2f, -3f, -4f, -5f, -6f)),
                engine.appliedEqDb(),
            )
            assertEquals("EQ change leaves volume alone", listOf(-20f), engine.appliedGainsDb())
        } finally {
            engine.stop()
        }
    }

    @Test
    fun equalizerTabPresetReachesService() {
        val saved = AudioControlService.state.value
        compose.runOnUiThread {
            AudioControlService.setMode(context, EngineMode.GLOBAL)
            AudioControlService.setEq(context, Equalizer.FLAT)
            AudioControlService.start(context)
        }
        waitFor("service running") { AudioControlService.state.value.running }

        compose.onNodeWithText("Equalizer").performClick()
        compose.onNodeWithText("Sleep").performScrollTo().performClick()
        waitFor("sleep preset in service") {
            AudioControlService.state.value.eqDb == Equalizer.Preset.SLEEP.bandsDb
        }
        compose.onNodeWithText("Sleep").assertIsSelected()
        assertEquals(
            "preset persisted",
            Equalizer.Preset.SLEEP.bandsDb,
            io.github.wifilast.sleepaudio.data.SettingsStore(context).eqDb,
        )

        compose.onNodeWithText("Flat").performScrollTo().performClick()
        waitFor("flat preset in service") { AudioControlService.state.value.eqDb == Equalizer.FLAT }

        compose.runOnUiThread { AudioControlService.stop(context) }
        waitFor("service stopped after fade") { !AudioControlService.state.value.running }
        compose.runOnUiThread {
            AudioControlService.setEq(context, saved.eqDb)
            AudioControlService.setGain(context, saved.gainDb)
        }
    }

    @Test
    fun nightModeLimiterFollowsGain() {
        val engine = AudioEngine { }
        try {
            engine.start(EngineMode.GLOBAL, AudioSettings(-20f, nightMode = true))
            engine.appliedLimiters().single().let {
                assertTrue("limiter enabled", it.isEnabled)
                assertEquals(AudioEngine.nightThresholdDb(-20f), it.threshold)
                assertEquals(AudioEngine.NIGHT_RATIO, it.ratio)
                assertEquals("limiter never adds gain", 0f, it.postGain)
            }

            engine.apply(AudioSettings(-35f, nightMode = true))
            assertEquals(AudioEngine.nightThresholdDb(-35f), engine.appliedLimiters().single().threshold)

            engine.apply(AudioSettings(-35f, nightMode = false))
            assertTrue("limiter disabled", !engine.appliedLimiters().single().isEnabled)
        } finally {
            engine.stop()
        }
    }

    @Test
    fun nightModeSwitchAndSleepTimerReachService() {
        val saved = AudioControlService.state.value
        compose.runOnUiThread {
            AudioControlService.setMode(context, EngineMode.GLOBAL)
            AudioControlService.setNightMode(context, false)
            AudioControlService.start(context)
        }
        waitFor("service running") { AudioControlService.state.value.running }

        compose.onNodeWithContentDescription("Night mode").performScrollTo().performClick()
        waitFor("night mode on") { AudioControlService.state.value.nightMode }

        // The screen is on (the user is active), so the timer waits instead of counting down.
        compose.onNodeWithText("15 min").performScrollTo().performClick()
        waitFor("timer armed") { AudioControlService.state.value.timerMinutes == 15 }
        assertEquals("waits for inactivity", 0L, AudioControlService.state.value.timerEndsAtElapsed)
        compose.onNodeWithText("15 min timer starts when you stop using the phone (screen off).").assertExists()
        compose.onNodeWithText("Off").performScrollTo().performClick()
        waitFor("timer cancelled") { AudioControlService.state.value.timerMinutes == 0 }

        // Pausing after the fade is off by default and can be switched on.
        val pausedBefore = AudioControlService.state.value.timerPausesPlayback
        assertTrue("fade-only by default", !pausedBefore || SettingsStore(context).timerPausesPlayback)
        compose.onNodeWithText("Also pause playback after fading out").performScrollTo().performClick()
        waitFor("pause option toggled") { AudioControlService.state.value.timerPausesPlayback != pausedBefore }
        compose.runOnUiThread { AudioControlService.setTimerPausesPlayback(context, pausedBefore) }

        compose.runOnUiThread { AudioControlService.stop(context) }
        waitFor("service stopped after fade") { !AudioControlService.state.value.running }
        compose.runOnUiThread { AudioControlService.setNightMode(context, saved.nightMode) }
    }

    @Test
    fun perSessionEffectAttachesToPlayerSession() {
        val track = AudioTrack.Builder()
            .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).build())
            .setAudioFormat(
                AudioFormat.Builder()
                    .setSampleRate(44100)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                    .build(),
            )
            .setBufferSizeInBytes(44100)
            .build()
        val engine = AudioEngine { }
        try {
            engine.start(EngineMode.PER_SESSION, AudioSettings(-25f, Equalizer.Preset.SLEEP.bandsDb))
            engine.onSessionOpened(track.audioSessionId)
            assertEquals(EngineStatus.Sessions(1), engine.status)
            assertEquals(listOf(-25f), engine.appliedGainsDb())
            assertEquals(listOf(Equalizer.Preset.SLEEP.bandsDb), engine.appliedEqDb())

            engine.onSessionClosed(track.audioSessionId)
            assertEquals(EngineStatus.Sessions(0), engine.status)
        } finally {
            engine.stop()
            track.release()
        }
    }

    @Test
    fun switchStartsServiceAndButtonsChangeGain() {
        val savedGain = AudioControlService.state.value.gainDb
        compose.runOnUiThread {
            AudioControlService.setMode(context, EngineMode.GLOBAL)
            AudioControlService.setGain(context, -20f)
        }

        val switch = compose.onNode(isToggleable() and hasContentDescription("Extra quiet"))
        switch.assertIsOff()
        // Same call the switch makes; started directly because the switch would also open the
        // notification-permission dialog, which adb cannot answer on this device.
        compose.runOnUiThread { AudioControlService.start(context) }
        waitFor("service running") { AudioControlService.state.value.running }
        switch.assertIsOn()
        assertEquals(EngineStatus.Global, AudioControlService.state.value.status)

        // Foreground notification with the -/+/Stop actions is posted (only visible if permitted).
        val notificationManager = context.getSystemService(NotificationManager::class.java)
        if (notificationManager.areNotificationsEnabled()) {
            assertTrue("control notification shown", notificationManager.activeNotifications.any { it.id == 1 })
        } else {
            Log.i(TAG, "notification permission not granted; skipping notification check")
        }

        // The system audio mixer reports our effect on the output.
        val dump = shell("dumpsys media.audio_flinger")
        Log.i(TAG, dump.lines().filter { it.contains("dynamics", ignoreCase = true) }.joinToString("\n"))
        assertTrue("DynamicsProcessing listed by audio_flinger", dump.contains("Dynamics", ignoreCase = true))

        compose.onNodeWithText("+0.5 dB").performClick()
        compose.onNodeWithText("+0.5 dB").performClick()
        waitFor("gain -19.0") { AudioControlService.state.value.gainDb == -19f }
        compose.onNodeWithText("−0.5 dB").performClick()
        waitFor("gain -19.5") { AudioControlService.state.value.gainDb == -19.5f }

        switch.performClick()
        waitFor("service stopped after fade") { !AudioControlService.state.value.running }
        switch.assertIsOff()

        compose.runOnUiThread { AudioControlService.setGain(context, savedGain) }
    }

    private fun waitFor(what: String, condition: () -> Boolean) {
        compose.waitUntil(timeoutMillis = 5_000) { condition() }
        Log.i(TAG, "ok: $what")
    }

    private fun shell(command: String): String {
        val pfd = InstrumentationRegistry.getInstrumentation().uiAutomation.executeShellCommand(command)
        return ParcelFileDescriptor.AutoCloseInputStream(pfd).bufferedReader().use { it.readText() }
    }

    private companion object {
        const val TAG = "SleepAudioDeviceTest"
    }
}

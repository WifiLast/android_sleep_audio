package com.example.android_sleep_audio

import android.app.NotificationManager
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.ParcelFileDescriptor
import android.util.Log
import androidx.compose.ui.test.assertIsOff
import androidx.compose.ui.test.assertIsOn
import androidx.compose.ui.test.isToggleable
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.example.android_sleep_audio.audio.AudioEngine
import com.example.android_sleep_audio.audio.AudioSettings
import com.example.android_sleep_audio.audio.Equalizer
import androidx.compose.ui.test.assertIsSelected
import com.example.android_sleep_audio.audio.EngineMode
import com.example.android_sleep_audio.audio.EngineStatus
import com.example.android_sleep_audio.service.AudioControlService
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/** Runs on a real device: checks the effect attaches and the gain follows the controls. */
@RunWith(AndroidJUnit4::class)
class SleepAudioDeviceTest {

    @get:Rule
    val compose = createAndroidComposeRule<MainActivity>()

    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext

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
        compose.onNodeWithText("Sleep").performClick()
        waitFor("sleep preset in service") {
            AudioControlService.state.value.eqDb == Equalizer.Preset.SLEEP.bandsDb
        }
        compose.onNodeWithText("Sleep").assertIsSelected()
        assertEquals(
            "preset persisted",
            Equalizer.Preset.SLEEP.bandsDb,
            com.example.android_sleep_audio.data.SettingsStore(context).eqDb,
        )

        compose.onNodeWithText("Flat").performClick()
        waitFor("flat preset in service") { AudioControlService.state.value.eqDb == Equalizer.FLAT }

        compose.runOnUiThread { AudioControlService.stop(context) }
        waitFor("service stopped after fade") { !AudioControlService.state.value.running }
        compose.runOnUiThread {
            AudioControlService.setEq(context, saved.eqDb)
            AudioControlService.setGain(context, saved.gainDb)
        }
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

        val switch = compose.onNode(isToggleable())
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

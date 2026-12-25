package io.github.wifilast.sleepaudio

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import io.github.wifilast.sleepaudio.ui.EqualizerScreen
import io.github.wifilast.sleepaudio.ui.SoundsScreen
import io.github.wifilast.sleepaudio.ui.StudiesScreen
import androidx.core.content.ContextCompat
import io.github.wifilast.sleepaudio.data.SettingsStore
import io.github.wifilast.sleepaudio.service.AudioControlService
import io.github.wifilast.sleepaudio.ui.HomeScreen
import io.github.wifilast.sleepaudio.ui.theme.Android_Sleep_AudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AudioControlService.initState(this)
        // Extra quiet is on by default: resume it whenever the app opens and it should be on.
        if (SettingsStore(this).enabled) ensureRunning()
        enableEdgeToEdge()
        setContent {
            Android_Sleep_AudioTheme {
                val state by AudioControlService.state.collectAsState()
                // The notification permission is optional: the service runs either way,
                // the -/+/Stop notification is just hidden from the shade if it is denied.
                val notificationPermission = rememberLauncherForActivityResult(
                    ActivityResultContracts.RequestPermission(),
                ) { }

                var tab by rememberSaveable { mutableIntStateOf(0) }

                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
                    Column(Modifier.padding(innerPadding)) {
                        PrimaryTabRow(selectedTabIndex = tab) {
                            Tab(
                                selected = tab == 0,
                                onClick = { tab = 0 },
                                text = { Text(stringResource(R.string.tab_volume)) },
                            )
                            Tab(
                                selected = tab == 1,
                                onClick = { tab = 1 },
                                text = { Text(stringResource(R.string.tab_equalizer)) },
                            )
                            Tab(
                                selected = tab == 2,
                                onClick = { tab = 2 },
                                text = { Text(stringResource(R.string.tab_sounds)) },
                            )
                            Tab(
                                selected = tab == 3,
                                onClick = { tab = 3 },
                                text = { Text(stringResource(R.string.tab_studies)) },
                            )
                        }
                        when (tab) {
                            0 -> HomeScreen(
                                state = state,
                                onEnabledChange = { enable ->
                                    if (enable) {
                                        if (needsNotificationPermission()) {
                                            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
                                        }
                                        AudioControlService.start(this@MainActivity)
                                    } else {
                                        AudioControlService.stop(this@MainActivity)
                                    }
                                },
                                onGainChange = {
                                    AudioControlService.setGain(this@MainActivity, it)
                                    // Adjusting the volume means the user wants to hear it: turn it on.
                                    ensureRunning()
                                },
                                onModeChange = { AudioControlService.setMode(this@MainActivity, it) },
                                onNightModeChange = { AudioControlService.setNightMode(this@MainActivity, it) },
                                onTimerChange = { AudioControlService.setTimer(this@MainActivity, it) },
                                onRestoreAfterTimer = { AudioControlService.restoreAfterTimer(this@MainActivity) },
                                onTimerPausesPlaybackChange = {
                                    AudioControlService.setTimerPausesPlayback(this@MainActivity, it)
                                },
                                onScheduleChange = { AudioControlService.setSchedule(this@MainActivity, it) },
                            )

                            1 -> EqualizerScreen(
                                state = state,
                                onClarityChange = { AudioControlService.setClarity(this@MainActivity, it) },
                                onHearingAgeChange = { AudioControlService.setHearingAge(this@MainActivity, it) },
                                onEqChange = {
                                    AudioControlService.setEq(this@MainActivity, it)
                                    ensureRunning()
                                },
                            )

                            2 -> SoundsScreen(
                                state = state,
                                onPlay = { AudioControlService.playSound(this@MainActivity, it) },
                                onStop = { AudioControlService.stopSound(this@MainActivity) },
                                onLevelChange = { AudioControlService.setSoundLevel(this@MainActivity, it) },
                                onMinutesChange = { AudioControlService.setSoundMinutes(this@MainActivity, it) },
                            )

                            else -> StudiesScreen()
                        }
                    }
                }
            }
        }
    }

    /** Starts the background service if it is off; the settings were already saved. */
    private fun ensureRunning() {
        if (!AudioControlService.state.value.running) AudioControlService.start(this)
    }

    private fun needsNotificationPermission() =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
}

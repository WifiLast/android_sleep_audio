package com.example.android_sleep_audio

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
import com.example.android_sleep_audio.ui.EqualizerScreen
import androidx.core.content.ContextCompat
import com.example.android_sleep_audio.service.AudioControlService
import com.example.android_sleep_audio.ui.HomeScreen
import com.example.android_sleep_audio.ui.theme.Android_Sleep_AudioTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        AudioControlService.initState(this)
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
                                onGainChange = { AudioControlService.setGain(this@MainActivity, it) },
                                onModeChange = { AudioControlService.setMode(this@MainActivity, it) },
                            )

                            else -> EqualizerScreen(
                                state = state,
                                onEqChange = { AudioControlService.setEq(this@MainActivity, it) },
                            )
                        }
                    }
                }
            }
        }
    }

    private fun needsNotificationPermission() =
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
}

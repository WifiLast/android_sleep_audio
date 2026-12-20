package com.example.android_sleep_audio.ui

import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.SystemClock
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.example.android_sleep_audio.R
import com.example.android_sleep_audio.audio.SoundPlayer
import com.example.android_sleep_audio.audio.SoundType
import com.example.android_sleep_audio.research.Evidence
import com.example.android_sleep_audio.service.AudioControlService
import com.example.android_sleep_audio.service.ControlState
import kotlinx.coroutines.delay

private data class SoundInfo(
    val type: SoundType,
    val title: String,
    val description: String,
    val study: String,
    val evidence: Evidence,
    val needsHeadphones: Boolean = false,
)

private val SOUNDS = listOf(
    SoundInfo(
        SoundType.PINK_NOISE,
        title = "Pink noise",
        description = "Soft, deep rushing sound like steady rain. Less hiss than white noise.",
        study = "Reviews 2021/2022: positive results in about 82% of pink-noise studies, but methods varied.",
        evidence = Evidence.MIXED,
    ),
    SoundInfo(
        SoundType.WHITE_NOISE,
        title = "White noise",
        description = "Even, bright hiss that masks background sounds.",
        study = "Reviews 2021/2022: positive results in about 33% of white-noise studies.",
        evidence = Evidence.MIXED,
    ),
    SoundInfo(
        SoundType.BINAURAL_DELTA,
        title = "Delta binaural beat (3 Hz)",
        description = "250 Hz in the left ear, 253 Hz in the right: the brain hears a slow 3 Hz beat.",
        study = "Small studies (20–24 people) reported faster deep sleep; a 2023 review could not confirm an effect on brain waves.",
        evidence = Evidence.MIXED,
        needsHeadphones = true,
    ),
)

@Composable
fun SoundsScreen(
    state: ControlState,
    onPlay: (SoundType) -> Unit,
    onStop: () -> Unit,
    onLevelChange: (Float) -> Unit,
    onMinutesChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        SoundSettingsCard(state, onStop, onLevelChange, onMinutesChange)
        SOUNDS.forEach { info ->
            SoundCard(info, playing = state.sound == info.type, onPlay = { onPlay(info.type) }, onStop = onStop)
        }
        Text(stringResource(R.string.sounds_not_included), style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun SoundSettingsCard(
    state: ControlState,
    onStop: () -> Unit,
    onLevelChange: (Float) -> Unit,
    onMinutesChange: (Int) -> Unit,
) {
    var level by remember { mutableFloatStateOf(state.soundLevelDb) }
    LaunchedEffect(state.soundLevelDb) { level = state.soundLevelDb }
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(state.soundEndsAtElapsed) {
        while (state.soundEndsAtElapsed > 0) {
            now = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(stringResource(R.string.sounds_title), style = MaterialTheme.typography.titleMedium)
            Text(stringResource(R.string.sounds_summary), style = MaterialTheme.typography.bodySmall)
            if (state.sound != null) {
                val left = ((state.soundEndsAtElapsed - now) / 1000).coerceAtLeast(0)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.sounds_playing, "%d:%02d".format(left / 60, left % 60)),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = onStop) { Text(stringResource(R.string.sounds_stop)) }
                }
            }
            Text(
                stringResource(R.string.sounds_level, AudioControlService.formatDb(level)),
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 8.dp),
            )
            Slider(
                value = level,
                onValueChange = { level = it },
                onValueChangeFinished = { onLevelChange(level) },
                valueRange = SoundPlayer.MIN_LEVEL_DB..SoundPlayer.MAX_LEVEL_DB,
                steps = ((SoundPlayer.MAX_LEVEL_DB - SoundPlayer.MIN_LEVEL_DB) / 0.5f).toInt() - 1,
                modifier = Modifier.semantics { contentDescription = "Sound level" },
            )
            Text(stringResource(R.string.sounds_duration), style = MaterialTheme.typography.bodyLarge)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                AudioControlService.SOUND_MINUTES_OPTIONS.forEach { minutes ->
                    FilterChip(
                        selected = state.soundMinutes == minutes,
                        onClick = { onMinutesChange(minutes) },
                        label = { Text(stringResource(R.string.sleep_timer_minutes, minutes)) },
                    )
                }
            }
        }
    }
}

@Composable
private fun SoundCard(info: SoundInfo, playing: Boolean, onPlay: () -> Unit, onStop: () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(info.title, style = MaterialTheme.typography.titleMedium)
                    AssistChip(onClick = {}, label = { Text(info.evidence.label) })
                }
                if (playing) {
                    OutlinedButton(onClick = onStop) { Text(stringResource(R.string.sounds_stop)) }
                } else {
                    Button(
                        onClick = onPlay,
                        modifier = Modifier.semantics { contentDescription = "Play ${info.title}" },
                    ) { Text(stringResource(R.string.sounds_play)) }
                }
            }
            Text(info.description, style = MaterialTheme.typography.bodyMedium)
            Text(info.study, style = MaterialTheme.typography.bodySmall)
            if (info.needsHeadphones) HeadphonesHint()
        }
    }
}

@Composable
private fun HeadphonesHint() {
    val audioManager = LocalContext.current.getSystemService(AudioManager::class.java)
    var connected by remember { mutableStateOf(hasHeadphones(audioManager)) }
    LaunchedEffect(Unit) {
        while (true) {
            connected = hasHeadphones(audioManager)
            delay(2_000)
        }
    }
    Text(
        stringResource(if (connected) R.string.sounds_headphones_ok else R.string.sounds_headphones_needed),
        style = MaterialTheme.typography.labelLarge,
        color = if (connected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.error,
    )
}

private val HEADPHONE_TYPES = setOf(
    AudioDeviceInfo.TYPE_WIRED_HEADPHONES,
    AudioDeviceInfo.TYPE_WIRED_HEADSET,
    AudioDeviceInfo.TYPE_BLUETOOTH_A2DP,
    AudioDeviceInfo.TYPE_USB_HEADSET,
    AudioDeviceInfo.TYPE_BLE_HEADSET,
)

private fun hasHeadphones(audioManager: AudioManager) =
    audioManager.getDevices(AudioManager.GET_DEVICES_OUTPUTS).any { it.type in HEADPHONE_TYPES }

package com.example.android_sleep_audio.ui

import android.media.AudioManager
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import com.example.android_sleep_audio.R
import com.example.android_sleep_audio.audio.AudioEngine
import com.example.android_sleep_audio.audio.EngineMode
import com.example.android_sleep_audio.audio.EngineStatus
import com.example.android_sleep_audio.service.AudioControlService
import com.example.android_sleep_audio.service.ControlState
import kotlinx.coroutines.delay
import kotlin.math.pow
import kotlin.math.roundToInt

private const val FINE_STEP_DB = 0.5f

@Composable
fun HomeScreen(
    state: ControlState,
    onEnabledChange: (Boolean) -> Unit,
    onGainChange: (Float) -> Unit,
    onModeChange: (EngineMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        EnableCard(state, onEnabledChange)
        FineVolumeCard(state.gainDb, onGainChange)
        SystemVolumeCard()
        ModeCard(state.mode, onModeChange)
    }
}

@Composable
private fun EnableCard(state: ControlState, onEnabledChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.extra_quiet), style = MaterialTheme.typography.titleLarge)
                Text(stringResource(R.string.extra_quiet_summary), style = MaterialTheme.typography.bodyMedium)
                Text(
                    text = statusText(state),
                    style = MaterialTheme.typography.labelLarge,
                    color = if (state.status is EngineStatus.Error) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                    modifier = Modifier.padding(top = 8.dp),
                )
            }
            Switch(checked = state.running, onCheckedChange = onEnabledChange)
        }
    }
}

@Composable
private fun statusText(state: ControlState): String = when (val status = if (state.running) state.status else EngineStatus.Idle) {
    EngineStatus.Idle -> stringResource(R.string.status_idle)
    EngineStatus.Global -> stringResource(R.string.status_global)
    is EngineStatus.Sessions -> stringResource(R.string.status_sessions, status.count)
    is EngineStatus.Error -> status.message
}

@Composable
private fun FineVolumeCard(gainDb: Float, onGainChange: (Float) -> Unit) {
    // Local slider value so dragging is smooth; the service ramps to each new value.
    var sliderValue by remember { mutableFloatStateOf(gainDb) }
    LaunchedEffect(gainDb) { sliderValue = gainDb }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.fine_volume), style = MaterialTheme.typography.titleMedium)
            Text(
                text = AudioControlService.formatDb(sliderValue),
                style = MaterialTheme.typography.displayMedium,
            )
            Text(
                text = stringResource(R.string.relative_level, relativePercent(sliderValue)),
                style = MaterialTheme.typography.bodyMedium,
            )
            Slider(
                value = sliderValue,
                onValueChange = {
                    sliderValue = it
                    onGainChange(it)
                },
                valueRange = AudioEngine.MIN_GAIN_DB..AudioEngine.MAX_GAIN_DB,
                // 0.5 dB resolution across the whole range.
                steps = ((AudioEngine.MAX_GAIN_DB - AudioEngine.MIN_GAIN_DB) / FINE_STEP_DB).toInt() - 1,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { onGainChange(AudioEngine.clamp(sliderValue - FINE_STEP_DB)) }) {
                    Text(stringResource(R.string.step_quieter))
                }
                OutlinedButton(onClick = { onGainChange(AudioEngine.clamp(sliderValue + FINE_STEP_DB)) }) {
                    Text(stringResource(R.string.step_louder))
                }
            }
        }
    }
}

/** Amplitude ratio as a percentage, e.g. −20 dB → 10 %. */
private fun relativePercent(db: Float): String {
    val percent = 10.0.pow(db / 20.0) * 100
    return if (percent >= 10) percent.roundToInt().toString() else "%.1f".format(percent)
}

@Composable
private fun SystemVolumeCard() {
    val context = LocalContext.current
    val audioManager = remember { context.getSystemService(AudioManager::class.java) }
    val max = remember { audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC) }
    var current by remember { mutableIntStateOf(audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)) }

    // The hardware keys can change the volume at any time; poll while the screen is visible.
    LaunchedEffect(Unit) {
        while (true) {
            current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
            delay(500)
        }
    }

    fun adjust(direction: Int) {
        audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, direction, 0)
        current = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.system_volume), style = MaterialTheme.typography.titleMedium)
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.system_volume_value, current, max),
                    modifier = Modifier.weight(1f),
                )
                OutlinedButton(onClick = { adjust(AudioManager.ADJUST_LOWER) }) {
                    Text(stringResource(R.string.system_down))
                }
                Spacer(Modifier.width(8.dp))
                OutlinedButton(onClick = { adjust(AudioManager.ADJUST_RAISE) }) {
                    Text(stringResource(R.string.system_up))
                }
            }
            Text(stringResource(R.string.system_volume_hint), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ModeCard(mode: EngineMode, onModeChange: (EngineMode) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.mode_title), style = MaterialTheme.typography.titleMedium)
            ModeOption(
                selected = mode == EngineMode.GLOBAL,
                title = stringResource(R.string.mode_global),
                summary = stringResource(R.string.mode_global_summary),
                onClick = { onModeChange(EngineMode.GLOBAL) },
            )
            ModeOption(
                selected = mode == EngineMode.PER_SESSION,
                title = stringResource(R.string.mode_session),
                summary = stringResource(R.string.mode_session_summary),
                onClick = { onModeChange(EngineMode.PER_SESSION) },
            )
        }
    }
}

@Composable
private fun ModeOption(selected: Boolean, title: String, summary: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .selectable(selected = selected, onClick = onClick, role = Role.RadioButton)
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        RadioButton(selected = selected, onClick = null)
        Column(Modifier.padding(start = 8.dp)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(summary, style = MaterialTheme.typography.bodySmall)
        }
    }
}

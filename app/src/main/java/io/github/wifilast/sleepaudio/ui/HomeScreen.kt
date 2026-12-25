package io.github.wifilast.sleepaudio.ui

import android.app.TimePickerDialog
import android.media.AudioManager
import android.os.SystemClock
import android.text.format.DateFormat
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Checkbox
import androidx.compose.ui.graphics.Color
import io.github.wifilast.sleepaudio.audio.ScheduleConfig
import io.github.wifilast.sleepaudio.audio.SleepSchedule
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.material3.FilterChip
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import io.github.wifilast.sleepaudio.audio.SleepTimer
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
import io.github.wifilast.sleepaudio.R
import io.github.wifilast.sleepaudio.audio.AudioEngine
import io.github.wifilast.sleepaudio.audio.EngineMode
import io.github.wifilast.sleepaudio.audio.EngineStatus
import io.github.wifilast.sleepaudio.service.AudioControlService
import io.github.wifilast.sleepaudio.service.ControlState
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
    onNightModeChange: (Boolean) -> Unit,
    onTimerChange: (Int) -> Unit,
    onRestoreAfterTimer: () -> Unit,
    onTimerPausesPlaybackChange: (Boolean) -> Unit,
    onScheduleChange: (ScheduleConfig) -> Unit,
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
        SleepHoursCard(state.schedule, state.scheduleActive, onScheduleChange)
        NightModeCard(state.nightMode, state.scheduleActive && state.schedule.applyNightMode, onNightModeChange)
        SleepTimerCard(
            timerMinutes = state.timerMinutes,
            endsAtElapsed = state.timerEndsAtElapsed,
            fadedOut = state.timerFadedOut,
            pausesPlayback = state.timerPausesPlayback,
            onTimerChange = onTimerChange,
            onRestore = onRestoreAfterTimer,
            onPausesPlaybackChange = onTimerPausesPlaybackChange,
        )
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
            Switch(
                checked = state.running,
                onCheckedChange = onEnabledChange,
                modifier = Modifier.semantics { contentDescription = "Extra quiet" },
            )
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

@Composable
private fun SleepHoursCard(
    config: ScheduleConfig,
    active: Boolean,
    onChange: (ScheduleConfig) -> Unit,
) {
    val context = LocalContext.current
    fun pickTime(initial: Int, onPicked: (Int) -> Unit) {
        TimePickerDialog(
            context,
            { _, hour, minute -> onPicked(hour * 60 + minute) },
            initial / 60,
            initial % 60,
            DateFormat.is24HourFormat(context),
        ).show()
    }

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.sleep_hours), style = MaterialTheme.typography.titleMedium)
                    Text(
                        text = stringResource(
                            if (active) R.string.sleep_hours_active else R.string.sleep_hours_summary,
                            SleepSchedule.formatMinute(config.endMinute),
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (active) MaterialTheme.colorScheme.primary else Color.Unspecified,
                    )
                }
                Switch(
                    checked = config.enabled,
                    onCheckedChange = { onChange(config.copy(enabled = it)) },
                    modifier = Modifier.semantics { contentDescription = "Sleep hours" },
                )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                OutlinedButton(onClick = { pickTime(config.startMinute) { onChange(config.copy(startMinute = it)) } }) {
                    Text(stringResource(R.string.sleep_hours_from, SleepSchedule.formatMinute(config.startMinute)))
                }
                OutlinedButton(onClick = { pickTime(config.endMinute) { onChange(config.copy(endMinute = it)) } }) {
                    Text(stringResource(R.string.sleep_hours_to, SleepSchedule.formatMinute(config.endMinute)))
                }
            }
            CheckRow(
                checked = config.applySleepEq,
                label = stringResource(R.string.sleep_hours_eq),
                onChange = { onChange(config.copy(applySleepEq = it)) },
            )
            CheckRow(
                checked = config.applyNightMode,
                label = stringResource(R.string.sleep_hours_night),
                onChange = { onChange(config.copy(applyNightMode = it)) },
            )
        }
    }
}

@Composable
private fun CheckRow(checked: Boolean, label: String, onChange: (Boolean) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .toggleable(value = checked, onValueChange = onChange, role = Role.Checkbox),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Checkbox(checked = checked, onCheckedChange = null)
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(start = 8.dp))
    }
}

@Composable
private fun NightModeCard(enabled: Boolean, automatic: Boolean, onChange: (Boolean) -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(stringResource(R.string.night_mode), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.night_mode_summary), style = MaterialTheme.typography.bodySmall)
                if (automatic) {
                    Text(
                        stringResource(R.string.night_mode_automatic),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
            Switch(
                checked = enabled,
                onCheckedChange = onChange,
                modifier = Modifier.semantics { contentDescription = "Night mode" },
            )
        }
    }
}

@Composable
private fun SleepTimerCard(
    timerMinutes: Int,
    endsAtElapsed: Long,
    fadedOut: Boolean,
    pausesPlayback: Boolean,
    onTimerChange: (Int) -> Unit,
    onRestore: () -> Unit,
    onPausesPlaybackChange: (Boolean) -> Unit,
) {
    var now by remember { mutableLongStateOf(SystemClock.elapsedRealtime()) }
    LaunchedEffect(endsAtElapsed) {
        while (endsAtElapsed > 0) {
            now = SystemClock.elapsedRealtime()
            delay(1_000)
        }
    }
    val remainingMs = (endsAtElapsed - now).coerceAtLeast(0)

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.sleep_timer), style = MaterialTheme.typography.titleMedium)
            Text(
                text = when {
                    endsAtElapsed > 0 -> stringResource(R.string.sleep_timer_running, formatDuration(remainingMs))
                    timerMinutes > 0 -> stringResource(R.string.sleep_timer_waiting, timerMinutes)
                    else -> stringResource(R.string.sleep_timer_summary)
                },
                style = MaterialTheme.typography.bodySmall,
                color = if (timerMinutes > 0) MaterialTheme.colorScheme.primary else Color.Unspecified,
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = timerMinutes == 0,
                    onClick = { onTimerChange(0) },
                    label = { Text(stringResource(R.string.sleep_timer_off)) },
                )
                SleepTimer.OPTIONS_MINUTES.forEach { minutes ->
                    FilterChip(
                        selected = timerMinutes == minutes,
                        onClick = { onTimerChange(minutes) },
                        label = { Text(stringResource(R.string.sleep_timer_minutes, minutes)) },
                    )
                }
            }
            CheckRow(
                checked = pausesPlayback,
                label = stringResource(R.string.sleep_timer_pause_option),
                onChange = onPausesPlaybackChange,
            )
            if (fadedOut) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 8.dp)) {
                    Text(
                        stringResource(R.string.sleep_timer_faded_out),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    OutlinedButton(onClick = onRestore) { Text(stringResource(R.string.sleep_timer_restore)) }
                }
            }
        }
    }
}

private fun formatDuration(ms: Long): String {
    val totalSeconds = ms / 1000
    return "%d:%02d".format(totalSeconds / 60, totalSeconds % 60)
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

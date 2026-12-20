package com.example.android_sleep_audio.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.android_sleep_audio.R
import com.example.android_sleep_audio.audio.Equalizer
import com.example.android_sleep_audio.audio.SleepSchedule
import com.example.android_sleep_audio.service.AudioControlService
import com.example.android_sleep_audio.service.ControlState

@Composable
fun EqualizerScreen(
    state: ControlState,
    onEqChange: (List<Float>) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        if (state.scheduleActive && state.schedule.applySleepEq) {
            Card(Modifier.fillMaxWidth()) {
                Text(
                    stringResource(
                        R.string.eq_schedule_active,
                        SleepSchedule.formatMinute(state.schedule.endMinute),
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(16.dp),
                )
            }
        }
        PresetCard(state.eqDb, onEqChange)
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.eq_bands_title), style = MaterialTheme.typography.titleMedium)
                Text(stringResource(R.string.eq_bands_summary), style = MaterialTheme.typography.bodySmall)
                if (!state.running) {
                    Text(
                        stringResource(R.string.eq_inactive_hint),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(top = 8.dp),
                    )
                }
                Equalizer.BAND_CENTERS_HZ.forEachIndexed { band, hz ->
                    BandSlider(
                        label = Equalizer.label(hz),
                        valueDb = state.eqDb[band],
                        onValueChange = { db ->
                            onEqChange(state.eqDb.toMutableList().also { it[band] = db })
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun PresetCard(bands: List<Float>, onEqChange: (List<Float>) -> Unit) {
    val selected = Equalizer.presetFor(bands)
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(stringResource(R.string.eq_presets_title), style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Equalizer.Preset.entries.forEach { preset ->
                    FilterChip(
                        selected = preset == selected,
                        onClick = { onEqChange(preset.bandsDb) },
                        label = { Text(presetName(preset)) },
                    )
                }
            }
            Text(
                text = selected?.let { presetDescription(it) } ?: stringResource(R.string.eq_preset_custom),
                style = MaterialTheme.typography.bodySmall,
            )
        }
    }
}

@Composable
private fun BandSlider(label: String, valueDb: Float, onValueChange: (Float) -> Unit) {
    // Local value keeps dragging smooth; the service glides the effect to each new value.
    var value by remember { mutableFloatStateOf(valueDb) }
    LaunchedEffect(valueDb) { value = valueDb }

    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, modifier = Modifier.width(64.dp), style = MaterialTheme.typography.bodyMedium)
        Slider(
            value = value,
            onValueChange = {
                value = it
                onValueChange(it)
            },
            valueRange = Equalizer.MIN_BAND_DB..Equalizer.MAX_BAND_DB,
            steps = ((Equalizer.MAX_BAND_DB - Equalizer.MIN_BAND_DB) / Equalizer.STEP_DB).toInt() - 1,
            modifier = Modifier
                .weight(1f)
                .semantics { contentDescription = "$label band" },
        )
        Text(
            AudioControlService.formatDb(value),
            modifier = Modifier.width(76.dp),
            textAlign = TextAlign.End,
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}

@Composable
private fun presetName(preset: Equalizer.Preset) = stringResource(
    when (preset) {
        Equalizer.Preset.FLAT -> R.string.eq_preset_flat
        Equalizer.Preset.SLEEP -> R.string.eq_preset_sleep
        Equalizer.Preset.SOFT_BASS -> R.string.eq_preset_soft_bass
        Equalizer.Preset.VOICE -> R.string.eq_preset_voice
        Equalizer.Preset.DARK -> R.string.eq_preset_dark
    },
)

@Composable
private fun presetDescription(preset: Equalizer.Preset) = stringResource(
    when (preset) {
        Equalizer.Preset.FLAT -> R.string.eq_preset_flat_summary
        Equalizer.Preset.SLEEP -> R.string.eq_preset_sleep_summary
        Equalizer.Preset.SOFT_BASS -> R.string.eq_preset_soft_bass_summary
        Equalizer.Preset.VOICE -> R.string.eq_preset_voice_summary
        Equalizer.Preset.DARK -> R.string.eq_preset_dark_summary
    },
)

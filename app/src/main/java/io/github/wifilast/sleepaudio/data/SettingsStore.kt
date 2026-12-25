package io.github.wifilast.sleepaudio.data

import android.content.Context
import androidx.core.content.edit
import io.github.wifilast.sleepaudio.audio.AudioEngine
import io.github.wifilast.sleepaudio.audio.EngineMode
import io.github.wifilast.sleepaudio.audio.Equalizer
import io.github.wifilast.sleepaudio.audio.ScheduleConfig

/** Persists the user's choices so the background service can restore them after a restart. */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("sleep_audio_settings", Context.MODE_PRIVATE)

    init {
        // Defaults v2: Extra quiet is on by default, also for installs that stored "off" before.
        if (prefs.getInt(KEY_DEFAULTS_VERSION, 1) < DEFAULTS_VERSION) {
            prefs.edit {
                putBoolean(KEY_ENABLED, true)
                putInt(KEY_DEFAULTS_VERSION, DEFAULTS_VERSION)
            }
        }
    }

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, true)
        set(value) = prefs.edit { putBoolean(KEY_ENABLED, value) }

    /** Clarity curve for low-volume listening, on by default. */
    var clarity: Boolean
        get() = prefs.getBoolean(KEY_CLARITY, true)
        set(value) = prefs.edit { putBoolean(KEY_CLARITY, value) }

    /** Level of generated sounds relative to their steady −20 dBFS output (≤ 0 dB). */
    var soundLevelDb: Float
        get() = prefs.getFloat(KEY_SOUND_LEVEL, -12f).coerceIn(-40f, 0f)
        set(value) = prefs.edit { putFloat(KEY_SOUND_LEVEL, value.coerceIn(-40f, 0f)) }

    /** How long a generated sound plays before it fades out by itself. */
    var soundMinutes: Int
        get() = prefs.getInt(KEY_SOUND_MINUTES, 30)
        set(value) = prefs.edit { putInt(KEY_SOUND_MINUTES, value) }

    /** Pause playback when the sleep timer ends; off by default (the audio just fades out softly). */
    var timerPausesPlayback: Boolean
        get() = prefs.getBoolean(KEY_TIMER_PAUSES, false)
        set(value) = prefs.edit { putBoolean(KEY_TIMER_PAUSES, value) }

    /** Listener age for hearing compensation; 0 = off. */
    var hearingAge: Int
        get() = prefs.getInt(KEY_HEARING_AGE, 0)
        set(value) = prefs.edit { putInt(KEY_HEARING_AGE, value) }

    var gainDb: Float
        get() = AudioEngine.clamp(prefs.getFloat(KEY_GAIN, DEFAULT_GAIN_DB))
        set(value) = prefs.edit { putFloat(KEY_GAIN, AudioEngine.clamp(value)) }

    /** Cut per equalizer band in dB (all ≤ 0). */
    var eqDb: List<Float>
        get() = Equalizer.decode(prefs.getString(KEY_EQ, null))
        set(value) = prefs.edit { putString(KEY_EQ, Equalizer.encode(Equalizer.normalize(value))) }

    var nightMode: Boolean
        get() = prefs.getBoolean(KEY_NIGHT, false)
        set(value) = prefs.edit { putBoolean(KEY_NIGHT, value) }

    var schedule: ScheduleConfig
        get() {
            val defaults = ScheduleConfig()
            return ScheduleConfig(
                enabled = prefs.getBoolean(KEY_SCHED_ENABLED, defaults.enabled),
                startMinute = prefs.getInt(KEY_SCHED_START, defaults.startMinute).coerceIn(0, MINUTES_PER_DAY - 1),
                endMinute = prefs.getInt(KEY_SCHED_END, defaults.endMinute).coerceIn(0, MINUTES_PER_DAY - 1),
                applySleepEq = prefs.getBoolean(KEY_SCHED_EQ, defaults.applySleepEq),
                applyNightMode = prefs.getBoolean(KEY_SCHED_NIGHT, defaults.applyNightMode),
            )
        }
        set(value) = prefs.edit {
            putBoolean(KEY_SCHED_ENABLED, value.enabled)
            putInt(KEY_SCHED_START, value.startMinute)
            putInt(KEY_SCHED_END, value.endMinute)
            putBoolean(KEY_SCHED_EQ, value.applySleepEq)
            putBoolean(KEY_SCHED_NIGHT, value.applyNightMode)
        }

    var mode: EngineMode
        get() = prefs.getString(KEY_MODE, null)
            ?.let { runCatching { EngineMode.valueOf(it) }.getOrNull() }
            ?: EngineMode.GLOBAL
        set(value) = prefs.edit { putString(KEY_MODE, value.name) }

    private companion object {
        const val KEY_ENABLED = "enabled"
        const val KEY_GAIN = "gain_db"
        const val KEY_MODE = "mode"
        const val KEY_EQ = "eq_db"
        const val KEY_NIGHT = "night_mode"
        const val KEY_SCHED_ENABLED = "schedule_enabled"
        const val KEY_SCHED_START = "schedule_start"
        const val KEY_SCHED_END = "schedule_end"
        const val KEY_SCHED_EQ = "schedule_sleep_eq"
        const val KEY_SCHED_NIGHT = "schedule_night_mode"
        const val MINUTES_PER_DAY = 24 * 60
        const val KEY_CLARITY = "clarity"
        const val KEY_HEARING_AGE = "hearing_age"
        const val KEY_SOUND_LEVEL = "sound_level_db"
        const val KEY_SOUND_MINUTES = "sound_minutes"
        const val KEY_TIMER_PAUSES = "timer_pauses_playback"
        const val KEY_DEFAULTS_VERSION = "defaults_version"
        const val DEFAULTS_VERSION = 2
        const val DEFAULT_GAIN_DB = -20f
    }
}

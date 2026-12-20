package com.example.android_sleep_audio.audio

import java.time.LocalTime

/** Daily "sleep hours" window during which the Sleep EQ and night mode switch on automatically. */
data class ScheduleConfig(
    val enabled: Boolean = true,
    /** Minutes after midnight; default 21:00. */
    val startMinute: Int = 21 * 60,
    /** Minutes after midnight; default 07:00. May be earlier than [startMinute] (overnight). */
    val endMinute: Int = 7 * 60,
    val applySleepEq: Boolean = true,
    val applyNightMode: Boolean = true,
)

/** Manual changes made during the current sleep hours; they win until the window ends. */
data class ScheduleOverrides(
    val eqDb: List<Float>? = null,
    val nightMode: Boolean? = null,
)

data class EffectiveSound(val eqDb: List<Float>, val nightMode: Boolean)

object SleepSchedule {

    fun isActive(config: ScheduleConfig, minuteOfDay: Int): Boolean {
        if (!config.enabled || config.startMinute == config.endMinute) return false
        return if (config.startMinute < config.endMinute) {
            minuteOfDay >= config.startMinute && minuteOfDay < config.endMinute
        } else {
            // Window crosses midnight, e.g. 21:00–07:00.
            minuteOfDay >= config.startMinute || minuteOfDay < config.endMinute
        }
    }

    fun minuteOfDayNow(): Int = LocalTime.now().let { it.hour * 60 + it.minute }

    /** Combines the user's daytime settings, the schedule and any manual night-time overrides. */
    fun resolve(
        baseEqDb: List<Float>,
        baseNightMode: Boolean,
        config: ScheduleConfig,
        active: Boolean,
        overrides: ScheduleOverrides,
    ): EffectiveSound {
        if (!active) return EffectiveSound(baseEqDb, baseNightMode)
        val eq = if (config.applySleepEq) overrides.eqDb ?: Equalizer.Preset.SLEEP.bandsDb else baseEqDb
        val night = if (config.applyNightMode) overrides.nightMode ?: true else baseNightMode
        return EffectiveSound(eq, night)
    }

    fun formatMinute(minuteOfDay: Int): String = "%02d:%02d".format(minuteOfDay / 60, minuteOfDay % 60)
}

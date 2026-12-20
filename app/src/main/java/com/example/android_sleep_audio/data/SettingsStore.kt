package com.example.android_sleep_audio.data

import android.content.Context
import androidx.core.content.edit
import com.example.android_sleep_audio.audio.AudioEngine
import com.example.android_sleep_audio.audio.EngineMode
import com.example.android_sleep_audio.audio.Equalizer

/** Persists the user's choices so the background service can restore them after a restart. */
class SettingsStore(context: Context) {

    private val prefs = context.applicationContext
        .getSharedPreferences("sleep_audio_settings", Context.MODE_PRIVATE)

    var enabled: Boolean
        get() = prefs.getBoolean(KEY_ENABLED, false)
        set(value) = prefs.edit { putBoolean(KEY_ENABLED, value) }

    var gainDb: Float
        get() = AudioEngine.clamp(prefs.getFloat(KEY_GAIN, DEFAULT_GAIN_DB))
        set(value) = prefs.edit { putFloat(KEY_GAIN, AudioEngine.clamp(value)) }

    /** Cut per equalizer band in dB (all ≤ 0). */
    var eqDb: List<Float>
        get() = Equalizer.decode(prefs.getString(KEY_EQ, null))
        set(value) = prefs.edit { putString(KEY_EQ, Equalizer.encode(Equalizer.normalize(value))) }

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
        const val DEFAULT_GAIN_DB = -20f
    }
}

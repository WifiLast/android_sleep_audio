package com.example.android_sleep_audio.audio

import kotlin.math.min

/**
 * Sleep timer fade curve. Sound playing all night was linked to less REM sleep, so the timer
 * gradually lowers the volume during its last minutes and then pauses playback.
 */
object SleepTimer {
    val OPTIONS_MINUTES = listOf(15, 30, 45, 60, 90)

    /** The fade runs over the last 10 minutes (or the whole timer if it is shorter). */
    const val FADE_WINDOW_MS = 10 * 60_000L

    /** Extra attenuation reached at the end of the fade, on top of the fine volume. */
    const val FADE_DEPTH_DB = 30f

    /** Extra gain (≤ 0 dB) to apply with [remainingMs] left on a timer of [totalMs]. */
    fun fadeOffsetDb(remainingMs: Long, totalMs: Long): Float {
        val window = min(FADE_WINDOW_MS, totalMs)
        return when {
            window <= 0 || remainingMs <= 0 -> -FADE_DEPTH_DB
            remainingMs >= window -> 0f
            else -> -FADE_DEPTH_DB * (1f - remainingMs.toFloat() / window)
        }
    }
}

/**
 * Sleep timer measured from the last phone activity: it only counts down while the user is
 * inactive (screen off), and any activity resets it to the full duration.
 */
class InactivityTimer {
    var durationMs = 0L
        private set

    /** Elapsed-realtime when the countdown ends, or 0 while waiting for inactivity. */
    var endsAt = 0L
        private set

    val armed get() = durationMs > 0
    val counting get() = armed && endsAt != 0L

    fun arm(durationMs: Long, now: Long, userActive: Boolean) {
        this.durationMs = durationMs
        endsAt = if (userActive) 0L else now + durationMs
    }

    /** The user stopped using the phone: start counting from now (unless already counting). */
    fun onInactive(now: Long) {
        if (armed && endsAt == 0L) endsAt = now + durationMs
    }

    /** The user is using the phone again: reset and wait for the next inactivity. */
    fun onActive() {
        if (armed) endsAt = 0L
    }

    fun cancel() {
        durationMs = 0L
        endsAt = 0L
    }

    fun isFinished(now: Long) = counting && now >= endsAt

    fun fadeOffsetDb(now: Long): Float =
        if (counting) SleepTimer.fadeOffsetDb(endsAt - now, durationMs) else 0f
}

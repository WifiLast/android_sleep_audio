package com.example.android_sleep_audio.audio

import kotlin.math.ln
import kotlin.math.min

/**
 * Age-related hearing compensation (presbycusis). With age, hearing thresholds rise most at high
 * frequencies. ISO 7029 models the median threshold shift as ΔH = α · (age − 18)² dB per frequency.
 *
 * The app keeps its "never louder" rule: instead of boosting the highs it keeps the frequencies
 * with the most loss at full level and lowers the frequencies that are still heard well. Half
 * of the typical loss is compensated (the common half-gain rule) and the tilt is capped.
 */
object HearingProfile {
    const val MIN_AGE = 18
    const val MAX_AGE = 90
    const val COMPENSATION_RATIO = 0.5f
    const val MAX_TILT_DB = 12f

    private val ISO_HZ = floatArrayOf(125f, 250f, 500f, 1000f, 1500f, 2000f, 3000f, 4000f, 6000f, 8000f)

    // ISO 7029:2000 median coefficients α (dB per year²) for men and women.
    private val ALPHA_MEN =
        floatArrayOf(0.0030f, 0.0030f, 0.0035f, 0.0040f, 0.0055f, 0.0070f, 0.0115f, 0.0160f, 0.0180f, 0.0220f)
    private val ALPHA_WOMEN =
        floatArrayOf(0.0030f, 0.0030f, 0.0035f, 0.0040f, 0.0050f, 0.0060f, 0.0075f, 0.0090f, 0.0120f, 0.0150f)

    /** Average of men and women, so no sex has to be entered. */
    private val ALPHA = FloatArray(ISO_HZ.size) { (ALPHA_MEN[it] + ALPHA_WOMEN[it]) / 2f }

    /** Typical (median) hearing threshold shift in dB at [hz] for someone of [age]. */
    fun thresholdShiftDb(age: Int, hz: Float): Float {
        val years = (age.coerceIn(MIN_AGE, MAX_AGE) - MIN_AGE).toFloat()
        return alphaAt(hz) * years * years
    }

    /**
     * Cut-only EQ curve (≤ 0 dB per band) for [age]; 0 or ≤ 18 means off (flat).
     * The band with the most compensation stays at 0 dB, the others are lowered relative to it.
     */
    fun compensationDb(age: Int): List<Float> {
        if (age <= MIN_AGE) return Equalizer.FLAT
        val emphasis = Equalizer.BAND_CENTERS_HZ.map {
            min(thresholdShiftDb(age, it.toFloat()) * COMPENSATION_RATIO, MAX_TILT_DB)
        }
        val top = emphasis.max()
        return Equalizer.normalize(emphasis.map { (it - top).coerceAtLeast(-MAX_TILT_DB) })
    }

    /** Interpolates α on a logarithmic frequency axis; outside 125 Hz–8 kHz the edge values apply. */
    private fun alphaAt(hz: Float): Float {
        if (hz <= ISO_HZ.first()) return ALPHA.first()
        if (hz >= ISO_HZ.last()) return ALPHA.last()
        val i = ISO_HZ.indexOfFirst { it >= hz }
        val lo = ISO_HZ[i - 1]
        val hi = ISO_HZ[i]
        val t = (ln(hz) - ln(lo)) / (ln(hi) - ln(lo))
        return ALPHA[i - 1] + t * (ALPHA[i] - ALPHA[i - 1])
    }
}

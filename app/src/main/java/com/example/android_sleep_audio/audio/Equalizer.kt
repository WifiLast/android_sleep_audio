package com.example.android_sleep_audio.audio

import kotlin.math.roundToInt
import kotlin.math.sqrt

/** 10-band, cut-only graphic equalizer definition and its presets. */
object Equalizer {

    /** Band centre frequencies shown to the user (octave bands). */
    val BAND_CENTERS_HZ = listOf(31, 62, 125, 250, 500, 1000, 2000, 4000, 8000, 16000)
    val BAND_COUNT = BAND_CENTERS_HZ.size

    /**
     * Upper edge of each band, as DynamicsProcessing expects: half an octave above the centre.
     * The last band covers everything up to the top of the audible range.
     */
    val BAND_CUTOFFS_HZ: List<Float> = BAND_CENTERS_HZ.mapIndexed { i, hz ->
        if (i == BAND_CENTERS_HZ.lastIndex) 20000f else hz * sqrt(2f)
    }

    /** Deepest cut per band. Bands may only cut (≤ 0 dB), same rule as the volume slider. */
    const val MIN_BAND_DB = -24f
    const val MAX_BAND_DB = 0f
    const val STEP_DB = 0.5f

    val FLAT: List<Float> = List(BAND_COUNT) { 0f }

    enum class Preset(val bandsDb: List<Float>) {
        FLAT(Equalizer.FLAT),

        /** Softens hiss, cymbals and sibilance plus the deepest rumble: calm, warm sound. */
        SLEEP(listOf(-4f, -2f, 0f, 0f, 0f, -1f, -3f, -6f, -10f, -14f)),

        /** Tames booming bass and kick drums, e.g. through a pillow speaker or for neighbours. */
        SOFT_BASS(listOf(-12f, -10f, -6f, -3f, 0f, 0f, 0f, 0f, 0f, 0f)),

        /** Keeps speech clear and removes rumble and hiss: podcasts, audiobooks. */
        VOICE(listOf(-12f, -9f, -5f, -1f, 0f, 0f, 0f, -2f, -6f, -10f)),

        /** Strong high cut for a dark, distant sound. */
        DARK(listOf(0f, 0f, 0f, 0f, -1f, -3f, -7f, -12f, -18f, -24f)),
    }

    /**
     * Clarity at low volume: trims rumble, boxiness (250–500 Hz) and harsh top end while leaving
     * the 1–4 kHz presence range, where speech and melody detail live, at full level.
     */
    val CLARITY: List<Float> = listOf(-6f, -5f, -3f, -3f, -2f, 0f, 0f, 0f, -1f, -3f)

    /** Adds cut-only curves band by band; the result is still cut-only and clamped. */
    fun combine(vararg curves: List<Float>): List<Float> = normalize(
        List(BAND_COUNT) { band -> curves.sumOf { it.getOrElse(band) { 0f }.toDouble() }.toFloat() },
    )

    /** Clamps to the allowed range, snaps to 0.5 dB and pads/truncates to [BAND_COUNT] bands. */
    fun normalize(bands: List<Float>): List<Float> = List(BAND_COUNT) { i ->
        snap(bands.getOrElse(i) { 0f }.coerceIn(MIN_BAND_DB, MAX_BAND_DB))
    }

    fun presetFor(bands: List<Float>): Preset? = Preset.entries.firstOrNull { it.bandsDb == bands }

    fun label(hz: Int): String = if (hz >= 1000) "${hz / 1000} kHz" else "$hz Hz"

    private fun snap(db: Float) = (db / STEP_DB).roundToInt() * STEP_DB

    fun encode(bands: List<Float>): String = bands.joinToString(",")

    fun decode(text: String?): List<Float> =
        text?.split(',')?.mapNotNull { it.toFloatOrNull() }?.let(::normalize) ?: FLAT
}

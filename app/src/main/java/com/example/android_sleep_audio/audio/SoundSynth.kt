package com.example.android_sleep_audio.audio

import java.util.Random
import kotlin.math.PI
import kotlin.math.sin
import kotlin.math.sqrt

/** Sounds the app can generate, each taken from one of the studies in the Studies tab. */
enum class SoundType {
    /** Equal energy per frequency. */
    WHITE_NOISE,

    /** Energy falls 3 dB per octave: softer, deeper than white noise. */
    PINK_NOISE,

    /** 250 Hz left ear, 253 Hz right ear: a 3 Hz (delta) binaural beat. Needs headphones. */
    BINAURAL_DELTA,
}

/**
 * Generates interleaved stereo float samples for a [SoundType] at a steady level of
 * [TARGET_RMS] (−20 dBFS). Pure Kotlin so it can be tested without a device.
 */
class SoundSynth(
    private val type: SoundType,
    private val sampleRate: Int,
    seed: Long = System.nanoTime(),
) {
    private val random = Random(seed)

    // Paul Kellet's refined pink-noise filter state, per channel.
    private val pinkState = Array(2) { FloatArray(7) }

    private var phaseLeft = 0.0
    private var phaseRight = 0.0

    /** Fills [out] with [frames] stereo frames (left, right, left, right, …). */
    fun render(out: FloatArray, frames: Int) {
        for (frame in 0 until frames) {
            val left: Float
            val right: Float
            when (type) {
                SoundType.WHITE_NOISE -> {
                    left = white() * WHITE_SCALE
                    right = white() * WHITE_SCALE
                }

                SoundType.PINK_NOISE -> {
                    left = pink(pinkState[0], white()) * PINK_SCALE
                    right = pink(pinkState[1], white()) * PINK_SCALE
                }

                SoundType.BINAURAL_DELTA -> {
                    left = (sin(phaseLeft) * TONE_AMPLITUDE).toFloat()
                    right = (sin(phaseRight) * TONE_AMPLITUDE).toFloat()
                    phaseLeft = (phaseLeft + TWO_PI * BINAURAL_CARRIER_HZ / sampleRate) % TWO_PI
                    phaseRight = (phaseRight + TWO_PI * (BINAURAL_CARRIER_HZ + BINAURAL_BEAT_HZ) / sampleRate) % TWO_PI
                }
            }
            out[2 * frame] = left.coerceIn(-1f, 1f)
            out[2 * frame + 1] = right.coerceIn(-1f, 1f)
        }
    }

    private fun white() = random.nextFloat() * 2f - 1f

    companion object {
        /** Steady output level before the user's level and fine volume: −20 dBFS RMS. */
        const val TARGET_RMS = 0.1f

        const val BINAURAL_CARRIER_HZ = 250.0
        const val BINAURAL_BEAT_HZ = 3.0

        private const val TWO_PI = 2 * PI
        private val TONE_AMPLITUDE = TARGET_RMS * sqrt(2.0)

        /** Uniform noise in [−1, 1] has an RMS of 1/√3. */
        private val WHITE_SCALE = TARGET_RMS * sqrt(3f)

        /** Pink filter gain measured once on a fixed seed, so pink matches white's level. */
        private val PINK_SCALE: Float by lazy {
            val state = FloatArray(7)
            val rng = Random(1)
            val n = 200_000
            var sum = 0.0
            for (i in 0 until n) {
                val p = pink(state, rng.nextFloat() * 2f - 1f)
                if (i >= 10_000) sum += p * p // skip the filter's settling time
            }
            TARGET_RMS / sqrt(sum / (n - 10_000)).toFloat()
        }

        /** Paul Kellet's refined pink-noise filter (−3 dB/octave from white noise). */
        private fun pink(b: FloatArray, white: Float): Float {
            b[0] = 0.99886f * b[0] + white * 0.0555179f
            b[1] = 0.99332f * b[1] + white * 0.0750759f
            b[2] = 0.96900f * b[2] + white * 0.1538520f
            b[3] = 0.86650f * b[3] + white * 0.3104856f
            b[4] = 0.55000f * b[4] + white * 0.5329522f
            b[5] = -0.7616f * b[5] - white * 0.0168980f
            val out = b[0] + b[1] + b[2] + b[3] + b[4] + b[5] + b[6] + white * 0.5362f
            b[6] = white * 0.115926f
            return out
        }
    }
}

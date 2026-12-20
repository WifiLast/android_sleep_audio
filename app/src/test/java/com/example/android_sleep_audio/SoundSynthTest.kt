package com.example.android_sleep_audio

import com.example.android_sleep_audio.audio.SoundSynth
import com.example.android_sleep_audio.audio.SoundType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.sqrt

class SoundSynthTest {

    private val rate = 48_000

    private fun render(type: SoundType, seconds: Int = 2): FloatArray {
        val frames = rate * seconds
        val out = FloatArray(frames * 2)
        SoundSynth(type, rate, seed = 42).render(out, frames)
        return out
    }

    private fun channel(samples: FloatArray, ch: Int) = FloatArray(samples.size / 2) { samples[2 * it + ch] }

    private fun rms(x: FloatArray, from: Int = 0) =
        sqrt(x.drop(from).sumOf { it.toDouble() * it } / (x.size - from)).toFloat()

    /** Energy of the sample-to-sample difference relative to the signal: higher = brighter. */
    private fun brightness(x: FloatArray): Double {
        var diff = 0.0
        var total = 0.0
        for (i in 1 until x.size) {
            diff += (x[i] - x[i - 1]).toDouble() * (x[i] - x[i - 1])
            total += x[i].toDouble() * x[i]
        }
        return diff / total
    }

    @Test
    fun allSoundsPlayAtTheSteadyTargetLevelWithoutClipping() {
        SoundType.entries.forEach { type ->
            val samples = render(type)
            val left = channel(samples, 0)
            assertEquals("$type level", SoundSynth.TARGET_RMS, rms(left, from = rate / 4), 0.012f)
            assertTrue("$type in range", samples.all { it in -1f..1f })
        }
    }

    @Test
    fun pinkNoiseIsDeeperThanWhiteNoise() {
        val white = brightness(channel(render(SoundType.WHITE_NOISE), 0))
        val pink = brightness(channel(render(SoundType.PINK_NOISE), 0))
        assertTrue("white $white vs pink $pink", pink < white / 3)
    }

    @Test
    fun noiseChannelsAreIndependent() {
        val samples = render(SoundType.PINK_NOISE)
        val l = channel(samples, 0)
        val r = channel(samples, 1)
        var cross = 0.0
        for (i in l.indices) cross += l[i].toDouble() * r[i]
        val correlation = cross / (rms(l) * rms(r) * l.size)
        assertTrue("correlation $correlation", abs(correlation) < 0.05)
    }

    @Test
    fun binauralBeatIs250HzLeftAnd253HzRight() {
        val samples = render(SoundType.BINAURAL_DELTA, seconds = 4)
        fun frequency(x: FloatArray): Double {
            var crossings = 0
            for (i in 1 until x.size) if (x[i - 1] < 0f && x[i] >= 0f) crossings++
            return crossings / (x.size.toDouble() / rate)
        }
        assertEquals(250.0, frequency(channel(samples, 0)), 0.5)
        assertEquals(253.0, frequency(channel(samples, 1)), 0.5)
    }
}

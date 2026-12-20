package com.example.android_sleep_audio.audio

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.util.Log
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/**
 * Streams a [SoundType] through an [AudioTrack] on its own thread. Level changes, fade-in and
 * fade-out are smooth sample-by-sample ramps, so the sound never starts or stops abruptly.
 */
class SoundPlayer(private val type: SoundType, levelDb: Float) {

    private val sampleRate = AudioTrack.getNativeOutputSampleRate(AudioManager.STREAM_MUSIC)

    private val track: AudioTrack = AudioTrack.Builder()
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                .build(),
        )
        .setAudioFormat(
            AudioFormat.Builder()
                .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                .setSampleRate(sampleRate)
                .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                .build(),
        )
        .setBufferSizeInBytes(
            max(
                AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT) * 2,
                BLOCK_FRAMES * 2 * 4 * 4,
            ),
        )
        .setTransferMode(AudioTrack.MODE_STREAM)
        .build()

    /** Audio session of the generated sound, so the engine can attach to it in per-app mode. */
    val sessionId: Int get() = track.audioSessionId

    private data class Ramp(val target: Float, val durationMs: Long, val id: Int)

    @Volatile private var ramp = Ramp(0f, 0, 0)
    @Volatile private var running = false
    @Volatile private var stopWhenSilent = false
    @Volatile private var onStopped: (() -> Unit)? = null
    private var levelGain = dbToGain(levelDb)
    private var thread: Thread? = null

    fun start(fadeInMs: Long) {
        rampTo(levelGain, fadeInMs)
        running = true
        track.play()
        thread = Thread(::loop, "SoundPlayer").apply {
            priority = Thread.MAX_PRIORITY
            start()
        }
    }

    /** Changes the level (≤ 0 dB) with a short glide. */
    fun setLevel(db: Float) {
        levelGain = dbToGain(db)
        if (!stopWhenSilent) rampTo(levelGain, LEVEL_GLIDE_MS)
    }

    /** Fades out over [fadeMs] (0 = immediately), releases the track, then calls [then]. */
    fun stop(fadeMs: Long, then: () -> Unit = {}) {
        onStopped = then
        stopWhenSilent = true
        if (fadeMs <= 0) running = false else rampTo(0f, fadeMs)
    }

    private fun rampTo(target: Float, durationMs: Long) {
        ramp = Ramp(target, durationMs, ramp.id + 1)
    }

    private fun loop() {
        val synth = SoundSynth(type, sampleRate)
        val buffer = FloatArray(BLOCK_FRAMES * 2)
        var gain = 0f
        var step = 0f
        var activeRamp = -1
        try {
            while (running) {
                synth.render(buffer, BLOCK_FRAMES)
                val r = ramp
                if (r.id != activeRamp) {
                    activeRamp = r.id
                    val samples = max(1L, r.durationMs * sampleRate / 1000)
                    step = (r.target - gain) / samples
                }
                for (frame in 0 until BLOCK_FRAMES) {
                    if (gain != r.target) {
                        gain = if (abs(r.target - gain) <= abs(step)) r.target else gain + step
                    }
                    buffer[2 * frame] *= gain
                    buffer[2 * frame + 1] *= gain
                }
                track.write(buffer, 0, buffer.size, AudioTrack.WRITE_BLOCKING)
                if (stopWhenSilent && gain == 0f) running = false
            }
        } catch (e: RuntimeException) {
            Log.w(TAG, "Sound playback failed", e)
        } finally {
            runCatching { track.stop() }
            track.release()
            onStopped?.invoke()
        }
    }

    companion object {
        const val MIN_LEVEL_DB = -40f
        const val MAX_LEVEL_DB = 0f
        private const val BLOCK_FRAMES = 1024
        private const val LEVEL_GLIDE_MS = 300L
        private const val TAG = "SoundPlayer"

        fun dbToGain(db: Float): Float = 10f.pow(db.coerceIn(MIN_LEVEL_DB, MAX_LEVEL_DB) / 20f)
    }
}

package com.example.android_sleep_audio.audio

import android.media.audiofx.AudioEffect
import android.media.audiofx.DynamicsProcessing
import android.util.Log

/** How the attenuation effect is attached to the audio output. */
enum class EngineMode {
    /** One effect on the global output mix (session 0). Works on many, but not all, devices. */
    GLOBAL,

    /** One effect per player session, announced by players via the audio-effect broadcasts. */
    PER_SESSION,
}

sealed interface EngineStatus {
    data object Idle : EngineStatus
    data object Global : EngineStatus
    data class Sessions(val count: Int) : EngineStatus
    data class Error(val message: String) : EngineStatus
}

/** Everything the engine applies: overall attenuation plus one cut per equalizer band. */
data class AudioSettings(
    val gainDb: Float,
    val eqDb: List<Float> = Equalizer.FLAT,
    /** Limiter that softens sudden loud passages (it can only reduce level). */
    val nightMode: Boolean = false,
) {
    /** Applies the safety rules: attenuation and band cuts only, never amplification. */
    fun clamped() = AudioSettings(
        gainDb = AudioEngine.clamp(gainDb),
        eqDb = Equalizer.normalize(eqDb),
        nightMode = nightMode,
    )
}

/**
 * Software attenuation below the lowest system volume step plus a cut-only equalizer,
 * implemented with one [DynamicsProcessing] effect (input gain + pre-EQ). All values are
 * clamped to 0 dB or less, so the engine can only make audio quieter, never louder.
 */
class AudioEngine(private val onStatusChanged: (EngineStatus) -> Unit) {

    private var mode: EngineMode? = null
    private var globalEffect: DynamicsProcessing? = null
    private val sessionEffects = mutableMapOf<Int, DynamicsProcessing>()

    /** Player sessions announced so far, kept even in global mode so a mode switch can use them. */
    private val knownSessions = mutableSetOf<Int>()

    private var current = AudioSettings(0f)

    var status: EngineStatus = EngineStatus.Idle
        private set(value) {
            field = value
            onStatusChanged(value)
        }

    fun start(newMode: EngineMode, initial: AudioSettings) {
        releaseEffects()
        current = initial.clamped()
        mode = newMode
        when (newMode) {
            EngineMode.GLOBAL -> {
                globalEffect = createEffect(GLOBAL_SESSION)
                status = if (globalEffect != null) {
                    EngineStatus.Global
                } else {
                    EngineStatus.Error("This device does not allow a global effect. Try per-app mode.")
                }
            }

            EngineMode.PER_SESSION -> {
                knownSessions.forEach { attach(it) }
                updateSessionStatus()
            }
        }
    }

    /** Applies new values; only parameters that actually changed are sent to the effects. */
    fun apply(settings: AudioSettings) {
        val next = settings.clamped()
        val changedBands = next.eqDb.indices.filter { next.eqDb[it] != current.eqDb[it] }
        val gainChanged = next.gainDb != current.gainDb
        // The limiter threshold follows the gain, so it needs an update when either changes.
        val limiterChanged = gainChanged || next.nightMode != current.nightMode
        current = next
        effects().forEach { effect ->
            if (gainChanged) effect.safely { setInputGainAllChannelsTo(next.gainDb) }
            if (limiterChanged) effect.safely { setLimiterAllChannelsTo(limiter()) }
            changedBands.forEach { band -> effect.safely { setPreEqBandAllChannelsTo(band, eqBand(band)) } }
        }
    }

    fun setGain(db: Float) = apply(current.copy(gainDb = db))

    /** Input gain currently configured on each attached effect (channel 0), read back from the effect. */
    fun appliedGainsDb(): List<Float> = effects().map { it.getInputGainByChannelIndex(0) }

    /** Equalizer band gains currently configured on each attached effect (channel 0). */
    fun appliedLimiters(): List<DynamicsProcessing.Limiter> = effects().map { it.getLimiterByChannelIndex(0) }

    fun appliedEqDb(): List<List<Float>> = effects().map { effect ->
        List(Equalizer.BAND_COUNT) { effect.getPreEqBandByChannelIndex(0, it).gain }
    }

    fun onSessionOpened(sessionId: Int) {
        if (sessionId == GLOBAL_SESSION) return
        knownSessions += sessionId
        if (mode == EngineMode.PER_SESSION) {
            attach(sessionId)
            updateSessionStatus()
        }
    }

    fun onSessionClosed(sessionId: Int) {
        knownSessions -= sessionId
        sessionEffects.remove(sessionId)?.safeRelease()
        if (mode == EngineMode.PER_SESSION) updateSessionStatus()
    }

    fun stop() {
        releaseEffects()
        mode = null
        status = EngineStatus.Idle
    }

    private fun effects() = listOfNotNull(globalEffect) + sessionEffects.values

    private fun attach(sessionId: Int) {
        if (sessionEffects.containsKey(sessionId)) return
        createEffect(sessionId)?.let { sessionEffects[sessionId] = it }
    }

    private fun updateSessionStatus() {
        status = EngineStatus.Sessions(sessionEffects.size)
    }

    /**
     * Night mode: sudden peaks (the kind of intermittent noise linked to lost deep sleep) are
     * compressed. The limiter runs after the input gain, so its threshold is placed relative to
     * the current attenuation; otherwise a heavily attenuated signal would never reach it.
     */
    private fun limiter() = DynamicsProcessing.Limiter(
        /* inUse = */ true,
        /* enabled = */ current.nightMode,
        /* linkGroup = */ 0,
        /* attackTime = */ NIGHT_ATTACK_MS,
        /* releaseTime = */ NIGHT_RELEASE_MS,
        /* ratio = */ NIGHT_RATIO,
        /* threshold = */ nightThresholdDb(current.gainDb),
        /* postGain = */ 0f,
    )

    private fun eqBand(band: Int) =
        DynamicsProcessing.EqBand(true, Equalizer.BAND_CUTOFFS_HZ[band], current.eqDb[band])

    private fun createEffect(sessionId: Int): DynamicsProcessing? = try {
        val eq = DynamicsProcessing.Eq(true, true, Equalizer.BAND_COUNT).apply {
            for (band in 0 until Equalizer.BAND_COUNT) setBand(band, eqBand(band))
        }
        val config = DynamicsProcessing.Config.Builder(
            DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
            CHANNEL_COUNT,
            /* preEqInUse = */ true, Equalizer.BAND_COUNT,
            /* mbcInUse = */ false, 0,
            /* postEqInUse = */ false, 0,
            /* limiterInUse = */ true,
        )
            .setInputGainAllChannelsTo(current.gainDb)
            .setPreEqAllChannelsTo(eq)
            .setLimiterAllChannelsTo(limiter())
            .build()

        DynamicsProcessing(EFFECT_PRIORITY, sessionId, config).also { effect ->
            effect.setControlStatusListener { _, hasControl ->
                if (!hasControl) Log.w(TAG, "Lost control of effect on session $sessionId")
            }
            val result = effect.setEnabled(true)
            if (result != AudioEffect.SUCCESS) {
                effect.release()
                throw IllegalStateException("setEnabled returned $result")
            }
        }
    } catch (e: RuntimeException) {
        Log.w(TAG, "Could not attach effect to session $sessionId", e)
        null
    }

    private fun releaseEffects() {
        globalEffect?.safeRelease()
        globalEffect = null
        sessionEffects.values.forEach { it.safeRelease() }
        sessionEffects.clear()
    }

    private inline fun DynamicsProcessing.safely(block: DynamicsProcessing.() -> Unit) {
        try {
            block()
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not update effect", e)
        }
    }

    private fun DynamicsProcessing.safeRelease() = safely {
        enabled = false
        release()
    }

    companion object {
        const val MIN_GAIN_DB = -60f
        const val MAX_GAIN_DB = 0f
        private const val GLOBAL_SESSION = 0
        private const val CHANNEL_COUNT = 2
        private const val EFFECT_PRIORITY = Int.MAX_VALUE
        private const val TAG = "AudioEngine"

        /** Peaks more than this far above typical attenuated music level get compressed. */
        const val NIGHT_HEADROOM_DB = -12f
        const val NIGHT_RATIO = 8f
        private const val NIGHT_ATTACK_MS = 1f
        private const val NIGHT_RELEASE_MS = 250f

        fun clamp(db: Float) = db.coerceIn(MIN_GAIN_DB, MAX_GAIN_DB)

        fun nightThresholdDb(gainDb: Float) = clamp(gainDb) + NIGHT_HEADROOM_DB
    }
}

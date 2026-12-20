package com.example.android_sleep_audio.service

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.example.android_sleep_audio.MainActivity
import com.example.android_sleep_audio.R
import com.example.android_sleep_audio.audio.AudioEngine
import com.example.android_sleep_audio.audio.AudioSettings
import com.example.android_sleep_audio.audio.Equalizer
import com.example.android_sleep_audio.audio.EngineMode
import com.example.android_sleep_audio.audio.EngineStatus
import com.example.android_sleep_audio.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.sign

data class ControlState(
    val running: Boolean = false,
    val gainDb: Float = 0f,
    val eqDb: List<Float> = Equalizer.FLAT,
    val mode: EngineMode = EngineMode.GLOBAL,
    val status: EngineStatus = EngineStatus.Idle,
)

/**
 * Background (foreground-service) process that keeps the attenuation active while the
 * screen is off. The UI, the notification and the Quick Settings tile all talk to it via intents.
 */
class AudioControlService : Service() {

    private lateinit var settings: SettingsStore
    private lateinit var engine: AudioEngine
    private val handler = Handler(Looper.getMainLooper())

    private var applied = AudioSettings(0f)
    private var target = AudioSettings(0f)
    private var onRampFinished: (() -> Unit)? = null
    private var engineStarted = false
    private var stopping = false

    /** Moves volume and every EQ band towards the target in small steps, so changes never click. */
    private val rampStep = object : Runnable {
        override fun run() {
            applied = AudioSettings(
                gainDb = stepTowards(applied.gainDb, target.gainDb),
                eqDb = applied.eqDb.zip(target.eqDb, ::stepTowards),
            )
            engine.apply(applied)
            if (applied != target) {
                handler.postDelayed(this, RAMP_INTERVAL_MS)
            } else {
                onRampFinished?.also { onRampFinished = null }?.invoke()
            }
        }
    }

    private val sessionReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            val session = intent.getIntExtra(AudioEffect.EXTRA_AUDIO_SESSION, AudioEffect.ERROR_BAD_VALUE)
            if (session <= 0) return
            when (intent.action) {
                AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION -> engine.onSessionOpened(session)
                AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION -> engine.onSessionClosed(session)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        engine = AudioEngine { status ->
            mutableState.update { it.copy(status = status) }
        }
        val filter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        // Players in other apps send these broadcasts, so the receiver must be exported.
        ContextCompat.registerReceiver(this, sessionReceiver, filter, ContextCompat.RECEIVER_EXPORTED)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A null intent means the system restarted the service after killing it: restore.
        when (intent?.action ?: ACTION_START) {
            ACTION_START -> handleStart()
            ACTION_STOP -> handleStop()
            ACTION_QUIETER -> changeGain(settings.gainDb - NOTIFICATION_STEP_DB)
            ACTION_LOUDER -> changeGain(settings.gainDb + NOTIFICATION_STEP_DB)
            ACTION_SET_GAIN -> changeGain(intent!!.getFloatExtra(EXTRA_GAIN, settings.gainDb))
            ACTION_SET_EQ -> changeEq(intent!!.getFloatArrayExtra(EXTRA_EQ)?.toList() ?: settings.eqDb)
            ACTION_SET_MODE -> handleModeChange()
        }
        return START_STICKY
    }

    private fun handleStart() {
        try {
            promoteToForeground()
        } catch (e: RuntimeException) {
            // e.g. ForegroundServiceStartNotAllowedException on a background restart.
            Log.w(TAG, "Could not enter foreground", e)
            stopSelf()
            return
        }
        stopping = false
        onRampFinished = null
        if (!settings.enabled) settings.enabled = true
        if (!engineStarted) {
            // Start directly at the saved values: the jump only ever goes quieter, never louder.
            applied = savedSettings()
            target = applied
            engine.start(settings.mode, applied)
            engineStarted = true
        } else {
            // Re-enabled during the stop fade: glide back to the saved values.
            rampTo(savedSettings())
        }
        publishState()
        QuietTileService.requestUpdate(this)
    }

    private fun handleStop() {
        settings.enabled = false
        if (!engineStarted || stopping) {
            if (!engineStarted) finish()
            return
        }
        stopping = true
        // Fade back to normal volume and a flat EQ instead of jumping, then release the effect.
        rampTo(AudioSettings(AudioEngine.MAX_GAIN_DB, Equalizer.FLAT)) { finish() }
    }

    private fun finish() {
        handler.removeCallbacks(rampStep)
        engine.stop()
        engineStarted = false
        stopping = false
        mutableState.update { it.copy(running = false) }
        QuietTileService.requestUpdate(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun changeGain(db: Float) {
        val clamped = AudioEngine.clamp(db)
        settings.gainDb = clamped
        mutableState.update { it.copy(gainDb = clamped) }
        if (engineStarted && !stopping) {
            rampTo(target.copy(gainDb = clamped))
            updateNotification()
        }
    }

    private fun changeEq(bands: List<Float>) {
        val normalized = Equalizer.normalize(bands)
        settings.eqDb = normalized
        mutableState.update { it.copy(eqDb = normalized) }
        if (engineStarted && !stopping) rampTo(target.copy(eqDb = normalized))
    }

    private fun handleModeChange() {
        val mode = settings.mode
        mutableState.update { it.copy(mode = mode) }
        if (engineStarted && !stopping) {
            handler.removeCallbacks(rampStep)
            applied = savedSettings()
            target = applied
            engine.start(mode, applied)
        }
    }

    private fun savedSettings() = AudioSettings(settings.gainDb, settings.eqDb)

    private fun rampTo(settings: AudioSettings, then: (() -> Unit)? = null) {
        target = settings.clamped()
        onRampFinished = then
        handler.removeCallbacks(rampStep)
        handler.post(rampStep)
    }

    private fun stepTowards(from: Float, to: Float): Float {
        val diff = to - from
        return if (abs(diff) <= RAMP_STEP_DB) to else from + sign(diff) * RAMP_STEP_DB
    }

    private fun publishState() {
        mutableState.update {
            it.copy(
                running = true,
                gainDb = settings.gainDb,
                eqDb = settings.eqDb,
                mode = settings.mode,
                status = engine.status,
            )
        }
    }

    private fun promoteToForeground() {
        createChannel()
        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun updateNotification() {
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, buildNotification())
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID,
            getString(R.string.notification_channel_name),
            NotificationManager.IMPORTANCE_LOW,
        ).apply {
            description = getString(R.string.notification_channel_description)
            setShowBadge(false)
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(): Notification {
        val openApp = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_quiet)
            .setContentTitle(getString(R.string.notification_title))
            .setContentText(getString(R.string.notification_text, formatDb(settings.gainDb)))
            .setContentIntent(openApp)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .addAction(0, getString(R.string.action_quieter), servicePendingIntent(ACTION_QUIETER, 1))
            .addAction(0, getString(R.string.action_louder), servicePendingIntent(ACTION_LOUDER, 2))
            .addAction(0, getString(R.string.action_stop), servicePendingIntent(ACTION_STOP, 3))
            .build()
    }

    private fun servicePendingIntent(action: String, requestCode: Int) = PendingIntent.getService(
        this, requestCode, Intent(this, AudioControlService::class.java).setAction(action),
        PendingIntent.FLAG_IMMUTABLE,
    )

    override fun onDestroy() {
        handler.removeCallbacks(rampStep)
        unregisterReceiver(sessionReceiver)
        engine.stop()
        mutableState.update { it.copy(running = false) }
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ACTION_START = "com.example.android_sleep_audio.START"
        private const val ACTION_STOP = "com.example.android_sleep_audio.STOP"
        private const val ACTION_QUIETER = "com.example.android_sleep_audio.QUIETER"
        private const val ACTION_LOUDER = "com.example.android_sleep_audio.LOUDER"
        private const val ACTION_SET_GAIN = "com.example.android_sleep_audio.SET_GAIN"
        private const val ACTION_SET_MODE = "com.example.android_sleep_audio.SET_MODE"
        private const val ACTION_SET_EQ = "com.example.android_sleep_audio.SET_EQ"
        private const val EXTRA_GAIN = "gain_db"
        private const val EXTRA_EQ = "eq_db"
        private const val TAG = "AudioControlService"

        private const val CHANNEL_ID = "audio_control"
        private const val NOTIFICATION_ID = 1
        private const val NOTIFICATION_STEP_DB = 1f
        private const val RAMP_STEP_DB = 1f
        private const val RAMP_INTERVAL_MS = 15L

        private val mutableState = MutableStateFlow(ControlState())
        val state: StateFlow<ControlState> = mutableState.asStateFlow()

        /** Seeds the shared state from storage so the UI shows saved values before the service runs. */
        fun initState(context: Context) {
            if (mutableState.value.running) return
            val settings = SettingsStore(context)
            mutableState.update { it.copy(gainDb = settings.gainDb, eqDb = settings.eqDb, mode = settings.mode) }
        }

        fun setEq(context: Context, bandsDb: List<Float>) {
            val normalized = Equalizer.normalize(bandsDb)
            if (state.value.running) {
                context.startService(
                    intent(context, ACTION_SET_EQ).putExtra(EXTRA_EQ, normalized.toFloatArray()),
                )
            } else {
                SettingsStore(context).eqDb = normalized
                mutableState.update { it.copy(eqDb = normalized) }
            }
        }

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, intent(context, ACTION_START))
        }

        fun stop(context: Context) {
            SettingsStore(context).enabled = false
            if (state.value.running) context.startService(intent(context, ACTION_STOP))
        }

        fun setGain(context: Context, db: Float) {
            val clamped = AudioEngine.clamp(db)
            if (state.value.running) {
                context.startService(intent(context, ACTION_SET_GAIN).putExtra(EXTRA_GAIN, clamped))
            } else {
                SettingsStore(context).gainDb = clamped
                mutableState.update { it.copy(gainDb = clamped) }
            }
        }

        fun setMode(context: Context, mode: EngineMode) {
            SettingsStore(context).mode = mode
            mutableState.update { it.copy(mode = mode) }
            if (state.value.running) context.startService(intent(context, ACTION_SET_MODE))
        }

        private fun intent(context: Context, action: String) =
            Intent(context, AudioControlService::class.java).setAction(action)

        fun formatDb(db: Float): String = "%.1f dB".format(db)
    }
}

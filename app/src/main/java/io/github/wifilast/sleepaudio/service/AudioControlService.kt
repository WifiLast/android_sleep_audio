package io.github.wifilast.sleepaudio.service

import android.app.KeyguardManager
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
import android.media.AudioManager
import android.media.audiofx.AudioEffect
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.util.Log
import android.view.KeyEvent
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import io.github.wifilast.sleepaudio.MainActivity
import io.github.wifilast.sleepaudio.R
import io.github.wifilast.sleepaudio.audio.AudioEngine
import io.github.wifilast.sleepaudio.audio.AudioSettings
import io.github.wifilast.sleepaudio.audio.EngineMode
import io.github.wifilast.sleepaudio.audio.EngineStatus
import io.github.wifilast.sleepaudio.audio.Equalizer
import io.github.wifilast.sleepaudio.audio.HearingProfile
import io.github.wifilast.sleepaudio.audio.InactivityTimer
import io.github.wifilast.sleepaudio.audio.ScheduleConfig
import io.github.wifilast.sleepaudio.audio.ScheduleOverrides
import io.github.wifilast.sleepaudio.audio.SleepSchedule
import io.github.wifilast.sleepaudio.audio.SleepTimer
import io.github.wifilast.sleepaudio.audio.SoundPlayer
import io.github.wifilast.sleepaudio.audio.SoundType
import io.github.wifilast.sleepaudio.data.SettingsStore
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlin.math.abs
import kotlin.math.sign

data class ControlState(
    val running: Boolean = false,
    val gainDb: Float = 0f,
    /** Equalizer currently in effect (the Sleep preset during sleep hours). */
    val eqDb: List<Float> = Equalizer.FLAT,
    val mode: EngineMode = EngineMode.GLOBAL,
    val status: EngineStatus = EngineStatus.Idle,
    /** Night mode currently in effect (on automatically during sleep hours). */
    val nightMode: Boolean = false,
    /** Selected sleep-timer length, or 0 when no timer is set. */
    val timerMinutes: Int = 0,
    /** [SystemClock.elapsedRealtime] when the countdown ends, or 0 while waiting for inactivity. */
    val timerEndsAtElapsed: Long = 0L,
    val schedule: ScheduleConfig = ScheduleConfig(),
    val scheduleActive: Boolean = false,
    val clarity: Boolean = true,
    /** Listener age for hearing compensation; 0 = off. */
    val hearingAge: Int = 0,
    /** What actually reaches the effect: equalizer + clarity + hearing compensation. */
    val totalEqDb: List<Float> = Equalizer.FLAT,
    /** Generated sound currently playing, or null. */
    val sound: SoundType? = null,
    /** [SystemClock.elapsedRealtime] when the generated sound stops by itself. */
    val soundEndsAtElapsed: Long = 0L,
    val soundLevelDb: Float = -12f,
    val soundMinutes: Int = 30,
    /** The sleep timer has finished and the audio is held at the quietest level. */
    val timerFadedOut: Boolean = false,
    /** Pause playback when the timer ends (off by default). */
    val timerPausesPlayback: Boolean = false,
)

/** Equalizer, clarity curve and age compensation combined; still cut-only. */
fun totalEq(eqDb: List<Float>, clarity: Boolean, hearingAge: Int): List<Float> = Equalizer.combine(
    eqDb,
    if (clarity) Equalizer.CLARITY else Equalizer.FLAT,
    HearingProfile.compensationDb(hearingAge),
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

    private val timer = InactivityTimer()
    private var timerMinutes = 0

    /** Fade kept after a finished timer when the player ignored the pause key. */
    private var heldFadeDb = 0f

    private var scheduleActive = false
    private var overrides = ScheduleOverrides()

    private var player: SoundPlayer? = null
    private var sound: SoundType? = null
    private var soundEndsAt = 0L

    /** Generated sounds never play all night: they fade out by themselves. */
    private val soundAutoStop = Runnable { stopSound(SOUND_FADE_OUT_MS) }

    /** Moves volume and every EQ band towards the target in small steps, so changes never click. */
    private val rampStep = object : Runnable {
        override fun run() {
            applied = AudioSettings(
                gainDb = stepTowards(applied.gainDb, target.gainDb),
                eqDb = applied.eqDb.zip(target.eqDb, ::stepTowards),
                nightMode = target.nightMode,
            )
            engine.apply(applied)
            if (applied != target) {
                handler.postDelayed(this, RAMP_INTERVAL_MS)
            } else {
                onRampFinished?.also { onRampFinished = null }?.invoke()
            }
        }
    }

    private val timerTick = object : Runnable {
        override fun run() {
            if (!timer.counting) return
            if (timer.isFinished(SystemClock.elapsedRealtime())) {
                onTimerFinished()
            } else {
                rampTo(desiredSettings())
                handler.postDelayed(this, TIMER_TICK_MS)
            }
        }
    }

    private val restoreAfterPause = Runnable {
        // Only lift the fade once playback has really stopped, so nothing jumps back up mid-song.
        if (!getSystemService(AudioManager::class.java).isMusicActive) {
            heldFadeDb = 0f
            rampTo(desiredSettings())
        }
    }

    private val scheduleTick = object : Runnable {
        override fun run() {
            evaluateSchedule()
            handler.postDelayed(this, SCHEDULE_TICK_MS)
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

    /** Tracks phone activity for the sleep timer: screen off = inactive, unlock = active. */
    private val activityReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> onUserInactive()
                Intent.ACTION_USER_PRESENT -> onUserActive()
                // Without a lock screen there is no USER_PRESENT; a screen-on then means use.
                Intent.ACTION_SCREEN_ON ->
                    if (!getSystemService(KeyguardManager::class.java).isKeyguardLocked) onUserActive()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        engine = AudioEngine { status ->
            mutableState.update { it.copy(status = status) }
        }
        val sessionFilter = IntentFilter().apply {
            addAction(AudioEffect.ACTION_OPEN_AUDIO_EFFECT_CONTROL_SESSION)
            addAction(AudioEffect.ACTION_CLOSE_AUDIO_EFFECT_CONTROL_SESSION)
        }
        // Players in other apps send these broadcasts, so the receiver must be exported.
        ContextCompat.registerReceiver(this, sessionReceiver, sessionFilter, ContextCompat.RECEIVER_EXPORTED)
        val activityFilter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, activityReceiver, activityFilter, ContextCompat.RECEIVER_NOT_EXPORTED)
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
            ACTION_SET_NIGHT -> changeNightMode(intent!!.getBooleanExtra(EXTRA_NIGHT, settings.nightMode))
            ACTION_SET_TIMER -> setTimer(intent!!.getIntExtra(EXTRA_MINUTES, 0))
            ACTION_SCHEDULE_CHANGED -> evaluateSchedule(configChanged = true)
            ACTION_PLAY_SOUND -> intent!!.getStringExtra(EXTRA_SOUND)
                ?.let { runCatching { SoundType.valueOf(it) }.getOrNull() }
                ?.let(::playSound)
            ACTION_STOP_SOUND -> stopSound(SOUND_FADE_MANUAL_MS)
            ACTION_RESTORE_FADE -> restoreFade()
            ACTION_TIMER_OPTIONS -> publishState()
            ACTION_SOUND_LEVEL -> {
                player?.setLevel(settings.soundLevelDb)
                publishState()
            }
            ACTION_SOUND_CHANGED -> {
                publishState()
                if (engineStarted && !stopping) rampTo(desiredSettings())
            }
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
        scheduleActive = SleepSchedule.isActive(settings.schedule, SleepSchedule.minuteOfDayNow())
        if (!engineStarted) {
            // Start directly at the target values: the jump only ever goes quieter, never louder.
            applied = desiredSettings()
            target = applied
            engine.start(settings.mode, applied)
            engineStarted = true
            handler.removeCallbacks(scheduleTick)
            handler.postDelayed(scheduleTick, SCHEDULE_TICK_MS)
        } else {
            // Re-enabled during the stop fade: glide back.
            rampTo(desiredSettings())
        }
        mutableState.update { it.copy(running = true) }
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
        cancelTimer()
        // Stop generated sound first: the stop fade raises the level back to normal.
        stopSound(SOUND_FADE_MANUAL_MS)
        publishState()
        // Fade back to normal volume and a flat EQ instead of jumping, then release the effect.
        rampTo(AudioSettings(AudioEngine.MAX_GAIN_DB, Equalizer.FLAT)) { finish() }
    }

    private fun finish() {
        handler.removeCallbacks(rampStep)
        handler.removeCallbacks(scheduleTick)
        cancelTimer()
        stopSound(0)
        engine.stop()
        engineStarted = false
        stopping = false
        scheduleActive = false
        overrides = ScheduleOverrides()
        mutableState.update { it.copy(running = false) }
        publishBaseState(this)
        QuietTileService.requestUpdate(this)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun changeGain(db: Float) {
        settings.gainDb = AudioEngine.clamp(db)
        // A fade held after a finished timer is released once the user picks a volume again.
        heldFadeDb = 0f
        publishState()
        if (engineStarted && !stopping) {
            rampTo(desiredSettings())
            updateNotification()
        }
    }

    /** During sleep hours a manual EQ change overrides the Sleep preset until the window ends. */
    private fun changeEq(bands: List<Float>) {
        val normalized = Equalizer.normalize(bands)
        if (scheduleActive && settings.schedule.applySleepEq) {
            overrides = overrides.copy(eqDb = normalized)
        } else {
            settings.eqDb = normalized
        }
        publishState()
        if (engineStarted && !stopping) rampTo(desiredSettings())
    }

    private fun changeNightMode(enabled: Boolean) {
        if (scheduleActive && settings.schedule.applyNightMode) {
            overrides = overrides.copy(nightMode = enabled)
        } else {
            settings.nightMode = enabled
        }
        publishState()
        if (engineStarted && !stopping) rampTo(desiredSettings())
    }

    private fun evaluateSchedule(configChanged: Boolean = false) {
        val active = SleepSchedule.isActive(settings.schedule, SleepSchedule.minuteOfDayNow())
        if (active == scheduleActive && !configChanged) return
        // Manual night-time changes last only until the window ends (or starts again).
        if (active != scheduleActive) overrides = ScheduleOverrides()
        scheduleActive = active
        publishState()
        if (engineStarted && !stopping) rampTo(desiredSettings())
    }

    private fun handleModeChange() {
        mutableState.update { it.copy(mode = settings.mode) }
        if (engineStarted && !stopping) {
            handler.removeCallbacks(rampStep)
            applied = desiredSettings()
            target = applied
            engine.start(settings.mode, applied)
        }
    }

    private fun setTimer(minutes: Int) {
        cancelTimer()
        if (minutes > 0 && engineStarted && !stopping) {
            timerMinutes = minutes
            val interactive = getSystemService(PowerManager::class.java).isInteractive
            timer.arm(minutes * 60_000L, SystemClock.elapsedRealtime(), userActive = interactive)
            if (timer.counting) handler.post(timerTick)
        }
        publishState()
        if (engineStarted && !stopping) rampTo(desiredSettings())
    }

    private fun onUserInactive() {
        if (!timer.armed || timer.counting) return
        timer.onInactive(SystemClock.elapsedRealtime())
        handler.removeCallbacks(timerTick)
        handler.post(timerTick)
        publishState()
    }

    private fun onUserActive() {
        if (!timer.counting) return
        timer.onActive()
        handler.removeCallbacks(timerTick)
        publishState()
        // Undo any fade that already started: the user is awake and using the phone.
        if (engineStarted && !stopping) rampTo(desiredSettings())
    }

    private fun cancelTimer() {
        handler.removeCallbacks(timerTick)
        handler.removeCallbacks(restoreAfterPause)
        timer.cancel()
        timerMinutes = 0
        heldFadeDb = 0f
    }

    /**
     * The fade has reached the quietest level. By default the audio simply keeps playing there,
     * nearly silent; only if the user enabled it is playback paused and generated sound stopped.
     */
    private fun onTimerFinished() {
        handler.removeCallbacks(timerTick)
        timer.cancel()
        timerMinutes = 0
        heldFadeDb = -SleepTimer.depthToFloorDb(settings.gainDb)
        if (settings.timerPausesPlayback) {
            stopSound(SOUND_FADE_MANUAL_MS)
            pausePlayback()
            handler.postDelayed(restoreAfterPause, RESTORE_DELAY_MS)
        }
        publishState()
        rampTo(desiredSettings())
    }

    /** Lifts the fade held after a finished timer, back to the fine volume. */
    private fun restoreFade() {
        handler.removeCallbacks(restoreAfterPause)
        heldFadeDb = 0f
        publishState()
        if (engineStarted && !stopping) rampTo(desiredSettings())
    }

    /**
     * Plays a generated sound through the running effect (so fine volume, EQ and night mode
     * apply), fading in, and schedules its automatic fade-out after the chosen duration.
     */
    private fun playSound(type: SoundType) {
        if (!engineStarted || stopping) return
        stopSound(0)
        val newPlayer = try {
            SoundPlayer(type, settings.soundLevelDb)
        } catch (e: RuntimeException) {
            Log.w(TAG, "Could not create sound player", e)
            return
        }
        // In per-app mode the effect attaches to this session; in global mode it is already covered.
        engine.onSessionOpened(newPlayer.sessionId)
        newPlayer.start(SOUND_FADE_IN_MS)
        player = newPlayer
        sound = type
        val durationMs = settings.soundMinutes * 60_000L
        soundEndsAt = SystemClock.elapsedRealtime() + durationMs
        handler.postDelayed(soundAutoStop, (durationMs - SOUND_FADE_OUT_MS).coerceAtLeast(0))
        publishState()
    }

    private fun stopSound(fadeMs: Long) {
        handler.removeCallbacks(soundAutoStop)
        val old = player ?: return
        player = null
        sound = null
        soundEndsAt = 0L
        val session = old.sessionId
        old.stop(fadeMs) { handler.post { if (engineStarted) engine.onSessionClosed(session) } }
        publishState()
    }

    /** Sends a media "pause" key to whichever player is active. Needs no permission. */
    private fun pausePlayback() {
        val audioManager = getSystemService(AudioManager::class.java)
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PAUSE))
        audioManager.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, KeyEvent.KEYCODE_MEDIA_PAUSE))
    }

    private fun effectiveSound() = SleepSchedule.resolve(
        baseEqDb = settings.eqDb,
        baseNightMode = settings.nightMode,
        config = settings.schedule,
        active = scheduleActive,
        overrides = overrides,
    )

    /** What the engine should be at: user settings, sleep-hours schedule and sleep-timer fade. */
    private fun desiredSettings(): AudioSettings {
        val sound = effectiveSound()
        val fade = timer.fadeOffsetDb(SystemClock.elapsedRealtime(), SleepTimer.depthToFloorDb(settings.gainDb)) +
            heldFadeDb
        val eq = totalEq(sound.eqDb, settings.clarity, settings.hearingAge)
        return AudioSettings(settings.gainDb + fade, eq, sound.nightMode)
    }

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
        val sound = effectiveSound()
        mutableState.update {
            it.copy(
                gainDb = settings.gainDb,
                eqDb = sound.eqDb,
                nightMode = sound.nightMode,
                mode = settings.mode,
                status = engine.status,
                timerMinutes = timerMinutes,
                timerEndsAtElapsed = timer.endsAt,
                schedule = settings.schedule,
                scheduleActive = scheduleActive,
                clarity = settings.clarity,
                hearingAge = settings.hearingAge,
                totalEqDb = totalEq(sound.eqDb, settings.clarity, settings.hearingAge),
                sound = this.sound,
                soundEndsAtElapsed = soundEndsAt,
                soundLevelDb = settings.soundLevelDb,
                soundMinutes = settings.soundMinutes,
                timerFadedOut = heldFadeDb != 0f,
                timerPausesPlayback = settings.timerPausesPlayback,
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
        handler.removeCallbacks(scheduleTick)
        cancelTimer()
        stopSound(0)
        unregisterReceiver(sessionReceiver)
        unregisterReceiver(activityReceiver)
        engine.stop()
        mutableState.update { it.copy(running = false) }
        publishBaseState(this)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val ACTION_START = "io.github.wifilast.sleepaudio.START"
        private const val ACTION_STOP = "io.github.wifilast.sleepaudio.STOP"
        private const val ACTION_QUIETER = "io.github.wifilast.sleepaudio.QUIETER"
        private const val ACTION_LOUDER = "io.github.wifilast.sleepaudio.LOUDER"
        private const val ACTION_SET_GAIN = "io.github.wifilast.sleepaudio.SET_GAIN"
        private const val ACTION_SET_MODE = "io.github.wifilast.sleepaudio.SET_MODE"
        private const val ACTION_SET_EQ = "io.github.wifilast.sleepaudio.SET_EQ"
        private const val ACTION_SET_NIGHT = "io.github.wifilast.sleepaudio.SET_NIGHT"
        private const val ACTION_SET_TIMER = "io.github.wifilast.sleepaudio.SET_TIMER"
        private const val ACTION_SCHEDULE_CHANGED = "io.github.wifilast.sleepaudio.SCHEDULE_CHANGED"
        private const val ACTION_SOUND_CHANGED = "io.github.wifilast.sleepaudio.SOUND_CHANGED"
        private const val ACTION_PLAY_SOUND = "io.github.wifilast.sleepaudio.PLAY_SOUND"
        private const val ACTION_STOP_SOUND = "io.github.wifilast.sleepaudio.STOP_SOUND"
        private const val ACTION_SOUND_LEVEL = "io.github.wifilast.sleepaudio.SOUND_LEVEL"
        private const val ACTION_RESTORE_FADE = "io.github.wifilast.sleepaudio.RESTORE_FADE"
        private const val ACTION_TIMER_OPTIONS = "io.github.wifilast.sleepaudio.TIMER_OPTIONS"
        private const val EXTRA_SOUND = "sound"
        private const val SOUND_FADE_IN_MS = 5_000L
        private const val SOUND_FADE_OUT_MS = 60_000L
        private const val SOUND_FADE_MANUAL_MS = 1_500L
        val SOUND_MINUTES_OPTIONS = listOf(15, 30, 45, 60, 90)
        private const val EXTRA_GAIN = "gain_db"
        private const val EXTRA_EQ = "eq_db"
        private const val EXTRA_NIGHT = "night_mode"
        private const val EXTRA_MINUTES = "minutes"
        private const val TAG = "AudioControlService"

        private const val CHANNEL_ID = "audio_control"
        private const val NOTIFICATION_ID = 1
        private const val NOTIFICATION_STEP_DB = 1f
        private const val RAMP_STEP_DB = 1f
        private const val RAMP_INTERVAL_MS = 15L
        private const val TIMER_TICK_MS = 1_000L
        private const val RESTORE_DELAY_MS = 3_000L
        private const val SCHEDULE_TICK_MS = 30_000L

        private val mutableState = MutableStateFlow(ControlState())
        val state: StateFlow<ControlState> = mutableState.asStateFlow()

        /** Seeds the shared state from storage so the UI shows saved values before the service runs. */
        fun initState(context: Context) {
            if (!mutableState.value.running) publishBaseState(context)
        }

        /** While the service is off, the UI shows and edits the saved daytime settings. */
        private fun publishBaseState(context: Context) {
            val settings = SettingsStore(context)
            mutableState.update {
                it.copy(
                    gainDb = settings.gainDb,
                    eqDb = settings.eqDb,
                    mode = settings.mode,
                    nightMode = settings.nightMode,
                    schedule = settings.schedule,
                    scheduleActive = false,
                    timerMinutes = 0,
                    timerEndsAtElapsed = 0L,
                    clarity = settings.clarity,
                    hearingAge = settings.hearingAge,
                    totalEqDb = totalEq(settings.eqDb, settings.clarity, settings.hearingAge),
                    sound = null,
                    soundEndsAtElapsed = 0L,
                    soundLevelDb = settings.soundLevelDb,
                    soundMinutes = settings.soundMinutes,
                    timerFadedOut = false,
                    timerPausesPlayback = settings.timerPausesPlayback,
                )
            }
        }

        /** Brings the volume back after the sleep timer faded it out. */
        fun restoreAfterTimer(context: Context) {
            if (state.value.running) context.startService(intent(context, ACTION_RESTORE_FADE))
        }

        fun setTimerPausesPlayback(context: Context, enabled: Boolean) {
            SettingsStore(context).timerPausesPlayback = enabled
            mutableState.update { it.copy(timerPausesPlayback = enabled) }
            if (state.value.running) context.startService(intent(context, ACTION_TIMER_OPTIONS))
        }

        /** Plays a generated sound; turns Extra quiet on first, since sounds play through it. */
        fun playSound(context: Context, type: SoundType) {
            if (!state.value.running) start(context)
            context.startService(intent(context, ACTION_PLAY_SOUND).putExtra(EXTRA_SOUND, type.name))
        }

        fun stopSound(context: Context) {
            if (state.value.running) context.startService(intent(context, ACTION_STOP_SOUND))
        }

        fun setSoundLevel(context: Context, db: Float) {
            SettingsStore(context).soundLevelDb = db
            mutableState.update { it.copy(soundLevelDb = SettingsStore(context).soundLevelDb) }
            if (state.value.running) context.startService(intent(context, ACTION_SOUND_LEVEL))
        }

        /** Duration for the next sound; a playing sound keeps its current end time. */
        fun setSoundMinutes(context: Context, minutes: Int) {
            SettingsStore(context).soundMinutes = minutes
            mutableState.update { it.copy(soundMinutes = minutes) }
        }

        fun setClarity(context: Context, enabled: Boolean) {
            SettingsStore(context).clarity = enabled
            onSoundSettingChanged(context)
        }

        /** Sets the listener age for hearing compensation (0 = off). */
        fun setHearingAge(context: Context, age: Int) {
            SettingsStore(context).hearingAge =
                if (age <= 0) 0 else age.coerceIn(HearingProfile.MIN_AGE, HearingProfile.MAX_AGE)
            onSoundSettingChanged(context)
        }

        private fun onSoundSettingChanged(context: Context) {
            if (state.value.running) {
                context.startService(intent(context, ACTION_SOUND_CHANGED))
            } else {
                val settings = SettingsStore(context)
                mutableState.update {
                    it.copy(
                        clarity = settings.clarity,
                        hearingAge = settings.hearingAge,
                        totalEqDb = totalEq(settings.eqDb, settings.clarity, settings.hearingAge),
                    )
                }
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

        fun setMode(context: Context, mode: EngineMode) {
            SettingsStore(context).mode = mode
            mutableState.update { it.copy(mode = mode) }
            if (state.value.running) context.startService(intent(context, ACTION_SET_MODE))
        }

        fun setNightMode(context: Context, enabled: Boolean) {
            if (state.value.running) {
                context.startService(intent(context, ACTION_SET_NIGHT).putExtra(EXTRA_NIGHT, enabled))
            } else {
                SettingsStore(context).nightMode = enabled
                mutableState.update { it.copy(nightMode = enabled) }
            }
        }

        /** Arms a sleep timer of [minutes] (0 cancels). Starts the service if it is off. */
        fun setTimer(context: Context, minutes: Int) {
            if (!state.value.running) {
                if (minutes <= 0) return
                start(context)
            }
            context.startService(intent(context, ACTION_SET_TIMER).putExtra(EXTRA_MINUTES, minutes))
        }

        fun setSchedule(context: Context, config: ScheduleConfig) {
            SettingsStore(context).schedule = config
            mutableState.update { it.copy(schedule = config) }
            if (state.value.running) context.startService(intent(context, ACTION_SCHEDULE_CHANGED))
        }

        private fun intent(context: Context, action: String) =
            Intent(context, AudioControlService::class.java).setAction(action)

        fun formatDb(db: Float): String = "%.1f dB".format(db)
    }
}

package it.mc2notte.radio

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.PowerManager
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import kotlin.math.PI
import kotlin.math.cos

class RadioService : MediaSessionService() {

    private var player: ExoPlayer? = null
    private var mediaSession: MediaSession? = null

    private val handler = Handler(Looper.getMainLooper())
    private var wakeLock: PowerManager.WakeLock? = null
    private var wifiLock: WifiManager.WifiLock? = null
    private var connectivityManager: ConnectivityManager? = null
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    private var wantPlaying = false
    private var internalChange = false
    private var reconnectAttempt = 0
    private var timerEndAt = 0L
    private var activePresetMin = 0

    private var lastPositionMs = -1L
    private var stallSeconds = 0

    private val reconnectRunnable = Runnable {
        if (wantPlaying && !isTimerExpired()) {
            connectStream(isRetry = true)
        } else if (isTimerExpired()) {
            onSleepTimerExpired()
        }
    }

    private val tickRunnable = object : Runnable {
        override fun run() {
            // Check real wall-clock sleep timer first
            if (timerEndAt > 0L && System.currentTimeMillis() >= timerEndAt) {
                onSleepTimerExpired()
                return
            }

            // Update fade-out volume
            if (wantPlaying || timerEndAt > 0L) {
                applyVolume()
            }

            // Stall watchdog: if trying to play and no progress for 20s, reconnect
            val p = player
            if (wantPlaying && p != null) {
                val pos = p.currentPosition
                val isAdvancing = p.isPlaying && pos != lastPositionMs
                if (isAdvancing) {
                    lastPositionMs = pos
                    stallSeconds = 0
                } else if (p.playbackState == Player.STATE_BUFFERING || p.playbackState == Player.STATE_READY) {
                    stallSeconds++
                    if (stallSeconds >= 20) {
                        stallSeconds = 0
                        scheduleReconnect(immediate = true)
                    }
                }
            } else {
                stallSeconds = 0
            }

            if (wantPlaying || timerEndAt > 0L) {
                handler.postDelayed(this, 1000L)
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        activeInstance = this

        val audioAttrs = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
            .build()

        val exo = ExoPlayer.Builder(this)
            .setAudioAttributes(audioAttrs, true)
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        exo.addListener(playerListener)
        player = exo

        mediaSession = MediaSession.Builder(this, exo).build()

        registerNetworkCallback()

        // Initialize visible state with persisted volume
        val baseVol = Prefs.getBaseVolume(this)
        RadioState.update {
            it.copy(
                effectiveVolume = baseVol,
                timerEndAt = timerEndAt,
                activePresetMin = activePresetMin
            )
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? {
        return mediaSession
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_PLAY -> startPlayback()
            ACTION_STOP -> stopPlayback(PlaybackStatus.IDLE, "In pausa")
            ACTION_UPDATE_VOLUME -> applyVolume()
            ACTION_SET_TIMER -> {
                val mins = intent.getIntExtra(EXTRA_MINUTES, 0)
                if (mins > 0) setSleepTimer(mins) else cancelSleepTimer()
            }
            ACTION_ADD_TIME -> {
                val extra = intent.getIntExtra(EXTRA_MINUTES, 15)
                addSleepTimerMinutes(extra)
            }
            ACTION_CANCEL_TIMER -> cancelSleepTimer()
            ACTION_RELOAD_STREAM -> {
                if (wantPlaying) {
                    reconnectAttempt = 0
                    connectStream(isRetry = false)
                }
            }
        }
        return super.onStartCommand(intent, flags, startId)
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        // Keep playing when user swipes app from Recents while falling asleep!
        if (!wantPlaying) {
            stopSelf()
        }
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        cancelAlarm()
        unregisterNetworkCallback()
        releaseLocks()
        mediaSession?.run {
            player.release()
            release()
        }
        mediaSession = null
        player = null
        if (activeInstance === this) {
            activeInstance = null
        }
        super.onDestroy()
    }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (!wantPlaying) return
            when (playbackState) {
                Player.STATE_READY -> {
                    reconnectAttempt = 0
                    stallSeconds = 0
                    handler.removeCallbacks(reconnectRunnable)
                    applyVolume()
                    RadioState.update {
                        it.copy(
                            wantPlaying = true,
                            status = PlaybackStatus.PLAYING,
                            statusText = "In onda"
                        )
                    }
                }
                Player.STATE_BUFFERING -> {
                    RadioState.update {
                        it.copy(
                            wantPlaying = true,
                            status = PlaybackStatus.CONNECTING,
                            statusText = "Buffering..."
                        )
                    }
                }
                Player.STATE_ENDED -> {
                    scheduleReconnect(immediate = false)
                }
                Player.STATE_IDLE -> {
                    // Handled by error / stop logic
                }
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (internalChange) return
            // User paused via notification / lockscreen / unplugged headphones
            if (!playWhenReady && wantPlaying) {
                val userStopped =
                    reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_BECOMING_NOISY
                if (userStopped) {
                    stopPlayback(PlaybackStatus.IDLE, "In pausa")
                }
            } else if (playWhenReady && !wantPlaying) {
                // User pressed Play from notification / lockscreen
                startPlayback()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            if (!wantPlaying) return
            scheduleReconnect(immediate = false)
        }
    }

    private fun startPlayback() {
        if (isTimerExpired()) {
            cancelSleepTimer()
        }
        wantPlaying = true
        reconnectAttempt = 0
        stallSeconds = 0
        lastPositionMs = -1L
        handler.removeCallbacks(reconnectRunnable)
        acquireLocks()
        connectStream(isRetry = false)
        startTicker()
    }

    private fun connectStream(isRetry: Boolean) {
        val exo = player ?: return
        if (!wantPlaying) return

        val url = Prefs.getStreamUrl(this)
        val statusText = if (isRetry && reconnectAttempt > 0) {
            "Riconnessione ($reconnectAttempt)..."
        } else {
            "Connessione..."
        }
        RadioState.update {
            it.copy(
                wantPlaying = true,
                status = if (isRetry) PlaybackStatus.RECONNECTING else PlaybackStatus.CONNECTING,
                statusText = statusText
            )
        }

        val mediaItem = MediaItem.Builder()
            .setUri(url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("MC2 Gipsy Lounge")
                    .setArtist("Radio Monte Carlo 2")
                    .setAlbumTitle("MC2 Notte")
                    .build()
            )
            .build()

        internalChange = true
        try {
            applyVolume()
            exo.setMediaItem(mediaItem)
            exo.prepare()
            exo.playWhenReady = true
        } finally {
            internalChange = false
        }
    }

    private fun stopPlayback(status: PlaybackStatus, statusText: String) {
        wantPlaying = false
        reconnectAttempt = 0
        stallSeconds = 0
        handler.removeCallbacks(reconnectRunnable)
        releaseLocks()

        val exo = player
        if (exo != null) {
            internalChange = true
            try {
                exo.playWhenReady = false
                exo.stop()
                exo.clearMediaItems()
                // Restore base volume for next session
                exo.volume = Prefs.getBaseVolume(this)
            } finally {
                internalChange = false
            }
        }

        if (timerEndAt == 0L) {
            handler.removeCallbacks(tickRunnable)
        }

        RadioState.update {
            it.copy(
                wantPlaying = false,
                status = status,
                statusText = statusText,
                fading = false,
                effectiveVolume = Prefs.getBaseVolume(this)
            )
        }
    }

    private fun scheduleReconnect(immediate: Boolean) {
        if (!wantPlaying) return
        if (isTimerExpired()) {
            onSleepTimerExpired()
            return
        }
        if (!Prefs.isAutoReconnect(this)) {
            RadioState.update {
                it.copy(
                    wantPlaying = true,
                    status = PlaybackStatus.ERROR,
                    statusText = "Segnale perso"
                )
            }
            return
        }

        handler.removeCallbacks(reconnectRunnable)
        reconnectAttempt++
        val delays = longArrayOf(3000L, 5000L, 8000L, 12000L, 15000L)
        val delayMs = if (immediate) {
            600L
        } else {
            delays[(reconnectAttempt - 1).coerceAtMost(delays.lastIndex)]
        }

        val secs = ((delayMs + 999L) / 1000L).toInt()
        RadioState.update {
            it.copy(
                wantPlaying = true,
                status = PlaybackStatus.RECONNECTING,
                statusText = "Riconnessione tra ${secs}s..."
            )
        }
        handler.postDelayed(reconnectRunnable, delayMs)
    }

    private fun setSleepTimer(minutes: Int) {
        activePresetMin = minutes
        timerEndAt = System.currentTimeMillis() + minutes * 60_000L
        scheduleAlarm(timerEndAt)
        startTicker()
        applyVolume()
        RadioState.update {
            it.copy(
                timerEndAt = timerEndAt,
                activePresetMin = activePresetMin
            )
        }
    }

    private fun addSleepTimerMinutes(extraMinutes: Int) {
        if (timerEndAt <= 0L) {
            setSleepTimer(extraMinutes)
            return
        }
        timerEndAt += extraMinutes * 60_000L
        activePresetMin = 0
        scheduleAlarm(timerEndAt)
        startTicker()
        applyVolume()
        RadioState.update {
            it.copy(
                timerEndAt = timerEndAt,
                activePresetMin = 0
            )
        }
    }

    private fun cancelSleepTimer() {
        timerEndAt = 0L
        activePresetMin = 0
        cancelAlarm()
        if (!wantPlaying) {
            handler.removeCallbacks(tickRunnable)
        }
        applyVolume()
        RadioState.update {
            it.copy(
                timerEndAt = 0L,
                activePresetMin = 0,
                fading = false
            )
        }
    }

    fun onSleepTimerExpired() {
        handler.post {
            timerEndAt = 0L
            activePresetMin = 0
            cancelAlarm()
            stopPlayback(PlaybackStatus.TIMER_STOPPED, "Spento dal timer")
            RadioState.update {
                it.copy(
                    wantPlaying = false,
                    status = PlaybackStatus.TIMER_STOPPED,
                    statusText = "Spento dal timer",
                    timerEndAt = 0L,
                    activePresetMin = 0,
                    fading = false
                )
            }
        }
    }

    private fun isTimerExpired(): Boolean =
        timerEndAt > 0L && System.currentTimeMillis() >= timerEndAt

    private fun startTicker() {
        handler.removeCallbacks(tickRunnable)
        handler.post(tickRunnable)
    }

    private fun applyVolume() {
        val baseVol = Prefs.getBaseVolume(this)
        val fadeMin = Prefs.getFadeMinutes(this)
        val now = System.currentTimeMillis()
        var factor = 1f
        var fading = false

        if (timerEndAt > 0L && fadeMin > 0 && wantPlaying) {
            val remMs = (timerEndAt - now).coerceAtLeast(0L)
            val fadeMs = fadeMin * 60_000L
            if (remMs < fadeMs) {
                fading = true
                val x = remMs.toDouble() / fadeMs.toDouble()
                // Smooth cosine fade-out curve
                factor = (0.5 - 0.5 * cos(x * PI)).toFloat()
            }
        }

        val eff = (baseVol * factor).coerceIn(0f, 1f)
        player?.volume = eff
        RadioState.update {
            it.copy(
                effectiveVolume = eff,
                fading = fading
            )
        }
    }

    private fun alarmPendingIntent(): PendingIntent {
        val intent = Intent(this, SleepTimerReceiver::class.java).apply {
            action = SleepTimerReceiver.ACTION_TIMER_EXPIRED
        }
        return PendingIntent.getBroadcast(
            this,
            1001,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
    }

    private fun scheduleAlarm(triggerAtMs: Long) {
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = alarmPendingIntent()
        val canExact = Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()
        try {
            if (canExact) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
            }
        } catch (_: SecurityException) {
            am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, triggerAtMs, pi)
        }
    }

    private fun cancelAlarm() {
        val am = getSystemService(Context.ALARM_SERVICE) as AlarmManager
        am.cancel(alarmPendingIntent())
    }

    private fun acquireLocks() {
        try {
            if (wakeLock == null) {
                val pm = getSystemService(Context.POWER_SERVICE) as PowerManager
                wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "MC2Notte::RadioWakeLock")
                    .apply { setReferenceCounted(false) }
            }
            // Safety cap of 6 hours; renewed on every Play
            wakeLock?.acquire(6 * 60 * 60 * 1000L)
        } catch (_: Exception) {}

        try {
            if (wifiLock == null) {
                val wm = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
                @Suppress("DEPRECATION")
                val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    WifiManager.WIFI_MODE_FULL_LOW_LATENCY
                } else {
                    WifiManager.WIFI_MODE_FULL_HIGH_PERF
                }
                wifiLock = wm.createWifiLock(mode, "MC2Notte::WifiLock")
                    .apply { setReferenceCounted(false) }
            }
            wifiLock?.acquire()
        } catch (_: Exception) {}
    }

    private fun releaseLocks() {
        try {
            if (wakeLock?.isHeld == true) wakeLock?.release()
        } catch (_: Exception) {}
        try {
            if (wifiLock?.isHeld == true) wifiLock?.release()
        } catch (_: Exception) {}
    }

    private fun registerNetworkCallback() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
            connectivityManager = cm
            val req = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()
            val cb = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    handler.post {
                        if (wantPlaying) {
                            if (isTimerExpired()) {
                                onSleepTimerExpired()
                            } else {
                                val st = player?.playbackState
                                if (st == Player.STATE_IDLE || st == Player.STATE_ENDED ||
                                    RadioState.current.status == PlaybackStatus.RECONNECTING ||
                                    RadioState.current.status == PlaybackStatus.ERROR
                                ) {
                                    scheduleReconnect(immediate = true)
                                }
                            }
                        }
                    }
                }
            }
            networkCallback = cb
            cm.registerNetworkCallback(req, cb)
        } catch (_: Exception) {}
    }

    private fun unregisterNetworkCallback() {
        try {
            val cb = networkCallback ?: return
            connectivityManager?.unregisterNetworkCallback(cb)
            networkCallback = null
        } catch (_: Exception) {}
    }

    companion object {
        @Volatile
        var activeInstance: RadioService? = null

        const val ACTION_PLAY = "it.mc2notte.radio.ACTION_PLAY"
        const val ACTION_STOP = "it.mc2notte.radio.ACTION_STOP"
        const val ACTION_UPDATE_VOLUME = "it.mc2notte.radio.ACTION_UPDATE_VOLUME"
        const val ACTION_SET_TIMER = "it.mc2notte.radio.ACTION_SET_TIMER"
        const val ACTION_ADD_TIME = "it.mc2notte.radio.ACTION_ADD_TIME"
        const val ACTION_CANCEL_TIMER = "it.mc2notte.radio.ACTION_CANCEL_TIMER"
        const val ACTION_RELOAD_STREAM = "it.mc2notte.radio.ACTION_RELOAD_STREAM"
        const val EXTRA_MINUTES = "extra_minutes"
    }
}

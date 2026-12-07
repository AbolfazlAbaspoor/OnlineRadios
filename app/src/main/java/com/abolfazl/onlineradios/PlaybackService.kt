package com.abolfazl.onlineradios

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Plays the radio in the background (screen off, other apps in front).
 * ExoPlayer connects on its own threads, so nothing here can freeze the app.
 * Everything that can be changed in the settings is read from the saved settings.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private lateinit var prefs: SharedPreferences
    private val handler = Handler(Looper.getMainLooper())
    private var failures = 0

    private val audioAttributes = AudioAttributes.Builder()
        .setUsage(C.USAGE_MEDIA)
        .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
        .build()

    private val retryRunnable = Runnable {
        // Do nothing if the user pressed stop meanwhile.
        if (player.playWhenReady) {
            player.seekToDefaultPosition()
            player.prepare()
            player.play()
        }
    }

    private val sleepRunnable = Runnable {
        prefs.edit().putLong(Prefs.SLEEP_DEADLINE, 0L).apply()
        player.pause()
        player.stop()
    }

    override fun onCreate() {
        super.onCreate()
        prefs = Prefs.of(this)

        val timeoutMs = (prefs.getString(Prefs.CONNECT_TIMEOUT, "10")?.toIntOrNull() ?: 10) * 1000
        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(timeoutMs)
            .setReadTimeoutMs(timeoutMs)

        // These two only take effect when the service starts (after "Stop and quit").
        val loadControl = when (prefs.getString(Prefs.BUFFER_MODE, "normal")) {
            "low" -> DefaultLoadControl.Builder()
                .setBufferDurationsMs(3_000, 10_000, 1_000, 2_000).build()
            "large" -> DefaultLoadControl.Builder()
                .setBufferDurationsMs(30_000, 60_000, 5_000, 10_000).build()
            else -> DefaultLoadControl.Builder().build()
        }

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(DefaultDataSource.Factory(this, httpFactory))
            )
            .setLoadControl(loadControl)
            .setAudioAttributes(audioAttributes, prefs.getBoolean(Prefs.AUDIO_FOCUS, true))
            .setHandleAudioBecomingNoisy(prefs.getBoolean(Prefs.PAUSE_ON_NOISY, true))
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()

        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                scheduleRetry()
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                when (playbackState) {
                    Player.STATE_READY -> {
                        failures = 0
                        handler.removeCallbacks(retryRunnable)
                    }
                    Player.STATE_ENDED -> {
                        // A live radio should never end, so the server closed the connection.
                        if (player.duration == C.TIME_UNSET || player.isCurrentMediaItemLive) {
                            scheduleRetry()
                        }
                    }
                }
            }

            override fun onTimelineChanged(timeline: Timeline, reason: Int) {
                // The user picked a new channel: forget old retries.
                if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) {
                    handler.removeCallbacks(retryRunnable)
                    failures = 0
                }
            }
        })

        // Tapping the notification opens the app.
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaSession.Builder(this, player).setSessionActivity(openApp).build()

        applyVolume()
        prefs.registerOnSharedPreferenceChangeListener(this)
        scheduleSleep()
    }

    // Settings that can change while the radio is playing.
    override fun onSharedPreferenceChanged(sharedPreferences: SharedPreferences?, key: String?) {
        when (key) {
            Prefs.AUDIO_FOCUS ->
                player.setAudioAttributes(audioAttributes, prefs.getBoolean(Prefs.AUDIO_FOCUS, true))
            Prefs.PAUSE_ON_NOISY ->
                player.setHandleAudioBecomingNoisy(prefs.getBoolean(Prefs.PAUSE_ON_NOISY, true))
            Prefs.SLEEP_DEADLINE -> scheduleSleep()
            Prefs.VOLUME_MODE, Prefs.APP_VOLUME -> applyVolume()
        }
    }

    /** "App volume" mode: the radio has its own volume. Otherwise it follows the phone's media volume. */
    private fun applyVolume() {
        player.volume = if (prefs.getString(Prefs.VOLUME_MODE, "system") == "app") {
            prefs.getInt(Prefs.APP_VOLUME, 100).coerceIn(0, 100) / 100f
        } else {
            1f
        }
    }

    private fun scheduleRetry() {
        handler.removeCallbacks(retryRunnable)
        if (!prefs.getBoolean(Prefs.AUTO_RECONNECT, true)) return

        val first = (prefs.getString(Prefs.RETRY_FIRST_DELAY, "1")?.toLongOrNull() ?: 1L) * 1000L
        val longest = (prefs.getString(Prefs.RETRY_MAX_DELAY, "30")?.toLongOrNull() ?: 30L) * 1000L
        // first, 2x, 4x, 8x ... but never more than the longest wait.
        val delay = minOf(first shl minOf(failures, 5), longest)
        failures++
        handler.postDelayed(retryRunnable, delay)
    }

    private fun scheduleSleep() {
        handler.removeCallbacks(sleepRunnable)
        val deadline = prefs.getLong(Prefs.SLEEP_DEADLINE, 0L)
        if (deadline <= 0L) return
        val remaining = deadline - System.currentTimeMillis()
        if (remaining <= 0L) {
            prefs.edit().putLong(Prefs.SLEEP_DEADLINE, 0L).apply()
        } else {
            handler.postDelayed(sleepRunnable, remaining)
        }
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        handler.removeCallbacks(retryRunnable)
        handler.removeCallbacks(sleepRunnable)
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }
}

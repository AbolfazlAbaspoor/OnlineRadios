package com.abolfazl.onlineradios

import android.app.PendingIntent
import android.content.Intent
import android.content.SharedPreferences
import android.media.audiofx.BassBoost
import android.media.audiofx.Equalizer
import android.media.audiofx.LoudnessEnhancer
import android.media.audiofx.Virtualizer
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
import org.json.JSONArray
import org.json.JSONObject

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

    // Sound effects that work on the radio's audio session.
    private var equalizer: Equalizer? = null
    private var bassBoost: BassBoost? = null
    private var virtualizer: Virtualizer? = null
    private var loudness: LoudnessEnhancer? = null

    private var fadeStep = 0

    // Lowers the volume in small steps (about ten seconds), then stops the radio.
    private val fadeRunnable = object : Runnable {
        override fun run() {
            fadeStep++
            if (fadeStep >= FADE_STEPS) {
                fadeStep = 0
                player.pause()
                player.stop()
                applyVolume()
                return
            }
            player.volume = baseVolume() * (1f - fadeStep / FADE_STEPS.toFloat())
            handler.postDelayed(this, FADE_STEP_MS)
        }
    }

    private val sleepRunnable = Runnable {
        prefs.edit().putLong(Prefs.SLEEP_DEADLINE, 0L).apply()
        if (prefs.getBoolean(Prefs.SLEEP_FADE, true) && player.isPlaying) {
            fadeStep = 0
            handler.post(fadeRunnable)
        } else {
            player.pause()
            player.stop()
        }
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

        player.addListener(object : Player.Listener {
            override fun onAudioSessionIdChanged(audioSessionId: Int) {
                setupEffects(audioSessionId)
            }
        })
        setupEffects(player.audioSessionId)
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
            Prefs.EQ_ENABLED, Prefs.EQ_PRESET, Prefs.EQ_LEVELS,
            Prefs.BASS, Prefs.SURROUND, Prefs.LOUDNESS -> applyEffects()
        }
    }

    private fun baseVolume(): Float =
        if (prefs.getString(Prefs.VOLUME_MODE, "system") == "app") {
            prefs.getInt(Prefs.APP_VOLUME, 100).coerceIn(0, 100) / 100f
        } else {
            1f
        }

    /** "App volume" mode: the radio has its own volume. Otherwise it follows the phone's media volume. */
    private fun applyVolume() {
        player.volume = baseVolume()
    }

    // ------------------------------------------------------------ Sound effects

    private fun setupEffects(sessionId: Int) {
        releaseEffects()
        if (sessionId == C.AUDIO_SESSION_ID_UNSET || sessionId == 0) return
        // Not every phone supports every effect, so each one is tried on its own.
        try {
            equalizer = Equalizer(0, sessionId).also { publishEqualizerInfo(it) }
        } catch (e: Exception) {
            equalizer = null
        }
        try { bassBoost = BassBoost(0, sessionId) } catch (e: Exception) { bassBoost = null }
        try { virtualizer = Virtualizer(0, sessionId) } catch (e: Exception) { virtualizer = null }
        try { loudness = LoudnessEnhancer(sessionId) } catch (e: Exception) { loudness = null }
        applyEffects()
    }

    private fun releaseEffects() {
        try { equalizer?.release() } catch (e: Exception) { }
        try { bassBoost?.release() } catch (e: Exception) { }
        try { virtualizer?.release() } catch (e: Exception) { }
        try { loudness?.release() } catch (e: Exception) { }
        equalizer = null
        bassBoost = null
        virtualizer = null
        loudness = null
    }

    /** Tells the Equalizer screen what this phone offers (bands, range, presets). */
    private fun publishEqualizerInfo(eq: Equalizer) {
        val freqs = JSONArray()
        for (band in 0 until eq.numberOfBands) freqs.put(eq.getCenterFreq(band.toShort()) / 1000)
        val presets = JSONArray()
        for (i in 0 until eq.numberOfPresets) presets.put(eq.getPresetName(i.toShort()))
        val range = eq.bandLevelRange
        val info = JSONObject()
            .put("bands", eq.numberOfBands.toInt())
            .put("min", range[0].toInt())
            .put("max", range[1].toInt())
            .put("freqs", freqs)
            .put("presets", presets)
            .toString()
        if (prefs.getString(Prefs.EQ_CAPS, null) != info) {
            prefs.edit().putString(Prefs.EQ_CAPS, info).apply()
        }
    }

    private fun applyEffects() {
        try {
            equalizer?.let { eq ->
                val on = prefs.getBoolean(Prefs.EQ_ENABLED, false)
                if (on) {
                    val preset = prefs.getInt(Prefs.EQ_PRESET, -1)
                    if (preset >= 0 && preset < eq.numberOfPresets) {
                        eq.usePreset(preset.toShort())
                    } else {
                        val levels = prefs.getString(Prefs.EQ_LEVELS, "").orEmpty()
                            .split(",").mapNotNull { it.trim().toIntOrNull() }
                        val range = eq.bandLevelRange
                        for (band in 0 until eq.numberOfBands) {
                            val level = (levels.getOrNull(band) ?: 0).coerceIn(range[0].toInt(), range[1].toInt())
                            eq.setBandLevel(band.toShort(), level.toShort())
                        }
                    }
                }
                eq.enabled = on
            }
        } catch (e: Exception) { }

        try {
            bassBoost?.let {
                val value = prefs.getInt(Prefs.BASS, 0).coerceIn(0, 100)
                if (it.strengthSupported) it.setStrength((value * 10).toShort())
                it.enabled = value > 0
            }
        } catch (e: Exception) { }

        try {
            virtualizer?.let {
                val value = prefs.getInt(Prefs.SURROUND, 0).coerceIn(0, 100)
                if (it.strengthSupported) it.setStrength((value * 10).toShort())
                it.enabled = value > 0
            }
        } catch (e: Exception) { }

        try {
            loudness?.let {
                val gain = prefs.getInt(Prefs.LOUDNESS, 0).coerceIn(0, 12)
                it.setTargetGain(gain * 100)
                it.enabled = gain > 0
            }
        } catch (e: Exception) { }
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
        // A new timer (or turning it off) cancels a fade that is running.
        if (fadeStep > 0) {
            handler.removeCallbacks(fadeRunnable)
            fadeStep = 0
            applyVolume()
        }
        val deadline = prefs.getLong(Prefs.SLEEP_DEADLINE, 0L)
        if (deadline <= 0L) return
        val remaining = deadline - System.currentTimeMillis()
        if (remaining <= 0L) {
            prefs.edit().putLong(Prefs.SLEEP_DEADLINE, 0L).apply()
        } else {
            handler.postDelayed(sleepRunnable, remaining)
        }
    }

    companion object {
        private const val FADE_STEPS = 20
        private const val FADE_STEP_MS = 500L
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        handler.removeCallbacks(retryRunnable)
        handler.removeCallbacks(sleepRunnable)
        handler.removeCallbacks(fadeRunnable)
        releaseEffects()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }
}

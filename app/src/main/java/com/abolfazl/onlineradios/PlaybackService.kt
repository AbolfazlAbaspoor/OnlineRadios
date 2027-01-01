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
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import org.json.JSONArray
import org.json.JSONObject

/**
 * Plays the radio in the background (screen off, other apps in front).
 * ExoPlayer connects on its own threads, so nothing here can freeze the app.
 * Everything that can be changed in the settings is read from the saved settings.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaLibraryService(), SharedPreferences.OnSharedPreferenceChangeListener {

    private var session: MediaLibrarySession? = null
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
            .setSeekBackIncrementMs((prefs.getString(Prefs.SKIP_SECONDS, "10")?.toLongOrNull() ?: 10L) * 1000)
            .setSeekForwardIncrementMs((prefs.getString(Prefs.SKIP_SECONDS, "10")?.toLongOrNull() ?: 10L) * 1000)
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
        session = MediaLibrarySession.Builder(this, player, libraryCallback).setSessionActivity(openApp).build()

        // Remembers what is playing, to start it again after an update. Only the user's own stop clears it.
        player.addListener(object : Player.Listener {
            private fun remember() {
                val item = player.currentMediaItem ?: return
                val url = item.mediaId
                if (!url.startsWith("http")) return
                ResumeState.set(this@PlaybackService, true, item.mediaMetadata.title?.toString().orEmpty(), url)
            }

            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                if (playWhenReady) remember()
                else if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST) ResumeState.set(this@PlaybackService, false)
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                lastSpokenSong = ""
                if (player.playWhenReady) remember()
            }

            override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) {
                logSong(mediaMetadata.title?.toString())
                speakSong(mediaMetadata.title?.toString())
            }
        })

        // An audio file (a podcast episode, say) continues where it stopped the last time.
        player.addListener(object : Player.Listener {
            private var restoredFor = ""

            private fun isFile(): Boolean = player.duration > 0 && !player.isCurrentMediaItemLive

            override fun onIsPlayingChanged(isPlaying: Boolean) {
                val url = player.currentMediaItem?.mediaId ?: return
                if (isPlaying || !url.startsWith("http") || !isFile()) return
                val pos = player.currentPosition
                // Near the end the episode counts as finished.
                RadioMemory.rememberPosition(this@PlaybackService, url, if (pos >= player.duration - 10_000) 0 else pos)
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                if (playbackState != Player.STATE_READY) return
                val url = player.currentMediaItem?.mediaId ?: return
                if (url == restoredFor || !isFile() || !player.isCurrentMediaItemSeekable) return
                restoredFor = url
                val saved = RadioMemory.position(this@PlaybackService, url)
                if (saved > 5000 && saved < player.duration - 10_000) player.seekTo(saved)
            }

            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) {
                restoredFor = ""
            }
        })

        // Keeps the home screen widget in step with the radio.
        player.addListener(object : Player.Listener {
            override fun onIsPlayingChanged(isPlaying: Boolean) = updateWidget()
            override fun onPlaybackStateChanged(playbackState: Int) = updateWidget()
            override fun onMediaItemTransition(mediaItem: androidx.media3.common.MediaItem?, reason: Int) = updateWidget()
        })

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

    // ------------------------------------------------------------ Song titles read aloud

    private var tts: android.speech.tts.TextToSpeech? = null
    private var ttsReady = false
    private var ttsPending: String? = null
    private var lastSpokenSong = ""

    /** Writes every new song title in the list of songs heard, also when the screen is off. */
    private fun logSong(song: String?) {
        val channel = player.currentMediaItem?.mediaMetadata?.title?.toString().orEmpty()
        if (song.isNullOrBlank() || song == channel) return
        SongLogStore.record(this, song, channel.ifEmpty { S.t(R.string.m_default_radio_name) })
    }

    @Suppress("DEPRECATION")
    private fun speakSong(song: String?) {
        if (!prefs.getBoolean(Prefs.SONG_VOICE, true)) return
        val channel = player.currentMediaItem?.mediaMetadata?.title?.toString()
        if (song.isNullOrBlank() || song == channel || song == lastSpokenSong) return
        lastSpokenSong = song
        val text = S.t(R.string.m_now_playing, song)
        if (tts == null) {
            tts = android.speech.tts.TextToSpeech(this) { status ->
                if (status != android.speech.tts.TextToSpeech.SUCCESS) return@TextToSpeech
                val engine = tts ?: return@TextToSpeech
                val wanted = if (S.isPersian()) java.util.Locale("fa") else java.util.Locale.getDefault()
                val result = engine.setLanguage(wanted)
                if (result == android.speech.tts.TextToSpeech.LANG_MISSING_DATA ||
                    result == android.speech.tts.TextToSpeech.LANG_NOT_SUPPORTED) {
                    engine.setLanguage(java.util.Locale.getDefault())
                }
                engine.setAudioAttributes(
                    android.media.AudioAttributes.Builder()
                        .setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                        .build()
                )
                engine.setOnUtteranceProgressListener(object : android.speech.tts.UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) {}
                    override fun onDone(utteranceId: String?) = giveBackFocus()
                    override fun onError(utteranceId: String?) = giveBackFocus()
                })
                ttsReady = true
                ttsPending?.let {
                    ttsPending = null
                    speakNow(it)
                }
            }
        }
        if (ttsReady) speakNow(text) else ttsPending = text
    }

    private val focusListener = android.media.AudioManager.OnAudioFocusChangeListener { }

    @Suppress("DEPRECATION")
    private fun speakNow(text: String) {
        // The radio gets quieter while the title is spoken.
        val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        audio.requestAudioFocus(focusListener, android.media.AudioManager.STREAM_MUSIC, android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK)
        tts?.speak(text, android.speech.tts.TextToSpeech.QUEUE_FLUSH, null, "song")
    }

    @Suppress("DEPRECATION")
    private fun giveBackFocus() {
        val audio = getSystemService(AUDIO_SERVICE) as android.media.AudioManager
        audio.abandonAudioFocus(focusListener)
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

    /**
     * The radio alarm starts the service with ACTION_ALARM_PLAY. A foreground notification is shown at once,
     * because Android gives a started foreground service only a few seconds to do so.
     */
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val result = super.onStartCommand(intent, flags, startId)
        if (intent?.action == ACTION_ALARM_PLAY) {
            val url = intent.getStringExtra(EXTRA_URL)
            val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifEmpty { S.t(R.string.pl_default_radio) }
            if (url != null) {
                startAlarmPlayback(name, url)
                val minutes = intent.getIntExtra(EXTRA_STOP_AFTER, 0)
                handler.removeCallbacks(alarmStopRunnable)
                if (minutes > 0) handler.postDelayed(alarmStopRunnable, minutes * 60_000L)
            }
        } else if (intent?.action == ACTION_RECORD_SCHEDULED) {
            val url = intent.getStringExtra(EXTRA_URL)
            val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifEmpty { S.t(R.string.pl_default_radio) }
            if (url != null) {
                startScheduledRecording(name, url, intent.getIntExtra(EXTRA_STOP_AFTER, 30).coerceAtLeast(1))
            } else {
                stopSelf()
            }
        } else if (intent?.action == ACTION_BT_PLAY) {
            val url = intent.getStringExtra(EXTRA_URL)
            val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifEmpty { S.t(R.string.pl_default_radio) }
            // A radio that is already playing is left alone.
            if (url != null && !player.isPlaying && player.playbackState != Player.STATE_BUFFERING) {
                startAlarmPlayback(name, url, getString(R.string.app_name))
            }
        } else if (intent?.action == ACTION_RESUME) {
            val url = intent.getStringExtra(EXTRA_URL)
            val name = intent.getStringExtra(EXTRA_NAME).orEmpty().ifEmpty { S.t(R.string.pl_default_radio) }
            if (url != null) startAlarmPlayback(name, url, getString(R.string.app_name))
        } else if (intent?.action == RadioWidget.ACTION_COMMAND) {
            widgetCommand(intent.getStringExtra(RadioWidget.EXTRA_COMMAND).orEmpty())
        }
        return result
    }

    // ------------------------------------------------------------ Scheduled recording

    private fun noteChannel() {
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
            manager.createNotificationChannel(
                android.app.NotificationChannel(ALARM_CHANNEL, S.t(R.string.pl_alarm_notif), android.app.NotificationManager.IMPORTANCE_HIGH)
            )
        }
    }

    private fun note(text: String, ongoing: Boolean): android.app.Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return androidx.core.app.NotificationCompat.Builder(this, ALARM_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(ongoing)
            .setAutoCancel(!ongoing)
            .build()
    }

    private fun postNote(text: String) {
        try {
            val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
            manager.notify(RECORD_RESULT_ID, note(text, false))
        } catch (e: Exception) {
        }
    }

    private fun finishRecordingService() {
        val idle = !player.isPlaying && player.playbackState != Player.STATE_BUFFERING
        if (idle) {
            try {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } catch (e: Exception) {
            }
            stopSelf()
        }
    }

    /** A recording set in the alarm clock. A foreground notice is shown at once, then the recording starts. */
    private fun startScheduledRecording(name: String, url: String, minutes: Int) {
        noteChannel()
        try {
            val notice = note(S.t(R.string.sr_notif_recording, name), true)
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                startForeground(RECORD_NOTIFICATION_ID, notice, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(RECORD_NOTIFICATION_ID, notice)
            }
        } catch (e: Exception) {
            // Without the notice Android may stop the recording; it is still tried.
        }
        if (Recorder.isRecording()) {
            finishRecordingService()
            return
        }
        val problem = Recorder.start(this, name, url, minutes) { session ->
            val file = Recorder.fileOf(this, session)
            if (file != null) {
                postNote(S.t(R.string.sr_notif_saved, file.name))
            } else {
                val reason = if (session.error != 0) S.t(session.error) else S.t(R.string.r_err_connect)
                postNote(S.t(R.string.sr_notif_failed, reason))
            }
            finishRecordingService()
        }
        if (problem != 0) {
            postNote(S.t(R.string.sr_notif_failed, S.t(problem)))
            finishRecordingService()
        }
    }

    // Ends an alarm that was set to stop by itself.
    private val alarmStopRunnable = Runnable {
        player.pause()
        player.stop()
    }

    private fun updateWidget() {
        val state = when {
            player.isPlaying -> "playing"
            player.playbackState == Player.STATE_BUFFERING -> "connecting"
            else -> "stopped"
        }
        val name = player.currentMediaItem?.mediaMetadata?.title?.toString()
        RadioWidget.save(this, name, state)
        try {
            android.service.quicksettings.TileService.requestListeningState(this, android.content.ComponentName(this, RadioTileService::class.java))
        } catch (e: Exception) {
        }
    }

    /** The channels in the order of the home screen list (the chosen languages). */
    private fun widgetChannels(): List<Channel> =
        ChannelStore.filterByLanguage(this, ChannelStore.getChannels(this))

    private fun widgetCommand(command: String) {
        val list = widgetChannels()
        val currentUrl = player.currentMediaItem?.mediaId ?: prefs.getString(Prefs.LAST_CHANNEL_URL, null)
        val index = list.indexOfFirst { it.url == currentUrl }
        val target: Channel? = when (command) {
            "toggle" -> {
                if (player.isPlaying || player.playbackState == Player.STATE_BUFFERING) {
                    player.pause()
                    player.stop()
                    updateWidget()
                    return
                }
                list.getOrNull(index) ?: list.firstOrNull()
            }
            "next" -> if (list.isEmpty()) null else list[(index + 1).mod(list.size)]
            "previous" -> if (list.isEmpty()) null else list[(if (index < 0) 0 else index - 1).mod(list.size)]
            else -> null
        }
        if (target == null) {
            // Nothing to play. A service started in the foreground must not be left without a notification.
            stopSelf()
            return
        }
        prefs.edit().putString(Prefs.LAST_CHANNEL_URL, target.url).apply()
        startAlarmPlayback(target.name, target.url, "Online Radios")
    }

    private fun startAlarmPlayback(name: String, url: String, title: String = S.t(R.string.pl_alarm_notif)) {
        val manager = getSystemService(NOTIFICATION_SERVICE) as android.app.NotificationManager
        if (android.os.Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                android.app.NotificationChannel(ALARM_CHANNEL, S.t(R.string.pl_alarm_notif), android.app.NotificationManager.IMPORTANCE_HIGH)
            )
        }
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = androidx.core.app.NotificationCompat.Builder(this, ALARM_CHANNEL)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText(name)
            .setContentIntent(open)
            .setCategory(androidx.core.app.NotificationCompat.CATEGORY_ALARM)
            .setAutoCancel(true)
            .build()
        try {
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                startForeground(ALARM_NOTIFICATION_ID, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK)
            } else {
                startForeground(ALARM_NOTIFICATION_ID, notification)
            }
        } catch (e: Exception) {
            // The notification could not be shown; the radio is still started below.
        }
        RadioMemory.applyVolume(this, url)
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaId(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build())
            .build()
        // The playlist is opened off the main thread; then the radio starts.
        Thread {
            val real = try { withRealStream(item) } catch (e: Exception) { item }
            handler.post {
                player.setMediaItem(real)
                player.prepare()
                player.play()
            }
        }.start()
        if (prefs.getBoolean(Prefs.HISTORY_ENABLED, false)) HistoryStore.record(this, name, url)
    }

    companion object {
        private const val ROOT_ID = "root"
        private const val FAVORITES_ID = "favorites"
        private const val ALL_ID = "all"
        const val ACTION_ALARM_PLAY = "com.abolfazl.onlineradios.ALARM_PLAY"
        const val ACTION_RESUME = "com.abolfazl.onlineradios.RESUME"
        const val ACTION_RECORD_SCHEDULED = "com.abolfazl.onlineradios.RECORD_SCHEDULED"
        const val ACTION_BT_PLAY = "com.abolfazl.onlineradios.BT_PLAY"
        private const val RECORD_NOTIFICATION_ID = 2002
        private const val RECORD_RESULT_ID = 2003
        const val EXTRA_NAME = "play_name"
        const val EXTRA_URL = "play_url"
        const val EXTRA_STOP_AFTER = "stop_after"
        private const val ALARM_CHANNEL = "radio_alarm"
        private const val ALARM_NOTIFICATION_ID = 2001
        private const val FADE_STEPS = 20
        private const val FADE_STEP_MS = 500L
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    // ------------------------------------------------------------ Android Auto and other media browsers

    private fun folder(id: String, title: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_MIXED)
                    .build()
            )
            .build()

    private fun radioItem(channel: Channel): MediaItem =
        MediaItem.Builder()
            .setMediaId(channel.url)
            .setUri(channel.url)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(channel.name)
                    .setArtist(channel.category.ifEmpty { channel.language })
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                    .build()
            )
            .build()

    /** The item with its real stream address. Keeps the media id, which is the link from the list. */
    private fun withRealStream(item: MediaItem): MediaItem {
        val uri = item.localConfiguration?.uri?.toString() ?: return item
        if (!uri.startsWith("http")) return item
        val real = StreamResolver.resolve(uri)
        val builder = item.buildUpon().setUri(real.url)
        if (real.hls) builder.setMimeType(androidx.media3.common.MimeTypes.APPLICATION_M3U8)
        return builder.build()
    }

    private val libraryCallback = object : MediaLibrarySession.Callback {
        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            Futures.immediateFuture(LibraryResult.ofItem(folder(ROOT_ID, "Online Radios"), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: MediaLibraryService.LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val list: List<MediaItem> = when (parentId) {
                ROOT_ID -> listOf(folder(FAVORITES_ID, S.t(R.string.pl_folder_favorites)), folder(ALL_ID, S.t(R.string.pl_folder_all)))
                FAVORITES_ID -> {
                    val favorites = prefs.getStringSet(Prefs.FAVORITES, emptySet()) ?: emptySet()
                    widgetChannels().filter { it.url in favorites }.map { radioItem(it) }
                }
                ALL_ID -> widgetChannels().map { radioItem(it) }
                else -> emptyList()
            }
            return Futures.immediateFuture(LibraryResult.ofItemList(ImmutableList.copyOf(list), params))
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val channel = ChannelStore.getChannels(this@PlaybackService).firstOrNull { it.url == mediaId }
            return Futures.immediateFuture(
                if (channel != null) LibraryResult.ofItem(radioItem(channel), null)
                else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            )
        }

        // A car or another app sends only the id of the radio; the link is filled in here.
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>
        ): ListenableFuture<MutableList<MediaItem>> {
            val all = ChannelStore.getChannels(this@PlaybackService)
            val prepared = mediaItems.map { item ->
                if (item.localConfiguration != null) item
                else all.firstOrNull { it.url == item.mediaId }?.let { radioItem(it) } ?: item
            }
            // Playlist links (.pls, .m3u, .asx) are opened here, off the main thread, to find the real stream.
            val future = SettableFuture.create<MutableList<MediaItem>>()
            Thread {
                try {
                    future.set(prepared.map { withRealStream(it) }.toMutableList())
                } catch (e: Exception) {
                    future.set(prepared.toMutableList())
                }
            }.start()
            return future
        }
    }

    override fun onDestroy() {
        tts?.shutdown()
        tts = null
        prefs.unregisterOnSharedPreferenceChangeListener(this)
        handler.removeCallbacks(retryRunnable)
        handler.removeCallbacks(sleepRunnable)
        handler.removeCallbacks(fadeRunnable)
        handler.removeCallbacks(alarmStopRunnable)
        releaseEffects()
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }
}

package com.abolfazl.onlineradios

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
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService

/**
 * Plays the radio in the background (screen off, other apps in front).
 * ExoPlayer connects on its own threads, so nothing here can freeze the app.
 * If the stream drops, it reconnects by itself: 1 s, 3 s, 6 s, 12 s, 24 s, then every 30 s.
 */
@OptIn(UnstableApi::class)
class PlaybackService : MediaSessionService() {

    private var session: MediaSession? = null
    private lateinit var player: ExoPlayer
    private val handler = Handler(Looper.getMainLooper())
    private var failures = 0

    private val retryRunnable = Runnable {
        // Do nothing if the user pressed stop meanwhile.
        if (player.playWhenReady) {
            player.seekToDefaultPosition()
            player.prepare()
            player.play()
        }
    }

    override fun onCreate() {
        super.onCreate()

        val httpFactory = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(10_000)
            .setReadTimeoutMs(10_000)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(
                DefaultMediaSourceFactory(this)
                    .setDataSourceFactory(DefaultDataSource.Factory(this, httpFactory))
            )
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(),
                true
            )
            .setHandleAudioBecomingNoisy(true)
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

        session = MediaSession.Builder(this, player).build()
    }

    private fun scheduleRetry() {
        handler.removeCallbacks(retryRunnable)
        val delay: Long = if (failures == 0) {
            1_000L
        } else {
            minOf(RETRY_FIRST_DELAY_MS shl minOf(failures - 1, 4), RETRY_MAX_DELAY_MS)
        }
        failures++
        handler.postDelayed(retryRunnable, delay)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onDestroy() {
        handler.removeCallbacks(retryRunnable)
        session?.release()
        session = null
        player.release()
        super.onDestroy()
    }

    companion object {
        private const val RETRY_FIRST_DELAY_MS = 3_000L
        private const val RETRY_MAX_DELAY_MS = 30_000L
    }
}

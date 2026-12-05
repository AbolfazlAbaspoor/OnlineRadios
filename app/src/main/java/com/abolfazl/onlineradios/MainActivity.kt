package com.abolfazl.onlineradios

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture

class MainActivity : AppCompatActivity() {

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private lateinit var statusText: TextView
    private lateinit var channelList: LinearLayout
    private lateinit var volumeBar: SeekBar
    private lateinit var stopPlayButton: Button
    private lateinit var audioManager: AudioManager
    private val channelButtons = mutableListOf<Button>()

    private var currentName = ""
    private var currentUrl = ""

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) = refreshStatus()
        override fun onIsPlayingChanged(isPlaying: Boolean) = refreshStatus()
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refreshStatus()
        override fun onPlayerError(error: PlaybackException) = refreshStatus()
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = refreshStatus()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        statusText = findViewById(R.id.statusText)
        channelList = findViewById(R.id.channelList)
        volumeBar = findViewById(R.id.volumeBar)
        stopPlayButton = findViewById(R.id.stopPlayButton)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        // TalkBack can jump between headings quickly.
        ViewCompat.setAccessibilityHeading(findViewById(R.id.channelsHeading), true)
        ViewCompat.setAccessibilityHeading(findViewById(R.id.controlsHeading), true)

        buildChannelButtons()
        setupVolume()

        stopPlayButton.setOnClickListener { toggleStopPlay() }
        findViewById<Button>(R.id.reconnectButton).setOnClickListener { reconnect() }
        findViewById<Button>(R.id.playLinkButton).setOnClickListener { playLinkFromClipboard() }
        findViewById<Button>(R.id.copyLinkButton).setOnClickListener { copyCurrentLink() }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            val c = future.get()
            controller = c
            c.addListener(playerListener)
            if (c.mediaItemCount == 0) {
                // First start: play the channel used last time.
                val last = getPreferences(MODE_PRIVATE).getInt(KEY_LAST_CHANNEL, 0)
                val channel = CHANNELS.getOrElse(last) { CHANNELS[0] }
                playUrl(channel.name, channel.url)
            } else {
                currentName = c.mediaMetadata.title?.toString() ?: ""
                currentUrl = c.currentMediaItem?.mediaId ?: ""
            }
            refreshStatus()
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onStop() {
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        super.onStop()
    }

    // ---------------------------------------------------------------- UI

    private fun buildChannelButtons() {
        CHANNELS.forEachIndexed { index, channel ->
            val button = Button(this).apply {
                text = channel.name
                minHeight = (56 * resources.displayMetrics.density).toInt()
                setOnClickListener {
                    getPreferences(MODE_PRIVATE).edit().putInt(KEY_LAST_CHANNEL, index).apply()
                    playUrl(channel.name, channel.url)
                }
            }
            channelList.addView(
                button,
                LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT
                )
            )
            channelButtons.add(button)
        }
    }

    private fun setupVolume() {
        volumeBar.max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
        volumeBar.progress = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        volumeBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (fromUser) {
                    audioManager.setStreamVolume(AudioManager.STREAM_MUSIC, progress, 0)
                }
            }

            override fun onStartTrackingTouch(bar: SeekBar) {}
            override fun onStopTrackingTouch(bar: SeekBar) {}
        })
    }

    override fun onResume() {
        super.onResume()
        // The volume may have been changed with the phone's volume keys.
        volumeBar.progress = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
    }

    private fun setStatus(text: String) {
        // TalkBack reads the status by itself (live region), but only when it really changes.
        if (statusText.text.toString() != text) statusText.text = text
    }

    private fun refreshStatus() {
        val c = controller ?: return
        val name = c.mediaMetadata.title?.toString().takeUnless { it.isNullOrEmpty() } ?: currentName

        val text = when {
            c.mediaItemCount == 0 -> getString(R.string.status_idle)
            c.playerError != null -> "$name, connection lost, retrying"
            c.isPlaying -> "$name, playing"
            !c.playWhenReady -> "$name, stopped"
            else -> "$name, connecting"
        }
        setStatus(text)

        stopPlayButton.text = getString(
            if (c.mediaItemCount > 0 && c.playWhenReady) R.string.stop_radio else R.string.play_radio
        )

        CHANNELS.forEachIndexed { i, channel ->
            val selected = channel.url == currentUrl
            channelButtons[i].isSelected = selected
            ViewCompat.setStateDescription(channelButtons[i], if (selected) "selected" else null)
        }
    }

    // ---------------------------------------------------------------- Actions

    private fun playUrl(name: String, url: String) {
        val c = controller ?: return
        currentName = name
        currentUrl = url
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaId(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build())
            .build()
        c.setMediaItem(item)
        c.prepare()
        c.play()
        setStatus("$name, connecting")
    }

    private fun toggleStopPlay() {
        val c = controller ?: return
        if (c.mediaItemCount > 0 && c.playWhenReady) {
            c.pause()
            c.stop()
        } else if (currentUrl.isNotEmpty()) {
            playUrl(currentName, currentUrl)
        }
    }

    private fun reconnect() {
        if (currentUrl.isEmpty()) return
        playUrl(currentName, currentUrl)
    }

    private fun playLinkFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        if (text != null && text.startsWith("http")) {
            playUrl("custom link", text)
        } else {
            setStatus("no link in clipboard")
        }
    }

    private fun copyCurrentLink() {
        if (currentUrl.isEmpty()) {
            setStatus("no link to copy")
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("radio link", currentUrl))
        Toast.makeText(this, "copied", Toast.LENGTH_SHORT).show()
    }

    companion object {
        private const val KEY_LAST_CHANNEL = "last_channel"
    }
}

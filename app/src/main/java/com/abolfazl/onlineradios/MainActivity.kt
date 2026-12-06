package com.abolfazl.onlineradios

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.media.AudioManager
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.SeekBar
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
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

    private lateinit var prefs: SharedPreferences
    private lateinit var audioManager: AudioManager
    private lateinit var statusText: TextView
    private lateinit var nowPlayingText: TextView
    private lateinit var channelList: LinearLayout
    private lateinit var volumeBar: SeekBar
    private lateinit var stopPlayButton: Button
    private lateinit var sleepButton: Button
    private val channelButtons = mutableListOf<Button>()

    // Every text on the screen with its normal size in sp, so the "text size" setting can scale it.
    private val scalableTexts = mutableListOf<Pair<TextView, Float>>()

    private var channels: List<Channel> = emptyList()
    private var textScale = 1f
    private var currentName = ""
    private var currentUrl = ""

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) = refreshStatus()
        override fun onIsPlayingChanged(isPlaying: Boolean) = refreshStatus()
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refreshStatus()
        override fun onPlayerError(error: PlaybackException) = refreshStatus()
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = refreshNowPlaying()
    }

    // ------------------------------------------------------------ Lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)

        prefs = Prefs.of(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager
        statusText = findViewById(R.id.statusText)
        nowPlayingText = findViewById(R.id.nowPlayingText)
        channelList = findViewById(R.id.channelList)
        volumeBar = findViewById(R.id.volumeBar)
        stopPlayButton = findViewById(R.id.stopPlayButton)
        sleepButton = findViewById(R.id.sleepButton)

        scalableTexts.add(statusText to 20f)
        scalableTexts.add(nowPlayingText to 16f)
        scalableTexts.add(findViewById<TextView>(R.id.channelsHeading) to 18f)
        scalableTexts.add(findViewById<TextView>(R.id.controlsHeading) to 18f)
        scalableTexts.add(findViewById<TextView>(R.id.volumeLabel) to 14f)
        for (id in listOf(
            R.id.stopPlayButton, R.id.reconnectButton, R.id.sleepButton, R.id.playLinkButton,
            R.id.copyLinkButton, R.id.settingsButton, R.id.quitButton
        )) {
            scalableTexts.add(findViewById<Button>(id) to 14f)
        }

        // TalkBack can jump between headings quickly.
        ViewCompat.setAccessibilityHeading(findViewById(R.id.channelsHeading), true)
        ViewCompat.setAccessibilityHeading(findViewById(R.id.controlsHeading), true)

        setupVolume()

        stopPlayButton.setOnClickListener { toggleStopPlay() }
        findViewById<Button>(R.id.reconnectButton).setOnClickListener { reconnect() }
        sleepButton.setOnClickListener { showSleepTimer() }
        findViewById<Button>(R.id.playLinkButton).setOnClickListener { playLinkFromClipboard() }
        findViewById<Button>(R.id.copyLinkButton).setOnClickListener { copyCurrentLink() }
        findViewById<Button>(R.id.settingsButton).setOnClickListener {
            startActivity(Intent(this, SettingsActivity::class.java))
        }
        findViewById<Button>(R.id.quitButton).setOnClickListener { quit() }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (savedInstanceState == null) syncOnStartIfWanted()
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
            reloadChannels()
            if (c.mediaItemCount == 0) {
                if (prefs.getBoolean(Prefs.AUTOPLAY_LAST, true)) playLastChannel()
            } else {
                currentName = c.currentMediaItem?.mediaMetadata?.title?.toString() ?: ""
                currentUrl = c.currentMediaItem?.mediaId ?: ""
            }
            refreshStatus()
            refreshNowPlaying()
        }, ContextCompat.getMainExecutor(this))
    }

    override fun onResume() {
        super.onResume()
        // Settings or the channel list may have changed.
        applyDisplaySettings()
        reloadChannels()
        // The volume may have been changed with the phone's volume keys.
        volumeBar.progress = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        refreshStatus()
        refreshNowPlaying()
    }

    override fun onStop() {
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        super.onStop()
    }

    // ------------------------------------------------------------ Settings that change the screen

    private fun applyDisplaySettings() {
        textScale = when (prefs.getString(Prefs.TEXT_SIZE, "normal")) {
            "small" -> 0.85f
            "large" -> 1.3f
            "xlarge" -> 1.6f
            else -> 1f
        }
        for ((view, baseSp) in scalableTexts) {
            view.setTextSize(TypedValue.COMPLEX_UNIT_SP, baseSp * textScale)
        }
        for (button in channelButtons) {
            button.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * textScale)
        }

        val statusMode = if (prefs.getBoolean(Prefs.ANNOUNCE_STATUS, true)) {
            ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE
        } else {
            ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE
        }
        ViewCompat.setAccessibilityLiveRegion(statusText, statusMode)

        val songMode = if (prefs.getBoolean(Prefs.ANNOUNCE_SONG, false)) {
            ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE
        } else {
            ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE
        }
        ViewCompat.setAccessibilityLiveRegion(nowPlayingText, songMode)
    }

    // ------------------------------------------------------------ Channels

    /** Loads the channel list again and rebuilds the buttons only if it changed. */
    private fun reloadChannels() {
        val latest = ChannelStore.getChannels(this)
        if (latest != channels || channelButtons.isEmpty()) {
            channels = latest
            buildChannelButtons()
        }
    }

    private fun buildChannelButtons() {
        channelList.removeAllViews()
        channelButtons.clear()
        for (channel in channels) {
            val button = Button(this).apply {
                text = channel.name
                minHeight = (56 * resources.displayMetrics.density).toInt()
                setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f * textScale)
                setOnClickListener {
                    prefs.edit().putString(Prefs.LAST_CHANNEL_URL, channel.url).apply()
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

    private fun playLastChannel() {
        if (channels.isEmpty()) return
        val lastUrl = prefs.getString(Prefs.LAST_CHANNEL_URL, null)
        val channel = channels.firstOrNull { it.url == lastUrl } ?: channels[0]
        playUrl(channel.name, channel.url)
    }

    /** "Update every time the app opens" in the settings. */
    private fun syncOnStartIfWanted() {
        if (prefs.getString(Prefs.SYNC_MODE, "off") != "start") return
        if (prefs.getString(Prefs.SOURCE_URL, "").orEmpty().isBlank()) return
        if (prefs.getBoolean(Prefs.SYNC_WIFI_ONLY, false) && ChannelStore.isConnectionMetered(this)) return

        val before = ChannelStore.getChannels(this)
        ChannelStore.syncAsync(this) { result ->
            if (isDestroyed) return@syncAsync
            if (!result.ok) {
                Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
            } else if (ChannelStore.getChannels(this) != before) {
                Toast.makeText(this, result.message, Toast.LENGTH_SHORT).show()
            }
            reloadChannels()
        }
    }

    // ------------------------------------------------------------ Status

    private fun setStatus(text: String) {
        // TalkBack reads the status by itself (live region), but only when it really changes.
        if (statusText.text.toString() != text) statusText.text = text
    }

    private fun refreshStatus() {
        val c = controller ?: return
        // The name of the media item we set. The stream's own song titles change
        // c.mediaMetadata, so that is not used here.
        val name = c.currentMediaItem?.mediaMetadata?.title?.toString()
            .takeUnless { it.isNullOrEmpty() } ?: currentName
        val autoReconnect = prefs.getBoolean(Prefs.AUTO_RECONNECT, true)

        val text = when {
            c.mediaItemCount == 0 -> getString(R.string.status_idle)
            c.playerError != null && autoReconnect -> "$name, connection lost, retrying"
            c.playerError != null -> "$name, connection lost"
            c.isPlaying -> "$name, playing"
            !c.playWhenReady -> "$name, stopped"
            else -> "$name, connecting"
        }
        setStatus(text)

        stopPlayButton.text = getString(
            if (c.mediaItemCount > 0 && c.playWhenReady) R.string.stop_radio else R.string.play_radio
        )

        for (i in channels.indices) {
            if (i >= channelButtons.size) break
            val selected = channels[i].url == currentUrl
            channelButtons[i].isSelected = selected
            ViewCompat.setStateDescription(channelButtons[i], if (selected) "selected" else null)
        }
        updateSleepButton()
    }

    private fun refreshNowPlaying() {
        val c = controller ?: return
        val channelName = c.currentMediaItem?.mediaMetadata?.title?.toString()
        val song = c.mediaMetadata.title?.toString()
        val text = if (c.mediaItemCount > 0 && !song.isNullOrBlank() && song != channelName) {
            "Now playing: $song"
        } else {
            ""
        }
        if (nowPlayingText.text.toString() != text) nowPlayingText.text = text
        nowPlayingText.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
    }

    // ------------------------------------------------------------ Volume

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

    // ------------------------------------------------------------ Actions

    private fun playUrl(name: String, url: String) {
        val c = controller
        if (c == null) {
            setStatus("not ready yet, try again in a moment")
            return
        }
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

    private fun showSleepTimer() {
        val labels = arrayOf("Off", "15 minutes", "30 minutes", "45 minutes", "1 hour", "1 hour 30 minutes", "2 hours")
        val minutes = intArrayOf(0, 15, 30, 45, 60, 90, 120)
        AlertDialog.Builder(this)
            .setTitle("Sleep timer")
            .setItems(labels) { _, which ->
                val deadline = if (minutes[which] == 0) 0L
                else System.currentTimeMillis() + minutes[which] * 60_000L
                prefs.edit().putLong(Prefs.SLEEP_DEADLINE, deadline).apply()
                val message = if (deadline == 0L) "Sleep timer off"
                else "The radio will stop in ${labels[which]}"
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                updateSleepButton()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun updateSleepButton() {
        val left = prefs.getLong(Prefs.SLEEP_DEADLINE, 0L) - System.currentTimeMillis()
        sleepButton.text = if (left > 0L) {
            val minutesLeft = (left + 59_999L) / 60_000L
            "Sleep timer: $minutesLeft minutes left"
        } else {
            getString(R.string.sleep_timer)
        }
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

    // Stops the radio and closes the app. (Back only hides it; the radio keeps playing.)
    private fun quit() {
        controller?.let {
            it.pause()
            it.stop()
            it.clearMediaItems()
        }
        prefs.edit().putLong(Prefs.SLEEP_DEADLINE, 0L).apply()
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        // Ends the background service too, so changed buffer settings apply next time.
        stopService(Intent(this, PlaybackService::class.java))
        finishAndRemoveTask()
    }
}

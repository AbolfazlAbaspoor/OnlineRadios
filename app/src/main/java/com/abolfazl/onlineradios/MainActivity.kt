package com.abolfazl.onlineradios

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.graphics.Typeface
import android.media.AudioManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.CheckBox
import android.widget.EditText
import android.widget.GridLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.view.ViewCompat
import androidx.core.widget.doAfterTextChanged
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.common.util.concurrent.ListenableFuture

class MainActivity : AppCompatActivity() {

    private class ChannelButton(val channel: Channel, val button: MaterialButton, val favorite: Boolean)

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null

    private lateinit var prefs: SharedPreferences
    private lateinit var audioManager: AudioManager
    private lateinit var ui: UiStyle
    private lateinit var root: LinearLayout
    private lateinit var appliedLook: String

    // The parts of the screen. All are built; only the visible ones are added to the screen.
    private val sectionViews = mutableMapOf<HomeSection, View>()
    private lateinit var statusText: TextView
    private lateinit var songText: TextView
    private lateinit var searchBox: EditText
    private lateinit var channelGrid: GridLayout
    private lateinit var categoryButton: MaterialButton
    private lateinit var volumeBar: SeekBar

    // Back, forward and speed for audio files. Hidden for radios on air, which cannot be moved.
    private lateinit var songButton: MaterialButton
    private lateinit var fileBox: LinearLayout
    private lateinit var filePosition: TextView
    private lateinit var fileBar: SeekBar
    private lateinit var fileBack: MaterialButton
    private lateinit var fileForward: MaterialButton
    private lateinit var filePlay: MaterialButton
    private lateinit var fileSpeed: Spinner
    private lateinit var recordButton: MaterialButton
    private var recordLabel = ""
    private var speedSilent = false
    private val ticker = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            updateFileControls()
            updateRecordButton()
            updateSleepButton()
            ticker.postDelayed(this, 1000)
        }
    }
    private lateinit var volumeLabel: TextView
    private lateinit var stopPlayButton: MaterialButton
    private lateinit var sleepButton: MaterialButton

    private val channelButtons = mutableListOf<ChannelButton>()
    private var allChannels: List<Channel> = emptyList()
    private var shownChannels: List<Channel> = emptyList()
    private var searchQuery = ""
    private var currentName = ""
    private var currentUrl = ""
    private var currentSongTitle = ""
    private var pendingPlay: Pair<String, String>? = null

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    private val playerListener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) = refreshStatus()
        override fun onIsPlayingChanged(isPlaying: Boolean) = refreshStatus()
        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) = refreshStatus()
        override fun onPlayerError(error: PlaybackException) = refreshStatus()
        override fun onMediaMetadataChanged(mediaMetadata: MediaMetadata) = refreshSong()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    // ------------------------------------------------------------ Lifecycle

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)

        prefs = Prefs.of(this)
        // A channel chosen in the history screen while the app was closed.
        intent?.getStringExtra(EXTRA_PLAY_URL)?.let { url ->
            pendingPlay = Pair(intent.getStringExtra(EXTRA_PLAY_NAME) ?: url, url)
            intent.removeExtra(EXTRA_PLAY_URL)
        }
        appliedLook = ThemeManager.signature(this)
        ui = UiStyle(this)
        audioManager = getSystemService(Context.AUDIO_SERVICE) as AudioManager

        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(root, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = handleBack()
        })

        buildSections()
        var first = true
        for (item in HomeLayout.load(this)) {
            if (!item.visible) continue
            val view = sectionViews[item.section] ?: continue
            root.addView(view, blockParams(if (first) 0 else ui.margin * 3))
            first = false
        }

        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }

        if (savedInstanceState == null) {
            syncOnStartIfWanted()
            checkCloudBackup()
            UpdateManager.onAppStart(this)
            Changes.announceIfUpdated(this)
            if (prefs.getBoolean(Prefs.LANGUAGES_ASKED, false)) {
                showWelcomeIfWanted()
            } else {
                // First run: ask for languages, then show the welcome message.
                LanguageDialog.show(this, true) {
                    reloadChannels()
                    showWelcomeIfWanted()
                }
            }
        }
    }

    // There is no toolbar menu on purpose: Android names its overflow button "More options" too,
    // which made two buttons with the same name. Settings is inside the More options button.

    override fun onStart() {
        super.onStart()
        UpdateManager.visible = java.lang.ref.WeakReference(this)
        UpdateManager.startWatching(this)
        ticker.post(tick)
        val token = SessionToken(this, ComponentName(this, PlaybackService::class.java))
        val future = MediaController.Builder(this, token).buildAsync()
        controllerFuture = future
        future.addListener({
            val c = future.get()
            controller = c
            c.addListener(playerListener)
            reloadChannels()
            val pending = pendingPlay
            if (pending != null) {
                pendingPlay = null
                playUrl(pending.first, pending.second)
            } else if (c.mediaItemCount == 0) {
                val wanted = prefs.getBoolean(Prefs.AUTOPLAY_LAST, true) &&
                    (!prefs.getBoolean(Prefs.AUTOPLAY_ONLY_IF_PLAYING, true) || ResumeState.wasPlayingOnExit(this))
                ResumeState.clearExit(this)
                if (wanted) playLastChannel()
            } else {
                currentName = c.currentMediaItem?.mediaMetadata?.title?.toString() ?: ""
                currentUrl = c.currentMediaItem?.mediaId ?: ""
            }
            refreshStatus()
            refreshSong()
        }, ContextCompat.getMainExecutor(this))
    }

    // The history screen asks for a channel to be played.
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        val url = intent.getStringExtra(EXTRA_PLAY_URL) ?: return
        val name = intent.getStringExtra(EXTRA_PLAY_NAME) ?: url
        intent.removeExtra(EXTRA_PLAY_URL)
        if (controller != null) playUrl(name, url) else pendingPlay = Pair(name, url)
    }

    override fun onResume() {
        super.onResume()
        invalidateOptionsMenu()
        if (ThemeManager.signature(this) != appliedLook) {
            // The look was changed in Settings: build the screen again.
            recreate()
            return
        }
        applyLiveSettings()
        reloadChannels()
        // The mode may have changed in Settings, or the phone's volume keys were used.
        configureVolume()
        refreshStatus()
        refreshSong()
    }

    override fun onStop() {
        UpdateManager.stopWatching(this)
        if (UpdateManager.visible?.get() === this) UpdateManager.visible = null
        ticker.removeCallbacks(tick)
        CloudSync.scheduleAutoPush(this)
        controller?.removeListener(playerListener)
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controllerFuture = null
        controller = null
        super.onStop()
    }

    /** Settings that can change without building the screen again. */
    private fun applyLiveSettings() {
        val statusMode = if (prefs.getBoolean(Prefs.ANNOUNCE_STATUS, true)) {
            ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE
        } else {
            ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE
        }
        ViewCompat.setAccessibilityLiveRegion(statusText, statusMode)

        // The song title is announced in refreshSong(), which also works when the text has just appeared.
        ViewCompat.setAccessibilityLiveRegion(songText, ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE)

        if (prefs.getBoolean(Prefs.KEEP_SCREEN_ON, false)) {
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    // ------------------------------------------------------------ Building the screen

    private fun blockParams(topMargin: Int): LinearLayout.LayoutParams =
        LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { this.topMargin = topMargin }

    private fun makeText(sizeSp: Float, bold: Boolean = false): TextView =
        TextView(this).apply {
            textSize = sizeSp * ui.textScale
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun makeButton(label: String, onClick: () -> Unit): MaterialButton {
        val style = if (ui.outlined) {
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        } else {
            com.google.android.material.R.attr.materialButtonStyle
        }
        return MaterialButton(this, null, style).apply {
            text = label
            textSize = 14f * ui.textScale
            cornerRadius = ui.corner
            minHeight = ui.minHeight
            minimumHeight = ui.minHeight
            setOnClickListener { onClick() }
        }
    }

    private fun stack(vararg views: View): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            for ((i, view) in views.withIndex()) {
                addView(view, blockParams(if (i == 0) 0 else ui.margin))
            }
        }

    private fun buildSections() {
        // Status and song title
        statusText = makeText(20f, true).apply {
            text = getString(R.string.status_idle)
            ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        songText = makeText(16f).apply { visibility = View.GONE }
        val statusInner = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
            addView(statusText)
            addView(songText)
        }
        sectionViews[HomeSection.STATUS] = MaterialCardView(this).apply {
            radius = ui.corner.toFloat()
            addView(statusInner)
        }

        // Search box
        searchBox = EditText(this).apply {
            hint = S.t(R.string.m_search_channels)
            textSize = 16f * ui.textScale
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine()
            doAfterTextChanged {
                searchQuery = it?.toString().orEmpty().trim()
                rebuildChannelButtons()
            }
        }
        sectionViews[HomeSection.SEARCH] = searchBox

        // Channel list
        val heading = makeText(18f, true).apply {
            text = getString(R.string.channels_heading)
            ViewCompat.setAccessibilityHeading(this, true)
        }
        channelGrid = GridLayout(this).apply { columnCount = ui.columns }
        categoryButton = makeButton(S.t(R.string.m_category_button, S.t(R.string.m_all))) { chooseCategory() }
        sectionViews[HomeSection.CHANNELS] = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            addView(heading, blockParams(0))
            addView(categoryButton, blockParams(ui.margin))
            addView(channelGrid, blockParams(ui.margin))
        }

        // Previous, stop or play, next, reconnect
        stopPlayButton = makeButton(getString(R.string.stop_radio)) { toggleStopPlay() }
        val previous = makeButton(getString(R.string.previous)) { stepChannel(-1) }
        val next = makeButton(getString(R.string.next)) { stepChannel(1) }
        val transport = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            for (button in listOf(previous, stopPlayButton, next)) {
                addView(
                    button,
                    LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                        setMargins(ui.margin / 2, 0, ui.margin / 2, 0)
                    }
                )
            }
        }
        sectionViews[HomeSection.PLAYBACK] = stack(
            transport,
            makeButton(getString(R.string.reconnect)) { reconnect() },
            makeButton(S.t(R.string.m_random_channel)) { playRandom() }
        )

        // Volume
        volumeLabel = makeText(14f)
        volumeBar = SeekBar(this).apply { minimumHeight = dp(48) }
        configureVolume()
        sectionViews[HomeSection.VOLUME] = stack(volumeLabel, volumeBar)

        // Saves the song title a radio shows, to find the song later
        songButton = makeButton(S.t(R.string.m_save_song)) { saveCurrentSong() }
        songButton.visibility = View.GONE
        sectionViews[HomeSection.SONG] = songButton

        // Records the radio that is playing, into a file on this phone
        recordButton = makeButton(S.t(R.string.r_record)) { toggleRecord() }
        recordButton.visibility = View.GONE
        sectionViews[HomeSection.RECORD] = recordButton

        // Audio files: back, forward, speed and a position bar
        filePosition = makeText(14f)
        fileBar = SeekBar(this).apply {
            minimumHeight = dp(48)
            max = 1000
            contentDescription = S.t(R.string.m_cd_file_position)
            setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                    val c = controller ?: return
                    val duration = c.duration
                    if (fromUser && duration > 0) c.seekTo(duration * progress / 1000)
                }
                override fun onStartTrackingTouch(bar: SeekBar) {}
                override fun onStopTrackingTouch(bar: SeekBar) {}
            })
        }
        fileBack = makeButton(S.t(R.string.m_file_back)) { skipFile(-1) }
        fileForward = makeButton(S.t(R.string.m_file_forward)) { skipFile(1) }
        filePlay = makeButton(S.t(R.string.m_pause)) { toggleFile() }
        fileSpeed = Spinner(this).apply {
            minimumHeight = dp(48)
            contentDescription = S.t(R.string.m_speed)
            adapter = ArrayAdapter(
                this@MainActivity, android.R.layout.simple_spinner_dropdown_item,
                FILE_SPEEDS.map { S.t(R.string.m_speed_item, speedText(it)) }
            )
            onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                    if (speedSilent) return
                    controller?.setPlaybackSpeed(FILE_SPEEDS[position])
                }
                override fun onNothingSelected(parent: AdapterView<*>?) {}
            }
        }
        fileBox = stack(filePosition, fileBar, filePlay, fileBack, fileForward, fileSpeed)
        fileBox.visibility = View.GONE
        sectionViews[HomeSection.FILE] = fileBox

        // Sleep timer
        sleepButton = makeButton(getString(R.string.sleep_timer)) { showSleepTimer() }
        sectionViews[HomeSection.SLEEP] = sleepButton

        // Links
        sectionViews[HomeSection.LINKS] = stack(
            makeButton(S.t(R.string.m_my_links)) { startActivity(Intent(this, MyLinksActivity::class.java)) },
            makeButton(getString(R.string.copy_link)) { copyCurrentLink() },
            makeButton(getString(R.string.share_link)) { shareCurrentLink() }
        )

        // Settings and quit
        sectionViews[HomeSection.QUIT] = makeButton(getString(R.string.quit)) { quit() }
    }

    /** What the Back button does is chosen in Settings > Playback > When I press Back. */
    private fun handleBack() {
        when (prefs.getString(Prefs.BACK_ACTION, "background")) {
            "close" -> finish()            // the screen closes, the radio keeps playing
            "stop" -> quit()               // radio stops and the app closes
            "ask" -> AlertDialog.Builder(this)
                .setTitle(S.t(R.string.m_leave_title))
                .setItems(arrayOf(S.t(R.string.m_leave_keep), S.t(R.string.m_leave_stop))) { _, which ->
                    if (which == 0) moveTaskToBack(true) else quit()
                }
                .setNegativeButton(S.t(R.string.m_cancel), null)
                .show()
            else -> moveTaskToBack(true)   // hide the app, the radio keeps playing
        }
    }

    // The standard menu at the top right ("More options"), with the shortcuts the user chose.
    override fun onCreateOptionsMenu(menu: android.view.Menu): Boolean {
        menu.clear()
        for ((index, item) in MoreItems.visible(this).withIndex()) {
            menu.add(0, 100 + item.ordinal, index, S.t(item.titleRes))
        }
        menu.add(0, MENU_CUSTOMIZE, 999, S.t(R.string.m_customize_list))
        return true
    }

    override fun onOptionsItemSelected(menuItem: android.view.MenuItem): Boolean {
        if (menuItem.itemId == MENU_CUSTOMIZE) {
            MoreActivity.showCustomizeDialog(this) { invalidateOptionsMenu() }
            return true
        }
        val item = MoreItem.values().firstOrNull { 100 + it.ordinal == menuItem.itemId }
        if (item != null) {
            MoreActivity.perform(this, item)
            return true
        }
        return super.onOptionsItemSelected(menuItem)
    }

    private fun openSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
    }

    // ------------------------------------------------------------ Channels

    private fun favoriteSet(): Set<String> =
        prefs.getStringSet(Prefs.FAVORITES, emptySet())?.toSet() ?: emptySet()

    private fun reloadChannels() {
        allChannels = ChannelStore.getChannels(this)
        rebuildChannelButtons()
    }

    private fun rebuildChannelButtons() {
        channelGrid.removeAllViews()
        channelButtons.clear()

        val favorites = favoriteSet()
        val byLanguage = ChannelStore.filterByLanguage(this, allChannels)
        var list = byLanguage
        var categoryChoice = prefs.getString(Prefs.CATEGORY_FILTER, "").orEmpty()
        // A category that no longer exists (the list changed) means "all".
        if (categoryChoice !in categoriesIn(byLanguage)) categoryChoice = ""
        if (categoryChoice.isNotEmpty()) list = list.filter { categoryOf(it) == categoryChoice }
        updateCategoryButton(byLanguage, categoryChoice)
        if (searchQuery.isNotEmpty()) {
            list = list.filter { it.name.contains(searchQuery, ignoreCase = true) }
        }
        if (prefs.getBoolean(Prefs.FAVORITES_ONLY, false) && favorites.isNotEmpty()) {
            list = list.filter { it.url in favorites }
        }
        when (prefs.getString(Prefs.CHANNEL_SORT, "list")) {
            "name" -> list = list.sortedBy { it.name.lowercase() }
            "recent" -> {
                // Channels played lately first (newest first). The others keep the order of the list.
                // Needs "Save my listening history" to be on, otherwise nothing is known.
                val order = HistoryStore.list(this).mapIndexed { i, e -> e.url to i }.toMap()
                list = list.sortedBy { order[it.url] ?: Int.MAX_VALUE }
            }
        }
        if (prefs.getBoolean(Prefs.FAVORITES_FIRST, true)) {
            // Favorites come first, in the order chosen in "Order of favorites".
            val chosen = FavoritesOrder.ordered(this, favorites, list.map { it.url })
            list = list.sortedBy { val i = chosen.indexOf(it.url); if (i < 0) Int.MAX_VALUE else i }
        }
        shownChannels = list

        for (channel in list) {
            val favorite = channel.url in favorites
            val button = makeButton(channel.name) { chooseChannel(channel) }
            // Long press, or the "actions" menu of TalkBack, adds or removes a favorite.
            button.setOnLongClickListener {
                toggleFavorite(channel)
                true
            }
            ViewCompat.addAccessibilityAction(
                button,
                if (favorite) S.t(R.string.m_fav_remove_action) else S.t(R.string.m_fav_add_action)
            ) { _, _ ->
                toggleFavorite(channel)
                true
            }

            val params = GridLayout.LayoutParams(
                GridLayout.spec(GridLayout.UNDEFINED),
                GridLayout.spec(GridLayout.UNDEFINED, 1f)
            )
            params.width = 0
            params.setMargins(ui.margin / 2, ui.margin / 2, ui.margin / 2, ui.margin / 2)
            channelGrid.addView(button, params)
            channelButtons.add(ChannelButton(channel, button, favorite))
        }
        refreshChannelButtons()
    }

    private fun categoryOf(channel: Channel): String = channel.category.ifBlank { "Other" }

    /** The text shown for a category. The stored name "Other" is kept for the logic. */
    private fun categoryLabel(name: String): String =
        if (name == "Other") S.t(R.string.m_category_other) else name

    private fun categoriesIn(list: List<Channel>): List<String> {
        val names = list.map { categoryOf(it) }.distinct().sorted()
        // "Other" (no category) goes last.
        return names.filter { it != "Other" } + names.filter { it == "Other" }
    }

    private fun updateCategoryButton(list: List<Channel>, choice: String) {
        val categories = categoriesIn(list)
        // With no categories at all in the list, the button would be useless.
        val useful = categories.any { it != "Other" }
        categoryButton.visibility = if (useful) View.VISIBLE else View.GONE
        categoryButton.text = S.t(
            R.string.m_category_button,
            if (choice.isEmpty() || choice !in categories) S.t(R.string.m_all) else categoryLabel(choice)
        )
    }

    private fun chooseCategory() {
        val categories = categoriesIn(ChannelStore.filterByLanguage(this, allChannels))
        val labels = (listOf(S.t(R.string.m_all_categories)) + categories.map { categoryLabel(it) }).toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.m_category_title))
            .setItems(labels) { _, which ->
                prefs.edit().putString(Prefs.CATEGORY_FILTER, if (which == 0) "" else categories[which - 1]).apply()
                rebuildChannelButtons()
            }
            .setNegativeButton(S.t(R.string.m_cancel), null)
            .show()
    }

    private fun refreshChannelButtons() {
        for (item in channelButtons) {
            val current = item.channel.url == currentUrl
            item.button.text =
                (if (current) "▶ " else "") + (if (item.favorite) "★ " else "") + item.channel.name
            // The symbols are for the eyes only; TalkBack reads this instead.
            item.button.contentDescription =
                item.channel.name + (if (item.favorite) ", " + S.t(R.string.m_cd_favorite) else "") +
                    (if (item.channel.category.isNotBlank()) ", ${item.channel.category}" else "")
            ViewCompat.setStateDescription(item.button, if (current) S.t(R.string.m_selected) else null)
        }
    }

    private fun toggleFavorite(channel: Channel) {
        val set = favoriteSet().toMutableSet()
        val added = set.add(channel.url)
        if (!added) set.remove(channel.url)
        prefs.edit().putStringSet(Prefs.FAVORITES, set).apply()
        Toast.makeText(
            this,
            if (added) S.t(R.string.m_fav_added, channel.name) else S.t(R.string.m_fav_removed, channel.name),
            Toast.LENGTH_SHORT
        ).show()
        rebuildChannelButtons()
    }

    private fun chooseChannel(channel: Channel) {
        prefs.edit().putString(Prefs.LAST_CHANNEL_URL, channel.url).apply()
        playUrl(channel.name, channel.url)
    }

    private fun stepChannel(delta: Int) {
        val list = if (shownChannels.isNotEmpty()) shownChannels else allChannels
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.url == currentUrl }
        val target = if (index < 0) 0 else (index + delta + list.size) % list.size
        chooseChannel(list[target])
    }

    private fun playRandom() {
        val list = (if (shownChannels.isNotEmpty()) shownChannels else allChannels).filter { it.url != currentUrl }
        if (list.isEmpty()) {
            setStatus(S.t(R.string.m_no_other_channel))
            return
        }
        chooseChannel(list.random())
    }

    private fun playLastChannel() {
        if (allChannels.isEmpty()) return
        val lastUrl = prefs.getString(Prefs.LAST_CHANNEL_URL, null)
        val channel = allChannels.firstOrNull { it.url == lastUrl } ?: allChannels[0]
        playUrl(channel.name, channel.url)
    }

    /** With an account and automatic sync: offers a newer backup that another phone made. */
    private fun checkCloudBackup() {
        if (!CloudSync.isSignedIn(this) || !prefs.getBoolean(Prefs.CLOUD_AUTO_SYNC, false)) return
        CloudSync.checkNewerAsync(this) { remote ->
            if (remote == null || isDestroyed || isFinishing) return@checkNewerAsync
            val date = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(remote.updatedAt))
            val device = remote.deviceName.ifBlank { S.t(R.string.m_another_phone) }
            AlertDialog.Builder(this)
                .setTitle(S.t(R.string.m_cloud_newer_title))
                .setMessage(S.t(R.string.m_cloud_newer_message, device, date))
                .setPositiveButton(S.t(R.string.m_restore)) { _, _ ->
                    CloudSync.restoreAsync(this, remote) { result ->
                        Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                        if (result.ok) recreate()
                    }
                }
                .setNegativeButton(S.t(R.string.m_keep_phone)) { _, _ -> CloudSync.keepLocal(this, remote) }
                .setNeutralButton(S.t(R.string.m_decide_later), null)
                .show()
        }
    }

    /** Says who made the app, with a button to join the author's Telegram channel. */
    private fun showWelcomeIfWanted() {
        if (!prefs.getBoolean(Prefs.SHOW_WELCOME, true)) return
        val hide = CheckBox(this).apply {
            text = S.t(R.string.m_dont_show_again)
            textSize = 16f * ui.textScale
            minimumHeight = dp(48)
        }
        val message = TextView(this).apply {
            text = S.t(R.string.m_welcome_message, CHANNEL_HANDLE)
            textSize = 16f * ui.textScale
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(16), dp(24), 0)
            addView(message)
            addView(hide)
        }
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.app_name))
            .setView(content)
            .setPositiveButton(S.t(R.string.m_join_channel)) { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(CHANNEL_URL)))
                } catch (e: Exception) {
                    Toast.makeText(this, S.t(R.string.m_link_open_failed), Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(S.t(R.string.m_close), null)
            .setOnDismissListener {
                if (hide.isChecked) prefs.edit().putBoolean(Prefs.SHOW_WELCOME, false).apply()
            }
            .show()
    }

    /** "Update every time the app opens" in the settings. */
    private fun syncOnStartIfWanted() {
        if (prefs.getString(Prefs.SYNC_MODE, "start") != "start") return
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
            c.playerError != null && autoReconnect -> S.t(R.string.m_status_lost_retry, name)
            c.playerError != null -> S.t(R.string.m_status_lost, name)
            c.isPlaying -> S.t(R.string.m_status_playing, name)
            !c.playWhenReady -> S.t(R.string.m_status_stopped, name)
            else -> S.t(R.string.m_status_connecting, name)
        }
        setStatus(text)

        stopPlayButton.text = getString(
            if (c.mediaItemCount > 0 && c.playWhenReady) R.string.stop_radio else R.string.play_radio
        )
        refreshChannelButtons()
        updateSleepButton()
    }

    private fun refreshSong() {
        val c = controller ?: return
        val channelName = c.currentMediaItem?.mediaMetadata?.title?.toString()
        val song = c.mediaMetadata.title?.toString()
        val showSong = c.mediaItemCount > 0 && !song.isNullOrBlank() && song != channelName
        // The plain song title is kept for the logic; the shown text may be in any language.
        currentSongTitle = if (showSong) song.orEmpty() else ""
        val text = if (showSong) S.t(R.string.m_now_playing, song) else ""
        val changed = songText.text.toString() != text
        if (changed) songText.text = text
        songText.visibility = if (text.isEmpty()) View.GONE else View.VISIBLE
        // TalkBack reads the new title, unless the phone's voice is already doing it.
        if (changed && text.isNotEmpty() && prefs.getBoolean(Prefs.ANNOUNCE_SONG, false) &&
            !prefs.getBoolean(Prefs.SONG_VOICE, true)) {
            songText.announceForAccessibility(text)
        }
        if (::songButton.isInitialized) songButton.visibility = songText.visibility
    }

    // ------------------------------------------------------------ Volume

    private fun appVolumeMode(): Boolean = prefs.getString(Prefs.VOLUME_MODE, "system") == "app"

    /** The slider follows the phone's media volume, or the app's own volume (Settings > Playback). */
    private fun configureVolume() {
        val app = appVolumeMode()
        volumeLabel.text = getString(if (app) R.string.app_volume_label else R.string.volume_label)
        volumeBar.contentDescription = volumeLabel.text
        volumeBar.setOnSeekBarChangeListener(null)
        if (app) {
            volumeBar.max = 100
            volumeBar.progress = prefs.getInt(Prefs.APP_VOLUME, 100).coerceIn(0, 100)
        } else {
            volumeBar.max = audioManager.getStreamMaxVolume(AudioManager.STREAM_MUSIC)
            volumeBar.progress = audioManager.getStreamVolume(AudioManager.STREAM_MUSIC)
        }
        volumeBar.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                if (!fromUser) return
                if (app) {
                    prefs.edit().putInt(Prefs.APP_VOLUME, progress).apply()
                    RadioMemory.rememberVolume(this@MainActivity, currentUrl, progress)
                } else {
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
            setStatus(S.t(R.string.m_not_ready))
            return
        }
        Recorder.stop()
        currentName = name
        currentUrl = url
        RadioMemory.applyVolume(this, url)?.let { if (::volumeBar.isInitialized && appVolumeMode()) volumeBar.progress = it }
        val item = MediaItem.Builder()
            .setUri(url)
            .setMediaId(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(name).build())
            .build()
        c.setMediaItem(item)
        c.prepare()
        c.play()
        if (prefs.getBoolean(Prefs.HISTORY_ENABLED, false)) HistoryStore.record(this, name, url)
        setStatus(S.t(R.string.m_status_connecting, name))
        refreshChannelButtons()
    }

    /** The record button shows while a radio is playing, or while a recording is going on. */
    private fun updateRecordButton() {
        if (!::recordButton.isInitialized) return
        val c = controller
        val recording = Recorder.isRecording()
        val live = c != null && c.mediaItemCount > 0 && c.isPlaying && currentUrl.startsWith("http") &&
            !(::fileBox.isInitialized && fileBox.visibility == View.VISIBLE)
        recordButton.visibility = if (recording || live) View.VISIBLE else View.GONE
        val label = if (recording) S.t(R.string.r_stop_record, clock(Recorder.elapsedSeconds() * 1000)) else S.t(R.string.r_record)
        if (label != recordLabel) {
            recordLabel = label
            recordButton.text = label
        }
    }

    private fun toggleRecord() {
        if (Recorder.isRecording()) {
            Recorder.stop()
            return
        }
        if (currentUrl.isEmpty()) return
        val problem = Recorder.start(this, currentName, currentUrl) { session -> onRecordingFinished(session) }
        if (problem != 0) {
            announceRecording(S.t(problem))
        } else {
            announceRecording(S.t(R.string.r_started))
            updateRecordButton()
        }
    }

    private fun onRecordingFinished(session: Recorder.Session) {
        val file = Recorder.fileOf(this, session)
        val text = when {
            session.error != 0 && file == null -> S.t(session.error)
            file == null -> S.t(R.string.r_too_short)
            session.error != 0 -> S.t(session.error) + " " + S.t(R.string.r_saved, file.nameWithoutExtension.replace('_', ' '))
            else -> S.t(R.string.r_saved, file.nameWithoutExtension.replace('_', ' '))
        }
        announceRecording(text)
        updateRecordButton()
    }

    private fun announceRecording(text: String) {
        Toast.makeText(this, text, Toast.LENGTH_LONG).show()
        if (prefs.getBoolean(Prefs.REC_ANNOUNCE, true) && ::recordButton.isInitialized) recordButton.announceForAccessibility(text)
    }

    private fun toggleStopPlay() {
        val c = controller ?: return
        if (c.mediaItemCount > 0 && c.playWhenReady) {
            Recorder.stop()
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
        val labels = arrayOf(
            S.t(R.string.m_sleep_off),
            S.t(R.string.m_minutes_n, 15),
            S.t(R.string.m_minutes_n, 30),
            S.t(R.string.m_minutes_n, 45),
            S.t(R.string.m_hour_1),
            S.t(R.string.m_hour_1_30),
            S.t(R.string.m_hour_2)
        )
        val minutes = intArrayOf(0, 15, 30, 45, 60, 90, 120)
        AlertDialog.Builder(this)
            .setTitle(getString(R.string.sleep_timer))
            .setItems(labels) { _, which ->
                val deadline = if (minutes[which] == 0) {
                    0L
                } else {
                    System.currentTimeMillis() + minutes[which] * 60_000L
                }
                prefs.edit().putLong(Prefs.SLEEP_DEADLINE, deadline).apply()
                val message = if (deadline == 0L) {
                    S.t(R.string.m_sleep_timer_off_msg)
                } else {
                    S.t(R.string.m_sleep_set_msg, labels[which])
                }
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
                updateSleepButton()
            }
            .setNegativeButton(S.t(R.string.m_cancel), null)
            .show()
    }

    private fun updateSleepButton() {
        val left = prefs.getLong(Prefs.SLEEP_DEADLINE, 0L) - System.currentTimeMillis()
        sleepButton.text = if (left > 0L) {
            val minutesLeft = (left + 59_999L) / 60_000L
            S.t(R.string.m_sleep_left, minutesLeft)
        } else {
            getString(R.string.sleep_timer)
        }
    }

    private fun saveCurrentSong() {
        val title = currentSongTitle.trim()
        if (title.isEmpty()) {
            Toast.makeText(this, S.t(R.string.m_no_song_title), Toast.LENGTH_SHORT).show()
            return
        }
        val saved = SongStore.add(this, title, currentName.ifEmpty { S.t(R.string.m_default_radio_name) })
        val message = if (saved) S.t(R.string.m_song_saved, title) else S.t(R.string.m_song_already)
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
        songButton.announceForAccessibility(message)
    }

    private fun skipStep(): Long = (prefs.getString(Prefs.SKIP_SECONDS, "10")?.toLongOrNull() ?: 10L) * 1000

    private fun clock(ms: Long): String {
        val total = ms / 1000
        val h = total / 3600
        val m = (total % 3600) / 60
        val s = total % 60
        return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%d:%02d", m, s)
    }

    /** Shows the file controls only when the current audio can be moved (not for a radio on air). */
    private fun updateFileControls() {
        val c = controller
        val duration = c?.duration ?: androidx.media3.common.C.TIME_UNSET
        val seekable = c != null && c.isCurrentMediaItemSeekable && !c.isCurrentMediaItemLive &&
            duration != androidx.media3.common.C.TIME_UNSET && duration > 0
        fileBox.visibility = if (seekable) View.VISIBLE else View.GONE
        if (!seekable || c == null) return
        val step = (skipStep() / 1000).toInt()
        val stepText = if (step % 60 == 0) {
            if (step > 60) S.t(R.string.m_minutes_n, step / 60) else S.t(R.string.m_step_minute, step / 60)
        } else {
            S.t(R.string.m_step_seconds, step)
        }
        fileBack.text = S.t(R.string.m_file_back_step, stepText)
        fileForward.text = S.t(R.string.m_file_forward_step, stepText)
        filePlay.text = if (c.isPlaying || c.playWhenReady) S.t(R.string.m_pause) else S.t(R.string.m_resume)
        val speedIndex = FILE_SPEEDS.indexOf(c.playbackParameters.speed).coerceAtLeast(0)
        if (fileSpeed.selectedItemPosition != speedIndex) {
            speedSilent = true
            fileSpeed.setSelection(speedIndex, false)
            speedSilent = false
        }
        filePosition.text = S.t(R.string.m_position_of, clock(c.currentPosition), clock(duration))
        fileBar.progress = (c.currentPosition * 1000 / duration).toInt().coerceIn(0, 1000)
    }

    private fun speedText(speed: Float) = (if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()) + "x"

    private fun skipFile(direction: Int) {
        val c = controller ?: return
        val duration = c.duration
        if (duration <= 0) return
        val target = (c.currentPosition + direction * skipStep()).coerceIn(0, duration)
        c.seekTo(target)
        fileBox.announceForAccessibility(S.t(R.string.m_position_of, clock(target), clock(duration)))
        updateFileControls()
    }

    private fun toggleFile() {
        val c = controller ?: return
        if (c.isPlaying || c.playWhenReady) c.pause() else c.play()
        updateFileControls()
        fileBox.announceForAccessibility(if (c.playWhenReady) S.t(R.string.m_playing) else S.t(R.string.m_paused))
    }

    private fun playLinkFromClipboard() {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        if (text != null && text.startsWith("http")) {
            PlaylistActivity.playOrList(this, text) { playUrl(S.t(R.string.m_custom_link), text) }
        } else {
            setStatus(S.t(R.string.m_no_link_clipboard))
        }
    }

    private fun copyCurrentLink() {
        if (currentUrl.isEmpty()) {
            setStatus(S.t(R.string.m_no_link_copy))
            return
        }
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("radio link", currentUrl))
        Toast.makeText(this, S.t(R.string.m_copied), Toast.LENGTH_SHORT).show()
    }

    private fun shareCurrentLink() {
        if (currentUrl.isEmpty()) {
            setStatus(S.t(R.string.m_no_link_share))
            return
        }
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, "$currentName\n$currentUrl")
        }
        startActivity(Intent.createChooser(send, getString(R.string.share_link)))
    }

    // Stops the radio and closes the app. (Back only hides it; the radio keeps playing.)
    private fun quit() {
        ResumeState.setExit(this, controller?.let { it.mediaItemCount > 0 && it.playWhenReady } == true)
        Recorder.stop()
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

    companion object {
        val FILE_SPEEDS = listOf(0.75f, 1f, 1.25f, 1.5f, 2f)
        private const val MENU_CUSTOMIZE = 99
        const val EXTRA_PLAY_NAME = "play_name"
        const val EXTRA_PLAY_URL = "play_url"
        const val CHANNEL_HANDLE = "@abolfazl_abaspoor2007"
        const val CHANNEL_URL = "https://t.me/abolfazl_abaspoor2007"
    }
}

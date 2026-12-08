package com.abolfazl.onlineradios

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

/** Names of all saved settings. The same names are used in res/xml/preferences.xml. */
object Prefs {
    // Playback
    const val AUTOPLAY_LAST = "autoplay_last"
    const val AUTO_RECONNECT = "auto_reconnect"
    const val RETRY_FIRST_DELAY = "retry_first_delay"
    const val RETRY_MAX_DELAY = "retry_max_delay"
    const val CONNECT_TIMEOUT = "connect_timeout"
    const val BUFFER_MODE = "buffer_mode"
    const val AUDIO_FOCUS = "audio_focus"
    const val PAUSE_ON_NOISY = "pause_on_noisy"
    const val VOLUME_MODE = "volume_mode"   // system (phone media volume) or app (own volume)
    const val BACK_ACTION = "back_action"   // background, close, stop, ask

    // Channels
    // The only place the channel list is read from. Only the owner of this file manages the list.
    // To remove a channel for everybody, delete its line in channels.txt.
    val SOURCES = listOf(
        "https://raw.githubusercontent.com/AbolfazlAbaspoor/OnlineRadios/main/channels.txt"
    )
    const val SYNC_MODE = "sync_mode"
    const val SYNC_WIFI_ONLY = "sync_wifi_only"
    const val LANGUAGES = "preferred_languages"      // set of languages the user wants to see
    const val ALL_LANGUAGES = "show_all_languages"   // ignore the language choice
    const val LANGUAGES_ASKED = "languages_asked"    // the first-run question was shown
    const val CATEGORY_FILTER = "category_filter"    // "" = all categories
    const val FAVORITES_FIRST = "favorites_first"
    const val FAVORITES_ONLY = "favorites_only"

    // Display and accessibility
    const val THEME = "theme"
    const val PALETTE = "palette"
    const val AMOLED = "amoled"
    const val CORNER = "corner"
    const val BUTTON_STYLE = "button_style"
    const val DENSITY = "density"
    const val COLUMNS = "columns"
    const val KEEP_SCREEN_ON = "keep_screen_on"
    const val TEXT_SIZE = "text_size"
    const val ANNOUNCE_STATUS = "announce_status"
    const val ANNOUNCE_SONG = "announce_song"

    // Saved by the app itself (not shown in settings)
    const val LAST_CHANNEL_URL = "last_channel_url"
    const val LAST_SYNC_TIME = "last_sync_time"
    const val LAST_SYNC_COUNT = "last_sync_count"
    const val APP_VOLUME = "app_volume"     // 0..100, used when VOLUME_MODE is app
    const val SHOW_WELCOME = "show_welcome"
    const val DEFAULTS_VERSION = "defaults_version"
    const val SLEEP_DEADLINE = "sleep_deadline"
    const val FAVORITES = "favorites"          // set of channel links
    const val HOME_LAYOUT = "home_layout"      // order and visibility of the home screen sections

    fun of(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context)
}

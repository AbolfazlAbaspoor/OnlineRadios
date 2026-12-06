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

    // Channels
    const val SOURCE_URL = "channel_source_url"
    const val SYNC_MODE = "sync_mode"
    const val SYNC_WIFI_ONLY = "sync_wifi_only"
    const val INCLUDE_BUILTIN = "include_builtin"

    // Display and accessibility
    const val THEME = "theme"
    const val TEXT_SIZE = "text_size"
    const val ANNOUNCE_STATUS = "announce_status"
    const val ANNOUNCE_SONG = "announce_song"

    // Saved by the app itself (not shown in settings)
    const val LAST_CHANNEL_URL = "last_channel_url"
    const val LAST_SYNC_TIME = "last_sync_time"
    const val LAST_SYNC_COUNT = "last_sync_count"
    const val SLEEP_DEADLINE = "sleep_deadline"

    fun of(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context)
}

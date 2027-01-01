package com.abolfazl.onlineradios

import android.content.Context
import android.content.SharedPreferences
import androidx.preference.PreferenceManager

/** Names of all saved settings. The same names are used in res/xml/preferences.xml. */
object Prefs {
    // Playback
    const val AUTOPLAY_LAST = "autoplay_last"
    const val AUTOPLAY_ONLY_IF_PLAYING = "autoplay_only_if_playing"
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
    const val UPDATE_ASKED = "update_asked"          // the first-run question about updates was answered
    const val UPDATE_CHECK = "update_check"          // look for a new version when the app opens
    const val UPDATE_WIFI_ONLY = "update_wifi_only"
    const val UPDATE_AUTO_DOWNLOAD = "update_auto_download"
    const val LANGUAGES_ASKED = "languages_asked"    // the first-run question was shown
    const val CATEGORY_FILTER = "category_filter"    // "" = all categories
    const val SLEEP_FADE = "sleep_fade"
    const val FAVORITES_FIRST = "favorites_first"
    const val CHANNEL_SORT = "channel_sort"      // list / name / recent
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
    const val SONG_VOICE = "song_voice"
    const val RESUME_AFTER_UPDATE = "resume_after_update"
    const val BT_AUTOPLAY = "bt_autoplay"
    const val BT_DEVICES = "bt_devices"
    const val SONG_LOG = "song_log"
    const val SONG_LOG_JSON = "song_log_json"
    const val PER_RADIO_VOLUME = "per_radio_volume"
    const val RADIO_VOLUMES = "radio_volumes_json"
    const val REC_SPLIT_MINUTES = "rec_split_minutes"
    const val REC_PER_SONG = "rec_per_song"
    const val PODCASTS = "podcasts_json"
    const val FILE_POSITIONS = "file_positions_json"
    const val REC_MAX_MINUTES = "rec_max_minutes"
    const val REC_WIFI_ONLY = "rec_wifi_only"
    const val REC_KEEP_DAYS = "rec_keep_days"
    const val REC_ANNOUNCE = "rec_announce"
    const val MORE_ITEMS_SEEN = "more_items_seen"   // shortcuts the user has already been offered
    const val UPDATE_BACKGROUND = "update_background"   // download updates in the background (no progress screen)
    const val MORE_ITEMS = "more_items"        // shortcuts shown in More options ("" = defaults)
    const val HISTORY_ENABLED = "history_enabled"
    const val SKIP_SECONDS = "skip_seconds"      // step of back and forward for files
    const val SONGS = "songs_json"                // the saved songs
    const val FAV_ORDER = "fav_order_json"        // the order of favorites
    const val MY_LINKS = "my_links_json"         // the personal links
    const val ALARMS = "alarms_json"             // the radio alarms
    const val ALARM_MAX_ID = "alarm_max_id"
    const val HISTORY = "history_json"          // last played channels (only saved when enabled)
    const val EQ_ENABLED = "eq_enabled"
    const val EQ_PRESET = "eq_preset"           // -1 = custom levels
    const val EQ_LEVELS = "eq_levels"           // custom levels in millibel, separated by commas
    const val EQ_CAPS = "eq_caps"               // what this phone's equalizer offers (written by the service)
    const val BASS = "bass_boost"               // 0..100
    const val SURROUND = "surround"             // 0..100
    const val LOUDNESS = "loudness_gain"        // 0..12 dB

    // Cloud account. Everything that starts with "cloud_" stays on this phone and is never backed up.
    const val CLOUD_AUTO_SYNC = "cloud_auto_sync"
    const val CLOUD_USER_ID = "cloud_user_id"
    const val CLOUD_LOGIN = "cloud_login"
    const val CLOUD_GIST_ID = "cloud_gist_id"
    const val CLOUD_DEVICE_ID = "cloud_device_id"
    const val CLOUD_LAST_TIME = "cloud_last_time"       // time of the last backup attempt
    const val CLOUD_LAST_OK = "cloud_last_ok"
    const val CLOUD_LAST_MESSAGE = "cloud_last_message"
    const val CLOUD_LAST_SYNC = "cloud_last_sync"       // "updatedAt" of the backup this phone is in step with
    const val CLOUD_DIRTY = "cloud_dirty"               // settings changed since the last backup

    const val HOME_LAYOUT = "home_layout"      // order and visibility of the home screen sections

    /** Gives every setting of every settings page its default value (only the ones not set yet). */
    fun setDefaults(context: Context) {
        for (page in listOf(
            R.xml.prefs_playback, R.xml.prefs_sound, R.xml.prefs_channels, R.xml.prefs_appearance,
            R.xml.prefs_accessibility, R.xml.prefs_backup, R.xml.prefs_recording, R.xml.prefs_updates, R.xml.prefs_other
        )) {
            PreferenceManager.setDefaultValues(context, page, true)
        }
    }

    fun of(context: Context): SharedPreferences =
        PreferenceManager.getDefaultSharedPreferences(context)
}

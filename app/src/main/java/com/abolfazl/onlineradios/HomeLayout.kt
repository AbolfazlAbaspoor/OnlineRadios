package com.abolfazl.onlineradios

import android.content.Context

/** The parts of the main screen. The order of this list is the default order. */
enum class HomeSection(
    val key: String,
    val title: String,
    val canHide: Boolean,
    val defaultVisible: Boolean
) {
    STATUS("status", "Status and song title", true, true),
    SEARCH("search", "Channel search box", true, false),
    CHANNELS("channels", "Channel list", true, true),
    PLAYBACK("playback", "Previous, stop or play, next, and reconnect", true, true),
    SONG("song", "Save this song (shows when a song title is known)", true, true),
    FILE("file", "Back, forward and speed (only for audio files)", true, true),
    VOLUME("volume", "Volume", true, true),
    SLEEP("sleep", "Sleep timer", true, true),
    LINKS("links", "My links, copy and share", true, true),
    MORE("more", "More options button (Settings is inside)", false, true),
    QUIT("quit", "Stop and quit", true, true)
}

class HomeItem(val section: HomeSection, var visible: Boolean)

/** Saves which sections the main screen shows, and in which order. */
object HomeLayout {

    fun load(context: Context): MutableList<HomeItem> {
        // Older versions had a Settings button here. Settings now lives in More options.
        val saved = Prefs.of(context).getString(Prefs.HOME_LAYOUT, "").orEmpty().replace("settings:", "more:")
        val items = mutableListOf<HomeItem>()
        for (part in saved.split(",")) {
            val bits = part.split(":")
            if (bits.size != 2) continue
            val section = HomeSection.values().firstOrNull { it.key == bits[0] } ?: continue
            if (items.any { it.section == section }) continue
            items.add(HomeItem(section, bits[1] == "1" || !section.canHide))
        }
        // Sections that are new since the layout was saved go to the end.
        for (section in HomeSection.values()) {
            if (items.none { it.section == section }) {
                items.add(HomeItem(section, section.defaultVisible))
            }
        }
        return items
    }

    fun save(context: Context, items: List<HomeItem>) {
        val text = items.joinToString(",") { "${it.section.key}:${if (it.visible) 1 else 0}" }
        Prefs.of(context).edit().putString(Prefs.HOME_LAYOUT, text).apply()
    }

    fun reset(context: Context) {
        Prefs.of(context).edit().remove(Prefs.HOME_LAYOUT).apply()
    }
}

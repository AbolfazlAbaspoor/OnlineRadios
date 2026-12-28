package com.abolfazl.onlineradios

import android.content.Context

/** The parts of the main screen. The order of this list is the default order. */
enum class HomeSection(
    val key: String,
    val titleRes: Int,  // string resource of the text shown; shown with S.t(titleRes)
    val canHide: Boolean,
    val defaultVisible: Boolean
) {
    STATUS("status", R.string.m_sec_status, true, true),
    SEARCH("search", R.string.m_sec_search, true, true),
    CHANNELS("channels", R.string.m_sec_channels, true, true),
    PLAYBACK("playback", R.string.m_sec_playback, true, true),
    SONG("song", R.string.m_sec_song, true, true),
    RECORD("record", R.string.r_sec_record, true, true),
    FILE("file", R.string.m_sec_file, true, true),
    VOLUME("volume", R.string.volume_label, true, true),
    SLEEP("sleep", R.string.sleep_timer, true, true),
    LINKS("links", R.string.m_sec_links, true, true),
    MORE("more", R.string.m_sec_more, false, true),
    QUIT("quit", R.string.quit, true, true)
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
        // More options is now the menu at the top of the screen, no longer a part of the main screen.
        items.removeAll { it.section == HomeSection.MORE }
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

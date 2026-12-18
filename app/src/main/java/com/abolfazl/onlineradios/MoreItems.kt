package com.abolfazl.onlineradios

import android.content.Context

/** The shortcuts of the More options screen. The user chooses which ones are shown. Settings is always there. */
enum class MoreItem(
    val key: String,
    val title: String,
    val canHide: Boolean,
    val defaultVisible: Boolean
) {
    SETTINGS("settings", "Settings", false, true),
    ACCOUNT("account", "Account and cloud backup", true, true),
    BACKUP_NOW("backup_now", "Back up to the cloud now", true, false),
    EQUALIZER("equalizer", "Equalizer and sound effects", true, true),
    LANGUAGES("languages", "Radio languages", true, false),
    SONGS("songs", "Saved songs", true, true),
    FAV_ORDER("fav_order", "Order of favorites", true, false),
    MY_LINKS("my_links", "My links", true, true),
    CHANGES("changes", "What is new", true, true),
    ALARM("alarm", "Radio alarm clock", true, true),
    HISTORY("history", "Listening history", true, true),
    HOME_LAYOUT("home_layout", "Home screen layout", true, false),
    SUGGEST("suggest", "Suggest a radio", true, true),
    REVIEW("review", "Review radio suggestions (owner)", true, true),
    JOIN("join", "Join the author channel", true, true)
}

object MoreItems {

    fun visible(context: Context): List<MoreItem> {
        val saved = Prefs.of(context).getString(Prefs.MORE_ITEMS, null)
        val keys = saved?.split(",")?.filter { it.isNotEmpty() }?.toSet()
        return MoreItem.values().filter { item ->
            (item != MoreItem.REVIEW || Review.isOwner(context)) &&
                (!item.canHide || (if (keys == null) item.defaultVisible else item.key in keys))
        }
    }

    fun save(context: Context, shown: Collection<MoreItem>) {
        Prefs.of(context).edit()
            .putString(Prefs.MORE_ITEMS, shown.joinToString(",") { it.key })
            .apply()
    }
}

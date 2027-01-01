package com.abolfazl.onlineradios

import android.content.Context

/** The shortcuts of the More options screen. The user chooses which ones are shown. Settings is always there. */
enum class MoreItem(
    val key: String,
    val titleRes: Int,  // string resource of the text shown; shown with S.t(titleRes)
    val canHide: Boolean,
    val defaultVisible: Boolean
) {
    SETTINGS("settings", R.string.settings, false, true),
    ACCOUNT("account", R.string.m_more_account, true, true),
    BACKUP_NOW("backup_now", R.string.m_more_backup_now, true, true),
    EQUALIZER("equalizer", R.string.m_more_equalizer, true, true),
    LANGUAGES("languages", R.string.m_more_languages, true, true),
    SONGS("songs", R.string.m_more_songs, true, true),
    RECORDINGS("recordings", R.string.r_more_recordings, true, true),
    HEALTH("health", R.string.h_more_health, true, true),
    FAV_ORDER("fav_order", R.string.m_more_fav_order, true, true),
    MY_LINKS("my_links", R.string.m_my_links, true, true),
    CHANGES("changes", R.string.m_more_changes, true, true),
    ALARM("alarm", R.string.m_more_alarm, true, true),
    HISTORY("history", R.string.m_more_history, true, true),
    HOME_LAYOUT("home_layout", R.string.m_more_home_layout, true, true),
    SUGGEST("suggest", R.string.m_more_suggest, true, true),
    REVIEW("review", R.string.m_more_review, true, true),
    PODCASTS("podcasts", R.string.nx_more_podcasts, true, true),
    FIND("find", R.string.nx_more_find, true, true),
    SONG_LOG("song_log", R.string.nx_more_log, true, true),
    SHARE_APP("share_app", R.string.sh_more_share, true, true),
    JOIN("join", R.string.m_more_join, true, true)
}

object MoreItems {

    fun visible(context: Context): List<MoreItem> {
        val saved = Prefs.of(context).getString(Prefs.MORE_ITEMS, null)
        val keys = saved?.split(",")?.filter { it.isNotEmpty() }?.toSet()
        // A shortcut that was added after the user chose their list is shown, until they decide about it.
        val seen = Prefs.of(context).getString(Prefs.MORE_ITEMS_SEEN, null)?.split(",")?.toSet()
            ?: MoreItem.values().filter { it.key != "recordings" && it.key != "health" }.map { it.key }.toSet()
        return MoreItem.values().filter { item ->
            (item != MoreItem.REVIEW || Review.isOwner(context)) &&
                (!item.canHide || (
                    if (keys == null) item.defaultVisible
                    else item.key in keys || (item.key !in seen && item.defaultVisible)
                    ))
        }
    }

    fun save(context: Context, shown: Collection<MoreItem>) {
        Prefs.of(context).edit()
            .putString(Prefs.MORE_ITEMS, shown.joinToString(",") { it.key })
            .putString(Prefs.MORE_ITEMS_SEEN, MoreItem.values().joinToString(",") { it.key })
            .apply()
    }
}

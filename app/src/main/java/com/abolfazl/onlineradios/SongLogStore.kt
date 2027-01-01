package com.abolfazl.onlineradios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Every song title the radios showed while this phone was playing, with the time. Newest first. Part of the backup. */
object SongLogStore {
    private const val MAX = 300

    fun load(context: Context): MutableList<Song> {
        val text = Prefs.of(context).getString(Prefs.SONG_LOG_JSON, null) ?: return mutableListOf()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Song(o.getString("title"), o.optString("radio"), o.optLong("time"))
            }.toMutableList()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(context: Context, list: List<Song>) {
        val array = JSONArray()
        for (s in list.take(MAX)) array.put(JSONObject().put("title", s.title).put("radio", s.radio).put("time", s.time))
        Prefs.of(context).edit().putString(Prefs.SONG_LOG_JSON, array.toString()).apply()
    }

    /** Adds a song, unless the same song of the same radio is already the newest one. */
    fun record(context: Context, title: String, radio: String) {
        if (!Prefs.of(context).getBoolean(Prefs.SONG_LOG, true)) return
        val list = load(context)
        val last = list.firstOrNull()
        if (last != null && last.title == title && last.radio == radio) return
        list.add(0, Song(title.trim(), radio, System.currentTimeMillis()))
        save(context, list)
    }
}

package com.abolfazl.onlineradios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class Song(val title: String, val radio: String, val time: Long)

/** The song notebook: songs the user saved while a radio played them. Part of the backup. */
object SongStore {
    private const val MAX = 500

    fun load(context: Context): MutableList<Song> {
        val text = Prefs.of(context).getString(Prefs.SONGS, null) ?: return mutableListOf()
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
        Prefs.of(context).edit().putString(Prefs.SONGS, array.toString()).apply()
    }

    /** Returns false when the same song of the same radio is already saved. The newest song is first. */
    fun add(context: Context, title: String, radio: String): Boolean {
        val list = load(context)
        if (list.any { it.title.equals(title, ignoreCase = true) && it.radio == radio }) return false
        list.add(0, Song(title.trim(), radio, System.currentTimeMillis()))
        save(context, list)
        return true
    }
}

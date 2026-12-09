package com.abolfazl.onlineradios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** The channels played last, newest first. Kept on the phone, and only while the user turned it on. */
object HistoryStore {

    private const val MAX = 100

    class Entry(val name: String, val url: String, val time: Long)

    fun list(context: Context): List<Entry> {
        val text = Prefs.of(context).getString(Prefs.HISTORY, null) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).mapNotNull { i ->
                val item = array.optJSONObject(i) ?: return@mapNotNull null
                val url = item.optString("url")
                if (url.isEmpty()) null else Entry(item.optString("name", url), url, item.optLong("time"))
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun record(context: Context, name: String, url: String) {
        val kept = list(context).filter { it.url != url }
        val all = listOf(Entry(name, url, System.currentTimeMillis())) + kept
        val array = JSONArray()
        for (entry in all.take(MAX)) {
            array.put(JSONObject().put("name", entry.name).put("url", entry.url).put("time", entry.time))
        }
        Prefs.of(context).edit().putString(Prefs.HISTORY, array.toString()).apply()
    }

    fun clear(context: Context) {
        Prefs.of(context).edit().remove(Prefs.HISTORY).apply()
    }
}

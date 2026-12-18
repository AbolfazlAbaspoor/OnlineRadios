package com.abolfazl.onlineradios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class MyLink(val name: String, val url: String)

/**
 * The personal links of the user. They are kept apart from the radio list of the app, which only the owner
 * changes (everybody else can only suggest a radio). The order is the order of the list, and it is saved
 * in the settings, so it is part of the backup.
 */
object MyLinksStore {

    fun load(context: Context): MutableList<MyLink> {
        val text = Prefs.of(context).getString(Prefs.MY_LINKS, null) ?: return mutableListOf()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                MyLink(o.optString("name"), o.getString("url"))
            }.toMutableList()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(context: Context, list: List<MyLink>) {
        val array = JSONArray()
        for (l in list) array.put(JSONObject().put("name", l.name).put("url", l.url))
        Prefs.of(context).edit().putString(Prefs.MY_LINKS, array.toString()).apply()
    }

    /** A name for a link written without one: the address of the site. */
    fun nameFor(url: String): String =
        url.substringAfter("://").substringBefore('/').substringBefore(':').removePrefix("www.").ifEmpty { "My link" }

    /**
     * Checks a link before it is saved. Returns the reason in words, or null when it is fine.
     * [except] is the position of the link being edited, which does not count as a duplicate of itself.
     */
    fun problem(context: Context, url: String, except: Int = -1): String? {
        if (!url.startsWith("http://") && !url.startsWith("https://")) return "The link must start with http:// or https://"
        if (url.length > 500 || url.any { it.isWhitespace() }) return "The link has spaces or is too long"
        val key = ChannelStore.normalize(url)
        load(context).forEachIndexed { i, l ->
            if (i != except && ChannelStore.normalize(l.url) == key) return "You already saved this link as ${l.name}"
        }
        if (ChannelStore.isKnown(context, url)) return "This radio is already in the list of the app. Play it from there"
        return null
    }
}

package com.abolfazl.onlineradios

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.util.concurrent.TimeUnit

class Podcast(val name: String, val url: String)
class Episode(val title: String, val url: String, val date: String, val duration: String)
class Feed(val title: String, val episodes: List<Episode>)

/** The podcasts the person follows. Kept in the settings, so they are part of the backup. */
object PodcastStore {

    fun load(context: Context): MutableList<Podcast> {
        val text = Prefs.of(context).getString(Prefs.PODCASTS, null) ?: return mutableListOf()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                Podcast(o.optString("name"), o.getString("url"))
            }.toMutableList()
        } catch (e: Exception) {
            mutableListOf()
        }
    }

    fun save(context: Context, list: List<Podcast>) {
        val array = JSONArray()
        for (p in list) array.put(JSONObject().put("name", p.name).put("url", p.url))
        Prefs.of(context).edit().putString(Prefs.PODCASTS, array.toString()).apply()
    }
}

/** Reads a podcast RSS feed. Call it from a background thread. */
object FeedReader {

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .followSslRedirects(true)
        .build()

    private const val MAX_EPISODES = 100

    fun read(url: String): Feed {
        val request = Request.Builder().url(url).header("User-Agent", "OnlineRadios").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IllegalStateException("HTTP " + response.code)
            val stream = response.body?.byteStream() ?: throw IllegalStateException("empty")
            val parser = android.util.Xml.newPullParser()
            parser.setInput(stream, null)
            var feedTitle = ""
            var inItem = false
            var title = ""
            var enclosure = ""
            var date = ""
            var duration = ""
            val episodes = ArrayList<Episode>()
            var event = parser.eventType
            while (event != XmlPullParser.END_DOCUMENT && episodes.size < MAX_EPISODES) {
                if (event == XmlPullParser.START_TAG) {
                    when (parser.name) {
                        "item" -> {
                            inItem = true
                            title = ""; enclosure = ""; date = ""; duration = ""
                        }
                        "title" -> {
                            val text = parser.nextText().trim()
                            if (inItem) { if (title.isEmpty()) title = text } else if (feedTitle.isEmpty()) feedTitle = text
                        }
                        "enclosure" -> if (inItem && enclosure.isEmpty()) enclosure = parser.getAttributeValue(null, "url").orEmpty()
                        "pubDate" -> if (inItem) date = parser.nextText().trim().take(16)
                        "itunes:duration" -> if (inItem) duration = parser.nextText().trim()
                    }
                } else if (event == XmlPullParser.END_TAG && parser.name == "item") {
                    if (enclosure.startsWith("http")) episodes.add(Episode(title.ifEmpty { enclosure }, enclosure, date, duration))
                    inItem = false
                }
                event = parser.next()
            }
            if (feedTitle.isEmpty() && episodes.isEmpty()) throw IllegalStateException("not a podcast feed")
            return Feed(feedTitle, episodes)
        }
    }
}

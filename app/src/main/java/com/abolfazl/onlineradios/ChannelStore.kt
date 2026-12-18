package com.abolfazl.onlineradios

import android.content.Context
import android.net.ConnectivityManager
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

data class SyncResult(val ok: Boolean, val message: String, val count: Int = 0)

/**
 * Keeps the channel list. The list is downloaded from the fixed addresses in Prefs.SOURCES
 * (managed by the app owner). The built-in channels are used only until the first download.
 */
object ChannelStore {

    private const val FILE_NAME = "channels_remote.json"
    private const val MAX_BYTES = 1_000_000
    private val executor = Executors.newSingleThreadExecutor()

    // ------------------------------------------------------------ Reading

    fun getChannels(context: Context): List<Channel> {
        val remote = loadRemote(context)
        if (remote.isEmpty()) return BUILTIN_CHANNELS
        // The downloaded list is the whole list: a channel removed there is gone here too.
        return remote.distinctBy { it.url }
    }

    /** The same radio written in different ways gives the same text: http/https, capitals, a last slash. */
    fun normalize(url: String): String =
        url.trim().lowercase().removePrefix("https://").removePrefix("http://").removePrefix("www.").trimEnd('/')

    /** True when this link is already in the radio list of the app. */
    fun isKnown(context: Context, url: String): Boolean {
        val key = normalize(url)
        return getChannels(context).any { normalize(it.url) == key }
    }

    /** Languages the user can pick from: those found in the list, plus a few common ones. */
    fun knownLanguages(context: Context): List<String> {
        val found = getChannels(context).map { it.language }.filter { it.isNotBlank() }
        val all = LinkedHashMap<String, String>()
        for (name in found + listOf("Persian", "English", "Arabic", "Turkish", "Kurdish")) {
            all.putIfAbsent(name.lowercase(), name)
        }
        return all.values.sorted()
    }

    /** Applies the language choice from the settings. Channels without a language are always shown. */
    fun filterByLanguage(context: Context, list: List<Channel>): List<Channel> {
        val prefs = Prefs.of(context)
        if (prefs.getBoolean(Prefs.ALL_LANGUAGES, false)) return list
        val wanted = prefs.getStringSet(Prefs.LANGUAGES, emptySet()).orEmpty().map { it.lowercase() }
        if (wanted.isEmpty()) return list
        return list.filter { it.language.isBlank() || it.language.lowercase() in wanted }
    }

    private fun loadRemote(context: Context): List<Channel> {
        val file = File(context.filesDir, FILE_NAME)
        if (!file.exists()) return emptyList()
        return try {
            val array = JSONArray(file.readText())
            val list = mutableListOf<Channel>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val url = item.optString("url")
                if (url.startsWith("http")) {
                    list.add(
                        Channel(
                            item.optString("name", url), url,
                            item.optString("language"), item.optString("category")
                        )
                    )
                }
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    private fun saveRemote(context: Context, channels: List<Channel>) {
        val array = JSONArray()
        for (channel in channels) {
            array.put(
                JSONObject().put("name", channel.name).put("url", channel.url)
                    .put("language", channel.language).put("category", channel.category)
            )
        }
        File(context.filesDir, FILE_NAME).writeText(array.toString())
    }

    /** Forgets the downloaded list, so only the built-in channels remain. */
    fun resetRemote(context: Context) {
        File(context.filesDir, FILE_NAME).delete()
        Prefs.of(context).edit()
            .remove(Prefs.LAST_SYNC_TIME)
            .remove(Prefs.LAST_SYNC_COUNT)
            .apply()
    }

    fun lastSyncSummary(context: Context): String {
        val prefs = Prefs.of(context)
        val time = prefs.getLong(Prefs.LAST_SYNC_TIME, 0L)
        if (time == 0L) return "Never updated. Using the built-in channels."
        val whenText = DateFormat.getDateTimeInstance().format(Date(time))
        return "$whenText, ${prefs.getInt(Prefs.LAST_SYNC_COUNT, 0)} channels downloaded"
    }

    fun isConnectionMetered(context: Context): Boolean {
        val manager = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return manager.isActiveNetworkMetered
    }

    // ------------------------------------------------------------ Syncing

    /** Downloads and saves the list. Blocks, so never call it from the main thread. */
    fun sync(context: Context): SyncResult {
        val sources = Prefs.SOURCES
        val merged = LinkedHashMap<String, Channel>()   // the same link is kept only once
        var lastError = "No channels were found on that page"
        var failedSources = 0
        for (source in sources) {
            var found = false
            for (address in candidateAddresses(source)) {
                try {
                    val channels = parse(download(address))
                    if (channels.isEmpty()) continue
                    for (channel in channels) merged.putIfAbsent(channel.url, channel)
                    found = true
                    break
                } catch (e: Exception) {
                    lastError = "Could not update the list: ${e.message ?: e.javaClass.simpleName}"
                }
            }
            if (!found) failedSources++
        }
        if (merged.isEmpty()) return SyncResult(false, lastError)

        val channels = merged.values.toList()
        saveRemote(context, channels)
        Prefs.of(context).edit()
            .putLong(Prefs.LAST_SYNC_TIME, System.currentTimeMillis())
            .putInt(Prefs.LAST_SYNC_COUNT, channels.size)
            .apply()
        val note = if (failedSources > 0) " ($failedSources of ${sources.size} addresses failed)" else ""
        return SyncResult(true, "Channel list updated: ${channels.size} channels$note", channels.size)
    }

    /** Runs [sync] on a background thread and calls [onDone] on the main thread. */
    fun syncAsync(context: Context, onDone: (SyncResult) -> Unit) {
        val app = context.applicationContext
        val mainHandler = Handler(Looper.getMainLooper())
        executor.execute {
            val result = sync(app)
            mainHandler.post { onDone(result) }
        }
    }

    /**
     * Lets the user paste the normal address of a GitHub page:
     *  - github.com/user/repo/blob/main/channels.txt  ->  the raw text of that file
     *  - gist.github.com/user/id                      ->  the raw text of that gist
     * Any other address is used as it is.
     */
    /**
     * The addresses to try, in order. The home page of a GitHub project
     * (github.com/user/repo or .../tree/branch) means the file channels.txt in it,
     * or channels.json or channels.m3u if there is no channels.txt.
     */
    fun candidateAddresses(address: String): List<String> {
        val clean = address.substringBefore('#').substringBefore('?')
        val repo = Regex(
            "^https?://(?:www\\.)?github\\.com/([^/]+)/([^/]+?)(?:\\.git)?(?:/tree/([^/]+))?/?$",
            RegexOption.IGNORE_CASE
        ).find(clean)
        if (repo != null) {
            val (user, name, branch) = repo.destructured
            val ref = branch.ifEmpty { "HEAD" }
            return listOf("channels.txt", "channels.json", "channels.m3u")
                .map { "https://raw.githubusercontent.com/$user/$name/$ref/$it" }
        }
        return listOf(normalizeAddress(address))
    }

    fun normalizeAddress(address: String): String {
        val blob = Regex("^https?://(?:www\\.)?github\\.com/([^/]+)/([^/]+)/blob/(.+)$", RegexOption.IGNORE_CASE)
            .find(address.substringBefore('#').substringBefore('?'))
        if (blob != null) {
            val (user, repo, rest) = blob.destructured
            return "https://raw.githubusercontent.com/$user/$repo/$rest"
        }
        val gist = Regex("^https?://gist\\.github\\.com/([^/]+)/([0-9a-fA-F]+)/?$", RegexOption.IGNORE_CASE)
            .find(address.substringBefore('#').substringBefore('?'))
        if (gist != null) {
            val (user, id) = gist.destructured
            return "https://gist.githubusercontent.com/$user/$id/raw"
        }
        return address
    }

    private fun download(address: String): String {
        var current = address
        for (attempt in 0 until 5) {
            val connection = URL(current).openConnection() as HttpURLConnection
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.instanceFollowRedirects = false
            connection.setRequestProperty("User-Agent", "OnlineRadios")
            try {
                val code = connection.responseCode
                if (code in 300..399) {
                    val location = connection.getHeaderField("Location")
                        ?: throw Exception("the server redirected without an address")
                    current = URL(URL(current), location).toString()
                    continue
                }
                if (code != 200) throw Exception("the server answered with code $code")
                return readLimited(connection.inputStream)
            } finally {
                connection.disconnect()
            }
        }
        throw Exception("too many redirects")
    }

    private fun readLimited(input: InputStream): String {
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(8192)
        input.use {
            while (true) {
                val n = it.read(buffer)
                if (n < 0) break
                out.write(buffer, 0, n)
                if (out.size() > MAX_BYTES) throw Exception("the page is too large")
            }
        }
        return out.toString("UTF-8")
    }

    // ------------------------------------------------------------ Parsing

    /**
     * Understands three formats:
     *  - JSON: [{"name": "...", "url": "...", "language": "...", "category": "..."}]  or  {"channels": [ ... ]}
     *  - M3U playlists (#EXTINF lines)
     *  - plain text, one channel per line: "name | link | language | category", "name, link" or just "link"
     */
    fun parse(text: String): List<Channel> {
        val clean = text.trim().removePrefix("﻿")
        val fromJson = if (clean.startsWith("[") || clean.startsWith("{")) parseJson(clean) else null
        return (fromJson ?: parseLines(clean)).distinctBy { it.url }
    }

    private fun parseJson(text: String): List<Channel>? {
        return try {
            val array: JSONArray = if (text.startsWith("[")) {
                JSONArray(text)
            } else {
                JSONObject(text).optJSONArray("channels") ?: return null
            }
            val list = mutableListOf<Channel>()
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val url = item.optString("url").trim()
                if (url.startsWith("http://") || url.startsWith("https://")) {
                    val name = item.optString("name").trim().ifEmpty { nameFromUrl(url) }
                    list.add(
                        Channel(
                            name, url,
                            item.optString("language").trim(), item.optString("category").trim()
                        )
                    )
                }
            }
            list
        } catch (e: Exception) {
            null
        }
    }

    private fun parseLines(text: String): List<Channel> {
        val list = mutableListOf<Channel>()
        val linkStart = Regex("https?://", RegexOption.IGNORE_CASE)
        var pendingName: String? = null
        var pendingLanguage = ""
        var pendingCategory = ""
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.isEmpty()) continue
            if (line.startsWith("#EXTINF", ignoreCase = true)) {
                pendingName = line.substringAfterLast(',', "").trim().ifEmpty { null }
                pendingLanguage = Regex("tvg-language=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
                    .find(line)?.groupValues?.get(1)?.trim().orEmpty()
                pendingCategory = Regex("group-title=\"([^\"]*)\"", RegexOption.IGNORE_CASE)
                    .find(line)?.groupValues?.get(1)?.trim().orEmpty()
                continue
            }
            if (line.startsWith("#") || line.startsWith("//")) continue

            val start = linkStart.find(line)?.range?.first ?: continue
            val url = line.substring(start).split(Regex("\\s+"))[0].trimEnd('|', ',', ';')
            val nameInLine = line.substring(0, start).trim().trimEnd('|', ',', ';', ':', '-').trim()
            val name = nameInLine.ifEmpty { pendingName ?: nameFromUrl(url) }
            // Text format:  name | link | language | category   (language and category are optional)
            val tail = line.substring(start + url.length).split('|').drop(1).map { it.trim() }
            val language = tail.getOrNull(0).orEmpty().ifEmpty { pendingLanguage }
            val category = tail.getOrNull(1).orEmpty().ifEmpty { pendingCategory }
            pendingName = null
            pendingLanguage = ""
            pendingCategory = ""
            list.add(Channel(name, url, language, category))
        }
        return list
    }

    private fun nameFromUrl(url: String): String =
        try {
            URL(url).host
        } catch (e: Exception) {
            url
        }
}

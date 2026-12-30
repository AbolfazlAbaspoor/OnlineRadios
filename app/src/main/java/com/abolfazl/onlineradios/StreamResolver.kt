package com.abolfazl.onlineradios

import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Many radio links are not the stream itself but a small playlist (.pls, .m3u, .asx, .xspf) that
 * holds the real address. This finds the real address, and tells when the stream is HLS (.m3u8).
 * It never throws: when anything goes wrong the original link is used as it is.
 * It makes network calls, so it must run on a background thread.
 */
object StreamResolver {

    class Resolved(val url: String, val hls: Boolean)

    private class Step(val next: String?, val hls: Boolean)

    private val client = OkHttpClient.Builder()
        .connectTimeout(8, TimeUnit.SECONDS)
        .readTimeout(8, TimeUnit.SECONDS)
        .callTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun path(url: String) = url.substringBefore('#').substringBefore('?').lowercase()

    fun resolve(url: String): Resolved {
        var current = url
        for (round in 0 until 3) {
            val step = try {
                once(current)
            } catch (e: Exception) {
                null
            } ?: return Resolved(current, path(current).endsWith(".m3u8"))
            val next = step.next ?: return Resolved(current, step.hls)
            current = next
        }
        return Resolved(current, path(current).endsWith(".m3u8"))
    }

    private fun once(url: String): Step? {
        val p = path(url)
        if (p.endsWith(".m3u8")) return Step(null, true)
        val request = Request.Builder().url(url).header("User-Agent", "OnlineRadios").get().build()
        client.newCall(request).execute().use { response ->
            if (!response.isSuccessful) return null
            val type = response.header("Content-Type").orEmpty().lowercase()
            val byType = type.contains("mpegurl") || type.contains("scpls") || type.contains("pls+xml") ||
                type.contains("x-ms-asf") || type.contains("video/x-ms-wax") || type.contains("asx") || type.contains("xspf")
            val byName = p.endsWith(".pls") || p.endsWith(".m3u") || p.endsWith(".asx") || p.endsWith(".xspf")
            val isAudio = type.startsWith("audio/") && !type.contains("mpegurl") && !type.contains("scpls")
            if (isAudio || !(byType || byName)) return Step(null, false)
            if (type.contains("apple.mpegurl") || type.contains("application/x-mpegurl")) return Step(null, true)

            val text = response.peekBody(65536).string()
            if (text.contains("#EXT-X-")) return Step(null, true) // an HLS playlist, played as it is

            val found = Regex("(?im)^\\s*File\\d*\\s*=\\s*(\\S+)").find(text)?.groupValues?.get(1)
                ?: Regex("(?i)<location>\\s*([^<\\s]+)\\s*</location>").find(text)?.groupValues?.get(1)
                ?: Regex("(?i)href\\s*=\\s*[\"']([^\"']+)[\"']").find(text)?.groupValues?.get(1)
                ?: text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") && !it.startsWith("[") && !it.contains("=") }
                ?: return null
            val target = response.request.url.resolve(found)?.toString() ?: return null
            return if (target.startsWith("http://") || target.startsWith("https://")) Step(target, false) else null
        }
    }
}

/** One link of a playlist that holds several. */
class PlaylistEntry(val name: String, val url: String)

/** Opens a playlist file (.m3u, .pls, .asx, .xspf) and lists every link in it. Null when it holds fewer than two. */
object PlaylistReader {

    private val client = okhttp3.OkHttpClient.Builder()
        .connectTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .readTimeout(8, java.util.concurrent.TimeUnit.SECONDS)
        .callTimeout(15, java.util.concurrent.TimeUnit.SECONDS)
        .build()

    private fun path(url: String) = url.substringBefore('#').substringBefore('?').lowercase()

    /** True when the address looks like a playlist file. Only then is it opened to look inside. */
    fun looksLikePlaylist(url: String): Boolean {
        val p = path(url)
        return p.endsWith(".m3u") || p.endsWith(".m3u8") || p.endsWith(".pls") || p.endsWith(".asx") || p.endsWith(".xspf")
    }

    private fun clean(text: String) = text.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").trim()

    fun read(url: String): List<PlaylistEntry>? {
        return try {
            val request = okhttp3.Request.Builder().url(url).header("User-Agent", "OnlineRadios").get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val text = response.peekBody(1_000_000).string()
                // HLS lists the pieces of one stream, not several radios.
                if (text.contains("#EXT-X-")) return null
                val p = path(url)
                val raw = ArrayList<Pair<String, String>>()
                if (p.endsWith(".pls") || text.trimStart().startsWith("[playlist]", ignoreCase = true)) {
                    val files = HashMap<Int, String>()
                    val titles = HashMap<Int, String>()
                    for (line in text.lines()) {
                        val m = Regex("(?i)^(file|title)(\\d+)=(.*)$").find(line.trim()) ?: continue
                        val n = m.groupValues[2].toIntOrNull() ?: continue
                        if (m.groupValues[1].lowercase() == "file") files[n] = m.groupValues[3].trim() else titles[n] = m.groupValues[3].trim()
                    }
                    for (n in files.keys.sorted()) raw.add(Pair(titles[n].orEmpty(), files.getValue(n)))
                } else if (p.endsWith(".asx") || text.contains("<asx", ignoreCase = true)) {
                    for (block in Regex("(?is)<entry>(.*?)</entry>").findAll(text)) {
                        val b = block.groupValues[1]
                        val title = Regex("(?is)<title>(.*?)</title>").find(b)?.groupValues?.get(1).orEmpty()
                        val href = Regex("(?i)href\\s*=\\s*[\"']([^\"']+)[\"']").find(b)?.groupValues?.get(1) ?: continue
                        raw.add(Pair(clean(title), clean(href)))
                    }
                } else if (p.endsWith(".xspf") || (text.contains("<playlist", true) && text.contains("<track", true))) {
                    for (block in Regex("(?is)<track>(.*?)</track>").findAll(text)) {
                        val b = block.groupValues[1]
                        val title = Regex("(?is)<title>(.*?)</title>").find(b)?.groupValues?.get(1).orEmpty()
                        val loc = Regex("(?is)<location>(.*?)</location>").find(b)?.groupValues?.get(1) ?: continue
                        raw.add(Pair(clean(title), clean(loc)))
                    }
                } else {
                    var title = ""
                    for (line in text.lines().map { it.trim() }) {
                        if (line.isEmpty()) continue
                        if (line.startsWith("#EXTINF", ignoreCase = true)) {
                            title = line.substringAfter(",", "").trim()
                        } else if (!line.startsWith("#")) {
                            raw.add(Pair(title, line))
                            title = ""
                        }
                    }
                }
                val seen = HashSet<String>()
                val result = ArrayList<PlaylistEntry>()
                for ((name, link) in raw) {
                    val absolute = try {
                        java.net.URI(url).resolve(link).toString()
                    } catch (e: Exception) {
                        link
                    }
                    if (!(absolute.startsWith("http://") || absolute.startsWith("https://"))) continue
                    if (!seen.add(absolute)) continue
                    result.add(PlaylistEntry(name, absolute))
                }
                if (result.size >= 2) result else null
            }
        } catch (e: Exception) {
            null
        }
    }
}

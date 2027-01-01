package com.abolfazl.onlineradios

import android.content.Context
import org.json.JSONObject

/** What the app remembers for each radio or file: its own volume, and the place in an audio file. Part of the backup. */
object RadioMemory {

    private fun read(context: Context, key: String): JSONObject =
        try {
            JSONObject(Prefs.of(context).getString(key, null) ?: "{}")
        } catch (e: Exception) {
            JSONObject()
        }

    private fun write(context: Context, key: String, json: JSONObject, max: Int) {
        // The oldest entries go first when the list is long.
        while (json.length() > max) {
            val first = json.keys().asSequence().firstOrNull() ?: break
            json.remove(first)
        }
        Prefs.of(context).edit().putString(key, json.toString()).apply()
    }

    private fun ownVolumeOn(context: Context): Boolean {
        val prefs = Prefs.of(context)
        return prefs.getString(Prefs.VOLUME_MODE, "system") == "app" && prefs.getBoolean(Prefs.PER_RADIO_VOLUME, true)
    }

    /** Called when a radio starts: the volume this radio had last time is set, if the app's own volume is used. */
    fun applyVolume(context: Context, url: String): Int? {
        if (!ownVolumeOn(context)) return null
        val json = read(context, Prefs.RADIO_VOLUMES)
        if (!json.has(url)) return null
        val v = json.optInt(url, 100).coerceIn(0, 100)
        Prefs.of(context).edit().putInt(Prefs.APP_VOLUME, v).apply()
        return v
    }

    fun rememberVolume(context: Context, url: String, volume: Int) {
        if (url.isEmpty() || !ownVolumeOn(context)) return
        val json = read(context, Prefs.RADIO_VOLUMES)
        json.remove(url)
        json.put(url, volume)
        write(context, Prefs.RADIO_VOLUMES, json, 300)
    }

    fun position(context: Context, url: String): Long = read(context, Prefs.FILE_POSITIONS).optLong(url, 0L)

    fun rememberPosition(context: Context, url: String, positionMs: Long) {
        val json = read(context, Prefs.FILE_POSITIONS)
        json.remove(url)
        if (positionMs > 5000) json.put(url, positionMs)
        write(context, Prefs.FILE_POSITIONS, json, 200)
    }
}

package com.abolfazl.onlineradios

import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

/**
 * Everything personal that can be moved between phones: the settings and the lists the app keeps
 * in its settings (favorites, last channel, languages, volume, colors, layout, sound effects, history ...).
 * New settings are included automatically. Only temporary state and cloud account data are left out.
 */
object BackupData {

    private const val FORMAT_VERSION = 2

    // Temporary or specific to this phone. Everything starting with "cloud_" is left out too.
    private val EXCLUDED = setOf(
        Prefs.SLEEP_DEADLINE,        // a timer that is running now
        Prefs.LAST_SYNC_TIME,        // when this phone last downloaded the channel list
        Prefs.LAST_SYNC_COUNT,
        Prefs.DEFAULTS_VERSION,
        Prefs.EQ_CAPS                // what this phone's equalizer offers
    )

    class Parsed(
        val updatedAt: Long,
        val deviceId: String,
        val deviceName: String,
        val settings: JSONObject
    )

    fun isBackedUp(key: String): Boolean = key !in EXCLUDED && !key.startsWith("cloud_")

    fun deviceId(context: Context): String {
        val prefs = Prefs.of(context)
        var id = prefs.getString(Prefs.CLOUD_DEVICE_ID, null)
        if (id.isNullOrEmpty()) {
            id = UUID.randomUUID().toString()
            prefs.edit().putString(Prefs.CLOUD_DEVICE_ID, id).apply()
        }
        return id
    }

    /** The whole backup as JSON text. */
    fun collect(context: Context): String {
        val prefs = Prefs.of(context)
        val historyOn = prefs.getBoolean(Prefs.HISTORY_ENABLED, false)
        val settings = JSONObject()
        for ((key, value) in prefs.all) {
            if (!isBackedUp(key)) continue
            if (key == Prefs.HISTORY && !historyOn) continue   // history only while its switch is on
            val entry = JSONObject()
            when (value) {
                is Boolean -> entry.put("type", "boolean").put("value", value)
                is Int -> entry.put("type", "int").put("value", value)
                is Long -> entry.put("type", "long").put("value", value)
                is Float -> entry.put("type", "float").put("value", value.toDouble())
                is String -> entry.put("type", "string").put("value", value)
                is Set<*> -> entry.put("type", "set").put("value", JSONArray(value.map { it.toString() }))
                else -> continue
            }
            settings.put(key, entry)
        }
        return JSONObject()
            .put("app", "online-radios")
            .put("version", FORMAT_VERSION)
            .put("updatedAt", System.currentTimeMillis())
            .put("deviceId", deviceId(context))
            .put("deviceName", Build.MODEL ?: "")
            .put("settings", settings)
            .toString()
    }

    fun parse(text: String): Parsed {
        val root = JSONObject(text)
        if (root.optString("app") != "online-radios") {
            throw IllegalStateException("this is not a backup of this app")
        }
        return Parsed(
            root.optLong("updatedAt", 0L),
            root.optString("deviceId"),
            root.optString("deviceName"),
            root.getJSONObject("settings")
        )
    }

    /** Puts the saved settings on this phone. Returns how many were applied. */
    fun apply(context: Context, parsed: Parsed): Int {
        val editor = Prefs.of(context).edit()
        var count = 0
        for (key in parsed.settings.keys()) {
            if (!isBackedUp(key)) continue
            val entry = parsed.settings.optJSONObject(key) ?: continue
            when (entry.optString("type")) {
                "boolean" -> editor.putBoolean(key, entry.getBoolean("value"))
                "int" -> editor.putInt(key, entry.getInt("value"))
                "long" -> editor.putLong(key, entry.getLong("value"))
                "float" -> editor.putFloat(key, entry.getDouble("value").toFloat())
                "string" -> editor.putString(key, entry.getString("value"))
                "set" -> {
                    val array = entry.getJSONArray("value")
                    editor.putStringSet(key, (0 until array.length()).map { array.getString(it) }.toSet())
                }
                else -> continue
            }
            count++
        }
        editor.commit()
        RadioApp.applyTheme(context)
        SyncScheduler.apply(context)
        return count
    }
}

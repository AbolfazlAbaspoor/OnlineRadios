package com.abolfazl.onlineradios

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar

/**
 * One radio alarm. [days] is a bit mask (bit 0 = Monday ... bit 6 = Sunday); 0 means "once".
 * The alarms are saved in the normal settings, so they are part of the backup.
 */
data class Alarm(
    val id: Int,
    val hour: Int,
    val minute: Int,
    val days: Int,
    val name: String,
    val url: String,
    val enabled: Boolean,
    val stopAfter: Int = 0, // minutes; 0 = keep playing. For a recording alarm: how long to record
    val record: Boolean = false, // also record the radio
    val recordMinutes: Int = 30, // how long to record
    val play: Boolean = true // play the radio (an alarm can play, record, or both)
) {
    fun timeText(): String = String.format("%02d:%02d", hour, minute)

    fun daysText(): String {
        if (days == 0) return S.t(R.string.pl_once)
        if (days == 127) return S.t(R.string.pl_every_day)
        val names = listOf(
            S.t(R.string.pl_day_mon_s), S.t(R.string.pl_day_tue_s), S.t(R.string.pl_day_wed_s), S.t(R.string.pl_day_thu_s),
            S.t(R.string.pl_day_fri_s), S.t(R.string.pl_day_sat_s), S.t(R.string.pl_day_sun_s)
        )
        return names.filterIndexed { i, _ -> days and (1 shl i) != 0 }.joinToString(S.t(R.string.pl_day_sep))
    }

    fun description(): String {
        val parts = mutableListOf(timeText(), daysText(), name)
        if (play && stopAfter > 0) parts.add(S.t(R.string.pl_stops_after, stopAfter))
        if (record) parts.add(S.t(R.string.sr_records_for, recordMinutes))
        parts.add(S.t(if (enabled) R.string.pl_on else R.string.pl_off))
        return parts.joinToString(S.t(R.string.pl_sep))
    }

    /** The next moment this alarm rings, after [from]. */
    fun nextTime(from: Long = System.currentTimeMillis()): Long {
        val cal = Calendar.getInstance()
        for (offset in 0..7) {
            cal.timeInMillis = from
            cal.add(Calendar.DAY_OF_YEAR, offset)
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0)
            cal.set(Calendar.MILLISECOND, 0)
            if (cal.timeInMillis <= from) continue
            // Calendar: Sunday = 1 ... Saturday = 7. Bit 0 = Monday.
            val bit = (cal.get(Calendar.DAY_OF_WEEK) + 5) % 7
            if (days == 0 || days and (1 shl bit) != 0) return cal.timeInMillis
        }
        return from + 24L * 60 * 60 * 1000
    }
}

object AlarmStore {

    fun load(context: Context): List<Alarm> {
        val text = Prefs.of(context).getString(Prefs.ALARMS, null) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).map { i ->
                val o = array.getJSONObject(i)
                val record = o.optBoolean("record", false)
                // An alarm saved by the first recording version had "record" only, with the length in stopAfter.
                val playsToo = o.optBoolean("play", !record)
                val oldLength = o.optInt("stopAfter", 0)
                Alarm(
                    o.getInt("id"), o.getInt("hour"), o.getInt("minute"), o.optInt("days", 0),
                    o.optString("name"), o.getString("url"), o.optBoolean("enabled", true),
                    if (o.has("play") || !record) oldLength else 0,
                    record,
                    o.optInt("recordMinutes", if (record && !o.has("play")) oldLength.coerceAtLeast(15) else 30),
                    playsToo
                )
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, alarms: List<Alarm>) {
        val array = JSONArray()
        for (a in alarms) {
            array.put(
                JSONObject().put("id", a.id).put("hour", a.hour).put("minute", a.minute)
                    .put("days", a.days).put("name", a.name).put("url", a.url).put("enabled", a.enabled).put("stopAfter", a.stopAfter).put("record", a.record).put("recordMinutes", a.recordMinutes).put("play", a.play)
            )
        }
        Prefs.of(context).edit().putString(Prefs.ALARMS, array.toString()).apply()
        AlarmScheduler.scheduleAll(context)
    }

    fun newId(alarms: List<Alarm>): Int = (alarms.maxOfOrNull { it.id } ?: 0) + 1

    fun upsert(context: Context, alarm: Alarm) {
        val list = load(context).toMutableList()
        val index = list.indexOfFirst { it.id == alarm.id }
        if (index >= 0) list[index] = alarm else list.add(alarm)
        save(context, list.sortedWith(compareBy({ it.hour }, { it.minute })))
    }

    fun delete(context: Context, id: Int) {
        save(context, load(context).filter { it.id != id })
    }
}

package com.abolfazl.onlineradios

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Sets the radio alarms in Android's alarm clock. setAlarmClock needs no special permission, rings on time
 * even in battery saving, and Android shows it as the next alarm.
 */
object AlarmScheduler {

    const val ACTION_RING = "com.abolfazl.onlineradios.ALARM_RING"
    const val EXTRA_ID = "alarm_id"

    private fun ringIntent(context: Context, id: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context, id,
            Intent(context, AlarmReceiver::class.java).setAction(ACTION_RING).putExtra(EXTRA_ID, id),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    private fun showIntent(context: Context): PendingIntent =
        PendingIntent.getActivity(
            context, 0, Intent(context, AlarmActivity::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

    /** Cancels every alarm and sets the ones that are on. Safe to call at any time. */
    fun scheduleAll(context: Context) {
        val app = context.applicationContext
        val manager = app.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        // Cancel up to the highest id that ever existed, including alarms that were deleted.
        val alarms = AlarmStore.load(app)
        val known = Prefs.of(app).getInt(Prefs.ALARM_MAX_ID, 0)
        val highest = maxOf(known, alarms.maxOfOrNull { it.id } ?: 0)
        for (id in 1..highest) manager.cancel(ringIntent(app, id))
        Prefs.of(app).edit().putInt(Prefs.ALARM_MAX_ID, highest).apply()
        for (alarm in alarms) {
            if (!alarm.enabled) continue
            try {
                manager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(alarm.nextTime(), showIntent(app)),
                    ringIntent(app, alarm.id)
                )
            } catch (e: SecurityException) {
                // Should not happen for setAlarmClock; the alarm is skipped rather than crashing the app.
            }
        }
    }

    /** Called when an alarm rings: a one-time alarm turns itself off, a repeating one is set again. */
    fun afterRing(context: Context, id: Int): Alarm? {
        val alarms = AlarmStore.load(context)
        val alarm = alarms.firstOrNull { it.id == id } ?: return null
        if (alarm.days == 0) {
            AlarmStore.save(context, alarms.map { if (it.id == id) it.copy(enabled = false) else it })
        } else {
            scheduleAll(context)
        }
        return alarm
    }
}

class AlarmReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.applicationContext
        when (intent.action) {
            AlarmScheduler.ACTION_RING -> {
                val alarm = AlarmScheduler.afterRing(app, intent.getIntExtra(AlarmScheduler.EXTRA_ID, -1)) ?: return
                if (!alarm.enabled) return
                // An alarm can play, record, or do both. Each one is a command to the player service.
                if (alarm.record) {
                    val record = Intent(app, PlaybackService::class.java)
                        .setAction(PlaybackService.ACTION_RECORD_SCHEDULED)
                        .putExtra(PlaybackService.EXTRA_NAME, alarm.name)
                        .putExtra(PlaybackService.EXTRA_URL, alarm.url)
                        .putExtra(PlaybackService.EXTRA_STOP_AFTER, alarm.recordMinutes)
                    try {
                        ContextCompat.startForegroundService(app, record)
                    } catch (e: Exception) {
                        // Android refused to start the service from the background. Nothing more can be done here.
                    }
                }
                if (alarm.play) {
                    val play = Intent(app, PlaybackService::class.java)
                        .setAction(PlaybackService.ACTION_ALARM_PLAY)
                        .putExtra(PlaybackService.EXTRA_NAME, alarm.name)
                        .putExtra(PlaybackService.EXTRA_URL, alarm.url)
                        .putExtra(PlaybackService.EXTRA_STOP_AFTER, alarm.stopAfter)
                    try {
                        ContextCompat.startForegroundService(app, play)
                    } catch (e: Exception) {
                    }
                }
            }
            // After a restart, a time change or an update the alarms are set again.
            else -> {
                AlarmScheduler.scheduleAll(app)
                // A radio that was playing when the app was updated starts again.
                if (intent.action == Intent.ACTION_MY_PACKAGE_REPLACED) ResumeState.resumeIfNeeded(app)
            }
        }
    }
}

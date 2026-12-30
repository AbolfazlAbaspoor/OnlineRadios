package com.abolfazl.onlineradios

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.widget.RemoteViews

/**
 * The home screen widget: the radio that is playing, and buttons for previous, play or stop, and next.
 * Every button has a spoken name for TalkBack. The state is kept in a small file of its own,
 * so it is not part of the backup.
 */
class RadioWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        for (id in ids) manager.updateAppWidget(id, build(context))
    }

    companion object {
        const val ACTION_COMMAND = "com.abolfazl.onlineradios.WIDGET_COMMAND"
        const val EXTRA_COMMAND = "command"
        private const val FILE = "widget_state"

        fun save(context: Context, name: String?, state: String) {
            val file = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            file.edit()
                .putString("name", name ?: file.getString("name", ""))
                .putString("state", state)
                .apply()
            refresh(context)
        }

        fun refresh(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, RadioWidget::class.java))
            for (id in ids) manager.updateAppWidget(id, build(context))
        }

        private fun command(context: Context, command: String, code: Int): PendingIntent {
            val intent = Intent(context, PlaybackService::class.java)
                .setAction(ACTION_COMMAND)
                .putExtra(EXTRA_COMMAND, command)
            val flags = PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            return if (Build.VERSION.SDK_INT >= 26) {
                PendingIntent.getForegroundService(context, code, intent, flags)
            } else {
                PendingIntent.getService(context, code, intent, flags)
            }
        }

        private fun build(context: Context): RemoteViews {
            val file = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            val state = file.getString("state", "stopped") ?: "stopped"
            val name = file.getString("name", "").orEmpty().ifEmpty { S.t(R.string.m_widget_no_radio) }
            val playing = state != "stopped"
            // "state" is a stored code ("playing", "connecting", "stopped"); only its shown text is translated.
            val stateText = when (state) {
                "playing" -> S.t(R.string.m_state_playing)
                "connecting" -> S.t(R.string.m_state_connecting)
                "stopped" -> S.t(R.string.m_state_stopped)
                else -> state
            }

            val views = RemoteViews(context.packageName, R.layout.widget_radio)
            views.setTextViewText(R.id.widget_title, name)
            views.setTextViewText(R.id.widget_status, stateText)
            views.setTextViewText(R.id.widget_previous, S.t(R.string.m_widget_btn_prev))
            views.setTextViewText(R.id.widget_next, S.t(R.string.m_widget_btn_next))
            views.setTextViewText(R.id.widget_toggle, if (playing) S.t(R.string.m_widget_stop) else S.t(R.string.m_widget_play))
            views.setContentDescription(R.id.widget_title, S.t(R.string.m_widget_cd_title, name, stateText))
            views.setContentDescription(R.id.widget_toggle, if (playing) S.t(R.string.m_widget_cd_stop) else S.t(R.string.m_widget_cd_play))
            views.setContentDescription(R.id.widget_previous, S.t(R.string.m_widget_prev))
            views.setContentDescription(R.id.widget_next, S.t(R.string.m_widget_next))
            views.setOnClickPendingIntent(R.id.widget_toggle, command(context, "toggle", 1))
            views.setOnClickPendingIntent(R.id.widget_previous, command(context, "previous", 2))
            views.setOnClickPendingIntent(R.id.widget_next, command(context, "next", 3))
            views.setOnClickPendingIntent(
                R.id.widget_title,
                PendingIntent.getActivity(
                    context, 4, Intent(context, MainActivity::class.java),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
            )
            return views
        }
    }
}

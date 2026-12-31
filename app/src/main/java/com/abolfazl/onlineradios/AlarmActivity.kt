package com.abolfazl.onlineradios

import android.app.TimePickerDialog
import android.os.Bundle
import android.text.format.DateFormat
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/** The radio alarm clock: any number of alarms, each with a time, days and a radio. */
class AlarmActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.pl_alarm_clock_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        build()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun button(label: String, onClick: () -> Unit): MaterialButton {
        val style = if (ui.outlined) {
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        } else {
            com.google.android.material.R.attr.materialButtonStyle
        }
        return MaterialButton(this, null, style).apply {
            text = label
            textSize = 14f * ui.textScale
            cornerRadius = ui.corner
            minHeight = ui.minHeight
            minimumHeight = ui.minHeight
            setOnClickListener { onClick() }
        }
    }

    private fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.margin }

    private fun build() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        container.addView(TextView(this).apply {
            text = S.t(R.string.pl_alarm_clock_title)
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })
        container.addView(TextView(this).apply {
            text = S.t(R.string.pl_alarm_intro)
            textSize = 14f * ui.textScale
        }, params())

        val alarms = AlarmStore.load(this)
        if (alarms.isEmpty()) {
            container.addView(TextView(this).apply {
                text = S.t(R.string.pl_alarm_none)
                textSize = 16f * ui.textScale
            }, params())
        }
        for (alarm in alarms) {
            container.addView(button(alarm.description()) { options(alarm) }, params())
        }
        container.addView(button(S.t(R.string.pl_alarm_add)) { edit(null) }, params())

        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
    }

    private fun options(alarm: Alarm) {
        val items = arrayOf(
            if (alarm.enabled) S.t(R.string.pl_alarm_turn_off) else S.t(R.string.pl_alarm_turn_on),
            S.t(R.string.pl_alarm_change),
            S.t(R.string.pl_alarm_delete_it)
        )
        AlertDialog.Builder(this)
            .setTitle(alarm.description())
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        AlarmStore.upsert(this, alarm.copy(enabled = !alarm.enabled))
                        build()
                    }
                    1 -> edit(alarm)
                    2 -> AlertDialog.Builder(this)
                        .setTitle(S.t(R.string.pl_alarm_delete_title))
                        .setPositiveButton(S.t(R.string.pl_delete)) { _, _ ->
                            AlarmStore.delete(this, alarm.id)
                            build()
                        }
                        .setNegativeButton(S.t(R.string.pl_cancel), null)
                        .show()
                }
            }
            .setNegativeButton(S.t(R.string.pl_close), null)
            .show()
    }

    /** Time, then days, then radio. Back or Cancel at any step stops without saving anything. */
    private fun edit(existing: Alarm?) {
        val hour = existing?.hour ?: 7
        val minute = existing?.minute ?: 0
        TimePickerDialog(this, { _, h, m -> pickDays(existing, h, m) }, hour, minute, DateFormat.is24HourFormat(this))
            .apply { setTitle(S.t(R.string.pl_alarm_time_title)) }
            .show()
    }

    private fun pickDays(existing: Alarm?, hour: Int, minute: Int) {
        val names = arrayOf(
            S.t(R.string.pl_day_mon), S.t(R.string.pl_day_tue), S.t(R.string.pl_day_wed), S.t(R.string.pl_day_thu),
            S.t(R.string.pl_day_fri), S.t(R.string.pl_day_sat), S.t(R.string.pl_day_sun)
        )
        var mask = existing?.days ?: 0
        val checked = BooleanArray(7) { mask and (1 shl it) != 0 }
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.pl_alarm_repeat_title))
            .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(S.t(R.string.pl_next)) { _, _ ->
                mask = 0
                for (i in 0 until 7) if (checked[i]) mask = mask or (1 shl i)
                pickKind(existing, hour, minute, mask)
            }
            .setNegativeButton(S.t(R.string.pl_cancel), null)
            .show()
    }

    private var editRecord = false
    private var editPlay = true

    /** Two boxes: play the radio, record the radio. One or both, never none. */
    private fun pickKind(existing: Alarm?, hour: Int, minute: Int, mask: Int) {
        val labels = arrayOf(S.t(R.string.sr_kind_play), S.t(R.string.sr_kind_record))
        val checked = booleanArrayOf(existing?.play ?: true, existing?.record ?: false)
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.sr_kind_title))
            .setMultiChoiceItems(labels, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton(S.t(R.string.pl_next)) { _, _ ->
                if (!checked[0] && !checked[1]) {
                    android.widget.Toast.makeText(this, S.t(R.string.sr_kind_none), android.widget.Toast.LENGTH_LONG).show()
                    pickKind(existing, hour, minute, mask)
                } else {
                    editPlay = checked[0]
                    editRecord = checked[1]
                    pickRadio(existing, hour, minute, mask)
                }
            }
            .setNegativeButton(S.t(R.string.pl_cancel), null)
            .show()
    }

    private fun saveAlarm(existing: Alarm?, hour: Int, minute: Int, mask: Int, channel: Channel, stopAfter: Int, recordMinutes: Int) {
        val alarms = AlarmStore.load(this)
        val alarm = Alarm(
            existing?.id ?: AlarmStore.newId(alarms), hour, minute, mask,
            channel.name, channel.url, true, stopAfter, editRecord, recordMinutes, editPlay
        )
        AlarmStore.upsert(this, alarm)
        build()
        val next = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(alarm.nextTime()))
        android.widget.Toast.makeText(this, S.t(R.string.pl_alarm_saved, next), android.widget.Toast.LENGTH_LONG).show()
    }

    private fun pickLength(existing: Alarm?, hour: Int, minute: Int, mask: Int, channel: Channel, stopAfter: Int) {
        val minutes = intArrayOf(15, 30, 60, 120, 180)
        val labels = arrayOf(
            S.t(R.string.sr_len_15), S.t(R.string.sr_len_30), S.t(R.string.sr_len_60),
            S.t(R.string.sr_len_120), S.t(R.string.sr_len_180)
        )
        var chosen = minutes.indexOf(existing?.recordMinutes ?: 30).let { if (it < 0) 1 else it }
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.sr_len_title))
            .setSingleChoiceItems(labels, chosen) { _, which -> chosen = which }
            .setPositiveButton(S.t(R.string.pl_save)) { _, _ ->
                saveAlarm(existing, hour, minute, mask, channel, stopAfter, minutes[chosen])
            }
            .setNegativeButton(S.t(R.string.pl_cancel), null)
            .show()
    }

    private fun pickRadio(existing: Alarm?, hour: Int, minute: Int, mask: Int) {
        val favorites = Prefs.of(this).getStringSet(Prefs.FAVORITES, emptySet()) ?: emptySet()
        // Favorites first, so the usual choice is at the top.
        val channels = ChannelStore.getChannels(this).sortedByDescending { it.url in favorites }
        if (channels.isEmpty()) {
            AlertDialog.Builder(this).setMessage(S.t(R.string.pl_no_radios)).setPositiveButton(S.t(R.string.pl_ok), null).show()
            return
        }
        val labels = channels.map { if (it.url in favorites) S.t(R.string.pl_radio_fav, it.name) else it.name }.toTypedArray()
        val current = channels.indexOfFirst { it.url == existing?.url }.coerceAtLeast(0)
        var chosen = current
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.pl_radio_to_play))
            .setSingleChoiceItems(labels, current) { _, which -> chosen = which }
            .setPositiveButton(S.t(R.string.pl_next)) { _, _ -> if (editPlay) pickStop(existing, hour, minute, mask, channels[chosen]) else pickLength(existing, hour, minute, mask, channels[chosen], 0) }
            .setNegativeButton(S.t(R.string.pl_cancel), null)
            .show()
    }

    private fun pickStop(existing: Alarm?, hour: Int, minute: Int, mask: Int, channel: Channel) {
        val minutes = intArrayOf(0, 5, 15, 30, 60, 120)
        val labels = arrayOf(
            S.t(R.string.pl_stop_never), S.t(R.string.pl_stop_5), S.t(R.string.pl_stop_15),
            S.t(R.string.pl_stop_30), S.t(R.string.pl_stop_60), S.t(R.string.pl_stop_120)
        )
        var chosen = minutes.indexOf(existing?.stopAfter ?: 0).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.pl_stop_title))
            .setSingleChoiceItems(labels, chosen) { _, which -> chosen = which }
            .setPositiveButton(S.t(R.string.pl_save)) { _, _ ->
                if (editRecord) pickLength(existing, hour, minute, mask, channel, minutes[chosen])
                else saveAlarm(existing, hour, minute, mask, channel, minutes[chosen], existing?.recordMinutes ?: 30)
            }
            .setNegativeButton(S.t(R.string.pl_cancel), null)
            .show()
    }
}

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
        title = "Radio alarm clock"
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
            text = "Radio alarm clock"
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })
        container.addView(TextView(this).apply {
            text = "At the chosen time the radio starts playing, even when the app is closed. " +
                "Alarms are part of your backup. For a reliable alarm, keep the volume of the phone up."
            textSize = 14f * ui.textScale
        }, params())

        val alarms = AlarmStore.load(this)
        if (alarms.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "You have no alarms yet."
                textSize = 16f * ui.textScale
            }, params())
        }
        for (alarm in alarms) {
            container.addView(button(alarm.description()) { options(alarm) }, params())
        }
        container.addView(button("Add an alarm") { edit(null) }, params())

        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
    }

    private fun options(alarm: Alarm) {
        val items = arrayOf(
            if (alarm.enabled) "Turn it off" else "Turn it on",
            "Change it",
            "Delete it"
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
                        .setTitle("Delete this alarm?")
                        .setPositiveButton("Delete") { _, _ ->
                            AlarmStore.delete(this, alarm.id)
                            build()
                        }
                        .setNegativeButton("Cancel", null)
                        .show()
                }
            }
            .setNegativeButton("Close", null)
            .show()
    }

    /** Time, then days, then radio. Back or Cancel at any step stops without saving anything. */
    private fun edit(existing: Alarm?) {
        val hour = existing?.hour ?: 7
        val minute = existing?.minute ?: 0
        TimePickerDialog(this, { _, h, m -> pickDays(existing, h, m) }, hour, minute, DateFormat.is24HourFormat(this))
            .apply { setTitle("Alarm time") }
            .show()
    }

    private fun pickDays(existing: Alarm?, hour: Int, minute: Int) {
        val names = arrayOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday")
        var mask = existing?.days ?: 0
        val checked = BooleanArray(7) { mask and (1 shl it) != 0 }
        AlertDialog.Builder(this)
            .setTitle("Repeat on (none ticked = once)")
            .setMultiChoiceItems(names, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Next") { _, _ ->
                mask = 0
                for (i in 0 until 7) if (checked[i]) mask = mask or (1 shl i)
                pickRadio(existing, hour, minute, mask)
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickRadio(existing: Alarm?, hour: Int, minute: Int, mask: Int) {
        val favorites = Prefs.of(this).getStringSet(Prefs.FAVORITES, emptySet()) ?: emptySet()
        // Favorites first, so the usual choice is at the top.
        val channels = ChannelStore.getChannels(this).sortedByDescending { it.url in favorites }
        if (channels.isEmpty()) {
            AlertDialog.Builder(this).setMessage("There are no radios to choose from yet.").setPositiveButton("OK", null).show()
            return
        }
        val labels = channels.map { if (it.url in favorites) "${it.name}, favorite" else it.name }.toTypedArray()
        val current = channels.indexOfFirst { it.url == existing?.url }.coerceAtLeast(0)
        var chosen = current
        AlertDialog.Builder(this)
            .setTitle("Radio to play")
            .setSingleChoiceItems(labels, current) { _, which -> chosen = which }
            .setPositiveButton("Next") { _, _ -> pickStop(existing, hour, minute, mask, channels[chosen]) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickStop(existing: Alarm?, hour: Int, minute: Int, mask: Int, channel: Channel) {
        val minutes = intArrayOf(0, 5, 15, 30, 60, 120)
        val labels = arrayOf("Keep playing until I stop it", "Stop after 5 minutes", "Stop after 15 minutes",
            "Stop after 30 minutes", "Stop after 1 hour", "Stop after 2 hours")
        var chosen = minutes.indexOf(existing?.stopAfter ?: 0).coerceAtLeast(0)
        AlertDialog.Builder(this)
            .setTitle("When should the radio stop?")
            .setSingleChoiceItems(labels, chosen) { _, which -> chosen = which }
            .setPositiveButton("Save") { _, _ ->
                val alarms = AlarmStore.load(this)
                val alarm = Alarm(
                    existing?.id ?: AlarmStore.newId(alarms), hour, minute, mask,
                    channel.name, channel.url, true, minutes[chosen]
                )
                AlarmStore.upsert(this, alarm)
                build()
                val next = java.text.DateFormat.getDateTimeInstance().format(java.util.Date(alarm.nextTime()))
                android.widget.Toast.makeText(this, "Alarm saved. Next: $next", android.widget.Toast.LENGTH_LONG).show()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

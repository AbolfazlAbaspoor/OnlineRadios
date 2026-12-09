package com.abolfazl.onlineradios

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import java.text.DateFormat
import java.util.Date

/** The channels you played lately. Choose one to play it again. */
class HistoryActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = "Listening history"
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
        val prefs = Prefs.of(this)
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        container.addView(TextView(this).apply {
            text = "Listening history"
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })

        container.addView(CheckBox(this).apply {
            text = "Save my listening history"
            textSize = 16f * ui.textScale
            minHeight = dp(56)
            isChecked = prefs.getBoolean(Prefs.HISTORY_ENABLED, false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(Prefs.HISTORY_ENABLED, checked).apply()
            }
        }, params())

        val entries = HistoryStore.list(this)
        if (entries.isEmpty()) {
            container.addView(TextView(this).apply {
                text = if (prefs.getBoolean(Prefs.HISTORY_ENABLED, false)) {
                    "Nothing yet. Channels you play will appear here."
                } else {
                    "History is off. Tick the box above to start saving it."
                }
                textSize = 16f * ui.textScale
            }, params())
        }
        val format = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
        for (entry in entries) {
            val label = "${entry.name}, ${format.format(Date(entry.time))}"
            container.addView(button(label) { play(entry) }, params())
        }
        if (entries.isNotEmpty()) {
            container.addView(button("Clear the history") { confirmClear() }, params())
        }

        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
    }

    private fun play(entry: HistoryStore.Entry) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_PLAY_NAME, entry.name)
                .putExtra(MainActivity.EXTRA_PLAY_URL, entry.url)
        )
    }

    private fun confirmClear() {
        AlertDialog.Builder(this)
            .setTitle("Clear the history?")
            .setMessage("The list of channels you played will be deleted from this phone. If you use the cloud backup, it is removed there at the next backup.")
            .setPositiveButton("Clear") { _, _ ->
                HistoryStore.clear(this)
                build()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }
}

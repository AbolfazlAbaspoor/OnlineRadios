package com.abolfazl.onlineradios

import android.os.Bundle
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import org.json.JSONObject

/**
 * The equalizer. What it offers (bands, range, presets) depends on the phone, and the radio service
 * reports it once the radio has played. Changes are saved at once and heard at once.
 */
class EqualizerActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var prefs: android.content.SharedPreferences

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = "Equalizer"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        prefs = Prefs.of(this)
        build()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun params(top: Int = ui.margin) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = top }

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

    private fun frequencyText(hz: Int): String =
        if (hz >= 1000) {
            val k = hz / 1000.0
            (if (k == Math.floor(k)) k.toInt().toString() else String.format("%.1f", k)) + " kHz"
        } else {
            "$hz Hz"
        }

    private fun decibelText(millibel: Int): String {
        val db = millibel / 100
        return (if (db > 0) "+$db" else "$db") + " dB"
    }

    private fun build() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        container.addView(TextView(this).apply {
            text = "Equalizer"
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })

        val caps = try {
            prefs.getString(Prefs.EQ_CAPS, null)?.let { JSONObject(it) }
        } catch (e: Exception) {
            null
        }
        if (caps == null || caps.optInt("bands") <= 0) {
            container.addView(TextView(this).apply {
                text = "The equalizer is not ready yet. Play a radio for a moment, then open this screen again. " +
                    "If it never becomes ready, this phone does not offer an equalizer to apps."
                textSize = 16f * ui.textScale
            }, params())
            setScroll(container)
            return
        }

        val bands = caps.getInt("bands")
        val lo = caps.getInt("min")
        val hi = caps.getInt("max")
        val freqs = caps.getJSONArray("freqs")
        val presets = caps.getJSONArray("presets")

        container.addView(CheckBox(this).apply {
            text = "Equalizer on"
            textSize = 16f * ui.textScale
            minHeight = dp(56)
            isChecked = prefs.getBoolean(Prefs.EQ_ENABLED, false)
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean(Prefs.EQ_ENABLED, checked).apply()
            }
        }, params())

        fun presetLabel(): String {
            val index = prefs.getInt(Prefs.EQ_PRESET, -1)
            return "Preset: " + if (index in 0 until presets.length()) presets.getString(index) else "Custom"
        }

        val presetButton = button(presetLabel()) { }
        container.addView(presetButton, params())

        // Levels for the custom setting, one per band, in millibel.
        val levels = IntArray(bands)
        val saved = prefs.getString(Prefs.EQ_LEVELS, "").orEmpty().split(",").mapNotNull { it.trim().toIntOrNull() }
        for (i in 0 until bands) levels[i] = (saved.getOrNull(i) ?: 0).coerceIn(lo, hi)

        val seekBars = mutableListOf<SeekBar>()
        val steps = (hi - lo) / 100

        fun saveLevels() {
            prefs.edit()
                .putString(Prefs.EQ_LEVELS, levels.joinToString(","))
                .putInt(Prefs.EQ_PRESET, -1)
                .apply()
            presetButton.text = presetLabel()
        }

        for (band in 0 until bands) {
            val name = frequencyText(freqs.getInt(band))
            container.addView(TextView(this).apply {
                text = name
                textSize = 14f * ui.textScale
                importantForAccessibility = android.view.View.IMPORTANT_FOR_ACCESSIBILITY_NO
            }, params(ui.margin * 2))
            val bar = SeekBar(this).apply {
                this.max = steps
                progress = ((levels[band] - lo) / 100).coerceIn(0, steps)
                minimumHeight = dp(48)
                contentDescription = "$name band"
                ViewCompat.setStateDescription(this, decibelText(levels[band]))
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(bar: SeekBar, progress: Int, fromUser: Boolean) {
                        if (!fromUser) return
                        levels[band] = lo + progress * 100
                        ViewCompat.setStateDescription(bar, decibelText(levels[band]))
                        saveLevels()
                    }

                    override fun onStartTrackingTouch(bar: SeekBar) {}
                    override fun onStopTrackingTouch(bar: SeekBar) {}
                })
            }
            seekBars.add(bar)
            container.addView(bar, params(0))
        }

        presetButton.setOnClickListener {
            val names = (0 until presets.length()).map { presets.getString(it) } + "Custom"
            AlertDialog.Builder(this)
                .setTitle("Preset")
                .setItems(names.toTypedArray()) { _, which ->
                    val index = if (which < presets.length()) which else -1
                    prefs.edit().putInt(Prefs.EQ_PRESET, index).putBoolean(Prefs.EQ_ENABLED, true).apply()
                    presetButton.text = presetLabel()
                    recreate()
                }
                .setNegativeButton("Cancel", null)
                .show()
        }

        container.addView(button("Reset to flat") {
            for (i in 0 until bands) {
                levels[i] = 0.coerceIn(lo, hi)
                seekBars[i].progress = ((levels[i] - lo) / 100).coerceIn(0, steps)
                ViewCompat.setStateDescription(seekBars[i], decibelText(levels[i]))
            }
            saveLevels()
        }, params(ui.margin * 3))

        container.addView(TextView(this).apply {
            text = "Moving a slider switches to Custom. Bass boost, surround and loudness are in Settings > Sound and effects."
            textSize = 14f * ui.textScale
        }, params(ui.margin * 2))

        setScroll(container)
    }

    private fun setScroll(container: LinearLayout) {
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
    }
}

package com.abolfazl.onlineradios

import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/**
 * What is new: first a newer version waiting on GitHub (if there is one), then tips made for you,
 * then what changed since the version you last saw. "Show all versions" shows the whole history.
 */
class ChangesActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout
    private var showAll = false
    private var seenAtOpen: String? = null

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.up_wn_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        seenAtOpen = Changes.lastSeen(this)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
        build()
        Changes.markSeen(this)
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.margin }

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        textSize = 20f * ui.textScale
        ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun line(text: String) = TextView(this).apply {
        this.text = text
        textSize = 16f * ui.textScale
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

    private fun build() {
        container.removeAllViews()
        val current = UpdateManager.currentVersion(this)
        container.addView(heading(S.t(R.string.up_wn_in, current)))

        // A newer version on GitHub, found by the last update check.
        val waiting = UpdateManager.waitingNotes(this)
        if (waiting != null) {
            container.addView(heading(S.t(R.string.up_wn_waiting, waiting.first)), params())
            container.addView(line(waiting.second), params())
            container.addView(button(S.t(R.string.up_wn_download)) { UpdateManager.check(this, manual = true) }, params())
        }

        val tips = Changes.tips(this)
        if (tips.isNotEmpty()) {
            container.addView(heading(S.t(R.string.up_wn_tips)), params())
            for (tip in tips) {
                val action = tip.action
                if (action != null) container.addView(button(tip.text) { Changes.open(this, action) }, params())
                else container.addView(line(tip.text), params())
            }
        }

        val releases = if (showAll) Changes.all(this) else Changes.since(this, seenAtOpen ?: "2.2").ifEmpty { Changes.all(this).take(1) }
        if (!showAll && Changes.since(this, seenAtOpen ?: "2.2").isNotEmpty()) {
            container.addView(heading(if (seenAtOpen != null) S.t(R.string.up_wn_since, seenAtOpen) else S.t(R.string.up_wn_latest)), params())
        }
        for (release in releases) {
            container.addView(heading(S.t(R.string.up_version_h, release.version)), params())
            for (item in release.items) {
                val action = item.action
                if (action != null) container.addView(button(item.text) { Changes.open(this, action) }, params())
                else container.addView(line(item.text), params())
            }
        }
        container.addView(button(S.t(R.string.v_open)) { startActivity(android.content.Intent(this, VersionsActivity::class.java)) }, params())
        container.addView(
            button(if (showAll) S.t(R.string.up_wn_less) else S.t(R.string.up_wn_all)) {
                showAll = !showAll
                build()
            },
            params()
        )
    }
}

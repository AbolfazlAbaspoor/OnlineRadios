package com.abolfazl.onlineradios

import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.activity.OnBackPressedCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/**
 * All versions of the app. Open one to see what it changed or added, in order,
 * and to switch to it (update to a newer one, or go back to an older one with warnings).
 */
class VersionsActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout
    private var selected: String? = null
    private var lookup = 0                    // 0 not asked, 1 asking, 2 found, 3 not published, 4 failed
    private var release: UpdateManager.Info? = null

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.v_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = back()
        })
        build()
    }

    private fun back() {
        if (selected != null) {
            selected = null
            release = null
            lookup = 0
            build()
        } else {
            finish()
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        back()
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
        val version = selected
        if (version == null) buildList() else buildDetail(version)
    }

    private fun buildList() {
        val current = UpdateManager.currentVersion(this)
        container.addView(heading(S.t(R.string.v_title)))
        for (release in Changes.all(this)) {
            val label = if (release.version == current) S.t(R.string.v_installed, release.version)
            else S.t(R.string.v_version, release.version)
            container.addView(button(label) { open(release.version) }, params())
        }
    }

    private fun open(version: String) {
        selected = version
        release = null
        lookup = 0
        build()
        val current = UpdateManager.currentVersion(this)
        if (version != current) {
            lookup = 1
            build()
            UpdateManager.findRelease(version) { info, failed ->
                if (isFinishing || isDestroyed || selected != version) return@findRelease
                release = info
                lookup = if (info != null) 2 else if (failed) 4 else 3
                build()
            }
        }
    }

    private fun buildDetail(version: String) {
        val current = UpdateManager.currentVersion(this)
        container.addView(heading(S.t(R.string.v_version, version)))
        if (version == current) container.addView(line(S.t(R.string.v_this)), params())
        container.addView(button(S.t(R.string.sh_share_version, version)) { ShareLinks.shareVersion(this, version) }, params())

        container.addView(heading(S.t(R.string.v_changes)), params())
        val items = Changes.all(this).firstOrNull { it.version == version }?.items ?: emptyList()
        for (item in items) {
            val action = item.action
            if (action != null) container.addView(button(item.text) { Changes.open(this, action) }, params())
            else container.addView(line(item.text), params())
        }

        if (version == current) return
        container.addView(heading(S.t(R.string.v_switch)), params())
        when (lookup) {
            1 -> container.addView(line(S.t(R.string.v_checking)), params())
            3 -> container.addView(line(S.t(R.string.v_unavailable)), params())
            4 -> container.addView(line(S.t(R.string.v_check_failed)), params())
            2 -> {
                val info = release ?: return
                if (UpdateManager.isNewer(version, current)) {
                    container.addView(button(S.t(R.string.v_update_to, version)) {
                        UpdateManager.startDownload(applicationContext, info, this)
                    }, params())
                } else {
                    container.addView(button(S.t(R.string.v_go_back_to, version)) { confirmDowngrade(info) }, params())
                }
            }
        }
    }

    private fun confirmDowngrade(info: UpdateManager.Info) {
        val fileName = "OnlineRadios-${info.version}.apk"
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.v_warn_title))
            .setMessage(S.t(R.string.v_warn_message, fileName))
            .setPositiveButton(S.t(R.string.v_download_file)) { _, _ ->
                if (UpdateManager.startPublicDownload(applicationContext, info) != null) {
                    Toast.makeText(this, S.t(R.string.v_dl_started), Toast.LENGTH_SHORT).show()
                    showSteps(fileName)
                } else {
                    Toast.makeText(this, S.t(R.string.v_dl_failed), Toast.LENGTH_LONG).show()
                }
            }
            .setNegativeButton(S.t(R.string.m_cancel), null)
            .show()
    }

    private fun showSteps(fileName: String) {
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.v_steps_title))
            .setMessage(S.t(R.string.v_steps_message, fileName))
            .setPositiveButton(S.t(R.string.v_open_downloads)) { _, _ ->
                try {
                    startActivity(Intent(DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                } catch (e: Exception) {
                    Toast.makeText(this, S.t(R.string.m_link_open_failed), Toast.LENGTH_LONG).show()
                }
            }
            .setNeutralButton(S.t(R.string.v_backup_now)) { _, _ ->
                startActivity(Intent(this, AccountActivity::class.java).putExtra(AccountActivity.EXTRA_ACTION, "backup"))
            }
            .setNegativeButton(S.t(R.string.v_uninstall)) { _, _ ->
                try {
                    startActivity(Intent(Intent.ACTION_DELETE, Uri.parse("package:$packageName")))
                } catch (e: Exception) {
                    Toast.makeText(this, S.t(R.string.m_link_open_failed), Toast.LENGTH_LONG).show()
                }
            }
            .show()
    }
}

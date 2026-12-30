package com.abolfazl.onlineradios

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/** The links of a playlist file that holds several. Each one can be played, suggested, saved or copied. */
class PlaylistActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout
    private var url = ""

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.pls_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        url = intent.getStringExtra(EXTRA_URL).orEmpty()
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
        container.addView(text(S.t(R.string.pls_loading)))
        CloudSync.background {
            val entries = PlaylistReader.read(url)
            CloudSync.onMain { if (!isFinishing && !isDestroyed) show(entries) }
        }
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.margin }

    private fun text(value: String, heading: Boolean = false) = TextView(this).apply {
        text = value
        textSize = (if (heading) 20f else 16f) * ui.textScale
        if (heading) ViewCompat.setAccessibilityHeading(this, true)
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

    private fun show(entries: List<PlaylistEntry>?) {
        container.removeAllViews()
        if (entries == null) {
            container.addView(text(S.t(R.string.pls_failed)))
            return
        }
        container.addView(text(S.t(R.string.pls_count, entries.size), true))
        for ((index, entry) in entries.withIndex()) {
            val name = nameOf(entry, index)
            container.addView(button(S.t(R.string.pls_item, index + 1, name)) { actions(name, entry.url) }, params())
        }
    }

    private fun nameOf(entry: PlaylistEntry, index: Int): String =
        entry.name.ifBlank {
            try {
                java.net.URI(entry.url).host
            } catch (e: Exception) {
                null
            } ?: S.t(R.string.pls_unnamed, index + 1)
        }

    private fun actions(name: String, link: String) {
        val labels = arrayOf(
            S.t(R.string.pls_play), S.t(R.string.pls_suggest), S.t(R.string.pls_save), S.t(R.string.pls_copy)
        )
        AlertDialog.Builder(this)
            .setTitle(name)
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> startActivity(
                        Intent(this, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_PLAY_NAME, name)
                            .putExtra(MainActivity.EXTRA_PLAY_URL, link)
                    )
                    1 -> SuggestDialog.show(this, name, link)
                    2 -> save(name, link)
                    3 -> {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("link", link))
                        Toast.makeText(this, S.t(R.string.pls_copied), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(S.t(R.string.m_cancel), null)
            .show()
    }

    private fun save(name: String, link: String) {
        val problem = MyLinksStore.problem(this, link)
        if (problem != null) {
            Toast.makeText(this, problem, Toast.LENGTH_LONG).show()
            return
        }
        val list = MyLinksStore.load(this)
        list.add(MyLink(name, link))
        MyLinksStore.save(this, list)
        Toast.makeText(this, S.t(R.string.pls_saved), Toast.LENGTH_SHORT).show()
    }

    companion object {
        const val EXTRA_URL = "playlist_url"

        /**
         * Plays a link. When it is a playlist file that holds several links, the list opens instead, so the
         * user picks one. [play] does the normal playing.
         */
        fun playOrList(activity: AppCompatActivity, url: String, play: () -> Unit) {
            if (!PlaylistReader.looksLikePlaylist(url)) {
                play()
                return
            }
            CloudSync.background {
                val entries = PlaylistReader.read(url)
                CloudSync.onMain {
                    if (activity.isFinishing || activity.isDestroyed) return@onMain
                    if (entries != null) {
                        activity.startActivity(Intent(activity, PlaylistActivity::class.java).putExtra(EXTRA_URL, url))
                    } else {
                        play()
                    }
                }
            }
        }
    }
}

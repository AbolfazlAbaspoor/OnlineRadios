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

/** The saved songs: so you can find a song you heard on the radio later. */
class SongsActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.ls_saved_songs)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
        build()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.margin }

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

    private fun whenText(time: Long) = java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(time))

    private fun build() {
        container.removeAllViews()
        container.addView(TextView(this).apply {
            text = S.t(R.string.ls_saved_songs)
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })
        val list = SongStore.load(this)
        if (list.isEmpty()) {
            container.addView(TextView(this).apply {
                text = S.t(R.string.ls_songs_empty)
                textSize = 16f * ui.textScale
            }, params())
            return
        }
        for (song in list) {
            container.addView(button(S.t(R.string.ls_song_row, song.title, song.radio, whenText(song.time))) { options(song) }, params())
        }
        container.addView(button(S.t(R.string.ls_share_all)) { shareAll(list) }, params())
        container.addView(button(S.t(R.string.ls_delete_all_songs)) {
            AlertDialog.Builder(this)
                .setTitle(S.t(R.string.ls_delete_all_title, list.size))
                .setPositiveButton(S.t(R.string.ls_delete_all)) { _, _ ->
                    SongStore.save(this, emptyList())
                    build()
                }
                .setNegativeButton(S.t(R.string.ls_cancel), null)
                .show()
        }, params())
    }

    private fun options(song: Song) {
        val items = arrayOf(S.t(R.string.ls_copy_title), S.t(R.string.ls_share), S.t(R.string.ls_delete))
        AlertDialog.Builder(this)
            .setTitle(song.title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("song", song.title))
                        Toast.makeText(this, S.t(R.string.ls_copied), Toast.LENGTH_SHORT).show()
                    }
                    1 -> {
                        val send = Intent(Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(Intent.EXTRA_TEXT, S.t(R.string.ls_song_share_text, song.title, song.radio))
                        startActivity(Intent.createChooser(send, S.t(R.string.ls_share_song)))
                    }
                    2 -> {
                        val all = SongStore.load(this)
                        all.removeAll { it.title == song.title && it.radio == song.radio && it.time == song.time }
                        SongStore.save(this, all)
                        build()
                        Toast.makeText(this, S.t(R.string.ls_deleted_short), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(S.t(R.string.ls_close), null)
            .show()
    }

    private fun shareAll(list: List<Song>) {
        val text = list.joinToString("\n") { "${it.title} (${it.radio})" }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, text)
        startActivity(Intent.createChooser(send, S.t(R.string.ls_share_list)))
    }
}

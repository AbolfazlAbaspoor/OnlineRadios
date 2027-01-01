package com.abolfazl.onlineradios

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/** Personal links: play from the clipboard, save, put in order, edit, share and delete. */
class MyLinksActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout
    private lateinit var status: TextView

    // A playlist file (.m3u or .pls) is read into My links, and My links are saved as an .m3u file.
    private val exportLauncher =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.CreateDocument("audio/x-mpegurl")) { uri ->
            if (uri != null) exportM3u(uri)
        }
    private val importLauncher =
        registerForActivityResult(androidx.activity.result.contract.ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) importPlaylist(uri)
        }

    private fun exportM3u(uri: android.net.Uri) {
        val list = MyLinksStore.load(this)
        val text = StringBuilder("#EXTM3U\n")
        for (l in list) text.append("#EXTINF:-1,").append(l.name.replace('\n', ' ')).append('\n').append(l.url).append('\n')
        try {
            contentResolver.openOutputStream(uri)?.use { it.write(text.toString().toByteArray(Charsets.UTF_8)) }
            build(S.t(R.string.nx_m3u_exported, list.size))
        } catch (e: Exception) {
            build(S.t(R.string.up_export_failed, e.message))
        }
    }

    private fun importPlaylist(uri: android.net.Uri) {
        val text = try {
            contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) }.orEmpty()
        } catch (e: Exception) {
            build(S.t(R.string.up_import_failed, e.message))
            return
        }
        val found = ArrayList<Pair<String, String>>()
        var pendingName = ""
        val plsNames = HashMap<String, String>()
        for (raw in text.lines()) {
            val line = raw.trim()
            when {
                line.startsWith("#EXTINF", ignoreCase = true) -> pendingName = line.substringAfter(',', "").trim()
                line.startsWith("#") || line.isEmpty() -> {}
                line.startsWith("Title", ignoreCase = true) && line.contains('=') ->
                    plsNames[line.substringBefore('=').removePrefix("Title").removePrefix("title").trim()] = line.substringAfter('=').trim()
                line.startsWith("File", ignoreCase = true) && line.contains('=') -> {
                    val n = line.substringBefore('=').removePrefix("File").removePrefix("file").trim()
                    found.add(Pair(plsNames[n].orEmpty(), line.substringAfter('=').trim()))
                }
                line.startsWith("http://") || line.startsWith("https://") -> {
                    found.add(Pair(pendingName, line))
                    pendingName = ""
                }
            }
        }
        val list = MyLinksStore.load(this)
        var added = 0
        var skipped = 0
        for ((name, url) in found) {
            if (MyLinksStore.problem(this, url) != null || list.any { ChannelStore.normalize(it.url) == ChannelStore.normalize(url) }) {
                skipped++
                continue
            }
            list.add(MyLink(name.ifBlank { MyLinksStore.nameFor(url) }, url))
            added++
        }
        MyLinksStore.save(this, list)
        build(S.t(R.string.nx_m3u_imported, added, skipped))
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.ls_my_links)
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

    /** [message] is read by TalkBack without moving the focus. */
    private fun build(message: String = "") {
        container.removeAllViews()
        container.addView(TextView(this).apply {
            text = S.t(R.string.ls_my_links)
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })
        status = TextView(this).apply {
            text = message
            textSize = 14f * ui.textScale
            ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        container.addView(status, params())
        container.addView(button(S.t(R.string.ls_links_play_clipboard)) { playFromClipboard() }, params())
        container.addView(button(S.t(R.string.ls_links_save_new)) { edit(-1) }, params())
        container.addView(button(S.t(R.string.nx_m3u_import)) {
            importLauncher.launch(arrayOf("audio/x-mpegurl", "audio/mpegurl", "application/vnd.apple.mpegurl", "audio/x-scpls", "text/plain", "application/octet-stream"))
        }, params())
        container.addView(button(S.t(R.string.nx_m3u_export)) { exportLauncher.launch("my-links.m3u") }, params())

        val list = MyLinksStore.load(this)
        if (list.isEmpty()) {
            container.addView(TextView(this).apply {
                text = S.t(R.string.ls_links_empty)
                textSize = 16f * ui.textScale
            }, params())
        }
        list.forEachIndexed { i, link ->
            container.addView(button(S.t(R.string.ls_position_of, link.name, i + 1, list.size)) { options(i) }, params())
        }
    }

    private fun clipboardLink(): String? {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        return text?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun play(name: String, url: String) {
        // A playlist file with several links opens as a list first.
        PlaylistActivity.playOrList(this, url) {
            startActivity(
                Intent(this, MainActivity::class.java)
                    .putExtra(MainActivity.EXTRA_PLAY_NAME, name)
                    .putExtra(MainActivity.EXTRA_PLAY_URL, url)
            )
        }
    }

    private fun playFromClipboard() {
        val url = clipboardLink()
        if (url == null) {
            build(S.t(R.string.ls_links_no_clip))
            return
        }
        // A link that is already saved plays under its own name.
        val saved = MyLinksStore.load(this).firstOrNull { ChannelStore.normalize(it.url) == ChannelStore.normalize(url) }
        play(saved?.name ?: MyLinksStore.nameFor(url), url)
    }

    private fun options(index: Int) {
        val list = MyLinksStore.load(this)
        val link = list.getOrNull(index) ?: return
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(S.t(R.string.ls_play) to { play(link.name, link.url) })
        if (index > 0) items.add(S.t(R.string.ls_move_up) to { move(index, -1) })
        if (index < list.size - 1) items.add(S.t(R.string.ls_move_down) to { move(index, 1) })
        if (index > 0) items.add(S.t(R.string.ls_move_top) to { moveTo(index, 0) })
        items.add(S.t(R.string.ls_edit) to { edit(index) })
        items.add(S.t(R.string.ls_share) to {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${link.name}\n${link.url}")
            startActivity(Intent.createChooser(send, S.t(R.string.ls_share_link)))
        })
        items.add(S.t(R.string.ls_delete) to { confirmDelete(index) })
        AlertDialog.Builder(this)
            .setTitle(link.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton(S.t(R.string.ls_close), null)
            .show()
    }

    private fun move(index: Int, by: Int) = moveTo(index, index + by)

    private fun moveTo(from: Int, to: Int) {
        val list = MyLinksStore.load(this)
        if (from !in list.indices || to !in list.indices) return
        val link = list.removeAt(from)
        list.add(to, link)
        MyLinksStore.save(this, list)
        build(S.t(R.string.ls_moved_to, link.name, to + 1, list.size))
    }

    private fun confirmDelete(index: Int) {
        val list = MyLinksStore.load(this)
        val link = list.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.ls_delete_title, link.name))
            .setPositiveButton(S.t(R.string.ls_delete)) { _, _ ->
                list.removeAt(index)
                MyLinksStore.save(this, list)
                build(S.t(R.string.ls_deleted, link.name))
            }
            .setNegativeButton(S.t(R.string.ls_cancel), null)
            .show()
    }

    /** [index] -1 means a new link. A link in the clipboard is filled in for you. */
    private fun edit(index: Int) {
        val old = MyLinksStore.load(this).getOrNull(index)
        val name = EditText(this).apply {
            hint = S.t(R.string.ls_hint_name)
            inputType = InputType.TYPE_CLASS_TEXT
            setText(old?.name.orEmpty())
            minimumHeight = dp(48)
        }
        val link = EditText(this).apply {
            hint = S.t(R.string.ls_hint_link)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI
            setText(old?.url ?: clipboardLink().orEmpty())
            minimumHeight = dp(48)
        }
        val content = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(10), dp(20), 0)
            addView(name, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            addView(link, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (old == null) S.t(R.string.ls_save_link_title) else S.t(R.string.ls_edit_link_title))
            .setView(content)
            .setPositiveButton(S.t(R.string.ls_save), null)
            .setNegativeButton(S.t(R.string.ls_cancel), null)
            .create()
        dialog.show()
        // Set here, so the dialog stays open when something is wrong.
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val url = link.text.toString().trim()
            val problem = MyLinksStore.problem(this, url, index)
            if (problem != null) {
                link.error = problem
                return@setOnClickListener
            }
            val saved = MyLink(name.text.toString().trim().ifEmpty { MyLinksStore.nameFor(url) }, url)
            val list = MyLinksStore.load(this)
            if (index in list.indices) list[index] = saved else list.add(saved)
            MyLinksStore.save(this, list)
            dialog.dismiss()
            build(S.t(R.string.ls_saved_as, saved.name, if (index in list.indices) index + 1 else list.size))
        }
    }
}

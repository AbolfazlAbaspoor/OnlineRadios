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

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = "My links"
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
            text = "My links"
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })
        status = TextView(this).apply {
            text = message
            textSize = 14f * ui.textScale
            ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        container.addView(status, params())
        container.addView(button("Play a link from the clipboard") { playFromClipboard() }, params())
        container.addView(button("Save a new link") { edit(-1) }, params())

        val list = MyLinksStore.load(this)
        if (list.isEmpty()) {
            container.addView(TextView(this).apply {
                text = "You have no saved links yet. Links here are only yours. To add a radio for everybody, suggest it in More options."
                textSize = 16f * ui.textScale
            }, params())
        }
        list.forEachIndexed { i, link ->
            container.addView(button("${link.name}, ${i + 1} of ${list.size}") { options(i) }, params())
        }
    }

    private fun clipboardLink(): String? {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim()
        return text?.takeIf { it.startsWith("http://") || it.startsWith("https://") }
    }

    private fun play(name: String, url: String) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_PLAY_NAME, name)
                .putExtra(MainActivity.EXTRA_PLAY_URL, url)
        )
    }

    private fun playFromClipboard() {
        val url = clipboardLink()
        if (url == null) {
            build("There is no link in the clipboard. Copy a link that starts with http first.")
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
        items.add("Play" to { play(link.name, link.url) })
        if (index > 0) items.add("Move up" to { move(index, -1) })
        if (index < list.size - 1) items.add("Move down" to { move(index, 1) })
        if (index > 0) items.add("Move to the top" to { moveTo(index, 0) })
        items.add("Edit" to { edit(index) })
        items.add("Share" to {
            val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "${link.name}\n${link.url}")
            startActivity(Intent.createChooser(send, "Share the link"))
        })
        items.add("Delete" to { confirmDelete(index) })
        AlertDialog.Builder(this)
            .setTitle(link.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun move(index: Int, by: Int) = moveTo(index, index + by)

    private fun moveTo(from: Int, to: Int) {
        val list = MyLinksStore.load(this)
        if (from !in list.indices || to !in list.indices) return
        val link = list.removeAt(from)
        list.add(to, link)
        MyLinksStore.save(this, list)
        build("${link.name} is now number ${to + 1} of ${list.size}.")
    }

    private fun confirmDelete(index: Int) {
        val list = MyLinksStore.load(this)
        val link = list.getOrNull(index) ?: return
        AlertDialog.Builder(this)
            .setTitle("Delete ${link.name}?")
            .setPositiveButton("Delete") { _, _ ->
                list.removeAt(index)
                MyLinksStore.save(this, list)
                build("${link.name} deleted.")
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    /** [index] -1 means a new link. A link in the clipboard is filled in for you. */
    private fun edit(index: Int) {
        val old = MyLinksStore.load(this).getOrNull(index)
        val name = EditText(this).apply {
            hint = "Name (optional)"
            inputType = InputType.TYPE_CLASS_TEXT
            setText(old?.name.orEmpty())
            minimumHeight = dp(48)
        }
        val link = EditText(this).apply {
            hint = "Link, starts with http"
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
            .setTitle(if (old == null) "Save a link" else "Edit the link")
            .setView(content)
            .setPositiveButton("Save", null)
            .setNegativeButton("Cancel", null)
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
            build("${saved.name} saved as number ${if (index in list.indices) index + 1 else list.size}.")
        }
    }
}

package com.abolfazl.onlineradios

import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/** The common frame of the simple list screens: a scrolling column of headings, lines and buttons. */
abstract class ListScreen : AppCompatActivity() {

    protected lateinit var ui: UiStyle
    protected lateinit var container: LinearLayout

    protected abstract fun titleText(): String
    protected abstract fun build()

    protected fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = titleText()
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

    protected fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.margin }

    protected fun button(label: String, onClick: () -> Unit): MaterialButton {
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

    protected fun addHeading(text: String) {
        container.addView(TextView(this).apply {
            this.text = text
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })
    }

    /** A line of text. A [live] line is read by TalkBack when it changes. */
    protected fun addLine(text: String, live: Boolean = false, size: Float = 14f): TextView {
        val view = TextView(this).apply {
            this.text = text
            textSize = size * ui.textScale
            if (live) ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        container.addView(view, params())
        return view
    }

    protected fun playInMain(name: String, url: String) {
        startActivity(
            android.content.Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_PLAY_NAME, name)
                .putExtra(MainActivity.EXTRA_PLAY_URL, url)
        )
    }

    protected fun copyText(label: String, text: String) {
        val clipboard = getSystemService(android.content.Context.CLIPBOARD_SERVICE) as android.content.ClipboardManager
        clipboard.setPrimaryClip(android.content.ClipData.newPlainText(label, text))
        android.widget.Toast.makeText(this, S.t(R.string.ls_copied), android.widget.Toast.LENGTH_SHORT).show()
    }

    protected fun shareText(text: String) {
        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, text)
        startActivity(android.content.Intent.createChooser(send, S.t(R.string.sh_share_title)))
    }

    /** Saves a link in My links, unless it is already there. Returns the message to show. */
    protected fun saveToMyLinks(name: String, url: String): String {
        val problem = MyLinksStore.problem(this, url)
        if (problem != null) return problem
        val list = MyLinksStore.load(this)
        list.add(MyLink(name.ifBlank { MyLinksStore.nameFor(url) }, url))
        MyLinksStore.save(this, list)
        return S.t(R.string.nx_saved_to_links, name)
    }

    protected fun runOnMain(block: () -> Unit) {
        runOnUiThread { if (!isFinishing && !isDestroyed) block() }
    }
}

package com.abolfazl.onlineradios

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/**
 * For the owner of the project only: the radios people suggested. Approve one and the radio is added to
 * channels.txt for everybody (the workflow add-radio.yml does that when the label "approved" is set).
 * It works only for the GitHub account of the owner, because GitHub itself refuses everybody else.
 */
class ReviewActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout
    private var busy = false
    private var destroyed = false

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = "Radio suggestions"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
            // TalkBack reads a change of the status line without moving the focus.
            ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
        load()
    }

    override fun onDestroy() {
        destroyed = true
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.margin }

    private fun alive() = !destroyed && !isFinishing

    private fun heading(text: String) = TextView(this).apply {
        this.text = text
        textSize = 20f * ui.textScale
        ViewCompat.setAccessibilityHeading(this, true)
    }

    private fun message(text: String) = TextView(this).apply {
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

    private fun show(vararg lines: String, extra: (() -> Unit)? = null) {
        container.removeAllViews()
        container.addView(heading("Radio suggestions"))
        for (line in lines) container.addView(message(line), params())
        extra?.invoke()
    }

    private fun load() {
        if (!Review.isOwner(this)) {
            show("This screen is only for the owner of the project, signed in with his GitHub account.")
            return
        }
        if (busy) return
        busy = true
        show("Loading the suggestions...")
        val app = applicationContext
        CloudSync.background {
            try {
                val token = CloudAuth.accessToken(app)
                val list = GitHubApi.listSuggestions(token)
                CloudSync.onMain { if (alive()) { busy = false; render(list) } }
            } catch (e: Exception) {
                val text = CloudSync.describe(e)
                CloudSync.onMain {
                    if (alive()) {
                        busy = false
                        show(text) { container.addView(button("Try again") { load() }, params()) }
                    }
                }
            }
        }
    }

    private fun render(list: List<GitHubApi.Suggestion>) {
        container.removeAllViews()
        container.addView(heading("Radio suggestions"))
        if (list.isEmpty()) {
            container.addView(message("There are no open suggestions."), params())
        } else {
            container.addView(message("${list.size} suggestions. Choose one to listen, approve or reject it."), params())
        }
        for (s in list) {
            val details = listOf(s.language, s.category).filter { it.isNotEmpty() }.joinToString(", ")
            val label = s.name.ifEmpty { "Without a name" } + (if (details.isEmpty()) "" else ", $details") + ", from ${s.author}"
            container.addView(button(label) { options(s) }, params())
        }
        container.addView(button("Refresh") { load() }, params())
    }

    private fun options(s: GitHubApi.Suggestion) {
        val valid = s.name.isNotEmpty() && s.link.startsWith("http")
        val text = "Name: ${s.name}\nLink: ${s.link}\nLanguage: ${s.language.ifEmpty { "-" }}\n" +
            "Category: ${s.category.ifEmpty { "-" }}\nFrom: ${s.author}"
        AlertDialog.Builder(this)
            .setTitle("Suggestion ${s.number}")
            .setMessage(text)
            .setPositiveButton("Approve") { _, _ ->
                if (!valid) message("This suggestion has no valid name or link. Reject it.") else confirmApprove(s)
            }
            .setNeutralButton("Listen first") { _, _ ->
                if (valid) {
                    startActivity(
                        Intent(this, MainActivity::class.java)
                            .putExtra(MainActivity.EXTRA_PLAY_NAME, s.name)
                            .putExtra(MainActivity.EXTRA_PLAY_URL, s.link)
                    )
                }
            }
            .setNegativeButton("Reject") { _, _ -> confirmReject(s) }
            .show()
    }

    private fun confirmApprove(s: GitHubApi.Suggestion) {
        AlertDialog.Builder(this)
            .setTitle("Add ${s.name} for everybody?")
            .setMessage("It will be added to channels.txt in a minute and appear in the app of all users at their next update.")
            .setPositiveButton("Approve") { _, _ -> run(s, true) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmReject(s: GitHubApi.Suggestion) {
        AlertDialog.Builder(this)
            .setTitle("Reject ${s.name}?")
            .setMessage("The suggestion is closed and a thank-you comment is written.")
            .setPositiveButton("Reject") { _, _ -> run(s, false) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun run(s: GitHubApi.Suggestion, approve: Boolean) {
        if (busy) return
        busy = true
        show(if (approve) "Approving..." else "Rejecting...")
        val app = applicationContext
        CloudSync.background {
            val result = try {
                val token = CloudAuth.accessToken(app)
                if (approve) GitHubApi.approveSuggestion(token, s.number) else GitHubApi.rejectSuggestion(token, s.number)
                if (approve) "Approved. In about a minute the radio is added to channels.txt and the suggestion closes."
                else "Rejected and closed."
            } catch (e: Exception) {
                val code = (e as? GitHubApi.ApiException)?.code
                if (code == 403 || code == 404) {
                    "GitHub refused. The GitHub App needs the permission Issues: Read and write, and must be installed on the repository. " +
                        "After that, sign out and sign in again in the app."
                } else {
                    CloudSync.describe(e)
                }
            }
            CloudSync.onMain {
                if (alive()) {
                    busy = false
                    show(result) { container.addView(button("Back to the suggestions") { load() }, params()) }
                }
            }
        }
    }
}

object Review {
    private const val OWNER = "AbolfazlAbaspoor"

    /** True when the account that is signed in is the owner. GitHub itself still checks every action. */
    fun isOwner(context: Context): Boolean =
        CloudAuth.isSignedIn(context) &&
            Prefs.of(context).getString(Prefs.CLOUD_LOGIN, "").orEmpty().equals(OWNER, ignoreCase = true)
}

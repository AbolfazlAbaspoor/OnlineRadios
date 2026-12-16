package com.abolfazl.onlineradios

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.net.Uri
import android.os.Bundle
import android.text.InputType
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import java.text.DateFormat
import java.util.Date
import kotlin.concurrent.thread

/**
 * The optional account. It uses the user's own GitHub account to keep ONE encrypted backup in a
 * private gist. There is no server of the app. Every result is written in the status line at the top
 * (a live region), so TalkBack reads it out.
 */
class AccountActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var prefs: SharedPreferences
    private lateinit var area: LinearLayout
    private lateinit var statusText: TextView

    private var loginId = 0          // changes to cancel a sign-in that is still waiting
    private var busy = false

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = "Account and cloud backup"
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        prefs = Prefs.of(this)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        container.addView(TextView(this).apply {
            text = "Account and cloud backup"
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })
        statusText = TextView(this).apply {
            textSize = 16f * ui.textScale
            ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        }
        container.addView(statusText, params())
        area = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        container.addView(area, params())

        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)

        render()
        if (savedInstanceState == null && intent.getStringExtra(EXTRA_ACTION) == "backup" &&
            CloudSync.isSignedIn(this)
        ) {
            backupFlow()
        }
    }

    override fun onDestroy() {
        loginId++    // stops a sign-in that is still waiting
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    // ------------------------------------------------------------ Small helpers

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

    private fun text(message: String, size: Float = 16f) = TextView(this).apply {
        text = message
        textSize = size * ui.textScale
    }

    private fun say(message: String) {
        if (statusText.text.toString() != message) statusText.text = message
    }

    private fun alive(): Boolean = !isDestroyed && !isFinishing

    private fun fail(e: Exception) {
        busy = false
        say(CloudSync.describe(e))
        render()
    }

    private fun passwordFields(vararg hints: String): Pair<LinearLayout, List<EditText>> {
        val fields = hints.map { hint ->
            EditText(this).apply {
                this.hint = hint
                inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
                setSingleLine()
                minimumHeight = dp(48)
                contentDescription = hint
            }
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            for (field in fields) addView(field, params(0))
        }
        return Pair(box, fields)
    }

    // ------------------------------------------------------------ Screens

    private fun render() {
        area.removeAllViews()
        when {
            !CloudConfig.isConfigured(this) -> {
                area.addView(text(
                    "The cloud backup is not set up in this version of the app yet. " +
                        "The owner of the app has to add the GitHub app settings first. " +
                        "You can still use Settings > Account and backup > Export settings to save a backup file."
                ))
            }
            CloudSync.isSignedIn(this) -> renderSignedIn()
            else -> renderSignedOut()
        }
    }

    private fun renderSignedOut() {
        area.addView(text(
            "An account is optional. The app works fully without one.\n\n" +
                "With an account, your favorites, settings, layout and sound choices are saved as an encrypted " +
                "backup in your own GitHub account, so you can get them back on a new phone or share them between phones.\n\n" +
                "You need a free GitHub account. If you do not have one, create it at github.com first. " +
                "The app has no server: the backup is encrypted on this phone with a password only you know."
        ))
        area.addView(button("Sign in with GitHub") { startLogin() }, params(ui.margin * 2))
        area.addView(button("Use the app without an account") { finish() }, params())
    }

    private fun renderSignedIn() {
        val login = prefs.getString(Prefs.CLOUD_LOGIN, "").orEmpty()
        area.addView(text(
            "Signed in as $login\nAccount ID: ${CloudSync.accountId(this)}\n" +
                (prefs.getString(Prefs.CLOUD_GIST_ID, null)?.let { "Backup ID: $it\n" } ?: "") +
                "\n" + CloudSync.statusText(this)
        ))

        if (CloudSync.password(this) == null) {
            area.addView(text(
                "The backup password is not saved on this phone. Set it to back up or restore."
            ), params(ui.margin * 2))
            area.addView(button("Enter the backup password") {
                askPassword(prefs.getString(Prefs.CLOUD_GIST_ID, null) != null)
            }, params())
        } else {
            area.addView(button("Back up now") { backupFlow() }, params(ui.margin * 2))
            area.addView(button("Restore from the cloud") { restoreFlow() }, params())
            area.addView(CheckBox(this).apply {
                text = "Sync automatically"
                textSize = 16f * ui.textScale
                minHeight = dp(56)
                isChecked = prefs.getBoolean(Prefs.CLOUD_AUTO_SYNC, false)
                setOnCheckedChangeListener { box, checked ->
                    if (checked && !prefs.getBoolean(Prefs.CLOUD_AUTO_SYNC, false)) {
                        confirmAutoSync(box as CheckBox)
                    } else if (!checked) {
                        prefs.edit().putBoolean(Prefs.CLOUD_AUTO_SYNC, false).apply()
                        say("Automatic sync is off.")
                    }
                }
            }, params())
            area.addView(button("Change the backup password") { changePasswordFlow() }, params())
        }
        area.addView(button("Renew the token") { renewFlow() }, params())
        area.addView(button("Sign out on this phone") { confirmSignOut() }, params())
        area.addView(button("Delete my cloud backup and sign out") { confirmDelete() }, params())
        area.addView(text(
            "Signing out removes the account from this phone only. The backup stays in your GitHub. " +
                "To remove this app's access completely, open GitHub > Settings > Applications and revoke Online Radios.",
            14f
        ), params(ui.margin * 2))
    }

    // ------------------------------------------------------------ Sign in (GitHub device flow)

    private fun startLogin() {
        val clientId = CloudConfig.clientId(this)
        val me = ++loginId
        say("Contacting GitHub...")
        val app = applicationContext
        thread(name = "github-login") {
            try {
                val code = GitHubApi.requestDeviceCode(clientId)
                CloudSync.onMain { if (me == loginId && alive()) showCode(code) }
                var interval = code.interval.coerceAtLeast(5)
                val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
                while (me == loginId && System.currentTimeMillis() < deadline) {
                    Thread.sleep(interval * 1000L)
                    if (me != loginId) return@thread
                    when (val poll = GitHubApi.pollToken(clientId, code.deviceCode)) {
                        is GitHubApi.Poll.Done -> {
                            finishLogin(app, me, poll.tokens)
                            return@thread
                        }
                        is GitHubApi.Poll.Pending -> {}
                        is GitHubApi.Poll.SlowDown -> interval = poll.interval
                        is GitHubApi.Poll.Failed -> {
                            CloudSync.onMain { if (me == loginId && alive()) { say(poll.message); render() } }
                            return@thread
                        }
                    }
                }
                CloudSync.onMain {
                    if (me == loginId && alive()) {
                        say("The code expired. Start the sign-in again.")
                        render()
                    }
                }
            } catch (e: Exception) {
                CloudSync.onMain { if (me == loginId && alive()) fail(e) }
            }
        }
    }

    private fun showCode(code: GitHubApi.DeviceCode) {
        area.removeAllViews()
        val spelled = code.userCode.toCharArray().joinToString(" ")
        say("Your sign-in code is $spelled. Open github.com/login/device and enter it. Waiting for you to approve on GitHub.")
        area.addView(text("Open github.com/login/device and enter this code:"))
        area.addView(TextView(this).apply {
            text = code.userCode
            textSize = 32f * ui.textScale
            typeface = android.graphics.Typeface.MONOSPACE
            contentDescription = "Code $spelled"
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, dp(12))
        })
        // The page opens inside the app, so the browser stays closed.
        area.addView(button("Open the GitHub page here and enter the code") {
            startActivity(
                Intent(this, WebPageActivity::class.java)
                    .putExtra(WebPageActivity.EXTRA_URL, code.verificationUri)
                    .putExtra(WebPageActivity.EXTRA_TITLE, "GitHub sign-in")
            )
        }, params())
        area.addView(button("Open it in the browser instead") {
            try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(code.verificationUri)))
            } catch (e: Exception) {
                Toast.makeText(this, "Could not open the link", Toast.LENGTH_LONG).show()
            }
        }, params())
        area.addView(button("Copy the code") {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("code", code.userCode))
            say("Code copied.")
        }, params())
        area.addView(button("Cancel") {
            loginId++
            say("Sign-in cancelled.")
            render()
        }, params())
    }

    /** Runs on the sign-in thread, after GitHub approved. */
    private fun finishLogin(app: Context, me: Int, tokens: GitHubApi.Tokens) {
        try {
            CloudAuth.save(app, tokens)
            val user = GitHubApi.user(tokens.access)
            val gist = GitHubApi.findBackupGist(tokens.access)
            Prefs.of(app).edit()
                .putLong(Prefs.CLOUD_USER_ID, user.id)
                .putString(Prefs.CLOUD_LOGIN, user.login)
                .also { if (gist != null) it.putString(Prefs.CLOUD_GIST_ID, gist) }
                .apply()
            CloudSync.onMain {
                if (me == loginId && alive()) {
                    say("Signed in as ${user.login}.")
                    render()
                    askPassword(gist != null)
                }
            }
        } catch (e: Exception) {
            CloudSync.onMain { if (alive()) { CloudSync.signOut(this); fail(e) } }
        }
    }

    // ------------------------------------------------------------ Backup password

    /** [existing]: a backup is already in the cloud, so the password of that backup is needed. */
    private fun askPassword(existing: Boolean) {
        val (box, fields) = if (existing) {
            passwordFields("Backup password")
        } else {
            passwordFields("New backup password", "Repeat the password")
        }
        val message = if (existing) {
            "A backup was found in your GitHub. Enter its backup password."
        } else {
            "Create a backup password (at least ${CryptoBox.MIN_PASSWORD_LENGTH} characters). It encrypts your backup " +
                "on this phone before it is uploaded. Nobody can reset it: if you forget it, the backup cannot be opened."
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing) "Backup password" else "Create a backup password")
            .setMessage(message)
            .setView(box)
            .setPositiveButton("Continue", null)
            .also { builder ->
                // GitHub may not show this app the backup of another phone, so it can be entered by hand.
                if (!existing) builder.setNeutralButton("I already have a backup") { _, _ -> askBackupId() }
            }
            .setNegativeButton("Cancel") { _, _ -> cancelPassword() }
            .setOnCancelListener { cancelPassword() } // the Back button and a touch outside the dialog
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val password = fields[0].text.toString()
            if (password.length < CryptoBox.MIN_PASSWORD_LENGTH) {
                fields[0].error = "Use at least ${CryptoBox.MIN_PASSWORD_LENGTH} characters"
                return@setOnClickListener
            }
            if (!existing && fields[1].text.toString() != password) {
                fields[1].error = "The two passwords are not the same"
                return@setOnClickListener
            }
            dialog.dismiss()
            if (existing) checkExistingPassword(password) else {
                CloudSync.setPassword(this, password)
                say("Password saved.")
                render()
                backupFlow()
            }
        }
    }

    /** Back or Cancel on the password question: nothing is saved, nothing is uploaded. */
    private fun cancelPassword() {
        if (CloudSync.password(this) == null) {
            CloudSync.signOut(this)
            say("Cancelled. No backup password was set and you are signed out.")
        } else {
            say("Cancelled. Nothing was changed.")
        }
        render()
    }

    /** The Backup ID is shown on the Account screen of the phone that made the backup. */
    private fun askBackupId() {
        val input = EditText(this).apply {
            hint = "Backup ID"
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine()
            minimumHeight = dp(48)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(input)
        }
        AlertDialog.Builder(this)
            .setTitle("Backup ID")
            .setMessage("Enter the Backup ID shown on the Account screen of the phone that made the backup.")
            .setView(box)
            .setPositiveButton("Continue") { _, _ ->
                val id = input.text.toString().trim().lowercase()
                if (Regex("[0-9a-f]{20,40}").matches(id)) {
                    prefs.edit().putString(Prefs.CLOUD_GIST_ID, id).apply()
                    askPassword(true)
                } else {
                    say("That is not a valid Backup ID.")
                    askPassword(false)
                }
            }
            .setNegativeButton("Cancel") { _, _ -> askPassword(false) }
            .show()
    }

    private fun checkExistingPassword(password: String) {
        busy = true
        say("Checking the password...")
        val app = applicationContext
        CloudSync.background {
            try {
                val remote = CloudSync.fetchRemote(app, password)
                CloudSync.onMain {
                    if (!alive()) return@onMain
                    busy = false
                    if (remote == null) {
                        // The backup disappeared: treat as a new account.
                        say("No backup was found. Create a new backup password.")
                        askPassword(false)
                    } else {
                        CloudSync.setPassword(this, password)
                        render()
                        offerRestore(remote)
                    }
                }
            } catch (e: CryptoBox.WrongPasswordException) {
                CloudSync.onMain {
                    if (!alive()) return@onMain
                    busy = false
                    say("Wrong password. Try again.")
                    askPassword(true)
                }
            } catch (e: Exception) {
                CloudSync.onMain { if (alive()) fail(e) }
            }
        }
    }

    private fun changePasswordFlow() {
        val (box, fields) = passwordFields("New backup password", "Repeat the password")
        val dialog = AlertDialog.Builder(this)
            .setTitle("Change the backup password")
            .setMessage("The cloud backup is encrypted again with the new password. Your other phones will need the new password.")
            .setView(box)
            .setPositiveButton("Change", null)
            .setNegativeButton("Cancel", null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val password = fields[0].text.toString()
            if (password.length < CryptoBox.MIN_PASSWORD_LENGTH) {
                fields[0].error = "Use at least ${CryptoBox.MIN_PASSWORD_LENGTH} characters"
                return@setOnClickListener
            }
            if (fields[1].text.toString() != password) {
                fields[1].error = "The two passwords are not the same"
                return@setOnClickListener
            }
            dialog.dismiss()
            doBackup(password)
        }
    }

    // ------------------------------------------------------------ Backup and restore

    private fun backupFlow() {
        if (busy) return
        busy = true
        say("Checking the cloud...")
        val app = applicationContext
        CloudSync.background {
            try {
                val exists = CloudSync.remoteExists(app)
                CloudSync.onMain {
                    if (!alive()) return@onMain
                    busy = false
                    if (exists) {
                        AlertDialog.Builder(this)
                            .setTitle("Replace the cloud backup?")
                            .setMessage("A backup is already in your cloud. It will be replaced with the settings of this phone.")
                            .setPositiveButton("Replace it") { _, _ -> doBackup() }
                            .setNegativeButton("Cancel") { _, _ -> say("Nothing was changed.") }
                            .show()
                    } else {
                        doBackup()
                    }
                }
            } catch (e: Exception) {
                CloudSync.onMain { if (alive()) fail(e) }
            }
        }
    }

    /** [newPassword]: the password is saved only if the upload with it worked. */
    private fun doBackup(newPassword: String? = null) {
        if (busy) return
        busy = true
        say("Backing up...")
        val app = applicationContext
        CloudSync.background {
            val result = CloudSync.backupNow(app, newPassword)
            CloudSync.onMain {
                busy = false
                if (alive()) {
                    say(if (result.ok) "Backup finished. " + CloudSync.statusText(this) else "Backup failed. " + result.message)
                    render()
                }
            }
        }
    }

    private fun restoreFlow() {
        if (busy) return
        val password = CloudSync.password(this) ?: return
        busy = true
        say("Downloading the backup...")
        val app = applicationContext
        CloudSync.background {
            try {
                val remote = CloudSync.fetchRemote(app, password)
                CloudSync.onMain {
                    if (!alive()) return@onMain
                    busy = false
                    if (remote == null) {
                        say("There is no backup in your cloud yet.")
                    } else {
                        offerRestore(remote)
                    }
                }
            } catch (e: Exception) {
                CloudSync.onMain { if (alive()) fail(e) }
            }
        }
    }

    private fun offerRestore(remote: CloudSync.RemoteInfo) {
        val date = DateFormat.getDateTimeInstance().format(Date(remote.updatedAt))
        val device = remote.deviceName.ifBlank { "another phone" }
        AlertDialog.Builder(this)
            .setTitle("Restore this backup?")
            .setMessage("Backup from $device, made on $date. The settings, favorites and layout on this phone will be replaced by it.")
            .setPositiveButton("Replace my settings") { _, _ ->
                CloudSync.restoreAsync(this, remote) { result ->
                    if (!alive()) return@restoreAsync
                    say(result.message)
                    if (result.ok) {
                        Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                        recreate()
                    }
                }
            }
            .setNegativeButton("Not now") { _, _ ->
                say("Nothing was changed. Your next backup will replace the one in the cloud.")
            }
            .show()
    }

    private fun confirmAutoSync(box: CheckBox) {
        AlertDialog.Builder(this)
            .setTitle("Sync automatically?")
            .setMessage("When you leave the app, changed settings are saved to the cloud backup and replace it. " +
                "When the app opens, a newer backup from another phone is offered to you, and nothing is replaced without asking.")
            .setPositiveButton("Turn on") { _, _ ->
                prefs.edit().putBoolean(Prefs.CLOUD_AUTO_SYNC, true).putBoolean(Prefs.CLOUD_DIRTY, true).apply()
                say("Automatic sync is on.")
            }
            .setNegativeButton("Cancel") { _, _ -> box.isChecked = false }
            .setOnCancelListener { box.isChecked = false }
            .show()
    }

    // ------------------------------------------------------------ Token, sign out, delete

    private fun renewFlow() {
        if (busy) return
        busy = true
        say("Renewing the token...")
        val app = applicationContext
        CloudSync.background {
            try {
                CloudAuth.renew(app)
                CloudSync.onMain {
                    busy = false
                    if (alive()) say("A new token was made and the old one no longer works.")
                }
            } catch (e: Exception) {
                CloudSync.onMain { if (alive()) fail(e) }
            }
        }
    }

    private fun confirmSignOut() {
        AlertDialog.Builder(this)
            .setTitle("Sign out?")
            .setMessage("The account and the backup password are removed from this phone. The backup stays in your GitHub.")
            .setPositiveButton("Sign out") { _, _ ->
                CloudSync.signOut(this)
                say("Signed out.")
                render()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle("Delete the cloud backup?")
            .setMessage("The backup is deleted from your GitHub for good, and you are signed out. The settings on this phone stay.")
            .setPositiveButton("Delete it") { _, _ ->
                busy = true
                say("Deleting...")
                val app = applicationContext
                CloudSync.background {
                    val result = CloudSync.deleteCloudAndSignOut(app)
                    CloudSync.onMain {
                        busy = false
                        if (alive()) {
                            say(result.message)
                            render()
                        }
                    }
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    companion object {
        const val EXTRA_ACTION = "action"
    }
}

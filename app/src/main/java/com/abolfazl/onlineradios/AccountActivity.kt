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
    @Volatile private var pollNow = false   // set to check GitHub at once (the user came back from the GitHub page)
    @Volatile private var loginWaiting = false
    private var busy = false

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.ac_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        prefs = Prefs.of(this)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        container.addView(TextView(this).apply {
            text = S.t(R.string.ac_title)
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

    override fun onResume() {
        super.onResume()
        // Back from the GitHub page: ask GitHub at once instead of waiting for the next turn.
        if (loginWaiting) pollNow = true
    }

    override fun onDestroy() {
        if (isFinishing) loginId++    // stops a sign-in that is still waiting (not on a rotation)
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
                area.addView(text(S.t(R.string.ac_not_configured)))
            }
            CloudSync.isSignedIn(this) -> renderSignedIn()
            else -> renderSignedOut()
        }
    }

    private fun renderSignedOut() {
        area.addView(text(S.t(R.string.ac_intro)))
        area.addView(button(S.t(R.string.ac_sign_in_github)) { startLogin() }, params(ui.margin * 2))
        area.addView(button(S.t(R.string.ac_no_account)) { finish() }, params())
    }

    private fun renderSignedIn() {
        val login = prefs.getString(Prefs.CLOUD_LOGIN, "").orEmpty()
        area.addView(text(
            S.t(R.string.ac_signed_in_info, login, CloudSync.accountId(this)) +
                (prefs.getString(Prefs.CLOUD_GIST_ID, null)?.let { S.t(R.string.ac_backup_id_line, it) } ?: "") +
                "\n" + CloudSync.statusText(this)
        ))

        if (CloudSync.password(this) == null) {
            area.addView(text(
                S.t(R.string.ac_password_missing)
            ), params(ui.margin * 2))
            area.addView(button(S.t(R.string.ac_enter_password)) {
                askPassword(prefs.getString(Prefs.CLOUD_GIST_ID, null) != null)
            }, params())
        } else {
            area.addView(button(S.t(R.string.ac_backup_now)) { backupFlow() }, params(ui.margin * 2))
            area.addView(button(S.t(R.string.ac_restore)) { restoreFlow() }, params())
            area.addView(CheckBox(this).apply {
                text = S.t(R.string.ac_sync_auto)
                textSize = 16f * ui.textScale
                minHeight = dp(56)
                isChecked = prefs.getBoolean(Prefs.CLOUD_AUTO_SYNC, false)
                setOnCheckedChangeListener { box, checked ->
                    if (checked && !prefs.getBoolean(Prefs.CLOUD_AUTO_SYNC, false)) {
                        confirmAutoSync(box as CheckBox)
                    } else if (!checked) {
                        prefs.edit().putBoolean(Prefs.CLOUD_AUTO_SYNC, false).apply()
                        say(S.t(R.string.ac_auto_off))
                    }
                }
            }, params())
            area.addView(button(S.t(R.string.ac_change_password)) { changePasswordFlow() }, params())
        }
        area.addView(button(S.t(R.string.ac_renew_token)) { renewFlow() }, params())
        area.addView(button(S.t(R.string.ac_sign_out_phone)) { confirmSignOut() }, params())
        area.addView(button(S.t(R.string.ac_delete_signout)) { confirmDelete() }, params())
        area.addView(text(
            S.t(R.string.ac_signout_note),
            14f
        ), params(ui.margin * 2))
    }

    // ------------------------------------------------------------ Sign in (GitHub device flow)

    private fun startLogin() {
        val clientId = CloudConfig.clientId(this)
        val me = ++loginId
        pollNow = false
        loginWaiting = false
        say(S.t(R.string.ac_contacting))
        val app = applicationContext
        thread(name = "github-login") {
            try {
                val code = try {
                    GitHubApi.requestDeviceCode(clientId)
                } catch (e: java.io.IOException) {
                    Thread.sleep(1500)
                    GitHubApi.requestDeviceCode(clientId)
                }
                CloudSync.onMain { if (me == loginId && alive()) showCode(code) }
                var interval = code.interval.coerceAtLeast(5)
                val deadline = System.currentTimeMillis() + code.expiresIn * 1000L
                var networkFailures = 0
                loginWaiting = true
                while (me == loginId && System.currentTimeMillis() < deadline) {
                    // Waits in short steps, so a request to check at once is answered quickly.
                    var waited = 0
                    while (waited < interval * 1000 && !pollNow && me == loginId) {
                        Thread.sleep(250)
                        waited += 250
                    }
                    pollNow = false
                    if (me != loginId) return@thread
                    val result = try {
                        GitHubApi.pollToken(clientId, code.deviceCode).also { networkFailures = 0 }
                    } catch (e: java.io.IOException) {
                        // A short loss of the network (for example while the browser is in front) must not end
                        // the sign-in. GitHub keeps the code valid, so just try again.
                        networkFailures++
                        if (networkFailures >= 12) throw e
                        continue
                    }
                    when (val poll = result) {
                        is GitHubApi.Poll.Done -> {
                            finishLogin(app, me, poll.tokens)
                            return@thread
                        }
                        is GitHubApi.Poll.Pending -> {}
                        is GitHubApi.Poll.SlowDown -> interval = maxOf(poll.interval, interval + 5)
                        is GitHubApi.Poll.Failed -> {
                            CloudSync.onMain { if (me == loginId && alive()) { say(poll.message); render() } }
                            return@thread
                        }
                    }
                }
                CloudSync.onMain {
                    if (me == loginId && alive()) {
                        say(S.t(R.string.ac_code_expired))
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
        say(S.t(R.string.ac_code_status, spelled))
        area.addView(text(S.t(R.string.ac_open_enter_code)))
        area.addView(TextView(this).apply {
            text = code.userCode
            textSize = 32f * ui.textScale
            typeface = android.graphics.Typeface.MONOSPACE
            contentDescription = S.t(R.string.ac_code_desc, spelled)
            setTextIsSelectable(true)
            setPadding(0, dp(12), 0, dp(12))
        })
        // A Custom Tab opens over the app and uses the browser's own sign-in, so GitHub is already signed in there.
        area.addView(button(S.t(R.string.ac_open_github_here)) {
            try {
                androidx.browser.customtabs.CustomTabsIntent.Builder().build()
                    .launchUrl(this, Uri.parse(code.verificationUri))
            } catch (e: Exception) {
                openBuiltInPage(code)
            }
        }, params())
        area.addView(button(S.t(R.string.ac_open_builtin)) { openBuiltInPage(code) }, params())
        area.addView(button(S.t(R.string.ac_check_now)) {
            pollNow = true
            say(S.t(R.string.ac_checking_github))
        }, params())
        area.addView(button(S.t(R.string.ac_copy_code)) {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            clipboard.setPrimaryClip(ClipData.newPlainText("code", code.userCode))
            say(S.t(R.string.ac_code_copied))
        }, params())
        area.addView(button(S.t(R.string.ac_cancel)) {
            loginId++
            loginWaiting = false
            say(S.t(R.string.ac_signin_cancelled))
            render()
        }, params())
    }

    private fun openBuiltInPage(code: GitHubApi.DeviceCode) {
        startActivity(
            Intent(this, WebPageActivity::class.java)
                .putExtra(WebPageActivity.EXTRA_URL, code.verificationUri)
                .putExtra(WebPageActivity.EXTRA_TITLE, S.t(R.string.ac_web_title))
        )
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
                    say(S.t(R.string.ac_signed_in_as, user.login))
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
            passwordFields(S.t(R.string.ac_hint_password))
        } else {
            passwordFields(S.t(R.string.ac_hint_new_password), S.t(R.string.ac_hint_repeat))
        }
        val message = if (existing) {
            S.t(R.string.ac_msg_existing)
        } else {
            S.t(R.string.ac_msg_create, CryptoBox.MIN_PASSWORD_LENGTH)
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle(if (existing) S.t(R.string.ac_title_existing) else S.t(R.string.ac_title_create))
            .setMessage(message)
            .setView(box)
            .setPositiveButton(S.t(R.string.ac_continue), null)
            .also { builder ->
                // GitHub may not show this app the backup of another phone, so it can be entered by hand.
                if (!existing) builder.setNeutralButton(S.t(R.string.ac_have_backup)) { _, _ -> askBackupId() }
            }
            .setNegativeButton(S.t(R.string.ac_cancel)) { _, _ -> cancelPassword() }
            .setOnCancelListener { cancelPassword() } // the Back button and a touch outside the dialog
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val password = fields[0].text.toString()
            if (password.length < CryptoBox.MIN_PASSWORD_LENGTH) {
                fields[0].error = S.t(R.string.ac_min_chars, CryptoBox.MIN_PASSWORD_LENGTH)
                return@setOnClickListener
            }
            if (!existing && fields[1].text.toString() != password) {
                fields[1].error = S.t(R.string.ac_mismatch)
                return@setOnClickListener
            }
            dialog.dismiss()
            if (existing) checkExistingPassword(password) else {
                CloudSync.setPassword(this, password)
                say(S.t(R.string.ac_password_saved))
                render()
                backupFlow()
            }
        }
    }

    /** Back or Cancel on the password question: nothing is saved, nothing is uploaded. */
    private fun cancelPassword() {
        if (CloudSync.password(this) == null) {
            CloudSync.signOut(this)
            say(S.t(R.string.ac_cancelled_signed_out))
        } else {
            say(S.t(R.string.ac_cancelled_nothing))
        }
        render()
    }

    /** The Backup ID is shown on the Account screen of the phone that made the backup. */
    private fun askBackupId() {
        val input = EditText(this).apply {
            hint = S.t(R.string.ac_backup_id)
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
            .setTitle(S.t(R.string.ac_backup_id))
            .setMessage(S.t(R.string.ac_backup_id_msg))
            .setView(box)
            .setPositiveButton(S.t(R.string.ac_continue)) { _, _ ->
                val id = input.text.toString().trim().lowercase()
                if (Regex("[0-9a-f]{20,40}").matches(id)) {
                    prefs.edit().putString(Prefs.CLOUD_GIST_ID, id).apply()
                    askPassword(true)
                } else {
                    say(S.t(R.string.ac_invalid_id))
                    askPassword(false)
                }
            }
            .setNegativeButton(S.t(R.string.ac_cancel)) { _, _ -> askPassword(false) }
            .show()
    }

    private fun checkExistingPassword(password: String) {
        busy = true
        say(S.t(R.string.ac_checking_password))
        val app = applicationContext
        CloudSync.background {
            try {
                val remote = CloudSync.fetchRemote(app, password)
                CloudSync.onMain {
                    if (!alive()) return@onMain
                    busy = false
                    if (remote == null) {
                        // The backup disappeared: treat as a new account.
                        say(S.t(R.string.ac_no_backup_found))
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
                    say(S.t(R.string.ac_wrong_password_retry))
                    askPassword(true)
                }
            } catch (e: Exception) {
                CloudSync.onMain { if (alive()) fail(e) }
            }
        }
    }

    private fun changePasswordFlow() {
        val (box, fields) = passwordFields(S.t(R.string.ac_hint_new_password), S.t(R.string.ac_hint_repeat))
        val dialog = AlertDialog.Builder(this)
            .setTitle(S.t(R.string.ac_change_pw_title))
            .setMessage(S.t(R.string.ac_change_pw_msg))
            .setView(box)
            .setPositiveButton(S.t(R.string.ac_change), null)
            .setNegativeButton(S.t(R.string.ac_cancel), null)
            .create()
        dialog.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val password = fields[0].text.toString()
            if (password.length < CryptoBox.MIN_PASSWORD_LENGTH) {
                fields[0].error = S.t(R.string.ac_min_chars, CryptoBox.MIN_PASSWORD_LENGTH)
                return@setOnClickListener
            }
            if (fields[1].text.toString() != password) {
                fields[1].error = S.t(R.string.ac_mismatch)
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
        say(S.t(R.string.ac_checking_cloud))
        val app = applicationContext
        CloudSync.background {
            try {
                val exists = CloudSync.remoteExists(app)
                CloudSync.onMain {
                    if (!alive()) return@onMain
                    busy = false
                    if (exists) {
                        AlertDialog.Builder(this)
                            .setTitle(S.t(R.string.ac_replace_title))
                            .setMessage(S.t(R.string.ac_replace_msg))
                            .setPositiveButton(S.t(R.string.ac_replace_btn)) { _, _ -> doBackup() }
                            .setNegativeButton(S.t(R.string.ac_cancel)) { _, _ -> say(S.t(R.string.ac_nothing_changed)) }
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
        say(S.t(R.string.ac_backing_up))
        val app = applicationContext
        CloudSync.background {
            val result = CloudSync.backupNow(app, newPassword)
            CloudSync.onMain {
                busy = false
                if (alive()) {
                    say(if (result.ok) S.t(R.string.ac_backup_finished_status, CloudSync.statusText(this)) else S.t(R.string.ac_backup_failed_status, result.message))
                    render()
                }
            }
        }
    }

    private fun restoreFlow() {
        if (busy) return
        val password = CloudSync.password(this) ?: return
        busy = true
        say(S.t(R.string.ac_downloading))
        val app = applicationContext
        CloudSync.background {
            try {
                val remote = CloudSync.fetchRemote(app, password)
                CloudSync.onMain {
                    if (!alive()) return@onMain
                    busy = false
                    if (remote == null) {
                        say(S.t(R.string.ac_no_backup_yet))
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
        val device = remote.deviceName.ifBlank { S.t(R.string.ac_another_phone) }
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.ac_restore_title))
            .setMessage(S.t(R.string.ac_restore_msg, device, date))
            .setPositiveButton(S.t(R.string.ac_replace_settings)) { _, _ ->
                CloudSync.restoreAsync(this, remote) { result ->
                    if (!alive()) return@restoreAsync
                    say(result.message)
                    if (result.ok) {
                        Toast.makeText(this, result.message, Toast.LENGTH_LONG).show()
                        recreate()
                    }
                }
            }
            .setNegativeButton(S.t(R.string.ac_not_now)) { _, _ ->
                say(S.t(R.string.ac_not_now_msg))
            }
            .show()
    }

    private fun confirmAutoSync(box: CheckBox) {
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.ac_autosync_title))
            .setMessage(S.t(R.string.ac_autosync_msg))
            .setPositiveButton(S.t(R.string.ac_turn_on)) { _, _ ->
                prefs.edit().putBoolean(Prefs.CLOUD_AUTO_SYNC, true).putBoolean(Prefs.CLOUD_DIRTY, true).apply()
                say(S.t(R.string.ac_autosync_on))
            }
            .setNegativeButton(S.t(R.string.ac_cancel)) { _, _ -> box.isChecked = false }
            .setOnCancelListener { box.isChecked = false }
            .show()
    }

    // ------------------------------------------------------------ Token, sign out, delete

    private fun renewFlow() {
        if (busy) return
        busy = true
        say(S.t(R.string.ac_renewing))
        val app = applicationContext
        CloudSync.background {
            try {
                CloudAuth.renew(app)
                CloudSync.onMain {
                    busy = false
                    if (alive()) say(S.t(R.string.ac_token_renewed))
                }
            } catch (e: Exception) {
                CloudSync.onMain { if (alive()) fail(e) }
            }
        }
    }

    private fun confirmSignOut() {
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.ac_signout_title))
            .setMessage(S.t(R.string.ac_signout_msg))
            .setPositiveButton(S.t(R.string.ac_signout_btn)) { _, _ ->
                CloudSync.signOut(this)
                say(S.t(R.string.ac_signed_out))
                render()
            }
            .setNegativeButton(S.t(R.string.ac_cancel), null)
            .show()
    }

    private fun confirmDelete() {
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.ac_delete_title))
            .setMessage(S.t(R.string.ac_delete_msg))
            .setPositiveButton(S.t(R.string.ac_delete_btn)) { _, _ ->
                busy = true
                say(S.t(R.string.ac_deleting))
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
            .setNegativeButton(S.t(R.string.ac_cancel), null)
            .show()
    }

    companion object {
        const val EXTRA_ACTION = "action"
    }
}

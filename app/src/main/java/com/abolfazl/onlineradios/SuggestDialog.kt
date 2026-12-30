package com.abolfazl.onlineradios

import android.content.Context
import android.content.Intent
import android.text.InputType
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.Toast
import androidx.appcompat.app.AlertDialog

/**
 * Lets any user suggest a radio. Nothing is added automatically: the suggestion goes to the
 * owner (as a GitHub issue, or shared by any app), and the owner decides.
 */
object SuggestDialog {

    fun show(context: Context, presetName: String = "", presetLink: String = "") {
        fun field(hint: String, type: Int): EditText = EditText(context).apply {
            this.hint = hint
            inputType = type
            minimumHeight = (48 * context.resources.displayMetrics.density).toInt()
        }

        val name = field(S.t(R.string.up_sg_name), InputType.TYPE_CLASS_TEXT)
        val link = field(S.t(R.string.up_sg_link), InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI)
        name.setText(presetName)
        link.setText(presetLink)
        val language = field(S.t(R.string.up_sg_language), InputType.TYPE_CLASS_TEXT)
        val category = field(S.t(R.string.up_sg_category), InputType.TYPE_CLASS_TEXT)

        val pad = (20 * context.resources.displayMetrics.density).toInt()
        val content = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(pad, pad / 2, pad, 0)
            for (view in listOf(name, link, language, category)) {
                addView(view, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            }
        }

        val dialog = AlertDialog.Builder(context)
            .setTitle(S.t(R.string.up_sg_title))
            .setView(content)
            .setPositiveButton(S.t(R.string.up_sg_send), null)
            .setNeutralButton(S.t(R.string.up_sg_share), null)
            .setNegativeButton(S.t(R.string.up_cancel), null)
            .create()
        dialog.show()

        // Set here, so the dialog stays open when something is missing.
        fun valid(): Boolean {
            if (name.text.isBlank()) {
                name.error = S.t(R.string.up_sg_err_name)
                return false
            }
            val address = link.text.toString().trim()
            if (!address.startsWith("http://") && !address.startsWith("https://")) {
                link.error = S.t(R.string.up_sg_err_link)
                return false
            }
            if (ChannelStore.isKnown(context, address)) {
                link.error = S.t(R.string.up_sg_err_dup)
                return false
            }
            return true
        }

        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            if (!valid()) return@setOnClickListener
            val app = context.applicationContext
            if (!CloudAuth.isSignedIn(app)) {
                Toast.makeText(
                    context,
                    S.t(R.string.up_sg_signin),
                    Toast.LENGTH_LONG
                ).show()
                return@setOnClickListener
            }
            val n = name.text.toString().trim()
            val l = link.text.toString().trim()
            val lang = language.text.toString().trim()
            val cat = category.text.toString().trim()
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
            CloudSync.background {
                var sent = false
                val message = try {
                    GitHubApi.createSuggestion(CloudAuth.accessToken(app), n, l, lang, cat)
                    sent = true
                    S.t(R.string.up_sg_sent)
                } catch (e: Exception) {
                    val code = (e as? GitHubApi.ApiException)?.code
                    if (code == 403 || code == 404) S.t(R.string.up_sg_refused) else CloudSync.describe(e)
                }
                CloudSync.onMain {
                    Toast.makeText(app, message, Toast.LENGTH_LONG).show()
                    if (sent) {
                        try { dialog.dismiss() } catch (e: Exception) { }
                    } else {
                        try { dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = true } catch (e: Exception) { }
                    }
                }
            }
        }

        dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
            if (!valid()) return@setOnClickListener
            val text = "Radio suggestion for Online Radios\n" +
                "Name: ${name.text.toString().trim()}\n" +
                "Link: ${link.text.toString().trim()}\n" +
                "Language: ${language.text.toString().trim()}\n" +
                "Category: ${category.text.toString().trim()}\n" +
                "Send this to ${MainActivity.CHANNEL_HANDLE}"
            val send = Intent(Intent.ACTION_SEND).apply {
                type = "text/plain"
                putExtra(Intent.EXTRA_TEXT, text)
            }
            context.startActivity(Intent.createChooser(send, S.t(R.string.up_sg_chooser)))
            dialog.dismiss()
        }
    }
}

package com.abolfazl.onlineradios

import android.content.Context
import androidx.appcompat.app.AlertDialog

/** Asks which languages of radios the user wants to see. Used on the first run and from Settings. */
object LanguageDialog {

    fun show(context: Context, firstTime: Boolean, onDone: () -> Unit = {}) {
        val prefs = Prefs.of(context)
        val languages = ChannelStore.knownLanguages(context)
        val chosen = prefs.getStringSet(Prefs.LANGUAGES, emptySet()).orEmpty().map { it.lowercase() }
        val checked = BooleanArray(languages.size) { languages[it].lowercase() in chosen }

        AlertDialog.Builder(context)
            .setTitle(S.t(R.string.m_lang_title))
            .setMultiChoiceItems(languages.toTypedArray(), checked) { _, which, isChecked ->
                checked[which] = isChecked
            }
            .setPositiveButton(S.t(R.string.m_save)) { _, _ ->
                val set = languages.filterIndexed { i, _ -> checked[i] }.toSet()
                prefs.edit()
                    .putStringSet(Prefs.LANGUAGES, set)
                    .putBoolean(Prefs.ALL_LANGUAGES, false)
                    .apply()
            }
            .setNegativeButton(if (firstTime) S.t(R.string.m_show_all_languages) else S.t(R.string.m_cancel)) { _, _ ->
                if (firstTime) {
                    prefs.edit().putStringSet(Prefs.LANGUAGES, emptySet()).apply()
                }
            }
            .setOnDismissListener {
                // Ask only once, even if the dialog was closed with Back.
                prefs.edit().putBoolean(Prefs.LANGUAGES_ASKED, true).apply()
                onDone()
            }
            .show()
    }
}

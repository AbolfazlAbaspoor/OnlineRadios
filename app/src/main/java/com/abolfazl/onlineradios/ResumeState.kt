package com.abolfazl.onlineradios

import android.content.Context
import android.content.Intent
import androidx.core.content.ContextCompat

/**
 * Remembers the radio that is playing, so it can start again after the app was updated.
 * Kept in a file of its own, not in the backup.
 */
object ResumeState {

    private const val FILE = "resume_state"

    private fun file(context: Context) = context.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    fun set(context: Context, playing: Boolean, name: String? = null, url: String? = null) {
        val edit = file(context).edit().putBoolean("playing", playing)
        if (name != null) edit.putString("name", name)
        if (url != null) edit.putString("url", url)
        edit.apply()
    }

    /** Written when the person quits the app: was the radio playing at that moment? */
    fun setExit(context: Context, playing: Boolean) {
        file(context).edit().putBoolean("exit_playing", playing).apply()
    }

    /** Was the radio playing when the app was left? After a quit this is what the person left; otherwise the last known state. */
    fun wasPlayingOnExit(context: Context): Boolean {
        val st = file(context)
        return if (st.contains("exit_playing")) st.getBoolean("exit_playing", false) else st.getBoolean("playing", false)
    }

    fun clearExit(context: Context) {
        file(context).edit().remove("exit_playing").apply()
    }

    /** The last radio that was played: name and link, or null when there is none. */
    fun last(context: Context): Pair<String, String>? {
        val st = file(context)
        val url = st.getString("url", null) ?: return null
        return Pair(st.getString("name", null).orEmpty(), url)
    }

    /** Called after the app was replaced by a new version. */
    fun resumeIfNeeded(context: Context) {
        val st = file(context)
        if (!st.getBoolean("playing", false)) return
        if (!Prefs.of(context).getBoolean(Prefs.RESUME_AFTER_UPDATE, true)) return
        val url = st.getString("url", null) ?: return
        val name = st.getString("name", null).orEmpty()
        val start = Intent(context, PlaybackService::class.java)
            .setAction(PlaybackService.ACTION_RESUME)
            .putExtra(PlaybackService.EXTRA_NAME, name)
            .putExtra(PlaybackService.EXTRA_URL, url)
        try {
            ContextCompat.startForegroundService(context, start)
        } catch (e: Exception) {
            // Android may refuse to start a service from the background. The radio then starts when the app is opened.
        }
    }
}

package com.abolfazl.onlineradios

import android.content.Context
import android.content.Intent
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity

/** One line of the change list. [action] is the screen it can open, or null. */
class ChangeItem(val text: String, val action: String?)

class ChangeRelease(val version: String, val items: List<ChangeItem>)

/** A tip made for this user. */
class Tip(val text: String, val action: String?)

object Changes {

    private const val STATE = "changes_state" // a file of its own, not part of the backup

    private fun state(context: Context) = context.getSharedPreferences(STATE, Context.MODE_PRIVATE)

    /** The list from assets/changelog.txt, newest version first. */
    fun all(context: Context): List<ChangeRelease> {
        val text = try {
            context.assets.open("changelog.txt").bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            return emptyList()
        }
        val result = ArrayList<ChangeRelease>()
        var version: String? = null
        var items = ArrayList<ChangeItem>()
        fun close() {
            val v = version
            if (v != null) result.add(ChangeRelease(v, items))
            items = ArrayList()
        }
        for (raw in text.lines()) {
            val line = raw.trim()
            if (line.startsWith("## ")) {
                close()
                version = line.removePrefix("## ").trim()
            } else if (line.startsWith("- ")) {
                val action = Regex("\\{([a-z_]+)\\}\\s*$").find(line)?.groupValues?.get(1)
                items.add(ChangeItem(line.removePrefix("- ").replace(Regex("\\s*\\{[a-z_]+\\}\\s*$"), ""), action))
            }
        }
        close()
        return result
    }

    fun lastSeen(context: Context): String? = state(context).getString("last_seen", null)

    fun markSeen(context: Context) {
        state(context).edit().putString("last_seen", UpdateManager.currentVersion(context)).apply()
    }

    /** What is new after [seen] up to the installed version. */
    fun since(context: Context, seen: String?): List<ChangeRelease> {
        val current = UpdateManager.currentVersion(context)
        return all(context).filter {
            !UpdateManager.isNewer(it.version, current) && (seen == null || UpdateManager.isNewer(it.version, seen))
        }
    }

    /** After an update, a short message with what changed. A first install shows nothing. */
    fun announceIfUpdated(activity: AppCompatActivity) {
        val seen = lastSeen(activity)
        val current = UpdateManager.currentVersion(activity)
        if (seen == current) return
        // A first install has not answered the first-run questions yet, so it has nothing to be told about.
        if (seen == null && !Prefs.of(activity).getBoolean(Prefs.LANGUAGES_ASKED, false)) {
            markSeen(activity)
            return
        }
        val releases = if (seen == null) all(activity).take(1) else since(activity, seen)
        markSeen(activity)
        if (releases.isEmpty()) return
        val lines = releases.flatMap { it.items }.take(6).joinToString("\n") { "• " + it.text }
        AlertDialog.Builder(activity)
            .setTitle("Updated to $current")
            .setMessage(lines)
            .setPositiveButton("See all and tips") { _, _ -> activity.startActivity(Intent(activity, ChangesActivity::class.java)) }
            .setNegativeButton("Close", null)
            .show()
    }

    /** Up to three tips, chosen from what this user has not tried yet. */
    fun tips(context: Context): List<Tip> {
        val prefs = Prefs.of(context)
        val list = ArrayList<Tip>()
        if ((prefs.getStringSet(Prefs.FAVORITES, emptySet()) ?: emptySet()).isEmpty()) {
            list.add(Tip("Long-press a radio to make it a favorite. Favorites come first.", null))
        }
        if (AlarmStore.load(context).isEmpty()) list.add(Tip("Wake up to a radio. Set an alarm.", "alarm"))
        if (!prefs.getBoolean(Prefs.EQ_ENABLED, false)) list.add(Tip("Try the equalizer and bass boost.", "equalizer"))
        if (!CloudAuth.isSignedIn(context)) list.add(Tip("Keep your settings safe. Back up with GitHub.", "account"))
        if (!prefs.getBoolean(Prefs.HISTORY_ENABLED, false)) list.add(Tip("Turn on history to sort recently played first.", "history"))
        list.add(Tip("Know a good radio? Suggest it.", "suggest"))
        return list.take(3)
    }

    /** Opens the screen of an action key. */
    fun open(activity: AppCompatActivity, action: String) {
        when (action) {
            "alarm" -> activity.startActivity(Intent(activity, AlarmActivity::class.java))
            "equalizer" -> activity.startActivity(Intent(activity, EqualizerActivity::class.java))
            "history" -> activity.startActivity(Intent(activity, HistoryActivity::class.java))
            "account" -> activity.startActivity(Intent(activity, AccountActivity::class.java))
            "suggest" -> SuggestDialog.show(activity)
            "songs" -> activity.startActivity(Intent(activity, SongsActivity::class.java))
            "fav_order" -> activity.startActivity(Intent(activity, FavoritesOrderActivity::class.java))
            "my_links" -> activity.startActivity(Intent(activity, MyLinksActivity::class.java))
            "changes" -> activity.startActivity(Intent(activity, ChangesActivity::class.java))
        }
    }
}

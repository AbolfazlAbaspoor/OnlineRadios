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

    private fun readAsset(context: Context, name: String): String =
        context.assets.open(name).bufferedReader().use { it.readText() }

    /** The list from assets/changelog.txt (changelog_fa.txt in Persian), newest version first. */
    fun all(context: Context): List<ChangeRelease> {
        val text = try {
            readAsset(context, if (S.isPersian()) "changelog_fa.txt" else "changelog.txt")
        } catch (e: Exception) {
            try {
                readAsset(context, "changelog.txt")
            } catch (e2: Exception) {
                return emptyList()
            }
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
        // Versions before 2.4 did not remember the version. Such a phone is shown everything since 2.2.
        val releases = since(activity, seen ?: "2.2")
        markSeen(activity)
        if (releases.isEmpty()) return
        // Every version between the old one and this one, newest first, each with its own heading.
        val lines = releases.joinToString("\n\n") { release ->
            S.t(R.string.up_version_h, release.version) + "\n" + release.items.joinToString("\n") { "• " + it.text }
        }
        AlertDialog.Builder(activity)
            .setTitle(S.t(R.string.up_updated_to, current))
            .setMessage(lines)
            .setPositiveButton(S.t(R.string.up_see_all)) { _, _ -> activity.startActivity(Intent(activity, ChangesActivity::class.java)) }
            .setNegativeButton(S.t(R.string.up_close), null)
            .show()
    }

    /** Up to three tips, chosen from what this user has not tried yet. */
    fun tips(context: Context): List<Tip> {
        val prefs = Prefs.of(context)
        val list = ArrayList<Tip>()
        if ((prefs.getStringSet(Prefs.FAVORITES, emptySet()) ?: emptySet()).isEmpty()) {
            list.add(Tip(S.t(R.string.up_tip_fav), null))
        }
        if (AlarmStore.load(context).isEmpty()) list.add(Tip(S.t(R.string.up_tip_alarm), "alarm"))
        if (!prefs.getBoolean(Prefs.EQ_ENABLED, false)) list.add(Tip(S.t(R.string.up_tip_eq), "equalizer"))
        if (!CloudAuth.isSignedIn(context)) list.add(Tip(S.t(R.string.up_tip_backup), "account"))
        if (!prefs.getBoolean(Prefs.HISTORY_ENABLED, false)) list.add(Tip(S.t(R.string.up_tip_history), "history"))
        list.add(Tip(S.t(R.string.up_tip_suggest), "suggest"))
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
            "podcasts" -> activity.startActivity(Intent(activity, PodcastsActivity::class.java))
        }
    }
}

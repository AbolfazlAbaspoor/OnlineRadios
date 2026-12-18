package com.abolfazl.onlineradios

import android.app.DownloadManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.concurrent.TimeUnit

/**
 * Updates of the app itself. The newest version is read from the GitHub Releases of the project.
 * The download is done by Android's download manager: it goes on in the background, survives a restart
 * of the phone, shows its own progress notification, and continues after a lost connection.
 * Android always asks the user before installing, and the app cannot skip that.
 */
object UpdateManager {

    private const val RELEASES_URL = "https://api.github.com/repos/AbolfazlAbaspoor/OnlineRadios/releases?per_page=20"
    private const val STATE = "update_state"        // a file of its own, not part of the backup
    private const val CHANNEL = "updates"
    private const val CHECK_EVERY_MS = 12L * 60 * 60 * 1000

    class Info(val version: String, val url: String, val size: Long, val notes: String)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private fun state(context: Context) = context.getSharedPreferences(STATE, Context.MODE_PRIVATE)

    fun currentVersion(context: Context): String =
        try {
            context.packageManager.getPackageInfo(context.packageName, 0).versionName ?: "0"
        } catch (e: Exception) {
            "0"
        }

    /** True when [a] is a newer version than [b]. Works for 2.1.1, 2.2, v2.10 and so on. */
    fun isNewer(a: String, b: String): Boolean {
        fun parts(v: String) = v.trim().removePrefix("v").split('.').map { it.filter(Char::isDigit).toIntOrNull() ?: 0 }
        val x = parts(a)
        val y = parts(b)
        for (i in 0 until maxOf(x.size, y.size)) {
            val p = x.getOrElse(i) { 0 }
            val q = y.getOrElse(i) { 0 }
            if (p != q) return p > q
        }
        return false
    }

    /**
     * Runs on a background thread. Returns null when the check failed (no connection, no release).
     * The notes hold what changed in every version newer than the installed one.
     */
    private fun fetchLatest(current: String): Info? {
        return try {
            val request = Request.Builder().url(RELEASES_URL)
                .header("Accept", "application/vnd.github+json")
                .header("User-Agent", "OnlineRadios").get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return null
                val releases = JSONArray(response.body?.string().orEmpty())
                var latest: Info? = null
                val notes = StringBuilder()
                for (i in 0 until releases.length()) {
                    val o = releases.getJSONObject(i)
                    if (o.optBoolean("draft") || o.optBoolean("prerelease")) continue
                    val version = o.optString("tag_name").removePrefix("v")
                    val assets = o.optJSONArray("assets") ?: continue
                    var apk: JSONObject? = null
                    for (j in 0 until assets.length()) {
                        if (assets.getJSONObject(j).optString("name").endsWith(".apk")) apk = assets.getJSONObject(j)
                    }
                    if (apk == null) continue
                    if (latest == null || isNewer(version, latest.version)) {
                        latest = Info(version, apk.getString("browser_download_url"), apk.optLong("size"), "")
                    }
                    if (isNewer(version, current)) {
                        val body = o.optString("body").trim()
                        if (body.isNotEmpty()) notes.append("Version ").append(version).append(":\n").append(body).append("\n\n")
                    }
                }
                latest?.let { Info(it.version, it.url, it.size, notes.toString().trim()) }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** A newer version found by the last check: its number and what is new in it. Null when there is none. */
    fun waitingNotes(context: Context): Pair<String, String>? {
        val st = state(context)
        val version = st.getString("newer_version", null) ?: return null
        if (!isNewer(version, currentVersion(context))) return null
        return Pair(version, st.getString("newer_notes", "").orEmpty().ifEmpty { "A new version is ready." })
    }

    private fun apkFile(context: Context, version: String): File =
        File(context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), "OnlineRadios-$version.apk")

    /** The downloaded update that is waiting to be installed, or null. */
    fun readyFile(context: Context): File? {
        val version = state(context).getString("ready_version", null) ?: return null
        if (!isNewer(version, currentVersion(context))) return null
        return apkFile(context, version).takeIf { it.exists() }
    }

    // ------------------------------------------------------------ When the app opens

    fun onAppStart(activity: AppCompatActivity) {
        val st = state(activity)
        val launches = st.getInt("launches", 0) + 1
        st.edit().putInt("launches", launches).apply()
        val prefs = Prefs.of(activity)
        if (!prefs.getBoolean(Prefs.UPDATE_ASKED, false)) {
            // Asked once, from the second start on, so it does not pile up with the first-run questions.
            if (launches >= 2) askFirst(activity)
            return
        }
        if (!prefs.getBoolean(Prefs.UPDATE_CHECK, false)) return
        if (System.currentTimeMillis() - st.getLong("last_check", 0) < CHECK_EVERY_MS) return
        check(activity, manual = false)
    }

    private fun askFirst(activity: AppCompatActivity) {
        AlertDialog.Builder(activity)
            .setTitle("New versions of the app")
            .setMessage(
                "Do you want the app to look for a new version when it opens? " +
                    "If there is one, it asks you before it downloads anything. " +
                    "You can change this later in Settings, Other."
            )
            .setPositiveButton("Yes, look for updates") { _, _ ->
                Prefs.of(activity).edit().putBoolean(Prefs.UPDATE_ASKED, true).putBoolean(Prefs.UPDATE_CHECK, true).apply()
                check(activity, manual = false)
            }
            .setNegativeButton("No") { _, _ ->
                Prefs.of(activity).edit().putBoolean(Prefs.UPDATE_ASKED, true).putBoolean(Prefs.UPDATE_CHECK, false).apply()
            }
            .setCancelable(false)
            .show()
    }

    // ------------------------------------------------------------ Check, offer, download

    fun check(activity: AppCompatActivity, manual: Boolean) {
        val app = activity.applicationContext
        if (manual) Toast.makeText(app, "Looking for a new version...", Toast.LENGTH_SHORT).show()
        CloudSync.background {
            val info = fetchLatest(currentVersion(app))
            CloudSync.onMain {
                val edit = state(app).edit().putLong("last_check", System.currentTimeMillis())
                if (info != null && isNewer(info.version, currentVersion(app))) {
                    edit.putString("newer_version", info.version).putString("newer_notes", info.notes)
                } else if (info != null) {
                    edit.remove("newer_version").remove("newer_notes")
                }
                edit.apply()
                if (activity.isFinishing || activity.isDestroyed) return@onMain
                val current = currentVersion(app)
                when {
                    info == null -> if (manual) Toast.makeText(app, "Could not check now. Try again later.", Toast.LENGTH_LONG).show()
                    !isNewer(info.version, current) ->
                        if (manual) Toast.makeText(app, "You have the newest version, $current.", Toast.LENGTH_LONG).show()
                    readyFile(app) != null && state(app).getString("ready_version", null) == info.version ->
                        offerInstall(activity)
                    !manual && state(app).getString("skip_version", null) == info.version -> Unit
                    !manual && Prefs.of(app).getBoolean(Prefs.UPDATE_AUTO_DOWNLOAD, false) -> {
                        startDownload(app, info)
                    }
                    else -> offer(activity, info)
                }
            }
        }
    }

    private fun sizeText(bytes: Long) = if (bytes > 0) " (${bytes / (1024 * 1024) + 1} MB)" else ""

    private fun offer(activity: AppCompatActivity, info: Info) {
        AlertDialog.Builder(activity)
            .setTitle("New version ${info.version}")
            .setMessage(
                (if (info.notes.isNotEmpty()) info.notes.take(900) + "\n\n" else "") +
                    "Version ${info.version}${sizeText(info.size)} downloads in the background. You get a notification when it is ready."
            )
            .setPositiveButton("Download") { _, _ -> startDownload(activity.applicationContext, info) }
            .setNeutralButton("Skip this version") { _, _ ->
                state(activity).edit().putString("skip_version", info.version).apply()
            }
            .setNegativeButton("Later", null)
            .show()
    }

    fun startDownload(context: Context, info: Info) {
        val app = context.applicationContext
        val manager = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val file = apkFile(app, info.version)
        if (file.exists()) file.delete()
        val wifiOnly = Prefs.of(app).getBoolean(Prefs.UPDATE_WIFI_ONLY, false)
        try {
            val request = DownloadManager.Request(Uri.parse(info.url))
                .setTitle("Online Radios ${info.version}")
                .setDescription("Downloading the update")
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(!wifiOnly)
                .setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, file.name)
            val id = manager.enqueue(request)
            state(app).edit().putLong("download_id", id).putString("pending_version", info.version).apply()
            Toast.makeText(
                app,
                if (wifiOnly) "Download started. It waits for Wi-Fi if needed." else "Download started in the background.",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Toast.makeText(app, "Could not start the download.", Toast.LENGTH_LONG).show()
        }
    }

    // ------------------------------------------------------------ Install

    private fun installIntent(context: Context, file: File): Intent {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }

    private fun offerInstall(activity: AppCompatActivity) {
        AlertDialog.Builder(activity)
            .setTitle("Update is ready")
            .setMessage("The new version is downloaded. Install it now? Android will ask you to confirm.")
            .setPositiveButton("Install") { _, _ -> install(activity) }
            .setNegativeButton("Later", null)
            .show()
    }

    /** Opens Android's installer for the downloaded update. */
    fun install(activity: AppCompatActivity) {
        val file = readyFile(activity)
        if (file == null) {
            Toast.makeText(activity, "No downloaded update is waiting.", Toast.LENGTH_LONG).show()
            return
        }
        try {
            activity.startActivity(installIntent(activity, file))
        } catch (e: Exception) {
            Toast.makeText(activity, "Could not open the installer.", Toast.LENGTH_LONG).show()
        }
    }

    /** Called by the receiver when the download manager says a download is done. */
    fun onDownloadComplete(context: Context, id: Long) {
        val st = state(context)
        if (st.getLong("download_id", -1) != id) return
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val cursor = manager.query(DownloadManager.Query().setFilterById(id))
        val success = cursor.use {
            it.moveToFirst() && it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)) == DownloadManager.STATUS_SUCCESSFUL
        }
        if (!success) return
        val version = st.getString("pending_version", null) ?: return
        st.edit().putString("ready_version", version).apply()
        val file = readyFile(context) ?: return

        val notifications = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, "Updates", NotificationManager.IMPORTANCE_DEFAULT))
        }
        val open = PendingIntent.getActivity(
            context, 7, installIntent(context, file),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle("Online Radios $version is ready")
            .setContentText("Tap to install the update.")
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            notifications.notify(7001, notification)
        } catch (e: SecurityException) {
            // No permission to show notifications; the update can still be installed from Settings.
        }
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        UpdateManager.onDownloadComplete(context.applicationContext, intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1))
    }
}

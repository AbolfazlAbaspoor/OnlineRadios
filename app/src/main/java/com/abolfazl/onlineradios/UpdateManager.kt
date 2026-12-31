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
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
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
import java.lang.ref.WeakReference
import java.util.concurrent.TimeUnit
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters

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
    private const val WATCH_EVERY_MS = 60_000L
    private const val LATEST_PAGE = "https://github.com/AbolfazlAbaspoor/OnlineRadios/releases/latest"

    /** The main screen while it is in front. Used to open the installer by itself when a download is done. */
    @Volatile var visible: WeakReference<AppCompatActivity>? = null
    @Volatile private var progressShowing = false
    private var offeredVersion: String? = null
    private val watchHandler = Handler(Looper.getMainLooper())
    private var watching: AppCompatActivity? = null
    private val watchTick = object : Runnable {
        override fun run() {
            val a = watching ?: return
            silentCheck(a)
            watchHandler.postDelayed(this, WATCH_EVERY_MS)
        }
    }

    class Info(val version: String, val url: String, val size: Long, val notes: String)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private val noRedirect = client.newBuilder().followRedirects(false).followSslRedirects(false).build()

    /**
     * The newest release number, read from the "latest release" page. This is not the GitHub API, so it has
     * no request limit and is cheap enough to ask every minute. Null when it could not be read.
     */
    private fun latestTag(): String? = try {
        val request = Request.Builder().url(LATEST_PAGE).head().header("User-Agent", "OnlineRadios").build()
        noRedirect.newCall(request).execute().use { response ->
            response.header("Location")?.substringAfterLast("/tag/", "")?.removePrefix("v")
                ?.takeIf { it.isNotEmpty() && it[0].isDigit() }
        }
    } catch (e: Exception) {
        null
    }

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
    /**
     * A release text holds English, then the marker, then Persian. The part in the app language is shown.
     * An old release with English only shows the Persian list this app already has, when it has one.
     */
    fun pickNotes(version: String, body: String): String {
        val marker = "<!--fa-->"
        val i = body.indexOf(marker)
        if (i < 0) {
            if (S.isPersian()) {
                val local = try {
                    Changes.all(RadioApp.instance).firstOrNull { it.version == version }?.items?.joinToString("\n") { "- " + it.text }
                } catch (e: Exception) {
                    null
                }
                if (!local.isNullOrEmpty()) return local
            }
            return body.trim()
        }
        val english = body.substring(0, i).trim().removeSuffix("---").trim()
        val persian = body.substring(i + marker.length).trim()
        return if (S.isPersian() && persian.isNotEmpty()) persian else english
    }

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
                        val body = pickNotes(version, o.optString("body"))
                        if (body.isNotEmpty()) notes.append(S.t(R.string.up_version_heading, version)).append("\n").append(body).append("\n\n")
                    }
                }
                latest?.let { Info(it.version, it.url, it.size, notes.toString().trim()) }
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Looks up the release of one version (any version that was published). [done] runs on the main thread. */
    fun findRelease(version: String, done: (Info?, Boolean) -> Unit) {
        CloudSync.background {
            var found: Info? = null
            var failed = false
            try {
                val request = Request.Builder().url("https://api.github.com/repos/AbolfazlAbaspoor/OnlineRadios/releases?per_page=100")
                    .header("Accept", "application/vnd.github+json").header("User-Agent", "OnlineRadios").get().build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) {
                        failed = true
                    } else {
                        val releases = JSONArray(response.body?.string().orEmpty())
                        for (i in 0 until releases.length()) {
                            val o = releases.getJSONObject(i)
                            if (o.optBoolean("draft")) continue
                            if (o.optString("tag_name").removePrefix("v") != version) continue
                            val assets = o.optJSONArray("assets") ?: continue
                            for (j in 0 until assets.length()) {
                                val a = assets.getJSONObject(j)
                                if (a.optString("name").endsWith(".apk")) {
                                    found = Info(version, a.getString("browser_download_url"), a.optLong("size"), "")
                                }
                            }
                        }
                    }
                }
            } catch (e: Exception) {
                failed = true
            }
            CloudSync.onMain { done(found, failed) }
        }
    }

    /**
     * Downloads a file to the public Downloads folder, where it stays even when this app is uninstalled.
     * Used to go back to an older version. Returns the file name, or null when it could not start.
     */
    fun startPublicDownload(context: Context, info: Info): String? {
        val app = context.applicationContext
        val name = "OnlineRadios-${info.version}.apk"
        return try {
            val manager = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            val request = DownloadManager.Request(Uri.parse(info.url))
                .setTitle(S.t(R.string.up_app_version, info.version))
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(!Prefs.of(app).getBoolean(Prefs.UPDATE_WIFI_ONLY, false))
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            manager.enqueue(request)
            name
        } catch (e: Exception) {
            null
        }
    }

    /** A newer version found by the last check: its number and what is new in it. Null when there is none. */
    fun waitingNotes(context: Context): Pair<String, String>? {
        val st = state(context)
        val version = st.getString("newer_version", null) ?: return null
        if (!isNewer(version, currentVersion(context))) return null
        return Pair(version, st.getString("newer_notes", "").orEmpty().ifEmpty { S.t(R.string.up_notes_fallback) })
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
        // Checking is done by startWatching(), once a minute and without a sound when it fails.
    }

    /** While the main screen is in front: look for a new version every minute. Failures say nothing. */
    fun startWatching(activity: AppCompatActivity) {
        stopWatching(activity)
        val prefs = Prefs.of(activity)
        if (!prefs.getBoolean(Prefs.UPDATE_ASKED, false) || !prefs.getBoolean(Prefs.UPDATE_CHECK, false)) return
        watching = activity
        watchHandler.post(watchTick)
    }

    fun stopWatching(activity: AppCompatActivity) {
        if (watching === activity) {
            watching = null
            watchHandler.removeCallbacks(watchTick)
        }
    }

    private fun silentCheck(activity: AppCompatActivity) {
        val app = activity.applicationContext
        if (isDownloading(app) || progressShowing) return
        CloudSync.background {
            val current = currentVersion(app)
            val tag = latestTag()
            if (tag != null && (!isNewer(tag, current) || tag == offeredVersion)) return@background
            val info = fetchLatest(current) ?: return@background
            CloudSync.onMain {
                if (activity.isFinishing || activity.isDestroyed || watching !== activity) return@onMain
                if (!isNewer(info.version, currentVersion(app)) || info.version == offeredVersion) return@onMain
                state(app).edit().putString("newer_version", info.version).putString("newer_notes", info.notes).apply()
                if (state(app).getString("skip_version", null) == info.version) return@onMain
                offeredVersion = info.version
                when {
                    readyFile(app) != null && state(app).getString("ready_version", null) == info.version -> offerInstall(activity)
                    Prefs.of(app).getBoolean(Prefs.UPDATE_AUTO_DOWNLOAD, false) -> startDownload(app, info, null)
                    else -> offer(activity, info)
                }
            }
        }
    }

    /** Runs from the background worker, when the app is closed: tells the user, or downloads by itself. */
    fun backgroundCheck(context: Context) {
        val prefs = Prefs.of(context)
        if (!prefs.getBoolean(Prefs.UPDATE_ASKED, false) || !prefs.getBoolean(Prefs.UPDATE_CHECK, false)) return
        val current = currentVersion(context)
        val tag = latestTag()
        val st = state(context)
        if (tag != null && !isNewer(tag, current)) return
        if (isDownloading(context)) return
        val info = fetchLatest(current) ?: return
        if (!isNewer(info.version, current)) return
        if (st.getString("skip_version", null) == info.version) return
        if (st.getString("notified_version", null) == info.version) return
        st.edit().putString("notified_version", info.version)
            .putString("newer_version", info.version).putString("newer_notes", info.notes).apply()
        if (readyFile(context) != null && st.getString("ready_version", null) == info.version) return
        if (prefs.getBoolean(Prefs.UPDATE_AUTO_DOWNLOAD, false)) {
            startDownload(context, info, null)
            return
        }
        val open = PendingIntent.getActivity(
            context, 8, Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        showNotice(context, 7002, S.t(R.string.u2_notif_new_title, info.version), S.t(R.string.u2_notif_new_text), open)
    }

    private fun showNotice(context: Context, id: Int, title: String, text: String, open: PendingIntent) {
        val notifications = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        if (Build.VERSION.SDK_INT >= 26) {
            notifications.createNotificationChannel(NotificationChannel(CHANNEL, S.t(R.string.up_channel_name), NotificationManager.IMPORTANCE_DEFAULT))
        }
        val notification = NotificationCompat.Builder(context, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download_done)
            .setContentTitle(title)
            .setContentText(text)
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            notifications.notify(id, notification)
        } catch (e: SecurityException) {
            // No permission to show notifications.
        }
    }

    private fun askFirst(activity: AppCompatActivity) {
        AlertDialog.Builder(activity)
            .setTitle(S.t(R.string.up_ask_title))
            .setMessage(S.t(R.string.up_ask_message))
            .setPositiveButton(S.t(R.string.up_ask_yes)) { _, _ ->
                Prefs.of(activity).edit().putBoolean(Prefs.UPDATE_ASKED, true).putBoolean(Prefs.UPDATE_CHECK, true).apply()
                startWatching(activity)
            }
            .setNegativeButton(S.t(R.string.up_ask_no)) { _, _ ->
                Prefs.of(activity).edit().putBoolean(Prefs.UPDATE_ASKED, true).putBoolean(Prefs.UPDATE_CHECK, false).apply()
            }
            .setCancelable(false)
            .show()
    }

    // ------------------------------------------------------------ Check, offer, download

    fun check(activity: AppCompatActivity, manual: Boolean) {
        val app = activity.applicationContext
        if (manual) Toast.makeText(app, S.t(R.string.up_looking), Toast.LENGTH_SHORT).show()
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
                    info == null -> if (manual) Toast.makeText(app, S.t(R.string.up_check_failed), Toast.LENGTH_LONG).show()
                    !isNewer(info.version, current) ->
                        if (manual) Toast.makeText(app, S.t(R.string.up_newest, current), Toast.LENGTH_LONG).show()
                    readyFile(app) != null && state(app).getString("ready_version", null) == info.version ->
                        offerInstall(activity)
                    !manual && state(app).getString("skip_version", null) == info.version -> Unit
                    !manual && Prefs.of(app).getBoolean(Prefs.UPDATE_AUTO_DOWNLOAD, false) -> {
                        startDownload(app, info, null)
                    }
                    else -> offer(activity, info)
                }
            }
        }
    }

    private fun sizeText(bytes: Long) = if (bytes > 0) " " + S.t(R.string.up_size, bytes / (1024 * 1024) + 1) else ""

    private fun offer(activity: AppCompatActivity, info: Info) {
        AlertDialog.Builder(activity)
            .setTitle(S.t(R.string.up_offer_title, info.version))
            .setMessage(
                (if (info.notes.isNotEmpty()) info.notes else S.t(R.string.up_notes_fallback)) + "\n\n" +
                    S.t(R.string.up_offer_message, info.version, sizeText(info.size))
            )
            .setPositiveButton(S.t(R.string.up_download)) { _, _ -> startDownload(activity.applicationContext, info, activity) }
            .setNeutralButton(S.t(R.string.up_skip)) { _, _ ->
                state(activity).edit().putString("skip_version", info.version).apply()
            }
            .setNegativeButton(S.t(R.string.up_later), null)
            .show()
    }

    /**
     * [activity] is given when the user asked for the download. Then a screen shows the percent and the time left,
     * unless "download in the background" is on in Settings. Without it the download is silent.
     */
    fun startDownload(context: Context, info: Info, activity: AppCompatActivity?) {
        val app = context.applicationContext
        val manager = app.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        val file = apkFile(app, info.version)
        if (file.exists()) file.delete()
        val wifiOnly = Prefs.of(app).getBoolean(Prefs.UPDATE_WIFI_ONLY, false)
        try {
            val request = DownloadManager.Request(Uri.parse(info.url))
                .setTitle(S.t(R.string.up_app_version, info.version))
                .setDescription(S.t(R.string.up_dl_desc))
                .setMimeType("application/vnd.android.package-archive")
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setAllowedOverMetered(!wifiOnly)
                .setDestinationInExternalFilesDir(app, Environment.DIRECTORY_DOWNLOADS, file.name)
            val id = manager.enqueue(request)
            state(app).edit().putLong("download_id", id).putString("pending_version", info.version)
                .putBoolean("interactive", activity != null).remove("ready_version").apply()
            if (activity != null && !Prefs.of(app).getBoolean(Prefs.UPDATE_BACKGROUND, false)) {
                showProgress(activity)
            } else {
                Toast.makeText(
                    app,
                    if (wifiOnly) S.t(R.string.up_dl_wifi) else S.t(R.string.up_dl_started),
                    Toast.LENGTH_LONG
                ).show()
            }
        } catch (e: Exception) {
            Toast.makeText(app, S.t(R.string.up_dl_failed), Toast.LENGTH_LONG).show()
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
            .setTitle(S.t(R.string.up_ready_title))
            .setMessage(S.t(R.string.up_ready_message))
            .setPositiveButton(S.t(R.string.up_install)) { _, _ -> install(activity) }
            .setNegativeButton(S.t(R.string.up_later), null)
            .show()
    }

    /** Opens Android's installer for the downloaded update. */
    fun install(activity: AppCompatActivity) {
        val file = readyFile(activity)
        if (file == null) {
            Toast.makeText(activity, S.t(R.string.up_no_file), Toast.LENGTH_LONG).show()
            return
        }
        try {
            activity.startActivity(installIntent(activity, file))
        } catch (e: Exception) {
            Toast.makeText(activity, S.t(R.string.up_installer_failed), Toast.LENGTH_LONG).show()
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
        val version = markReady(context) ?: return
        val file = readyFile(context) ?: return
        // The progress screen opens the installer itself.
        if (progressShowing) return
        // The user asked for this download and the app is in front: open the installer, not a notification.
        val front = visible?.get()
        if (st.getBoolean("interactive", false) && front != null && !front.isFinishing && !front.isDestroyed) {
            front.runOnUiThread { install(front) }
            return
        }
        val open = PendingIntent.getActivity(
            context, 7, installIntent(context, file),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        showNotice(context, 7001, S.t(R.string.up_notif_title, version), S.t(R.string.up_notif_text), open)
    }

    /** Remembers that the downloaded update is complete. Returns its version. */
    private fun markReady(context: Context): String? {
        val st = state(context)
        val version = st.getString("pending_version", null) ?: return null
        st.edit().putString("ready_version", version).apply()
        return version
    }

    // ------------------------------------------------------------ Download progress

    private class Progress(val status: Int, val done: Long, val total: Long)

    private fun progress(context: Context): Progress? {
        val id = state(context).getLong("download_id", -1)
        if (id < 0) return null
        val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
        return try {
            manager.query(DownloadManager.Query().setFilterById(id)).use {
                if (!it.moveToFirst()) null
                else Progress(
                    it.getInt(it.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS)),
                    it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_BYTES_DOWNLOADED_SO_FAR)),
                    it.getLong(it.getColumnIndexOrThrow(DownloadManager.COLUMN_TOTAL_SIZE_BYTES))
                )
            }
        } catch (e: Exception) {
            null
        }
    }

    /** True while an update is being downloaded (also when it waits for Wi-Fi). */
    fun isDownloading(context: Context): Boolean {
        val p = progress(context) ?: return false
        return p.status == DownloadManager.STATUS_PENDING || p.status == DownloadManager.STATUS_RUNNING ||
            p.status == DownloadManager.STATUS_PAUSED
    }

    fun cancelDownload(context: Context) {
        val st = state(context)
        val id = st.getLong("download_id", -1)
        if (id >= 0) {
            (context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager).remove(id)
        }
        st.edit().remove("download_id").remove("pending_version").apply()
        Toast.makeText(context, S.t(R.string.u2_dl_cancelled), Toast.LENGTH_SHORT).show()
    }

    private fun timeLeftText(seconds: Long): String = when {
        seconds < 90 -> S.t(R.string.u2_left_seconds, maxOf(seconds, 1L))
        else -> S.t(R.string.u2_left_minutes, (seconds + 30) / 60)
    }

    /**
     * A screen with the percent, the size and the time left. "Move to background" closes it and the download goes on.
     * When the download is done the installer opens by itself.
     */
    fun showProgress(activity: AppCompatActivity) {
        val st = state(activity)
        if (st.getLong("download_id", -1) < 0) {
            Toast.makeText(activity, S.t(R.string.u2_no_download), Toast.LENGTH_LONG).show()
            return
        }
        val dp = activity.resources.displayMetrics.density
        val version = st.getString("pending_version", "") ?: ""
        val bar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            contentDescription = S.t(R.string.u2_progress_cd)
        }
        val text = TextView(activity).apply {
            textSize = 16f
            setPadding(0, (12 * dp).toInt(), 0, 0)
            text = S.t(R.string.u2_starting)
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding((24 * dp).toInt(), (16 * dp).toInt(), (24 * dp).toInt(), 0)
            addView(bar)
            addView(text)
        }
        val dialog = AlertDialog.Builder(activity)
            .setTitle(S.t(R.string.u2_progress_title, version))
            .setView(box)
            .setPositiveButton(S.t(R.string.u2_to_background), null)
            .setNegativeButton(S.t(R.string.u2_cancel_dl)) { _, _ -> cancelDownload(activity) }
            .create()
        val handler = Handler(Looper.getMainLooper())
        var lastBytes = 0L
        var lastTime = 0L
        var speed = 0.0
        var announced = -1
        val tick = object : Runnable {
            override fun run() {
                if (!dialog.isShowing) return
                val p = progress(activity)
                if (p == null) {
                    dialog.dismiss()
                    return
                }
                when (p.status) {
                    DownloadManager.STATUS_SUCCESSFUL -> {
                        markReady(activity)
                        dialog.dismiss()
                        install(activity)
                        return
                    }
                    DownloadManager.STATUS_FAILED -> {
                        Toast.makeText(activity, S.t(R.string.u2_dl_error), Toast.LENGTH_LONG).show()
                        state(activity).edit().remove("download_id").remove("pending_version").apply()
                        dialog.dismiss()
                        return
                    }
                    DownloadManager.STATUS_PAUSED -> {
                        text.text = if (Prefs.of(activity).getBoolean(Prefs.UPDATE_WIFI_ONLY, false))
                            S.t(R.string.u2_waiting_wifi) else S.t(R.string.u2_waiting)
                    }
                    else -> {
                        val percent = if (p.total > 0) (p.done * 100 / p.total).toInt().coerceIn(0, 100) else 0
                        bar.progress = percent
                        val now = SystemClock.elapsedRealtime()
                        if (lastTime > 0 && now > lastTime) {
                            val instant = (p.done - lastBytes) * 1000.0 / (now - lastTime)
                            speed = if (speed == 0.0) instant else 0.7 * speed + 0.3 * instant
                        }
                        lastBytes = p.done
                        lastTime = now
                        val left = if (speed > 1 && p.total > 0) timeLeftText(((p.total - p.done) / speed).toLong())
                        else S.t(R.string.u2_calculating)
                        text.text = S.t(
                            R.string.u2_progress_text, percent,
                            String.format("%.1f", p.done / 1048576.0), String.format("%.1f", p.total / 1048576.0), left
                        )
                        // TalkBack hears every tenth percent, not every second.
                        if (percent / 10 != announced) {
                            announced = percent / 10
                            box.announceForAccessibility(S.t(R.string.u2_announce, percent))
                        }
                    }
                }
                handler.postDelayed(this, 1000)
            }
        }
        dialog.setOnDismissListener {
            handler.removeCallbacks(tick)
            progressShowing = false
        }
        progressShowing = true
        dialog.show()
        handler.post(tick)
    }
}

class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != DownloadManager.ACTION_DOWNLOAD_COMPLETE) return
        UpdateManager.onDownloadComplete(context.applicationContext, intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1))
    }
}

/** Looks for a new version of the app about every 15 minutes, also while the app is closed. */
class UpdateWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        UpdateManager.backgroundCheck(applicationContext)
        return Result.success()
    }
}

object UpdateScheduler {
    fun apply(context: Context) {
        val request = PeriodicWorkRequest.Builder(UpdateWorker::class.java, 15, TimeUnit.MINUTES)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("update_check", ExistingPeriodicWorkPolicy.KEEP, request)
    }
}

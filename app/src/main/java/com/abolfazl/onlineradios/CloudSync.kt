package com.abolfazl.onlineradios

import android.content.Context
import android.content.SharedPreferences
import android.os.Handler
import android.os.Looper
import androidx.work.Constraints
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date
import java.util.concurrent.Executors

/**
 * Backup, restore and sync of the user's settings through one encrypted GitHub gist of the user.
 * Everything that talks to the network here blocks: call it from [background], never from the main thread.
 */
object CloudSync {

    class Result(val ok: Boolean, val message: String, val retry: Boolean = false)

    class RemoteInfo(val parsed: BackupData.Parsed) {
        val updatedAt: Long get() = parsed.updatedAt
        val deviceName: String get() = parsed.deviceName
    }

    private const val PASSWORD_KEY = "backup_password"

    private val executor = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())

    // True while a restore is writing the settings, so that is not mistaken for a change made by the user.
    @Volatile
    private var applying = false

    fun background(block: () -> Unit) {
        executor.execute(block)
    }

    fun onMain(block: () -> Unit) {
        main.post(block)
    }

    // ------------------------------------------------------------ State

    fun isSignedIn(context: Context): Boolean = CloudAuth.isSignedIn(context)

    fun password(context: Context): String? = SecureStore.get(context, PASSWORD_KEY)

    fun setPassword(context: Context, password: String) = SecureStore.put(context, PASSWORD_KEY, password)

    fun accountId(context: Context): String {
        val id = Prefs.of(context).getLong(Prefs.CLOUD_USER_ID, 0L)
        return if (id == 0L) "" else "GH-$id"
    }

    /** Settings changed since the last backup. Registered once, by the Application. */
    val dirtyListener = SharedPreferences.OnSharedPreferenceChangeListener { prefs, key ->
        if (key != null && !applying && BackupData.isBackedUp(key)) {
            prefs.edit().putBoolean(Prefs.CLOUD_DIRTY, true).apply()
        }
    }

    fun statusText(context: Context): String {
        val prefs = Prefs.of(context)
        val time = prefs.getLong(Prefs.CLOUD_LAST_TIME, 0L)
        if (time == 0L) return "No backup has been made yet."
        val whenText = DateFormat.getDateTimeInstance().format(Date(time))
        return if (prefs.getBoolean(Prefs.CLOUD_LAST_OK, false)) {
            "Last backup: $whenText, succeeded."
        } else {
            "Last backup attempt: $whenText, failed. " + prefs.getString(Prefs.CLOUD_LAST_MESSAGE, "").orEmpty()
        }
    }

    private fun recordStatus(context: Context, ok: Boolean, message: String) {
        Prefs.of(context).edit()
            .putLong(Prefs.CLOUD_LAST_TIME, System.currentTimeMillis())
            .putBoolean(Prefs.CLOUD_LAST_OK, ok)
            .putString(Prefs.CLOUD_LAST_MESSAGE, if (ok) "" else message)
            .apply()
    }

    /** Text that is safe to show: a short message, never a token. */
    fun describe(e: Exception): String =
        when (e) {
            is GitHubApi.ApiException -> when {
                e.code == 401 -> e.message ?: "Your sign-in is no longer valid. Sign in again."
                e.code == 403 || e.code == 429 -> "GitHub is limiting requests or access was refused. Try again in a few minutes."
                e.code >= 500 -> "GitHub has a problem on its side. Try again later."
                else -> e.message ?: "GitHub error ${e.code}"
            }
            is CryptoBox.WrongPasswordException -> "Wrong backup password."
            is java.io.IOException -> "No connection to GitHub. Check the internet and try again."
            else -> "Something went wrong (${e.javaClass.simpleName})."
        }

    // ------------------------------------------------------------ Backup and restore

    /** Finds the id of the backup gist: the saved one, or by searching the user's gists. */
    private fun gistId(context: Context, token: String, search: Boolean): String? {
        val prefs = Prefs.of(context)
        prefs.getString(Prefs.CLOUD_GIST_ID, null)?.let { return it }
        if (!search) return null
        val found = GitHubApi.findBackupGist(token)
        if (found != null) prefs.edit().putString(Prefs.CLOUD_GIST_ID, found).apply()
        return found
    }

    /** Is there already a backup in the cloud? (A backup of another phone, for example.) */
    fun remoteExists(context: Context): Boolean {
        val token = CloudAuth.accessToken(context)
        val id = gistId(context, token, true) ?: return false
        return GitHubApi.readBackup(token, id) != null
    }

    /** Makes a backup now. */
    fun backupNow(context: Context, newPassword: String? = null): Result {
        val app = context.applicationContext
        return try {
            val password = newPassword ?: password(app) ?: return Result(false, "No backup password is saved on this phone.")
            val token = CloudAuth.accessToken(app)
            val plain = BackupData.collect(app)
            val updatedAt = JSONObject(plain).getLong("updatedAt")
            val encrypted = CryptoBox.encrypt(plain, password)

            var id = gistId(app, token, true)
            var saved = false
            if (id != null) saved = GitHubApi.updateBackup(token, id, encrypted)
            if (!saved) id = GitHubApi.createBackup(token, encrypted)
            Prefs.of(app).edit()
                .putString(Prefs.CLOUD_GIST_ID, id)
                .putLong(Prefs.CLOUD_LAST_SYNC, updatedAt)
                .putBoolean(Prefs.CLOUD_DIRTY, false)
                .apply()
            // A new password is kept only now that the upload with it has worked.
            if (newPassword != null) setPassword(app, newPassword)
            recordStatus(app, true, "")
            Result(true, "Backup finished.")
        } catch (e: Exception) {
            val message = describe(e)
            recordStatus(app, false, message)
            val temporary = e is java.io.IOException ||
                (e is GitHubApi.ApiException && (e.code == 403 || e.code == 429 || e.code >= 500))
            Result(false, message, temporary)
        }
    }

    /** Downloads and opens the backup. Throws [CryptoBox.WrongPasswordException] for a wrong password. */
    fun fetchRemote(context: Context, password: String): RemoteInfo? {
        val token = CloudAuth.accessToken(context)
        val id = gistId(context, token, true) ?: return null
        val packed = GitHubApi.readBackup(token, id)
        if (packed == null) {
            Prefs.of(context).edit().remove(Prefs.CLOUD_GIST_ID).apply()
            return null
        }
        return RemoteInfo(BackupData.parse(CryptoBox.decrypt(packed, password)))
    }

    /** Puts a downloaded backup on this phone. */
    fun restore(context: Context, remote: RemoteInfo): Result {
        val app = context.applicationContext
        return try {
            applying = true
            val count = BackupData.apply(app, remote.parsed)
            AlarmScheduler.scheduleAll(app)
            Prefs.of(app).edit()
                .putLong(Prefs.CLOUD_LAST_SYNC, remote.updatedAt)
                .putBoolean(Prefs.CLOUD_DIRTY, false)
                .apply()
            Result(true, "Restored $count settings.")
        } catch (e: Exception) {
            Result(false, "Could not restore: " + describe(e))
        } finally {
            // Posted to the main thread, so it runs after the settings change notifications.
            main.post {
                applying = false
                Prefs.of(app).edit().putBoolean(Prefs.CLOUD_DIRTY, false).apply()
            }
        }
    }

    fun restoreAsync(context: Context, remote: RemoteInfo, done: (Result) -> Unit) {
        background {
            val result = restore(context, remote)
            onMain { done(result) }
        }
    }

    /** The user chose to keep this phone's settings: the next automatic backup replaces the cloud one. */
    fun keepLocal(context: Context, remote: RemoteInfo) {
        Prefs.of(context).edit()
            .putLong(Prefs.CLOUD_LAST_SYNC, remote.updatedAt)
            .putBoolean(Prefs.CLOUD_DIRTY, true)
            .apply()
    }

    // ------------------------------------------------------------ Automatic sync

    /** At app start: is there a backup from ANOTHER phone that is newer than what this phone has? */
    fun checkNewerAsync(context: Context, done: (RemoteInfo?) -> Unit) {
        val app = context.applicationContext
        background {
            val found = try {
                val password = password(app)
                val remote = if (password == null) null else fetchRemote(app, password)
                val mine = Prefs.of(app).getLong(Prefs.CLOUD_LAST_SYNC, 0L)
                if (remote != null && remote.updatedAt > mine && remote.parsed.deviceId != BackupData.deviceId(app)) {
                    remote
                } else {
                    null
                }
            } catch (e: Exception) {
                null
            }
            onMain { done(found) }
        }
    }

    /** When the app is left: back up the changes, if automatic sync is on. */
    fun scheduleAutoPush(context: Context) {
        val prefs = Prefs.of(context)
        if (!prefs.getBoolean(Prefs.CLOUD_AUTO_SYNC, false)) return
        if (!prefs.getBoolean(Prefs.CLOUD_DIRTY, false)) return
        if (!isSignedIn(context)) return
        val request = OneTimeWorkRequest.Builder(CloudPushWorker::class.java)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
            .build()
        WorkManager.getInstance(context)
            .enqueueUniqueWork("cloud_push", ExistingWorkPolicy.REPLACE, request)
    }

    // ------------------------------------------------------------ Sign out and delete

    /** Forgets the account on this phone. The cloud backup stays. */
    fun signOut(context: Context) {
        CloudAuth.clear(context)
        SecureStore.remove(context, PASSWORD_KEY)
        Prefs.of(context).edit()
            .remove(Prefs.CLOUD_USER_ID)
            .remove(Prefs.CLOUD_LOGIN)
            .remove(Prefs.CLOUD_GIST_ID)
            .remove(Prefs.CLOUD_LAST_TIME)
            .remove(Prefs.CLOUD_LAST_OK)
            .remove(Prefs.CLOUD_LAST_MESSAGE)
            .remove(Prefs.CLOUD_LAST_SYNC)
            .remove(Prefs.CLOUD_DIRTY)
            .putBoolean(Prefs.CLOUD_AUTO_SYNC, false)
            .apply()
    }

    /** Deletes the backup from GitHub, then signs out. */
    fun deleteCloudAndSignOut(context: Context): Result {
        val app = context.applicationContext
        return try {
            val token = CloudAuth.accessToken(app)
            val id = gistId(app, token, true)
            if (id != null) GitHubApi.deleteBackup(token, id)
            signOut(app)
            Result(true, "The cloud backup was deleted and you are signed out.")
        } catch (e: Exception) {
            Result(false, "Could not delete the backup: " + describe(e))
        }
    }
}

/** Makes the automatic backup when the app was left with unsaved changes. */
class CloudPushWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        if (!CloudSync.isSignedIn(applicationContext)) return Result.success()
        val result = CloudSync.backupNow(applicationContext)
        // A temporary failure is tried again later (WorkManager waits longer each time); other failures stop.
        return when {
            result.ok -> Result.success()
            result.retry && runAttemptCount < 5 -> Result.retry()
            else -> Result.failure()
        }
    }
}

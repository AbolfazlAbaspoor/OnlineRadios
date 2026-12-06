package com.abolfazl.onlineradios

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequest
import androidx.work.WorkManager
import androidx.work.Worker
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit

/** Sets up (or cancels) the background update of the channel list, following the settings. */
object SyncScheduler {

    private const val WORK_NAME = "channel_sync"

    fun apply(context: Context) {
        val prefs = Prefs.of(context)
        val mode = prefs.getString(Prefs.SYNC_MODE, "start") ?: "start"
        val address = prefs.getString(Prefs.SOURCE_URL, Prefs.DEFAULT_SOURCE_URL).orEmpty().trim()
        val hours = when (mode) {
            "6h" -> 6L
            "12h" -> 12L
            "24h" -> 24L
            "7d" -> 168L
            else -> 0L   // "off" and "start" need no background work
        }

        val manager = WorkManager.getInstance(context)
        if (hours == 0L || address.isEmpty()) {
            manager.cancelUniqueWork(WORK_NAME)
            return
        }

        val network = if (prefs.getBoolean(Prefs.SYNC_WIFI_ONLY, false)) {
            NetworkType.UNMETERED
        } else {
            NetworkType.CONNECTED
        }
        val request = PeriodicWorkRequest.Builder(ChannelSyncWorker::class.java, hours, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder().setRequiredNetworkType(network).build())
            .build()
        manager.enqueueUniquePeriodicWork(WORK_NAME, ExistingPeriodicWorkPolicy.UPDATE, request)
    }
}

class ChannelSyncWorker(context: Context, params: WorkerParameters) : Worker(context, params) {
    override fun doWork(): Result {
        val address = Prefs.of(applicationContext).getString(Prefs.SOURCE_URL, Prefs.DEFAULT_SOURCE_URL).orEmpty().trim()
        if (address.isEmpty()) return Result.success()
        return if (ChannelStore.sync(applicationContext).ok) Result.success() else Result.retry()
    }
}

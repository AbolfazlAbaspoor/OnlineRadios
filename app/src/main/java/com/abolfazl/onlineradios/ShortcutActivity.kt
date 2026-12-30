package com.abolfazl.onlineradios

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import androidx.core.content.ContextCompat

/** Opened by the app shortcuts (long press on the app icon). It sends one command to the player and closes at once. */
class ShortcutActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val command = intent?.getStringExtra(RadioWidget.EXTRA_COMMAND).orEmpty()
        if (command == "toggle" || command == "next" || command == "previous") {
            val start = Intent(this, PlaybackService::class.java)
                .setAction(RadioWidget.ACTION_COMMAND)
                .putExtra(RadioWidget.EXTRA_COMMAND, command)
            try {
                ContextCompat.startForegroundService(this, start)
            } catch (e: Exception) {
            }
        }
        finish()
    }
}

package com.abolfazl.onlineradios

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager

class RadioApp : Application() {

    override fun onCreate() {
        super.onCreate()
        // true = also give the settings added by newer versions their default value.
        PreferenceManager.setDefaultValues(this, R.xml.preferences, true)
        migrateDefaults()
        applyTheme(this)
        SyncScheduler.apply(this)
    }

    /** Version 1.2: automatic update is on by default. Done once, so a later choice by the user stays. */
    private fun migrateDefaults() {
        val prefs = Prefs.of(this)
        if (prefs.getInt(Prefs.DEFAULTS_VERSION, 0) < 2) {
            val editor = prefs.edit()
            // Version 1.1 stored only the project page; now both default addresses are used.
            if (prefs.getString(Prefs.SOURCE_URL, null) == "https://github.com/AbolfazlAbaspoor/OnlineRadios/") {
                editor.remove(Prefs.SOURCE_URL)
            }
            editor
                .putString(Prefs.SYNC_MODE, "start")
                .putInt(Prefs.DEFAULTS_VERSION, 2)
                .apply()
        }
    }

    companion object {
        fun applyTheme(context: Context) {
            val mode = when (Prefs.of(context).getString(Prefs.THEME, "system")) {
                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
            }
            AppCompatDelegate.setDefaultNightMode(mode)
        }
    }
}

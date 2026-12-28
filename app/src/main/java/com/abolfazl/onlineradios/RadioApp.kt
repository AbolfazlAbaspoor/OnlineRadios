package com.abolfazl.onlineradios

import android.app.Application
import android.content.Context
import androidx.appcompat.app.AppCompatDelegate
import androidx.preference.PreferenceManager

class RadioApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        // true = also give the settings added by newer versions their default value.
        Prefs.setDefaults(this)
        migrateDefaults()
        applyTheme(this)
        applyLanguage(this)
        SyncScheduler.apply(this)
        UpdateScheduler.apply(this)
        Thread { Recorder.cleanOld(this) }.start()
        AlarmScheduler.scheduleAll(this)
        // Notices when a setting that goes into the backup changes (for automatic cloud sync).
        Prefs.of(this).registerOnSharedPreferenceChangeListener(CloudSync.dirtyListener)
    }

    /** Version 1.2: automatic update is on by default. Done once, so a later choice by the user stays. */
    private fun migrateDefaults() {
        val prefs = Prefs.of(this)
        if (prefs.getInt(Prefs.DEFAULTS_VERSION, 0) < 3) {
            // Version 1.3: the channel list address is fixed, so the old settings for it are removed.
            val editor = prefs.edit()
                .remove("channel_source_url")
                .remove("include_builtin")
            if (prefs.getInt(Prefs.DEFAULTS_VERSION, 0) < 2) editor.putString(Prefs.SYNC_MODE, "start")
            editor
                .putInt(Prefs.DEFAULTS_VERSION, 3)
                .apply()
        }
    }

    companion object {
        lateinit var instance: RadioApp
            private set

        /** Sets the app language from the setting: system, en or fa. */
        fun applyLanguage(context: Context) {
            val tag = Prefs.of(context).getString("app_language", "system") ?: "system"
            val wanted = if (tag == "system") "" else tag
            if (AppCompatDelegate.getApplicationLocales().toLanguageTags() != wanted) {
                AppCompatDelegate.setApplicationLocales(
                    if (wanted.isEmpty()) androidx.core.os.LocaleListCompat.getEmptyLocaleList()
                    else androidx.core.os.LocaleListCompat.forLanguageTags(wanted)
                )
            }
        }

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

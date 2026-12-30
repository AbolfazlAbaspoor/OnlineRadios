package com.abolfazl.onlineradios

import android.content.Context
import android.content.res.Configuration
import androidx.annotation.StringRes
import java.util.Locale

/**
 * Texts in the language chosen in Settings. Works anywhere (services, widgets, background work),
 * because it does not need an activity: it makes a context for the chosen language itself.
 */
object S {

    private var cachedTag: String? = null
    private var cachedContext: Context? = null

    private fun localized(): Context {
        val app = RadioApp.instance
        val tag = Prefs.of(app).getString("app_language", "system") ?: "system"
        if (tag == "system") return app
        if (tag == cachedTag) cachedContext?.let { return it }
        val config = Configuration(app.resources.configuration)
        config.setLocale(Locale(tag))
        val made = app.createConfigurationContext(config)
        cachedTag = tag
        cachedContext = made
        return made
    }

    fun t(@StringRes id: Int): String = localized().getString(id)

    fun t(@StringRes id: Int, vararg args: Any?): String = localized().getString(id, *args)

    /** True when the app texts are Persian (for right-to-left choices and the Persian change list). */
    fun isPersian(): Boolean {
        val tag = Prefs.of(RadioApp.instance).getString("app_language", "system") ?: "system"
        return tag == "fa" || (tag == "system" && Locale.getDefault().language == "fa")
    }
}

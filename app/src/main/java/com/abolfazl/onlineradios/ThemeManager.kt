package com.abolfazl.onlineradios

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.color.DynamicColors

/** Applies the color palette chosen in Settings > Appearance. Call it first thing in onCreate. */
object ThemeManager {

    fun apply(activity: AppCompatActivity) {
        val prefs = Prefs.of(activity)
        val palette = prefs.getString(Prefs.PALETTE, "ocean") ?: "ocean"

        if (palette == "dynamic" && DynamicColors.isDynamicColorAvailable()) {
            // Colors taken from the wallpaper (Android 12 and newer).
            DynamicColors.applyToActivityIfAvailable(activity)
        } else {
            activity.theme.applyStyle(paletteStyle(palette), true)
        }
        if (prefs.getBoolean(Prefs.AMOLED, false)) {
            activity.theme.applyStyle(R.style.Overlay_Amoled, true)
        }
    }

    private fun paletteStyle(key: String): Int = when (key) {
        "forest" -> R.style.Palette_Forest
        "sunset" -> R.style.Palette_Sunset
        "rose" -> R.style.Palette_Rose
        "violet" -> R.style.Palette_Violet
        "teal" -> R.style.Palette_Teal
        "mono" -> R.style.Palette_Mono
        "contrast" -> R.style.Palette_Contrast
        else -> R.style.Palette_Ocean
    }

    /** Changes whenever a setting that needs the main screen to be built again changes. */
    fun signature(context: Context): String {
        val all = Prefs.of(context).all
        return listOf(
            Prefs.PALETTE, Prefs.THEME, Prefs.AMOLED, Prefs.CORNER, Prefs.BUTTON_STYLE,
            Prefs.DENSITY, Prefs.TEXT_SIZE, Prefs.COLUMNS, Prefs.HOME_LAYOUT
        ).joinToString("|") { all[it]?.toString() ?: "" }
    }
}

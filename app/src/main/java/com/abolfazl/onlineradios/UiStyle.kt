package com.abolfazl.onlineradios

import android.content.Context

/** Sizes and shapes for the main screen, taken from Settings > Appearance. */
class UiStyle(context: Context) {

    private val density = context.resources.displayMetrics.density
    private fun dp(value: Int): Int = (value * density).toInt()

    val corner: Int
    val outlined: Boolean
    val margin: Int
    val minHeight: Int
    val columns: Int
    val textScale: Float

    init {
        val prefs = Prefs.of(context)
        corner = dp(
            when (prefs.getString(Prefs.CORNER, "soft")) {
                "sharp" -> 6
                "round" -> 28
                else -> 14
            }
        )
        outlined = prefs.getString(Prefs.BUTTON_STYLE, "filled") == "outlined"

        val (m, h) = when (prefs.getString(Prefs.DENSITY, "comfortable")) {
            "compact" -> Pair(dp(4), dp(44))
            "spacious" -> Pair(dp(10), dp(72))
            else -> Pair(dp(6), dp(56))
        }
        margin = m
        minHeight = h

        columns = (prefs.getString(Prefs.COLUMNS, "1")?.toIntOrNull() ?: 1).coerceIn(1, 2)
        textScale = when (prefs.getString(Prefs.TEXT_SIZE, "normal")) {
            "small" -> 0.85f
            "large" -> 1.3f
            "xlarge" -> 1.6f
            else -> 1f
        }
    }
}

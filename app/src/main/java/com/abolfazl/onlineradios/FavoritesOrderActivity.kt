package com.abolfazl.onlineradios

import android.content.Context
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import org.json.JSONArray

/** Your own order for the favorite radios. The home screen shows them in this order, at the top. */
object FavoritesOrder {

    fun load(context: Context): List<String> {
        val text = Prefs.of(context).getString(Prefs.FAV_ORDER, null) ?: return emptyList()
        return try {
            val array = JSONArray(text)
            (0 until array.length()).map { array.getString(it) }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun save(context: Context, urls: List<String>) {
        val array = JSONArray()
        urls.forEach { array.put(it) }
        Prefs.of(context).edit().putString(Prefs.FAV_ORDER, array.toString()).apply()
    }

    /** The favorite links, in the order the user chose. Favorites never put in order come last, in list order. */
    fun ordered(context: Context, favorites: Set<String>, inListOrder: List<String>): List<String> {
        val chosen = load(context).filter { it in favorites }
        return chosen + inListOrder.filter { it in favorites && it !in chosen }
    }
}

class FavoritesOrderActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.ls_fav_order)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
        build()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.margin }

    private fun button(label: String, onClick: () -> Unit): MaterialButton {
        val style = if (ui.outlined) {
            com.google.android.material.R.attr.materialButtonOutlinedStyle
        } else {
            com.google.android.material.R.attr.materialButtonStyle
        }
        return MaterialButton(this, null, style).apply {
            text = label
            textSize = 14f * ui.textScale
            cornerRadius = ui.corner
            minHeight = ui.minHeight
            minimumHeight = ui.minHeight
            setOnClickListener { onClick() }
        }
    }

    private fun current(): List<Channel> {
        val favorites = Prefs.of(this).getStringSet(Prefs.FAVORITES, emptySet()) ?: emptySet()
        val all = ChannelStore.getChannels(this)
        val byUrl = all.associateBy { it.url }
        return FavoritesOrder.ordered(this, favorites, all.map { it.url }).mapNotNull { byUrl[it] }
    }

    private fun build(message: String = "") {
        container.removeAllViews()
        container.addView(TextView(this).apply {
            text = S.t(R.string.ls_fav_order)
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        })
        container.addView(TextView(this).apply {
            text = message
            textSize = 14f * ui.textScale
            ViewCompat.setAccessibilityLiveRegion(this, ViewCompat.ACCESSIBILITY_LIVE_REGION_POLITE)
        }, params())
        val list = current()
        if (list.isEmpty()) {
            container.addView(TextView(this).apply {
                text = S.t(R.string.ls_fav_empty)
                textSize = 16f * ui.textScale
            }, params())
            return
        }
        list.forEachIndexed { i, channel ->
            container.addView(button(S.t(R.string.ls_position_of, channel.name, i + 1, list.size)) { options(list, i) }, params())
        }
    }

    private fun options(list: List<Channel>, index: Int) {
        val items = ArrayList<Pair<String, () -> Unit>>()
        if (index > 0) items.add(S.t(R.string.ls_move_up) to { move(list, index, index - 1) })
        if (index < list.size - 1) items.add(S.t(R.string.ls_move_down) to { move(list, index, index + 1) })
        if (index > 0) items.add(S.t(R.string.ls_move_top) to { move(list, index, 0) })
        if (index < list.size - 1) items.add(S.t(R.string.ls_move_bottom) to { move(list, index, list.size - 1) })
        AlertDialog.Builder(this)
            .setTitle(list[index].name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton(S.t(R.string.ls_close), null)
            .show()
    }

    private fun move(list: List<Channel>, from: Int, to: Int) {
        val urls = list.map { it.url }.toMutableList()
        val url = urls.removeAt(from)
        urls.add(to, url)
        FavoritesOrder.save(this, urls)
        build(S.t(R.string.ls_moved_to, list[from].name, to + 1, list.size))
    }
}

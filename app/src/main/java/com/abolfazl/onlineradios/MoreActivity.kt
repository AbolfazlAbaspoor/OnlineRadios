package com.abolfazl.onlineradios

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton

/** Shortcuts to the options people use most. Settings is always the first one and cannot be removed. */
class MoreActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.m_more_options)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        build()
    }

    override fun onResume() {
        super.onResume()
        // Settings may have changed the list of shortcuts.
        build()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun build() {
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val heading = TextView(this).apply {
            text = S.t(R.string.m_more_options)
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        }
        container.addView(heading)

        for (item in MoreItems.visible(this)) {
            container.addView(button(S.t(item.titleRes)) { perform(item) }, params())
        }
        container.addView(button(S.t(R.string.m_customize_list)) { customize() }, params(dp(24)))

        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
    }

    private fun params(top: Int = 0) =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = if (top > 0) top else ui.margin
        }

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

    private fun perform(item: MoreItem) {
        when (item) {
            MoreItem.SETTINGS -> startActivity(Intent(this, SettingsActivity::class.java))
            MoreItem.ACCOUNT -> startActivity(Intent(this, AccountActivity::class.java))
            MoreItem.BACKUP_NOW ->
                startActivity(Intent(this, AccountActivity::class.java).putExtra(AccountActivity.EXTRA_ACTION, "backup"))
            MoreItem.EQUALIZER -> startActivity(Intent(this, EqualizerActivity::class.java))
            MoreItem.LANGUAGES -> LanguageDialog.show(this, false)
            MoreItem.SONGS -> startActivity(Intent(this, SongsActivity::class.java))
            MoreItem.FAV_ORDER -> startActivity(Intent(this, FavoritesOrderActivity::class.java))
            MoreItem.MY_LINKS -> startActivity(Intent(this, MyLinksActivity::class.java))
            MoreItem.CHANGES -> startActivity(Intent(this, ChangesActivity::class.java))
            MoreItem.REVIEW -> startActivity(Intent(this, ReviewActivity::class.java))
            MoreItem.ALARM -> startActivity(Intent(this, AlarmActivity::class.java))
            MoreItem.HISTORY -> startActivity(Intent(this, HistoryActivity::class.java))
            MoreItem.HOME_LAYOUT -> startActivity(Intent(this, HomeLayoutActivity::class.java))
            MoreItem.SUGGEST -> SuggestDialog.show(this)
            MoreItem.JOIN -> try {
                startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(MainActivity.CHANNEL_URL)))
            } catch (e: Exception) {
                Toast.makeText(this, S.t(R.string.m_link_open_failed), Toast.LENGTH_LONG).show()
            }
        }
    }

    /** Tick the shortcuts you want. Settings is not in the list because it always stays. */
    private fun customize() = showCustomizeDialog(this) { recreate() }

    companion object {
        fun showCustomizeDialog(context: android.content.Context, onSaved: () -> Unit) {
            val optional = MoreItem.values().filter { it.canHide && (it != MoreItem.REVIEW || Review.isOwner(context)) }
            val shown = MoreItems.visible(context).toSet()
            val checked = BooleanArray(optional.size) { optional[it] in shown }
            AlertDialog.Builder(context)
                .setTitle(S.t(R.string.m_customize_title))
                .setMultiChoiceItems(optional.map { S.t(it.titleRes) }.toTypedArray(), checked) { _, which, isChecked ->
                    checked[which] = isChecked
                }
                .setPositiveButton(S.t(R.string.m_save)) { _, _ ->
                    MoreItems.save(context, optional.filterIndexed { i, _ -> checked[i] })
                    onSaved()
                }
                .setNegativeButton(S.t(R.string.m_cancel), null)
                .show()
        }
    }
}

package com.abolfazl.onlineradios

import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.widget.CheckBox
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton

/**
 * Lets the user choose what the main screen shows and in which order.
 * Every row has a check box and Up and Down buttons, which work well with TalkBack
 * (no dragging needed). Changes are saved at once.
 */
class HomeLayoutActivity : AppCompatActivity() {

    private lateinit var items: MutableList<HomeItem>
    private lateinit var container: LinearLayout
    private val rows = mutableMapOf<HomeSection, View>()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.m_home_screen_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)

        items = HomeLayout.load(this)

        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(16))
        }
        val scroll = ScrollView(this)
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)

        container.addView(TextView(this).apply {
            text = S.t(R.string.m_home_intro)
            textSize = 16f
            setPadding(0, 0, 0, dp(8))
        })

        for (item in items) {
            val row = buildRow(item)
            rows[item.section] = row
            container.addView(row)
        }

        container.addView(
            MaterialButton(this).apply {
                text = S.t(R.string.m_reset_order)
                setOnClickListener {
                    HomeLayout.reset(this@HomeLayoutActivity)
                    Toast.makeText(this@HomeLayoutActivity, S.t(R.string.m_reset_done), Toast.LENGTH_SHORT).show()
                    recreate()
                }
            },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                topMargin = dp(16)
            }
        )
    }

    private fun buildRow(item: HomeItem): View {
        val title = S.t(item.section.titleRes)
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = android.view.Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
        }

        val check = CheckBox(this).apply {
            text = title
            textSize = 16f
            minHeight = dp(56)
            isChecked = item.visible
            isEnabled = item.section.canHide
            setOnCheckedChangeListener { _, checked ->
                item.visible = checked
                HomeLayout.save(this@HomeLayoutActivity, items)
            }
        }
        row.addView(check, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))

        val up = MaterialButton(this).apply {
            text = S.t(R.string.m_up)
            contentDescription = S.t(R.string.m_move_up, title)
            setOnClickListener { move(item, -1) }
        }
        val down = MaterialButton(this).apply {
            text = S.t(R.string.m_down)
            contentDescription = S.t(R.string.m_move_down, title)
            setOnClickListener { move(item, 1) }
        }
        row.addView(up)
        row.addView(down)
        return row
    }

    private fun move(item: HomeItem, delta: Int) {
        val from = items.indexOf(item)
        val to = from + delta
        if (to < 0 || to >= items.size) {
            Toast.makeText(this, if (delta < 0) S.t(R.string.m_already_first) else S.t(R.string.m_already_last), Toast.LENGTH_SHORT).show()
            return
        }
        items.removeAt(from)
        items.add(to, item)

        // Move the same row view, so the pressed button keeps the screen reader focus.
        val row = rows[item.section] ?: return
        container.removeView(row)
        container.addView(row, to + 1)   // child 0 is the explanation text

        HomeLayout.save(this, items)
        Toast.makeText(this, S.t(R.string.m_item_position, S.t(item.section.titleRes), to + 1, items.size), Toast.LENGTH_SHORT).show()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }
}

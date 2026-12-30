package com.abolfazl.onlineradios

import android.content.Intent
import android.os.Bundle
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/**
 * Tests every radio of the list: does it answer, and does it send sound? Shows the ones that do not work,
 * so the broken ones can be found without playing each. Nothing is sent anywhere.
 */
class HealthActivity : AppCompatActivity() {

    private class Problem(val channel: Channel, val reason: Int)

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout
    private lateinit var status: TextView
    private lateinit var startButton: MaterialButton
    private val problems = ArrayList<Problem>()
    private val checked = AtomicInteger(0)
    @Volatile private var running = false
    @Volatile private var runId = 0
    private var total = 0

    private val client = OkHttpClient.Builder()
        .connectTimeout(6, TimeUnit.SECONDS)
        .readTimeout(6, TimeUnit.SECONDS)
        .callTimeout(12, TimeUnit.SECONDS)
        .build()

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.h_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
        showStart()
    }

    override fun onDestroy() {
        runId++
        super.onDestroy()
    }

    override fun onSupportNavigateUp(): Boolean {
        finish()
        return true
    }

    private fun params() =
        LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = ui.margin }

    private fun text(value: String, heading: Boolean = false) = TextView(this).apply {
        text = value
        textSize = (if (heading) 20f else 16f) * ui.textScale
        if (heading) ViewCompat.setAccessibilityHeading(this, true)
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

    private fun showStart() {
        container.removeAllViews()
        container.addView(text(S.t(R.string.h_title), true))
        container.addView(text(S.t(R.string.h_intro)), params())
        startButton = button(S.t(R.string.h_start)) { start() }
        container.addView(startButton, params())
    }

    private fun start() {
        val channels = ChannelStore.getChannels(this)
        total = channels.size
        problems.clear()
        checked.set(0)
        running = true
        val id = ++runId
        container.removeAllViews()
        container.addView(text(S.t(R.string.h_title), true))
        status = text(S.t(R.string.h_progress, 0, total, 0)).also {
            ViewCompat.setAccessibilityLiveRegion(it, ViewCompat.ACCESSIBILITY_LIVE_REGION_NONE)
        }
        container.addView(status, params())
        container.addView(button(S.t(R.string.h_stop)) {
            runId++
            running = false
            finishRun()
        }, params())
        val pool = Executors.newFixedThreadPool(4)
        for (channel in channels) {
            pool.execute {
                if (id != runId) return@execute
                val reason = test(channel.url)
                if (id != runId) return@execute
                val done = checked.incrementAndGet()
                runOnUiThread {
                    if (id != runId || isFinishing || isDestroyed) return@runOnUiThread
                    if (reason != 0) problems.add(Problem(channel, reason))
                    status.text = S.t(R.string.h_progress, done, total, problems.size)
                    if (done % 25 == 0) status.announceForAccessibility(status.text)
                    if (done >= total) {
                        running = false
                        finishRun()
                    }
                }
            }
        }
        pool.shutdown()
    }

    /** 0 when the radio answers with sound, otherwise a string resource with the reason. */
    private fun test(url: String): Int {
        return try {
            val request = Request.Builder().url(url).header("User-Agent", "OnlineRadios").get().build()
            client.newCall(request).execute().use { response ->
                if (!response.isSuccessful) return R.string.h_err_code
                val type = response.header("Content-Type").orEmpty().lowercase()
                if (type.startsWith("text/html")) return R.string.h_err_page
                // For a stream, reading the first bytes is enough; the connection is closed after.
                val stream = response.body?.byteStream() ?: return R.string.h_err_empty
                val buffer = ByteArray(2048)
                val n = stream.read(buffer)
                if (n <= 0) R.string.h_err_empty else 0
            }
        } catch (e: java.net.SocketTimeoutException) {
            R.string.h_err_slow
        } catch (e: Exception) {
            R.string.h_err_connect
        }
    }

    private fun finishRun() {
        container.removeAllViews()
        container.addView(text(S.t(R.string.h_title), true))
        container.addView(text(S.t(R.string.h_done, checked.get(), problems.size)), params())
        if (problems.isEmpty()) {
            container.addView(text(S.t(R.string.h_all_ok)), params())
        } else {
            container.addView(button(S.t(R.string.h_share)) { share() }, params())
            for (p in problems) {
                container.addView(
                    button(S.t(R.string.h_item, p.channel.name, S.t(p.reason))) { details(p) },
                    params()
                )
            }
        }
        container.addView(button(S.t(R.string.h_again)) { showStart() }, params())
    }

    private fun details(p: Problem) {
        androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(p.channel.name)
            .setMessage(S.t(R.string.h_detail, S.t(p.reason), p.channel.url))
            .setPositiveButton(S.t(R.string.m_close), null)
            .setNeutralButton(S.t(R.string.pls_copy)) { _, _ ->
                val clipboard = getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager
                clipboard.setPrimaryClip(android.content.ClipData.newPlainText("link", p.channel.url))
            }
            .show()
    }

    private fun share() {
        val body = problems.joinToString("\n") { "${it.channel.name} | ${it.channel.url} | ${S.t(it.reason)}" }
        val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, body)
        startActivity(Intent.createChooser(send, S.t(R.string.h_title)))
    }
}

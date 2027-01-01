package com.abolfazl.onlineradios

import androidx.appcompat.app.AlertDialog

/** The episodes of one podcast. Playing one uses the file controls of the main screen: back, forward, speed. */
class EpisodesActivity : ListScreen() {

    private var feed: Feed? = null
    private var failed = false
    private var loading = true

    override fun titleText() = intent.getStringExtra("name").orEmpty().ifEmpty { S.t(R.string.nx_pod_title) }

    override fun build() {
        container.removeAllViews()
        addHeading(titleText())
        val f = feed
        if (f == null) {
            if (failed) {
                addLine(S.t(R.string.nx_ep_failed), live = true)
                container.addView(button(S.t(R.string.nx_ep_retry)) { load() }, params())
            } else {
                addLine(S.t(R.string.nx_ep_loading), live = true)
                if (loading && !startedLoading) load()
            }
            return
        }
        if (f.episodes.isEmpty()) addLine(S.t(R.string.nx_ep_none), size = 16f)
        for (e in f.episodes) {
            val extra = listOf(e.date, e.duration).filter { it.isNotEmpty() }.joinToString(S.t(R.string.pl_sep))
            val label = if (extra.isEmpty()) e.title else S.t(R.string.nx_ep_row, e.title, extra)
            container.addView(button(label) { options(e) }, params())
        }
    }

    private var startedLoading = false

    private fun load() {
        val url = intent.getStringExtra("url") ?: return
        startedLoading = true
        failed = false
        loading = true
        Thread {
            val result = try {
                FeedReader.read(url)
            } catch (e: Exception) {
                null
            }
            runOnMain {
                loading = false
                feed = result
                failed = result == null
                build()
            }
        }.start()
        build()
    }

    private fun options(e: Episode) {
        val items = arrayOf(
            S.t(R.string.ls_play), S.t(R.string.nx_ep_save_link), S.t(R.string.ls_copy_title),
            S.t(R.string.ls_share)
        )
        AlertDialog.Builder(this)
            .setTitle(e.title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> playInMain(e.title, e.url)
                    1 -> android.widget.Toast.makeText(this, saveToMyLinks(e.title, e.url), android.widget.Toast.LENGTH_LONG).show()
                    2 -> copyText("episode", e.url)
                    3 -> shareText("${e.title}\n${e.url}")
                }
            }
            .setNegativeButton(S.t(R.string.ls_close), null)
            .show()
    }
}

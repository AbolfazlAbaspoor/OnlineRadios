package com.abolfazl.onlineradios

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.text.InputType
import android.widget.EditText
import androidx.appcompat.app.AlertDialog

/** The podcasts the person follows. Each opens its list of episodes. */
class PodcastsActivity : ListScreen() {

    override fun titleText() = S.t(R.string.nx_pod_title)

    override fun build() = build("")

    private fun build(message: String) {
        container.removeAllViews()
        addHeading(S.t(R.string.nx_pod_title))
        addLine(message, live = true)
        container.addView(button(S.t(R.string.nx_pod_add)) { askAdd() }, params())
        val list = PodcastStore.load(this)
        if (list.isEmpty()) addLine(S.t(R.string.nx_pod_empty), size = 16f)
        list.forEachIndexed { i, p ->
            container.addView(button(S.t(R.string.ls_position_of, p.name, i + 1, list.size)) { options(i) }, params())
        }
    }

    private fun clipboardLink(): String {
        val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        val text = clipboard.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString()?.trim().orEmpty()
        return if (text.startsWith("http://") || text.startsWith("https://")) text else ""
    }

    private fun askAdd() {
        val input = EditText(this).apply {
            inputType = InputType.TYPE_TEXT_VARIATION_URI
            hint = S.t(R.string.nx_pod_hint)
            setText(clipboardLink())
            setSelection(text.length)
        }
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.nx_pod_add))
            .setMessage(S.t(R.string.nx_pod_add_msg))
            .setView(input)
            .setPositiveButton(S.t(R.string.pl_save)) { _, _ -> add(input.text.toString().trim()) }
            .setNegativeButton(S.t(R.string.pl_cancel), null)
            .show()
    }

    private fun add(url: String) {
        if (!url.startsWith("http://") && !url.startsWith("https://")) {
            build(S.t(R.string.ls_link_bad_start))
            return
        }
        if (PodcastStore.load(this).any { ChannelStore.normalize(it.url) == ChannelStore.normalize(url) }) {
            build(S.t(R.string.nx_pod_duplicate))
            return
        }
        build(S.t(R.string.nx_pod_checking))
        Thread {
            val result = try {
                FeedReader.read(url)
            } catch (e: Exception) {
                null
            }
            runOnMain {
                if (result == null) {
                    build(S.t(R.string.nx_pod_failed))
                } else {
                    val list = PodcastStore.load(this)
                    list.add(Podcast(result.title.ifEmpty { MyLinksStore.nameFor(url) }, url))
                    PodcastStore.save(this, list)
                    build(S.t(R.string.nx_pod_added, result.title))
                }
            }
        }.start()
    }

    private fun options(index: Int) {
        val list = PodcastStore.load(this)
        val p = list.getOrNull(index) ?: return
        val items = ArrayList<Pair<String, () -> Unit>>()
        items.add(S.t(R.string.nx_pod_open) to {
            startActivity(Intent(this, EpisodesActivity::class.java).putExtra("name", p.name).putExtra("url", p.url))
        })
        if (index > 0) items.add(S.t(R.string.ls_move_up) to { move(index, -1) })
        if (index < list.size - 1) items.add(S.t(R.string.ls_move_down) to { move(index, 1) })
        items.add(S.t(R.string.ls_share) to { shareText("${p.name}\n${p.url}") })
        items.add(S.t(R.string.nx_pod_remove) to {
            AlertDialog.Builder(this)
                .setTitle(S.t(R.string.nx_pod_remove_title, p.name))
                .setPositiveButton(S.t(R.string.ls_delete)) { _, _ ->
                    val l = PodcastStore.load(this)
                    if (index < l.size) l.removeAt(index)
                    PodcastStore.save(this, l)
                    build(S.t(R.string.nx_pod_removed))
                }
                .setNegativeButton(S.t(R.string.pl_cancel), null)
                .show()
        })
        AlertDialog.Builder(this)
            .setTitle(p.name)
            .setItems(items.map { it.first }.toTypedArray()) { _, which -> items[which].second() }
            .setNegativeButton(S.t(R.string.ls_close), null)
            .show()
    }

    private fun move(index: Int, by: Int) {
        val list = PodcastStore.load(this)
        val to = index + by
        if (index !in list.indices || to !in list.indices) return
        val item = list.removeAt(index)
        list.add(to, item)
        PodcastStore.save(this, list)
        build(S.t(R.string.ls_position_of, item.name, to + 1, list.size))
    }
}

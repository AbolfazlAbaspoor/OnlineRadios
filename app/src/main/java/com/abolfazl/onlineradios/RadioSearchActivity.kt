package com.abolfazl.onlineradios

import android.text.InputType
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import androidx.appcompat.app.AlertDialog
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Finds radios in the public radio-browser.info directory. This is a free service of other people,
 * not a server of this app. A radio found here can be played, saved in My links, or suggested to the owner.
 */
class RadioSearchActivity : ListScreen() {

    private class Hit(val name: String, val url: String, val detail: String)

    private val client = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    private var query = ""
    private var mode = 0 // 0 name, 1 country, 2 language, 3 tag
    private var hits: List<Hit>? = null
    private var message = ""

    private val modeKeys = arrayOf("name", "country", "language", "tag")

    override fun titleText() = S.t(R.string.nx_find_title)

    override fun build() {
        container.removeAllViews()
        addHeading(S.t(R.string.nx_find_title))
        addLine(S.t(R.string.nx_find_intro))
        val modeLabels = arrayOf(S.t(R.string.nx_find_by_name), S.t(R.string.nx_find_by_country), S.t(R.string.nx_find_by_language), S.t(R.string.nx_find_by_tag))
        container.addView(button(S.t(R.string.nx_find_by, modeLabels[mode])) {
            AlertDialog.Builder(this)
                .setTitle(S.t(R.string.nx_find_by_title))
                .setSingleChoiceItems(modeLabels, mode) { dialog, which ->
                    mode = which
                    dialog.dismiss()
                    build()
                }
                .show()
        }, params())
        val input = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            hint = S.t(R.string.nx_find_hint)
            setText(query)
            setSelection(text.length)
            setOnEditorActionListener { _, action, _ ->
                if (action == EditorInfo.IME_ACTION_SEARCH) {
                    query = text.toString().trim()
                    search()
                    true
                } else false
            }
        }
        container.addView(input, params())
        container.addView(button(S.t(R.string.nx_find_go)) {
            query = input.text.toString().trim()
            search()
        }, params())
        addLine(message, live = true)
        hits?.forEach { hit ->
            container.addView(button(hit.name + (if (hit.detail.isEmpty()) "" else S.t(R.string.pl_sep) + hit.detail)) { options(hit) }, params())
        }
    }

    private fun search() {
        if (query.length < 2) {
            message = S.t(R.string.nx_find_short)
            build()
            return
        }
        message = S.t(R.string.nx_find_searching)
        hits = null
        build()
        val q = query
        val key = modeKeys[mode]
        Thread {
            var found: List<Hit>? = null
            for (host in listOf("de1", "nl1", "at1")) {
                try {
                    val url = "https://$host.api.radio-browser.info/json/stations/search?$key=" +
                        URLEncoder.encode(q, "UTF-8") + "&limit=40&hidebroken=true&order=votes&reverse=true"
                    val request = Request.Builder().url(url).header("User-Agent", "OnlineRadios/3.0").get().build()
                    client.newCall(request).execute().use { response ->
                        if (!response.isSuccessful) return@use
                        val array = JSONArray(response.body?.string().orEmpty())
                        val list = ArrayList<Hit>()
                        for (i in 0 until array.length()) {
                            val o = array.getJSONObject(i)
                            val link = o.optString("url_resolved").ifEmpty { o.optString("url") }
                            val name = o.optString("name").trim()
                            if (name.isEmpty() || !(link.startsWith("http://") || link.startsWith("https://"))) continue
                            val detail = listOf(o.optString("country"), o.optString("language"), o.optInt("bitrate").takeIf { it > 0 }?.let { "$it kbps" } ?: "")
                                .filter { it.isNotEmpty() }.joinToString(S.t(R.string.pl_sep))
                            list.add(Hit(name, link, detail))
                        }
                        found = list
                    }
                } catch (e: Exception) {
                    // The next server is tried.
                }
                if (found != null) break
            }
            runOnMain {
                val result = found
                hits = result
                message = when {
                    result == null -> S.t(R.string.nx_find_failed)
                    result.isEmpty() -> S.t(R.string.nx_find_none)
                    else -> S.t(R.string.nx_find_count, result.size)
                }
                build()
            }
        }.start()
    }

    private fun options(hit: Hit) {
        val items = arrayOf(S.t(R.string.ls_play), S.t(R.string.nx_find_save), S.t(R.string.nx_find_suggest), S.t(R.string.ls_copy_title))
        AlertDialog.Builder(this)
            .setTitle(hit.name)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> playInMain(hit.name, hit.url)
                    1 -> android.widget.Toast.makeText(this, saveToMyLinks(hit.name, hit.url), android.widget.Toast.LENGTH_LONG).show()
                    2 -> SuggestDialog.show(this, hit.name, hit.url)
                    3 -> copyText("radio", hit.url)
                }
            }
            .setNegativeButton(S.t(R.string.ls_close), null)
            .show()
    }
}

package com.abolfazl.onlineradios

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.text.format.DateFormat
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.FileProvider
import androidx.core.view.ViewCompat
import com.google.android.material.button.MaterialButton
import java.io.File
import java.util.Date

/** The recordings: play, share, rename and delete. */
class RecordingsActivity : AppCompatActivity() {

    private lateinit var ui: UiStyle
    private lateinit var container: LinearLayout

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        ThemeManager.apply(this)
        super.onCreate(savedInstanceState)
        title = S.t(R.string.r_title)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        ui = UiStyle(this)
        container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(16), dp(16), dp(24))
        }
        val scroll = ScrollView(this).apply { isFillViewport = true }
        scroll.addView(container, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        setContentView(scroll)
    }

    override fun onResume() {
        super.onResume()
        build()
        watcher.postDelayed(watch, 3000)
    }

    override fun onPause() {
        watcher.removeCallbacks(watch)
        super.onPause()
    }

    // The list is built again when a recording starts or ends, or a file appears. Not on every second,
    // so a screen reader is not interrupted.
    private var shownSignature = ""
    private val watcher = android.os.Handler(android.os.Looper.getMainLooper())
    private val watch = object : Runnable {
        override fun run() {
            if (signature() != shownSignature) build()
            watcher.postDelayed(this, 3000)
        }
    }

    private fun signature(): String = files().joinToString("|") { it.name } + Recorder.isRecording()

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

    private fun files(): List<File> =
        (Recorder.folder(this).listFiles()?.filter { it.isFile && it.length() > 0 } ?: emptyList())
            .sortedByDescending { it.lastModified() }

    private fun mb(bytes: Long) = String.format("%.1f", bytes / 1048576.0)

    private fun build() {
        shownSignature = signature()
        container.removeAllViews()
        val list = files()
        val heading = TextView(this).apply {
            text = S.t(R.string.r_title)
            textSize = 20f * ui.textScale
            ViewCompat.setAccessibilityHeading(this, true)
        }
        container.addView(heading)
        if (list.isEmpty()) {
            container.addView(TextView(this).apply {
                text = S.t(R.string.r_empty)
                textSize = 16f * ui.textScale
            }, params())
            return
        }
        container.addView(TextView(this).apply {
            text = S.t(R.string.r_total, list.size, mb(list.sumOf { it.length() }))
            textSize = 16f * ui.textScale
        }, params())
        for (file in list) {
            val date = DateFormat.getMediumDateFormat(this).format(Date(file.lastModified())) + " " +
                DateFormat.getTimeFormat(this).format(Date(file.lastModified()))
            container.addView(button(S.t(R.string.r_item, file.nameWithoutExtension.replace('_', ' '), mb(file.length()), date)) {
                actions(file)
            }, params())
        }
        container.addView(button(S.t(R.string.r_delete_all)) { confirmDeleteAll(list) }, params())
    }

    private fun actions(file: File) {
        val labels = arrayOf(S.t(R.string.r_play), S.t(R.string.r_share), S.t(R.string.r_rename), S.t(R.string.r_delete))
        AlertDialog.Builder(this)
            .setTitle(file.nameWithoutExtension.replace('_', ' '))
            .setItems(labels) { _, which ->
                when (which) {
                    0 -> play(file)
                    1 -> share(file)
                    2 -> rename(file)
                    3 -> confirmDelete(file)
                }
            }
            .setNegativeButton(S.t(R.string.m_cancel), null)
            .show()
    }

    private fun play(file: File) {
        startActivity(
            Intent(this, MainActivity::class.java)
                .putExtra(MainActivity.EXTRA_PLAY_NAME, file.nameWithoutExtension.replace('_', ' '))
                .putExtra(MainActivity.EXTRA_PLAY_URL, Uri.fromFile(file).toString())
        )
    }

    private fun share(file: File) {
        try {
            val uri = FileProvider.getUriForFile(this, packageName + ".files", file)
            val send = Intent(Intent.ACTION_SEND)
                .setType("audio/*")
                .putExtra(Intent.EXTRA_STREAM, uri)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            startActivity(Intent.createChooser(send, file.name))
        } catch (e: Exception) {
            Toast.makeText(this, S.t(R.string.r_share_failed), Toast.LENGTH_LONG).show()
        }
    }

    private fun rename(file: File) {
        val field = EditText(this).apply {
            setText(file.nameWithoutExtension.replace('_', ' '))
            setSingleLine()
            hint = S.t(R.string.r_rename_hint)
            contentDescription = S.t(R.string.r_rename_hint)
            setSelectAllOnFocus(true)
        }
        val box = LinearLayout(this).apply {
            setPadding(dp(24), dp(8), dp(24), 0)
            addView(field, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        }
        AlertDialog.Builder(this)
            .setTitle(S.t(R.string.r_rename))
            .setView(box)
            .setPositiveButton(S.t(R.string.m_save)) { _, _ ->
                val clean = field.text.toString().replace(Regex("[\\\\/:*?\"<>|]"), "").trim().replace(' ', '_')
                if (clean.isNotEmpty()) {
                    val target = File(file.parentFile, clean + "." + file.extension)
                    if (target.exists() && target != file) {
                        Toast.makeText(this, S.t(R.string.r_rename_exists), Toast.LENGTH_LONG).show()
                    } else {
                        file.renameTo(target)
                    }
                }
                build()
            }
            .setNegativeButton(S.t(R.string.m_cancel), null)
            .show()
    }

    private fun confirmDelete(file: File) {
        AlertDialog.Builder(this)
            .setMessage(S.t(R.string.r_delete_confirm, file.nameWithoutExtension.replace('_', ' ')))
            .setPositiveButton(S.t(R.string.r_delete)) { _, _ ->
                file.delete()
                Toast.makeText(this, S.t(R.string.r_deleted), Toast.LENGTH_SHORT).show()
                build()
            }
            .setNegativeButton(S.t(R.string.m_cancel), null)
            .show()
    }

    private fun confirmDeleteAll(list: List<File>) {
        AlertDialog.Builder(this)
            .setMessage(S.t(R.string.r_delete_all_confirm, list.size))
            .setPositiveButton(S.t(R.string.r_delete)) { _, _ ->
                list.forEach { it.delete() }
                Toast.makeText(this, S.t(R.string.r_deleted), Toast.LENGTH_SHORT).show()
                build()
            }
            .setNegativeButton(S.t(R.string.m_cancel), null)
            .show()
    }
}

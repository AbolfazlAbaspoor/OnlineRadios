package com.abolfazl.onlineradios

import androidx.appcompat.app.AlertDialog

/** The songs the radios played, with the time, so a song heard while the screen was off can be found. */
class SongLogActivity : ListScreen() {

    override fun titleText() = S.t(R.string.nx_log_title)

    private fun whenText(time: Long) =
        java.text.DateFormat.getDateTimeInstance(java.text.DateFormat.MEDIUM, java.text.DateFormat.SHORT).format(java.util.Date(time))

    override fun build() {
        container.removeAllViews()
        addHeading(S.t(R.string.nx_log_title))
        val list = SongLogStore.load(this)
        if (list.isEmpty()) {
            addLine(S.t(R.string.nx_log_empty), size = 16f)
            return
        }
        for (song in list) {
            container.addView(button(S.t(R.string.ls_song_row, song.title, song.radio, whenText(song.time))) { options(song) }, params())
        }
        container.addView(button(S.t(R.string.nx_log_clear)) {
            AlertDialog.Builder(this)
                .setTitle(S.t(R.string.ls_delete_all_title, list.size))
                .setPositiveButton(S.t(R.string.ls_delete_all)) { _, _ ->
                    SongLogStore.save(this, emptyList())
                    build()
                }
                .setNegativeButton(S.t(R.string.ls_cancel), null)
                .show()
        }, params())
    }

    private fun options(song: Song) {
        val items = arrayOf(S.t(R.string.nx_log_to_notebook), S.t(R.string.ls_copy_title), S.t(R.string.ls_share), S.t(R.string.ls_delete))
        AlertDialog.Builder(this)
            .setTitle(song.title)
            .setItems(items) { _, which ->
                when (which) {
                    0 -> {
                        val saved = SongStore.add(this, song.title, song.radio)
                        android.widget.Toast.makeText(
                            this, if (saved) S.t(R.string.m_song_saved, song.title) else S.t(R.string.m_song_already),
                            android.widget.Toast.LENGTH_SHORT
                        ).show()
                    }
                    1 -> copyText("song", song.title)
                    2 -> shareText("${song.title}\n${song.radio}")
                    3 -> {
                        val list = SongLogStore.load(this)
                        list.removeAll { it.title == song.title && it.radio == song.radio && it.time == song.time }
                        SongLogStore.save(this, list)
                        build()
                    }
                }
            }
            .setNegativeButton(S.t(R.string.ls_close), null)
            .show()
    }
}

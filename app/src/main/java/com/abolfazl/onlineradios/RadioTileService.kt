package com.abolfazl.onlineradios

import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.ContextCompat

/** A tile for the quick settings panel: one touch plays or stops the radio. */
class RadioTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        refresh()
    }

    override fun onClick() {
        super.onClick()
        val start = Intent(this, PlaybackService::class.java)
            .setAction(RadioWidget.ACTION_COMMAND)
            .putExtra(RadioWidget.EXTRA_COMMAND, "toggle")
        try {
            ContextCompat.startForegroundService(this, start)
        } catch (e: Exception) {
        }
        // The real state arrives from the player; until then the tile shows the expected one.
        val tile = qsTile ?: return
        tile.state = if (tile.state == Tile.STATE_ACTIVE) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.updateTile()
    }

    private fun refresh() {
        val tile = qsTile ?: return
        val file = getSharedPreferences("widget_state", Context.MODE_PRIVATE)
        val state = file.getString("state", "stopped") ?: "stopped"
        val name = file.getString("name", null)
        val playing = state != "stopped"
        tile.state = if (playing) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = S.t(R.string.nx_tile_label)
        if (android.os.Build.VERSION.SDK_INT >= 29) {
            tile.subtitle = if (playing && !name.isNullOrEmpty()) name else S.t(R.string.m_state_stopped)
        }
        tile.icon = Icon.createWithResource(this, R.drawable.ic_tile_radio)
        tile.updateTile()
    }
}

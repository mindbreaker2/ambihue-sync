package io.github.doc_clemens.ambihue

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast

/** A second TV launcher entry for remotes without a quick settings panel. */
class ToggleActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val enabled = SyncControl.toggle(this)
        Toast.makeText(this, if (enabled) "AmbiHue : synchronisation activée" else "AmbiHue : synchronisation désactivée", Toast.LENGTH_SHORT).show()
        finish()
    }
}

object SyncControl {
    fun toggle(context: Context): Boolean {
        val prefs = Prefs(context)
        prefs.toggleSync()
        if (prefs.mode != "off") SyncService.start(context)
        return prefs.mode != "off"
    }
}

/** Available on devices that expose Android's third-party quick settings tiles. */
class SyncTileService : TileService() {
    private val listener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, _ -> updateTile() }
    private lateinit var prefs: Prefs

    override fun onStartListening() {
        super.onStartListening()
        prefs = Prefs(this)
        prefs.register(listener)
        updateTile()
    }

    override fun onStopListening() {
        if (::prefs.isInitialized) prefs.unregister(listener)
        super.onStopListening()
    }

    override fun onClick() {
        super.onClick()
        SyncControl.toggle(this)
        updateTile()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val enabled = Prefs(this).mode != "off"
        tile.state = if (enabled) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.label = "AmbiHue"
        tile.updateTile()
    }
}

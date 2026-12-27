package com.hieu.edgegesture.service

import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.hieu.edgegesture.data.GesturePrefs
import com.hieu.edgegesture.ui.MainActivity

/** Quick Settings tile so the user can pause or resume EdgeFlow in 1 tap before opening sensitive apps. */
class EdgeTileService : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        updateTileState()
    }

    override fun onClick() {
        super.onClick()
        val prefs = GesturePrefs(this)
        if (!Settings.canDrawOverlays(this)) {
            val intent = Intent(this, MainActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                val pendingIntent = PendingIntent.getActivity(
                    this,
                    0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                )
                startActivityAndCollapse(pendingIntent)
            } else {
                @Suppress("DEPRECATION")
                startActivityAndCollapse(intent)
            }
            return
        }
        prefs.serviceEnabled = !prefs.serviceEnabled
        EdgeGestureService.syncRunningState(this)
        updateTileState()
    }

    private fun updateTileState() {
        val tile = qsTile ?: return
        val prefs = GesturePrefs(this)
        val active = prefs.serviceEnabled && Settings.canDrawOverlays(this)
        tile.state = if (active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
        tile.subtitle = if (active) "Đang bật" else "Đã tắt"
        tile.updateTile()
    }
}

package com.milad.vpn.vpn

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.milad.vpn.R
import com.milad.vpn.ui.ToggleVpnActivity

/** Quick Settings tile: reflects live phase; tap toggles via the non-exported
 * ToggleVpnActivity trampoline (MainActivity is exported and ignores extras). */
class XnetTileService : TileService() {
    override fun onStartListening() {
        super.onStartListening()
        updateTile()
    }

    // The Intent overload is only reached below API 34, where the PendingIntent
    // overload does not exist; Android 14+ always uses PendingIntent below.
    @SuppressLint("StartActivityAndCollapseDeprecated")
    override fun onClick() {
        super.onClick()
        val action = {
            if (VpnState.status.value.phase == Phase.DISCONNECTED) {
                val intent = Intent(this, ToggleVpnActivity::class.java)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                    startActivityAndCollapse(
                        PendingIntent.getActivity(this, 7, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT),
                    )
                } else {
                    @Suppress("DEPRECATION")
                    startActivityAndCollapse(intent)
                }
            } else {
                AppVpnService.stop(this)
            }
            updateTile()
        }
        if (isLocked) unlockAndRun(action) else action()
    }

    private fun updateTile() {
        val tile = qsTile ?: return
        val status = VpnState.status.value
        tile.label = "XNET"
        tile.contentDescription = when (status.phase) {
            Phase.CONNECTED -> "XNET connected"
            Phase.CONNECTING, Phase.RECONNECTING -> "XNET connecting"
            Phase.DISCONNECTED -> "XNET disconnected"
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (status.phase) {
                Phase.CONNECTED -> status.configName ?: "Connected"
                Phase.CONNECTING, Phase.RECONNECTING -> "Connecting…"
                Phase.DISCONNECTED -> "Tap to connect"
            }
        }
        tile.state = if (status.phase == Phase.DISCONNECTED) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.icon = Icon.createWithResource(this, R.drawable.ic_notification)
        tile.updateTile()
    }
}

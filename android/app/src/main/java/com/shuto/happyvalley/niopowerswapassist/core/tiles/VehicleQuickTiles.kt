package com.shuto.happyvalley.niopowerswapassist.core.tiles

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.shuto.happyvalley.niopowerswapassist.NioAssistApplication
import com.shuto.happyvalley.niopowerswapassist.core.domain.VehicleControlAction

abstract class BaseVehicleTileService(
    private val targetAction: VehicleControlAction,
    private val requestCode: Int
) : TileService() {

    override fun onStartListening() {
        super.onStartListening()
        val tile = qsTile ?: return
        val repo = (application as NioAssistApplication).container.repository
        val dash = repo.dashboard.value
        tile.state = Tile.STATE_INACTIVE
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            tile.subtitle = when (targetAction) {
                VehicleControlAction.LOCK -> dash?.lockStatusLabel ?: "需确认发送"
                VehicleControlAction.AC_ON -> dash?.insideTempC?.let { "车内 ${it.toInt()}°C" } ?: "需确认发送"
                else -> dash?.title ?: "需确认发送"
            }
        }
        tile.updateTile()
    }

    override fun onClick() {
        super.onClick()
        val intent = Intent(this, QuickControlActionActivity::class.java).apply {
            putExtra(QuickControlActionActivity.EXTRA_ACTION_API_NAME, targetAction.apiAction)
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            val pi = PendingIntent.getActivity(
                this,
                requestCode,
                intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            startActivityAndCollapse(pi)
        } else {
            launchLegacy(intent)
        }
    }

    @SuppressLint("StartActivityAndCollapseDeprecated")
    @Suppress("DEPRECATION")
    private fun launchLegacy(intent: Intent) {
        startActivityAndCollapse(intent)
    }
}

class LockVehicleTileService : BaseVehicleTileService(VehicleControlAction.LOCK, 3001)

class ClimateControlTileService : BaseVehicleTileService(VehicleControlAction.AC_ON, 3002)

class FindVehicleTileService : BaseVehicleTileService(VehicleControlAction.FIND, 3003)

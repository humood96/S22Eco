package com.s22eco.app

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

class EcoTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            val status = RootHelper.readStatus()
            updateTile(status.isRoot, status.activeProfile)
        }
    }

    override fun onClick() {
        super.onClick()
        scope.launch {
            val status = RootHelper.readStatus()
            if (!status.isRoot) {
                updateTile(isRoot = false, profile = null)
                return@launch
            }
            val next = (status.activeProfile ?: PowerProfile.STOCK).next()
            val res = RootHelper.applyProfile(next)
            updateTile(res.success, if (res.success) next else status.activeProfile)
        }
    }

    private fun updateTile(isRoot: Boolean, profile: PowerProfile?) {
        val tile = qsTile ?: return
        val isAr = AppPrefs.getLanguage(this) == "ar"
        if (!isRoot) {
            tile.state = Tile.STATE_INACTIVE
            tile.label = if (isAr) "لا يوجد روت" else "No Root"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = "DFRoot"
            }
        } else {
            tile.state = if (profile == PowerProfile.STOCK) {
                Tile.STATE_INACTIVE
            } else {
                Tile.STATE_ACTIVE
            }
            tile.label = when (profile) {
                PowerProfile.ECO -> if (isAr) "وضع Eco" else "Eco"
                PowerProfile.MAX_ECO -> if (isAr) "أقصى توفير" else "Max Eco"
                PowerProfile.STOCK -> if (isAr) "أصلي Stock" else "Stock"
                null -> if (isAr) "وضع مخصّص" else "Custom"
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                tile.subtitle = when (profile) {
                    PowerProfile.ECO -> "2.00 / 2.17"
                    PowerProfile.MAX_ECO -> "1.65 / 1.73"
                    PowerProfile.STOCK -> "2.50 / 3.00"
                    null -> "Tap"
                }
            }
        }
        tile.updateTile()
    }

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }
}

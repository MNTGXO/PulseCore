package com.mntgxo.pulsecore.service

import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import android.widget.Toast
import com.mntgxo.pulsecore.PulseCoreApp
import com.mntgxo.pulsecore.core.ReportExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Quick Settings 1-Tap RAM Clean Tile accessible directly from the Android notification shade.
 */
class RamCleanTileService : TileService() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onStartListening() {
        super.onStartListening()
        scope.launch {
            val app = applicationContext as PulseCoreApp
            val mem = app.memoryEngine.readTelemetry()
            val pct = (mem.usedPercent * 100f).toInt()
            withContext(Dispatchers.Main) {
                qsTile?.apply {
                    label = "RAM $pct%"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        subtitle = "${ReportExporter.formatBytes(mem.availableBytes)} free"
                    }
                    state = if (pct >= 80) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE
                    updateTile()
                }
            }
        }
    }

    override fun onClick() {
        super.onClick()
        qsTile?.apply {
            state = Tile.STATE_ACTIVE
            label = "Cleaning…"
            updateTile()
        }
        scope.launch {
            val app = applicationContext as PulseCoreApp
            val prefs = app.preferencesRepository.getSnapshot()
            val perms = app.privilegeEngine.getPermissionStatus()
            val mode = app.privilegeEngine.resolveActiveMode(perms, prefs.preferRootWhenAvailable)
            val apps = app.appProcessManager.loadAppsAndProcesses(
                whitelist = prefs.whitelistPackages,
                useRoot = perms.hasRoot && prefs.preferRootWhenAvailable,
                hasUsageStats = perms.hasUsageStats
            )
            val record = app.memoryEngine.cleanRam(
                profile = prefs.defaultCleanProfile,
                mode = mode,
                candidateApps = apps,
                whitelist = prefs.whitelistPackages
            )
            app.preferencesRepository.recordCleanResult(record)
            PulseWidgetProvider.updateAllWidgets(applicationContext)

            val updatedMem = app.memoryEngine.readTelemetry()
            val freedText = ReportExporter.formatBytes(record.freedBytes)
            withContext(Dispatchers.Main) {
                qsTile?.apply {
                    label = "RAM ${(updatedMem.usedPercent * 100f).toInt()}%"
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        subtitle = "+$freedText freed"
                    }
                    state = Tile.STATE_INACTIVE
                    updateTile()
                }
                Toast.makeText(
                    applicationContext,
                    "PulseCore: Reclaimed $freedText (${record.appsStopped} apps trimmed)",
                    Toast.LENGTH_SHORT
                ).show()
            }
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        scope.cancel()
    }
}

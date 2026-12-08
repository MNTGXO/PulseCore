package com.mntgxo.pulsecore.service

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.mntgxo.pulsecore.PulseCoreApp
import com.mntgxo.pulsecore.core.AutopilotEngine
import com.mntgxo.pulsecore.core.MemorySnapshotEngine
import com.mntgxo.pulsecore.model.AutopilotLogEntry
import com.mntgxo.pulsecore.model.CleanProfile

/**
 * Periodic background worker that enforces user-enabled Autopilot rules
 * and updates the home screen RAM widget without draining battery.
 */
class AutopilotWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? PulseCoreApp ?: return Result.success()
        val prefs = app.preferencesRepository.getSnapshot()
        PulseWidgetProvider.updateAllWidgets(applicationContext)

        if (!prefs.backgroundGuardEnabled) return Result.success()

        val perms = app.privilegeEngine.getPermissionStatus()
        val useRoot = perms.hasRoot && prefs.preferRootWhenAvailable
        val mem = app.memoryEngine.readTelemetry(useRoot = useRoot)
        val bat = app.hardwareEngine.readBatteryTelemetry()
        val prediction = app.predictiveRamEngine.record(mem)

        val match = AutopilotEngine.findNextTriggeredRule(
            rules = prefs.autopilotRules,
            memory = mem,
            battery = bat,
            prediction = prediction
        ) ?: return Result.success()

        val now = System.currentTimeMillis()
        val apps = app.appProcessManager.loadAppsAndProcesses(
            whitelist = prefs.whitelistPackages,
            useRoot = useRoot,
            hasUsageStats = perms.hasUsageStats
        )

        var freedMb = 0f
        if (match.rule.actionProfile == "SNAPSHOT") {
            val snap = MemorySnapshotEngine.captureSnapshot(
                label = "Auto • ${bat.levelPercent}%",
                memory = mem,
                battery = bat,
                apps = apps
            )
            app.preferencesRepository.saveSnapshot(snap)
        } else {
            val profile = runCatching { CleanProfile.valueOf(match.rule.actionProfile) }
                .getOrDefault(CleanProfile.GENTLE)
            val mode = app.privilegeEngine.resolveActiveMode(perms, prefs.preferRootWhenAvailable)
            val record = app.memoryEngine.cleanRam(profile, mode, apps, prefs.whitelistPackages)
            app.preferencesRepository.recordCleanResult(record)
            freedMb = record.freedBytes / (1024f * 1024f)
        }

        val updatedRules = prefs.autopilotRules.map { r ->
            if (r.id == match.rule.id) r.copy(lastTriggeredMs = now, triggerCount = r.triggerCount + 1)
            else r
        }
        app.preferencesRepository.updateAutopilotRules(updatedRules)
        app.preferencesRepository.appendAutopilotLog(
            AutopilotLogEntry(
                timestampMs = now,
                ruleName = match.rule.name,
                detail = match.reason,
                freedMb = freedMb
            )
        )
        PulseWidgetProvider.updateAllWidgets(applicationContext)
        return Result.success()
    }
}

package com.mntgxo.pulsecore.core

import com.mntgxo.pulsecore.model.AppProcessInfo
import com.mntgxo.pulsecore.model.ResurrectionRecord
import com.mntgxo.pulsecore.model.StoppedAppWatch

/**
 * Zombie Resurrection Radar.
 *
 * Tracks packages the user explicitly stopped and detects if they silently restart
 * ("resurrect") in the background within the watch window (default 30 minutes).
 */
object ResurrectionTracker {

    private const val WATCH_WINDOW_MS = 30L * 60L * 1000L
    private const val MIN_GRACE_MS = 4_000L

    fun markStopped(
        existingWatches: List<StoppedAppWatch>,
        stoppedApps: List<AppProcessInfo>,
        nowMs: Long = System.currentTimeMillis()
    ): List<StoppedAppWatch> {
        val map = existingWatches
            .filter { (nowMs - it.stoppedAtMs) <= WATCH_WINDOW_MS }
            .associateBy { it.packageName }
            .toMutableMap()

        for (app in stoppedApps) {
            map[app.packageName] = StoppedAppWatch(
                packageName = app.packageName,
                appName = app.appName,
                stoppedAtMs = nowMs,
                ramKbAtStop = app.ramPssKb
            )
        }
        return map.values.sortedByDescending { it.stoppedAtMs }
    }

    fun evaluate(
        watches: List<StoppedAppWatch>,
        existingRecords: List<ResurrectionRecord>,
        currentApps: List<AppProcessInfo>,
        nowMs: Long = System.currentTimeMillis()
    ): Pair<List<StoppedAppWatch>, List<ResurrectionRecord>> {
        val runningPkgs = currentApps.filter { it.isRunning }.associateBy { it.packageName }
        val recordMap = existingRecords.associateBy { it.packageName }.toMutableMap()
        val remainingWatches = mutableListOf<StoppedAppWatch>()

        for (watch in watches) {
            val elapsedMs = nowMs - watch.stoppedAtMs
            if (elapsedMs > WATCH_WINDOW_MS) continue
            if (elapsedMs < MIN_GRACE_MS) {
                remainingWatches.add(watch)
                continue
            }

            val respawned = runningPkgs[watch.packageName]
            // Avoid counting intentional recent foreground launch if app wasn't actually running in background
            val isSilentRespawn = respawned != null &&
                (respawned.lastUsedMs == 0L || respawned.lastUsedMs <= watch.stoppedAtMs)

            if (isSilentRespawn) {
                val respawnSec = (elapsedMs / 1000L).coerceAtLeast(1L)
                val prev = recordMap[watch.packageName]
                recordMap[watch.packageName] = if (prev == null) {
                    ResurrectionRecord(
                        packageName = watch.packageName,
                        appName = watch.appName,
                        totalRestarts = 1,
                        lastRestartMs = nowMs,
                        fastestRespawnSec = respawnSec,
                        averageRespawnSec = respawnSec
                    )
                } else {
                    val newTotal = prev.totalRestarts + 1
                    val newAvg = ((prev.averageRespawnSec * prev.totalRestarts) + respawnSec) / newTotal
                    prev.copy(
                        totalRestarts = newTotal,
                        lastRestartMs = nowMs,
                        fastestRespawnSec = minOf(prev.fastestRespawnSec, respawnSec),
                        averageRespawnSec = newAvg
                    )
                }
            } else {
                remainingWatches.add(watch)
            }
        }

        val sortedRecords = recordMap.values.sortedWith(
            compareByDescending<ResurrectionRecord> { it.totalRestarts }
                .thenBy { it.fastestRespawnSec }
        )
        return remainingWatches to sortedRecords
    }
}

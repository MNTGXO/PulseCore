package com.mntgxo.pulsecore.core

import com.mntgxo.pulsecore.model.AppProcessInfo
import com.mntgxo.pulsecore.model.AppRamSnapshotEntry
import com.mntgxo.pulsecore.model.AppSnapshotDelta
import com.mntgxo.pulsecore.model.BatteryTelemetry
import com.mntgxo.pulsecore.model.MemorySnapshot
import com.mntgxo.pulsecore.model.MemoryTelemetry
import com.mntgxo.pulsecore.model.SnapshotDiffReport
import com.mntgxo.pulsecore.model.SuspectedLeak
import java.util.UUID

/**
 * Time-Travel Memory Snapshot Diff & Monotonic Leak Detector.
 *
 * Captures lightweight snapshots of system memory + per-app RAM/cache footprints,
 * compares any two points in time, and identifies apps whose memory grows
 * monotonically across 3+ consecutive snapshots.
 */
object MemorySnapshotEngine {

    fun captureSnapshot(
        label: String,
        memory: MemoryTelemetry,
        battery: BatteryTelemetry,
        apps: List<AppProcessInfo>
    ): MemorySnapshot {
        val topEntries = apps
            .filter { it.ramPssKb > 0L || it.cacheSizeBytes > 5L * 1024 * 1024 }
            .sortedByDescending { it.ramPssKb }
            .take(50)
            .map {
                AppRamSnapshotEntry(
                    packageName = it.packageName,
                    appName = it.appName,
                    ramPssKb = it.ramPssKb,
                    cacheBytes = it.cacheSizeBytes
                )
            }

        return MemorySnapshot(
            id = UUID.randomUUID().toString().take(8),
            label = label.trim().ifBlank { "Snapshot" },
            timestampMs = System.currentTimeMillis(),
            totalBytes = memory.totalBytes,
            availableBytes = memory.availableBytes,
            usedBytes = memory.usedBytes,
            swapUsedBytes = memory.swapUsedBytes,
            batteryPercent = battery.levelPercent,
            batteryTempC = battery.temperatureC,
            activeAppsCount = apps.count { it.isRunning },
            apps = topEntries
        )
    }

    fun diff(baseline: MemorySnapshot, target: MemorySnapshot): SnapshotDiffReport {
        val baseMap = baseline.apps.associateBy { it.packageName }
        val targetMap = target.apps.associateBy { it.packageName }
        val allPackages = (baseMap.keys + targetMap.keys).distinct()

        val deltas = allPackages.map { pkg ->
            val b = baseMap[pkg]
            val t = targetMap[pkg]
            val bKb = b?.ramPssKb ?: 0L
            val tKb = t?.ramPssKb ?: 0L
            val deltaKb = tKb - bKb
            val cacheDelta = (t?.cacheBytes ?: 0L) - (b?.cacheBytes ?: 0L)
            val status = when {
                b == null && t != null && tKb > 0L -> "NEW"
                b != null && t == null && bKb > 0L -> "STOPPED"
                deltaKb >= 4_096L -> "GROWN"
                deltaKb <= -4_096L -> "SHRUNK"
                else -> "STABLE"
            }
            AppSnapshotDelta(
                packageName = pkg,
                appName = t?.appName ?: b?.appName ?: pkg,
                baselineKb = bKb,
                currentKb = tKb,
                deltaKb = deltaKb,
                cacheDeltaBytes = cacheDelta,
                status = status
            )
        }.sortedByDescending { kotlin.math.abs(it.deltaKb) }

        return SnapshotDiffReport(
            baseline = baseline,
            target = target,
            elapsedMs = (target.timestampMs - baseline.timestampMs).coerceAtLeast(0L),
            usedRamDeltaBytes = target.usedBytes - baseline.usedBytes,
            availableRamDeltaBytes = target.availableBytes - baseline.availableBytes,
            swapDeltaBytes = target.swapUsedBytes - baseline.swapUsedBytes,
            tempDeltaC = target.batteryTempC - baseline.batteryTempC,
            batteryDeltaPct = target.batteryPercent - baseline.batteryPercent,
            appDeltas = deltas
        )
    }

    /**
     * Scans chronological snapshots for packages exhibiting consecutive positive RAM growth
     * without releasing memory back down.
     */
    fun detectSuspectedLeaks(
        snapshots: List<MemorySnapshot>,
        minStepGrowthKb: Long = 2_048L
    ): List<SuspectedLeak> {
        if (snapshots.size < 3) return emptyList()
        val ordered = snapshots.sortedBy { it.timestampMs }
        val allPkgs = ordered.flatMap { snap -> snap.apps.map { it.packageName } }.distinct()

        val suspects = mutableListOf<SuspectedLeak>()
        for (pkg in allPkgs) {
            val series = ordered.mapNotNull { snap ->
                snap.apps.firstOrNull { it.packageName == pkg }
            }
            if (series.size < 3) continue

            var streak = 0
            var totalGrowth = 0L
            for (i in series.lastIndex downTo 1) {
                val step = series[i].ramPssKb - series[i - 1].ramPssKb
                if (step >= minStepGrowthKb) {
                    streak++
                    totalGrowth += step
                } else {
                    break
                }
            }

            if (streak >= 2 && totalGrowth >= 8_192L) {
                val avg = totalGrowth / streak
                val severity = when {
                    totalGrowth >= 100_000L || streak >= 4 -> "HIGH"
                    totalGrowth >= 35_000L || streak >= 3 -> "MEDIUM"
                    else -> "WATCH"
                }
                suspects.add(
                    SuspectedLeak(
                        packageName = pkg,
                        appName = series.last().appName,
                        consecutiveGrowthSteps = streak,
                        totalGrowthKb = totalGrowth,
                        averageGrowthPerStepKb = avg,
                        latestRamKb = series.last().ramPssKb,
                        severity = severity
                    )
                )
            }
        }
        return suspects.sortedByDescending { it.totalGrowthKb }
    }
}

package com.mntgxo.pulsecore.core

import com.mntgxo.pulsecore.model.AppProcessInfo
import com.mntgxo.pulsecore.model.BatteryTelemetry
import com.mntgxo.pulsecore.model.DeviceHardwareInfo
import com.mntgxo.pulsecore.model.MemoryTelemetry
import com.mntgxo.pulsecore.model.PrivilegeMode
import com.mntgxo.pulsecore.model.RamPrediction
import com.mntgxo.pulsecore.model.StorageTelemetry
import com.mntgxo.pulsecore.model.SuspectedLeak
import com.mntgxo.pulsecore.model.SystemHealthBreakdown
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ReportExporter {

    fun formatBytes(bytes: Long): String {
        val abs = kotlin.math.abs(bytes)
        val sign = if (bytes < 0) "-" else ""
        return when {
            abs >= 1024L * 1024 * 1024 -> String.format(Locale.US, "%s%.2f GB", sign, abs / (1024.0 * 1024 * 1024))
            abs >= 1024L * 1024 -> String.format(Locale.US, "%s%.1f MB", sign, abs / (1024.0 * 1024))
            abs >= 1024L -> String.format(Locale.US, "%s%.0f KB", sign, abs / 1024.0)
            else -> "$sign$abs B"
        }
    }

    fun formatKb(kb: Long): String = formatBytes(kb * 1024L)

    fun formatDuration(ms: Long): String {
        val totalSec = (ms / 1000L).coerceAtLeast(0L)
        val days = totalSec / 86400
        val hours = (totalSec % 86400) / 3600
        val mins = (totalSec % 3600) / 60
        val secs = totalSec % 60
        return when {
            days > 0 -> "${days}d ${hours}h ${mins}m"
            hours > 0 -> "${hours}h ${mins}m"
            mins > 0 -> "${mins}m ${secs}s"
            else -> "${secs}s"
        }
    }

    fun formatSpeed(bytesPerSec: Long): String = "${formatBytes(bytesPerSec)}/s"

    fun calculateHealthScore(
        memory: MemoryTelemetry,
        battery: BatteryTelemetry,
        storage: StorageTelemetry,
        prediction: RamPrediction,
        leaksCount: Int
    ): SystemHealthBreakdown {
        val ramPct = memory.usedPercent * 100f
        val ramScore = when {
            memory.totalBytes == 0L -> 80
            ramPct <= 55f -> 100
            ramPct <= 70f -> (100f - (ramPct - 55f) * 1.2f).toInt()
            ramPct <= 85f -> (82f - (ramPct - 70f) * 2.2f).toInt()
            else -> (49f - (ramPct - 85f) * 3.0f).toInt()
        }.coerceIn(10, 100)

        val temp = battery.temperatureC
        val thermalScore = when {
            temp <= 0f -> 88
            temp <= 34f -> 100
            temp <= 38f -> (100f - (temp - 34f) * 4f).toInt()
            temp <= 43f -> (84f - (temp - 38f) * 7f).toInt()
            else -> (49f - (temp - 43f) * 8f).toInt()
        }.coerceIn(10, 100)

        val storagePct = storage.usedPercent * 100f
        val storageScore = when {
            storage.totalBytes == 0L -> 85
            storagePct <= 65f -> 100
            storagePct <= 82f -> (100f - (storagePct - 65f) * 1.6f).toInt()
            else -> (72f - (storagePct - 82f) * 3.5f).toInt()
        }.coerceIn(10, 100)

        val batteryScore = when {
            battery.healthText == "Overheat" || battery.healthText == "Degraded" -> 42
            battery.levelPercent >= 50 || battery.isCharging -> 96
            battery.levelPercent >= 25 -> 82
            battery.levelPercent >= 15 -> 65
            else -> 45
        }

        val burnPenalty = (prediction.burnRateMbPerMin.coerceAtLeast(0f) * 1.4f).toInt().coerceAtMost(35)
        val leakPenalty = (leaksCount * 10).coerceAtMost(30)
        val stabilityScore = (100 - burnPenalty - leakPenalty).coerceIn(20, 100)

        val overall = (
            ramScore * 0.32 +
                thermalScore * 0.22 +
                storageScore * 0.18 +
                batteryScore * 0.13 +
                stabilityScore * 0.15
            ).toInt().coerceIn(0, 100)

        val grade = when {
            overall >= 92 -> "S"
            overall >= 82 -> "A"
            overall >= 70 -> "B"
            overall >= 55 -> "C"
            else -> "D"
        }

        val summary = when {
            overall >= 88 -> "Peak operating state — ample RAM headroom and cool thermals."
            overall >= 72 -> "Healthy system with moderate background load."
            overall >= 55 -> "Noticeable pressure — a Deep Purge or cache trim is recommended."
            else -> "High memory or thermal pressure detected — take action now."
        }

        return SystemHealthBreakdown(
            overallScore = overall,
            grade = grade,
            ramScore = ramScore,
            thermalScore = thermalScore,
            storageScore = storageScore,
            batteryScore = batteryScore,
            stabilityScore = stabilityScore,
            summary = summary
        )
    }

    fun buildMarkdownDiagnosticReport(
        appVersion: String,
        mode: PrivilegeMode,
        health: SystemHealthBreakdown,
        hw: DeviceHardwareInfo,
        mem: MemoryTelemetry,
        bat: BatteryTelemetry,
        storage: StorageTelemetry,
        prediction: RamPrediction,
        topApps: List<AppProcessInfo>,
        leaks: List<SuspectedLeak>
    ): String {
        val dateStr = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
        return buildString {
            appendLine("# PulseCore Diagnostic DNA Report")
            appendLine("- **Generated:** $dateStr")
            appendLine("- **App Version:** $appVersion | **Mode:** ${mode.label}")
            appendLine("- **System Health Score:** ${health.overallScore}/100 (Grade ${health.grade}) — ${health.summary}")
            appendLine()
            appendLine("## Device & Kernel")
            appendLine("- Device: ${hw.manufacturer} ${hw.model} (${hw.device})")
            appendLine("- SoC / ABI: ${hw.socModel} (${hw.abis})")
            appendLine("- Android: ${hw.androidVersion} (API ${hw.sdkInt}) | Patch: ${hw.securityPatch}")
            appendLine("- Display: ${hw.screenResolution} @ ${"%.0f".format(hw.refreshRateHz)}Hz (${hw.densityDpi} dpi)")
            appendLine("- SELinux: ${hw.selinuxStatus} | Uptime: ${formatDuration(hw.uptimeMs)}")
            appendLine("- Kernel: ${hw.kernelVersion}")
            appendLine()
            appendLine("## Memory & Predictive Telemetry")
            appendLine("- Total RAM: ${formatBytes(mem.totalBytes)}")
            appendLine("- Used / Available: ${formatBytes(mem.usedBytes)} (${"%.1f".format(mem.usedPercent * 100)}%) / ${formatBytes(mem.availableBytes)}")
            appendLine("- Cached: ${formatBytes(mem.cachedBytes)} | Active: ${formatBytes(mem.activeBytes)} | Buffers: ${formatBytes(mem.buffersBytes)}")
            appendLine("- Swap / zRAM: ${formatBytes(mem.swapUsedBytes)} / ${formatBytes(mem.swapTotalBytes)}" +
                if (mem.zramRatio > 0f) " (${"%.2f".format(mem.zramRatio)}x ratio)" else "")
            appendLine("- LMK Floor: ${formatBytes(mem.lowMemoryThresholdBytes)} | State: ${mem.pressureState}")
            appendLine("- Burn Rate: ${"%.2f".format(prediction.burnRateMbPerMin)} MB/min (R²=${"%.2f".format(prediction.rSquaredConfidence)})")
            prediction.predictedMinutesToLmk?.let {
                appendLine("- Projected OOM Horizon: ${"%.1f".format(it)} min")
            }
            appendLine()
            appendLine("## Battery & Storage")
            appendLine("- Battery: ${bat.levelPercent}% (${bat.statusText}, ${bat.chargePlugType}) | Health: ${bat.healthText}")
            appendLine("- Thermals: ${"%.1f".format(bat.temperatureC)}°C | Voltage: ${bat.voltageMv} mV | Power: ${"%.2f".format(bat.wattageW)} W")
            appendLine("- Storage: ${formatBytes(storage.usedBytes)} / ${formatBytes(storage.totalBytes)} (${formatBytes(storage.freeBytes)} free)")
            appendLine()
            appendLine("## Top Memory Consumers")
            topApps.take(12).forEachIndexed { idx, app ->
                appendLine("${idx + 1}. **${app.appName}** (`${app.packageName}`) — ${formatKb(app.ramPssKb)} [${app.ramSource}] • Cache: ${formatBytes(app.cacheSizeBytes)}")
            }
            if (leaks.isNotEmpty()) {
                appendLine()
                appendLine("## Suspected Memory Leaks")
                leaks.forEach { leak ->
                    appendLine("- [${leak.severity}] **${leak.appName}**: +${formatKb(leak.totalGrowthKb)} across ${leak.consecutiveGrowthSteps} consecutive snapshots")
                }
            }
        }
    }
}

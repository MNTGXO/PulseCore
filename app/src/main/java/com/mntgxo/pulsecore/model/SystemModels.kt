package com.mntgxo.pulsecore.model

import kotlinx.serialization.Serializable

enum class PrivilegeMode(val label: String, val shortLabel: String) {
    STANDARD("Standard Android API", "STD"),
    ACCESSIBILITY("Assistive Auto-Stop", "ASSIST"),
    ROOT("Root Kernel Access (su)", "ROOT")
}

enum class CleanProfile(
    val title: String,
    val subtitle: String,
    val aggressiveLevel: Int
) {
    GENTLE(
        title = "Gentle Trim",
        subtitle = "Signals GC & light trim; preserves music, chat & recent apps",
        aggressiveLevel = 1
    ),
    DEEP(
        title = "Deep Purge",
        subtitle = "Stops non-whitelisted background apps & trims caches (+ drop page cache on root)",
        aggressiveLevel = 2
    ),
    ZERO_LAG(
        title = "Zero-Lag Surge",
        subtitle = "Aggressive force-stop sweep, memory compaction & full cache reclaim",
        aggressiveLevel = 3
    )
}

enum class AppSortOption(val label: String) {
    RAM_DESC("RAM Usage"),
    SIZE_DESC("Total Size"),
    CACHE_DESC("Cache Size"),
    RECENT("Recently Used"),
    NAME_ASC("Name A–Z"),
    LEAK_RISK("Risk Score")
}

enum class AppFilterOption(val label: String) {
    ALL("All"),
    RUNNING("Active"),
    HEAVY("Heavy"),
    USER("User"),
    SYSTEM("System"),
    PROTECTED("Protected"),
    FROZEN("Frozen")
}

enum class ThemeMode(val label: String) {
    OBSIDIAN("Obsidian OLED"),
    CYBER_SLATE("Cyber Slate"),
    DYNAMIC("Material You")
}

enum class SystemProfileType(
    val title: String,
    val subtitle: String,
    val cleanProfile: CleanProfile,
    val animScale: Float,
    val targetGovernor: String
) {
    BALANCED(
        title = "Balanced Pulse",
        subtitle = "Smooth everyday responsiveness & smart cache retention",
        cleanProfile = CleanProfile.GENTLE,
        animScale = 1.0f,
        targetGovernor = "schedutil"
    ),
    GAMING_SURGE(
        title = "Gaming Surge",
        subtitle = "Max RAM headroom, aggressive background purge, 0.5x transitions",
        cleanProfile = CleanProfile.ZERO_LAG,
        animScale = 0.5f,
        targetGovernor = "performance"
    ),
    CAMERA_BURST(
        title = "Camera Burst",
        subtitle = "Rapidly clears cached processes to prevent LMK camera kills",
        cleanProfile = CleanProfile.DEEP,
        animScale = 0.5f,
        targetGovernor = "schedutil"
    ),
    ULTRA_ENDURANCE(
        title = "Ultra Endurance",
        subtitle = "Minimizes background wakeups, Doze nudge & power-save governor",
        cleanProfile = CleanProfile.DEEP,
        animScale = 0.0f,
        targetGovernor = "powersave"
    )
}

data class MemoryTelemetry(
    val timestampMs: Long = System.currentTimeMillis(),
    val totalBytes: Long = 0L,
    val availableBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val activeBytes: Long = 0L,
    val cachedBytes: Long = 0L,
    val buffersBytes: Long = 0L,
    val kernelSlabBytes: Long = 0L,
    val swapTotalBytes: Long = 0L,
    val swapFreeBytes: Long = 0L,
    val lowMemoryThresholdBytes: Long = 0L,
    val isLowMemory: Boolean = false,
    val zramCompressedBytes: Long = 0L,
    val zramOriginalBytes: Long = 0L,
    val swappiness: Int? = null,
    val vfsCachePressure: Int? = null,
    val memInfoAvailable: Boolean = false
) {
    val usedPercent: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val swapUsedBytes: Long
        get() = (swapTotalBytes - swapFreeBytes).coerceAtLeast(0L)

    val swapUsedPercent: Float
        get() = if (swapTotalBytes > 0L) (swapUsedBytes.toFloat() / swapTotalBytes.toFloat()).coerceIn(0f, 1f) else 0f

    val zramRatio: Float
        get() = if (zramCompressedBytes > 0L && zramOriginalBytes > 0L) {
            zramOriginalBytes.toFloat() / zramCompressedBytes.toFloat()
        } else 0f

    val pressureState: String
        get() = when {
            isLowMemory || usedPercent >= 0.88f -> "CRITICAL"
            usedPercent >= 0.75f -> "ELEVATED"
            usedPercent >= 0.58f -> "MODERATE"
            else -> "OPTIMAL"
        }
}

data class TelemetryPoint(
    val timestampMs: Long,
    val ramUsedPercent: Float,
    val availableMb: Float,
    val cpuLoadPercent: Float,
    val tempCelsius: Float,
    val netRxKbps: Float,
    val netTxKbps: Float
)

@Serializable
data class CleanResultRecord(
    val id: String,
    val timestampMs: Long,
    val profileName: String,
    val privilegeUsed: String,
    val beforeAvailableBytes: Long,
    val afterAvailableBytes: Long,
    val freedBytes: Long,
    val appsTargeted: Int,
    val appsStopped: Int,
    val cachesDropped: Boolean,
    val durationMs: Long,
    val stoppedPackages: List<String> = emptyList(),
    val notes: String = ""
)

data class AppProcessInfo(
    val packageName: String,
    val appName: String,
    val versionName: String,
    val versionCode: Long,
    val isSystemApp: Boolean,
    val isEnabled: Boolean,
    val isRunning: Boolean,
    val isWhitelisted: Boolean,
    val pids: List<Int> = emptyList(),
    val ramPssKb: Long = 0L,
    val ramPrivateDirtyKb: Long = 0L,
    val ramSharedKb: Long = 0L,
    val swapPssKb: Long = 0L,
    val oomAdj: Int? = null,
    val processImportance: String = "Idle",
    val ramSource: String = "Estimated",
    val apkSizeBytes: Long = 0L,
    val dataSizeBytes: Long = 0L,
    val cacheSizeBytes: Long = 0L,
    val lastUsedMs: Long = 0L,
    val foregroundTimeTodayMs: Long = 0L,
    val targetSdk: Int = 0,
    val minSdk: Int = 0,
    val uid: Int = 0,
    val firstInstallTimeMs: Long = 0L,
    val apkPath: String = "",
    val servicesCount: Int = 0,
    val receiversCount: Int = 0,
    val permissionsCount: Int = 0,
    val signatureSha256: String = "",
    val resurrectionCount: Int = 0,
    val leakRiskScore: Int = 0
) {
    val ramBytes: Long get() = ramPssKb * 1024L
    val totalStorageBytes: Long get() = apkSizeBytes + dataSizeBytes + cacheSizeBytes
    val isHeavy: Boolean get() = ramPssKb >= 120_000L || cacheSizeBytes >= 100L * 1024 * 1024
}

data class CpuCoreInfo(
    val coreIndex: Int,
    val currentFreqKhz: Long,
    val minFreqKhz: Long,
    val maxFreqKhz: Long,
    val governor: String,
    val isOnline: Boolean
) {
    val utilizationRatio: Float
        get() = if (maxFreqKhz > 0L && isOnline) {
            (currentFreqKhz.toFloat() / maxFreqKhz.toFloat()).coerceIn(0f, 1f)
        } else 0f
}

data class BatteryTelemetry(
    val levelPercent: Int = 0,
    val isCharging: Boolean = false,
    val chargePlugType: String = "Unplugged",
    val statusText: String = "Unknown",
    val healthText: String = "Good",
    val temperatureC: Float = 0f,
    val voltageMv: Int = 0,
    val currentMa: Float = 0f,
    val wattageW: Float = 0f,
    val technology: String = "Li-ion",
    val cycleCount: Int? = null,
    val capacityMahEstimate: Long? = null
)

data class StorageTelemetry(
    val totalBytes: Long = 0L,
    val usedBytes: Long = 0L,
    val freeBytes: Long = 0L,
    val appCacheBytes: Long = 0L,
    val tempFilesCount: Int = 0,
    val tempFilesBytes: Long = 0L,
    val apkFilesCount: Int = 0,
    val apkFilesBytes: Long = 0L,
    val emptyFoldersCount: Int = 0,
    val largeFiles: List<StorageFileEntry> = emptyList(),
    val duplicateGroups: List<DuplicateFileGroup> = emptyList(),
    val hasFullStorageAccess: Boolean = false,
    val isScanning: Boolean = false
) {
    val usedPercent: Float
        get() = if (totalBytes > 0L) (usedBytes.toFloat() / totalBytes.toFloat()).coerceIn(0f, 1f) else 0f
}

data class StorageFileEntry(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val category: String,
    val lastModifiedMs: Long
)

data class DuplicateFileGroup(
    val signature: String,
    val fileName: String,
    val sizeBytes: Long,
    val paths: List<String>
)

data class NetworkTelemetry(
    val isConnected: Boolean = false,
    val transportType: String = "Offline",
    val localIp: String = "—",
    val rxSpeedBytesPerSec: Long = 0L,
    val txSpeedBytesPerSec: Long = 0L,
    val totalSessionRxBytes: Long = 0L,
    val totalSessionTxBytes: Long = 0L,
    val linkDownstreamKbps: Int = 0,
    val linkUpstreamKbps: Int = 0,
    val lastPingMs: Long? = null,
    val pingHost: String = "1.1.1.1"
)

data class DeviceHardwareInfo(
    val manufacturer: String = "",
    val model: String = "",
    val device: String = "",
    val board: String = "",
    val hardware: String = "",
    val socModel: String = "",
    val abis: String = "",
    val androidVersion: String = "",
    val sdkInt: Int = 0,
    val securityPatch: String = "",
    val buildId: String = "",
    val fingerprint: String = "",
    val kernelVersion: String = "",
    val selinuxStatus: String = "Unknown",
    val uptimeMs: Long = 0L,
    val cpuCoresCount: Int = 0,
    val screenResolution: String = "",
    val refreshRateHz: Float = 60f,
    val densityDpi: Int = 0,
    val thermalStatusLabel: String = "Normal",
    val thermalZones: List<ThermalZoneEntry> = emptyList(),
    val availableGovernors: List<String> = emptyList(),
    val cpuLoadPercent: Float = 0f,
    val cores: List<CpuCoreInfo> = emptyList()
)

data class ThermalZoneEntry(
    val name: String,
    val tempCelsius: Float
)

data class SensorReading(
    val name: String,
    val vendor: String,
    val typeName: String,
    val valuesFormatted: String,
    val powerMa: Float
)

// --- NOVEL FEATURE #1: Predictive OOM Horizon ---
data class RamPrediction(
    val sampleCount: Int = 0,
    val burnRateMbPerMin: Float = 0f,       // Positive = losing RAM (pressure growing), Negative = recovering
    val rSquaredConfidence: Float = 0f,     // 0..1 OLS goodness of fit
    val volatilityMb: Float = 0f,           // Rolling standard deviation of available RAM
    val predictedMinutesToLmk: Float? = null,
    val predictedMinutesTo90Pct: Float? = null,
    val currentAvailableMb: Float = 0f,
    val lmkThresholdMb: Float = 0f,
    val statusLabel: String = "Calibrating…",
    val recommendation: String = "Collecting memory telemetry samples for trend analysis."
)

// --- NOVEL FEATURE #3: Memory Snapshot Diff & Leak Detector ---
@Serializable
data class AppRamSnapshotEntry(
    val packageName: String,
    val appName: String,
    val ramPssKb: Long,
    val cacheBytes: Long
)

@Serializable
data class MemorySnapshot(
    val id: String,
    val label: String,
    val timestampMs: Long,
    val totalBytes: Long,
    val availableBytes: Long,
    val usedBytes: Long,
    val swapUsedBytes: Long,
    val batteryPercent: Int,
    val batteryTempC: Float,
    val activeAppsCount: Int,
    val apps: List<AppRamSnapshotEntry>
)

data class AppSnapshotDelta(
    val packageName: String,
    val appName: String,
    val baselineKb: Long,
    val currentKb: Long,
    val deltaKb: Long,
    val cacheDeltaBytes: Long,
    val status: String // "GROWN", "SHRUNK", "NEW", "STOPPED", "STABLE"
)

data class SnapshotDiffReport(
    val baseline: MemorySnapshot,
    val target: MemorySnapshot,
    val elapsedMs: Long,
    val usedRamDeltaBytes: Long,
    val availableRamDeltaBytes: Long,
    val swapDeltaBytes: Long,
    val tempDeltaC: Float,
    val batteryDeltaPct: Int,
    val appDeltas: List<AppSnapshotDelta>
)

data class SuspectedLeak(
    val packageName: String,
    val appName: String,
    val consecutiveGrowthSteps: Int,
    val totalGrowthKb: Long,
    val averageGrowthPerStepKb: Long,
    val latestRamKb: Long,
    val severity: String // "HIGH", "MEDIUM", "WATCH"
)

// --- NOVEL FEATURE #4: Autopilot Rule Matrix ---
@Serializable
data class AutopilotRule(
    val id: String,
    val name: String,
    val description: String,
    val triggerType: String,   // "RAM_HIGH", "TEMP_HIGH", "BATTERY_LOW", "OOM_HORIZON", "CHARGING_IDLE"
    val thresholdValue: Float,
    val unit: String,
    val actionProfile: String, // "GENTLE", "DEEP", "ZERO_LAG", "SNAPSHOT"
    val enabled: Boolean,
    val cooldownMinutes: Int = 15,
    val lastTriggeredMs: Long = 0L,
    val triggerCount: Int = 0
)

@Serializable
data class AutopilotLogEntry(
    val timestampMs: Long,
    val ruleName: String,
    val detail: String,
    val freedMb: Float
)

// --- NOVEL FEATURE #5: PulseScore Benchmark ---
@Serializable
data class BenchmarkResult(
    val id: String,
    val timestampMs: Long,
    val tag: String,
    val compositeScore: Int,
    val memoryBandwidthMbSec: Float,
    val cpuOpsPerSecK: Float,
    val storageWriteMbSec: Float,
    val storageReadMbSec: Float,
    val gcLatencyMs: Float,
    val ramAvailableMbAtRun: Float,
    val tempCAtRun: Float
)

// --- NOVEL FEATURE #6: Zombie Resurrection Tracker ---
@Serializable
data class StoppedAppWatch(
    val packageName: String,
    val appName: String,
    val stoppedAtMs: Long,
    val ramKbAtStop: Long
)

@Serializable
data class ResurrectionRecord(
    val packageName: String,
    val appName: String,
    val totalRestarts: Int,
    val lastRestartMs: Long,
    val fastestRespawnSec: Long,
    val averageRespawnSec: Long
)

// --- Terminal Entry ---
data class TerminalLine(
    val id: Long,
    val command: String,
    val output: String,
    val exitCode: Int,
    val usedRoot: Boolean,
    val durationMs: Long
)

// --- System Health Score ---
data class SystemHealthBreakdown(
    val overallScore: Int,
    val grade: String,
    val ramScore: Int,
    val thermalScore: Int,
    val storageScore: Int,
    val batteryScore: Int,
    val stabilityScore: Int,
    val summary: String
)

// --- System Permissions / Setup Status ---
data class PermissionStatus(
    val hasRoot: Boolean = false,
    val hasUsageStats: Boolean = false,
    val hasOverlay: Boolean = false,
    val hasAccessibility: Boolean = false,
    val hasFullStorage: Boolean = false,
    val hasNotifications: Boolean = false
)

// --- Preferences Snapshot ---
data class UserPreferences(
    val themeMode: ThemeMode = ThemeMode.OBSIDIAN,
    val defaultCleanProfile: CleanProfile = CleanProfile.DEEP,
    val activeSystemProfile: SystemProfileType = SystemProfileType.BALANCED,
    val pollingIntervalMs: Long = 1500L,
    val backgroundGuardEnabled: Boolean = true,
    val preferRootWhenAvailable: Boolean = true,
    val floatingHudEnabled: Boolean = false,
    val whitelistPackages: Set<String> = emptySet(),
    val cleanHistory: List<CleanResultRecord> = emptyList(),
    val snapshots: List<MemorySnapshot> = emptyList(),
    val autopilotRules: List<AutopilotRule> = emptyList(),
    val autopilotLogs: List<AutopilotLogEntry> = emptyList(),
    val benchmarkHistory: List<BenchmarkResult> = emptyList(),
    val watchedStoppedApps: List<StoppedAppWatch> = emptyList(),
    val resurrectionRecords: List<ResurrectionRecord> = emptyList(),
    val totalLifetimeFreedBytes: Long = 0L,
    val totalLifetimeCleans: Int = 0
)

package com.mntgxo.pulsecore.core

import android.app.ActivityManager
import android.content.Context
import com.mntgxo.pulsecore.model.AppProcessInfo
import com.mntgxo.pulsecore.model.CleanProfile
import com.mntgxo.pulsecore.model.CleanResultRecord
import com.mntgxo.pulsecore.model.PrivilegeMode
import com.mntgxo.pulsecore.model.MemoryTelemetry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID

class MemoryTelemetryEngine(
    private val context: Context,
    private val privilegeEngine: PrivilegeEngine
) {
    private val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager

    suspend fun readTelemetry(useRoot: Boolean = false): MemoryTelemetry = withContext(Dispatchers.IO) {
        val amInfo = ActivityManager.MemoryInfo()
        activityManager.getMemoryInfo(amInfo)

        val memMap = parseProcMemInfo(useRoot)
        val total = memMap["MemTotal"]?.takeIf { it > 0L } ?: amInfo.totalMem
        val avail = amInfo.availMem.coerceAtMost(total)
        val used = (total - avail).coerceAtLeast(0L)
        val active = memMap["Active"] ?: (used * 0.58).toLong()
        val cached = (memMap["Cached"] ?: 0L) + (memMap["SReclaimable"] ?: 0L)
        val buffers = memMap["Buffers"] ?: 0L
        val slab = memMap["Slab"] ?: 0L
        val swapTotal = memMap["SwapTotal"] ?: 0L
        val swapFree = memMap["SwapFree"] ?: 0L

        val (zramOrig, zramComp) = readZramStats()
        val swappiness = readSysInt("/proc/sys/vm/swappiness")
        val vfsPressure = readSysInt("/proc/sys/vm/vfs_cache_pressure")

        MemoryTelemetry(
            timestampMs = System.currentTimeMillis(),
            totalBytes = total,
            availableBytes = avail,
            usedBytes = used,
            activeBytes = active,
            cachedBytes = cached,
            buffersBytes = buffers,
            kernelSlabBytes = slab,
            swapTotalBytes = swapTotal,
            swapFreeBytes = swapFree,
            lowMemoryThresholdBytes = amInfo.threshold,
            isLowMemory = amInfo.lowMemory,
            zramCompressedBytes = zramComp,
            zramOriginalBytes = zramOrig,
            swappiness = swappiness,
            vfsCachePressure = vfsPressure,
            memInfoAvailable = memMap.isNotEmpty()
        )
    }

    private suspend fun parseProcMemInfo(useRoot: Boolean): Map<String, Long> {
        val raw = runCatching {
            val file = File("/proc/meminfo")
            if (file.canRead()) file.readText() else null
        }.getOrNull() ?: if (useRoot) {
            privilegeEngine.execCommand("cat /proc/meminfo", asRoot = true, timeoutSeconds = 3)
                .takeIf { it.isSuccess }?.stdout
        } else null

        if (raw.isNullOrBlank()) return emptyMap()

        val result = HashMap<String, Long>(32)
        raw.lineSequence().forEach { line ->
            val colonIdx = line.indexOf(':')
            if (colonIdx <= 0) return@forEach
            val key = line.substring(0, colonIdx).trim()
            val valuePart = line.substring(colonIdx + 1).trim()
            val numberStr = valuePart.takeWhile { it.isDigit() }
            val kb = numberStr.toLongOrNull() ?: return@forEach
            result[key] = kb * 1024L
        }
        return result
    }

    private fun readZramStats(): Pair<Long, Long> {
        val mmStat = runCatching {
            val f = File("/sys/block/zram0/mm_stat")
            if (f.canRead()) f.readText().trim() else null
        }.getOrNull()

        if (!mmStat.isNullOrBlank()) {
            val parts = mmStat.split(Regex("\\s+"))
            if (parts.size >= 2) {
                val orig = parts[0].toLongOrNull() ?: 0L
                val comp = parts[1].toLongOrNull() ?: 0L
                return orig to comp
            }
        }
        val orig = readSysLong("/sys/block/zram0/orig_data_size") ?: 0L
        val comp = readSysLong("/sys/block/zram0/compr_data_size") ?: 0L
        return orig to comp
    }

    private fun readSysInt(path: String): Int? = runCatching {
        val f = File(path)
        if (f.canRead()) f.readText().trim().toIntOrNull() else null
    }.getOrNull()

    private fun readSysLong(path: String): Long? = runCatching {
        val f = File(path)
        if (f.canRead()) f.readText().trim().toLongOrNull() else null
    }.getOrNull()

    /**
     * Executes an honest, real memory clean according to the chosen profile and active privilege mode.
     * Reports real before/after ActivityManager.MemoryInfo available RAM deltas (never fabricated).
     */
    suspend fun cleanRam(
        profile: CleanProfile,
        mode: PrivilegeMode,
        candidateApps: List<AppProcessInfo>,
        whitelist: Set<String>,
        onProgress: (Float, String) -> Unit = { _, _ -> }
    ): CleanResultRecord = withContext(Dispatchers.IO) {
        val startMs = System.currentTimeMillis()
        val before = readTelemetry(useRoot = mode == PrivilegeMode.ROOT)
        val ownPkg = context.packageName

        onProgress(0.10f, "Sampling baseline memory…")

        val targets = candidateApps.filter { app ->
            app.packageName != ownPkg &&
                !whitelist.contains(app.packageName) &&
                app.isEnabled &&
                when (profile) {
                    CleanProfile.GENTLE -> !app.isSystemApp && (app.isRunning || app.ramPssKb > 80_000L)
                    CleanProfile.DEEP -> !app.isSystemApp
                    CleanProfile.ZERO_LAG -> !app.isSystemApp || (app.isRunning && !isCriticalCorePackage(app.packageName))
                }
        }.sortedByDescending { it.ramPssKb }

        val stoppedPackages = mutableListOf<String>()
        var cachesDropped = false
        val noteParts = mutableListOf<String>()

        if (targets.isNotEmpty()) {
            val total = targets.size
            targets.forEachIndexed { index, app ->
                val progress = 0.15f + (index.toFloat() / total.coerceAtLeast(1)) * 0.55f
                if (index % 3 == 0 || total <= 12) {
                    onProgress(progress, "Cleaning ${app.appName}…")
                }

                when {
                    mode == PrivilegeMode.ROOT && profile == CleanProfile.GENTLE -> {
                        val res = privilegeEngine.rootTrimMemory(app.packageName, "MODERATE")
                        if (res.isSuccess) stoppedPackages.add(app.packageName)
                    }
                    mode == PrivilegeMode.ROOT && profile.aggressiveLevel >= 2 -> {
                        val res = privilegeEngine.rootForceStop(app.packageName)
                        if (res.isSuccess) stoppedPackages.add(app.packageName)
                    }
                    else -> {
                        runCatching {
                            activityManager.killBackgroundProcesses(app.packageName)
                            stoppedPackages.add(app.packageName)
                        }
                    }
                }
            }
        }

        // Clean PulseCore's own transient cache
        onProgress(0.75f, "Trimming internal caches…")
        runCatching { context.cacheDir.listFiles()?.forEach { it.deleteRecursively() } }

        if (mode == PrivilegeMode.ROOT) {
            if (profile.aggressiveLevel >= 2) {
                onProgress(0.82f, "Running am kill-all & dropping kernel page cache…")
                privilegeEngine.execCommand("am kill-all", asRoot = true, timeoutSeconds = 6)
                val dropRes = privilegeEngine.rootDropCaches(if (profile == CleanProfile.ZERO_LAG) 3 else 1)
                cachesDropped = dropRes.isSuccess
                if (cachesDropped) noteParts.add("Kernel caches dropped (level ${if (profile == CleanProfile.ZERO_LAG) 3 else 1})")
            }
            if (profile == CleanProfile.ZERO_LAG) {
                onProgress(0.90f, "Compacting memory & trimming system app caches…")
                privilegeEngine.rootCompactMemory()
                privilegeEngine.rootTrimSystemCaches()
                noteParts.add("Memory compaction + pm trim-caches executed")
            }
        } else {
            noteParts.add(
                if (mode == PrivilegeMode.ACCESSIBILITY) {
                    "Standard background kill complete. Use Batch Auto-Stop in Apps tab for full Force-Stop."
                } else {
                    "Android sandbox limits non-root cleanup to background processes. Enable Assistive Auto-Stop or Root for deep force-stop & kernel cache drop."
                }
            )
        }

        // Request JVM GC for our own process and give kernel a short window to settle reclaimed pages
        onProgress(0.94f, "Measuring reclaimed memory…")
        System.gc()
        delay(450L)

        val after = readTelemetry(useRoot = mode == PrivilegeMode.ROOT)
        val deltaBytes = after.availableBytes - before.availableBytes
        val duration = System.currentTimeMillis() - startMs

        onProgress(1f, "Complete")

        CleanResultRecord(
            id = UUID.randomUUID().toString().take(8),
            timestampMs = System.currentTimeMillis(),
            profileName = profile.title,
            privilegeUsed = mode.shortLabel,
            beforeAvailableBytes = before.availableBytes,
            afterAvailableBytes = after.availableBytes,
            freedBytes = deltaBytes.coerceAtLeast(0L),
            appsTargeted = targets.size,
            appsStopped = stoppedPackages.size,
            cachesDropped = cachesDropped,
            durationMs = duration,
            stoppedPackages = stoppedPackages.take(25),
            notes = noteParts.joinToString(" • ")
        )
    }

    private fun isCriticalCorePackage(pkg: String): Boolean {
        val prefixes = listOf(
            "android",
            "com.android.systemui",
            "com.android.phone",
            "com.android.providers.",
            "com.android.settings",
            "com.android.launcher",
            "com.google.android.apps.nexuslauncher",
            "com.sec.android.app.launcher",
            "com.miui.home",
            "com.android.bluetooth",
            "com.android.nfc",
            "com.android.networkstack",
            "com.android.se",
            "com.android.shell"
        )
        return pkg == "android" || prefixes.any { pkg.startsWith(it) }
    }
}

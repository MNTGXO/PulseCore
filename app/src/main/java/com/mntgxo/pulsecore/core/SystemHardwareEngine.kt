package com.mntgxo.pulsecore.core

import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.hardware.Sensor
import android.hardware.SensorManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.TrafficStats
import android.os.BatteryManager
import android.os.Build
import android.os.Environment
import android.os.PowerManager
import android.os.StatFs
import android.os.SystemClock
import android.view.WindowManager
import com.mntgxo.pulsecore.model.BatteryTelemetry
import com.mntgxo.pulsecore.model.CpuCoreInfo
import com.mntgxo.pulsecore.model.DeviceHardwareInfo
import com.mntgxo.pulsecore.model.DuplicateFileGroup
import com.mntgxo.pulsecore.model.NetworkTelemetry
import com.mntgxo.pulsecore.model.StorageFileEntry
import com.mntgxo.pulsecore.model.StorageTelemetry
import com.mntgxo.pulsecore.model.ThermalZoneEntry
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

class SystemHardwareEngine(
    private val context: Context,
    private val privilegeEngine: PrivilegeEngine
) {
    private var prevCpuTotal: Long = 0L
    private var prevCpuIdle: Long = 0L

    private var prevRxBytes: Long = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
    private var prevTxBytes: Long = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
    private var prevNetTimeMs: Long = SystemClock.elapsedRealtime()
    private val sessionStartRx: Long = prevRxBytes
    private val sessionStartTx: Long = prevTxBytes

    fun readBatteryTelemetry(): BatteryTelemetry {
        val intent = runCatching {
            context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        }.getOrNull()

        val bm = context.getSystemService(Context.BATTERY_SERVICE) as? BatteryManager
        val level = intent?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
        val scale = intent?.getIntExtra(BatteryManager.EXTRA_SCALE, 100) ?: 100
        val pct = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else {
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CAPACITY)?.coerceIn(0, 100) ?: 0
        }

        val status = intent?.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN)
            ?: BatteryManager.BATTERY_STATUS_UNKNOWN
        val isCharging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL
        val statusText = when (status) {
            BatteryManager.BATTERY_STATUS_CHARGING -> "Charging"
            BatteryManager.BATTERY_STATUS_DISCHARGING -> "Discharging"
            BatteryManager.BATTERY_STATUS_FULL -> "Full"
            BatteryManager.BATTERY_STATUS_NOT_CHARGING -> "Not Charging"
            else -> "Unknown"
        }

        val plugged = intent?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
        val plugText = when (plugged) {
            BatteryManager.BATTERY_PLUGGED_AC -> "AC Adapter"
            BatteryManager.BATTERY_PLUGGED_USB -> "USB"
            BatteryManager.BATTERY_PLUGGED_WIRELESS -> "Wireless"
            else -> if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                plugged == BatteryManager.BATTERY_PLUGGED_DOCK
            ) "Dock" else "Battery"
        }

        val health = intent?.getIntExtra(BatteryManager.EXTRA_HEALTH, BatteryManager.BATTERY_HEALTH_UNKNOWN)
            ?: BatteryManager.BATTERY_HEALTH_UNKNOWN
        val healthText = when (health) {
            BatteryManager.BATTERY_HEALTH_GOOD -> "Good"
            BatteryManager.BATTERY_HEALTH_OVERHEAT -> "Overheat"
            BatteryManager.BATTERY_HEALTH_DEAD -> "Degraded"
            BatteryManager.BATTERY_HEALTH_OVER_VOLTAGE -> "Over Voltage"
            BatteryManager.BATTERY_HEALTH_COLD -> "Cold"
            else -> "Normal"
        }

        val tempTenths = intent?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, 0) ?: 0
        val tempC = tempTenths / 10f
        val voltageMv = intent?.getIntExtra(BatteryManager.EXTRA_VOLTAGE, 0) ?: 0
        val tech = intent?.getStringExtra(BatteryManager.EXTRA_TECHNOLOGY).orEmpty().ifBlank { "Li-ion" }

        val currentUa = runCatching {
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CURRENT_NOW) ?: 0
        }.getOrDefault(0)
        // Some OEMs report mA instead of uA; normalize sensibly
        val currentMa = if (kotlin.math.abs(currentUa) > 15_000) currentUa / 1000f else currentUa.toFloat()
        val wattage = (kotlin.math.abs(currentMa) * voltageMv) / 1_000_000f

        val cycleCount = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            intent?.getIntExtra(BatteryManager.EXTRA_CYCLE_COUNT, -1)?.takeIf { it >= 0 }
        } else null

        val chargeCounterUah = runCatching {
            bm?.getIntProperty(BatteryManager.BATTERY_PROPERTY_CHARGE_COUNTER) ?: 0
        }.getOrDefault(0)
        val capacityEst = if (chargeCounterUah > 0 && pct > 5) {
            ((chargeCounterUah / 1000.0) / (pct / 100.0)).toLong().takeIf { it in 1000L..15000L }
        } else null

        return BatteryTelemetry(
            levelPercent = pct,
            isCharging = isCharging,
            chargePlugType = plugText,
            statusText = statusText,
            healthText = healthText,
            temperatureC = tempC,
            voltageMv = voltageMv,
            currentMa = currentMa,
            wattageW = wattage,
            technology = tech,
            cycleCount = cycleCount,
            capacityMahEstimate = capacityEst
        )
    }

    suspend fun readHardwareInfo(useRoot: Boolean = false): DeviceHardwareInfo = withContext(Dispatchers.IO) {
        val coreCount = Runtime.getRuntime().availableProcessors().coerceAtLeast(1)
        val cores = (0 until coreCount).map { idx ->
            val base = "/sys/devices/system/cpu/cpu$idx"
            val online = readLongFile("$base/online")?.let { it == 1L } ?: true
            val cur = readLongFile("$base/cpufreq/scaling_cur_freq") ?: 0L
            val min = readLongFile("$base/cpufreq/cpuinfo_min_freq")
                ?: readLongFile("$base/cpufreq/scaling_min_freq") ?: 0L
            val max = readLongFile("$base/cpufreq/cpuinfo_max_freq")
                ?: readLongFile("$base/cpufreq/scaling_max_freq") ?: 0L
            val gov = readTextFile("$base/cpufreq/scaling_governor") ?: "—"
            CpuCoreInfo(idx, cur, min, max, gov, online)
        }

        val cpuLoad = computeCpuLoadPercent(cores)
        val governors = readTextFile("/sys/devices/system/cpu/cpu0/cpufreq/scaling_available_governors")
            ?.split(Regex("\\s+"))
            ?.filter { it.isNotBlank() }
            ?: emptyList()

        val kernel = readTextFile("/proc/version")?.take(140)
            ?: System.getProperty("os.version").orEmpty()

        val selinux = readTextFile("/sys/fs/selinux/enforce")?.let {
            when (it.trim()) {
                "1" -> "Enforcing"
                "0" -> "Permissive"
                else -> it
            }
        } ?: if (useRoot) {
            privilegeEngine.execCommand("getenforce", asRoot = true, timeoutSeconds = 2)
                .takeIf { it.isSuccess }?.stdout?.trim().orEmpty().ifBlank { "Restricted" }
        } else "Restricted"

        val socModel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            Build.SOC_MODEL.takeIf { it.isNotBlank() && it != "unknown" } ?: Build.HARDWARE
        } else Build.HARDWARE

        val dm = context.resources.displayMetrics
        val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
        val refreshRate = runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                context.display?.refreshRate
            } else {
                @Suppress("DEPRECATION")
                wm?.defaultDisplay?.refreshRate
            }
        }.getOrNull() ?: 60f

        val thermalLabel = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val pm = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
            when (pm?.currentThermalStatus) {
                PowerManager.THERMAL_STATUS_NONE -> "Nominal"
                PowerManager.THERMAL_STATUS_LIGHT -> "Warm"
                PowerManager.THERMAL_STATUS_MODERATE -> "Moderate"
                PowerManager.THERMAL_STATUS_SEVERE -> "Severe"
                PowerManager.THERMAL_STATUS_CRITICAL -> "Critical"
                PowerManager.THERMAL_STATUS_EMERGENCY, PowerManager.THERMAL_STATUS_SHUTDOWN -> "Emergency"
                else -> "Nominal"
            }
        } else "Nominal"

        val thermalZones = readThermalZones()

        DeviceHardwareInfo(
            manufacturer = Build.MANUFACTURER.replaceFirstChar { it.uppercase() },
            model = Build.MODEL,
            device = Build.DEVICE,
            board = Build.BOARD,
            hardware = Build.HARDWARE,
            socModel = socModel,
            abis = Build.SUPPORTED_ABIS.joinToString(", "),
            androidVersion = Build.VERSION.RELEASE,
            sdkInt = Build.VERSION.SDK_INT,
            securityPatch = Build.VERSION.SECURITY_PATCH,
            buildId = Build.DISPLAY,
            fingerprint = Build.FINGERPRINT,
            kernelVersion = kernel,
            selinuxStatus = selinux,
            uptimeMs = SystemClock.elapsedRealtime(),
            cpuCoresCount = coreCount,
            screenResolution = "${dm.widthPixels} × ${dm.heightPixels}",
            refreshRateHz = refreshRate,
            densityDpi = dm.densityDpi,
            thermalStatusLabel = thermalLabel,
            thermalZones = thermalZones,
            availableGovernors = governors,
            cpuLoadPercent = cpuLoad,
            cores = cores
        )
    }

    private fun computeCpuLoadPercent(cores: List<CpuCoreInfo>): Float {
        val statLine = readTextFile("/proc/stat")?.lineSequence()?.firstOrNull { it.startsWith("cpu ") }
        if (statLine != null) {
            val nums = statLine.split(Regex("\\s+")).drop(1).mapNotNull { it.toLongOrNull() }
            if (nums.size >= 4) {
                val idle = nums[3] + (nums.getOrNull(4) ?: 0L)
                val total = nums.sum()
                val diffTotal = total - prevCpuTotal
                val diffIdle = idle - prevCpuIdle
                prevCpuTotal = total
                prevCpuIdle = idle
                if (diffTotal > 0L) {
                    return (((diffTotal - diffIdle).toFloat() / diffTotal.toFloat()) * 100f).coerceIn(0f, 100f)
                }
            }
        }
        // Fallback when /proc/stat is blocked by Android 8+ SELinux: average core frequency ratio
        val valid = cores.filter { it.maxFreqKhz > 0L && it.isOnline }
        if (valid.isNotEmpty()) {
            return (valid.map { it.utilizationRatio }.average().toFloat() * 100f).coerceIn(0f, 100f)
        }
        return 0f
    }

    private fun readThermalZones(): List<ThermalZoneEntry> {
        val dir = File("/sys/class/thermal")
        if (!dir.canRead()) return emptyList()
        val list = mutableListOf<ThermalZoneEntry>()
        dir.listFiles { f -> f.name.startsWith("thermal_zone") }?.take(16)?.forEach { zone ->
            val type = readTextFile("${zone.absolutePath}/type") ?: zone.name
            val rawTemp = readLongFile("${zone.absolutePath}/temp") ?: return@forEach
            val celsius = when {
                rawTemp > 1000L -> rawTemp / 1000f
                rawTemp > 150L -> rawTemp / 10f
                else -> rawTemp.toFloat()
            }
            if (celsius in 5f..120f) {
                list.add(ThermalZoneEntry(type, celsius))
            }
        }
        return list.sortedByDescending { it.tempCelsius }.take(8)
    }

    fun readNetworkTelemetry(lastPingMs: Long?): NetworkTelemetry {
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        val activeNet = cm?.activeNetwork
        val caps = activeNet?.let { cm.getNetworkCapabilities(it) }
        val connected = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true
        val transport = when {
            caps == null -> "Offline"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "Wi-Fi"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "Cellular"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "Ethernet"
            caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "VPN"
            else -> "Connected"
        }

        val now = SystemClock.elapsedRealtime()
        val dtSec = ((now - prevNetTimeMs).coerceAtLeast(100L)) / 1000.0
        val curRx = TrafficStats.getTotalRxBytes().coerceAtLeast(0L)
        val curTx = TrafficStats.getTotalTxBytes().coerceAtLeast(0L)
        val rxRate = ((curRx - prevRxBytes).coerceAtLeast(0L) / dtSec).toLong()
        val txRate = ((curTx - prevTxBytes).coerceAtLeast(0L) / dtSec).toLong()
        prevRxBytes = curRx
        prevTxBytes = curTx
        prevNetTimeMs = now

        return NetworkTelemetry(
            isConnected = connected,
            transportType = transport,
            localIp = findLocalIpv4(),
            rxSpeedBytesPerSec = rxRate,
            txSpeedBytesPerSec = txRate,
            totalSessionRxBytes = (curRx - sessionStartRx).coerceAtLeast(0L),
            totalSessionTxBytes = (curTx - sessionStartTx).coerceAtLeast(0L),
            linkDownstreamKbps = caps?.linkDownstreamBandwidthKbps ?: 0,
            linkUpstreamKbps = caps?.linkUpstreamBandwidthKbps ?: 0,
            lastPingMs = lastPingMs
        )
    }

    suspend fun measureTcpLatency(host: String = "1.1.1.1", port: Int = 443): Long? = withContext(Dispatchers.IO) {
        runCatching {
            val start = SystemClock.elapsedRealtime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(host, port), 2500)
            }
            SystemClock.elapsedRealtime() - start
        }.getOrNull()
    }

    private fun findLocalIpv4(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return@runCatching "—"
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        return@runCatching addr.hostAddress ?: "—"
                    }
                }
            }
            "—"
        }.getOrDefault("—")
    }

    fun readBasicStorageStats(totalAppCacheBytes: Long): StorageTelemetry {
        val stat = StatFs(Environment.getDataDirectory().path)
        val total = stat.totalBytes
        val free = stat.availableBytes
        val used = (total - free).coerceAtLeast(0L)
        return StorageTelemetry(
            totalBytes = total,
            usedBytes = used,
            freeBytes = free,
            appCacheBytes = totalAppCacheBytes,
            hasFullStorageAccess = privilegeEngine.hasFullStoragePermission()
        )
    }

    suspend fun deepScanStorage(totalAppCacheBytes: Long): StorageTelemetry = withContext(Dispatchers.IO) {
        val base = readBasicStorageStats(totalAppCacheBytes)
        val hasAccess = privilegeEngine.hasFullStoragePermission()
        val rootDir = Environment.getExternalStorageDirectory()

        if (!hasAccess || !rootDir.canRead()) {
            return@withContext base.copy(hasFullStorageAccess = false, isScanning = false)
        }

        val tempExts = setOf("tmp", "temp", "log", "bak", "cache", "chk", "dmp", "old")
        var tempCount = 0
        var tempBytes = 0L
        var apkCount = 0
        var apkBytes = 0L
        var emptyFolders = 0
        val largeFiles = mutableListOf<StorageFileEntry>()
        val dupMap = HashMap<String, MutableList<File>>()
        val largeThreshold = 25L * 1024 * 1024

        var visited = 0
        val maxVisit = 25_000

        fun walk(dir: File, depth: Int) {
            if (depth > 8 || visited >= maxVisit) return
            val name = dir.name
            if (name == "Android" && depth == 1) return // Avoid restricted Android/data on API 30+
            val children = dir.listFiles() ?: return
            if (children.isEmpty() && depth >= 1) {
                emptyFolders++
                return
            }
            for (child in children) {
                if (visited >= maxVisit) return
                visited++
                if (child.isDirectory) {
                    walk(child, depth + 1)
                } else if (child.isFile) {
                    val size = child.length()
                    val ext = child.extension.lowercase()
                    if (ext in tempExts) {
                        tempCount++
                        tempBytes += size
                    }
                    if (ext == "apk" || ext == "apks" || ext == "xapk") {
                        apkCount++
                        apkBytes += size
                    }
                    if (size >= largeThreshold) {
                        largeFiles.add(
                            StorageFileEntry(
                                name = child.name,
                                path = child.absolutePath,
                                sizeBytes = size,
                                category = categorizeExt(ext),
                                lastModifiedMs = child.lastModified()
                            )
                        )
                    }
                    if (size >= 512 * 1024) {
                        val sig = "${child.name.lowercase()}:$size"
                        dupMap.getOrPut(sig) { mutableListOf() }.add(child)
                    }
                }
            }
        }

        runCatching { walk(rootDir, 0) }

        val duplicates = dupMap.entries
            .filter { it.value.size >= 2 }
            .map { (sig, files) ->
                DuplicateFileGroup(
                    signature = sig,
                    fileName = files.first().name,
                    sizeBytes = files.first().length(),
                    paths = files.map { it.absolutePath }
                )
            }
            .sortedByDescending { it.sizeBytes * it.paths.size }
            .take(25)

        base.copy(
            tempFilesCount = tempCount,
            tempFilesBytes = tempBytes,
            apkFilesCount = apkCount,
            apkFilesBytes = apkBytes,
            emptyFoldersCount = emptyFolders,
            largeFiles = largeFiles.sortedByDescending { it.sizeBytes }.take(30),
            duplicateGroups = duplicates,
            hasFullStorageAccess = true,
            isScanning = false
        )
    }

    suspend fun cleanTempJunkFiles(deleteEmptyFolders: Boolean = true): Pair<Int, Long> = withContext(Dispatchers.IO) {
        if (!privilegeEngine.hasFullStoragePermission()) return@withContext 0 to 0L
        val rootDir = Environment.getExternalStorageDirectory()
        val tempExts = setOf("tmp", "temp", "log", "bak", "chk", "dmp")
        var deletedCount = 0
        var freedBytes = 0L

        fun walk(dir: File, depth: Int) {
            if (depth > 8) return
            if (dir.name == "Android" && depth == 1) return
            val children = dir.listFiles() ?: return
            for (child in children) {
                if (child.isDirectory) {
                    walk(child, depth + 1)
                    if (deleteEmptyFolders && child.listFiles()?.isEmpty() == true) {
                        if (child.delete()) deletedCount++
                    }
                } else if (child.isFile && child.extension.lowercase() in tempExts) {
                    val sz = child.length()
                    if (child.delete()) {
                        deletedCount++
                        freedBytes += sz
                    }
                }
            }
        }
        runCatching { walk(rootDir, 0) }
        deletedCount to freedBytes
    }

    fun getAvailableSensors(): List<Sensor> {
        val sm = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager ?: return emptyList()
        val targetTypes = listOf(
            Sensor.TYPE_ACCELEROMETER,
            Sensor.TYPE_GYROSCOPE,
            Sensor.TYPE_MAGNETIC_FIELD,
            Sensor.TYPE_LIGHT,
            Sensor.TYPE_PROXIMITY,
            Sensor.TYPE_PRESSURE,
            Sensor.TYPE_AMBIENT_TEMPERATURE,
            Sensor.TYPE_STEP_COUNTER
        )
        return targetTypes.mapNotNull { sm.getDefaultSensor(it) }
    }

    private fun categorizeExt(ext: String): String = when (ext) {
        "mp4", "mkv", "mov", "avi", "webm" -> "Video"
        "zip", "rar", "7z", "tar", "gz" -> "Archive"
        "apk", "xapk", "apks" -> "APK"
        "mp3", "flac", "wav", "m4a", "ogg" -> "Audio"
        "jpg", "jpeg", "png", "webp", "raw", "dng" -> "Image"
        "pdf", "iso", "bin", "img" -> "Data"
        else -> "Other"
    }

    private fun readTextFile(path: String): String? = runCatching {
        val f = File(path)
        if (f.canRead()) f.readText().trim() else null
    }.getOrNull()

    private fun readLongFile(path: String): Long? = readTextFile(path)?.toLongOrNull()
}

package com.mntgxo.pulsecore.core

import android.Manifest
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.AppOpsManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import android.os.Process
import android.provider.Settings
import android.view.accessibility.AccessibilityManager
import androidx.core.content.ContextCompat
import com.mntgxo.pulsecore.model.PermissionStatus
import com.mntgxo.pulsecore.model.PrivilegeMode
import com.mntgxo.pulsecore.service.AutoStopAccessibilityService
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.concurrent.TimeUnit

data class ShellResult(
    val stdout: String,
    val stderr: String,
    val exitCode: Int,
    val durationMs: Long,
    val usedRoot: Boolean
) {
    val isSuccess: Boolean get() = exitCode == 0
    val combinedOutput: String
        get() = buildString {
            if (stdout.isNotBlank()) append(stdout.trimEnd())
            if (stderr.isNotBlank()) {
                if (isNotEmpty()) append("\n")
                append(stderr.trimEnd())
            }
            if (isEmpty()) append("(no output, exit=$exitCode)")
        }
}

class PrivilegeEngine(private val context: Context) {

    private val validPackageRegex = Regex("^[a-zA-Z0-9._]{2,180}$")
    private val validGovernorRegex = Regex("^[a-zA-Z0-9_-]{2,40}$")
    private val blockedDestructivePatterns = listOf(
        Regex("\\brm\\s+-[a-zA-Z]*r[a-zA-Z]*f?\\s+/($|\\s|system|data|vendor|boot|dev)", RegexOption.IGNORE_CASE),
        Regex("\\bdd\\s+.*of=/dev/block/", RegexOption.IGNORE_CASE),
        Regex("\\bmkfs\\b", RegexOption.IGNORE_CASE),
        Regex("\\bformat\\b.*userdata", RegexOption.IGNORE_CASE),
        Regex(":\\(\\)\\{\\s*:\\|:\\&\\s*\\};:")
    )

    @Volatile
    private var cachedRootStatus: Boolean? = null

    fun isValidPackageName(pkg: String): Boolean = validPackageRegex.matches(pkg)

    fun isValidGovernor(gov: String): Boolean = validGovernorRegex.matches(gov)

    fun isCommandPotentiallyDestructive(command: String): Boolean =
        blockedDestructivePatterns.any { it.containsMatchIn(command) }

    fun hasSuBinaryOnPath(): Boolean {
        val paths = listOf(
            "/system/bin/su",
            "/system/xbin/su",
            "/sbin/su",
            "/su/bin/su",
            "/vendor/bin/su",
            "/data/adb/magisk/magisk",
            "/data/adb/ksu/bin/su",
            "/data/adb/ap/bin/su"
        )
        return paths.any { runCatching { File(it).exists() }.getOrDefault(false) }
    }

    suspend fun detectRootAccess(forceRefresh: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        if (!forceRefresh) {
            cachedRootStatus?.let { return@withContext it }
        }
        val granted = runCatching {
            val res = execCommand("id", asRoot = true, timeoutSeconds = 4)
            res.isSuccess && res.stdout.contains("uid=0")
        }.getOrDefault(false)
        cachedRootStatus = granted
        granted
    }

    fun hasUsageStatsPermission(): Boolean {
        val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as? AppOpsManager ?: return false
        val mode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            appOps.unsafeCheckOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        } else {
            @Suppress("DEPRECATION")
            appOps.checkOpNoThrow(
                AppOpsManager.OPSTR_GET_USAGE_STATS,
                Process.myUid(),
                context.packageName
            )
        }
        return mode == AppOpsManager.MODE_ALLOWED
    }

    fun hasOverlayPermission(): Boolean = Settings.canDrawOverlays(context)

    fun hasAccessibilityEnabled(): Boolean {
        val am = context.getSystemService(Context.ACCESSIBILITY_SERVICE) as? AccessibilityManager ?: return false
        val enabledServices = am.getEnabledAccessibilityServiceList(AccessibilityServiceInfo.FEEDBACK_ALL_MASK)
        val expectedPkg = context.packageName
        val expectedClass = AutoStopAccessibilityService::class.java.name
        return enabledServices.any { info ->
            val serviceInfo = info.resolveInfo?.serviceInfo
            serviceInfo?.packageName == expectedPkg && serviceInfo.name == expectedClass
        }
    }

    fun hasFullStoragePermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager()
        } else {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.READ_EXTERNAL_STORAGE
            ) == PackageManager.PERMISSION_GRANTED
        }
    }

    fun hasNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else true
    }

    suspend fun getPermissionStatus(forceRootCheck: Boolean = false): PermissionStatus {
        return PermissionStatus(
            hasRoot = detectRootAccess(forceRefresh = forceRootCheck),
            hasUsageStats = hasUsageStatsPermission(),
            hasOverlay = hasOverlayPermission(),
            hasAccessibility = hasAccessibilityEnabled(),
            hasFullStorage = hasFullStoragePermission(),
            hasNotifications = hasNotificationPermission()
        )
    }

    fun resolveActiveMode(status: PermissionStatus, preferRoot: Boolean): PrivilegeMode = when {
        status.hasRoot && preferRoot -> PrivilegeMode.ROOT
        status.hasAccessibility -> PrivilegeMode.ACCESSIBILITY
        else -> PrivilegeMode.STANDARD
    }

    suspend fun execCommand(
        command: String,
        asRoot: Boolean = false,
        timeoutSeconds: Long = 10,
        maxOutputChars: Int = 16_000
    ): ShellResult = withContext(Dispatchers.IO) {
        val start = System.currentTimeMillis()
        if (isCommandPotentiallyDestructive(command)) {
            return@withContext ShellResult(
                stdout = "",
                stderr = "Blocked by PulseCore safety guard: destructive partition/filesystem command.",
                exitCode = 126,
                durationMs = 0L,
                usedRoot = asRoot
            )
        }

        val shellBinary = if (asRoot) "su" else "sh"
        var process: java.lang.Process? = null
        try {
            process = ProcessBuilder(shellBinary, "-c", command).start()
            val finished = process.waitFor(timeoutSeconds, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return@withContext ShellResult(
                    stdout = "",
                    stderr = "Command timed out after ${timeoutSeconds}s.",
                    exitCode = 124,
                    durationMs = System.currentTimeMillis() - start,
                    usedRoot = asRoot
                )
            }
            val out = process.inputStream.bufferedReader().use { it.readText() }.take(maxOutputChars)
            val err = process.errorStream.bufferedReader().use { it.readText() }.take(maxOutputChars)
            ShellResult(
                stdout = out,
                stderr = err,
                exitCode = process.exitValue(),
                durationMs = System.currentTimeMillis() - start,
                usedRoot = asRoot
            )
        } catch (t: Throwable) {
            ShellResult(
                stdout = "",
                stderr = t.message ?: "Failed to execute via $shellBinary",
                exitCode = 127,
                durationMs = System.currentTimeMillis() - start,
                usedRoot = asRoot
            )
        } finally {
            runCatching { process?.destroy() }
        }
    }

    // --- Safe root helper commands ---
    suspend fun rootForceStop(packageName: String): ShellResult {
        if (!isValidPackageName(packageName)) {
            return ShellResult("", "Invalid package name", 1, 0, true)
        }
        return execCommand("am force-stop $packageName", asRoot = true, timeoutSeconds = 5)
    }

    suspend fun rootTrimMemory(packageName: String, level: String = "COMPLETE"): ShellResult {
        if (!isValidPackageName(packageName)) {
            return ShellResult("", "Invalid package name", 1, 0, true)
        }
        val safeLevel = if (level in setOf("COMPLETE", "MODERATE", "BACKGROUND", "RUNNING_CRITICAL")) level else "COMPLETE"
        return execCommand("am send-trim-memory $packageName $safeLevel", asRoot = true, timeoutSeconds = 5)
    }

    suspend fun rootSetAppEnabled(packageName: String, enabled: Boolean): ShellResult {
        if (!isValidPackageName(packageName)) {
            return ShellResult("", "Invalid package name", 1, 0, true)
        }
        val cmd = if (enabled) "pm enable $packageName" else "pm disable-user --user 0 $packageName"
        return execCommand(cmd, asRoot = true, timeoutSeconds = 6)
    }

    suspend fun rootDropCaches(level: Int = 3): ShellResult {
        val safeLevel = level.coerceIn(1, 3)
        return execCommand("sync && echo $safeLevel > /proc/sys/vm/drop_caches", asRoot = true, timeoutSeconds = 8)
    }

    suspend fun rootCompactMemory(): ShellResult =
        execCommand("if [ -w /proc/sys/vm/compact_memory ]; then echo 1 > /proc/sys/vm/compact_memory; fi", asRoot = true, timeoutSeconds = 8)

    suspend fun rootTrimSystemCaches(): ShellResult =
        execCommand("pm trim-caches 999999999999", asRoot = true, timeoutSeconds = 12)

    suspend fun rootSetSwappiness(value: Int): ShellResult {
        val v = value.coerceIn(0, 100)
        return execCommand("echo $v > /proc/sys/vm/swappiness", asRoot = true, timeoutSeconds = 4)
    }

    suspend fun rootSetAnimationScale(scale: Float): ShellResult {
        val s = "%.2f".format(java.util.Locale.US, scale.coerceIn(0f, 2f))
        val cmd = "settings put global window_animation_scale $s && " +
            "settings put global transition_animation_scale $s && " +
            "settings put global animator_duration_scale $s"
        return execCommand(cmd, asRoot = true, timeoutSeconds = 5)
    }

    suspend fun rootSetCpuGovernor(governor: String): ShellResult {
        if (!isValidGovernor(governor)) {
            return ShellResult("", "Invalid governor name", 1, 0, true)
        }
        val cmd = "for f in /sys/devices/system/cpu/cpu*/cpufreq/scaling_governor; do " +
            "[ -w \"\$f\" ] && echo $governor > \"\$f\"; done"
        return execCommand(cmd, asRoot = true, timeoutSeconds = 6)
    }

    suspend fun rootForceDoze(enable: Boolean): ShellResult {
        val cmd = if (enable) "dumpsys deviceidle force-idle" else "dumpsys deviceidle unforce"
        return execCommand(cmd, asRoot = true, timeoutSeconds = 6)
    }

    // --- ADB command generators for non-root users ---
    fun buildAdbForceStopCommand(packageName: String): String =
        "adb shell am force-stop $packageName"

    fun buildAdbRestrictBackgroundCommand(packageName: String): String =
        "adb shell cmd appops set $packageName RUN_IN_BACKGROUND ignore && adb shell cmd appops set $packageName RUN_ANY_IN_BACKGROUND ignore"

    fun buildAdbAnimationScaleCommand(scale: Float): String {
        val s = "%.1f".format(java.util.Locale.US, scale.coerceIn(0f, 2f))
        return "adb shell settings put global window_animation_scale $s && adb shell settings put global transition_animation_scale $s && adb shell settings put global animator_duration_scale $s"
    }

    fun buildAdbTrimCachesCommand(): String =
        "adb shell pm trim-caches 999999999999 && adb shell am kill-all"

    fun buildAdbGrantUsageStatsCommand(): String =
        "adb shell appops set ${context.packageName} android:get_usage_stats allow"
}

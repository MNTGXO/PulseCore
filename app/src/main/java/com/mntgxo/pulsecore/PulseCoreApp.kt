package com.mntgxo.pulsecore

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.mntgxo.pulsecore.core.AppProcessManager
import com.mntgxo.pulsecore.core.BenchmarkEngine
import com.mntgxo.pulsecore.core.MemoryTelemetryEngine
import com.mntgxo.pulsecore.core.PredictiveRamEngine
import com.mntgxo.pulsecore.core.PrivilegeEngine
import com.mntgxo.pulsecore.core.SystemHardwareEngine
import com.mntgxo.pulsecore.data.PreferencesRepository
import com.mntgxo.pulsecore.service.AutopilotWorker
import java.util.concurrent.TimeUnit

class PulseCoreApp : Application() {

    lateinit var preferencesRepository: PreferencesRepository
        private set
    lateinit var privilegeEngine: PrivilegeEngine
        private set
    lateinit var memoryEngine: MemoryTelemetryEngine
        private set
    lateinit var appProcessManager: AppProcessManager
        private set
    lateinit var hardwareEngine: SystemHardwareEngine
        private set
    lateinit var predictiveRamEngine: PredictiveRamEngine
        private set
    lateinit var benchmarkEngine: BenchmarkEngine
        private set

    override fun onCreate() {
        super.onCreate()
        instance = this
        preferencesRepository = PreferencesRepository(this)
        privilegeEngine = PrivilegeEngine(this)
        memoryEngine = MemoryTelemetryEngine(this, privilegeEngine)
        appProcessManager = AppProcessManager(this, privilegeEngine)
        hardwareEngine = SystemHardwareEngine(this, privilegeEngine)
        predictiveRamEngine = PredictiveRamEngine(maxSamples = 90)
        benchmarkEngine = BenchmarkEngine(this)

        createNotificationChannels()
        scheduleAutopilotWorker(enabled = true)
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager ?: return

        val hudChannel = NotificationChannel(
            CHANNEL_HUD,
            "Live Telemetry HUD",
            NotificationManager.IMPORTANCE_LOW
        ).apply {
            description = "Keeps the draggable RAM & thermal overlay HUD active"
            setShowBadge(false)
        }

        val guardChannel = NotificationChannel(
            CHANNEL_AUTOPILOT,
            "Autopilot & RAM Guard",
            NotificationManager.IMPORTANCE_DEFAULT
        ).apply {
            description = "Reports automated RAM purges, thermal guards, and clean results"
        }

        nm.createNotificationChannel(hudChannel)
        nm.createNotificationChannel(guardChannel)
    }

    fun scheduleAutopilotWorker(enabled: Boolean) {
        val wm = WorkManager.getInstance(this)
        if (!enabled) {
            wm.cancelUniqueWork(WORK_AUTOPILOT)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutopilotWorker>(15, TimeUnit.MINUTES).build()
        wm.enqueueUniquePeriodicWork(
            WORK_AUTOPILOT,
            ExistingPeriodicWorkPolicy.KEEP,
            request
        )
    }

    companion object {
        const val CHANNEL_HUD = "pulsecore_hud_channel"
        const val CHANNEL_AUTOPILOT = "pulsecore_autopilot_channel"
        const val WORK_AUTOPILOT = "pulsecore_autopilot_guard"

        @Volatile
        lateinit var instance: PulseCoreApp
            private set
    }
}

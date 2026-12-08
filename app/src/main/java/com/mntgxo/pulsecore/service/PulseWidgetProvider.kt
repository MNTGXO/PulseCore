package com.mntgxo.pulsecore.service

import android.app.ActivityManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.widget.RemoteViews
import com.mntgxo.pulsecore.MainActivity
import com.mntgxo.pulsecore.PulseCoreApp
import com.mntgxo.pulsecore.R
import com.mntgxo.pulsecore.core.ReportExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class PulseWidgetProvider : AppWidgetProvider() {

    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        updateAllWidgets(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_CLEAN -> {
                val pendingResult = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        val app = context.applicationContext as? PulseCoreApp ?: return@launch
                        val prefs = app.preferencesRepository.getSnapshot()
                        val perms = app.privilegeEngine.getPermissionStatus()
                        val mode = app.privilegeEngine.resolveActiveMode(perms, prefs.preferRootWhenAvailable)
                        val apps = app.appProcessManager.loadAppsAndProcesses(
                            whitelist = prefs.whitelistPackages,
                            useRoot = perms.hasRoot && prefs.preferRootWhenAvailable,
                            hasUsageStats = perms.hasUsageStats
                        )
                        val rec = app.memoryEngine.cleanRam(prefs.defaultCleanProfile, mode, apps, prefs.whitelistPackages)
                        app.preferencesRepository.recordCleanResult(rec)
                        updateAllWidgets(
                            context,
                            statusLabel = "+${ReportExporter.formatBytes(rec.freedBytes)}"
                        )
                    } finally {
                        pendingResult.finish()
                    }
                }
            }
            ACTION_REFRESH -> updateAllWidgets(context)
        }
    }

    companion object {
        const val ACTION_CLEAN = "com.mntgxo.pulsecore.ACTION_WIDGET_CLEAN"
        const val ACTION_REFRESH = "com.mntgxo.pulsecore.ACTION_WIDGET_REFRESH"

        fun updateAllWidgets(context: Context, statusLabel: String = "BOOST") {
            val mgr = AppWidgetManager.getInstance(context)
            val ids = mgr.getAppWidgetIds(ComponentName(context, PulseWidgetProvider::class.java))
            if (ids.isEmpty()) return

            val am = context.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
            val info = ActivityManager.MemoryInfo()
            am.getMemoryInfo(info)
            val used = (info.totalMem - info.availMem).coerceAtLeast(0L)
            val pct = if (info.totalMem > 0L) ((used * 100L) / info.totalMem).toInt().coerceIn(0, 100) else 0

            val openIntent = PendingIntent.getActivity(
                context,
                0,
                Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val cleanIntent = PendingIntent.getBroadcast(
                context,
                1,
                Intent(context, PulseWidgetProvider::class.java).apply { action = ACTION_CLEAN },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            for (id in ids) {
                val views = RemoteViews(context.packageName, R.layout.widget_pulsecore).apply {
                    setTextViewText(R.id.widget_ram_percent, "$pct%")
                    setTextViewText(
                        R.id.widget_ram_detail,
                        "${ReportExporter.formatBytes(info.availMem)} free / ${ReportExporter.formatBytes(info.totalMem)}"
                    )
                    setTextViewText(R.id.widget_status, statusLabel)
                    setProgressBar(R.id.widget_ram_bar, 100, pct, false)
                    setOnClickPendingIntent(R.id.widget_root, openIntent)
                    setOnClickPendingIntent(R.id.widget_btn_clean, cleanIntent)
                }
                mgr.updateAppWidget(id, views)
            }
        }
    }
}

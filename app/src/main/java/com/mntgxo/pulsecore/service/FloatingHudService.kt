package com.mntgxo.pulsecore.service

import android.annotation.SuppressLint
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.core.app.NotificationCompat
import com.mntgxo.pulsecore.MainActivity
import com.mntgxo.pulsecore.PulseCoreApp
import com.mntgxo.pulsecore.R
import com.mntgxo.pulsecore.core.ReportExporter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs

/**
 * Draggable ultra-compact floating Telemetry HUD overlay showing live RAM %,
 * battery temperature, network speed, and a 1-tap instant Boost button.
 */
class FloatingHudService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var windowManager: WindowManager? = null
    private var hudView: View? = null
    private var ramText: TextView? = null
    private var metaText: TextView? = null
    private var boostBtn: TextView? = null
    private var pollJob: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIF_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(NOTIF_ID, notification)
        }

        if (hudView == null) {
            attachOverlay()
            startTelemetryLoop()
        }
        isRunning = true
        return START_STICKY
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun attachOverlay() {
        windowManager = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        val density = resources.displayMetrics.density
        fun dp(v: Int): Int = (v * density).toInt()

        val rootBg = GradientDrawable().apply {
            setColor(Color.parseColor("#E60B111C"))
            cornerRadius = dp(18).toFloat()
            setStroke(dp(1), Color.parseColor("#6600E5FF"))
        }

        val btnBg = GradientDrawable().apply {
            setColor(Color.parseColor("#3300E5FF"))
            cornerRadius = dp(12).toFloat()
            setStroke(dp(1), Color.parseColor("#00E5FF"))
        }

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rootBg
            setPadding(dp(12), dp(7), dp(8), dp(7))
            elevation = dp(8).toFloat()
        }

        val infoCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(0, 0, dp(10), 0)
        }

        val tvRam = TextView(this).apply {
            text = "RAM --%"
            textSize = 12f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
            setTextColor(Color.parseColor("#00E5FF"))
        }

        val tvMeta = TextView(this).apply {
            text = "--°C • 0 KB/s"
            textSize = 9.5f
            typeface = Typeface.MONOSPACE
            setTextColor(Color.parseColor("#B5C4D8"))
        }

        infoCol.addView(tvRam)
        infoCol.addView(tvMeta)

        val tvBoost = TextView(this).apply {
            text = "⚡"
            textSize = 13f
            gravity = Gravity.CENTER
            background = btnBg
            setTextColor(Color.parseColor("#00E5FF"))
            setPadding(dp(9), dp(4), dp(9), dp(4))
            setOnClickListener { triggerQuickClean() }
        }

        container.addView(infoCol)
        container.addView(tvBoost)

        val params = WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            x = dp(16)
            y = dp(110)
        }

        var initialX = 0
        var initialY = 0
        var initialTouchX = 0f
        var initialTouchY = 0f
        var moved = false

        infoCol.setOnTouchListener { _, event ->
            when (event.action) {
                MotionEvent.ACTION_DOWN -> {
                    initialX = params.x
                    initialY = params.y
                    initialTouchX = event.rawX
                    initialTouchY = event.rawY
                    moved = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = (event.rawX - initialTouchX).toInt()
                    val dy = (event.rawY - initialTouchY).toInt()
                    if (abs(dx) > 6 || abs(dy) > 6) moved = true
                    params.x = initialX + dx
                    params.y = initialY + dy
                    runCatching { windowManager?.updateViewLayout(container, params) }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!moved) {
                        val openIntent = Intent(this, MainActivity::class.java).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                        }
                        startActivity(openIntent)
                    }
                    true
                }
                else -> false
            }
        }

        ramText = tvRam
        metaText = tvMeta
        boostBtn = tvBoost
        hudView = container
        runCatching { windowManager?.addView(container, params) }
    }

    private fun startTelemetryLoop() {
        pollJob?.cancel()
        pollJob = scope.launch {
            val app = applicationContext as PulseCoreApp
            while (isActive) {
                val (mem, bat, net) = withContext(Dispatchers.IO) {
                    val m = app.memoryEngine.readTelemetry()
                    val b = app.hardwareEngine.readBatteryTelemetry()
                    val n = app.hardwareEngine.readNetworkTelemetry(null)
                    Triple(m, b, n)
                }
                val pct = (mem.usedPercent * 100f).toInt()
                val colorHex = when {
                    pct >= 86 -> "#FF3D5A"
                    pct >= 74 -> "#FFB300"
                    else -> "#00E5FF"
                }
                ramText?.text = "RAM $pct% • ${ReportExporter.formatBytes(mem.availableBytes)}"
                ramText?.setTextColor(Color.parseColor(colorHex))
                metaText?.text = "${"%.1f".format(bat.temperatureC)}°C • ↓${ReportExporter.formatSpeed(net.rxSpeedBytesPerSec)}"
                delay(1500L)
            }
        }
    }

    private fun triggerQuickClean() {
        boostBtn?.isEnabled = false
        boostBtn?.text = "…"
        scope.launch {
            val app = applicationContext as PulseCoreApp
            val record = withContext(Dispatchers.IO) {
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
                rec
            }
            boostBtn?.text = "✓"
            Toast.makeText(
                applicationContext,
                "PulseCore HUD: +${ReportExporter.formatBytes(record.freedBytes)} freed",
                Toast.LENGTH_SHORT
            ).show()
            delay(1200L)
            boostBtn?.text = "⚡"
            boostBtn?.isEnabled = true
        }
    }

    private fun buildNotification(): Notification {
        val openPending = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val stopPending = PendingIntent.getService(
            this,
            1,
            Intent(this, FloatingHudService::class.java).apply { action = ACTION_STOP },
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, PulseCoreApp.CHANNEL_HUD)
            .setSmallIcon(R.drawable.ic_tile_boost)
            .setContentTitle("PulseCore Live HUD Active")
            .setContentText("Monitoring RAM, temperature & network throughput")
            .setOngoing(true)
            .setContentIntent(openPending)
            .addAction(R.drawable.ic_tile_boost, "Close HUD", stopPending)
            .build()
    }

    override fun onDestroy() {
        super.onDestroy()
        isRunning = false
        pollJob?.cancel()
        hudView?.let { runCatching { windowManager?.removeView(it) } }
        hudView = null
        scope.launch(Dispatchers.IO) {
            (applicationContext as? PulseCoreApp)?.preferencesRepository?.setFloatingHudEnabled(false)
        }
        scope.cancel()
    }

    companion object {
        private const val NOTIF_ID = 4091
        const val ACTION_STOP = "com.mntgxo.pulsecore.STOP_HUD"

        @Volatile
        var isRunning: Boolean = false
            private set

        fun start(context: Context) {
            val intent = Intent(context, FloatingHudService::class.java)
            context.startForegroundService(intent)
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FloatingHudService::class.java))
        }
    }
}

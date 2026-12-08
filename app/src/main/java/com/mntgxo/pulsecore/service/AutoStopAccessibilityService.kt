package com.mntgxo.pulsecore.service

import android.accessibilityservice.AccessibilityService
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class AutoStopQueueState(
    val isRunning: Boolean = false,
    val currentPackage: String? = null,
    val completedCount: Int = 0,
    val totalCount: Int = 0
)

/**
 * Optional, user-activated non-root Accessibility assistant that automates tapping
 * Android's system "Force stop" + confirmation button ONLY when the user explicitly
 * launches a batch force-stop queue from PulseCore.
 */
class AutoStopAccessibilityService : AccessibilityService() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private var stage: Stage = Stage.IDLE
    private var lastActionMs: Long = 0L

    private enum class Stage { IDLE, WAIT_FORCE_STOP_BUTTON, WAIT_CONFIRM_DIALOG }

    private val timeoutRunnable = Runnable {
        if (queueState.value.isRunning) {
            advanceToNext(skipped = true)
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        activeInstance = this
    }

    override fun onDestroy() {
        super.onDestroy()
        if (activeInstance === this) activeInstance = null
        mainHandler.removeCallbacksAndMessages(null)
        cancelQueue()
    }

    override fun onInterrupt() {
        cancelQueue()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        if (!queueState.value.isRunning || stage == Stage.IDLE) return
        val now = System.currentTimeMillis()
        if (now - lastActionMs < 260L) return

        val root = rootInActiveWindow ?: return
        when (stage) {
            Stage.WAIT_FORCE_STOP_BUTTON -> {
                val forceBtn = findClickableForceStop(root)
                if (forceBtn != null) {
                    if (!forceBtn.isEnabled) {
                        // Already stopped!
                        advanceToNext(skipped = false)
                    } else {
                        lastActionMs = now
                        stage = Stage.WAIT_CONFIRM_DIALOG
                        forceBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                        scheduleTimeout(3200L)
                    }
                }
            }
            Stage.WAIT_CONFIRM_DIALOG -> {
                val confirmBtn = findConfirmButton(root)
                if (confirmBtn != null && confirmBtn.isEnabled) {
                    lastActionMs = now
                    confirmBtn.performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    mainHandler.postDelayed({ advanceToNext(skipped = false) }, 380L)
                }
            }
            Stage.IDLE -> Unit
        }
    }

    private fun findClickableForceStop(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val resourceIds = listOf(
            "com.android.settings:id/right_button",
            "com.android.settings:id/force_stop_button",
            "com.android.settings:id/button2",
            "com.android.settings:id/button3",
            "com.miui.securitycenter:id/am_force_stop"
        )
        for (id in resourceIds) {
            val nodes = root.findAccessibilityNodeInfosByViewId(id)
            val candidate = nodes?.firstOrNull { node ->
                val txt = (node.text?.toString() ?: node.contentDescription?.toString() ?: "").lowercase()
                txt.contains("force") || txt.contains("stop") || txt.contains("end")
            }
            if (candidate != null) return resolveClickable(candidate)
        }

        val labels = listOf("Force stop", "FORCE STOP", "Force Stop", "Stop app")
        for (label in labels) {
            val nodes = root.findAccessibilityNodeInfosByText(label)
            val match = nodes?.firstOrNull()
            if (match != null) return resolveClickable(match)
        }
        return null
    }

    private fun findConfirmButton(root: AccessibilityNodeInfo): AccessibilityNodeInfo? {
        val okNodes = root.findAccessibilityNodeInfosByViewId("android:id/button1")
        if (!okNodes.isNullOrEmpty()) return resolveClickable(okNodes.first())

        val labels = listOf("OK", "Force stop", "Stop", "Confirm")
        for (label in labels) {
            val nodes = root.findAccessibilityNodeInfosByText(label)
            val match = nodes?.firstOrNull { n ->
                val cls = n.className?.toString().orEmpty()
                cls.contains("Button", ignoreCase = true) || n.isClickable
            }
            if (match != null) return resolveClickable(match)
        }
        return null
    }

    private fun resolveClickable(node: AccessibilityNodeInfo): AccessibilityNodeInfo {
        var cur: AccessibilityNodeInfo? = node
        var depth = 0
        while (cur != null && depth < 4) {
            if (cur.isClickable) return cur
            cur = cur.parent
            depth++
        }
        return node
    }

    private fun openNextPackage(pkg: String) {
        stage = Stage.WAIT_FORCE_STOP_BUTTON
        lastActionMs = System.currentTimeMillis()
        scheduleTimeout(3800L)
        runCatching {
            val intent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", pkg, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            }
            startActivity(intent)
        }.onFailure {
            advanceToNext(skipped = true)
        }
    }

    private fun advanceToNext(skipped: Boolean) {
        mainHandler.removeCallbacks(timeoutRunnable)
        val completed = _queueState.value.completedCount + if (skipped) 0 else 1
        val nextPkg = pendingQueue.removeFirstOrNull()
        if (nextPkg == null) {
            stage = Stage.IDLE
            _queueState.value = AutoStopQueueState(
                isRunning = false,
                currentPackage = null,
                completedCount = completed,
                totalCount = _queueState.value.totalCount
            )
            // Return smoothly to PulseCore
            runCatching {
                packageManager.getLaunchIntentForPackage(packageName)?.apply {
                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP)
                    startActivity(this)
                }
            }
            return
        }
        _queueState.value = _queueState.value.copy(
            currentPackage = nextPkg,
            completedCount = completed
        )
        openNextPackage(nextPkg)
    }

    private fun scheduleTimeout(delayMs: Long) {
        mainHandler.removeCallbacks(timeoutRunnable)
        mainHandler.postDelayed(timeoutRunnable, delayMs)
    }

    companion object {
        @Volatile
        private var activeInstance: AutoStopAccessibilityService? = null

        private val pendingQueue = ArrayDeque<String>()
        private val _queueState = MutableStateFlow(AutoStopQueueState())
        val queueState: StateFlow<AutoStopQueueState> = _queueState.asStateFlow()

        fun isConnected(): Boolean = activeInstance != null

        fun startBatchQueue(context: Context, packages: List<String>): Boolean {
            val svc = activeInstance ?: return false
            val filtered = packages.filter { it != context.packageName }.distinct()
            if (filtered.isEmpty()) return false

            pendingQueue.clear()
            val first = filtered.first()
            filtered.drop(1).forEach { pendingQueue.addLast(it) }

            _queueState.value = AutoStopQueueState(
                isRunning = true,
                currentPackage = first,
                completedCount = 0,
                totalCount = filtered.size
            )
            svc.openNextPackage(first)
            return true
        }

        fun cancelQueue() {
            pendingQueue.clear()
            activeInstance?.let {
                it.stage = Stage.IDLE
                it.mainHandler.removeCallbacksAndMessages(null)
            }
            _queueState.value = AutoStopQueueState()
        }
    }
}

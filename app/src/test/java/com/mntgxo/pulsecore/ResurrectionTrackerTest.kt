package com.mntgxo.pulsecore

import com.mntgxo.pulsecore.core.ResurrectionTracker
import com.mntgxo.pulsecore.model.AppProcessInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResurrectionTrackerTest {

    private fun app(pkg: String, running: Boolean, lastUsed: Long = 0L) = AppProcessInfo(
        packageName = pkg,
        appName = pkg.substringAfterLast('.'),
        versionName = "1.0",
        versionCode = 1L,
        isSystemApp = false,
        isEnabled = true,
        isRunning = running,
        isWhitelisted = false,
        ramPssKb = if (running) 120_000L else 0L,
        lastUsedMs = lastUsed
    )

    @Test
    fun catchesSilentBackgroundRespawnAfterStop() {
        val stopTime = 1_000_000L
        val watches = ResurrectionTracker.markStopped(
            existingWatches = emptyList(),
            stoppedApps = listOf(app("com.zombie.chat", running = true)),
            nowMs = stopTime
        )
        assertEquals(1, watches.size)

        // 45 seconds later, app is running again with NO foreground launch after stopTime
        val (remaining, records) = ResurrectionTracker.evaluate(
            watches = watches,
            existingRecords = emptyList(),
            currentApps = listOf(app("com.zombie.chat", running = true, lastUsed = stopTime - 60_000L)),
            nowMs = stopTime + 45_000L
        )
        assertTrue(remaining.isEmpty())
        assertEquals(1, records.size)
        assertEquals(1, records.first().totalRestarts)
        assertEquals(45L, records.first().fastestRespawnSec)
    }

    @Test
    fun ignoresIntentionalUserForegroundRelaunch() {
        val stopTime = 1_000_000L
        val watches = ResurrectionTracker.markStopped(
            existingWatches = emptyList(),
            stoppedApps = listOf(app("com.user.opened", running = true)),
            nowMs = stopTime
        )
        val (_, records) = ResurrectionTracker.evaluate(
            watches = watches,
            existingRecords = emptyList(),
            currentApps = listOf(app("com.user.opened", running = true, lastUsed = stopTime + 20_000L)),
            nowMs = stopTime + 45_000L
        )
        assertTrue(records.isEmpty())
    }
}

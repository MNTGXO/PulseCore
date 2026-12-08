package com.mntgxo.pulsecore

import com.mntgxo.pulsecore.core.MemorySnapshotEngine
import com.mntgxo.pulsecore.model.AppRamSnapshotEntry
import com.mntgxo.pulsecore.model.MemorySnapshot
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemorySnapshotEngineTest {

    private fun snap(id: String, t: Long, usedMb: Long, apps: List<AppRamSnapshotEntry>) = MemorySnapshot(
        id = id,
        label = id,
        timestampMs = t,
        totalBytes = 8L * 1024 * 1024 * 1024,
        availableBytes = (8192L - usedMb) * 1024 * 1024,
        usedBytes = usedMb * 1024 * 1024,
        swapUsedBytes = 256L * 1024 * 1024,
        batteryPercent = 80,
        batteryTempC = 34f,
        activeAppsCount = apps.size,
        apps = apps
    )

    @Test
    fun diffComputesAccurateAppAndSystemDeltas() {
        val s1 = snap(
            "before", 1000L, 4000L, listOf(
                AppRamSnapshotEntry("com.chrome", "Chrome", 180_000L, 10_000_000L),
                AppRamSnapshotEntry("com.music", "Music", 90_000L, 2_000_000L)
            )
        )
        val s2 = snap(
            "after", 61_000L, 4300L, listOf(
                AppRamSnapshotEntry("com.chrome", "Chrome", 340_000L, 15_000_000L),
                AppRamSnapshotEntry("com.game", "Game", 250_000L, 1_000_000L)
            )
        )

        val diff = MemorySnapshotEngine.diff(s1, s2)
        assertEquals(300L * 1024 * 1024, diff.usedRamDeltaBytes)
        val game = diff.appDeltas.first { it.packageName == "com.game" }
        assertEquals("NEW", game.status)
        val music = diff.appDeltas.first { it.packageName == "com.music" }
        assertEquals("STOPPED", music.status)
        val chrome = diff.appDeltas.first { it.packageName == "com.chrome" }
        assertEquals("GROWN", chrome.status)
        assertEquals(160_000L, chrome.deltaKb)
    }

    @Test
    fun detectsMonotonicMemoryLeakAcrossSnapshots() {
        val s1 = snap("s1", 1000L, 3500L, listOf(
            AppRamSnapshotEntry("com.leaky", "LeakyApp", 100_000L, 0L),
            AppRamSnapshotEntry("com.stable", "StableApp", 120_000L, 0L)
        ))
        val s2 = snap("s2", 2000L, 3600L, listOf(
            AppRamSnapshotEntry("com.leaky", "LeakyApp", 155_000L, 0L),
            AppRamSnapshotEntry("com.stable", "StableApp", 118_000L, 0L)
        ))
        val s3 = snap("s3", 3000L, 3750L, listOf(
            AppRamSnapshotEntry("com.leaky", "LeakyApp", 220_000L, 0L),
            AppRamSnapshotEntry("com.stable", "StableApp", 121_000L, 0L)
        ))

        val leaks = MemorySnapshotEngine.detectSuspectedLeaks(listOf(s1, s2, s3))
        assertEquals(1, leaks.size)
        assertEquals("com.leaky", leaks.first().packageName)
        assertEquals(120_000L, leaks.first().totalGrowthKb)
        assertEquals("HIGH", leaks.first().severity)
        assertTrue(leaks.none { it.packageName == "com.stable" })
    }
}

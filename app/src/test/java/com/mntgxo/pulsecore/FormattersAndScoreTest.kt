package com.mntgxo.pulsecore

import com.mntgxo.pulsecore.core.ReportExporter
import com.mntgxo.pulsecore.model.BatteryTelemetry
import com.mntgxo.pulsecore.model.MemoryTelemetry
import com.mntgxo.pulsecore.model.RamPrediction
import com.mntgxo.pulsecore.model.StorageTelemetry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FormattersAndScoreTest {

    @Test
    fun formatBytesProducesHumanReadableUnits() {
        assertEquals("512 B", ReportExporter.formatBytes(512L))
        assertEquals("4 KB", ReportExporter.formatBytes(4096L))
        assertEquals("10.0 MB", ReportExporter.formatBytes(10L * 1024 * 1024))
        assertEquals("2.50 GB", ReportExporter.formatBytes((2.5 * 1024 * 1024 * 1024).toLong()))
    }

    @Test
    fun healthScoreRewardsLowRamAndCoolTemp() {
        val healthy = ReportExporter.calculateHealthScore(
            memory = MemoryTelemetry(totalBytes = 8_000L, availableBytes = 4_800L, usedBytes = 3_200L),
            battery = BatteryTelemetry(levelPercent = 85, temperatureC = 31.0f, healthText = "Good"),
            storage = StorageTelemetry(totalBytes = 100_000L, usedBytes = 40_000L, freeBytes = 60_000L),
            prediction = RamPrediction(burnRateMbPerMin = -2.0f),
            leaksCount = 0
        )
        val stressed = ReportExporter.calculateHealthScore(
            memory = MemoryTelemetry(totalBytes = 8_000L, availableBytes = 400L, usedBytes = 7_600L),
            battery = BatteryTelemetry(levelPercent = 12, temperatureC = 45.5f, healthText = "Overheat"),
            storage = StorageTelemetry(totalBytes = 100_000L, usedBytes = 94_000L, freeBytes = 6_000L),
            prediction = RamPrediction(burnRateMbPerMin = 28.0f),
            leaksCount = 3
        )
        assertTrue("Healthy (${healthy.overallScore}) should vastly exceed stressed (${stressed.overallScore})", healthy.overallScore > stressed.overallScore + 40)
        assertEquals("S", healthy.grade)
        assertEquals("D", stressed.grade)
    }
}

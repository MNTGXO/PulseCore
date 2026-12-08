package com.mntgxo.pulsecore

import com.mntgxo.pulsecore.core.PredictiveRamEngine
import com.mntgxo.pulsecore.core.PredictiveRamEngine.Sample
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PredictiveRamEngineTest {

    @Test
    fun calibrating_whenFewerThanFiveSamples() {
        val base = 1_700_000_000_000L
        val samples = listOf(
            Sample(base, 2000.0, 8192.0, 400.0),
            Sample(base + 60_000L, 1980.0, 8192.0, 400.0),
            Sample(base + 120_000L, 1960.0, 8192.0, 400.0)
        )
        val result = PredictiveRamEngine.analyze(samples)
        assertEquals(3, result.sampleCount)
        assertTrue(result.statusLabel.startsWith("Calibrating"))
        assertNull(result.predictedMinutesToLmk)
    }

    @Test
    fun detectsLinearMemoryDrain_andPredictsExactOomHorizon() {
        val base = 1_700_000_000_000L
        // Losing exactly 20 MB per minute from 1000 MB down to 800 MB; LMK floor at 400 MB -> 20 min left
        val samples = (0..10).map { min ->
            Sample(
                timestampMs = base + min * 60_000L,
                availableMb = 1000.0 - (min * 20.0),
                totalMb = 8192.0,
                lmkMb = 400.0
            )
        }
        val result = PredictiveRamEngine.analyze(samples)
        assertEquals(20.0f, result.burnRateMbPerMin, 0.05f)
        assertEquals(1.0f, result.rSquaredConfidence, 0.001f)
        assertNotNull(result.predictedMinutesToLmk)
        assertEquals(20.0f, result.predictedMinutesToLmk!!, 0.1f)
    }

    @Test
    fun detectsMemoryRecovery_andReportsNoOomHorizon() {
        val base = 1_700_000_000_000L
        // Reclaiming 15 MB per minute
        val samples = (0..8).map { min ->
            Sample(
                timestampMs = base + min * 60_000L,
                availableMb = 1200.0 + (min * 15.0),
                totalMb = 8192.0,
                lmkMb = 400.0
            )
        }
        val result = PredictiveRamEngine.analyze(samples)
        assertTrue(result.burnRateMbPerMin < -14.5f)
        assertNull(result.predictedMinutesToLmk)
        assertEquals("Recovering", result.statusLabel)
    }
}

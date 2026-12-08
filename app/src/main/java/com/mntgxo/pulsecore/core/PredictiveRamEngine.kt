package com.mntgxo.pulsecore.core

import com.mntgxo.pulsecore.model.MemoryTelemetry
import com.mntgxo.pulsecore.model.RamPrediction
import kotlin.math.sqrt

/**
 * Predictive OOM Horizon Engine.
 *
 * Uses a sliding ring buffer of live available-RAM readings and fits an
 * Ordinary Least Squares (OLS) linear regression line `availMb(t) = a + b * t`
 * (where `t` is minutes relative to the first sample in the window).
 *
 * From the slope `b`, coefficient of determination `R^2`, and sample standard deviation,
 * it estimates the real burn rate (MB/min) and time remaining until Android's
 * Low Memory Killer (LMK) threshold or 90% utilization is reached.
 */
class PredictiveRamEngine(private val maxSamples: Int = 90) {

    data class Sample(val timestampMs: Long, val availableMb: Double, val totalMb: Double, val lmkMb: Double)

    private val samples = ArrayDeque<Sample>(maxSamples + 1)

    @Synchronized
    fun record(telemetry: MemoryTelemetry): RamPrediction {
        if (telemetry.totalBytes <= 0L) return RamPrediction()
        val sample = Sample(
            timestampMs = telemetry.timestampMs,
            availableMb = telemetry.availableBytes / (1024.0 * 1024.0),
            totalMb = telemetry.totalBytes / (1024.0 * 1024.0),
            lmkMb = telemetry.lowMemoryThresholdBytes / (1024.0 * 1024.0)
        )
        return recordSample(sample)
    }

    @Synchronized
    fun recordSample(sample: Sample): RamPrediction {
        if (samples.size >= maxSamples) samples.removeFirst()
        samples.addLast(sample)
        return analyze(samples.toList())
    }

    @Synchronized
    fun reset() {
        samples.clear()
    }

    @Synchronized
    fun currentPrediction(): RamPrediction = analyze(samples.toList())

    companion object {
        fun analyze(points: List<Sample>): RamPrediction {
            val n = points.size
            if (n == 0) return RamPrediction()
            val latest = points.last()

            if (n < 5) {
                return RamPrediction(
                    sampleCount = n,
                    currentAvailableMb = latest.availableMb.toFloat(),
                    lmkThresholdMb = latest.lmkMb.toFloat(),
                    statusLabel = "Calibrating ($n/5)",
                    recommendation = "Gathering baseline telemetry to compute OLS memory burn rate."
                )
            }

            val t0 = points.first().timestampMs
            val xs = DoubleArray(n) { (points[it].timestampMs - t0) / 60_000.0 } // minutes
            val ys = DoubleArray(n) { points[it].availableMb }

            val meanX = xs.average()
            val meanY = ys.average()

            var sxx = 0.0
            var sxy = 0.0
            var syy = 0.0
            for (i in 0 until n) {
                val dx = xs[i] - meanX
                val dy = ys[i] - meanY
                sxx += dx * dx
                sxy += dx * dy
                syy += dy * dy
            }

            val volatilityMb = sqrt((syy / n).coerceAtLeast(0.0))

            if (sxx < 1e-9) {
                return RamPrediction(
                    sampleCount = n,
                    volatilityMb = volatilityMb.toFloat(),
                    currentAvailableMb = latest.availableMb.toFloat(),
                    lmkThresholdMb = latest.lmkMb.toFloat(),
                    statusLabel = "Steady",
                    recommendation = "Memory availability is flat over the current sample interval."
                )
            }

            val slopeMbPerMin = sxy / sxx // negative slope means available RAM is shrinking
            val burnRateMbPerMin = -slopeMbPerMin // positive means consuming RAM
            val rSquared = if (syy > 1e-6) {
                ((sxy * sxy) / (sxx * syy)).coerceIn(0.0, 1.0)
            } else 0.0

            val lmkHorizonMin: Float? = if (burnRateMbPerMin > 1.5) {
                val remaining = (latest.availableMb - latest.lmkMb).coerceAtLeast(0.0)
                (remaining / burnRateMbPerMin).toFloat().coerceAtMost(999f)
            } else null

            val ninetyPctAvail = latest.totalMb * 0.10
            val ninetyHorizonMin: Float? = if (burnRateMbPerMin > 1.5) {
                val remaining = (latest.availableMb - ninetyPctAvail).coerceAtLeast(0.0)
                (remaining / burnRateMbPerMin).toFloat().coerceAtMost(999f)
            } else null

            val (status, rec) = when {
                latest.availableMb <= latest.lmkMb * 1.15 ->
                    "LMK Imminent" to "Available RAM is right at Android's kill floor. Run Deep Purge now to prevent app restarts."
                lmkHorizonMin != null && lmkHorizonMin <= 10f && rSquared >= 0.35 ->
                    "Rapid Drain" to "Losing ${"%.1f".format(burnRateMbPerMin)} MB/min. Background kills projected within ${"%.0f".format(lmkHorizonMin)} min."
                burnRateMbPerMin > 8f ->
                    "Rising Pressure" to "Active memory consumption detected (+${"%.1f".format(burnRateMbPerMin)} MB/min). Consider Gentle Trim."
                burnRateMbPerMin < -5f ->
                    "Recovering" to "Kernel is reclaiming memory at ${"%.1f".format(-burnRateMbPerMin)} MB/min."
                volatilityMb > 120.0 ->
                    "Turbulent" to "High RAM allocation churn (±${"%.0f".format(volatilityMb)} MB). Watch heavy background apps."
                else ->
                    "Stable" to "Memory trajectory is balanced with low OOM risk."
            }

            return RamPrediction(
                sampleCount = n,
                burnRateMbPerMin = burnRateMbPerMin.toFloat(),
                rSquaredConfidence = rSquared.toFloat(),
                volatilityMb = volatilityMb.toFloat(),
                predictedMinutesToLmk = lmkHorizonMin,
                predictedMinutesTo90Pct = ninetyHorizonMin,
                currentAvailableMb = latest.availableMb.toFloat(),
                lmkThresholdMb = latest.lmkMb.toFloat(),
                statusLabel = status,
                recommendation = rec
            )
        }
    }
}

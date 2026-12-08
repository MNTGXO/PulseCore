package com.mntgxo.pulsecore.core

import com.mntgxo.pulsecore.model.AutopilotRule
import com.mntgxo.pulsecore.model.BatteryTelemetry
import com.mntgxo.pulsecore.model.MemoryTelemetry
import com.mntgxo.pulsecore.model.RamPrediction

/**
 * Evaluates reactive Autopilot rules against live memory, thermal, battery,
 * and predictive OOM telemetry, honoring per-rule cooldown windows.
 */
object AutopilotEngine {

    data class TriggerMatch(
        val rule: AutopilotRule,
        val reason: String
    )

    fun findNextTriggeredRule(
        rules: List<AutopilotRule>,
        memory: MemoryTelemetry,
        battery: BatteryTelemetry,
        prediction: RamPrediction,
        nowMs: Long = System.currentTimeMillis()
    ): TriggerMatch? {
        for (rule in rules) {
            if (!rule.enabled) continue
            val cooldownMs = rule.cooldownMinutes * 60_000L
            if (rule.lastTriggeredMs > 0L && (nowMs - rule.lastTriggeredMs) < cooldownMs) {
                continue
            }

            val reason: String? = when (rule.triggerType) {
                "RAM_HIGH" -> {
                    val pct = memory.usedPercent * 100f
                    if (memory.totalBytes > 0L && pct >= rule.thresholdValue) {
                        "RAM hit ${"%.1f".format(pct)}% (≥ ${rule.thresholdValue.toInt()}%)"
                    } else null
                }
                "OOM_HORIZON" -> {
                    val mins = prediction.predictedMinutesToLmk
                    if (mins != null && prediction.rSquaredConfidence >= 0.45f && mins <= rule.thresholdValue) {
                        "Projected LMK in ${"%.1f".format(mins)}m (≤ ${rule.thresholdValue.toInt()}m)"
                    } else null
                }
                "TEMP_HIGH" -> {
                    if (battery.temperatureC >= rule.thresholdValue && battery.temperatureC > 0f) {
                        "Battery temp reached ${"%.1f".format(battery.temperatureC)}°C (≥ ${rule.thresholdValue.toInt()}°C)"
                    } else null
                }
                "BATTERY_LOW" -> {
                    if (!battery.isCharging && battery.levelPercent in 1..rule.thresholdValue.toInt()) {
                        "Battery discharging at ${battery.levelPercent}% (≤ ${rule.thresholdValue.toInt()}%)"
                    } else null
                }
                "CHARGING_IDLE" -> {
                    if (battery.isCharging && battery.levelPercent >= rule.thresholdValue.toInt()) {
                        "Charging at ${battery.levelPercent}% — baseline snapshot"
                    } else null
                }
                else -> null
            }

            if (reason != null) {
                return TriggerMatch(rule, reason)
            }
        }
        return null
    }
}

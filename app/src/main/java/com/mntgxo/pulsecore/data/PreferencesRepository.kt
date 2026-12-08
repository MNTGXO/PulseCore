package com.mntgxo.pulsecore.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.mntgxo.pulsecore.model.AutopilotLogEntry
import com.mntgxo.pulsecore.model.AutopilotRule
import com.mntgxo.pulsecore.model.BenchmarkResult
import com.mntgxo.pulsecore.model.CleanProfile
import com.mntgxo.pulsecore.model.CleanResultRecord
import com.mntgxo.pulsecore.model.MemorySnapshot
import com.mntgxo.pulsecore.model.ResurrectionRecord
import com.mntgxo.pulsecore.model.StoppedAppWatch
import com.mntgxo.pulsecore.model.SystemProfileType
import com.mntgxo.pulsecore.model.ThemeMode
import com.mntgxo.pulsecore.model.UserPreferences
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json

private val Context.pulseDataStore: DataStore<Preferences> by preferencesDataStore(name = "pulsecore_prefs")

class PreferencesRepository(private val context: Context) {

    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    private object Keys {
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val CLEAN_PROFILE = stringPreferencesKey("clean_profile")
        val SYSTEM_PROFILE = stringPreferencesKey("system_profile")
        val POLLING_MS = longPreferencesKey("polling_ms")
        val BG_GUARD = booleanPreferencesKey("bg_guard")
        val PREFER_ROOT = booleanPreferencesKey("prefer_root")
        val HUD_ENABLED = booleanPreferencesKey("hud_enabled")
        val WHITELIST = stringSetPreferencesKey("whitelist_packages")
        val CLEAN_HISTORY = stringPreferencesKey("clean_history_json")
        val SNAPSHOTS = stringPreferencesKey("snapshots_json")
        val AUTOPILOT_RULES = stringPreferencesKey("autopilot_rules_json")
        val AUTOPILOT_LOGS = stringPreferencesKey("autopilot_logs_json")
        val BENCHMARKS = stringPreferencesKey("benchmarks_json")
        val STOPPED_WATCH = stringPreferencesKey("stopped_watch_json")
        val RESURRECTIONS = stringPreferencesKey("resurrections_json")
        val LIFETIME_FREED = longPreferencesKey("lifetime_freed_bytes")
        val LIFETIME_CLEANS = intPreferencesKey("lifetime_cleans")
    }

    companion object {
        fun defaultWhitelist(ownPackage: String): Set<String> = setOf(
            ownPackage,
            "com.android.systemui",
            "com.android.phone",
            "com.android.dialer",
            "com.google.android.dialer",
            "com.android.deskclock",
            "com.google.android.deskclock",
            "com.android.inputmethod.latin",
            "com.google.android.inputmethod.latin",
            "com.whatsapp",
            "org.telegram.messenger",
            "org.thoughtcrime.securesms"
        )

        fun defaultAutopilotRules(): List<AutopilotRule> = listOf(
            AutopilotRule(
                id = "rule_ram_critical",
                name = "High RAM Guard",
                description = "Auto-run Deep Purge when RAM usage crosses threshold",
                triggerType = "RAM_HIGH",
                thresholdValue = 86f,
                unit = "%",
                actionProfile = CleanProfile.DEEP.name,
                enabled = true,
                cooldownMinutes = 12
            ),
            AutopilotRule(
                id = "rule_oom_horizon",
                name = "Predictive OOM Shield",
                description = "Preemptively trim RAM before predicted LMK kill horizon arrives",
                triggerType = "OOM_HORIZON",
                thresholdValue = 8f,
                unit = "min",
                actionProfile = CleanProfile.GENTLE.name,
                enabled = true,
                cooldownMinutes = 10
            ),
            AutopilotRule(
                id = "rule_thermal_guard",
                name = "Thermal RAM Throttle",
                description = "Calm heavy background apps when battery temperature spikes",
                triggerType = "TEMP_HIGH",
                thresholdValue = 41f,
                unit = "°C",
                actionProfile = CleanProfile.GENTLE.name,
                enabled = true,
                cooldownMinutes = 15
            ),
            AutopilotRule(
                id = "rule_low_battery",
                name = "Low-Battery Hibernation",
                description = "Purge background hogs when discharging below battery floor",
                triggerType = "BATTERY_LOW",
                thresholdValue = 15f,
                unit = "%",
                actionProfile = CleanProfile.DEEP.name,
                enabled = false,
                cooldownMinutes = 25
            ),
            AutopilotRule(
                id = "rule_charging_snap",
                name = "Charging Baseline Snapshot",
                description = "Capture a memory leak snapshot while charging above 80%",
                triggerType = "CHARGING_IDLE",
                thresholdValue = 80f,
                unit = "%",
                actionProfile = "SNAPSHOT",
                enabled = false,
                cooldownMinutes = 60
            )
        )
    }

    val preferencesFlow: Flow<UserPreferences> = context.pulseDataStore.data
        .catch { emit(androidx.datastore.preferences.core.emptyPreferences()) }
        .map { prefs -> mapPreferences(prefs) }

    suspend fun getSnapshot(): UserPreferences = preferencesFlow.first()

    private fun mapPreferences(prefs: Preferences): UserPreferences {
        val ownPkg = context.packageName
        val storedWhitelist = prefs[Keys.WHITELIST]
        val whitelist = storedWhitelist ?: defaultWhitelist(ownPkg)
        val rulesJson = prefs[Keys.AUTOPILOT_RULES]
        val rules = if (rulesJson != null) {
            decodeOrDefault(rulesJson, defaultAutopilotRules())
        } else {
            defaultAutopilotRules()
        }

        return UserPreferences(
            themeMode = runCatching {
                ThemeMode.valueOf(prefs[Keys.THEME_MODE] ?: ThemeMode.OBSIDIAN.name)
            }.getOrDefault(ThemeMode.OBSIDIAN),
            defaultCleanProfile = runCatching {
                CleanProfile.valueOf(prefs[Keys.CLEAN_PROFILE] ?: CleanProfile.DEEP.name)
            }.getOrDefault(CleanProfile.DEEP),
            activeSystemProfile = runCatching {
                SystemProfileType.valueOf(prefs[Keys.SYSTEM_PROFILE] ?: SystemProfileType.BALANCED.name)
            }.getOrDefault(SystemProfileType.BALANCED),
            pollingIntervalMs = (prefs[Keys.POLLING_MS] ?: 1500L).coerceIn(750L, 5000L),
            backgroundGuardEnabled = prefs[Keys.BG_GUARD] ?: true,
            preferRootWhenAvailable = prefs[Keys.PREFER_ROOT] ?: true,
            floatingHudEnabled = prefs[Keys.HUD_ENABLED] ?: false,
            whitelistPackages = whitelist + ownPkg,
            cleanHistory = decodeOrDefault(prefs[Keys.CLEAN_HISTORY], emptyList()),
            snapshots = decodeOrDefault(prefs[Keys.SNAPSHOTS], emptyList()),
            autopilotRules = rules,
            autopilotLogs = decodeOrDefault(prefs[Keys.AUTOPILOT_LOGS], emptyList()),
            benchmarkHistory = decodeOrDefault(prefs[Keys.BENCHMARKS], emptyList()),
            watchedStoppedApps = decodeOrDefault(prefs[Keys.STOPPED_WATCH], emptyList()),
            resurrectionRecords = decodeOrDefault(prefs[Keys.RESURRECTIONS], emptyList()),
            totalLifetimeFreedBytes = prefs[Keys.LIFETIME_FREED] ?: 0L,
            totalLifetimeCleans = prefs[Keys.LIFETIME_CLEANS] ?: 0
        )
    }

    private inline fun <reified T> decodeOrDefault(raw: String?, fallback: T): T {
        if (raw.isNullOrBlank()) return fallback
        return runCatching { json.decodeFromString<T>(raw) }.getOrDefault(fallback)
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        context.pulseDataStore.edit { it[Keys.THEME_MODE] = mode.name }
    }

    suspend fun setDefaultCleanProfile(profile: CleanProfile) {
        context.pulseDataStore.edit { it[Keys.CLEAN_PROFILE] = profile.name }
    }

    suspend fun setActiveSystemProfile(profile: SystemProfileType) {
        context.pulseDataStore.edit { it[Keys.SYSTEM_PROFILE] = profile.name }
    }

    suspend fun setPollingInterval(intervalMs: Long) {
        context.pulseDataStore.edit { it[Keys.POLLING_MS] = intervalMs.coerceIn(750L, 5000L) }
    }

    suspend fun setBackgroundGuardEnabled(enabled: Boolean) {
        context.pulseDataStore.edit { it[Keys.BG_GUARD] = enabled }
    }

    suspend fun setPreferRoot(prefer: Boolean) {
        context.pulseDataStore.edit { it[Keys.PREFER_ROOT] = prefer }
    }

    suspend fun setFloatingHudEnabled(enabled: Boolean) {
        context.pulseDataStore.edit { it[Keys.HUD_ENABLED] = enabled }
    }

    suspend fun toggleWhitelist(packageName: String) {
        if (packageName == context.packageName) return
        context.pulseDataStore.edit { prefs ->
            val current = (prefs[Keys.WHITELIST] ?: defaultWhitelist(context.packageName)).toMutableSet()
            if (!current.add(packageName)) {
                current.remove(packageName)
            }
            prefs[Keys.WHITELIST] = current
        }
    }

    suspend fun recordCleanResult(record: CleanResultRecord) {
        context.pulseDataStore.edit { prefs ->
            val existing = decodeOrDefault<List<CleanResultRecord>>(prefs[Keys.CLEAN_HISTORY], emptyList())
            val updated = (listOf(record) + existing).take(40)
            prefs[Keys.CLEAN_HISTORY] = json.encodeToString(updated)
            prefs[Keys.LIFETIME_FREED] = (prefs[Keys.LIFETIME_FREED] ?: 0L) + record.freedBytes.coerceAtLeast(0L)
            prefs[Keys.LIFETIME_CLEANS] = (prefs[Keys.LIFETIME_CLEANS] ?: 0) + 1
        }
    }

    suspend fun saveSnapshot(snapshot: MemorySnapshot) {
        context.pulseDataStore.edit { prefs ->
            val existing = decodeOrDefault<List<MemorySnapshot>>(prefs[Keys.SNAPSHOTS], emptyList())
            val updated = (existing + snapshot).takeLast(15)
            prefs[Keys.SNAPSHOTS] = json.encodeToString(updated)
        }
    }

    suspend fun deleteSnapshot(id: String) {
        context.pulseDataStore.edit { prefs ->
            val existing = decodeOrDefault<List<MemorySnapshot>>(prefs[Keys.SNAPSHOTS], emptyList())
            prefs[Keys.SNAPSHOTS] = json.encodeToString(existing.filterNot { it.id == id })
        }
    }

    suspend fun updateAutopilotRules(rules: List<AutopilotRule>) {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.AUTOPILOT_RULES] = json.encodeToString(rules)
        }
    }

    suspend fun appendAutopilotLog(entry: AutopilotLogEntry) {
        context.pulseDataStore.edit { prefs ->
            val existing = decodeOrDefault<List<AutopilotLogEntry>>(prefs[Keys.AUTOPILOT_LOGS], emptyList())
            prefs[Keys.AUTOPILOT_LOGS] = json.encodeToString((listOf(entry) + existing).take(50))
        }
    }

    suspend fun saveBenchmark(result: BenchmarkResult) {
        context.pulseDataStore.edit { prefs ->
            val existing = decodeOrDefault<List<BenchmarkResult>>(prefs[Keys.BENCHMARKS], emptyList())
            prefs[Keys.BENCHMARKS] = json.encodeToString((listOf(result) + existing).take(25))
        }
    }

    suspend fun saveResurrectionState(
        watched: List<StoppedAppWatch>,
        records: List<ResurrectionRecord>
    ) {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.STOPPED_WATCH] = json.encodeToString(watched.takeLast(60))
            prefs[Keys.RESURRECTIONS] = json.encodeToString(records.take(40))
        }
    }

    suspend fun clearResurrectionRecords() {
        context.pulseDataStore.edit { prefs ->
            prefs[Keys.STOPPED_WATCH] = "[]"
            prefs[Keys.RESURRECTIONS] = "[]"
        }
    }
}

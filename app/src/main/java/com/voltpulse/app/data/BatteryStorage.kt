package com.voltpulse.app.data

import android.content.Context
import com.voltpulse.app.model.AppSettings
import com.voltpulse.app.model.BatterySample
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File

class AppPreferences(context: Context) {
    private val prefs = context.getSharedPreferences("voltpulse_prefs", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<AppSettings> = _settings.asStateFlow()

    private fun loadSettings(): AppSettings {
        val raw = prefs.getString(KEY_SETTINGS, null) ?: return AppSettings()
        return runCatching { json.decodeFromString<AppSettings>(raw) }.getOrDefault(AppSettings())
    }

    fun updateSettings(transform: (AppSettings) -> AppSettings) {
        val next = transform(_settings.value)
        _settings.value = next
        prefs.edit().putString(KEY_SETTINGS, json.encodeToString(next)).apply()
    }

    companion object {
        private const val KEY_SETTINGS = "app_settings_v1"
    }
}

class BatterySampleStore(context: Context) {
    private val file = File(context.filesDir, "battery_samples_v1.jsonl")
    private val json = Json { ignoreUnknownKeys = true }
    private val lock = Any()

    private val _samples = MutableStateFlow<List<BatterySample>>(loadAll())
    val samples: StateFlow<List<BatterySample>> = _samples.asStateFlow()

    private fun loadAll(): List<BatterySample> {
        if (!file.exists()) return emptyList()
        val cutoff = System.currentTimeMillis() - RETENTION_MS
        return runCatching {
            file.readLines()
                .mapNotNull { line ->
                    if (line.isBlank()) null
                    else runCatching { json.decodeFromString<BatterySample>(line) }.getOrNull()
                }
                .filter { it.ts >= cutoff }
                .takeLast(MAX_SAMPLES)
        }.getOrDefault(emptyList())
    }

    fun recordIfSignificant(sample: BatterySample, force: Boolean = false): Boolean {
        synchronized(lock) {
            val current = _samples.value
            val last = current.lastOrNull()
            val shouldRecord = force || last == null ||
                last.lvl != sample.lvl ||
                last.chg != sample.chg ||
                last.scr != sample.scr ||
                (sample.scr && (sample.ts - last.ts) >= 60_000L) ||
                (!sample.scr && (sample.ts - last.ts) >= 10L * 60_000L)

            if (!shouldRecord) return false

            val cutoff = sample.ts - RETENTION_MS
            val updated = (current + sample)
                .filter { it.ts >= cutoff }
                .takeLast(MAX_SAMPLES)
            _samples.value = updated

            runCatching {
                if (updated.size < current.size + 1 || updated.size % 100 == 0) {
                    // Periodically compact file to enforce 7-day retention
                    file.writeText(updated.joinToString("\n") { json.encodeToString(it) } + "\n")
                } else {
                    file.appendText(json.encodeToString(sample) + "\n")
                }
            }
            return true
        }
    }

    fun clearHistory() {
        synchronized(lock) {
            _samples.value = emptyList()
            runCatching { if (file.exists()) file.delete() }
        }
    }

    companion object {
        private const val RETENTION_MS = 7L * 24L * 3_600_000L
        private const val MAX_SAMPLES = 6000
    }
}

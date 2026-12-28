package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.game.GraphicsQuality
import com.example.game.TimeOfDayPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.apexSettingsDataStore by preferencesDataStore(name = "apex_gp_settings")

data class AppSettings(
    val quality: GraphicsQuality = GraphicsQuality.HIGH,
    val timeOfDay: TimeOfDayPreset = TimeOfDayPreset.AUTO,
    val showPerfOverlay: Boolean = false
)

/**
 * Lightweight Preferences DataStore persisting client-only graphics quality,
 * time-of-day preset, and optional FPS/draw-call overlay toggle.
 */
class SettingsStore(private val context: Context) {
    private object Keys {
        val QUALITY = stringPreferencesKey("graphics_quality")
        val TIME_OF_DAY = stringPreferencesKey("time_of_day")
        val SHOW_PERF = booleanPreferencesKey("show_perf_overlay")
    }

    val settingsFlow: Flow<AppSettings> = context.apexSettingsDataStore.data.map { prefs ->
        val q = prefs[Keys.QUALITY]?.let { name ->
            GraphicsQuality.entries.firstOrNull { it.name == name }
        } ?: GraphicsQuality.HIGH
        val tod = prefs[Keys.TIME_OF_DAY]?.let { name ->
            TimeOfDayPreset.entries.firstOrNull { it.name == name }
        } ?: TimeOfDayPreset.AUTO
        val perf = prefs[Keys.SHOW_PERF] ?: false
        AppSettings(quality = q, timeOfDay = tod, showPerfOverlay = perf)
    }

    suspend fun setQuality(quality: GraphicsQuality) {
        context.apexSettingsDataStore.edit { it[Keys.QUALITY] = quality.name }
    }

    suspend fun setTimeOfDay(preset: TimeOfDayPreset) {
        context.apexSettingsDataStore.edit { it[Keys.TIME_OF_DAY] = preset.name }
    }

    suspend fun setShowPerfOverlay(show: Boolean) {
        context.apexSettingsDataStore.edit { it[Keys.SHOW_PERF] = show }
    }
}

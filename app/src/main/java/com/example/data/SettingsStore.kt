package com.example.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.game.AssistLevel
import com.example.game.FpsLimit
import com.example.game.GraphicsQuality
import com.example.game.HandlingPreset
import com.example.game.SteerControlMode
import com.example.game.TimeOfDayPreset
import com.example.game.WeatherPreset
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import java.io.IOException

private val Context.apexSettingsDataStore by preferencesDataStore(name = "apex_gp_settings")

data class AppSettings(
    val quality: GraphicsQuality = GraphicsQuality.HIGH,
    val timeOfDay: TimeOfDayPreset = TimeOfDayPreset.AUTO,
    val weatherPreset: WeatherPreset = WeatherPreset.DYNAMIC,
    val assistLevel: AssistLevel = AssistLevel.EASY,
    val autoThrottle: Boolean = false,
    val showPerfOverlay: Boolean = false,
    val customPrimaryArgb: Long = 0L,
    val customSecondaryArgb: Long = 0L,
    val customHelmetArgb: Long = 0L,
    val fpsLimit: FpsLimit = FpsLimit.AUTO,
    val handlingPreset: HandlingPreset = HandlingPreset.BALANCED,
    val steerControlMode: SteerControlMode = SteerControlMode.BUTTONS
)

/**
 * Lightweight Preferences DataStore persisting client-only graphics quality,
 * time-of-day preset, weather preset, assists, auto-throttle, FPS overlay toggle,
 * and optional custom car livery colors (0L = team default).
 */
class SettingsStore(private val context: Context) {
    private object Keys {
        val QUALITY = stringPreferencesKey("graphics_quality")
        val TIME_OF_DAY = stringPreferencesKey("time_of_day")
        val WEATHER = stringPreferencesKey("weather_preset")
        val ASSIST = stringPreferencesKey("assist_level")
        val AUTO_THROTTLE = booleanPreferencesKey("auto_throttle")
        val SHOW_PERF = booleanPreferencesKey("show_perf_overlay")
        val CUSTOM_PRIMARY = longPreferencesKey("custom_livery_primary")
        val CUSTOM_SECONDARY = longPreferencesKey("custom_livery_secondary")
        val CUSTOM_HELMET = longPreferencesKey("custom_livery_helmet")
        val FPS_LIMIT = stringPreferencesKey("fps_limit")
        val HANDLING_PRESET = stringPreferencesKey("handling_preset")
        val STEER_MODE = stringPreferencesKey("steer_control_mode")
    }

    val settingsFlow: Flow<AppSettings> = context.apexSettingsDataStore.data
        .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
        .map { prefs ->
        val q = prefs[Keys.QUALITY]?.let { name -> GraphicsQuality.entries.firstOrNull { it.name == name } } ?: GraphicsQuality.HIGH
        val tod = prefs[Keys.TIME_OF_DAY]?.let { name -> TimeOfDayPreset.entries.firstOrNull { it.name == name } } ?: TimeOfDayPreset.AUTO
        val w = prefs[Keys.WEATHER]?.let { name -> WeatherPreset.entries.firstOrNull { it.name == name } } ?: WeatherPreset.DYNAMIC
        val a = prefs[Keys.ASSIST]?.let { name -> AssistLevel.entries.firstOrNull { it.name == name } } ?: AssistLevel.EASY
        val auto = prefs[Keys.AUTO_THROTTLE] ?: false
        val perf = prefs[Keys.SHOW_PERF] ?: false
        val primary = prefs[Keys.CUSTOM_PRIMARY] ?: 0L
        val secondary = prefs[Keys.CUSTOM_SECONDARY] ?: 0L
        val helmet = prefs[Keys.CUSTOM_HELMET] ?: 0L
        val fpsLim = prefs[Keys.FPS_LIMIT]?.let { name -> FpsLimit.entries.firstOrNull { it.name == name } } ?: FpsLimit.AUTO
        val handling = prefs[Keys.HANDLING_PRESET]?.let { name -> HandlingPreset.entries.firstOrNull { it.name == name } } ?: HandlingPreset.BALANCED
        val steerMode = prefs[Keys.STEER_MODE]?.let { name -> SteerControlMode.entries.firstOrNull { it.name == name } } ?: SteerControlMode.BUTTONS
        AppSettings(
            quality = q,
            timeOfDay = tod,
            weatherPreset = w,
            assistLevel = a,
            autoThrottle = auto,
            showPerfOverlay = perf,
            customPrimaryArgb = primary,
            customSecondaryArgb = secondary,
            customHelmetArgb = helmet,
            fpsLimit = fpsLim,
            handlingPreset = handling,
            steerControlMode = steerMode
        )
    }

    suspend fun hasSavedQuality(): Boolean =
        context.apexSettingsDataStore.data
            .catch { e -> if (e is IOException) emit(emptyPreferences()) else throw e }
            .first()
            .contains(Keys.QUALITY)

    suspend fun setQuality(quality: GraphicsQuality) {
        context.apexSettingsDataStore.edit { it[Keys.QUALITY] = quality.name }
    }

    suspend fun setTimeOfDay(preset: TimeOfDayPreset) {
        context.apexSettingsDataStore.edit { it[Keys.TIME_OF_DAY] = preset.name }
    }

    suspend fun setWeatherPreset(preset: WeatherPreset) {
        context.apexSettingsDataStore.edit { it[Keys.WEATHER] = preset.name }
    }

    suspend fun setAssistLevel(level: AssistLevel) {
        context.apexSettingsDataStore.edit { it[Keys.ASSIST] = level.name }
    }

    suspend fun setAutoThrottle(enabled: Boolean) {
        context.apexSettingsDataStore.edit { it[Keys.AUTO_THROTTLE] = enabled }
    }

    suspend fun setShowPerfOverlay(show: Boolean) {
        context.apexSettingsDataStore.edit { it[Keys.SHOW_PERF] = show }
    }

    suspend fun setCustomLivery(primaryArgb: Long, secondaryArgb: Long, helmetArgb: Long) {
        context.apexSettingsDataStore.edit {
            it[Keys.CUSTOM_PRIMARY] = primaryArgb
            it[Keys.CUSTOM_SECONDARY] = secondaryArgb
            it[Keys.CUSTOM_HELMET] = helmetArgb
        }
    }

    suspend fun setFpsLimit(limit: FpsLimit) {
        context.apexSettingsDataStore.edit { it[Keys.FPS_LIMIT] = limit.name }
    }

    suspend fun setHandlingPreset(preset: HandlingPreset) {
        context.apexSettingsDataStore.edit { it[Keys.HANDLING_PRESET] = preset.name }
    }

    suspend fun setSteerControlMode(mode: SteerControlMode) {
        context.apexSettingsDataStore.edit { it[Keys.STEER_MODE] = mode.name }
    }
}

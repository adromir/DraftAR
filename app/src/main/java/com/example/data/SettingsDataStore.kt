package com.example.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.doublePreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.domain.ServerConfig
import com.example.domain.UnitSystem
import com.example.util.ThemeMode
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

private val Context.draftArDataStore: DataStore<Preferences> by preferencesDataStore(name = "draftar_settings")

data class AppPreferences(
    val unitSystem: UnitSystem = UnitSystem.METRIC,
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val serverConfig: ServerConfig = ServerConfig(),
    val defaultWallThicknessM: Double = 0.15,
    val defaultCeilingHeightM: Double = 2.70,
    val snapOrthogonal: Boolean = true,
    val githubRepo: String = "",
    val autoCheckUpdates: Boolean = true
)

class SettingsDataStore(private val context: Context) {

    private object Keys {
        val UNIT_SYSTEM = stringPreferencesKey("unit_system")
        val THEME_MODE = stringPreferencesKey("theme_mode")
        val DARK_THEME = booleanPreferencesKey("dark_theme")
        val DYNAMIC_COLOR = booleanPreferencesKey("dynamic_color")
        val SERVER_BASE_URL = stringPreferencesKey("server_base_url")
        val SERVER_ENDPOINT = stringPreferencesKey("server_endpoint")
        val SERVER_HEALTH_PATH = stringPreferencesKey("server_health_path")
        val SERVER_API_KEY = stringPreferencesKey("server_api_key")
        val INCLUDE_DXF = booleanPreferencesKey("include_dxf_in_json")
        val WALL_THICKNESS = doublePreferencesKey("wall_thickness_m")
        val CEILING_HEIGHT = doublePreferencesKey("ceiling_height_m")
        val SNAP_ORTHO = booleanPreferencesKey("snap_orthogonal")
        val GITHUB_REPO = stringPreferencesKey("github_repo")
        val AUTO_CHECK_UPDATES = booleanPreferencesKey("auto_check_updates")
    }

    val preferencesFlow: Flow<AppPreferences> = context.draftArDataStore.data.map { prefs ->
        val unitName = prefs[Keys.UNIT_SYSTEM] ?: UnitSystem.METRIC.name
        val unit = runCatching { UnitSystem.valueOf(unitName) }.getOrDefault(UnitSystem.METRIC)

        val storedThemeMode = prefs[Keys.THEME_MODE]
        val themeMode = if (storedThemeMode != null) {
            runCatching { ThemeMode.valueOf(storedThemeMode) }.getOrDefault(ThemeMode.SYSTEM)
        } else {
            when (prefs[Keys.DARK_THEME]) {
                true -> ThemeMode.DARK
                false -> ThemeMode.LIGHT
                null -> ThemeMode.SYSTEM
            }
        }

        AppPreferences(
            unitSystem = unit,
            themeMode = themeMode,
            dynamicColor = prefs[Keys.DYNAMIC_COLOR] ?: true,
            serverConfig = ServerConfig(
                baseUrl = prefs[Keys.SERVER_BASE_URL] ?: "http://192.168.1.100:8080",
                endpointPath = prefs[Keys.SERVER_ENDPOINT] ?: "/api/v1/floorplans",
                healthPath = prefs[Keys.SERVER_HEALTH_PATH] ?: "/health",
                apiKey = prefs[Keys.SERVER_API_KEY] ?: "",
                includeDxfInJson = prefs[Keys.INCLUDE_DXF] ?: true
            ),
            defaultWallThicknessM = prefs[Keys.WALL_THICKNESS] ?: 0.15,
            defaultCeilingHeightM = prefs[Keys.CEILING_HEIGHT] ?: 2.70,
            snapOrthogonal = prefs[Keys.SNAP_ORTHO] ?: true,
            githubRepo = prefs[Keys.GITHUB_REPO] ?: "",
            autoCheckUpdates = prefs[Keys.AUTO_CHECK_UPDATES] ?: true
        )
    }

    suspend fun setUnitSystem(unitSystem: UnitSystem) {
        context.draftArDataStore.edit { it[Keys.UNIT_SYSTEM] = unitSystem.name }
    }

    suspend fun setThemeMode(themeMode: ThemeMode) {
        context.draftArDataStore.edit {
            it[Keys.THEME_MODE] = themeMode.name
            if (themeMode != ThemeMode.SYSTEM) {
                it[Keys.DARK_THEME] = themeMode == ThemeMode.DARK
            }
        }
    }

    suspend fun setDynamicColor(enabled: Boolean) {
        context.draftArDataStore.edit { it[Keys.DYNAMIC_COLOR] = enabled }
    }

    suspend fun setSnapOrthogonal(enabled: Boolean) {
        context.draftArDataStore.edit { it[Keys.SNAP_ORTHO] = enabled }
    }

    suspend fun setGitHubRepo(repo: String) {
        context.draftArDataStore.edit { it[Keys.GITHUB_REPO] = repo.trim() }
    }

    suspend fun setAutoCheckUpdates(enabled: Boolean) {
        context.draftArDataStore.edit { it[Keys.AUTO_CHECK_UPDATES] = enabled }
    }

    suspend fun updateServerConfig(config: ServerConfig) {
        context.draftArDataStore.edit {
            it[Keys.SERVER_BASE_URL] = config.baseUrl.trim()
            it[Keys.SERVER_ENDPOINT] = config.endpointPath.trim()
            it[Keys.SERVER_HEALTH_PATH] = config.healthPath.trim()
            it[Keys.SERVER_API_KEY] = config.apiKey.trim()
            it[Keys.INCLUDE_DXF] = config.includeDxfInJson
        }
    }
}

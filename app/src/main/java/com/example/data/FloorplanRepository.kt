package com.example.data

import com.example.domain.FloorplanProject
import com.example.domain.ServerConfig
import com.example.domain.SyncLogEntry
import com.example.domain.UnitSystem
import com.example.export.DxfFloorplanExporter
import com.example.network.DesktopPayloadBuilder
import com.example.network.DesktopSyncResult
import com.example.network.DesktopSyncService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class FloorplanRepository(
    private val dao: FloorplanDao,
    private val settingsDataStore: SettingsDataStore,
    private val syncService: DesktopSyncService = DesktopSyncService()
) {
    val allProjects: Flow<List<FloorplanProject>> =
        dao.observeAllProjects().map { list -> list.map(FloorplanJsonMapper::fromEntity) }

    val syncLogs: Flow<List<SyncLogEntry>> =
        dao.observeSyncLogs().map { list -> list.map(FloorplanJsonMapper::toSyncLogEntry) }

    val preferences: Flow<AppPreferences> = settingsDataStore.preferencesFlow

    suspend fun saveProject(project: FloorplanProject) {
        val updated = project.copy(updatedAt = System.currentTimeMillis())
        dao.upsertProject(FloorplanJsonMapper.toEntity(updated))
    }

    suspend fun deleteProject(projectId: String) {
        dao.deleteProjectById(projectId)
    }

    suspend fun setUnitSystem(unitSystem: UnitSystem) = settingsDataStore.setUnitSystem(unitSystem)

    suspend fun setThemeMode(themeMode: com.example.util.ThemeMode) = settingsDataStore.setThemeMode(themeMode)

    suspend fun setDynamicColor(enabled: Boolean) = settingsDataStore.setDynamicColor(enabled)

    suspend fun setSnapOrthogonal(enabled: Boolean) = settingsDataStore.setSnapOrthogonal(enabled)

    suspend fun updateServerConfig(config: ServerConfig) = settingsDataStore.updateServerConfig(config)

    suspend fun testDesktopConnection(config: ServerConfig): DesktopSyncResult =
        syncService.testConnection(config)

    suspend fun sendProjectToDesktop(
        project: FloorplanProject,
        config: ServerConfig,
        unitSystem: UnitSystem
    ): DesktopSyncResult {
        val dxf = if (config.includeDxfInJson) {
            DxfFloorplanExporter.generateDxf(project, unitSystem)
        } else {
            null
        }
        val payload = DesktopPayloadBuilder.build(project, unitSystem, dxf)
        val result = syncService.uploadFloorplan(config, payload)
        dao.insertSyncLog(
            FloorplanJsonMapper.toSyncLogEntity(
                SyncLogEntry(
                    projectId = project.id,
                    projectName = project.name,
                    targetUrl = result.targetUrl,
                    statusCode = result.statusCode,
                    success = result.success,
                    message = result.message,
                    latencyMs = result.latencyMs
                )
            )
        )
        return result
    }

    fun buildPrettyJsonPreview(project: FloorplanProject, unitSystem: UnitSystem, includeDxf: Boolean): String {
        val dxf = if (includeDxf) DxfFloorplanExporter.generateDxf(project, unitSystem) else null
        return syncService.serializePayloadPretty(DesktopPayloadBuilder.build(project, unitSystem, dxf))
    }

    suspend fun clearSyncLogs() = dao.clearSyncLogs()
}

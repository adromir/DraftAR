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
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map

class FloorplanRepository(
    private val dao: FloorplanDao,
    private val settingsDataStore: SettingsDataStore,
    private val syncService: DesktopSyncService = DesktopSyncService()
) {
    val allProjects: Flow<List<FloorplanProject>> = combine(
        dao.observeAllProjects(),
        dao.observeAllRoomLabels()
    ) { projectEntities, roomLabels ->
        projectEntities.map { entity ->
            val project = FloorplanJsonMapper.fromEntity(entity)
            FloorplanJsonMapper.applyStoredRoomLabels(project, roomLabels)
        }
    }

    val recentRoomLabels: Flow<List<String>> = dao.observeRecentLabels()

    fun observeRoomLabelsForProject(projectId: String): Flow<List<RoomLabelEntity>> =
        dao.observeRoomLabelsForProject(projectId)

    val syncLogs: Flow<List<SyncLogEntry>> =
        dao.observeSyncLogs().map { list -> list.map(FloorplanJsonMapper::toSyncLogEntry) }

    val preferences: Flow<AppPreferences> = settingsDataStore.preferencesFlow

    suspend fun saveProject(project: FloorplanProject) {
        val now = System.currentTimeMillis()
        val updated = project.copy(updatedAt = now)
        dao.upsertProject(FloorplanJsonMapper.toEntity(updated))

        if (updated.rooms.isEmpty()) {
            dao.deleteRoomLabelsForProject(updated.id)
        } else {
            val labelEntities = updated.rooms.map { room ->
                RoomLabelEntity(
                    roomId = room.id,
                    projectId = updated.id,
                    label = RoomLabelValidator.normalizeLabel(room.name, room.name),
                    updatedAt = now
                )
            }
            dao.upsertRoomLabels(labelEntities)
            dao.deleteOrphanedRoomLabels(updated.id, updated.rooms.map { it.id })
        }
    }

    /**
     * Persists a room's assigned label directly to the `room_labels` Room table and keeps the
     * parent `floorplan_projects` snapshot synchronized.
     */
    suspend fun assignRoomLabel(projectId: String, roomId: String, label: String) {
        val normalized = RoomLabelValidator.normalizeLabel(label, "")
        if (normalized.isEmpty()) return
        val now = System.currentTimeMillis()
        dao.upsertRoomLabel(
            RoomLabelEntity(
                roomId = roomId,
                projectId = projectId,
                label = normalized,
                updatedAt = now
            )
        )
        val projectEntity = dao.getProjectById(projectId) ?: return
        val project = FloorplanJsonMapper.fromEntity(projectEntity)
        val updatedRooms = project.rooms.map { room ->
            if (room.id == roomId) room.copy(name = normalized) else room
        }
        dao.upsertProject(
            FloorplanJsonMapper.toEntity(project.copy(rooms = updatedRooms, updatedAt = now))
        )
    }

    suspend fun deleteProject(projectId: String) {
        dao.deleteRoomLabelsForProject(projectId)
        dao.deleteProjectById(projectId)
    }

    suspend fun setUnitSystem(unitSystem: UnitSystem) = settingsDataStore.setUnitSystem(unitSystem)

    suspend fun setThemeMode(themeMode: com.example.util.ThemeMode) = settingsDataStore.setThemeMode(themeMode)

    suspend fun setDynamicColor(enabled: Boolean) = settingsDataStore.setDynamicColor(enabled)

    suspend fun setSnapOrthogonal(enabled: Boolean) = settingsDataStore.setSnapOrthogonal(enabled)

    suspend fun setGitHubRepo(repo: String) = settingsDataStore.setGitHubRepo(repo)

    suspend fun setAutoCheckUpdates(enabled: Boolean) = settingsDataStore.setAutoCheckUpdates(enabled)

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

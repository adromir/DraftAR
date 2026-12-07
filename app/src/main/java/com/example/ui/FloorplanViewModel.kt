package com.example.ui

import android.app.Application
import androidx.annotation.StringRes
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.BuildConfig
import com.example.R
import com.example.ar.ArTrackingSnapshot
import com.example.ar.Point3D
import com.example.data.AppPreferences
import com.example.data.FloorplanDatabase
import com.example.data.FloorplanRepository
import com.example.data.RoomLabelValidator
import com.example.data.SettingsDataStore
import com.example.domain.AddRoomCommand
import com.example.domain.ArScanSnapshot
import com.example.domain.ClearArScanCommand
import com.example.domain.CommandHistoryManager
import com.example.domain.CornerSnapResult
import com.example.domain.DeleteRoomCommand
import com.example.domain.DoorSwing
import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.OpeningType
import com.example.domain.OrthogonalCornerSnapper
import com.example.domain.PlaceArCornerCommand
import com.example.domain.PlaceArOpeningCommand
import com.example.domain.Point2D
import com.example.domain.ReplaceAllRoomsCommand
import com.example.domain.Room
import com.example.domain.ServerConfig
import com.example.domain.SharedBoundaryAlignmentEngine
import com.example.domain.SharedBoundaryMatch
import com.example.domain.SnapGuide
import com.example.domain.StateCommand
import com.example.domain.SyncLogEntry
import com.example.domain.TransformRoomCommand
import com.example.domain.UnitSystem
import com.example.domain.UpdateRoomCommand
import com.example.domain.WallOpening
import com.example.export.DxfFloorplanExporter
import com.example.network.DesktopSyncResult
import com.example.update.GitHubReleaseChecker
import com.example.update.GitHubRepoSlug
import com.example.update.UpdateCheckResult
import com.example.util.ThemeMode
import com.example.util.labelRes
import kotlin.math.abs
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID
import kotlin.math.hypot

enum class ArToolMode(val label: String) {
    CORNER("Corner"),
    DOOR("Door"),
    WINDOW("Window")
}

data class ArScanState(
    val roomName: String = "Living Room",
    val toolMode: ArToolMode = ArToolMode.CORNER,
    val placedCorners3D: List<Point3D> = emptyList(),
    val pendingOpenings: List<WallOpening> = emptyList(),
    val selectedDoorType: OpeningType = OpeningType.DOOR,
    val selectedWindowType: OpeningType = OpeningType.WINDOW,
    val selectedSwing: DoorSwing = DoorSwing.INWARD_LEFT,
    val tracking: ArTrackingSnapshot = ArTrackingSnapshot(),
    val liveSnapResult: CornerSnapResult? = null,
    val statusBanner: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val nextUndoLabel: String? = null,
    val nextRedoLabel: String? = null
) {
    val liveDistanceMeters: Double?
        get() {
            val last = placedCorners3D.lastOrNull() ?: return null
            val target = liveSnapResult?.snappedPoint ?: tracking.reticleWorldPoint?.toPlanPoint2D() ?: return null
            return hypot(target.x - last.x, target.y - last.z)
        }

    val liveClosingDistanceMeters: Double?
        get() {
            if (placedCorners3D.size < 3) return null
            val first = placedCorners3D.first()
            val ret = tracking.reticleWorldPoint ?: return null
            return hypot(ret.x - first.x, ret.z - first.z)
        }

    val currentAreaSqMeters: Double
        get() = FloorplanGeometry.areaSqMeters(placedCorners3D.map { it.toPlanPoint2D() })
}

data class BlueprintEditorState(
    val selectedRoomId: String? = null,
    val selectedWallIndex: Int? = null,
    val activeSnapGuides: List<SnapGuide> = emptyList(),
    val isDragRoomMode: Boolean = false,
    val alignmentBanner: String? = null,
    val canUndo: Boolean = false,
    val canRedo: Boolean = false,
    val nextUndoLabel: String? = null,
    val nextRedoLabel: String? = null
)

data class ExportSyncUiState(
    val isTestingConnection: Boolean = false,
    val isSyncing: Boolean = false,
    val lastTestResult: DesktopSyncResult? = null,
    val lastSyncResult: DesktopSyncResult? = null,
    val snackbarMessage: String? = null
)

class FloorplanViewModel(application: Application) : AndroidViewModel(application) {

    private val database = FloorplanDatabase.getInstance(application)
    private val settingsDataStore = SettingsDataStore(application)
    private val repository = FloorplanRepository(database.floorplanDao(), settingsDataStore)

    val projects: StateFlow<List<FloorplanProject>> = repository.allProjects
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val syncLogs: StateFlow<List<SyncLogEntry>> = repository.syncLogs
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val recentRoomLabels: StateFlow<List<String>> = repository.recentRoomLabels
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val preferences: StateFlow<AppPreferences> = repository.preferences
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppPreferences())

    private val _activeProjectId = MutableStateFlow<String?>(null)
    val activeProjectId: StateFlow<String?> = _activeProjectId.asStateFlow()

    val activeProject: StateFlow<FloorplanProject?> = combine(projects, _activeProjectId) { list, id ->
        list.firstOrNull { it.id == id } ?: list.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _arScanState = MutableStateFlow(ArScanState())
    val arScanState: StateFlow<ArScanState> = _arScanState.asStateFlow()

    private val _editorState = MutableStateFlow(BlueprintEditorState())
    val editorState: StateFlow<BlueprintEditorState> = _editorState.asStateFlow()

    private val _exportSyncState = MutableStateFlow(ExportSyncUiState())
    val exportSyncState: StateFlow<ExportSyncUiState> = _exportSyncState.asStateFlow()

    private val releaseChecker = GitHubReleaseChecker()
    private val _updateState = MutableStateFlow<UpdateCheckResult>(UpdateCheckResult.Idle)
    val updateState: StateFlow<UpdateCheckResult> = _updateState.asStateFlow()

    private val _dismissedUpdateTag = MutableStateFlow<String?>(null)
    val dismissedUpdateTag: StateFlow<String?> = _dismissedUpdateTag.asStateFlow()

    // Command-pattern history managers for AR scanning and Blueprint 2D editing
    private val arScanHistory = CommandHistoryManager<ArScanSnapshot>(maxDepth = 50)
    private val blueprintHistory = CommandHistoryManager<List<Room>>(maxDepth = 60)
    private var dragStartRoomSnapshot: Room? = null

    init {
        viewModelScope.launch {
            val initialPrefs = repository.preferences.first()
            if (initialPrefs.autoCheckUpdates && initialPrefs.githubRepo.isNotBlank()) {
                checkForUpdates(repoOverride = initialPrefs.githubRepo, silent = true)
            }
        }
    }

    private fun localizedString(@StringRes resId: Int, vararg args: Any): String {
        val ctx = getApplication<Application>()
        return if (args.isEmpty()) ctx.getString(resId) else ctx.getString(resId, *args)
    }

    // ---- Project Management ----

    fun selectProject(projectId: String) {
        if (_activeProjectId.value != projectId) {
            blueprintHistory.clear()
            dragStartRoomSnapshot = null
        }
        _activeProjectId.value = projectId
        _editorState.value = BlueprintEditorState(
            canUndo = blueprintHistory.canUndo,
            canRedo = blueprintHistory.canRedo,
            nextUndoLabel = blueprintHistory.nextUndoDescription,
            nextRedoLabel = blueprintHistory.nextRedoDescription
        )
    }

    fun createProject(name: String, floorLevel: String, description: String): FloorplanProject {
        val trimmedName = name.trim().ifEmpty { "Untitled Floorplan" }
        val project = FloorplanProject(
            id = UUID.randomUUID().toString(),
            name = trimmedName,
            floorLevel = floorLevel.trim().ifEmpty { "Ground Floor" },
            description = description.trim(),
            rooms = emptyList()
        )
        blueprintHistory.clear()
        arScanHistory.clear()
        dragStartRoomSnapshot = null
        _activeProjectId.value = project.id
        _editorState.value = BlueprintEditorState()
        _arScanState.update {
            it.copy(
                roomName = "Room 1",
                placedCorners3D = emptyList(),
                pendingOpenings = emptyList(),
                canUndo = false,
                canRedo = false,
                nextUndoLabel = null,
                nextRedoLabel = null
            )
        }
        viewModelScope.launch { repository.saveProject(project) }
        return project
    }

    fun ensureActiveProject(): FloorplanProject {
        val current = activeProject.value
        if (current != null) return current
        return createProject("Floorplan ${projects.value.size + 1}", "Ground Floor", "")
    }

    fun deleteProject(projectId: String) {
        viewModelScope.launch {
            repository.deleteProject(projectId)
            if (_activeProjectId.value == projectId) {
                _activeProjectId.value = projects.value.firstOrNull { it.id != projectId }?.id
            }
        }
    }

    // ---- ARCore Spatial Scanning ----

    fun onArTrackingUpdate(snapshot: ArTrackingSnapshot) {
        val snapOrtho = preferences.value.snapOrthogonal
        _arScanState.update { state ->
            val liveSnap = if (snapOrtho && state.toolMode == ArToolMode.CORNER && snapshot.reticleWorldPoint != null) {
                OrthogonalCornerSnapper.snapLiveCorner(
                    existingCorners = state.placedCorners3D.map { it.toPlanPoint2D() },
                    candidate = snapshot.reticleWorldPoint.toPlanPoint2D()
                )
            } else {
                null
            }
            state.copy(tracking = snapshot, liveSnapResult = liveSnap)
        }
    }

    fun setArToolMode(mode: ArToolMode) {
        _arScanState.update { it.copy(toolMode = mode, statusBanner = null) }
    }

    fun setArRoomName(name: String) {
        _arScanState.update { it.copy(roomName = name) }
    }

    fun setArOpeningConfig(doorType: OpeningType? = null, windowType: OpeningType? = null, swing: DoorSwing? = null) {
        _arScanState.update { state ->
            state.copy(
                selectedDoorType = doorType ?: state.selectedDoorType,
                selectedWindowType = windowType ?: state.selectedWindowType,
                selectedSwing = swing ?: state.selectedSwing
            )
        }
    }

    fun placePointAtReticle() {
        val state = _arScanState.value
        val reticle = state.tracking.reticleWorldPoint
        if (reticle == null) {
            _arScanState.update { it.copy(statusBanner = localizedString(R.string.ar_msg_aim_surface)) }
            return
        }

        when (state.toolMode) {
            ArToolMode.CORNER -> placeCornerPoint(reticle)
            ArToolMode.DOOR -> placeOpeningAtReticle(reticle, state.selectedDoorType, state.selectedSwing)
            ArToolMode.WINDOW -> placeOpeningAtReticle(reticle, state.selectedWindowType, DoorSwing.INWARD_LEFT)
        }
    }

    private fun placeCornerPoint(reticle: Point3D) {
        val state = _arScanState.value
        val existing2D = state.placedCorners3D.map { it.toPlanPoint2D() }

        val snapResult = if (preferences.value.snapOrthogonal) {
            OrthogonalCornerSnapper.snapLiveCorner(existing2D, reticle.toPlanPoint2D())
        } else {
            val isClosing = existing2D.size >= 3 && hypot(reticle.x - existing2D.first().x, reticle.z - existing2D.first().y) <= 0.35
            CornerSnapResult(reticle.toPlanPoint2D(), isSnappedTo90 = false, isSnappedToClosure = isClosing, turnAngleDeg = 0.0)
        }

        // If user aims back at Corner #1 with >=3 corners placed, close & save room automatically
        if (snapResult.isSnappedToClosure) {
            finishCurrentRoomScan()
            return
        }

        val finalPt = Point3D(snapResult.snappedPoint.x, reticle.y, snapResult.snappedPoint.y)

        // Prevent duplicate accidental double-tap at exact same spot
        val last = state.placedCorners3D.lastOrNull()
        if (last != null && hypot(finalPt.x - last.x, finalPt.z - last.z) < 0.15) {
            _arScanState.update { it.copy(statusBanner = localizedString(R.string.ar_msg_too_close)) }
            return
        }

        val nextCornerNumber = state.placedCorners3D.size + 1
        val banner = if (snapResult.isSnappedTo90) {
            localizedString(R.string.ar_msg_corner_placed_90, nextCornerNumber)
        } else {
            localizedString(R.string.ar_msg_corner_placed, nextCornerNumber)
        }
        executeArCommand(
            command = PlaceArCornerCommand(finalPt, nextCornerNumber),
            customBanner = banner
        )
    }

    private fun placeOpeningAtReticle(reticle: Point3D, type: OpeningType, swing: DoorSwing) {
        val state = _arScanState.value
        val corners = state.placedCorners3D.map { it.toPlanPoint2D() }
        if (corners.size < 2) {
            _arScanState.update { it.copy(statusBanner = localizedString(R.string.ar_msg_need_2_corners)) }
            return
        }

        val target = reticle.toPlanPoint2D()
        val wallCount = if (corners.size >= 3) corners.size else corners.size - 1
        var bestWall = 0
        var bestDist = Double.MAX_VALUE
        var bestRatio = 0.5

        for (i in 0 until wallCount) {
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            val dist = FloorplanGeometry.pointToSegmentDistance(target, a, b)
            if (dist < bestDist) {
                bestDist = dist
                bestWall = i
                val dx = b.x - a.x
                val dy = b.y - a.y
                val lenSq = (dx * dx + dy * dy).coerceAtLeast(1e-6)
                bestRatio = (((target.x - a.x) * dx + (target.y - a.y) * dy) / lenSq).coerceIn(0.15, 0.85)
            }
        }

        val opening = WallOpening(
            wallIndex = bestWall,
            type = type,
            positionRatio = bestRatio,
            widthMeters = type.defaultWidthM,
            heightMeters = type.defaultHeightM,
            sillHeightMeters = type.defaultSillM,
            swing = swing
        )

        executeArCommand(
            command = PlaceArOpeningCommand(opening),
            customBanner = localizedString(R.string.ar_msg_opening_placed, localizedString(type.labelRes()), bestWall + 1)
        )
    }

    private fun executeArCommand(command: StateCommand<ArScanSnapshot>, customBanner: String? = null) {
        _arScanState.update { state ->
            val currentSnap = ArScanSnapshot(state.placedCorners3D, state.pendingOpenings)
            val nextSnap = arScanHistory.execute(command, currentSnap)
            state.copy(
                placedCorners3D = nextSnap.corners3D,
                pendingOpenings = nextSnap.openings,
                statusBanner = customBanner ?: command.description,
                canUndo = arScanHistory.canUndo,
                canRedo = arScanHistory.canRedo,
                nextUndoLabel = arScanHistory.nextUndoDescription,
                nextRedoLabel = arScanHistory.nextRedoDescription
            )
        }
    }

    fun undoLastArPoint() {
        _arScanState.update { state ->
            val currentSnap = ArScanSnapshot(state.placedCorners3D, state.pendingOpenings)
            val result = arScanHistory.undo(currentSnap) ?: return@update state
            val (restored, desc) = result
            state.copy(
                placedCorners3D = restored.corners3D,
                pendingOpenings = restored.openings,
                statusBanner = localizedString(R.string.ar_msg_undid, desc),
                canUndo = arScanHistory.canUndo,
                canRedo = arScanHistory.canRedo,
                nextUndoLabel = arScanHistory.nextUndoDescription,
                nextRedoLabel = arScanHistory.nextRedoDescription
            )
        }
    }

    fun redoLastArPoint() {
        _arScanState.update { state ->
            val currentSnap = ArScanSnapshot(state.placedCorners3D, state.pendingOpenings)
            val result = arScanHistory.redo(currentSnap) ?: return@update state
            val (redone, desc) = result
            state.copy(
                placedCorners3D = redone.corners3D,
                pendingOpenings = redone.openings,
                statusBanner = localizedString(R.string.ar_msg_redid, desc),
                canUndo = arScanHistory.canUndo,
                canRedo = arScanHistory.canRedo,
                nextUndoLabel = arScanHistory.nextUndoDescription,
                nextRedoLabel = arScanHistory.nextRedoDescription
            )
        }
    }

    fun clearCurrentArScan() {
        val state = _arScanState.value
        if (state.placedCorners3D.isEmpty() && state.pendingOpenings.isEmpty()) return
        val prevSnap = ArScanSnapshot(state.placedCorners3D, state.pendingOpenings)
        executeArCommand(ClearArScanCommand(prevSnap), customBanner = localizedString(R.string.ar_msg_scan_cleared))
    }

    /**
     * Commits the scanned AR room into the active FloorplanProject:
     * 1. Rectifies slight AR sensor drift to exact 90° corners when orthogonal snap is enabled.
     * 2. Runs SharedBoundaryAlignmentEngine to automatically detect if the newly scanned room
     *    shares a wall/boundary with any existing room and snaps them seamlessly together.
     */
    fun finishCurrentRoomScan(assignedLabel: String? = null): Boolean {
        val state = _arScanState.value
        if (state.placedCorners3D.size < 3) {
            _arScanState.update { it.copy(statusBanner = localizedString(R.string.ar_msg_need_3_corners)) }
            return false
        }

        val project = ensureActiveProject()
        val world2D = state.placedCorners3D.map { it.toPlanPoint2D() }
        val center = FloorplanGeometry.centroid(world2D)
        val localCorners = world2D.map { Point2D(it.x - center.x, it.y - center.y) }

        val prefs = preferences.value
        val nextIndex = project.rooms.size + 1
        val roomPrefix = localizedString(R.string.ar_default_room_prefix)
        val resolvedName = RoomLabelValidator.normalizeLabel(
            raw = assignedLabel ?: state.roomName,
            fallback = "$roomPrefix $nextIndex"
        )
        val rawRoom = Room(
            name = resolvedName,
            corners = localCorners,
            openings = state.pendingOpenings,
            offsetX = center.x,
            offsetY = center.y,
            rotationDeg = 0.0,
            ceilingHeightMeters = prefs.defaultCeilingHeightM,
            wallThicknessMeters = prefs.defaultWallThicknessM,
            colorIndex = project.rooms.size % 6
        )

        // Step 1: 90° Corner Orthogonalization if enabled
        val rectifiedRoom = if (prefs.snapOrthogonal) {
            OrthogonalCornerSnapper.rectifyRoomCornersTo90Deg(rawRoom)
        } else {
            rawRoom
        }

        // Step 2: Automatic Shared-Wall / Boundary Detection & Spatial Snap Alignment
        val alignResult = SharedBoundaryAlignmentEngine.autoAlignNewlyScannedRoom(
            newRoom = rectifiedRoom,
            existingRooms = project.rooms
        )
        val finalRoom = alignResult.alignedRoom

        val nextRooms = blueprintHistory.execute(AddRoomCommand(finalRoom), project.rooms)
        val updatedProject = project.copy(rooms = nextRooms)
        viewModelScope.launch { repository.saveProject(updatedProject) }

        arScanHistory.clear()

        val alignInfo = alignResult.match?.let { match ->
            val anchorName = project.rooms.firstOrNull { it.id == match.anchorRoomId }?.name ?: roomPrefix
            val pct = (match.confidence * 100).toInt()
            localizedString(
                R.string.ar_msg_auto_aligned,
                anchorName,
                match.movingWallIndex + 1,
                match.anchorWallIndex + 1,
                pct
            )
        }

        _editorState.update {
            it.copy(
                selectedRoomId = finalRoom.id,
                selectedWallIndex = null,
                alignmentBanner = alignInfo,
                canUndo = blueprintHistory.canUndo,
                canRedo = blueprintHistory.canRedo,
                nextUndoLabel = blueprintHistory.nextUndoDescription,
                nextRedoLabel = blueprintHistory.nextRedoDescription
            )
        }
        _arScanState.update {
            it.copy(
                roomName = "$roomPrefix ${nextIndex + 1}",
                placedCorners3D = emptyList(),
                pendingOpenings = emptyList(),
                toolMode = ArToolMode.CORNER,
                liveSnapResult = null,
                canUndo = false,
                canRedo = false,
                nextUndoLabel = null,
                nextRedoLabel = null,
                statusBanner = alignInfo
                    ?: localizedString(
                        R.string.ar_msg_saved_room,
                        finalRoom.name,
                        FloorplanGeometry.formatArea(FloorplanGeometry.areaSqMeters(finalRoom), prefs.unitSystem)
                    )
            )
        }
        return true
    }

    // ---- Blueprint 2D CAD Editor & Multi-Room Alignment ----

    fun selectRoom(roomId: String?, wallIndex: Int? = null) {
        _editorState.update {
            it.copy(
                selectedRoomId = roomId,
                selectedWallIndex = wallIndex,
                activeSnapGuides = emptyList()
            )
        }
    }

    fun toggleDragRoomMode() {
        _editorState.update { it.copy(isDragRoomMode = !it.isDragRoomMode, activeSnapGuides = emptyList()) }
    }

    fun addMeasuredRoomManual(name: String, widthM: Double, depthM: Double) {
        val project = ensureActiveProject()
        val w = widthM.coerceIn(0.8, 40.0)
        val d = depthM.coerceIn(0.8, 40.0)
        val halfW = w * 0.5
        val halfD = d * 0.5
        val corners = listOf(
            Point2D(-halfW, -halfD),
            Point2D(halfW, -halfD),
            Point2D(halfW, halfD),
            Point2D(-halfW, halfD)
        )
        // Place neatly next to existing bounds so rooms never overlap blindly
        val bounds = if (project.rooms.isNotEmpty()) FloorplanGeometry.projectBounds(project) else null
        val offsetX = if (bounds != null) bounds.maxX + halfW + 0.15 else 0.0
        val offsetY = if (bounds != null) bounds.centerY else 0.0

        val prefs = preferences.value
        val newRoom = Room(
            name = name.trim().ifEmpty { "Room ${project.rooms.size + 1}" },
            corners = corners,
            openings = listOf(
                WallOpening(wallIndex = 2, type = OpeningType.DOOR, positionRatio = 0.5)
            ),
            offsetX = offsetX,
            offsetY = offsetY,
            ceilingHeightMeters = prefs.defaultCeilingHeightM,
            wallThicknessMeters = prefs.defaultWallThicknessM,
            colorIndex = project.rooms.size % 6
        )
        executeBlueprintCommand(AddRoomCommand(newRoom), project = project)
        _editorState.update { it.copy(selectedRoomId = newRoom.id, selectedWallIndex = null) }
    }

    fun dragRoomWithSnap(roomId: String, deltaWorldX: Double, deltaWorldY: Double) {
        val project = activeProject.value ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        // Capture starting room pose once at the start of a drag gesture for atomic undo
        if (dragStartRoomSnapshot == null || dragStartRoomSnapshot?.id != roomId) {
            dragStartRoomSnapshot = room
        }
        val otherRooms = project.rooms.filter { it.id != roomId }
        val snap = SharedBoundaryAlignmentEngine.computeInteractiveMagneticSnap(
            movingRoom = room,
            candidateOffsetX = room.offsetX + deltaWorldX,
            candidateOffsetY = room.offsetY + deltaWorldY,
            otherRooms = otherRooms
        )
        _editorState.update { it.copy(activeSnapGuides = snap.guides) }
        updateRoomUnrecorded(roomId) {
            it.copy(
                offsetX = snap.offsetX,
                offsetY = snap.offsetY,
                rotationDeg = snap.rotationDeg
            )
        }
    }

    fun endRoomDrag() {
        val startRoom = dragStartRoomSnapshot
        dragStartRoomSnapshot = null
        if (startRoom != null) {
            val endRoom = activeProject.value?.rooms?.firstOrNull { it.id == startRoom.id }
            if (endRoom != null) {
                val moved = abs(endRoom.offsetX - startRoom.offsetX) > 1e-4 ||
                    abs(endRoom.offsetY - startRoom.offsetY) > 1e-4 ||
                    abs(endRoom.rotationDeg - startRoom.rotationDeg) > 1e-3
                if (moved) {
                    blueprintHistory.recordExecuted(
                        TransformRoomCommand(
                            roomId = startRoom.id,
                            beforeOffsetX = startRoom.offsetX,
                            beforeOffsetY = startRoom.offsetY,
                            beforeRotationDeg = startRoom.rotationDeg,
                            afterOffsetX = endRoom.offsetX,
                            afterOffsetY = endRoom.offsetY,
                            afterRotationDeg = endRoom.rotationDeg,
                            description = "Move ${startRoom.name}"
                        )
                    )
                }
            }
        }
        _editorState.update {
            it.copy(
                activeSnapGuides = emptyList(),
                canUndo = blueprintHistory.canUndo,
                canRedo = blueprintHistory.canRedo,
                nextUndoLabel = blueprintHistory.nextUndoDescription,
                nextRedoLabel = blueprintHistory.nextRedoDescription
            )
        }
    }

    /** Runs full 90° corner rectification on a single room to remove AR measurement skew */
    fun rectifyRoomCorners90Deg(roomId: String) {
        val room = activeProject.value?.rooms?.firstOrNull { it.id == roomId } ?: return
        val rectified = OrthogonalCornerSnapper.rectifyRoomCornersTo90Deg(room)
        executeBlueprintCommand(
            UpdateRoomCommand(roomId, room, rectified, "90° ${room.name}"),
            banner = localizedString(R.string.blueprint_snapped_90_banner, room.name)
        )
    }

    /** Automatically detects shared walls across all rooms and snaps the entire floorplan cohesively */
    fun autoAlignAllRoomsCohesively(rectifyCornersFirst: Boolean = true) {
        val project = activeProject.value ?: return
        val report = SharedBoundaryAlignmentEngine.alignAllRoomsCohesively(
            rooms = project.rooms,
            rectifyCornersFirst = rectifyCornersFirst
        )
        executeBlueprintCommand(
            ReplaceAllRoomsCommand(project.rooms, report.alignedRooms, "Auto-Snap Align Rooms"),
            banner = report.summary
        )
        _editorState.update {
            it.copy(
                activeSnapGuides = report.detectedBoundaries.map { b ->
                    SnapGuide(
                        start = b.sharedSegmentStart,
                        end = b.sharedSegmentEnd,
                        label = "Shared Wall (${(b.confidence * 100).toInt()}%)"
                    )
                }
            )
        }
    }

    fun undoBlueprintAction() {
        val project = activeProject.value ?: return
        val result = blueprintHistory.undo(project.rooms) ?: return
        val (restoredRooms, desc) = result
        viewModelScope.launch { repository.saveProject(project.copy(rooms = restoredRooms)) }
        _editorState.update { state ->
            val stillSelected = restoredRooms.any { it.id == state.selectedRoomId }
            state.copy(
                selectedRoomId = if (stillSelected) state.selectedRoomId else null,
                selectedWallIndex = if (stillSelected) state.selectedWallIndex else null,
                activeSnapGuides = emptyList(),
                alignmentBanner = localizedString(R.string.ar_msg_undid, desc),
                canUndo = blueprintHistory.canUndo,
                canRedo = blueprintHistory.canRedo,
                nextUndoLabel = blueprintHistory.nextUndoDescription,
                nextRedoLabel = blueprintHistory.nextRedoDescription
            )
        }
    }

    fun redoBlueprintAction() {
        val project = activeProject.value ?: return
        val result = blueprintHistory.redo(project.rooms) ?: return
        val (redoneRooms, desc) = result
        viewModelScope.launch { repository.saveProject(project.copy(rooms = redoneRooms)) }
        _editorState.update { state ->
            val stillSelected = redoneRooms.any { it.id == state.selectedRoomId }
            state.copy(
                selectedRoomId = if (stillSelected) state.selectedRoomId else null,
                selectedWallIndex = if (stillSelected) state.selectedWallIndex else null,
                activeSnapGuides = emptyList(),
                alignmentBanner = localizedString(R.string.ar_msg_redid, desc),
                canUndo = blueprintHistory.canUndo,
                canRedo = blueprintHistory.canRedo,
                nextUndoLabel = blueprintHistory.nextUndoDescription,
                nextRedoLabel = blueprintHistory.nextRedoDescription
            )
        }
    }

    fun dismissAlignmentBanner() {
        _editorState.update { it.copy(alignmentBanner = null, activeSnapGuides = emptyList()) }
    }

    fun rotateRoom(roomId: String, deltaDeg: Double) {
        val room = activeProject.value?.rooms?.firstOrNull { it.id == roomId } ?: return
        val nextRot = FloorplanGeometry.normalizeAngleDeg(room.rotationDeg + deltaDeg)
        executeBlueprintCommand(
            TransformRoomCommand(
                roomId = roomId,
                beforeOffsetX = room.offsetX,
                beforeOffsetY = room.offsetY,
                beforeRotationDeg = room.rotationDeg,
                afterOffsetX = room.offsetX,
                afterOffsetY = room.offsetY,
                afterRotationDeg = nextRot,
                description = "Rotate ${room.name} (${deltaDeg.toInt()}°)"
            )
        )
    }

    fun renameRoom(roomId: String, newLabel: String) {
        val project = activeProject.value ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val normalized = RoomLabelValidator.normalizeLabel(newLabel, room.name)
        val updated = room.copy(name = normalized)
        executeBlueprintCommand(
            command = UpdateRoomCommand(roomId, room, updated, "Rename ${updated.name}"),
            banner = localizedString(R.string.room_label_renamed_banner, updated.name)
        )
        viewModelScope.launch { repository.assignRoomLabel(project.id, roomId, normalized) }
    }

    fun updateRoomProperties(roomId: String, name: String, ceilingM: Double, wallThickM: Double) {
        val project = activeProject.value ?: return
        val room = project.rooms.firstOrNull { it.id == roomId } ?: return
        val normalized = RoomLabelValidator.normalizeLabel(name, room.name)
        val updated = room.copy(
            name = normalized,
            ceilingHeightMeters = ceilingM.coerceIn(1.8, 12.0),
            wallThicknessMeters = wallThickM.coerceIn(0.05, 0.80)
        )
        executeBlueprintCommand(UpdateRoomCommand(roomId, room, updated, "Edit ${updated.name}"))
        viewModelScope.launch { repository.assignRoomLabel(project.id, roomId, normalized) }
    }

    fun deleteRoom(roomId: String) {
        val project = activeProject.value ?: return
        val idx = project.rooms.indexOfFirst { it.id == roomId }
        if (idx < 0) return
        val room = project.rooms[idx]
        executeBlueprintCommand(
            DeleteRoomCommand(room, idx),
            banner = localizedString(R.string.blueprint_deleted_room_banner, room.name)
        )
        if (_editorState.value.selectedRoomId == roomId) {
            _editorState.update { it.copy(selectedRoomId = null, selectedWallIndex = null) }
        }
    }

    fun resizeWall(roomId: String, wallIndex: Int, newLengthMeters: Double) {
        val room = activeProject.value?.rooms?.firstOrNull { it.id == roomId } ?: return
        val resized = FloorplanGeometry.resizeWall(room, wallIndex, newLengthMeters)
        val formatted = FloorplanGeometry.formatLength(newLengthMeters, preferences.value.unitSystem)
        executeBlueprintCommand(
            UpdateRoomCommand(roomId, room, resized, "Resize Wall ${wallIndex + 1} ($formatted)")
        )
    }

    fun addOpeningToWall(
        roomId: String,
        wallIndex: Int,
        type: OpeningType,
        widthMeters: Double,
        heightMeters: Double,
        sillMeters: Double,
        positionRatio: Double,
        swing: DoorSwing
    ) {
        val room = activeProject.value?.rooms?.firstOrNull { it.id == roomId } ?: return
        val opening = WallOpening(
            wallIndex = wallIndex,
            type = type,
            positionRatio = positionRatio.coerceIn(0.1, 0.9),
            widthMeters = widthMeters.coerceIn(0.4, 6.0),
            heightMeters = heightMeters.coerceIn(0.4, 4.0),
            sillHeightMeters = sillMeters.coerceIn(0.0, 2.5),
            swing = swing
        )
        val updated = room.copy(openings = room.openings + opening)
        executeBlueprintCommand(
            UpdateRoomCommand(roomId, room, updated, "Add ${type.label} on Wall ${wallIndex + 1}")
        )
    }

    fun updateOpening(roomId: String, updated: WallOpening) {
        val room = activeProject.value?.rooms?.firstOrNull { it.id == roomId } ?: return
        val nextRoom = room.copy(openings = room.openings.map { if (it.id == updated.id) updated else it })
        executeBlueprintCommand(
            UpdateRoomCommand(roomId, room, nextRoom, "Edit ${updated.type.label}")
        )
    }

    fun deleteOpening(roomId: String, openingId: String) {
        val room = activeProject.value?.rooms?.firstOrNull { it.id == roomId } ?: return
        val removed = room.openings.firstOrNull { it.id == openingId } ?: return
        val nextRoom = room.copy(openings = room.openings.filterNot { it.id == openingId })
        executeBlueprintCommand(
            UpdateRoomCommand(roomId, room, nextRoom, "Delete ${removed.type.label}")
        )
    }

    /** Multi-Room Alignment: Snap two rooms flush by shared doorway */
    fun alignRoomsByDoor(
        movingRoomId: String,
        movingOpeningId: String,
        anchorRoomId: String,
        anchorOpeningId: String
    ): Boolean {
        val project = activeProject.value ?: return false
        val movingRoom = project.rooms.firstOrNull { it.id == movingRoomId } ?: return false
        val anchorRoom = project.rooms.firstOrNull { it.id == anchorRoomId } ?: return false
        val movingOp = movingRoom.openings.firstOrNull { it.id == movingOpeningId } ?: return false
        val anchorOp = anchorRoom.openings.firstOrNull { it.id == anchorOpeningId } ?: return false

        val aligned = FloorplanGeometry.RoomAlignmentEngine.alignBySharedDoor(
            movingRoom = movingRoom,
            movingOpening = movingOp,
            anchorRoom = anchorRoom,
            anchorOpening = anchorOp
        )
        executeBlueprintCommand(
            TransformRoomCommand(
                roomId = movingRoomId,
                beforeOffsetX = movingRoom.offsetX,
                beforeOffsetY = movingRoom.offsetY,
                beforeRotationDeg = movingRoom.rotationDeg,
                afterOffsetX = aligned.offsetX,
                afterOffsetY = aligned.offsetY,
                afterRotationDeg = aligned.rotationDeg,
                description = "Align ${movingRoom.name} door to ${anchorRoom.name}"
            ),
            banner = localizedString(R.string.blueprint_aligned_door_banner, movingRoom.name, anchorRoom.name)
        )
        return true
    }

    /** Multi-Room Alignment: Snap two rooms flush by shared wall */
    fun alignRoomsByWall(
        movingRoomId: String,
        movingWallIndex: Int,
        anchorRoomId: String,
        anchorWallIndex: Int
    ): Boolean {
        val project = activeProject.value ?: return false
        val movingRoom = project.rooms.firstOrNull { it.id == movingRoomId } ?: return false
        val anchorRoom = project.rooms.firstOrNull { it.id == anchorRoomId } ?: return false

        val aligned = FloorplanGeometry.RoomAlignmentEngine.alignBySharedWall(
            movingRoom = movingRoom,
            movingWallIndex = movingWallIndex,
            anchorRoom = anchorRoom,
            anchorWallIndex = anchorWallIndex
        )
        executeBlueprintCommand(
            TransformRoomCommand(
                roomId = movingRoomId,
                beforeOffsetX = movingRoom.offsetX,
                beforeOffsetY = movingRoom.offsetY,
                beforeRotationDeg = movingRoom.rotationDeg,
                afterOffsetX = aligned.offsetX,
                afterOffsetY = aligned.offsetY,
                afterRotationDeg = aligned.rotationDeg,
                description = "Align ${movingRoom.name} wall to ${anchorRoom.name}"
            ),
            banner = localizedString(R.string.blueprint_aligned_wall_banner, movingRoom.name, anchorRoom.name)
        )
        return true
    }

    private fun executeBlueprintCommand(
        command: StateCommand<List<Room>>,
        project: FloorplanProject? = activeProject.value,
        banner: String? = null
    ) {
        val target = project ?: return
        val nextRooms = blueprintHistory.execute(command, target.rooms)
        viewModelScope.launch { repository.saveProject(target.copy(rooms = nextRooms)) }
        _editorState.update {
            it.copy(
                alignmentBanner = banner ?: it.alignmentBanner,
                canUndo = blueprintHistory.canUndo,
                canRedo = blueprintHistory.canRedo,
                nextUndoLabel = blueprintHistory.nextUndoDescription,
                nextRedoLabel = blueprintHistory.nextRedoDescription
            )
        }
    }

    private fun updateRoomUnrecorded(roomId: String, transform: (Room) -> Room) {
        val current = activeProject.value ?: return
        val updated = current.copy(rooms = current.rooms.map { if (it.id == roomId) transform(it) else it })
        viewModelScope.launch { repository.saveProject(updated) }
    }

    // ---- Preferences, Export Previews & Desktop REST API Sync ----

    fun setUnitSystem(unitSystem: UnitSystem) {
        viewModelScope.launch { repository.setUnitSystem(unitSystem) }
    }

    fun setThemeMode(themeMode: ThemeMode) {
        viewModelScope.launch { repository.setThemeMode(themeMode) }
    }

    fun setDynamicColor(enabled: Boolean) {
        viewModelScope.launch { repository.setDynamicColor(enabled) }
    }

    fun setSnapOrthogonal(enabled: Boolean) {
        viewModelScope.launch { repository.setSnapOrthogonal(enabled) }
    }

    fun setGitHubRepo(repo: String) {
        val trimmed = repo.trim()
        val normalized = GitHubRepoSlug.parse(trimmed)?.canonical ?: trimmed
        viewModelScope.launch { repository.setGitHubRepo(normalized) }
        if (trimmed.isEmpty()) {
            _updateState.value = UpdateCheckResult.Idle
        }
    }

    fun setAutoCheckUpdates(enabled: Boolean) {
        viewModelScope.launch { repository.setAutoCheckUpdates(enabled) }
    }

    fun checkForUpdates(repoOverride: String? = null, silent: Boolean = false) {
        val rawRepo = (repoOverride ?: preferences.value.githubRepo).trim()
        if (rawRepo.isEmpty()) {
            if (!silent) {
                _updateState.value = UpdateCheckResult.RepositoryNotConfigured
            }
            return
        }
        val slug = GitHubRepoSlug.parse(rawRepo)
        if (slug == null) {
            if (!silent) {
                _updateState.value = UpdateCheckResult.InvalidRepository(rawRepo)
            }
            return
        }

        viewModelScope.launch {
            repository.setGitHubRepo(slug.canonical)
            if (!silent) {
                _updateState.value = UpdateCheckResult.Checking
            }
            val result = releaseChecker.checkLatestRelease(
                repoInput = slug.canonical,
                currentVersionName = BuildConfig.VERSION_NAME
            )
            if (silent && result is UpdateCheckResult.Error) {
                _updateState.value = UpdateCheckResult.Idle
            } else {
                if (result is UpdateCheckResult.UpdateAvailable && !silent) {
                    _dismissedUpdateTag.value = null
                }
                _updateState.value = result
            }
        }
    }

    fun dismissUpdateBanner(tagName: String) {
        _dismissedUpdateTag.value = tagName
    }

    fun saveServerConfig(config: ServerConfig) {
        viewModelScope.launch { repository.updateServerConfig(config) }
    }

    fun testDesktopConnection(config: ServerConfig) {
        viewModelScope.launch {
            repository.updateServerConfig(config)
            _exportSyncState.update { it.copy(isTestingConnection = true, lastTestResult = null) }
            val result = repository.testDesktopConnection(config)
            _exportSyncState.update {
                it.copy(
                    isTestingConnection = false,
                    lastTestResult = result,
                    snackbarMessage = result.message
                )
            }
        }
    }

    fun sendActiveProjectToDesktop(config: ServerConfig) {
        val project = activeProject.value
        if (project == null) {
            _exportSyncState.update { it.copy(snackbarMessage = localizedString(R.string.export_select_plan_first)) }
            return
        }
        viewModelScope.launch {
            repository.updateServerConfig(config)
            _exportSyncState.update { it.copy(isSyncing = true) }
            val result = repository.sendProjectToDesktop(project, config, preferences.value.unitSystem)
            _exportSyncState.update {
                it.copy(
                    isSyncing = false,
                    lastSyncResult = result,
                    snackbarMessage = result.message
                )
            }
        }
    }

    fun generateDxfPreview(project: FloorplanProject): String =
        DxfFloorplanExporter.generateDxf(project, preferences.value.unitSystem)

    fun generateJsonPreview(project: FloorplanProject): String =
        repository.buildPrettyJsonPreview(project, preferences.value.unitSystem, includeDxf = false)

    fun clearSyncLogs() {
        viewModelScope.launch { repository.clearSyncLogs() }
    }

    fun showExportMessage(msg: String) {
        _exportSyncState.update { it.copy(snackbarMessage = msg) }
    }

    fun consumeExportSnackbar() {
        _exportSyncState.update { it.copy(snackbarMessage = null) }
    }
}

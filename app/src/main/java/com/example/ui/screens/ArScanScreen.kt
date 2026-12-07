package com.example.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.AddLocationAlt
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.GridOn
import androidx.compose.material.icons.filled.Layers
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.example.R
import com.example.ar.ArSpatialViewport
import com.example.ar.ArTrackingSnapshot
import com.example.ar.Point3D
import com.example.ar.SpatialEngineMode
import com.example.domain.DoorSwing
import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.OpeningType
import com.example.domain.UnitSystem
import com.example.domain.WallOpening
import com.example.domain.isDoor
import com.example.ui.ArScanState
import com.example.ui.ArToolMode
import com.example.ui.components.ArDimensionOverlayLayer
import com.example.ui.components.FloorPlaneIndicatorOverlay
import com.example.ui.components.RoomNamePickerDialog
import com.example.ui.theme.ArchitectAmber
import com.example.ui.theme.BlueprintMidnight
import com.example.ui.theme.InkWhite
import com.example.ui.theme.LaserCyan
import com.example.ui.theme.PrecisionGreen
import com.example.ui.theme.PrecisionTeal
import com.example.util.labelRes
import kotlin.math.min

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ArScanScreen(
    activeProject: FloorplanProject?,
    scanState: ArScanState,
    recentRoomLabels: List<String>,
    unitSystem: UnitSystem,
    snapOrthogonal: Boolean,
    onTrackingUpdate: (ArTrackingSnapshot) -> Unit,
    onSelectToolMode: (ArToolMode) -> Unit,
    onRenameRoom: (String) -> Unit,
    onUpdateOpeningConfig: (OpeningType?, OpeningType?, DoorSwing?) -> Unit,
    onToggleSnapOrtho: (Boolean) -> Unit,
    onPlacePoint: () -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onClear: () -> Unit,
    onFinishRoom: (String) -> Unit,
    onGoToBlueprint: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    var showRoomNameDialog by remember { mutableStateOf(false) }
    var showSaveScannedRoomDialog by remember { mutableStateOf(false) }
    var showFloorPlaneMesh by remember { mutableStateOf(true) }

    if (!hasCameraPermission) {
        CameraPermissionGate(
            onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            onSkipToBlueprint = onGoToBlueprint,
            modifier = modifier
        )
        return
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .background(BlueprintMidnight)
    ) {
        // 1. Live ARCore / CameraX+IMU Spatial Feed
        ArSpatialViewport(
            placedCorners3D = scanState.placedCorners3D,
            onSnapshotUpdate = onTrackingUpdate,
            modifier = Modifier.fillMaxSize()
        )

        // 2. ARCore PlaneSelector Floor Plane Visual Indicator Overlay
        FloorPlaneIndicatorOverlay(
            selection = scanState.tracking.floorPlaneSelection,
            unitSystem = unitSystem,
            showPlaneMesh = showFloorPlaneMesh,
            modifier = Modifier.fillMaxSize()
        )

        // 3. Real-Time AR Tracked Lines, Dynamic Floating Dimension Labels & Precision Reticle
        ArDimensionOverlayLayer(
            scanState = scanState,
            unitSystem = unitSystem,
            modifier = Modifier.fillMaxSize()
        )

        // 3. Top HUD Strip (Project/Room Name + ARCore Status + 90° Snap + Mini 2D Radar)
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                    modifier = Modifier.weight(1f)
                ) {
                    // Room Name + Project Pill
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
                        shape = MaterialTheme.shapes.medium,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        tonalElevation = 2.dp,
                        modifier = Modifier
                            .clickable { showRoomNameDialog = true }
                            .testTag("ar_room_name_pill")
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Column {
                                Text(
                                    text = activeProject?.name ?: stringResource(R.string.projects_default_name),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Text(
                                    text = scanState.roomName,
                                    style = MaterialTheme.typography.titleSmall,
                                    color = MaterialTheme.colorScheme.onSurface
                                )
                            }
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = stringResource(R.string.ar_rename_room_cd),
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(16.dp)
                            )
                        }
                    }

                    // ARCore / Sensor Tracking Badge
                    val badgeColor = when {
                        scanState.tracking.mode == SpatialEngineMode.ARCORE_ACTIVE && scanState.tracking.hasSurfaceLock -> PrecisionGreen
                        scanState.tracking.mode == SpatialEngineMode.ARCORE_ACTIVE -> ArchitectAmber
                        else -> LaserCyan
                    }
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, badgeColor.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(badgeColor)
                            )
                            Text(
                                text = scanState.tracking.statusText,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurface,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }

                    // 90° Orthogonal Snap + Floor Plane Guide Toggles
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = snapOrthogonal,
                            onClick = { onToggleSnapOrtho(!snapOrthogonal) },
                            label = {
                                Text(
                                    text = if (snapOrthogonal) {
                                        stringResource(R.string.ar_snap_90_on)
                                    } else {
                                        stringResource(R.string.ar_free_angle)
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.GridOn, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                                selectedContainerColor = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.94f),
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                            ),
                            modifier = Modifier.testTag("ar_ortho_snap_toggle")
                        )

                        FilterChip(
                            selected = showFloorPlaneMesh,
                            onClick = { showFloorPlaneMesh = !showFloorPlaneMesh },
                            label = {
                                Text(
                                    text = stringResource(R.string.ar_floor_guide_chip),
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            },
                            leadingIcon = {
                                Icon(Icons.Default.Layers, contentDescription = null, modifier = Modifier.size(16.dp))
                            },
                            colors = FilterChipDefaults.filterChipColors(
                                containerColor = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.88f),
                                selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
                                labelColor = MaterialTheme.colorScheme.onSurface,
                                selectedLabelColor = MaterialTheme.colorScheme.onSecondaryContainer,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.onSecondaryContainer
                            ),
                            modifier = Modifier.testTag("ar_floor_overlay_toggle")
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                // Live 2D Spatial Radar Inset
                val radarReticle = scanState.liveSnapResult?.snappedPoint?.let { sp ->
                    Point3D(sp.x, scanState.tracking.floorElevationY, sp.y)
                } ?: scanState.tracking.reticleWorldPoint
                MiniRoomRadar(
                    corners3D = scanState.placedCorners3D,
                    openings = scanState.pendingOpenings,
                    liveReticle = radarReticle,
                    isSnapped90 = scanState.liveSnapResult?.isSnappedTo90 == true,
                    areaText = FloorplanGeometry.formatArea(scanState.currentAreaSqMeters, unitSystem),
                    modifier = Modifier.size(118.dp)
                )
            }

            // Transient Feedback Banner
            AnimatedVisibility(visible = scanState.statusBanner != null) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer.copy(alpha = 0.94f),
                    shape = MaterialTheme.shapes.small,
                    tonalElevation = 2.dp
                ) {
                    Text(
                        text = scanState.statusBanner.orEmpty(),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // 4. Bottom Material 3 Scanning Control Sheet
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.95f),
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            tonalElevation = 4.dp,
            border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                // M3 SingleChoiceSegmentedButtonRow: Corner | Door | Window
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    ArToolMode.entries.forEachIndexed { index, mode ->
                        val selected = scanState.toolMode == mode
                        SegmentedButton(
                            selected = selected,
                            onClick = { onSelectToolMode(mode) },
                            shape = SegmentedButtonDefaults.itemShape(
                                index = index,
                                count = ArToolMode.entries.size
                            ),
                            icon = {
                                Icon(
                                    imageVector = when (mode) {
                                        ArToolMode.CORNER -> Icons.Default.AddLocationAlt
                                        ArToolMode.DOOR -> Icons.Default.DoorFront
                                        ArToolMode.WINDOW -> Icons.Default.Window
                                    },
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            modifier = Modifier.testTag("ar_mode_${mode.name.lowercase()}")
                        ) {
                            Text(
                                text = stringResource(mode.labelRes()),
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }

                // Quick Door/Window Subtype Chips
                if (scanState.toolMode == ArToolMode.DOOR) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(OpeningType.DOOR, OpeningType.DOUBLE_DOOR, OpeningType.SLIDING_DOOR).forEach { dt ->
                            FilterChip(
                                selected = scanState.selectedDoorType == dt,
                                onClick = { onUpdateOpeningConfig(dt, null, null) },
                                label = {
                                    Text(
                                        text = stringResource(dt.labelRes()),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                } else if (scanState.toolMode == ArToolMode.WINDOW) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        listOf(OpeningType.WINDOW, OpeningType.FLOOR_TO_CEILING_WINDOW).forEach { wt ->
                            FilterChip(
                                selected = scanState.selectedWindowType == wt,
                                onClick = { onUpdateOpeningConfig(null, wt, null) },
                                label = {
                                    Text(
                                        text = stringResource(wt.labelRes()),
                                        style = MaterialTheme.typography.labelSmall,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                },
                                modifier = Modifier.weight(1f)
                            )
                        }
                    }
                }

                // Action Row: Undo / Redo / Clear | Primary Capture Button | Save Room
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilledTonalIconButton(
                            onClick = onUndo,
                            enabled = scanState.canUndo,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("ar_undo_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Undo,
                                contentDescription = scanState.nextUndoLabel?.let {
                                    stringResource(R.string.action_undo_named, it)
                                } ?: stringResource(R.string.action_undo)
                            )
                        }
                        FilledTonalIconButton(
                            onClick = onRedo,
                            enabled = scanState.canRedo,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("ar_redo_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Redo,
                                contentDescription = scanState.nextRedoLabel?.let {
                                    stringResource(R.string.action_redo_named, it)
                                } ?: stringResource(R.string.action_redo)
                            )
                        }
                        FilledTonalIconButton(
                            onClick = onClear,
                            enabled = scanState.placedCorners3D.isNotEmpty() || scanState.pendingOpenings.isNotEmpty(),
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("ar_clear_button")
                        ) {
                            Icon(
                                Icons.Default.DeleteSweep,
                                contentDescription = stringResource(R.string.ar_clear_scan_cd)
                            )
                        }
                    }

                    // Primary Capture Point Action Button
                    Button(
                        onClick = onPlacePoint,
                        shape = CircleShape,
                        modifier = Modifier
                            .height(54.dp)
                            .testTag("ar_place_point_button")
                    ) {
                        Icon(
                            imageVector = when (scanState.toolMode) {
                                ArToolMode.CORNER -> Icons.Default.AddLocationAlt
                                ArToolMode.DOOR -> Icons.Default.DoorFront
                                ArToolMode.WINDOW -> Icons.Default.Window
                            },
                            contentDescription = null,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when (scanState.toolMode) {
                                ArToolMode.CORNER -> stringResource(R.string.ar_mark_corner)
                                ArToolMode.DOOR -> stringResource(R.string.ar_place_door)
                                ArToolMode.WINDOW -> stringResource(R.string.ar_place_window)
                            },
                            style = MaterialTheme.typography.labelLarge,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }

                    // Finish & Save Room Button -> prompts RoomNamePickerDialog to assign label & save to Room DB
                    FilledTonalButton(
                        onClick = { showSaveScannedRoomDialog = true },
                        enabled = scanState.placedCorners3D.size >= 3,
                        modifier = Modifier
                            .height(48.dp)
                            .testTag("ar_save_room_button")
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.action_save))
                    }
                }
            }
        }
    }

    val defaultRoomPrefix = stringResource(R.string.ar_default_room_prefix)
    val fallbackRoomName = "$defaultRoomPrefix ${(activeProject?.rooms?.size ?: 0) + 1}"

    if (showRoomNameDialog) {
        RoomNamePickerDialog(
            initialName = scanState.roomName,
            fallbackName = fallbackRoomName,
            title = stringResource(R.string.room_label_assign_title),
            confirmLabel = stringResource(R.string.action_apply),
            recentSavedLabels = recentRoomLabels,
            onDismiss = { showRoomNameDialog = false },
            onConfirm = { chosenLabel ->
                onRenameRoom(chosenLabel)
                showRoomNameDialog = false
            }
        )
    }

    if (showSaveScannedRoomDialog) {
        RoomNamePickerDialog(
            initialName = scanState.roomName,
            fallbackName = fallbackRoomName,
            title = stringResource(R.string.room_label_save_scanned_title),
            confirmLabel = stringResource(R.string.room_label_save_room_cta),
            recentSavedLabels = recentRoomLabels,
            onDismiss = { showSaveScannedRoomDialog = false },
            onConfirm = { chosenLabel ->
                showSaveScannedRoomDialog = false
                onFinishRoom(chosenLabel)
            }
        )
    }
}

@Composable
private fun MiniRoomRadar(
    corners3D: List<Point3D>,
    openings: List<WallOpening>,
    liveReticle: Point3D?,
    isSnapped90: Boolean,
    areaText: String,
    modifier: Modifier = Modifier
) {
    Surface(
        color = BlueprintMidnight.copy(alpha = 0.88f),
        shape = MaterialTheme.shapes.large,
        border = BorderStroke(1.dp, if (isSnapped90) PrecisionTeal else LaserCyan.copy(alpha = 0.55f)),
        modifier = modifier
    ) {
        Box(modifier = Modifier.fillMaxSize()) {
            Canvas(modifier = Modifier.fillMaxSize().padding(10.dp)) {
                val allPts = buildList {
                    corners3D.forEach { add(it.toPlanPoint2D()) }
                    if (liveReticle != null) add(liveReticle.toPlanPoint2D())
                }
                if (allPts.isEmpty()) {
                    drawCircle(color = LaserCyan.copy(alpha = 0.45f), radius = 4f, center = center)
                    return@Canvas
                }
                val minX = allPts.minOf { it.x }
                val maxX = allPts.maxOf { it.x }
                val minY = allPts.minOf { it.y }
                val maxY = allPts.maxOf { it.y }
                val span = maxOf(maxX - minX, maxY - minY, 1.5)
                val scale = (min(size.width, size.height) * 0.78f) / span.toFloat()
                val midX = (minX + maxX) * 0.5
                val midY = (minY + maxY) * 0.5

                fun mapPt(x: Double, y: Double): Offset = Offset(
                    x = center.x + ((x - midX) * scale).toFloat(),
                    y = center.y + ((y - midY) * scale).toFloat()
                )

                val placed2D = corners3D.map { it.toPlanPoint2D() }
                if (placed2D.size >= 3) {
                    val fillPath = Path().apply {
                        val p0 = mapPt(placed2D[0].x, placed2D[0].y)
                        moveTo(p0.x, p0.y)
                        for (i in 1 until placed2D.size) {
                            val pi = mapPt(placed2D[i].x, placed2D[i].y)
                            lineTo(pi.x, pi.y)
                        }
                        close()
                    }
                    drawPath(fillPath, color = LaserCyan.copy(alpha = 0.16f))
                }

                for (i in 0 until placed2D.size - 1) {
                    drawLine(
                        color = LaserCyan,
                        start = mapPt(placed2D[i].x, placed2D[i].y),
                        end = mapPt(placed2D[i + 1].x, placed2D[i + 1].y),
                        strokeWidth = 3f
                    )
                }
                if (placed2D.size >= 3) {
                    drawLine(
                        color = LaserCyan.copy(alpha = 0.45f),
                        start = mapPt(placed2D.last().x, placed2D.last().y),
                        end = mapPt(placed2D.first().x, placed2D.first().y),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
                    )
                }

                if (placed2D.size >= 2) {
                    for (op in openings) {
                        val a = placed2D.getOrNull(op.wallIndex) ?: continue
                        val b = placed2D.getOrNull((op.wallIndex + 1) % placed2D.size) ?: continue
                        val ox = a.x + (b.x - a.x) * op.positionRatio
                        val oy = a.y + (b.y - a.y) * op.positionRatio
                        drawCircle(
                            color = if (op.type.isDoor()) ArchitectAmber else PrecisionTeal,
                            radius = 4f,
                            center = mapPt(ox, oy)
                        )
                    }
                }

                if (liveReticle != null) {
                    val rp = mapPt(liveReticle.x, liveReticle.z)
                    if (placed2D.isNotEmpty()) {
                        drawLine(
                            color = ArchitectAmber,
                            start = mapPt(placed2D.last().x, placed2D.last().y),
                            end = rp,
                            strokeWidth = 2f,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f))
                        )
                    }
                    drawCircle(color = ArchitectAmber, radius = 4.5f, center = rp)
                }

                for (p in placed2D) {
                    drawCircle(color = InkWhite, radius = 3.5f, center = mapPt(p.x, p.y))
                }
            }

            Text(
                text = stringResource(R.string.ar_radar_stats, corners3D.size, areaText),
                style = MaterialTheme.typography.labelSmall,
                color = LaserCyan,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(bottom = 4.dp, start = 4.dp, end = 4.dp)
            )
        }
    }
}

@Composable
private fun CameraPermissionGate(
    onRequestPermission: () -> Unit,
    onSkipToBlueprint: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(24.dp),
        contentAlignment = Alignment.Center
    ) {
        ElevatedCard(
            shape = MaterialTheme.shapes.extraLarge,
            colors = CardDefaults.elevatedCardColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow
            ),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    modifier = Modifier.size(64.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.onPrimaryContainer,
                            modifier = Modifier.size(30.dp)
                        )
                    }
                }
                Text(
                    text = stringResource(R.string.camera_permission_title),
                    style = MaterialTheme.typography.titleLarge,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = stringResource(R.string.camera_permission_rationale),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onRequestPermission,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("grant_camera_permission_button")
                ) {
                    Icon(Icons.Default.CameraAlt, contentDescription = null)
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.grant_camera_permission))
                }
                TextButton(onClick = onSkipToBlueprint) {
                    Text(stringResource(R.string.ar_skip_to_blueprint))
                }
            }
        }
    }
}

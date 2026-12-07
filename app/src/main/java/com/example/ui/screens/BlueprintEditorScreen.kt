package com.example.ui.screens

import android.content.Intent
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.Redo
import androidx.compose.material.icons.automirrored.filled.RotateLeft
import androidx.compose.material.icons.automirrored.filled.RotateRight
import androidx.compose.material.icons.automirrored.filled.Undo
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CompareArrows
import androidx.compose.material.icons.filled.CropSquare
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.DoorFront
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.OpenWith
import androidx.compose.material.icons.filled.PanTool
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Straighten
import androidx.compose.material.icons.filled.Window
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.DoorSwing
import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.OpeningType
import com.example.domain.UnitSystem
import com.example.domain.WallOpening
import com.example.domain.isDoor
import com.example.export.ExportFileManager
import com.example.ui.BlueprintEditorState
import com.example.ui.components.BlueprintCanvas
import com.example.ui.components.ManualRoomDialog
import com.example.ui.components.MultiRoomAlignDialog
import com.example.ui.components.OpeningDialogRequest
import com.example.ui.components.OpeningEditorDialog
import com.example.ui.components.RoomNamePickerDialog
import com.example.ui.components.RoomPropertiesDialog
import com.example.util.findActivity
import com.example.util.labelRes
import kotlinx.coroutines.launch
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BlueprintEditorScreen(
    project: FloorplanProject?,
    editorState: BlueprintEditorState,
    recentRoomLabels: List<String>,
    unitSystem: UnitSystem,
    darkTheme: Boolean,
    onSelectRoomWall: (String?, Int?) -> Unit,
    onToggleDragMode: () -> Unit,
    onDragRoom: (String, Double, Double) -> Unit,
    onEndDragRoom: () -> Unit,
    onRotateRoom: (String, Double) -> Unit,
    onRenameRoom: (String, String) -> Unit,
    onUpdateRoomProps: (String, String, Double, Double) -> Unit,
    onDeleteRoom: (String) -> Unit,
    onResizeWall: (String, Int, Double) -> Unit,
    onAddOpening: (String, Int, OpeningType, Double, Double, Double, Double, DoorSwing) -> Unit,
    onUpdateOpening: (String, WallOpening) -> Unit,
    onDeleteOpening: (String, String) -> Unit,
    onAlignByDoor: (String, String, String, String) -> Boolean,
    onAlignByWall: (String, Int, String, Int) -> Boolean,
    onAutoAlignAllRooms: () -> Unit,
    onRectifyRoom90Deg: (String) -> Unit,
    onUndo: () -> Unit,
    onRedo: () -> Unit,
    onDismissAlignmentBanner: () -> Unit,
    onAddManualRoom: (String, Double, Double) -> Unit,
    onLaunchArScan: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showManualRoomDialog by remember { mutableStateOf(false) }
    var showAlignDialog by remember { mutableStateOf(false) }
    var showRenameRoomDialog by remember { mutableStateOf(false) }
    var showRoomPropsDialog by remember { mutableStateOf(false) }
    var showWallLengthDialog by remember { mutableStateOf(false) }
    var openingDialogMode by remember { mutableStateOf<OpeningDialogRequest?>(null) }

    val defaultRoomPrefix = stringResource(R.string.ar_default_room_prefix)

    if (project == null) {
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
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.blueprint_no_active_title),
                        style = MaterialTheme.typography.titleLarge,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = stringResource(R.string.blueprint_no_active_subtitle),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onLaunchArScan) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.nav_scan))
                        }
                        FilledTonalButton(onClick = { showManualRoomDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.blueprint_add_room))
                        }
                    }
                }
            }
        }
        if (showManualRoomDialog) {
            ManualRoomDialog(
                defaultName = "$defaultRoomPrefix 1",
                onDismiss = { showManualRoomDialog = false },
                onConfirm = { n, w, d ->
                    onAddManualRoom(n, w, d)
                    showManualRoomDialog = false
                }
            )
        }
        return
    }

    val selectedRoom = project.rooms.firstOrNull { it.id == editorState.selectedRoomId }
    val selectedWall = remember(selectedRoom, editorState.selectedWallIndex) {
        if (selectedRoom != null && editorState.selectedWallIndex != null) {
            FloorplanGeometry.worldWalls(selectedRoom).getOrNull(editorState.selectedWallIndex)
        } else {
            null
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // 1. Material 3 TopAppBar & Multi-Room Chip Strip
        Surface(
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 1.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth()) {
                TopAppBar(
                    title = {
                        Column {
                            Text(
                                text = project.name,
                                style = MaterialTheme.typography.titleMedium,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                            Text(
                                text = stringResource(
                                    R.string.blueprint_rooms_meta,
                                    project.rooms.size,
                                    FloorplanGeometry.formatArea(FloorplanGeometry.totalProjectAreaSqMeters(project), unitSystem)
                                ),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    },
                    actions = {
                        if (project.rooms.isNotEmpty()) {
                            IconButton(
                                onClick = {
                                    scope.launch {
                                        ExportFileManager.generateShareablePdfResult(context, project, unitSystem)
                                            .onSuccess { res ->
                                                val chooserTitle = context.getString(
                                                    R.string.blueprint_share_pdf_chooser,
                                                    res.metadata.scaleDenominator
                                                )
                                                val host = context.findActivity() ?: context
                                                host.startActivity(Intent.createChooser(res.shareIntent, chooserTitle))
                                            }
                                    }
                                },
                                modifier = Modifier.testTag("blueprint_quick_share_pdf_button")
                            ) {
                                Icon(
                                    Icons.Default.PictureAsPdf,
                                    contentDescription = stringResource(R.string.blueprint_share_pdf_cd),
                                    tint = MaterialTheme.colorScheme.primary
                                )
                            }
                        }
                        if (project.rooms.size >= 2) {
                            IconButton(
                                onClick = onAutoAlignAllRooms,
                                modifier = Modifier.testTag("blueprint_auto_align_all_button")
                            ) {
                                Icon(
                                    Icons.Default.AutoFixHigh,
                                    contentDescription = stringResource(R.string.blueprint_auto_snap),
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                            }
                            IconButton(
                                onClick = { showAlignDialog = true },
                                modifier = Modifier.testTag("blueprint_align_rooms_button")
                            ) {
                                Icon(
                                    Icons.Default.CompareArrows,
                                    contentDescription = stringResource(R.string.blueprint_align_rooms_cd)
                                )
                            }
                        }
                        FilledTonalButton(
                            onClick = { showManualRoomDialog = true },
                            modifier = Modifier
                                .padding(end = 8.dp)
                                .testTag("blueprint_add_room_button")
                        ) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.blueprint_room_short))
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surface
                    )
                )

                // Horizontal room selector chips
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState())
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    project.rooms.forEach { room ->
                        val isSelected = room.id == editorState.selectedRoomId
                        FilterChip(
                            selected = isSelected,
                            onClick = { onSelectRoomWall(room.id, null) },
                            label = {
                                Text(
                                    text = "${room.name} (${FloorplanGeometry.formatArea(FloorplanGeometry.areaSqMeters(room), unitSystem)})",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                    AssistChip(
                        onClick = onLaunchArScan,
                        label = { Text(stringResource(R.string.blueprint_add_ar_scan_chip), style = MaterialTheme.typography.labelSmall) },
                        leadingIcon = { Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(16.dp)) }
                    )
                }
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            }
        }

        // 2. Interactive 2D Blueprint CAD Viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            if (project.rooms.isEmpty()) {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(24.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(
                        text = stringResource(R.string.blueprint_empty_canvas_title),
                        style = MaterialTheme.typography.titleMedium
                    )
                    Text(
                        text = stringResource(R.string.blueprint_empty_canvas_subtitle),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        Button(onClick = onLaunchArScan) {
                            Icon(Icons.Default.CameraAlt, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.blueprint_scan_with_arcore))
                        }
                        FilledTonalButton(onClick = { showManualRoomDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(stringResource(R.string.blueprint_add_room))
                        }
                    }
                }
            } else {
                BlueprintCanvas(
                    project = project,
                    unitSystem = unitSystem,
                    darkMode = darkTheme,
                    interactive = true,
                    isDragRoomMode = editorState.isDragRoomMode,
                    selectedRoomId = editorState.selectedRoomId,
                    selectedWallIndex = editorState.selectedWallIndex,
                    snapGuides = editorState.activeSnapGuides,
                    onSelectRoomWall = onSelectRoomWall,
                    onDragRoom = onDragRoom,
                    onEndDragRoom = onEndDragRoom,
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("blueprint_cad_canvas")
                )

                // Floating M3 Pan vs Move Room (Magnetic Snap) Pill
                Surface(
                    color = if (editorState.isDragRoomMode) {
                        MaterialTheme.colorScheme.tertiaryContainer
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f)
                    },
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(
                        1.dp,
                        if (editorState.isDragRoomMode) MaterialTheme.colorScheme.tertiary else MaterialTheme.colorScheme.outlineVariant
                    ),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(12.dp)
                ) {
                    Row(
                        modifier = Modifier
                            .clickable(enabled = selectedRoom != null) { onToggleDragMode() }
                            .padding(horizontal = 12.dp, vertical = 10.dp)
                            .testTag("blueprint_drag_mode_toggle"),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Icon(
                            imageVector = if (editorState.isDragRoomMode) Icons.Default.OpenWith else Icons.Default.PanTool,
                            contentDescription = null,
                            tint = if (editorState.isDragRoomMode) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = if (editorState.isDragRoomMode) {
                                stringResource(R.string.blueprint_mode_dragging)
                            } else {
                                stringResource(R.string.blueprint_mode_pan_zoom)
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = if (editorState.isDragRoomMode) {
                                MaterialTheme.colorScheme.onTertiaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                    }
                }

                // Live Magnetic Snap Guide Pill or Auto-Alignment Result Banner
                val bannerText = editorState.activeSnapGuides.firstOrNull()?.label ?: editorState.alignmentBanner
                androidx.compose.animation.AnimatedVisibility(
                    visible = bannerText != null,
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .padding(12.dp)
                ) {
                    Surface(
                        color = MaterialTheme.colorScheme.tertiaryContainer,
                        shape = MaterialTheme.shapes.medium,
                        shadowElevation = 3.dp,
                        modifier = Modifier.testTag("blueprint_alignment_banner")
                    ) {
                        Row(
                            modifier = Modifier.padding(start = 12.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = bannerText.orEmpty(),
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onTertiaryContainer,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.weight(1f, fill = false)
                            )
                            if (editorState.alignmentBanner != null && editorState.activeSnapGuides.isEmpty()) {
                                IconButton(
                                    onClick = onDismissAlignmentBanner,
                                    modifier = Modifier.size(28.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Close,
                                        contentDescription = stringResource(R.string.action_dismiss),
                                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                                        modifier = Modifier.size(16.dp)
                                    )
                                }
                            }
                        }
                    }
                }

                // Floating M3 Command-Pattern Undo / Redo Pill
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.94f),
                    shape = MaterialTheme.shapes.medium,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                    shadowElevation = 3.dp,
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .padding(12.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        IconButton(
                            onClick = onUndo,
                            enabled = editorState.canUndo,
                            modifier = Modifier.testTag("blueprint_undo_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Undo,
                                contentDescription = editorState.nextUndoLabel?.let {
                                    stringResource(R.string.action_undo_named, it)
                                } ?: stringResource(R.string.action_undo),
                                tint = if (editorState.canUndo) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                }
                            )
                        }
                        IconButton(
                            onClick = onRedo,
                            enabled = editorState.canRedo,
                            modifier = Modifier.testTag("blueprint_redo_button")
                        ) {
                            Icon(
                                Icons.AutoMirrored.Filled.Redo,
                                contentDescription = editorState.nextRedoLabel?.let {
                                    stringResource(R.string.action_redo_named, it)
                                } ?: stringResource(R.string.action_redo),
                                tint = if (editorState.canRedo) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f)
                                }
                            )
                        }
                    }
                }
            }
        }

        // 3. Contextual Material 3 Bottom Inspector Bar
        Surface(
            color = MaterialTheme.colorScheme.surfaceContainer,
            tonalElevation = 3.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                when {
                    selectedRoom != null && selectedWall != null -> {
                        val wallOpenings = selectedRoom.openings.filter { it.wallIndex == selectedWall.wallIndex }
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(
                                            R.string.blueprint_wall_header,
                                            selectedRoom.name,
                                            selectedWall.wallIndex + 1
                                        ),
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.blueprint_wall_meta,
                                            FloorplanGeometry.formatLength(selectedWall.lengthMeters, unitSystem),
                                            wallOpenings.size
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    OutlinedButton(
                                        onClick = { showWallLengthDialog = true },
                                        modifier = Modifier.testTag("edit_wall_length_button")
                                    ) {
                                        Icon(Icons.Default.Straighten, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text(stringResource(R.string.blueprint_edit_length))
                                    }
                                    TextButton(onClick = { onSelectRoomWall(selectedRoom.id, null) }) {
                                        Text(stringResource(R.string.blueprint_room_short))
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        openingDialogMode = OpeningDialogRequest(
                                            roomId = selectedRoom.id,
                                            wallIndex = selectedWall.wallIndex,
                                            initialType = OpeningType.DOOR,
                                            existing = null
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("add_door_to_wall_button")
                                ) {
                                    Icon(Icons.Default.DoorFront, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.blueprint_add_door))
                                }
                                Button(
                                    onClick = {
                                        openingDialogMode = OpeningDialogRequest(
                                            roomId = selectedRoom.id,
                                            wallIndex = selectedWall.wallIndex,
                                            initialType = OpeningType.WINDOW,
                                            existing = null
                                        )
                                    },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("add_window_to_wall_button")
                                ) {
                                    Icon(Icons.Default.Window, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.blueprint_add_window))
                                }
                            }

                            if (wallOpenings.isNotEmpty()) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    wallOpenings.forEach { op ->
                                        FilterChip(
                                            selected = true,
                                            onClick = {
                                                openingDialogMode = OpeningDialogRequest(
                                                    roomId = selectedRoom.id,
                                                    wallIndex = selectedWall.wallIndex,
                                                    initialType = op.type,
                                                    existing = op
                                                )
                                            },
                                            label = {
                                                Text(
                                                    "${stringResource(op.type.labelRes())} (${FloorplanGeometry.formatLength(op.widthMeters, unitSystem)})",
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            },
                                            leadingIcon = {
                                                Icon(
                                                    if (op.type.isDoor()) Icons.Default.DoorFront else Icons.Default.Window,
                                                    contentDescription = null,
                                                    modifier = Modifier.size(15.dp)
                                                )
                                            }
                                        )
                                    }
                                }
                            }
                        }
                    }

                    selectedRoom != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = selectedRoom.name,
                                        style = MaterialTheme.typography.titleSmall,
                                        color = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.blueprint_room_meta,
                                            FloorplanGeometry.formatArea(FloorplanGeometry.areaSqMeters(selectedRoom), unitSystem),
                                            selectedRoom.rotationDeg.toInt()
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(
                                    onClick = { showRenameRoomDialog = true },
                                    modifier = Modifier.testTag("blueprint_rename_room_button")
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.Label,
                                        contentDescription = stringResource(R.string.blueprint_rename_room_cd),
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                }
                                IconButton(onClick = { showRoomPropsDialog = true }) {
                                    Icon(
                                        Icons.Default.Edit,
                                        contentDescription = stringResource(R.string.blueprint_edit_room_cd)
                                    )
                                }
                                IconButton(onClick = { onDeleteRoom(selectedRoom.id) }) {
                                    Icon(
                                        Icons.Default.DeleteOutline,
                                        contentDescription = stringResource(R.string.blueprint_delete_room_cd),
                                        tint = MaterialTheme.colorScheme.error
                                    )
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                FilledTonalButton(
                                    onClick = onToggleDragMode,
                                    modifier = Modifier.weight(1.2f)
                                ) {
                                    Icon(Icons.Default.OpenWith, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(
                                        text = if (editorState.isDragRoomMode) {
                                            stringResource(R.string.action_done)
                                        } else {
                                            stringResource(R.string.action_move)
                                        },
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                                OutlinedButton(
                                    onClick = { onRectifyRoom90Deg(selectedRoom.id) },
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("rectify_room_90_button")
                                ) {
                                    Icon(
                                        Icons.Default.CropSquare,
                                        contentDescription = stringResource(R.string.blueprint_square_90_cd),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text("90°")
                                }
                                OutlinedButton(
                                    onClick = { onRotateRoom(selectedRoom.id, -15.0) },
                                    modifier = Modifier.weight(0.95f)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.RotateLeft,
                                        contentDescription = stringResource(R.string.blueprint_rotate_left_cd),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text("15°")
                                }
                                OutlinedButton(
                                    onClick = { onRotateRoom(selectedRoom.id, 90.0) },
                                    modifier = Modifier.weight(0.95f)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.RotateRight,
                                        contentDescription = stringResource(R.string.blueprint_rotate_right_cd),
                                        modifier = Modifier.size(15.dp)
                                    )
                                    Text("90°")
                                }
                            }
                        }
                    }

                    else -> {
                        Text(
                            text = stringResource(R.string.blueprint_tip_idle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
                        )
                    }
                }
            }
        }
    }

    // ---- Dialogs ----

    if (showManualRoomDialog) {
        ManualRoomDialog(
            defaultName = "$defaultRoomPrefix ${project.rooms.size + 1}",
            onDismiss = { showManualRoomDialog = false },
            onConfirm = { name, w, d ->
                onAddManualRoom(name, w, d)
                showManualRoomDialog = false
            }
        )
    }

    if (showAlignDialog && project.rooms.size >= 2) {
        MultiRoomAlignDialog(
            rooms = project.rooms,
            onDismiss = { showAlignDialog = false },
            onAlignByDoor = { mRoom, mOp, aRoom, aOp ->
                onAlignByDoor(mRoom, mOp, aRoom, aOp)
                showAlignDialog = false
            },
            onAlignByWall = { mRoom, mWall, aRoom, aWall ->
                onAlignByWall(mRoom, mWall, aRoom, aWall)
                showAlignDialog = false
            }
        )
    }

    if (showRenameRoomDialog && selectedRoom != null) {
        RoomNamePickerDialog(
            initialName = selectedRoom.name,
            fallbackName = selectedRoom.name,
            title = stringResource(R.string.room_label_assign_title),
            confirmLabel = stringResource(R.string.action_save),
            recentSavedLabels = recentRoomLabels,
            onDismiss = { showRenameRoomDialog = false },
            onConfirm = { newLabel ->
                onRenameRoom(selectedRoom.id, newLabel)
                showRenameRoomDialog = false
            }
        )
    }

    if (showRoomPropsDialog && selectedRoom != null) {
        RoomPropertiesDialog(
            room = selectedRoom,
            onDismiss = { showRoomPropsDialog = false },
            onConfirm = { name, ceilH, wallT ->
                onUpdateRoomProps(selectedRoom.id, name, ceilH, wallT)
                showRoomPropsDialog = false
            }
        )
    }

    if (showWallLengthDialog && selectedRoom != null && selectedWall != null) {
        var lenText by remember(selectedWall.lengthMeters) {
            mutableStateOf(String.format(Locale.US, "%.2f", selectedWall.lengthMeters))
        }
        AlertDialog(
            onDismissRequest = { showWallLengthDialog = false },
            title = { Text(stringResource(R.string.blueprint_wall_length_dialog_title, selectedWall.wallIndex + 1)) },
            text = {
                OutlinedTextField(
                    value = lenText,
                    onValueChange = { lenText = it },
                    label = { Text(stringResource(R.string.blueprint_wall_length_field)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                Button(onClick = {
                    val v = lenText.toDoubleOrNull()
                    if (v != null && v > 0.2) {
                        onResizeWall(selectedRoom.id, selectedWall.wallIndex, v)
                    }
                    showWallLengthDialog = false
                }) { Text(stringResource(R.string.action_apply)) }
            },
            dismissButton = {
                TextButton(onClick = { showWallLengthDialog = false }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }

    openingDialogMode?.let { req ->
        OpeningEditorDialog(
            request = req,
            onDismiss = { openingDialogMode = null },
            onSaveNew = { type, width, height, sill, ratio, swing ->
                onAddOpening(req.roomId, req.wallIndex, type, width, height, sill, ratio, swing)
                openingDialogMode = null
            },
            onUpdateExisting = { updated ->
                onUpdateOpening(req.roomId, updated)
                openingDialogMode = null
            },
            onDelete = { opId ->
                onDeleteOpening(req.roomId, opId)
                openingDialogMode = null
            }
        )
    }
}

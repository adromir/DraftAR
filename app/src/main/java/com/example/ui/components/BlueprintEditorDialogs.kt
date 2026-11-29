package com.example.ui.components

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExposedDropdownMenuBox
import androidx.compose.material3.ExposedDropdownMenuDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuAnchorType
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.domain.DoorSwing
import com.example.domain.OpeningType
import com.example.domain.Room
import com.example.domain.WallOpening
import com.example.domain.isDoor
import com.example.util.labelRes
import java.util.Locale

data class OpeningDialogRequest(
    val roomId: String,
    val wallIndex: Int,
    val initialType: OpeningType,
    val existing: WallOpening?
)

@Composable
fun OpeningEditorDialog(
    request: OpeningDialogRequest,
    onDismiss: () -> Unit,
    onSaveNew: (OpeningType, Double, Double, Double, Double, DoorSwing) -> Unit,
    onUpdateExisting: (WallOpening) -> Unit,
    onDelete: (String) -> Unit
) {
    val existing = request.existing
    var type by remember { mutableStateOf(existing?.type ?: request.initialType) }
    var widthStr by remember { mutableStateOf(String.format(Locale.US, "%.2f", existing?.widthMeters ?: type.defaultWidthM)) }
    var heightStr by remember { mutableStateOf(String.format(Locale.US, "%.2f", existing?.heightMeters ?: type.defaultHeightM)) }
    var sillStr by remember { mutableStateOf(String.format(Locale.US, "%.2f", existing?.sillHeightMeters ?: type.defaultSillM)) }
    var positionRatio by remember { mutableDoubleStateOf(existing?.positionRatio ?: 0.5) }
    var swing by remember { mutableStateOf(existing?.swing ?: DoorSwing.INWARD_LEFT) }

    val availableTypes = if (request.initialType.isDoor()) {
        listOf(OpeningType.DOOR, OpeningType.DOUBLE_DOOR, OpeningType.SLIDING_DOOR)
    } else {
        listOf(OpeningType.WINDOW, OpeningType.FLOOR_TO_CEILING_WINDOW)
    }

    val titleTarget = stringResource(type.labelRes())

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (existing == null) {
                    stringResource(R.string.blueprint_add_opening_title, titleTarget)
                } else {
                    stringResource(R.string.blueprint_edit_opening_title, titleTarget)
                }
            )
        },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    availableTypes.forEach { option ->
                        FilterChip(
                            selected = type == option,
                            onClick = {
                                type = option
                                if (existing == null) {
                                    widthStr = String.format(Locale.US, "%.2f", option.defaultWidthM)
                                    heightStr = String.format(Locale.US, "%.2f", option.defaultHeightM)
                                    sillStr = String.format(Locale.US, "%.2f", option.defaultSillM)
                                }
                            },
                            label = { Text(stringResource(option.labelRes()), style = MaterialTheme.typography.labelSmall) }
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = widthStr,
                        onValueChange = { widthStr = it },
                        label = { Text(stringResource(R.string.blueprint_field_width_m)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = heightStr,
                        onValueChange = { heightStr = it },
                        label = { Text(stringResource(R.string.blueprint_field_height_m)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }

                if (!type.isDoor()) {
                    OutlinedTextField(
                        value = sillStr,
                        onValueChange = { sillStr = it },
                        label = { Text(stringResource(R.string.blueprint_field_sill_m)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                    )
                } else if (type != OpeningType.SLIDING_DOOR) {
                    Text(
                        text = stringResource(R.string.blueprint_swing_direction),
                        style = MaterialTheme.typography.labelMedium
                    )
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        DoorSwing.entries.forEach { sw ->
                            FilterChip(
                                selected = swing == sw,
                                onClick = { swing = sw },
                                label = { Text(stringResource(sw.labelRes()), style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }

                Text(
                    text = stringResource(R.string.blueprint_position_along_wall, (positionRatio * 100).toInt()),
                    style = MaterialTheme.typography.labelMedium
                )
                Slider(
                    value = positionRatio.toFloat(),
                    onValueChange = { positionRatio = it.toDouble() },
                    valueRange = 0.12f..0.88f
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                val w = widthStr.toDoubleOrNull() ?: type.defaultWidthM
                val h = heightStr.toDoubleOrNull() ?: type.defaultHeightM
                val s = sillStr.toDoubleOrNull() ?: type.defaultSillM
                if (existing != null) {
                    onUpdateExisting(
                        existing.copy(
                            type = type,
                            widthMeters = w,
                            heightMeters = h,
                            sillHeightMeters = s,
                            positionRatio = positionRatio,
                            swing = swing
                        )
                    )
                } else {
                    onSaveNew(type, w, h, s, positionRatio, swing)
                }
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            Row {
                if (existing != null) {
                    TextButton(onClick = { onDelete(existing.id) }) {
                        Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error)
                    }
                }
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MultiRoomAlignDialog(
    rooms: List<Room>,
    onDismiss: () -> Unit,
    onAlignByDoor: (String, String, String, String) -> Unit,
    onAlignByWall: (String, Int, String, Int) -> Unit
) {
    var alignMode by remember { mutableIntStateOf(0) } // 0 = Shared Doorway, 1 = Shared Wall
    var anchorRoomIdx by remember { mutableIntStateOf(0) }
    var movingRoomIdx by remember { mutableIntStateOf(if (rooms.size > 1) 1 else 0) }
    var anchorWallIdx by remember { mutableIntStateOf(0) }
    var movingWallIdx by remember { mutableIntStateOf(0) }

    val anchorRoom = rooms[anchorRoomIdx.coerceIn(rooms.indices)]
    val movingRoom = rooms[movingRoomIdx.coerceIn(rooms.indices)]
    val anchorDoors = anchorRoom.openings.filter { it.type.isDoor() }
    val movingDoors = movingRoom.openings.filter { it.type.isDoor() }
    var selectedAnchorDoorIdx by remember(anchorRoom.id) { mutableIntStateOf(0) }
    var selectedMovingDoorIdx by remember(movingRoom.id) { mutableIntStateOf(0) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blueprint_align_dialog_title)) },
        text = {
            Column(
                modifier = Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                    SegmentedButton(
                        selected = alignMode == 0,
                        onClick = { alignMode = 0 },
                        shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2)
                    ) {
                        Text(
                            text = stringResource(R.string.blueprint_align_shared_door),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    SegmentedButton(
                        selected = alignMode == 1,
                        onClick = { alignMode = 1 },
                        shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2)
                    ) {
                        Text(
                            text = stringResource(R.string.blueprint_align_shared_wall),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }

                M3DropdownSelector(
                    label = stringResource(R.string.blueprint_align_anchor_room),
                    items = rooms.map { it.name },
                    selectedIndex = anchorRoomIdx,
                    onSelect = {
                        anchorRoomIdx = it
                        anchorWallIdx = 0
                    }
                )
                M3DropdownSelector(
                    label = stringResource(R.string.blueprint_align_moving_room),
                    items = rooms.map { it.name },
                    selectedIndex = movingRoomIdx,
                    onSelect = {
                        movingRoomIdx = it
                        movingWallIdx = 0
                    }
                )

                if (anchorRoom.id == movingRoom.id) {
                    Text(
                        text = stringResource(R.string.blueprint_align_same_room_error),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error
                    )
                } else if (alignMode == 0) {
                    if (anchorDoors.isEmpty() || movingDoors.isEmpty()) {
                        Text(
                            text = stringResource(R.string.blueprint_align_need_doors),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.tertiary
                        )
                    } else {
                        val anchorDoorLabels = anchorDoors.mapIndexed { idx, op ->
                            stringResource(R.string.blueprint_align_door_item, idx + 1, op.wallIndex + 1)
                        }
                        val movingDoorLabels = movingDoors.mapIndexed { idx, op ->
                            stringResource(R.string.blueprint_align_door_item, idx + 1, op.wallIndex + 1)
                        }
                        M3DropdownSelector(
                            label = stringResource(R.string.blueprint_align_anchor_door, anchorRoom.name),
                            items = anchorDoorLabels,
                            selectedIndex = selectedAnchorDoorIdx.coerceIn(anchorDoors.indices),
                            onSelect = { selectedAnchorDoorIdx = it }
                        )
                        M3DropdownSelector(
                            label = stringResource(R.string.blueprint_align_connecting_door, movingRoom.name),
                            items = movingDoorLabels,
                            selectedIndex = selectedMovingDoorIdx.coerceIn(movingDoors.indices),
                            onSelect = { selectedMovingDoorIdx = it }
                        )
                    }
                } else {
                    val anchorWallLabels = anchorRoom.corners.indices.map {
                        stringResource(R.string.blueprint_align_wall_item, it + 1)
                    }
                    val movingWallLabels = movingRoom.corners.indices.map {
                        stringResource(R.string.blueprint_align_wall_item, it + 1)
                    }
                    M3DropdownSelector(
                        label = stringResource(R.string.blueprint_align_anchor_wall, anchorRoom.name),
                        items = anchorWallLabels,
                        selectedIndex = anchorWallIdx.coerceIn(anchorRoom.corners.indices),
                        onSelect = { anchorWallIdx = it }
                    )
                    M3DropdownSelector(
                        label = stringResource(R.string.blueprint_align_mating_wall, movingRoom.name),
                        items = movingWallLabels,
                        selectedIndex = movingWallIdx.coerceIn(movingRoom.corners.indices),
                        onSelect = { movingWallIdx = it }
                    )
                }
            }
        },
        confirmButton = {
            val canConfirm = anchorRoom.id != movingRoom.id &&
                (alignMode == 1 || (anchorDoors.isNotEmpty() && movingDoors.isNotEmpty()))
            Button(
                enabled = canConfirm,
                onClick = {
                    if (alignMode == 0) {
                        val aDoor = anchorDoors[selectedAnchorDoorIdx.coerceIn(anchorDoors.indices)]
                        val mDoor = movingDoors[selectedMovingDoorIdx.coerceIn(movingDoors.indices)]
                        onAlignByDoor(movingRoom.id, mDoor.id, anchorRoom.id, aDoor.id)
                    } else {
                        onAlignByWall(movingRoom.id, movingWallIdx, anchorRoom.id, anchorWallIdx)
                    }
                },
                modifier = Modifier.testTag("confirm_align_rooms_button")
            ) {
                Text(stringResource(R.string.blueprint_snap_align_cta))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun M3DropdownSelector(
    label: String,
    items: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit
) {
    var expanded by remember { mutableStateOf(false) }
    ExposedDropdownMenuBox(
        expanded = expanded,
        onExpandedChange = { expanded = !expanded },
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedTextField(
            value = items.getOrElse(selectedIndex) { "" },
            onValueChange = {},
            readOnly = true,
            label = { Text(label) },
            trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded = expanded) },
            colors = ExposedDropdownMenuDefaults.outlinedTextFieldColors(),
            modifier = Modifier
                .menuAnchor(MenuAnchorType.PrimaryNotEditable)
                .fillMaxWidth()
        )
        ExposedDropdownMenu(
            expanded = expanded,
            onDismissRequest = { expanded = false }
        ) {
            items.forEachIndexed { idx, text ->
                DropdownMenuItem(
                    text = { Text(text) },
                    onClick = {
                        onSelect(idx)
                        expanded = false
                    }
                )
            }
        }
    }
}

@Composable
fun ManualRoomDialog(
    defaultName: String,
    onDismiss: () -> Unit,
    onConfirm: (String, Double, Double) -> Unit
) {
    var name by remember { mutableStateOf(defaultName) }
    var widthStr by remember { mutableStateOf("4.20") }
    var depthStr by remember { mutableStateOf("3.60") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blueprint_manual_room_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.ar_room_name_dialog_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = widthStr,
                        onValueChange = { widthStr = it },
                        label = { Text(stringResource(R.string.blueprint_field_width_m)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = depthStr,
                        onValueChange = { depthStr = it },
                        label = { Text(stringResource(R.string.blueprint_field_depth_m)) },
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onConfirm(
                        name.ifBlank { defaultName },
                        widthStr.toDoubleOrNull() ?: 4.0,
                        depthStr.toDoubleOrNull() ?: 3.5
                    )
                },
                modifier = Modifier.testTag("confirm_add_manual_room_button")
            ) {
                Text(stringResource(R.string.blueprint_add_room))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

@Composable
fun RoomPropertiesDialog(
    room: Room,
    onDismiss: () -> Unit,
    onConfirm: (String, Double, Double) -> Unit
) {
    var name by remember { mutableStateOf(room.name) }
    var ceilingStr by remember { mutableStateOf(String.format(Locale.US, "%.2f", room.ceilingHeightMeters)) }
    var wallStr by remember { mutableStateOf(String.format(Locale.US, "%.2f", room.wallThicknessMeters)) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.blueprint_room_props_title)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.ar_room_name_dialog_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = ceilingStr,
                    onValueChange = { ceilingStr = it },
                    label = { Text(stringResource(R.string.blueprint_field_ceiling_m)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = wallStr,
                    onValueChange = { wallStr = it },
                    label = { Text(stringResource(R.string.blueprint_field_wall_thick_m)) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            Button(onClick = {
                onConfirm(
                    name,
                    ceilingStr.toDoubleOrNull() ?: room.ceilingHeightMeters,
                    wallStr.toDoubleOrNull() ?: room.wallThicknessMeters
                )
            }) { Text(stringResource(R.string.action_save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(stringResource(R.string.action_cancel)) }
        }
    )
}

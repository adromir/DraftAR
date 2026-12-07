package com.example.ui.components

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Balcony
import androidx.compose.material.icons.filled.Bathtub
import androidx.compose.material.icons.filled.Bed
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Desk
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Kitchen
import androidx.compose.material.icons.filled.MeetingRoom
import androidx.compose.material.icons.filled.Restaurant
import androidx.compose.material.icons.filled.Weekend
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SuggestionChip
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.RoomLabelValidator

enum class RoomLabelPreset(
    @StringRes val labelRes: Int,
    val icon: ImageVector
) {
    KITCHEN(R.string.room_preset_kitchen, Icons.Default.Kitchen),
    BEDROOM(R.string.room_preset_bedroom, Icons.Default.Bed),
    LIVING_ROOM(R.string.room_preset_living_room, Icons.Default.Weekend),
    BATHROOM(R.string.room_preset_bathroom, Icons.Default.Bathtub),
    HALLWAY(R.string.room_preset_hallway, Icons.Default.MeetingRoom),
    OFFICE(R.string.room_preset_office, Icons.Default.Desk),
    DINING_ROOM(R.string.room_preset_dining_room, Icons.Default.Restaurant),
    BALCONY(R.string.room_preset_balcony, Icons.Default.Balcony)
}

/**
 * Material Design 3 dialog allowing users to assign a preset or custom room label
 * (e.g. "Kitchen", "Bedroom") and persist it to the local Room database.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun RoomNamePickerDialog(
    initialName: String,
    fallbackName: String,
    title: String,
    confirmLabel: String,
    recentSavedLabels: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var draftName by remember(initialName) { mutableStateOf(initialName) }

    val presetPairs = RoomLabelPreset.entries.map { preset ->
        preset to stringResource(preset.labelRes)
    }
    val presetLowercase = remember(presetPairs) {
        presetPairs.map { it.second.lowercase() }.toSet()
    }
    val customRecentLabels = remember(recentSavedLabels, presetLowercase) {
        recentSavedLabels
            .map { it.trim() }
            .filter { it.isNotEmpty() && it.lowercase() !in presetLowercase }
            .distinctBy { it.lowercase() }
            .take(8)
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        icon = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.Label,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary
            )
        },
        title = { Text(text = title, style = MaterialTheme.typography.headlineSmall) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    text = stringResource(R.string.room_label_assign_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )

                OutlinedTextField(
                    value = draftName,
                    onValueChange = { draftName = it.take(RoomLabelValidator.MAX_LABEL_LENGTH) },
                    label = { Text(stringResource(R.string.ar_room_label_field)) },
                    placeholder = { Text(stringResource(R.string.ar_room_label_placeholder)) },
                    singleLine = true,
                    trailingIcon = {
                        if (draftName.isNotEmpty()) {
                            IconButton(onClick = { draftName = "" }) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = stringResource(R.string.action_clear)
                                )
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("room_label_input")
                )

                Text(
                    text = stringResource(R.string.room_label_presets_heading),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary
                )

                FlowRow(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    presetPairs.forEach { (preset, localizedLabel) ->
                        val isSelected = draftName.trim().equals(localizedLabel, ignoreCase = true)
                        FilterChip(
                            selected = isSelected,
                            onClick = { draftName = localizedLabel },
                            leadingIcon = {
                                Icon(
                                    imageVector = preset.icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp)
                                )
                            },
                            label = { Text(localizedLabel, style = MaterialTheme.typography.labelMedium) },
                            modifier = Modifier.testTag("room_preset_${preset.name.lowercase()}")
                        )
                    }
                }

                if (customRecentLabels.isNotEmpty()) {
                    Text(
                        text = stringResource(R.string.room_label_recent_heading),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    FlowRow(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        customRecentLabels.forEach { savedLabel ->
                            SuggestionChip(
                                onClick = { draftName = savedLabel },
                                icon = {
                                    Icon(
                                        imageVector = Icons.Default.History,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp)
                                    )
                                },
                                label = { Text(savedLabel, style = MaterialTheme.typography.labelSmall) }
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val normalized = RoomLabelValidator.normalizeLabel(draftName, fallbackName)
                    onConfirm(normalized)
                },
                modifier = Modifier.testTag("confirm_room_label_button")
            ) {
                Text(confirmLabel)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.action_cancel))
            }
        }
    )
}

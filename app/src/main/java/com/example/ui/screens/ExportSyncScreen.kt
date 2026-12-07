package com.example.ui.screens

import android.content.Intent
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.Code
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Lan
import androidx.compose.material.icons.filled.PictureAsPdf
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.outlined.ColorLens
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.AppPreferences
import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.ServerConfig
import com.example.domain.SyncLogEntry
import com.example.domain.UnitSystem
import com.example.domain.isDoor
import com.example.export.ExportFileManager
import com.example.export.PdfExportOptions
import com.example.export.PdfFloorplanExporter
import com.example.export.PdfScaleMode
import com.example.ui.ExportSyncUiState
import com.example.ui.components.AppUpdatesCard
import com.example.ui.components.openVerifiedGitHubUrl
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.update.GitHubReleaseInfo
import com.example.update.UpdateCheckResult
import com.example.util.ThemeMode
import com.example.util.findActivity
import com.example.util.labelRes
import com.example.util.localizedLabel
import kotlinx.coroutines.launch
import java.text.DateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportSyncScreen(
    activeProject: FloorplanProject?,
    preferences: AppPreferences,
    syncUiState: ExportSyncUiState,
    syncLogs: List<SyncLogEntry>,
    updateState: UpdateCheckResult,
    onUnitSystemChange: (UnitSystem) -> Unit,
    onThemeModeChange: (ThemeMode) -> Unit,
    onDynamicColorChange: (Boolean) -> Unit,
    onGitHubRepoChange: (String) -> Unit,
    onAutoCheckUpdatesChange: (Boolean) -> Unit,
    onCheckForUpdates: (String) -> Unit,
    onOpenReleaseNotes: (GitHubReleaseInfo, String) -> Unit,
    onSaveServerConfig: (ServerConfig) -> Unit,
    onTestConnection: (ServerConfig) -> Unit,
    onSendToDesktop: (ServerConfig) -> Unit,
    onBuildDxfPreview: (FloorplanProject) -> String,
    onBuildJsonPreview: (FloorplanProject) -> String,
    onExportFeedback: (String) -> Unit,
    onClearSyncLogs: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val scrollBehavior = TopAppBarDefaults.pinnedScrollBehavior()

    var baseUrl by remember(preferences.serverConfig.baseUrl) { mutableStateOf(preferences.serverConfig.baseUrl) }
    var endpointPath by remember(preferences.serverConfig.endpointPath) { mutableStateOf(preferences.serverConfig.endpointPath) }
    var healthPath by remember(preferences.serverConfig.healthPath) { mutableStateOf(preferences.serverConfig.healthPath) }
    var apiKey by remember(preferences.serverConfig.apiKey) { mutableStateOf(preferences.serverConfig.apiKey) }
    var includeDxf by remember(preferences.serverConfig.includeDxfInJson) { mutableStateOf(preferences.serverConfig.includeDxfInJson) }

    var previewTitle by remember { mutableStateOf<String?>(null) }
    var previewContent by remember { mutableStateOf("") }
    var selectedScaleMode by remember { mutableStateOf(PdfScaleMode.AUTO_STANDARD) }
    var pdfShowGrid by remember { mutableStateOf(true) }
    var pdfShowDimensions by remember { mutableStateOf(true) }
    var pdfShowTags by remember { mutableStateOf(true) }

    fun currentPdfOptions() = PdfExportOptions(
        scaleMode = selectedScaleMode,
        showGrid = pdfShowGrid,
        showDimensions = pdfShowDimensions,
        showOpeningTags = pdfShowTags
    )

    fun currentServerConfig() = ServerConfig(
        baseUrl = baseUrl,
        endpointPath = endpointPath,
        healthPath = healthPath,
        apiKey = apiKey,
        includeDxfInJson = includeDxf
    )

    // Zero-permission Storage Access Framework launchers for saving PDF & DXF files
    val savePdfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/pdf")
    ) { uri ->
        val project = activeProject ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch {
                val res = ExportFileManager.writePdfToUri(
                    context = context,
                    uri = uri,
                    project = project,
                    unitSystem = preferences.unitSystem,
                    options = currentPdfOptions()
                )
                onExportFeedback(
                    res.fold(
                        { meta ->
                            context.getString(
                                R.string.export_pdf_saved_msg,
                                meta.scaleDenominator,
                                meta.roomCount,
                                meta.doorCount,
                                meta.windowCount
                            )
                        },
                        {
                            context.getString(
                                R.string.export_pdf_failed_msg,
                                it.message.orEmpty()
                            )
                        }
                    )
                )
            }
        }
    }

    val saveDxfLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/dxf")
    ) { uri ->
        val project = activeProject ?: return@rememberLauncherForActivityResult
        if (uri != null) {
            scope.launch {
                val res = ExportFileManager.writeDxfToUri(context, uri, project, preferences.unitSystem)
                onExportFeedback(
                    res.fold(
                        { context.getString(R.string.export_dxf_saved_msg) },
                        { context.getString(R.string.export_dxf_failed_msg, it.message.orEmpty()) }
                    )
                )
            }
        }
    }

    Scaffold(
        modifier = modifier
            .fillMaxSize()
            .nestedScroll(scrollBehavior.nestedScrollConnection),
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = stringResource(R.string.export_top_title),
                        style = MaterialTheme.typography.titleLarge,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                },
                scrollBehavior = scrollBehavior,
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.surface,
                    scrolledContainerColor = MaterialTheme.colorScheme.surfaceContainer
                )
            )
        }
    ) { innerPadding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding),
            contentAlignment = Alignment.TopCenter
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .widthIn(max = 720.dp),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                // 1. Active Floorplan Summary Card
                item(key = "active_summary") {
                    ElevatedCard(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.elevatedCardColors(
                            containerColor = MaterialTheme.colorScheme.primaryContainer
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.export_summary_badge),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                            )
                            if (activeProject == null) {
                                Text(
                                    text = stringResource(R.string.export_no_active_title),
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = stringResource(R.string.export_no_active_subtitle),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.82f)
                                )
                            } else {
                                val totalArea = FloorplanGeometry.totalProjectAreaSqMeters(activeProject)
                                val doors = activeProject.rooms.sumOf { r -> r.openings.count { it.type.isDoor() } }
                                val windows = activeProject.rooms.sumOf { r -> r.openings.count { !it.type.isDoor() } }
                                Text(
                                    text = activeProject.name,
                                    style = MaterialTheme.typography.titleLarge,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer
                                )
                                Text(
                                    text = stringResource(
                                        R.string.export_project_stats,
                                        activeProject.rooms.size,
                                        FloorplanGeometry.formatArea(totalArea, preferences.unitSystem),
                                        doors,
                                        windows
                                    ),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f)
                                )
                            }
                        }
                    }
                }

                // 2. Appearance & Units Card (Material Design 3)
                item(key = "appearance_units_prefs") {
                    OutlinedCard(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.export_prefs_title),
                                style = MaterialTheme.typography.titleMedium
                            )

                            // Theme Mode Segmented Control (System / Light / Dark)
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.DarkMode,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(R.string.theme_mode_title),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    ThemeMode.entries.forEachIndexed { index, mode ->
                                        SegmentedButton(
                                            selected = preferences.themeMode == mode,
                                            onClick = { onThemeModeChange(mode) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = ThemeMode.entries.size
                                            ),
                                            modifier = Modifier.testTag("settings_theme_${mode.name.lowercase()}")
                                        ) {
                                            Text(
                                                text = stringResource(mode.labelRes),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }

                            // Material You Dynamic Color (Android 12+)
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                                HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.ColorLens,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.tertiary
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = stringResource(R.string.dynamic_color_title),
                                            style = MaterialTheme.typography.bodyLarge
                                        )
                                        Text(
                                            text = stringResource(R.string.dynamic_color_subtitle),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    Switch(
                                        checked = preferences.dynamicColor,
                                        onCheckedChange = onDynamicColorChange,
                                        modifier = Modifier.testTag("settings_dynamic_color_switch")
                                    )
                                }
                            }

                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

                            // Measurement Units Segmented Control
                            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                                ) {
                                    Icon(
                                        imageVector = Icons.Outlined.Straighten,
                                        contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary
                                    )
                                    Text(
                                        text = stringResource(R.string.export_units_label),
                                        style = MaterialTheme.typography.bodyLarge
                                    )
                                }
                                SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
                                    UnitSystem.entries.forEachIndexed { index, u ->
                                        SegmentedButton(
                                            selected = preferences.unitSystem == u,
                                            onClick = { onUnitSystemChange(u) },
                                            shape = SegmentedButtonDefaults.itemShape(
                                                index = index,
                                                count = UnitSystem.entries.size
                                            ),
                                            modifier = Modifier.testTag("settings_unit_${u.name.lowercase()}")
                                        ) {
                                            Text(
                                                text = stringResource(u.labelRes()),
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                // 3. Vector PDF & AutoCAD DXF File Exports
                item(key = "file_exports") {
                    OutlinedCard(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.PictureAsPdf,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.tertiary
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.export_files_title),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = stringResource(R.string.export_files_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            val canExport = activeProject != null && activeProject.rooms.isNotEmpty()
                            val computedScale = remember(activeProject, selectedScaleMode) {
                                activeProject?.let { PdfFloorplanExporter.computeExactScaleDenominator(it, selectedScaleMode) } ?: 100
                            }

                            // Architectural Scale Selector
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    text = stringResource(R.string.export_pdf_scale_info, computedScale),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.primary
                                )
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    PdfScaleMode.entries.forEach { mode ->
                                        FilterChip(
                                            selected = selectedScaleMode == mode,
                                            onClick = { selectedScaleMode = mode },
                                            label = {
                                                Text(
                                                    text = mode.localizedLabel(context),
                                                    style = MaterialTheme.typography.labelSmall
                                                )
                                            },
                                            modifier = Modifier.testTag("pdf_scale_${mode.name.lowercase()}")
                                        )
                                    }
                                }
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .horizontalScroll(rememberScrollState()),
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    FilterChip(
                                        selected = pdfShowGrid,
                                        onClick = { pdfShowGrid = !pdfShowGrid },
                                        label = { Text(stringResource(R.string.export_opt_grid), style = MaterialTheme.typography.labelSmall) }
                                    )
                                    FilterChip(
                                        selected = pdfShowDimensions,
                                        onClick = { pdfShowDimensions = !pdfShowDimensions },
                                        label = { Text(stringResource(R.string.export_opt_dimensions), style = MaterialTheme.typography.labelSmall) }
                                    )
                                    FilterChip(
                                        selected = pdfShowTags,
                                        onClick = { pdfShowTags = !pdfShowTags },
                                        label = { Text(stringResource(R.string.export_opt_tags), style = MaterialTheme.typography.labelSmall) }
                                    )
                                }
                            }

                            // PDF Export Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Button(
                                    onClick = {
                                        activeProject?.let { savePdfLauncher.launch(ExportFileManager.suggestedPdfName(it)) }
                                    },
                                    enabled = canExport,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_save_pdf_button")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_save_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                FilledTonalButton(
                                    onClick = {
                                        val proj = activeProject ?: return@FilledTonalButton
                                        scope.launch {
                                            ExportFileManager.generateShareablePdfResult(
                                                context = context,
                                                project = proj,
                                                unitSystem = preferences.unitSystem,
                                                options = currentPdfOptions()
                                            )
                                                .onSuccess { result ->
                                                    onExportFeedback(
                                                        context.getString(
                                                            R.string.export_pdf_ready_msg,
                                                            result.metadata.scaleDenominator
                                                        )
                                                    )
                                                    val chooserTitle = context.getString(R.string.export_share_pdf_title)
                                                    val launcherContext = context.findActivity() ?: context
                                                    launcherContext.startActivity(
                                                        Intent.createChooser(result.shareIntent, chooserTitle)
                                                    )
                                                }
                                                .onFailure {
                                                    onExportFeedback(
                                                        context.getString(
                                                            R.string.export_share_pdf_failed_msg,
                                                            it.message.orEmpty()
                                                        )
                                                    )
                                                }
                                        }
                                    },
                                    enabled = canExport,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_share_pdf_button")
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_share_pdf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            // DXF CAD Export Row
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                FilledTonalButton(
                                    onClick = {
                                        activeProject?.let { saveDxfLauncher.launch(ExportFileManager.suggestedDxfName(it)) }
                                    },
                                    enabled = canExport,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_save_dxf_button")
                                ) {
                                    Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_save_dxf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        val proj = activeProject ?: return@OutlinedButton
                                        scope.launch {
                                            ExportFileManager.createShareableDxf(context, proj, preferences.unitSystem)
                                                .onSuccess { intent ->
                                                    val chooserTitle = context.getString(R.string.export_share_dxf_title)
                                                    val launcherContext = context.findActivity() ?: context
                                                    launcherContext.startActivity(Intent.createChooser(intent, chooserTitle))
                                                }
                                                .onFailure {
                                                    onExportFeedback(
                                                        context.getString(
                                                            R.string.export_share_dxf_failed_msg,
                                                            it.message.orEmpty()
                                                        )
                                                    )
                                                }
                                        }
                                    },
                                    enabled = canExport,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("export_share_dxf_button")
                                ) {
                                    Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_share_dxf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }

                            // Live DXF / JSON Inspector buttons
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        activeProject?.let {
                                            previewTitle = context.getString(
                                                R.string.export_dxf_preview_title,
                                                ExportFileManager.suggestedDxfName(it)
                                            )
                                            previewContent = onBuildDxfPreview(it)
                                        }
                                    },
                                    enabled = canExport,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_inspect_dxf), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                                OutlinedButton(
                                    onClick = {
                                        activeProject?.let {
                                            previewTitle = context.getString(R.string.export_json_preview_title)
                                            previewContent = onBuildJsonPreview(it)
                                        }
                                    },
                                    enabled = activeProject != null,
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Icon(Icons.Default.Code, contentDescription = null, modifier = Modifier.size(16.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_inspect_json), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }

                // 4. Desktop Application REST API Sync Card
                item(key = "desktop_rest_sync") {
                    OutlinedCard(
                        shape = MaterialTheme.shapes.large,
                        colors = CardDefaults.outlinedCardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow
                        ),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Computer,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary
                                )
                                Column {
                                    Text(
                                        text = stringResource(R.string.export_server_title),
                                        style = MaterialTheme.typography.titleMedium
                                    )
                                    Text(
                                        text = stringResource(R.string.export_server_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }

                            OutlinedTextField(
                                value = baseUrl,
                                onValueChange = { baseUrl = it },
                                label = { Text(stringResource(R.string.export_field_base_url)) },
                                placeholder = { Text("http://192.168.1.100:8080") },
                                singleLine = true,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("desktop_server_url_input")
                            )

                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                OutlinedTextField(
                                    value = endpointPath,
                                    onValueChange = { endpointPath = it },
                                    label = { Text(stringResource(R.string.export_field_post_path)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1.4f)
                                )
                                OutlinedTextField(
                                    value = healthPath,
                                    onValueChange = { healthPath = it },
                                    label = { Text(stringResource(R.string.export_field_health_path)) },
                                    singleLine = true,
                                    modifier = Modifier.weight(1f)
                                )
                            }

                            OutlinedTextField(
                                value = apiKey,
                                onValueChange = { apiKey = it },
                                label = { Text(stringResource(R.string.export_field_api_key)) },
                                singleLine = true,
                                modifier = Modifier.fillMaxWidth()
                            )

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = stringResource(R.string.export_embed_dxf_title),
                                        style = MaterialTheme.typography.bodyMedium
                                    )
                                    Text(
                                        text = stringResource(R.string.export_embed_dxf_subtitle),
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = includeDxf,
                                    onCheckedChange = {
                                        includeDxf = it
                                        onSaveServerConfig(currentServerConfig().copy(includeDxfInJson = it))
                                    }
                                )
                            }

                            // Test Result Pill
                            syncUiState.lastTestResult?.let { testRes ->
                                val containerColor = if (testRes.success) {
                                    MaterialTheme.colorScheme.secondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.errorContainer
                                }
                                val contentColor = if (testRes.success) {
                                    MaterialTheme.colorScheme.onSecondaryContainer
                                } else {
                                    MaterialTheme.colorScheme.onErrorContainer
                                }
                                Surface(
                                    color = containerColor,
                                    shape = MaterialTheme.shapes.medium,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Row(
                                        modifier = Modifier.padding(12.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                                    ) {
                                        Icon(
                                            imageVector = if (testRes.success) Icons.Default.CheckCircle else Icons.Default.ErrorOutline,
                                            contentDescription = null,
                                            tint = contentColor,
                                            modifier = Modifier.size(18.dp)
                                        )
                                        Text(
                                            text = "${testRes.message} (${testRes.latencyMs} ms)",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = contentColor
                                        )
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { onTestConnection(currentServerConfig()) },
                                    enabled = !syncUiState.isTestingConnection,
                                    modifier = Modifier
                                        .weight(1f)
                                        .testTag("test_desktop_connection_button")
                                ) {
                                    if (syncUiState.isTestingConnection) {
                                        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                                    } else {
                                        Icon(Icons.Default.Lan, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(stringResource(R.string.export_test_server), maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }

                                Button(
                                    onClick = { onSendToDesktop(currentServerConfig()) },
                                    enabled = activeProject != null && !syncUiState.isSyncing,
                                    modifier = Modifier
                                        .weight(1.2f)
                                        .testTag("send_plan_rest_api_button")
                                ) {
                                    if (syncUiState.isSyncing) {
                                        CircularProgressIndicator(
                                            modifier = Modifier.size(16.dp),
                                            strokeWidth = 2.dp,
                                            color = MaterialTheme.colorScheme.onPrimary
                                        )
                                    } else {
                                        Icon(Icons.Default.CloudUpload, contentDescription = null, modifier = Modifier.size(18.dp))
                                    }
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = stringResource(R.string.export_send_plan),
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                    }
                }

                // 5. App Updates via GitHub Releases
                item(key = "app_updates") {
                    AppUpdatesCard(
                        githubRepo = preferences.githubRepo,
                        autoCheckUpdates = preferences.autoCheckUpdates,
                        updateState = updateState,
                        onGitHubRepoCommit = onGitHubRepoChange,
                        onAutoCheckUpdatesChange = onAutoCheckUpdatesChange,
                        onCheckForUpdates = onCheckForUpdates,
                        onDownloadUpdate = { release ->
                            if (!openVerifiedGitHubUrl(context, release.preferredOpenUrl)) {
                                onExportFeedback(context.getString(R.string.update_error_open_browser))
                            }
                        },
                        onOpenReleaseNotes = onOpenReleaseNotes
                    )
                }

                // 6. Desktop REST Transfer Log History
                if (syncLogs.isNotEmpty()) {
                    item(key = "sync_log_header") {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = stringResource(R.string.export_sync_history_title),
                                style = MaterialTheme.typography.titleMedium
                            )
                            TextButton(onClick = onClearSyncLogs) {
                                Text(stringResource(R.string.action_clear))
                            }
                        }
                    }

                    items(syncLogs, key = { it.id }) { log ->
                        SyncLogRow(log)
                    }
                }

                item { Spacer(Modifier.height(16.dp)) }
            }
        }
    }

    previewTitle?.let { title ->
        AlertDialog(
            onDismissRequest = { previewTitle = null },
            title = { Text(title, style = MaterialTheme.typography.titleMedium) },
            text = {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(340.dp)
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(12.dp)
                            .verticalScroll(rememberScrollState())
                            .horizontalScroll(rememberScrollState())
                    ) {
                        Text(
                            text = previewContent.take(12000),
                            fontFamily = JetBrainsMonoFontFamily,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                    }
                }
            },
            confirmButton = {
                Button(onClick = { previewTitle = null }) {
                    Text(stringResource(R.string.action_close))
                }
            }
        )
    }
}

@Composable
private fun SyncLogRow(entry: SyncLogEntry) {
    val context = LocalContext.current
    val locale = remember(context.resources.configuration) {
        context.resources.configuration.locales.get(0) ?: Locale.getDefault()
    }
    val tint = if (entry.success) {
        MaterialTheme.colorScheme.primary
    } else {
        MaterialTheme.colorScheme.error
    }
    val timeStr = remember(entry.timestamp, locale) {
        DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.MEDIUM, locale).format(Date(entry.timestamp))
    }
    val statusText = if (entry.statusCode > 0) {
        "HTTP ${entry.statusCode}"
    } else {
        stringResource(R.string.export_network_error)
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(10.dp)
                    .clip(CircleShape)
                    .background(tint)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "${entry.projectName} • $statusText",
                    style = MaterialTheme.typography.titleSmall
                )
                Text(
                    text = entry.targetUrl,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = "${entry.message} • ${entry.latencyMs} ms • $timeStr",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }
}

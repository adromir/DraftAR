package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.annotation.StringRes
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Architecture
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.FolderCopy
import androidx.compose.material.icons.filled.ViewInAr
import androidx.compose.material.icons.outlined.Architecture
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.FolderCopy
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.example.ui.FloorplanViewModel
import com.example.ui.components.UpdateAvailableBanner
import com.example.ui.components.UpdateAvailableDialog
import com.example.ui.components.openVerifiedGitHubUrl
import com.example.ui.screens.ArScanScreen
import com.example.ui.screens.BlueprintEditorScreen
import com.example.ui.screens.ExportSyncScreen
import com.example.ui.screens.ProjectsScreen
import com.example.ui.theme.DraftArTheme
import com.example.ui.theme.resolveDarkTheme
import com.example.update.GitHubReleaseInfo
import com.example.update.UpdateCheckResult
import com.example.util.ThemeMode
import com.example.util.findActivity

private const val ROUTE_PROJECTS = "projects"
private const val ROUTE_AR_SCAN = "ar_scan"
private const val ROUTE_BLUEPRINT = "blueprint"
private const val ROUTE_EXPORT_SYNC = "export_sync"

private data class NavDestinationItem(
    val route: String,
    @StringRes val labelRes: Int,
    val selectedIcon: ImageVector,
    val unselectedIcon: ImageVector,
    val testTag: String
)

private val TopLevelDestinations = listOf(
    NavDestinationItem(
        route = ROUTE_PROJECTS,
        labelRes = R.string.nav_projects,
        selectedIcon = Icons.Filled.FolderCopy,
        unselectedIcon = Icons.Outlined.FolderCopy,
        testTag = "nav_projects"
    ),
    NavDestinationItem(
        route = ROUTE_AR_SCAN,
        labelRes = R.string.nav_scan,
        selectedIcon = Icons.Filled.ViewInAr,
        unselectedIcon = Icons.Outlined.ViewInAr,
        testTag = "nav_ar_scan"
    ),
    NavDestinationItem(
        route = ROUTE_BLUEPRINT,
        labelRes = R.string.nav_blueprint,
        selectedIcon = Icons.Filled.Architecture,
        unselectedIcon = Icons.Outlined.Architecture,
        testTag = "nav_blueprint"
    ),
    NavDestinationItem(
        route = ROUTE_EXPORT_SYNC,
        labelRes = R.string.nav_export,
        selectedIcon = Icons.Filled.CloudUpload,
        unselectedIcon = Icons.Outlined.CloudUpload,
        testTag = "nav_export_sync"
    )
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            DraftArRootApp()
        }
    }
}

@Composable
fun DraftArRootApp(
    viewModel: FloorplanViewModel = viewModel()
) {
    val projects by viewModel.projects.collectAsStateWithLifecycle()
    val activeProject by viewModel.activeProject.collectAsStateWithLifecycle()
    val preferences by viewModel.preferences.collectAsStateWithLifecycle()
    val arScanState by viewModel.arScanState.collectAsStateWithLifecycle()
    val editorState by viewModel.editorState.collectAsStateWithLifecycle()
    val exportSyncState by viewModel.exportSyncState.collectAsStateWithLifecycle()
    val syncLogs by viewModel.syncLogs.collectAsStateWithLifecycle()
    val recentRoomLabels by viewModel.recentRoomLabels.collectAsStateWithLifecycle()
    val updateState by viewModel.updateState.collectAsStateWithLifecycle()
    val dismissedUpdateTag by viewModel.dismissedUpdateTag.collectAsStateWithLifecycle()

    var updateDialogPayload by remember { mutableStateOf<Pair<GitHubReleaseInfo, String>?>(null) }

    val context = LocalContext.current
    val darkTheme = resolveDarkTheme(preferences.themeMode)

    // Keep system status bar & navigation bar icon contrast synced with Light/Dark theme
    DisposableEffect(context, darkTheme) {
        val activity = context.findActivity() as? ComponentActivity
        activity?.enableEdgeToEdge(
            statusBarStyle = if (darkTheme) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            },
            navigationBarStyle = if (darkTheme) {
                SystemBarStyle.dark(Color.TRANSPARENT)
            } else {
                SystemBarStyle.light(Color.TRANSPARENT, Color.TRANSPARENT)
            }
        )
        onDispose {}
    }

    val navController = rememberNavController()
    val navBackStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = navBackStackEntry?.destination?.route ?: ROUTE_PROJECTS
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(exportSyncState.snackbarMessage) {
        val msg = exportSyncState.snackbarMessage
        if (msg != null) {
            snackbarHostState.showSnackbar(msg)
            viewModel.consumeExportSnackbar()
        }
    }

    fun navigateToTab(route: String) {
        navController.navigate(route) {
            popUpTo(navController.graph.findStartDestination().id) {
                saveState = true
            }
            launchSingleTop = true
            restoreState = true
        }
    }

    fun cycleThemeMode() {
        val next = when (preferences.themeMode) {
            ThemeMode.SYSTEM -> ThemeMode.LIGHT
            ThemeMode.LIGHT -> ThemeMode.DARK
            ThemeMode.DARK -> ThemeMode.SYSTEM
        }
        viewModel.setThemeMode(next)
    }

    DraftArTheme(
        themeMode = preferences.themeMode,
        dynamicColor = preferences.dynamicColor
    ) {
        BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val useRail = maxWidth >= 600.dp

                Scaffold(
                    contentWindowInsets = WindowInsets.safeDrawing,
                    snackbarHost = { SnackbarHost(snackbarHostState) },
                    bottomBar = {
                        if (!useRail) {
                            NavigationBar(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                TopLevelDestinations.forEach { dest ->
                                    val selected = currentRoute == dest.route
                                    val label = stringResource(dest.labelRes)
                                    NavigationBarItem(
                                        selected = selected,
                                        onClick = { navigateToTab(dest.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag(dest.testTag)
                                    )
                                }
                            }
                        }
                    }
                ) { innerPadding ->
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(innerPadding)
                    ) {
                        if (useRail) {
                            NavigationRail(
                                containerColor = MaterialTheme.colorScheme.surfaceContainer
                            ) {
                                TopLevelDestinations.forEach { dest ->
                                    val selected = currentRoute == dest.route
                                    val label = stringResource(dest.labelRes)
                                    NavigationRailItem(
                                        selected = selected,
                                        onClick = { navigateToTab(dest.route) },
                                        icon = {
                                            Icon(
                                                imageVector = if (selected) dest.selectedIcon else dest.unselectedIcon,
                                                contentDescription = label
                                            )
                                        },
                                        label = {
                                            Text(
                                                text = label,
                                                style = MaterialTheme.typography.labelSmall,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis
                                            )
                                        },
                                        modifier = Modifier.testTag(dest.testTag)
                                    )
                                }
                            }
                        }

                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxSize()
                        ) {
                            val availableUpdate = updateState as? UpdateCheckResult.UpdateAvailable
                            if (availableUpdate != null &&
                                availableUpdate.release.tagName != dismissedUpdateTag
                            ) {
                                UpdateAvailableBanner(
                                    release = availableUpdate.release,
                                    onOpenUpdateDialog = {
                                        updateDialogPayload = availableUpdate.release to availableUpdate.currentVersion
                                    },
                                    onDismiss = {
                                        viewModel.dismissUpdateBanner(availableUpdate.release.tagName)
                                    }
                                )
                            }

                            NavHost(
                                navController = navController,
                                startDestination = ROUTE_PROJECTS,
                                modifier = Modifier
                                    .weight(1f)
                                    .fillMaxSize()
                            ) {
                            composable(ROUTE_PROJECTS) {
                                ProjectsScreen(
                                    projects = projects,
                                    activeProjectId = activeProject?.id,
                                    unitSystem = preferences.unitSystem,
                                    darkTheme = darkTheme,
                                    themeMode = preferences.themeMode,
                                    onCycleThemeMode = ::cycleThemeMode,
                                    onCreateProject = { name, level, desc ->
                                        viewModel.createProject(name, level, desc)
                                        navigateToTab(ROUTE_AR_SCAN)
                                    },
                                    onOpenBlueprint = { id ->
                                        viewModel.selectProject(id)
                                        navigateToTab(ROUTE_BLUEPRINT)
                                    },
                                    onStartArScan = { id ->
                                        viewModel.selectProject(id)
                                        navigateToTab(ROUTE_AR_SCAN)
                                    },
                                    onDeleteProject = { id -> viewModel.deleteProject(id) }
                                )
                            }

                            composable(ROUTE_AR_SCAN) {
                                ArScanScreen(
                                    activeProject = activeProject,
                                    scanState = arScanState,
                                    recentRoomLabels = recentRoomLabels,
                                    unitSystem = preferences.unitSystem,
                                    snapOrthogonal = preferences.snapOrthogonal,
                                    onTrackingUpdate = viewModel::onArTrackingUpdate,
                                    onSelectToolMode = viewModel::setArToolMode,
                                    onRenameRoom = viewModel::setArRoomName,
                                    onUpdateOpeningConfig = viewModel::setArOpeningConfig,
                                    onToggleSnapOrtho = viewModel::setSnapOrthogonal,
                                    onPlacePoint = viewModel::placePointAtReticle,
                                    onUndo = viewModel::undoLastArPoint,
                                    onRedo = viewModel::redoLastArPoint,
                                    onClear = viewModel::clearCurrentArScan,
                                    onFinishRoom = { assignedLabel ->
                                        if (viewModel.finishCurrentRoomScan(assignedLabel)) {
                                            navigateToTab(ROUTE_BLUEPRINT)
                                        }
                                    },
                                    onGoToBlueprint = { navigateToTab(ROUTE_BLUEPRINT) }
                                )
                            }

                            composable(ROUTE_BLUEPRINT) {
                                BlueprintEditorScreen(
                                    project = activeProject,
                                    editorState = editorState,
                                    recentRoomLabels = recentRoomLabels,
                                    unitSystem = preferences.unitSystem,
                                    darkTheme = darkTheme,
                                    onSelectRoomWall = viewModel::selectRoom,
                                    onToggleDragMode = viewModel::toggleDragRoomMode,
                                    onDragRoom = viewModel::dragRoomWithSnap,
                                    onEndDragRoom = viewModel::endRoomDrag,
                                    onRotateRoom = viewModel::rotateRoom,
                                    onRenameRoom = viewModel::renameRoom,
                                    onUpdateRoomProps = viewModel::updateRoomProperties,
                                    onDeleteRoom = viewModel::deleteRoom,
                                    onResizeWall = viewModel::resizeWall,
                                    onAddOpening = viewModel::addOpeningToWall,
                                    onUpdateOpening = viewModel::updateOpening,
                                    onDeleteOpening = viewModel::deleteOpening,
                                    onAlignByDoor = viewModel::alignRoomsByDoor,
                                    onAlignByWall = viewModel::alignRoomsByWall,
                                    onAutoAlignAllRooms = { viewModel.autoAlignAllRoomsCohesively(rectifyCornersFirst = true) },
                                    onRectifyRoom90Deg = viewModel::rectifyRoomCorners90Deg,
                                    onUndo = viewModel::undoBlueprintAction,
                                    onRedo = viewModel::redoBlueprintAction,
                                    onDismissAlignmentBanner = viewModel::dismissAlignmentBanner,
                                    onAddManualRoom = viewModel::addMeasuredRoomManual,
                                    onLaunchArScan = { navigateToTab(ROUTE_AR_SCAN) }
                                )
                            }

                            composable(ROUTE_EXPORT_SYNC) {
                                ExportSyncScreen(
                                    activeProject = activeProject,
                                    preferences = preferences,
                                    syncUiState = exportSyncState,
                                    syncLogs = syncLogs,
                                    updateState = updateState,
                                    onUnitSystemChange = viewModel::setUnitSystem,
                                    onThemeModeChange = viewModel::setThemeMode,
                                    onDynamicColorChange = viewModel::setDynamicColor,
                                    onGitHubRepoChange = viewModel::setGitHubRepo,
                                    onAutoCheckUpdatesChange = viewModel::setAutoCheckUpdates,
                                    onCheckForUpdates = { repo -> viewModel.checkForUpdates(repoOverride = repo) },
                                    onOpenReleaseNotes = { release, currentVer ->
                                        updateDialogPayload = release to currentVer
                                    },
                                    onSaveServerConfig = viewModel::saveServerConfig,
                                    onTestConnection = viewModel::testDesktopConnection,
                                    onSendToDesktop = viewModel::sendActiveProjectToDesktop,
                                    onBuildDxfPreview = viewModel::generateDxfPreview,
                                    onBuildJsonPreview = viewModel::generateJsonPreview,
                                    onExportFeedback = viewModel::showExportMessage,
                                    onClearSyncLogs = viewModel::clearSyncLogs
                                )
                            }
                        }
                        }
                    }
                }

                updateDialogPayload?.let { (release, currentVer) ->
                    UpdateAvailableDialog(
                        currentVersion = currentVer,
                        release = release,
                        onDownloadClick = {
                            if (!openVerifiedGitHubUrl(context, release.preferredOpenUrl)) {
                                viewModel.showExportMessage(context.getString(R.string.update_error_open_browser))
                            }
                            updateDialogPayload = null
                        },
                        onViewOnGitHubClick = {
                            if (!openVerifiedGitHubUrl(context, release.htmlUrl)) {
                                viewModel.showExportMessage(context.getString(R.string.update_error_open_browser))
                            }
                            updateDialogPayload = null
                        },
                        onDismiss = { updateDialogPayload = null }
                    )
                }
            }
        }
    }

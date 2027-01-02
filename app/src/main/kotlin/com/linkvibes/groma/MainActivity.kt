package com.linkvibes.groma

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.slideOutVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.linkvibes.groma.ar.ArCoreSupportStatus
import com.linkvibes.groma.ui.components.ExportBottomSheet
import com.linkvibes.groma.ui.components.FloatingGlassNavigationBar
import com.linkvibes.groma.ui.components.PlanComparisonDialog
import com.linkvibes.groma.ui.screens.ArScannerScreen
import com.linkvibes.groma.ui.screens.FloorPlan2DScreen
import com.linkvibes.groma.ui.screens.Model3DScreen
import com.linkvibes.groma.ui.screens.ProjectsScreen
import com.linkvibes.groma.ui.theme.RoomScanProTheme
import com.linkvibes.groma.ui.theme.SpatialColors
import com.linkvibes.groma.ui.viewmodel.AppTab
import com.linkvibes.groma.ui.viewmodel.RoomScanViewModel
import com.linkvibes.groma.ui.viewmodel.ScannerMode
import kotlinx.coroutines.delay

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            ),
            navigationBarStyle = SystemBarStyle.light(
                android.graphics.Color.TRANSPARENT,
                android.graphics.Color.TRANSPARENT
            )
        )
        setContent {
            val viewModel: RoomScanViewModel = viewModel()
            val state by viewModel.uiState.collectAsStateWithLifecycle()

            RoomScanProTheme(darkTheme = state.isDarkTheme) {
                RoomScanApp(
                    viewModel = viewModel,
                    onSystemBarDarkModeChanged = { dark ->
                        val style = if (dark) {
                            SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
                        } else {
                            SystemBarStyle.light(
                                android.graphics.Color.TRANSPARENT,
                                android.graphics.Color.TRANSPARENT
                            )
                        }
                        enableEdgeToEdge(statusBarStyle = style, navigationBarStyle = style)
                    }
                )
            }
        }
    }
}

@Composable
private fun RoomScanApp(
    viewModel: RoomScanViewModel,
    onSystemBarDarkModeChanged: (Boolean) -> Unit
) {
    val palette = SpatialColors.current
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val lifecycleOwner = LocalLifecycleOwner.current
    val isLiveArView = state.selectedTab == AppTab.SCANNER &&
        state.scan.mode == ScannerMode.ARCORE &&
        state.capabilities.arCoreStatus == ArCoreSupportStatus.READY
    val useDarkSystemBars = isLiveArView || state.isDarkTheme

    // Re-check ARCore availability when returning from background (e.g. after installing
    // Google Play Services for AR from Play Store) or if still in CHECKING state.
    DisposableEffect(lifecycleOwner) {
        var wasPaused = false
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_PAUSE -> wasPaused = true
                Lifecycle.Event.ON_RESUME -> {
                    if (wasPaused || viewModel.uiState.value.capabilities.arCoreStatus == ArCoreSupportStatus.CHECKING) {
                        wasPaused = false
                        viewModel.refreshCapabilities()
                    }
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    LaunchedEffect(useDarkSystemBars) {
        onSystemBarDarkModeChanged(useDarkSystemBars)
    }

    LaunchedEffect(state.statusBanner) {
        if (state.statusBanner != null) {
            delay(3200)
            viewModel.clearStatusBanner()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(if (isLiveArView) Color.Black else palette.canvasBg)
            .statusBarsPadding()
    ) {
        AnimatedContent(
            targetState = state.selectedTab,
            transitionSpec = {
                val direction = if (targetState.ordinal >= initialState.ordinal) 1 else -1
                (fadeIn(animationSpec = tween(260)) +
                    scaleIn(
                        initialScale = 0.975f,
                        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessMediumLow)
                    ) +
                    slideInHorizontally(
                        initialOffsetX = { fullWidth -> direction * (fullWidth / 16) },
                        animationSpec = spring(dampingRatio = 0.86f, stiffness = Spring.StiffnessMediumLow)
                    )) togetherWith
                    (fadeOut(animationSpec = tween(180)) +
                        slideOutHorizontally(
                            targetOffsetX = { fullWidth -> -direction * (fullWidth / 20) },
                            animationSpec = tween(200)
                        ))
            },
            label = "tab_content"
        ) { tab ->
            when (tab) {
                AppTab.PROJECTS -> ProjectsScreen(
                    state = state,
                    onSelectProject = viewModel::selectProject,
                    onCreateProject = viewModel::createNewProject,
                    onSelectRoom = { roomId, destTab ->
                        if (destTab == AppTab.FLOORPLAN) viewModel.setShowWholeHouseIn2D(false)
                        if (destTab == AppTab.VIEWER_3D) viewModel.setShowWholeHouseIn3D(false)
                        viewModel.selectRoom(roomId, destTab)
                    },
                    onDeleteRoom = viewModel::deleteRoom,
                    onRestoreDemo = viewModel::restoreDemoRooms,
                    onStartScan = { viewModel.selectTab(AppTab.SCANNER) },
                    onToggleUnits = viewModel::toggleUnitSystem,
                    onToggleDarkTheme = viewModel::toggleDarkTheme,
                    onOpenExport = { viewModel.setExportSheetVisible(true) },
                    onOpenWholeHouse2D = {
                        viewModel.setShowWholeHouseIn2D(true)
                        viewModel.selectTab(AppTab.FLOORPLAN)
                    },
                    onOpenWholeHouse3D = {
                        viewModel.setShowWholeHouseIn3D(true)
                        viewModel.selectTab(AppTab.VIEWER_3D)
                    }
                )

                AppTab.SCANNER -> ArScannerScreen(
                    state = state,
                    onArSessionStarted = viewModel::onArSessionStarted,
                    onArSessionClosed = viewModel::onArSessionClosed,
                    onArCoreFrameUpdate = viewModel::onArCoreFrameUpdate,
                    onAnchorCornerAdded = viewModel::onAnchorCornerAdded,
                    onExactCornerAnchored = viewModel::onExactCornerAnchored,
                    onTruncatedAfterCorner = viewModel::onTruncatedAfterCorner,
                    onAllAnchorsRealigned = viewModel::onAllAnchorsRealigned,
                    onAutoCornersApplied = viewModel::onAutoCornersApplied,
                    onAutoCornersMerged = viewModel::onAutoCornersMerged,
                    onAnchorPlaceRejected = viewModel::onAnchorPlaceRejected,
                    onCloseArPerimeter = viewModel::closeArPerimeter,
                    onPlaceManualCorner = viewModel::placeCornerManual,
                    onAddOpening = viewModel::addOpeningOnLastScannedWall,
                    onUndo = viewModel::undoLastCorner,
                    onReset = viewModel::resetScan,
                    onToggleSnap90 = viewModel::toggleSnap90,
                    onSelectGuideMode = viewModel::selectGuideMode,
                    onSelectMode = viewModel::selectScannerMode,
                    onSetCeilingHeight = viewModel::setScanCeilingHeight,
                    onSetManualFloorPlan = viewModel::setManualFloorPlanOverlay,
                    onToggleFloorPlanVisibility = viewModel::toggleFloorPlanOverlayVisibility,
                    onSetFloorPlanOpacity = viewModel::setFloorPlanOverlayOpacity,
                    onRemoveManualFloorPlan = viewModel::removeManualFloorPlanOverlay,
                    onStartPlanGuide = viewModel::startPlanGuide,
                    onClearPlanGuide = viewModel::clearPlanGuide,
                    onDismissWallDiscrepancy = viewModel::dismissWallDiscrepancy,
                    onRedoLastCornerForDiscrepancy = viewModel::redoLastCornerForDiscrepancy,
                    onShowMessage = viewModel::showTransientMessage,
                    onSaveRoom = { override -> viewModel.saveScannedRoom(override) },
                    onExitArScanner = { viewModel.selectTab(AppTab.PROJECTS) }
                )

                AppTab.FLOORPLAN -> FloorPlan2DScreen(
                    state = state,
                    onSetWholeHouse = viewModel::setShowWholeHouseIn2D,
                    onSelectRoom = { viewModel.selectRoom(it) },
                    onUpdateWallLength = viewModel::updateWallLength,
                    onBeginRoomEdit = viewModel::pushRoomEditSnapshot,
                    onMoveRoomCorner = viewModel::moveRoomCorner,
                    onMoveRoomWallParallel = viewModel::moveRoomWallParallel,
                    onRemoveRoomCorner = viewModel::removeRoomCorner,
                    onInsertCornerOnWall = viewModel::insertCornerOnWall,
                    onSquareUpRoom = viewModel::squareUpRoomTo90,
                    onUndoRoomEdit = viewModel::undoLastRoomEdit,
                    onAddOpening = viewModel::addOpeningToWall,
                    onOpenExport = { viewModel.setExportSheetVisible(true) }
                )

                AppTab.VIEWER_3D -> Model3DScreen(
                    state = state,
                    onSetWholeHouse = viewModel::setShowWholeHouseIn3D,
                    onSetRenderMode = viewModel::setRender3DMode,
                    onToggleCeiling = viewModel::toggleCeiling3D,
                    onToggleFurniture = viewModel::toggleFurniture3D,
                    onToggleAutoOrbit = viewModel::toggleAutoOrbit3D,
                    onOpenExport = { viewModel.setExportSheetVisible(true) }
                )
            }
        }

        // Point #5: Hide FloatingGlassNavigationBar while the live ARCore scanner is open (single menu!)
        if (!isLiveArView) {
            FloatingGlassNavigationBar(
                selectedTab = state.selectedTab,
                onSelectTab = viewModel::selectTab,
                forceDarkGlass = false,
                modifier = Modifier.align(Alignment.BottomCenter)
            )
        }

        // Dynamic Island-style Floating Spring Banner
        AnimatedVisibility(
            visible = state.statusBanner != null,
            enter = fadeIn(tween(220)) + slideInVertically(
                initialOffsetY = { -it },
                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
            ),
            exit = fadeOut(tween(180)) + slideOutVertically(targetOffsetY = { -it }),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = if (isLiveArView) 62.dp else 10.dp, start = 20.dp, end = 20.dp)
        ) {
            Surface(
                modifier = Modifier.shadow(12.dp, RoundedCornerShape(999.dp)),
                shape = RoundedCornerShape(999.dp),
                color = if (palette.isDark) Color(0xFFF2F2F7) else Color(0xFF1D1D1F),
                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.14f))
            ) {
                Text(
                    text = state.statusBanner.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (palette.isDark) Color(0xFF111216) else Color.White,
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 10.dp)
                )
            }
        }
    }

    if (state.showExportSheet && state.activeProject != null) {
        ExportBottomSheet(
            projectName = state.activeProject!!.name,
            selectedRoomName = state.selectedRoom?.name,
            lastExport = state.lastExportResult,
            onDismiss = { viewModel.setExportSheetVisible(false) },
            onExport = { format, onlyRoom ->
                viewModel.exportAndShare(format, onlyRoom)
            }
        )
    }

    // Tappa B Point #8: Wall-by-wall comparison table shown automatically after saving a plan-guided room
    state.lastPlanComparison?.let { summary ->
        PlanComparisonDialog(
            summary = summary,
            onDismiss = { viewModel.dismissPlanComparison() }
        )
    }
}

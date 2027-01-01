package com.alessandro.roomscanpro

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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import com.alessandro.roomscanpro.ui.components.ExportBottomSheet
import com.alessandro.roomscanpro.ui.components.FloatingGlassNavigationBar
import com.alessandro.roomscanpro.ui.screens.ArScannerScreen
import com.alessandro.roomscanpro.ui.screens.FloorPlan2DScreen
import com.alessandro.roomscanpro.ui.screens.Model3DScreen
import com.alessandro.roomscanpro.ui.screens.ProjectsScreen
import com.alessandro.roomscanpro.ui.theme.RoomScanProTheme
import com.alessandro.roomscanpro.ui.theme.SpatialColors
import com.alessandro.roomscanpro.ui.viewmodel.AppTab
import com.alessandro.roomscanpro.ui.viewmodel.RoomScanViewModel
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
            RoomScanProTheme {
                RoomScanApp(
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
    onSystemBarDarkModeChanged: (Boolean) -> Unit,
    viewModel: RoomScanViewModel = viewModel()
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val isDarkScanner = state.selectedTab == AppTab.SCANNER

    LaunchedEffect(isDarkScanner) {
        onSystemBarDarkModeChanged(isDarkScanner)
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
            .background(if (isDarkScanner) SpatialColors.ScannerBgBot else SpatialColors.CanvasBg)
            .statusBarsPadding()
    ) {
        // Silky Apple-style directional spring transitions between tabs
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
                    onUpdateAim = viewModel::updateScanAim,
                    onPlaceCorner = viewModel::placeCornerAtReticle,
                    onAddOpening = viewModel::addOpeningOnLastScannedWall,
                    onUndo = viewModel::undoLastCorner,
                    onReset = viewModel::resetScan,
                    onToggleSnap90 = viewModel::toggleSnap90,
                    onSetBackgroundMode = viewModel::setScannerBackgroundMode,
                    onSetCeilingHeight = viewModel::setScanCeilingHeight,
                    onRunAutoScan = viewModel::runQuickAutoScan,
                    onSaveRoom = viewModel::saveScannedRoom
                )

                AppTab.FLOORPLAN -> FloorPlan2DScreen(
                    state = state,
                    onSetWholeHouse = viewModel::setShowWholeHouseIn2D,
                    onSelectRoom = { viewModel.selectRoom(it) },
                    onUpdateWallLength = viewModel::updateWallLength,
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

        // Apple Floating Liquid-Glass Navigation Bar
        FloatingGlassNavigationBar(
            selectedTab = state.selectedTab,
            onSelectTab = viewModel::selectTab,
            darkGlass = isDarkScanner,
            modifier = Modifier.align(Alignment.BottomCenter)
        )

        // Dynamic Island-inspired Floating Spring Toast Banner
        AnimatedVisibility(
            visible = state.statusBanner != null,
            enter = fadeIn(tween(220)) + slideInVertically(
                initialOffsetY = { -it },
                animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessMedium)
            ),
            exit = fadeOut(tween(180)) + slideOutVertically(targetOffsetY = { -it }),
            modifier = Modifier
                .align(Alignment.TopCenter)
                .padding(top = 10.dp, start = 20.dp, end = 20.dp)
        ) {
            Surface(
                modifier = Modifier.shadow(12.dp, RoundedCornerShape(999.dp)),
                shape = RoundedCornerShape(999.dp),
                color = SpatialColors.InkPrimary,
                border = BorderStroke(0.6.dp, Color.White.copy(alpha = 0.14f))
            ) {
                Text(
                    text = state.statusBanner.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White,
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
}

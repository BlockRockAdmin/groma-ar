package com.linkvibes.groma.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Paint
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.GetApp
import androidx.compose.material.icons.outlined.GpsFixed
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Image
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.SwapHoriz
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Window
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.linkvibes.groma.ar.ArCoreCameraView
import com.linkvibes.groma.ar.ArCoreLiveFrameState
import com.linkvibes.groma.ar.ArCoreSupportStatus
import com.linkvibes.groma.ar.ArSessionCommandBus
import com.linkvibes.groma.ar.AutoMergeResult
import com.linkvibes.groma.ar.CloseAt90Result
import com.linkvibes.groma.ar.Guide90Solver
import com.linkvibes.groma.ar.GuideMode
import com.linkvibes.groma.ar.MotionStabilityState
import com.linkvibes.groma.ar.NearlyOrthoSaveCheck
import com.linkvibes.groma.ar.OpenRoomSavePrompt
import com.linkvibes.groma.ar.RaycastHitResult
import com.linkvibes.groma.ar.evaluateClosingWall90Deviation
import com.linkvibes.groma.ar.evaluateNearlyOrthoSaveCheck
import com.linkvibes.groma.ar.evaluateOpenRoomSavePrompt
import com.linkvibes.groma.ar.mergeManualAndAutoCorners
import com.linkvibes.groma.data.FloorPlanLoadResult
import com.linkvibes.groma.data.FloorPlanStorage
import com.linkvibes.groma.data.PdfInspectResult
import com.linkvibes.groma.domain.geometry.FloorPlanOverlayMath
import com.linkvibes.groma.domain.geometry.PlanGuideAligner
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.FloorPlanReference
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.UnitSystem
import com.linkvibes.groma.ui.components.FloorPlanCalibrationDialog
import com.linkvibes.groma.ui.components.FromPlanCornerColor
import com.linkvibes.groma.ui.components.PdfPageSelectorDialog
import com.linkvibes.groma.ui.components.PlanComparisonDialog
import com.linkvibes.groma.ui.components.PlanGuidePickerDialog
import com.linkvibes.groma.ui.components.SpatialSegmentedControl
import com.linkvibes.groma.ui.components.springBounce
import com.linkvibes.groma.ui.theme.SpatialColors
import com.linkvibes.groma.ui.viewmodel.ActiveScanState
import com.linkvibes.groma.ui.viewmodel.PlanComparisonSummary
import com.linkvibes.groma.ui.viewmodel.RoomScanUiState
import com.linkvibes.groma.ui.viewmodel.ScannerMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
fun ArScannerScreen(
    state: RoomScanUiState,
    onArSessionStarted: (Long, Boolean, Boolean) -> Unit,
    onArSessionClosed: (Long) -> Unit,
    onArCoreFrameUpdate: (ArCoreLiveFrameState) -> Unit,
    onAnchorCornerAdded: (Point2D, Float) -> Boolean,
    onExactCornerAnchored: (Point2D, Float, Boolean, Boolean) -> Unit,
    onTruncatedAfterCorner: (Int) -> Unit,
    onAllAnchorsRealigned: (List<Point2D>, Float, Float) -> Unit,
    onAutoCornersApplied: (List<Point2D>, Float, Boolean) -> Unit,
    onAutoCornersMerged: (List<Point2D>, List<Opening>, Float, Boolean) -> Unit,
    onAnchorPlaceRejected: (String) -> Unit,
    onCloseArPerimeter: () -> Unit,
    onPlaceManualCorner: (Point2D) -> Unit,
    onAddOpening: (OpeningType) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onToggleSnap90: () -> Unit,
    onSelectGuideMode: (GuideMode) -> Unit,
    onSelectMode: (ScannerMode) -> Unit,
    onSetCeilingHeight: (Float) -> Unit,
    onSetManualFloorPlan: (FloorPlanReference) -> Unit,
    onToggleFloorPlanVisibility: () -> Unit,
    onSetFloorPlanOpacity: (Float) -> Unit,
    onRemoveManualFloorPlan: () -> Unit,
    onStartPlanGuide: (RoomModel, Int, Int, Boolean) -> Boolean,
    onClearPlanGuide: () -> Unit,
    onDismissWallDiscrepancy: () -> Unit,
    onRedoLastCornerForDiscrepancy: () -> Unit,
    onShowMessage: (String) -> Unit,
    onSaveRoom: (List<Point2D>?) -> Boolean,
    onExitArScanner: () -> Unit
) {
    val context = LocalContext.current
    val scan = state.scan
    val arReady = state.capabilities.arCoreStatus == ArCoreSupportStatus.READY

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

    if (scan.mode == ScannerMode.ARCORE && arReady) {
        if (!hasCameraPermission) {
            CameraPermissionPrompt(
                onRequestPermission = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                onSwitchToManual = { onSelectMode(ScannerMode.MANUAL) },
                onExitArScanner = onExitArScanner
            )
        } else {
            LiveArCoreScannerContent(
                state = state,
                onArSessionStarted = onArSessionStarted,
                onArSessionClosed = onArSessionClosed,
                onArCoreFrameUpdate = onArCoreFrameUpdate,
                onAnchorCornerAdded = onAnchorCornerAdded,
                onExactCornerAnchored = onExactCornerAnchored,
                onTruncatedAfterCorner = onTruncatedAfterCorner,
                onAllAnchorsRealigned = onAllAnchorsRealigned,
                onAutoCornersApplied = onAutoCornersApplied,
                onAutoCornersMerged = onAutoCornersMerged,
                onAnchorPlaceRejected = onAnchorPlaceRejected,
                onCloseArPerimeter = onCloseArPerimeter,
                onAddOpening = onAddOpening,
                onUndo = onUndo,
                onReset = onReset,
                onToggleSnap90 = onToggleSnap90,
                onSelectGuideMode = onSelectGuideMode,
                onSelectMode = onSelectMode,
                onSetCeilingHeight = onSetCeilingHeight,
                onStartPlanGuide = onStartPlanGuide,
                onClearPlanGuide = onClearPlanGuide,
                onDismissWallDiscrepancy = onDismissWallDiscrepancy,
                onRedoLastCornerForDiscrepancy = onRedoLastCornerForDiscrepancy,
                onSaveRoom = onSaveRoom,
                onExitArScanner = onExitArScanner
            )
        }
    } else {
        ManualDrawingContent(
            state = state,
            canUseArCore = arReady,
            isCheckingArCore = state.capabilities.arCoreStatus == ArCoreSupportStatus.CHECKING,
            canInstallArCore = state.capabilities.arCoreStatus == ArCoreSupportStatus.NEEDS_INSTALL,
            onInstallArCore = {
                val activity = context as? Activity
                if (activity != null) {
                    runCatching {
                        ArCoreApk.getInstance().requestInstall(activity, true)
                    }
                    // MainActivity ON_RESUME automatically re-probes ARCore when returning from Play Store
                }
            },
            onPlaceManualCorner = onPlaceManualCorner,
            onAddOpening = onAddOpening,
            onUndo = onUndo,
            onReset = onReset,
            onToggleSnap90 = onToggleSnap90,
            onSelectMode = onSelectMode,
            onSetCeilingHeight = onSetCeilingHeight,
            onSetManualFloorPlan = onSetManualFloorPlan,
            onToggleFloorPlanVisibility = onToggleFloorPlanVisibility,
            onSetFloorPlanOpacity = onSetFloorPlanOpacity,
            onRemoveManualFloorPlan = onRemoveManualFloorPlan,
            onShowMessage = onShowMessage,
            onSaveRoom = { onSaveRoom(null) }
        )
    }
}

@Composable
private fun CameraPermissionPrompt(
    onRequestPermission: () -> Unit,
    onSwitchToManual: () -> Unit,
    onExitArScanner: () -> Unit
) {
    val palette = SpatialColors.current
    BackHandler(onBack = onExitArScanner)
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg)
            .navigationBarsPadding()
            .padding(horizontal = 24.dp, vertical = 18.dp)
    ) {
        Surface(
            modifier = Modifier
                .align(Alignment.TopStart)
                .springBounce(onClick = onExitArScanner),
            shape = CircleShape,
            color = palette.surfacePure,
            shadowElevation = 3.dp,
            border = BorderStroke(0.6.dp, palette.hairline)
        ) {
            Icon(
                Icons.Outlined.Close,
                contentDescription = "Chiudi scanner",
                tint = palette.inkPrimary,
                modifier = Modifier.padding(10.dp).size(20.dp)
            )
        }

        Surface(
            modifier = Modifier.align(Alignment.Center),
            shape = RoundedCornerShape(26.dp),
            color = palette.surfacePure,
            shadowElevation = 8.dp,
            border = if (palette.isDark) BorderStroke(0.8.dp, palette.hairline) else null
        ) {
            Column(
                modifier = Modifier.padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Box(
                    modifier = Modifier
                        .size(58.dp)
                        .clip(CircleShape)
                        .background(palette.surfaceTinted),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        Icons.Outlined.CameraAlt,
                        contentDescription = null,
                        tint = palette.spatialBlue,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Text(
                    text = "Accesso alla fotocamera per ARCore",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.inkPrimary,
                    textAlign = TextAlign.Center
                )
                Text(
                    text = "La fotocamera viene usata solo localmente sul dispositivo per rilevare il pavimento e misurare gli angoli della stanza con Google Play Services for AR.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = palette.inkSecondary,
                    textAlign = TextAlign.Center
                )
                Button(
                    onClick = onRequestPermission,
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = palette.spatialBlue,
                        contentColor = palette.onPrimaryAccent
                    )
                ) {
                    Text("Consenti Fotocamera")
                }
                TextButton(onClick = onSwitchToManual) {
                    Text("Usa Disegno Manuale", color = palette.inkSecondary)
                }
            }
        }
    }
}

/**
 * Authentic live ARCore scanner:
 * Full-screen OpenGL ES ARCore camera feed + real floor-plane hit-testing at the center reticle +
 * projected floor corners + live 2D minimap. Zero simulation.
 */
private data class PendingAutoApply(
    val corners: List<Point2D>,
    val closePerimeter: Boolean
)

private data class PendingPlanGuideStart(
    val room: RoomModel,
    val startIdx: Int,
    val secondIdx: Int
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LiveArCoreScannerContent(
    state: RoomScanUiState,
    onArSessionStarted: (Long, Boolean, Boolean) -> Unit,
    onArSessionClosed: (Long) -> Unit,
    onArCoreFrameUpdate: (ArCoreLiveFrameState) -> Unit,
    onAnchorCornerAdded: (Point2D, Float) -> Boolean,
    onExactCornerAnchored: (Point2D, Float, Boolean, Boolean) -> Unit,
    onTruncatedAfterCorner: (Int) -> Unit,
    onAllAnchorsRealigned: (List<Point2D>, Float, Float) -> Unit,
    onAutoCornersApplied: (List<Point2D>, Float, Boolean) -> Unit,
    onAutoCornersMerged: (List<Point2D>, List<Opening>, Float, Boolean) -> Unit,
    onAnchorPlaceRejected: (String) -> Unit,
    onCloseArPerimeter: () -> Unit,
    onAddOpening: (OpeningType) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onToggleSnap90: () -> Unit,
    onSelectGuideMode: (GuideMode) -> Unit,
    onSelectMode: (ScannerMode) -> Unit,
    onSetCeilingHeight: (Float) -> Unit,
    onStartPlanGuide: (RoomModel, Int, Int, Boolean) -> Boolean,
    onClearPlanGuide: () -> Unit,
    onDismissWallDiscrepancy: () -> Unit,
    onRedoLastCornerForDiscrepancy: () -> Unit,
    onSaveRoom: (List<Point2D>?) -> Boolean,
    onExitArScanner: () -> Unit
) {
    val palette = SpatialColors.current
    val haptics = LocalHapticFeedback.current
    val commandBus = remember { ArSessionCommandBus() }
    val scan = state.scan
    val live = scan.arLive
    val hit = live.floorHit
    val hasFloorLock = live.isTracking && hit != null

    var pendingAutoApply by remember { mutableStateOf<PendingAutoApply?>(null) }
    var pendingProjectedConfirmHit by remember { mutableStateOf<RaycastHitResult?>(null) }
    var showOptionsSheet by remember { mutableStateOf(false) }
    var showExitConfirmDialog by remember { mutableStateOf(false) }
    var showMeasureDialog by remember { mutableStateOf(false) }
    var measureInputText by remember { mutableStateOf("") }
    var measureDirectionSign by remember { mutableFloatStateOf(1f) }
    var tappedCornerIdx by remember { mutableStateOf<Int?>(null) }
    var realigningCornerIdx by remember { mutableStateOf<Int?>(null) }
    var pendingOpenRoomSave by remember { mutableStateOf<OpenRoomSavePrompt?>(null) }
    var pendingNearlyOrthoSave by remember { mutableStateOf<NearlyOrthoSaveCheck?>(null) }
    var showPlanGuidePicker by remember { mutableStateOf(false) }
    var pendingPlanGuideStart by remember { mutableStateOf<PendingPlanGuideStart?>(null) }
    var showLivePlanComparison by remember { mutableStateOf(false) }

    val availableGuideRooms = remember(state.activeProject?.rooms) {
        state.activeProject?.rooms?.filter { it.corners.size >= 3 }.orEmpty()
    }

    val isGuideActive = !scan.isClosed &&
        realigningCornerIdx == null &&
        scan.guideMode != GuideMode.FREE &&
        scan.corners.size >= 2

    val closeAt90 = remember(scan.corners, scan.isClosed) {
        if (!scan.isClosed) Guide90Solver.computeCloseAt90(scan.corners) else CloseAt90Result.Unavailable("Stanza già chiusa")
    }

    val cornerLabelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#07080B")
            textSize = 24f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val guideLengthBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#E60E1017")
            style = Paint.Style.FILL
        }
    }
    val guideLengthBorderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#CC22C55E")
            style = Paint.Style.STROKE
            strokeWidth = 2f
        }
    }
    val guideLengthTextPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#E8FF2A")
            textSize = 28f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }

    fun requestExitAr() {
        if (realigningCornerIdx != null) {
            realigningCornerIdx = null
        } else if (scan.corners.isNotEmpty() || scan.isClosed) {
            showExitConfirmDialog = true
        } else {
            onExitArScanner()
        }
    }

    BackHandler { requestExitAr() }

    fun triggerPlaceCornerWithGuard() {
        val currentHit = live.floorHit
        if (currentHit != null && currentHit.isProjectedContinuity && currentHit.requiresConfirmation) {
            // Freeze the EXACT hit shown in the confirmation dialog (Point #8)
            pendingProjectedConfirmHit = currentHit
        } else {
            commandBus.requestPlaceCornerAnchor(allowUnverifiedProjection = false)
        }
    }

    fun requestSaveRoomWith90Guard(skipOpenConfirm: Boolean = false) {
        val canSaveBase = scan.corners.size >= 3 &&
            !RoomGeometryEngine.hasSelfIntersection(scan.corners, closed = true) &&
            RoomGeometryEngine.polygonArea(scan.corners) >= 0.10f
        if (!skipOpenConfirm && canSaveBase) {
            val openPrompt = evaluateOpenRoomSavePrompt(
                corners = scan.corners,
                isClosed = scan.isClosed,
                planGuideCornerCount = scan.planGuide?.orderedPlanCorners?.size
            )
            if (openPrompt != null) {
                pendingOpenRoomSave = openPrompt
                return
            }
        }
        if (canSaveBase) {
            // Applies in ALL modes (90°, Dritto, AND Libero):
            // if every wall is within 20° of the 1st wall's orthogonal axes and at least one exceeds 5°,
            // offer «Raddrizza a 90°» (with max corner shift in cm), «Torna al rilievo», or «Salva così».
            val nearlyOrtho = evaluateNearlyOrthoSaveCheck(
                corners = scan.corners,
                warnThresholdDeg = 5.0f,
                maxOrthoRoomDeg = 20.0f
            )
            if (nearlyOrtho != null) {
                pendingNearlyOrthoSave = nearlyOrtho
                return
            }
            // Fallback in explicit 90° mode when closing wall skews even beyond 20°
            val in90Mode = scan.guideMode == GuideMode.ORTHO_90 || scan.snap90Enabled
            if (in90Mode) {
                val deviation = evaluateClosingWall90Deviation(scan.corners, maxDeviationDeg = 5.0f)
                if (deviation != null && deviation.exceedsTolerance) {
                    pendingNearlyOrthoSave = NearlyOrthoSaveCheck(
                        maxWallDeviationDeg = deviation.deviationDeg,
                        squaredCorners = null,
                        maxCornerShiftMeters = 0f
                    )
                    return
                }
            }
        }
        if (onSaveRoom(null)) commandBus.requestClearAnchors()
    }

    LaunchedEffect(scan.arPreviewSnap?.snappedToClose) {
        if (scan.arPreviewSnap?.snappedToClose == true) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    LaunchedEffect(scan.corners.size) {
        if (realigningCornerIdx != null && realigningCornerIdx!! !in scan.corners.indices) {
            realigningCornerIdx = null
        }
    }

    val liveManualRef = scan.rawAnchorCorners.ifEmpty { scan.corners }
    val previewMerge = remember(liveManualRef, scan.openings, live.autoDetectedCorners, live.autoLoopClosed) {
        if (live.autoDetectedCorners.isEmpty()) {
            null
        } else {
            mergeManualAndAutoCorners(
                manualCorners = liveManualRef,
                manualOpenings = scan.openings,
                autoCorners = live.autoDetectedCorners,
                autoLoopClosed = live.autoLoopClosed
            )
        }
    }

    val autoClosedReady = scan.corners.isEmpty() && live.autoLoopClosed && live.autoDetectedCorners.size >= 3
    val autoPartialReady = scan.corners.isEmpty() && live.autoDetectedCorners.isNotEmpty() && !live.autoLoopClosed
    val showMergeChip = !scan.isClosed &&
        realigningCornerIdx == null &&
        scan.corners.isNotEmpty() &&
        live.autoDetectedCorners.isNotEmpty() &&
        (previewMerge is AutoMergeResult.Success || live.autoDetectedCorners.size > scan.corners.size)

    val latestProjectedCorners by rememberUpdatedState(live.projectedCorners)
    val latestCornersCount by rememberUpdatedState(scan.corners.size)

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Live OpenGL ES ARCore Camera Session with Guide 90°, exact anchor placement & realignment
        ArCoreCameraView(
            commandBus = commandBus,
            isPerimeterClosed = scan.isClosed,
            guideMode = scan.guideMode,
            isRealigning = realigningCornerIdx != null,
            guidePlanCorners = scan.planGuide?.orderedPlanCorners.orEmpty(),
            fromPlanCornerIndices = scan.fromPlanCornerIndices,
            onSessionStarted = onArSessionStarted,
            onSessionClosed = onArSessionClosed,
            onFrameState = onArCoreFrameUpdate,
            onAnchorCornerAdded = { pt, elevY ->
                val kept = onAnchorCornerAdded(pt, elevY)
                if (!kept) {
                    commandBus.requestUndoLastAnchor()
                }
            },
            onExactCornerAnchored = onExactCornerAnchored,
            onTruncatedAfterCorner = { idx ->
                realigningCornerIdx = null
                onTruncatedAfterCorner(idx)
            },
            onAllAnchorsRealigned = { pts, elevY, shiftM ->
                realigningCornerIdx = null
                onAllAnchorsRealigned(pts, elevY, shiftM)
            },
            onAutoCornersApplied = onAutoCornersApplied,
            onAutoCornersMerged = onAutoCornersMerged,
            onAnchorPlaceRejected = onAnchorPlaceRejected,
            modifier = Modifier.fillMaxSize()
        )

        // 2. Live AR Overlay: Guide 90° line + vertical plumb edge + real-time length + tappable numbered corners
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures { tapOffset ->
                        val corners = latestProjectedCorners
                        val maxCount = latestCornersCount
                        if (corners.isEmpty() || maxCount <= 0) return@detectTapGestures
                        var bestIdx = -1
                        var bestDist = 72f
                        for (pt in corners) {
                            if (pt.cornerIndex !in 0 until maxCount) continue
                            val d = (Offset(pt.screenX, pt.screenY) - tapOffset).getDistance()
                            if (d < bestDist) {
                                bestDist = d
                                bestIdx = pt.cornerIndex
                            }
                        }
                        if (bestIdx >= 0) {
                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                            tappedCornerIdx = bestIdx
                        }
                    }
                }
        ) {
            for (seg in live.projectedAutoWalls) {
                drawLine(
                    color = Color(0xFF38BDF8).copy(alpha = 0.62f),
                    start = Offset(seg.startX, seg.startY),
                    end = Offset(seg.endX, seg.endY),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))
                )
            }

            // Tappa B: Rigidly aligned reference floor plan outline projected dashed on the floor
            // (active from 2nd corner onward in 90°, Dritto, AND Libero; strictly visual/advisory)
            for (seg in live.projectedPlanGuideSegments) {
                drawLine(
                    color = FromPlanCornerColor.copy(alpha = 0.86f),
                    start = Offset(seg.startX, seg.startY),
                    end = Offset(seg.endX, seg.endY),
                    strokeWidth = 5.5f,
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(20f, 12f))
                )
            }
            live.projectedNextPlanVerticalBeacon?.let { beacon ->
                drawLine(
                    color = FromPlanCornerColor.copy(alpha = 0.55f),
                    start = Offset(beacon.startX, beacon.startY),
                    end = Offset(beacon.endX, beacon.endY),
                    strokeWidth = 3.5f,
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                )
            }
            live.projectedNextPlanCorner?.let { nextPt ->
                val nPos = Offset(nextPt.screenX, nextPt.screenY)
                drawCircle(color = FromPlanCornerColor.copy(alpha = 0.24f), radius = 30f, center = nPos)
                drawCircle(
                    color = FromPlanCornerColor,
                    radius = 16f,
                    center = nPos,
                    style = Stroke(width = 3.6f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 6f)))
                )
                drawCircle(color = FromPlanCornerColor, radius = 5.5f, center = nPos)
                if (nextPt.cornerIndex >= 0) {
                    val predLabel = "Prev. ${nextPt.cornerIndex + 1}"
                    val tw = guideLengthTextPaint.measureText(predLabel)
                    drawIntoCanvas { canvas ->
                        val native = canvas.nativeCanvas
                        native.drawRoundRect(
                            nPos.x - tw * 0.5f - 12f, nPos.y - 54f,
                            nPos.x + tw * 0.5f + 12f, nPos.y - 20f,
                            16f, 16f, guideLengthBgPaint
                        )
                        native.drawText(predLabel, nPos.x, nPos.y - 29f, guideLengthTextPaint)
                    }
                }
            }

            for (autoPt in live.projectedAutoCorners) {
                val cx = autoPt.screenX
                val cy = autoPt.screenY
                val d = 14f
                val diamond = Path().apply {
                    moveTo(cx, cy - d)
                    lineTo(cx + d, cy)
                    lineTo(cx, cy + d)
                    lineTo(cx - d, cy)
                    close()
                }
                drawCircle(color = Color(0xFFE8FF2A).copy(alpha = 0.24f), radius = 22f, center = Offset(cx, cy))
                drawPath(diamond, color = Color(0xFFE8FF2A))
                drawPath(diamond, color = Color(0xFF07080B), style = Stroke(width = 2.5f))
            }

            // Active 3D planar guide line (90° or Dritto) on the locked floor elevation
            if (live.projectedGuide90Rays.isNotEmpty()) {
                for (ray in live.projectedGuide90Rays) {
                    drawLine(
                        color = Color(0xFF22C55E).copy(alpha = 0.88f),
                        start = Offset(ray.startX, ray.startY),
                        end = Offset(ray.endX, ray.endY),
                        strokeWidth = 5.5f,
                        cap = StrokeCap.Round,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))
                    )
                }
            }

            // 2.2 m vertical laser plumb edge rising from the guide candidate corner so the user
            // aligns directly against the visible wall edge above furniture/washers/cabinets
            live.projectedGuideVerticalEdge?.let { edge ->
                drawLine(
                    color = Color(0xFFE8FF2A).copy(alpha = 0.30f),
                    start = Offset(edge.startX, edge.startY),
                    end = Offset(edge.endX, edge.endY),
                    strokeWidth = 14f,
                    cap = StrokeCap.Round
                )
                drawLine(
                    color = Color(0xFFE8FF2A),
                    start = Offset(edge.startX, edge.startY),
                    end = Offset(edge.endX, edge.endY),
                    strokeWidth = 4.2f,
                    cap = StrokeCap.Round
                )
            }

            for (seg in live.projectedPinnedSegments) {
                drawLine(
                    color = Color(0xFF38BDF8),
                    start = Offset(seg.startX, seg.startY),
                    end = Offset(seg.endX, seg.endY),
                    strokeWidth = 6.5f,
                    cap = StrokeCap.Round
                )
            }

            val pts = live.projectedCorners
            val lastPinnedProjected = pts.firstOrNull { it.cornerIndex == scan.corners.lastIndex }
            val targetOffset = live.projectedGuideTarget?.let { Offset(it.screenX, it.screenY) }

            if (!scan.isClosed && lastPinnedProjected != null && hasFloorLock) {
                val previewEnd = if (isGuideActive && targetOffset != null) targetOffset else center
                drawLine(
                    color = Color(0xFFE8FF2A),
                    start = Offset(lastPinnedProjected.screenX, lastPinnedProjected.screenY),
                    end = previewEnd,
                    strokeWidth = 4.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                )

                // Live wall length pill right on the segment when Guide 90°/Dritto is active
                val liveGuideLen = live.guideSignedLengthMeters?.let { abs(it) }
                if (isGuideActive && liveGuideLen != null) {
                    val mx = (lastPinnedProjected.screenX + previewEnd.x) * 0.5f
                    val my = (lastPinnedProjected.screenY + previewEnd.y) * 0.5f
                    val lenLabel = RoomGeometryEngine.formatLength(liveGuideLen, state.unitSystem)
                    val tw = guideLengthTextPaint.measureText(lenLabel)
                    drawIntoCanvas { canvas ->
                        val native = canvas.nativeCanvas
                        native.drawRoundRect(
                            mx - tw * 0.5f - 16f, my - 21f,
                            mx + tw * 0.5f + 16f, my + 21f,
                            21f, 21f, guideLengthBgPaint
                        )
                        native.drawRoundRect(
                            mx - tw * 0.5f - 16f, my - 21f,
                            mx + tw * 0.5f + 16f, my + 21f,
                            21f, 21f, guideLengthBorderPaint
                        )
                        native.drawText(lenLabel, mx, my + 10f, guideLengthTextPaint)
                    }
                }
            }

            // Highlight candidate floor intersection dot on guide line
            if (isGuideActive && targetOffset != null) {
                drawCircle(color = Color(0xFFE8FF2A).copy(alpha = 0.25f), radius = 26f, center = targetOffset)
                drawCircle(color = Color(0xFFE8FF2A), radius = 11f, center = targetOffset)
                drawCircle(color = Color(0xFF07080B), radius = 4.5f, center = targetOffset)
            }

            // Numbered tappable pinned corners (1, 2, 3...)
            drawIntoCanvas { canvas ->
                val native = canvas.nativeCanvas
                pts.forEach { p ->
                    val cornerIdx = p.cornerIndex
                    val isRealignTarget = realigningCornerIdx == cornerIdx
                    val isFromPlan = cornerIdx in scan.fromPlanCornerIndices
                    val fillColor = when {
                        isRealignTarget -> Color(0xFFF59E0B)
                        isFromPlan -> FromPlanCornerColor
                        cornerIdx == 0 -> Color(0xFF22C55E)
                        else -> Color.White
                    }
                    val pos = Offset(p.screenX, p.screenY)
                    drawCircle(
                        color = fillColor.copy(alpha = if (isRealignTarget) 0.35f else 0.22f),
                        radius = if (isRealignTarget) 30f else 24f,
                        center = pos
                    )
                    drawCircle(
                        color = fillColor,
                        radius = 17f,
                        center = pos
                    )
                    drawCircle(
                        color = Color(0xFF07080B),
                        radius = 17f,
                        center = pos,
                        style = Stroke(width = 2.2f)
                    )
                    if (cornerIdx >= 0) {
                        native.drawText("${cornerIdx + 1}", p.screenX, p.screenY + 8.5f, cornerLabelPaint)
                    }
                }
            }
        }

        // 3. Center ARCore Reticle (with real-time Guide 90° wall length & parallel-aim warning)
        val liveGuideLenAbs = live.guideSignedLengthMeters?.let { abs(it) }
        ArCoreFloorReticle(
            hasFloorLock = hasFloorLock,
            isGuideActive = isGuideActive,
            guideLabel = scan.guideMode.labelIt,
            guideWallLengthMeters = if (isGuideActive) liveGuideLenAbs else null,
            isProjectedContinuity = hit?.isProjectedContinuity == true,
            requiresConfirmation = hit?.requiresConfirmation == true,
            hasWarning = live.elevationWarningIt != null ||
                live.guideWarningIt != null ||
                (!isGuideActive && live.wallBlockedWarningIt != null) ||
                live.motionStability != MotionStabilityState.SMOOTH,
            distanceMeters = hit?.distanceMeters,
            hintText = live.sessionError
                ?: live.motionGuidanceIt
                ?: live.guideWarningIt
                ?: (if (!isGuideActive) live.wallBlockedWarningIt else null)
                ?: live.trackingHintIt,
            snappedToClose = scan.arPreviewSnap?.snappedToClose == true,
            snappedAngleDeg = scan.arPreviewSnap?.snappedAngleDeg,
            unitSystem = state.unitSystem
        )

        // 4. Top HUD: X Close Button (Point #5) + Status Pill + 90°/Dritto/Libero Quick Selector + Options + Minimap
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    // Single-menu top-left X close button with unsaved corners confirmation
                    Surface(
                        modifier = Modifier.springBounce(onClick = { requestExitAr() }),
                        shape = CircleShape,
                        color = SpatialColors.GlassDark,
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.24f))
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "Chiudi scanner",
                            tint = Color.White,
                            modifier = Modifier.padding(10.dp).size(20.dp)
                        )
                    }

                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SpatialColors.GlassDark,
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.16f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            val dotColor = when {
                                live.sessionError != null -> Color(0xFFEF4444)
                                realigningCornerIdx != null -> Color(0xFFF59E0B)
                                live.motionStability != MotionStabilityState.SMOOTH -> Color(0xFFF59E0B)
                                live.guideWarningIt != null -> Color(0xFFF59E0B)
                                scan.isClosed || autoClosedReady -> Color(0xFF22C55E)
                                isGuideActive && live.guideHit != null -> Color(0xFF22C55E)
                                live.detectedWallsCount > 0 || hasFloorLock -> Color(0xFF38BDF8)
                                else -> Color(0xFFF59E0B)
                            }
                            Box(
                                modifier = Modifier
                                    .size(8.dp)
                                    .clip(CircleShape)
                                    .background(dotColor)
                            )
                            Spacer(Modifier.width(7.dp))
                            val statusLabel = when {
                                live.sessionError != null -> "Errore ARCore"
                                realigningCornerIdx != null -> "Riallinea Angolo ${realigningCornerIdx!! + 1}"
                                live.motionStability == MotionStabilityState.ABRUPT_JERK -> "Rallenta il movimento"
                                live.motionStability == MotionStabilityState.FAST_TURN -> "Gira più piano"
                                scan.isClosed -> "Stanza pronta · ${scan.corners.size} angoli"
                                autoClosedReady -> "Stanza rilevata · ${live.autoDetectedCorners.size} angoli"
                                isGuideActive && liveGuideLenAbs != null ->
                                    "${scan.corners.size} angoli · ${RoomGeometryEngine.formatLength(liveGuideLenAbs, state.unitSystem)}"
                                scan.corners.isNotEmpty() -> "${scan.corners.size} angoli · tocca un numero"
                                live.detectedWallsCount > 0 -> "Gira piano · ${live.detectedWallsCount} pareti"
                                hasFloorLock -> "Pavimento ok · fissa 1° angolo"
                                live.isTracking -> "Inquadra il pavimento"
                                else -> "Avvio ARCore..."
                            }
                            Text(statusLabel, style = MaterialTheme.typography.labelMedium, color = Color.White)
                        }
                    }
                }

                Surface(
                    modifier = Modifier.springBounce(onClick = { showOptionsSheet = true }),
                    shape = CircleShape,
                    color = SpatialColors.GlassDark,
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.2f))
                ) {
                    Icon(
                        Icons.Outlined.Tune,
                        contentDescription = "Opzioni rilievo",
                        tint = Color.White,
                        modifier = Modifier.padding(10.dp).size(20.dp)
                    )
                }
            }

            // Second top row: Quick 90° | Dritto | Libero selector + Plan Guide pill (left) + Compact Minimap (right)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Surface(
                        shape = RoundedCornerShape(999.dp),
                        color = SpatialColors.GlassDark,
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.18f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
                            horizontalArrangement = Arrangement.spacedBy(3.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            GuideMode.entries.forEach { mode ->
                                val selected = scan.guideMode == mode
                                val pillColor = when {
                                    selected && mode == GuideMode.ORTHO_90 -> Color(0xE622C55E)
                                    selected && mode == GuideMode.STRAIGHT -> Color(0xE638BDF8)
                                    selected -> Color(0xE6F59E0B)
                                    else -> Color.Transparent
                                }
                                Surface(
                                    modifier = Modifier.springBounce(onClick = { onSelectGuideMode(mode) }),
                                    shape = RoundedCornerShape(999.dp),
                                    color = pillColor
                                ) {
                                    Text(
                                        text = mode.labelIt,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (selected && mode != GuideMode.ORTHO_90) Color(0xFF07080B) else Color.White,
                                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Tappa B: «Usa pianta guida» quick pill (works in 90°, Dritto, AND Libero!)
                    if (scan.planGuide != null) {
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xDF1B0E24),
                            border = BorderStroke(0.9.dp, FromPlanCornerColor.copy(alpha = 0.78f))
                        ) {
                            Row(
                                modifier = Modifier.padding(start = 10.dp, end = 6.dp, top = 5.dp, bottom = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Explore,
                                    contentDescription = null,
                                    tint = FromPlanCornerColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Guida: ${scan.planGuide.sourceRoomName}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1
                                )
                                Surface(
                                    modifier = Modifier.springBounce(onClick = onClearPlanGuide),
                                    shape = CircleShape,
                                    color = Color.White.copy(alpha = 0.16f)
                                ) {
                                    Icon(
                                        Icons.Outlined.Close,
                                        contentDescription = "Disattiva pianta guida",
                                        tint = Color.White,
                                        modifier = Modifier.padding(3.dp).size(12.dp)
                                    )
                                }
                            }
                        }
                    } else if (availableGuideRooms.isNotEmpty()) {
                        Surface(
                            modifier = Modifier.springBounce(onClick = { showPlanGuidePicker = true }),
                            shape = RoundedCornerShape(999.dp),
                            color = SpatialColors.GlassDark,
                            border = BorderStroke(0.8.dp, FromPlanCornerColor.copy(alpha = 0.55f))
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp)
                            ) {
                                Icon(
                                    Icons.Outlined.Explore,
                                    contentDescription = null,
                                    tint = FromPlanCornerColor,
                                    modifier = Modifier.size(14.dp)
                                )
                                Text(
                                    text = "Usa pianta guida",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (scan.corners.isNotEmpty() || live.autoDetectedCorners.isNotEmpty() || live.alignedPlanCorners.isNotEmpty()) {
                    LiveScanMinimap(scan = scan, unitSystem = state.unitSystem)
                }
            }
        }

        // 5. Single Bottom Action Bar (FloatingGlassNavigationBar is HIDDEN in live AR -> navigationBarsPadding() + 12.dp!)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(start = 16.dp, end = 16.dp, bottom = 12.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // Realignment banner when re-aiming at an existing corner after tracking loss (Point #4)
            realigningCornerIdx?.let { targetIdx ->
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = Color(0xEE1F1606),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(
                            Icons.Outlined.GpsFixed,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(18.dp)
                        )
                        Text(
                            text = "Mira di nuovo all'Angolo ${targetIdx + 1} sul pavimento per riallineare tutti i punti",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = { realigningCornerIdx = null }) {
                            Text("Annulla", color = Color(0xFFF59E0B), fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }

            // Tappa B: «Usa la pianta» (for completely occluded corner) & «Confronto» wall table
            // Available in ALL modes: 90°, Dritto, AND Libero!
            val planCornerTarget = if (
                scan.planGuide != null &&
                !scan.isClosed &&
                realigningCornerIdx == null &&
                scan.corners.size >= 2 &&
                scan.corners.size < scan.planGuide.orderedPlanCorners.size
            ) {
                live.nextExpectedPlanCorner
            } else {
                null
            }
            val canPreviewComparison = scan.planGuide != null &&
                realigningCornerIdx == null &&
                scan.corners.size >= 3

            if (planCornerTarget != null || canPreviewComparison) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (planCornerTarget != null) {
                        Surface(
                            modifier = Modifier.springBounce(onClick = {
                                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                commandBus.requestPlaceExactAnchor(
                                    point = planCornerTarget,
                                    floorElevationY = scan.arFloorElevationY,
                                    closeAfter = false,
                                    markFromPlan = true
                                )
                            }),
                            shape = RoundedCornerShape(999.dp),
                            color = Color(0xE886198F),
                            border = BorderStroke(1.dp, FromPlanCornerColor),
                            shadowElevation = 6.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Explore,
                                    contentDescription = null,
                                    tint = Color.White,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Usa la pianta (A${scan.corners.size + 1})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }
                    }

                    if (canPreviewComparison) {
                        Surface(
                            modifier = Modifier.springBounce(onClick = { showLivePlanComparison = true }),
                            shape = RoundedCornerShape(999.dp),
                            color = SpatialColors.GlassDark,
                            border = BorderStroke(0.9.dp, FromPlanCornerColor.copy(alpha = 0.65f)),
                            shadowElevation = 4.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.TableChart,
                                    contentDescription = null,
                                    tint = FromPlanCornerColor,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(5.dp))
                                Text(
                                    text = "Confronto",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }

            // Contextual Guide Precision Tools: «Scrivi misura» & «Chiudi a 90°» (always visible from 2+ corners,
            // dimmed with explicit reason when unavailable so the user knows why!)
            val canScriviMisura = !scan.isClosed &&
                realigningCornerIdx == null &&
                scan.corners.size >= 2 &&
                scan.guideMode != GuideMode.FREE
            val showClose90Chip = !scan.isClosed &&
                realigningCornerIdx == null &&
                scan.corners.size >= 2
            val close90Available = closeAt90 !is CloseAt90Result.Unavailable
            val close90Reason = (closeAt90 as? CloseAt90Result.Unavailable)?.reasonIt

            if (canScriviMisura || showClose90Chip) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (canScriviMisura) {
                        Surface(
                            modifier = Modifier.springBounce(onClick = {
                                measureDirectionSign = if ((live.guideSignedLengthMeters ?: 1f) >= 0f) 1f else -1f
                                measureInputText = ""
                                showMeasureDialog = true
                            }),
                            shape = RoundedCornerShape(999.dp),
                            color = SpatialColors.GlassDark,
                            border = BorderStroke(0.9.dp, Color.White.copy(alpha = 0.28f)),
                            shadowElevation = 6.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Straighten,
                                    contentDescription = null,
                                    tint = Color(0xFFE8FF2A),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = "Scrivi misura",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = Color.White,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    if (showClose90Chip) {
                        Surface(
                            modifier = Modifier.springBounce(onClick = {
                                when (val res = closeAt90) {
                                    is CloseAt90Result.AddCornerAndClose -> {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        commandBus.requestPlaceExactAnchor(
                                            point = res.missingCorner,
                                            floorElevationY = scan.arFloorElevationY,
                                            closeAfter = true
                                        )
                                    }
                                    CloseAt90Result.DirectClose -> {
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        onCloseArPerimeter()
                                    }
                                    is CloseAt90Result.Unavailable -> {
                                        onAnchorPlaceRejected("Chiudi a 90° non disponibile: ${res.reasonIt}")
                                    }
                                }
                            }),
                            shape = RoundedCornerShape(18.dp),
                            color = if (close90Available) Color(0xE616A34A) else Color(0xB312151E),
                            border = BorderStroke(
                                0.9.dp,
                                if (close90Available) Color.White.copy(alpha = 0.35f) else Color.White.copy(alpha = 0.16f)
                            ),
                            shadowElevation = if (close90Available) 6.dp else 2.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.AutoFixHigh,
                                    contentDescription = null,
                                    tint = if (close90Available) Color.White else Color.White.copy(alpha = 0.45f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Column {
                                    Text(
                                        text = "Chiudi a 90°",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (close90Available) Color.White else Color.White.copy(alpha = 0.55f),
                                        fontWeight = if (close90Available) FontWeight.Bold else FontWeight.Medium
                                    )
                                    if (!close90Available && close90Reason != null) {
                                        Text(
                                            text = close90Reason,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = Color(0xFFFBBF24).copy(alpha = 0.92f)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (scan.hasAutoDetectedCorners) {
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xDE1A1407),
                    border = BorderStroke(0.8.dp, Color(0xFFF59E0B).copy(alpha = 0.65f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = Color(0xFFF59E0B),
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Controlla gli angoli: armadi alti possono sembrare muri",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White
                        )
                    }
                }
            }

            if (showMergeChip) {
                val mergeLabel = when (previewMerge) {
                    is AutoMergeResult.Success -> "Unisci +${previewMerge.addedAutoCount} angoli auto"
                    else -> "Applica ${live.autoDetectedCorners.size} angoli auto"
                }
                Surface(
                    modifier = Modifier.springBounce(onClick = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        pendingAutoApply = PendingAutoApply(
                            corners = live.autoDetectedCorners,
                            closePerimeter = live.autoLoopClosed
                        )
                    }),
                    shape = RoundedCornerShape(999.dp),
                    color = palette.spatialBlue,
                    shadowElevation = 6.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 15.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = palette.onPrimaryAccent,
                            modifier = Modifier.size(15.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = mergeLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.onPrimaryAccent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }

            // Single sleek guided floating action pill
            val dockBg = if (palette.isDark) Color(0xEA0E1017) else SpatialColors.GlassWhite
            val dockInk = if (palette.isDark) palette.inkPrimary else Color(0xFF1D1D1F)
            val dockSec = if (palette.isDark) palette.inkSecondary else Color(0xFF6E6E73)
            val dockBorder = if (palette.isDark) Color.White.copy(alpha = 0.16f) else Color.White

            val primaryActionLabel: String
            val primaryActionColor: Color
            val primaryActionTextColor: Color
            val primaryActionEnabled: Boolean
            val primaryActionIcon: androidx.compose.ui.graphics.vector.ImageVector
            val onPrimaryAction: () -> Unit

            when {
                realigningCornerIdx != null -> {
                    val targetIdx = realigningCornerIdx!!
                    primaryActionLabel = if (hasFloorLock) "Conferma riallineamento" else "Inquadra Angolo ${targetIdx + 1}..."
                    primaryActionColor = if (hasFloorLock) Color(0xFFD97706) else palette.surfaceSoft
                    primaryActionTextColor = if (hasFloorLock) Color.White else dockSec
                    primaryActionEnabled = hasFloorLock
                    primaryActionIcon = Icons.Outlined.GpsFixed
                    onPrimaryAction = {
                        val realignHit = live.floorHit
                        if (realignHit != null) {
                            commandBus.requestRealignAllAnchors(
                                cornerIndex = targetIdx,
                                targetPoint = realignHit.floorPoint,
                                targetFloorY = realignHit.floorElevationY
                            )
                            realigningCornerIdx = null
                        }
                    }
                }
                scan.isClosed -> {
                    primaryActionLabel = "Salva & Modello 3D"
                    primaryActionColor = palette.sageGreen
                    primaryActionTextColor = Color.White
                    primaryActionEnabled = true
                    primaryActionIcon = Icons.Outlined.Check
                    onPrimaryAction = { requestSaveRoomWith90Guard() }
                }
                autoClosedReady -> {
                    primaryActionLabel = "Conferma ${live.autoDetectedCorners.size} angoli"
                    primaryActionColor = palette.sageGreen
                    primaryActionTextColor = Color.White
                    primaryActionEnabled = true
                    primaryActionIcon = Icons.Outlined.AutoAwesome
                    onPrimaryAction = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        commandBus.requestApplyAutoCorners(live.autoDetectedCorners, true)
                    }
                }
                autoPartialReady -> {
                    primaryActionLabel = "Usa ${live.autoDetectedCorners.size} angoli auto"
                    primaryActionColor = palette.spatialBlue
                    primaryActionTextColor = palette.onPrimaryAccent
                    primaryActionEnabled = true
                    primaryActionIcon = Icons.Outlined.AutoAwesome
                    onPrimaryAction = {
                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                        commandBus.requestApplyAutoCorners(live.autoDetectedCorners, false)
                    }
                }
                scan.corners.size >= 3 && scan.arPreviewSnap?.snappedToClose == true -> {
                    primaryActionLabel = "Chiudi Stanza"
                    primaryActionColor = palette.sageGreen
                    primaryActionTextColor = Color.White
                    primaryActionEnabled = true
                    primaryActionIcon = Icons.Outlined.Check
                    onPrimaryAction = onCloseArPerimeter
                }
                else -> {
                    val guideReady = isGuideActive && live.guideHit != null
                    val canPlace = if (isGuideActive) guideReady else hasFloorLock
                    primaryActionLabel = when {
                        isGuideActive && !guideReady -> live.guideWarningIt ?: "Mira lo spigolo sulla guida..."
                        !canPlace -> "Inquadra il pavimento..."
                        scan.corners.isEmpty() -> "Fissa 1° Angolo"
                        isGuideActive && liveGuideLenAbs != null ->
                            "Fissa Angolo (${scan.corners.size + 1}) · ${RoomGeometryEngine.formatLength(liveGuideLenAbs, state.unitSystem)}"
                        else -> "Fissa Angolo (${scan.corners.size + 1})"
                    }
                    primaryActionColor = when {
                        !canPlace -> palette.surfaceSoft
                        isGuideActive -> Color(0xFF16A34A)
                        else -> palette.spatialBlue
                    }
                    primaryActionTextColor = when {
                        !canPlace -> dockSec
                        isGuideActive -> Color.White
                        else -> palette.onPrimaryAccent
                    }
                    primaryActionEnabled = canPlace
                    primaryActionIcon = Icons.Outlined.Add
                    onPrimaryAction = { triggerPlaceCornerWithGuard() }
                }
            }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .shadow(16.dp, RoundedCornerShape(999.dp), ambientColor = Color(0x33000000), spotColor = Color(0x33000000)),
                shape = RoundedCornerShape(999.dp),
                color = dockBg,
                border = BorderStroke(1.dp, dockBorder)
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    // Left quick button: Undo when corners exist, or Manual Drawing shortcut when empty
                    if (scan.corners.isNotEmpty() || scan.isClosed) {
                        IconButton(
                            onClick = {
                                if (!scan.isClosed && scan.corners.isNotEmpty()) {
                                    commandBus.requestUndoLastAnchor()
                                }
                                onUndo()
                            }
                        ) {
                            Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Annulla", tint = dockInk)
                        }
                    } else {
                        IconButton(onClick = { onSelectMode(ScannerMode.MANUAL) }) {
                            Icon(Icons.Outlined.Draw, contentDescription = "Disegno Manuale", tint = dockSec)
                        }
                    }

                    // Center 1-Button Guided Primary Action
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .then(
                                if (primaryActionEnabled) {
                                    Modifier.springBounce(pressedScale = 0.96f, onClick = onPrimaryAction)
                                } else {
                                    Modifier
                                }
                            ),
                        shape = RoundedCornerShape(999.dp),
                        color = primaryActionColor,
                        shadowElevation = if (primaryActionEnabled) 4.dp else 0.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                primaryActionIcon,
                                contentDescription = null,
                                tint = primaryActionTextColor,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(7.dp))
                            Text(
                                text = primaryActionLabel,
                                style = MaterialTheme.typography.labelLarge,
                                color = primaryActionTextColor,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1
                            )
                        }
                    }

                    // Right contextual quick button:
                    // - Manual "+" tap when auto button is primary (so you can fix/place manually anytime)
                    // - Save "✓" when >= 3 corners placed & open
                    // - Reset when closed or empty
                    when {
                        (autoClosedReady || autoPartialReady) && hasFloorLock -> {
                            IconButton(onClick = { triggerPlaceCornerWithGuard() }) {
                                Icon(Icons.Outlined.Add, contentDescription = "Fissa angolo a mano", tint = dockInk)
                            }
                        }
                        !scan.isClosed && scan.corners.size >= 3 -> {
                            Surface(
                                modifier = Modifier.springBounce(onClick = { requestSaveRoomWith90Guard() }),
                                shape = RoundedCornerShape(999.dp),
                                color = palette.sageGreen
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                                ) {
                                    Icon(
                                        Icons.Outlined.Check,
                                        contentDescription = null,
                                        tint = Color.White,
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Text(
                                        text = "Salva",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = Color.White,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                        else -> {
                            IconButton(
                                onClick = {
                                    commandBus.requestClearAnchors()
                                    onReset()
                                },
                                enabled = scan.corners.isNotEmpty() || scan.isClosed
                            ) {
                                Icon(
                                    Icons.Outlined.Refresh,
                                    contentDescription = "Azzera",
                                    tint = if (scan.corners.isNotEmpty() || scan.isClosed) dockSec else dockSec.copy(alpha = 0.35f)
                                )
                            }
                        }
                    }
                }
            }
        }

        // Secondary Controls Bottom Sheet (keeps live camera uncluttered while walking!)
        if (showOptionsSheet) {
            ModalBottomSheet(
                onDismissRequest = { showOptionsSheet = false },
                containerColor = palette.surfacePure
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp)
                        .padding(bottom = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp)
                ) {
                        Text(
                            text = "Opzioni Rilievo",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.inkPrimary
                        )

                        // Tappa B: Plan Guide entry inside Options sheet too
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .springBounce(onClick = {
                                    showOptionsSheet = false
                                    if (availableGuideRooms.isNotEmpty()) {
                                        showPlanGuidePicker = true
                                    } else {
                                        onAnchorPlaceRejected("Disegna prima una stanza (anche senza foto) per usarla come guida.")
                                    }
                                }),
                            shape = RoundedCornerShape(16.dp),
                            color = if (scan.planGuide != null) FromPlanCornerColor.copy(alpha = 0.14f) else palette.surfaceSoft,
                            border = BorderStroke(
                                0.8.dp,
                                if (scan.planGuide != null) FromPlanCornerColor else palette.hairline
                            )
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(
                                        Icons.Outlined.Explore,
                                        contentDescription = null,
                                        tint = FromPlanCornerColor,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Column {
                                        Text(
                                            text = if (scan.planGuide != null) "Pianta guida: ${scan.planGuide.sourceRoomName}" else "Usa una pianta come guida",
                                            style = MaterialTheme.typography.labelLarge,
                                            color = palette.inkPrimary
                                        )
                                        Text(
                                            text = "Allinea una stanza disegnata sul pavimento (90°, Dritto, Libero)",
                                            style = MaterialTheme.typography.labelSmall,
                                            color = palette.inkSecondary
                                        )
                                    }
                                }
                                Text(
                                    text = if (scan.planGuide != null) "Cambia" else "Scegli",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = FromPlanCornerColor,
                                    fontWeight = FontWeight.Bold
                                )
                            }
                        }

                    SpatialSegmentedControl(
                        options = listOf("ARCore", "Disegno Manuale"),
                        selectedIndex = 0,
                        onSelect = { idx ->
                            if (idx == 1) {
                                showOptionsSheet = false
                                onSelectMode(ScannerMode.MANUAL)
                            }
                        },
                        modifier = Modifier.fillMaxWidth()
                    )

                    // Manual ceiling height slider (explicitly labeled manual per PR #3 #6)
                    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Altezza soffitto (manuale)",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.inkSecondary
                            )
                            Text(
                                text = RoomGeometryEngine.formatLength(scan.ceilingHeightMeters, state.unitSystem),
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.inkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Slider(
                            value = scan.ceilingHeightMeters,
                            onValueChange = onSetCeilingHeight,
                            valueRange = 2.20f..4.00f,
                            colors = SliderDefaults.colors(
                                thumbColor = palette.spatialBlue,
                                activeTrackColor = palette.spatialBlue,
                                inactiveTrackColor = palette.hairline
                            )
                        )
                    }

                    // Snap 90° toggle (relative to first wall)
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .springBounce(onClick = onToggleSnap90),
                        shape = RoundedCornerShape(16.dp),
                        color = if (scan.snap90Enabled) palette.surfaceTinted else palette.surfaceSoft,
                        border = BorderStroke(
                            0.8.dp,
                            if (scan.snap90Enabled) palette.spatialBlue.copy(alpha = 0.5f) else palette.hairline
                        )
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    Icons.Outlined.GridOn,
                                    contentDescription = null,
                                    tint = if (scan.snap90Enabled) palette.spatialBlue else palette.inkSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(10.dp))
                                Column {
                                    Text(
                                        text = if (scan.snap90Enabled) "Snap 90° attivo (su 1ª parete)" else "Misura libera (Raw ARCore)",
                                        style = MaterialTheme.typography.labelLarge,
                                        color = palette.inkPrimary
                                    )
                                    Text(
                                        text = "Allinea le pareti alla direzione della prima parete",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.inkSecondary
                                    )
                                }
                            }
                            Text(
                                text = if (scan.snap90Enabled) "ON" else "OFF",
                                style = MaterialTheme.typography.labelMedium,
                                color = if (scan.snap90Enabled) palette.spatialBlue else palette.inkSecondary,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    // Doors & Windows
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        ScannerPillButton(
                            icon = Icons.Outlined.DoorFront,
                            label = "+ Porta",
                            tint = palette.warmOak,
                            bg = palette.warmOak.copy(alpha = 0.14f),
                            onClick = {
                                onAddOpening(OpeningType.DOOR)
                                showOptionsSheet = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                        ScannerPillButton(
                            icon = Icons.Outlined.Window,
                            label = "+ Finestra",
                            tint = palette.spatialBlueSoft,
                            bg = palette.spatialBlueSoft.copy(alpha = 0.14f),
                            onClick = {
                                onAddOpening(OpeningType.WINDOW)
                                showOptionsSheet = false
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }

                    // Reset scan
                    if (scan.corners.isNotEmpty() || scan.isClosed) {
                        TextButton(
                            onClick = {
                                commandBus.requestClearAnchors()
                                onReset()
                                showOptionsSheet = false
                            },
                            modifier = Modifier.align(Alignment.CenterHorizontally)
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Azzera rilievo corrente")
                        }
                    }
                }
            }
        }

        pendingAutoApply?.let { pending ->
            val manualRef = scan.rawAnchorCorners.ifEmpty { scan.corners }
            val mergePlan = mergeManualAndAutoCorners(
                manualCorners = manualRef,
                manualOpenings = scan.openings,
                autoCorners = pending.corners,
                autoLoopClosed = pending.closePerimeter
            )
            val openingsNote = if (scan.openings.isNotEmpty()) " e ${scan.openings.size} infissi" else ""
            AlertDialog(
                onDismissRequest = { pendingAutoApply = null },
                title = { Text("Come vuoi applicare gli angoli auto?") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        when (mergePlan) {
                            is AutoMergeResult.Success -> {
                                Text(
                                    text = "Hai già ${scan.corners.size} angoli$openingsNote inseriti a mano. " +
                                        "\"Unisci (+${mergePlan.addedAutoCount})\" riordina i punti lungo il perimetro " +
                                        "mantenendo i tuoi angoli e gli infissi, oppure \"Sostituisci tutto\" riparte dai ${pending.corners.size} angoli auto."
                                )
                            }
                            is AutoMergeResult.Rejected -> {
                                Text(
                                    text = mergePlan.reasonIt,
                                    color = Color(0xFFD97706)
                                )
                            }
                        }
                        Text(
                            text = "Nota: controlla sempre gli angoli prima di salvare, perché un armadio alto a tutta parete può essere rilevato come muro.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkSecondary
                        )
                    }
                },
                confirmButton = {
                    when (mergePlan) {
                        is AutoMergeResult.Success -> {
                            Button(
                                onClick = {
                                    commandBus.requestMergeAutoCorners(
                                        slots = mergePlan.slots,
                                        remappedOpenings = mergePlan.remappedOpenings,
                                        closePerimeter = mergePlan.shouldClosePerimeter
                                    )
                                    pendingAutoApply = null
                                }
                            ) {
                                Text("Unisci (+${mergePlan.addedAutoCount})")
                            }
                        }
                        is AutoMergeResult.Rejected -> {
                            Button(
                                onClick = {
                                    onAnchorPlaceRejected(mergePlan.reasonIt)
                                    pendingAutoApply = null
                                }
                            ) {
                                Text("Mantieni manuali")
                            }
                        }
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { pendingAutoApply = null }) {
                            Text("Annulla")
                        }
                        TextButton(
                            onClick = {
                                commandBus.requestApplyAutoCorners(pending.corners, pending.closePerimeter)
                                pendingAutoApply = null
                            }
                        ) {
                            Text("Sostituisci tutto", color = Color(0xFFD97706))
                        }
                    }
                }
            )
        }

        // Point #8: «Fissa comunque» anchors the EXACT frozen point shown in this dialog
        pendingProjectedConfirmHit?.let { frozenHit ->
            AlertDialog(
                onDismissRequest = { pendingProjectedConfirmHit = null },
                title = { Text("Confermi l'angolo stimato?") },
                text = {
                    Text(
                        text = "Nessuna parete nota in questa direzione: il punto sul pavimento " +
                            "(${RoomGeometryEngine.formatLength(frozenHit.distanceMeters, state.unitSystem)}) è stimato dalla quota del 1° angolo. " +
                            "Se confermi verrà fissato esattamente questo punto senza ricampionare la camera."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            commandBus.requestPlaceExactAnchor(
                                point = frozenHit.floorPoint,
                                floorElevationY = frozenHit.floorElevationY,
                                closeAfter = false
                            )
                            pendingProjectedConfirmHit = null
                        }
                    ) {
                        Text("Fissa comunque")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { pendingProjectedConfirmHit = null }) {
                        Text("Annulla")
                    }
                }
            )
        }

        // Point #2: «Scrivi misura» dialog (exact tape-measure length along active guide line)
        if (showMeasureDialog) {
            val activeGuide = Guide90Solver.computeGuideLine(scan.corners, scan.guideMode)
            val parsedMeters = measureInputText.trim().replace(',', '.').toFloatOrNull()
            val candidatePt = if (activeGuide != null && parsedMeters != null) {
                Guide90Solver.pointAtMeasuredLength(activeGuide, parsedMeters, measureDirectionSign)
            } else {
                null
            }
            val wouldSelfIntersect = candidatePt != null &&
                RoomGeometryEngine.hasSelfIntersection(scan.corners + candidatePt, closed = false)
            val canConfirmMeasure = candidatePt != null && !wouldSelfIntersect

            AlertDialog(
                onDismissRequest = { showMeasureDialog = false },
                title = { Text("Scrivi misura (${scan.guideMode.labelIt})") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text(
                            text = "Inserisci la lunghezza misurata col metro lungo la guida ${scan.guideMode.labelIt}.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkSecondary
                        )
                        OutlinedTextField(
                            value = measureInputText,
                            onValueChange = { measureInputText = it },
                            label = { Text("Lunghezza parete (metri)") },
                            placeholder = { Text("es. 3,45") },
                            suffix = { Text("m") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            isError = measureInputText.isNotBlank() && !canConfirmMeasure
                        )
                        if (wouldSelfIntersect) {
                            Text(
                                text = "Questa misura incrocerebbe una parete esistente: inverti la direzione o verifica il valore.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFEF4444)
                            )
                        }
                        Surface(
                            modifier = Modifier.springBounce(onClick = { measureDirectionSign = -measureDirectionSign }),
                            shape = RoundedCornerShape(12.dp),
                            color = palette.surfaceTinted
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.SwapHoriz,
                                    contentDescription = null,
                                    tint = palette.spatialBlue,
                                    modifier = Modifier.size(16.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (measureDirectionSign >= 0f) "Direzione: lato positivo (tocca per invertire)" else "Direzione: lato opposto (tocca per invertire)",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = palette.spatialBlue,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(
                        enabled = canConfirmMeasure,
                        onClick = {
                            if (candidatePt != null) {
                                commandBus.requestPlaceExactAnchor(
                                    point = candidatePt,
                                    floorElevationY = scan.arFloorElevationY,
                                    closeAfter = false
                                )
                                showMeasureDialog = false
                            }
                        }
                    ) {
                        Text("Fissa angolo")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showMeasureDialog = false }) {
                        Text("Annulla")
                    }
                }
            )
        }

        // Point #4: Tap on an already-placed corner -> «Riparti da qui» & «Riallinea»
        tappedCornerIdx?.let { idx ->
            val canTruncate = idx < scan.corners.lastIndex || scan.isClosed
            AlertDialog(
                onDismissRequest = { tappedCornerIdx = null },
                title = { Text("Angolo ${idx + 1}") },
                text = {
                    Text(
                        text = "Scegli «Riparti da qui» per rimuovere gli angoli successivi e riprendere il rilievo, " +
                            "oppure «Riallinea» per mirare di nuovo questo angolo e spostare tutti gli ancoraggi dello scarto dopo una perdita di tracciamento."
                    )
                },
                confirmButton = {
                    Button(
                        onClick = {
                            realigningCornerIdx = idx
                            tappedCornerIdx = null
                        }
                    ) {
                        Text("Riallinea")
                    }
                },
                dismissButton = {
                    Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(onClick = { tappedCornerIdx = null }) {
                            Text("Annulla")
                        }
                        if (canTruncate) {
                            TextButton(
                                onClick = {
                                    commandBus.requestTruncateAfter(idx)
                                    tappedCornerIdx = null
                                }
                            ) {
                                Text("Riparti da qui", color = Color(0xFFD97706))
                            }
                        }
                    }
                }
            )
        }

        // Priority #6: Confirm before saving an OPEN (unclosed) room
        pendingOpenRoomSave?.let { openPrompt ->
            AlertDialog(
                onDismissRequest = { pendingOpenRoomSave = null },
                title = { Text("Stanza non ancora chiusa") },
                text = { Text(openPrompt.messageIt) },
                confirmButton = {
                    Button(
                        onClick = { pendingOpenRoomSave = null }
                    ) {
                        Text("Continua il rilievo")
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = {
                            pendingOpenRoomSave = null
                            requestSaveRoomWith90Guard(skipOpenConfirm = true)
                        }
                    ) {
                        Text(openPrompt.confirmSaveLabelIt, color = Color(0xFFD97706))
                    }
                }
            )
        }

        // Orthogonal-room save guard in ALL modes (90°, Dritto, AND Libero)
        pendingNearlyOrthoSave?.let { check ->
            val maxShiftCm = (check.maxCornerShiftMeters * 100f).roundToInt()
            val canSquare = check.squaredCorners != null
            AlertDialog(
                onDismissRequest = { pendingNearlyOrthoSave = null },
                title = { Text("Pareti leggermente fuori asse") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            text = if (canSquare) {
                                "Almeno una parete devia di ${check.maxWallDeviationDeg.roundToInt()}° rispetto agli assi della 1ª parete."
                            } else {
                                "La stanza non si chiude a 90°: ricontrolla il 1° angolo " +
                                    "(parete fuori asse di ${check.maxWallDeviationDeg.roundToInt()}°)."
                            }
                        )
                        if (canSquare) {
                            Text(
                                text = "Con «Raddrizza a 90°» l'angolo che cambia di più si sposta di $maxShiftCm cm.",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = palette.inkPrimary
                            )
                        }
                    }
                },
                confirmButton = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        if (canSquare) {
                            Button(
                                modifier = Modifier.fillMaxWidth(),
                                onClick = {
                                    val squared = check.squaredCorners
                                    pendingNearlyOrthoSave = null
                                    if (onSaveRoom(squared)) commandBus.requestClearAnchors()
                                }
                            ) {
                                Text("Raddrizza a 90°")
                            }
                        }
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (canSquare) palette.surfaceSoft else palette.spatialBlue,
                                contentColor = if (canSquare) palette.inkPrimary else palette.onPrimaryAccent
                            ),
                            onClick = { pendingNearlyOrthoSave = null }
                        ) {
                            Text("Torna al rilievo")
                        }
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                pendingNearlyOrthoSave = null
                                if (onSaveRoom(null)) commandBus.requestClearAnchors()
                            }
                        ) {
                            Text("Salva così", color = Color(0xFFD97706))
                        }
                    }
                }
            )
        }

        // Tappa B: Length (> 20 cm), signed turn (> 20°), or extra corner beyond plan warning
        scan.pendingWallDiscrepancy?.let { alert ->
            val dialogTitle = when {
                alert.isExtraCorner -> "Angolo in più rispetto alla pianta"
                alert.turnExceedsTolerance && alert.isOppositeTurnDirection -> "Verso opposto rispetto alla pianta (P${alert.wallIndex + 1})"
                alert.turnExceedsTolerance -> "Angolo diverso dalla pianta (P${alert.wallIndex + 1})"
                else -> "Scarto parete ${alert.wallIndex + 1} (> 20 cm)"
            }
            AlertDialog(
                onDismissRequest = onDismissWallDiscrepancy,
                title = { Text(dialogTitle) },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        alert.extraCornerMessageIt?.let { extraMsg ->
                            Text(
                                text = extraMsg,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFD97706)
                            )
                        }
                        alert.turnWarningMessageIt?.let { turnMsg ->
                            Text(
                                text = turnMsg,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFDC2626)
                            )
                        }
                        alert.formattedComparisonIt?.takeIf { alert.lengthExceedsTolerance }?.let { comparison ->
                            Text(
                                text = comparison,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color(0xFFD97706)
                            )
                            alert.diffMeters?.let { diff ->
                                Text(
                                    text = "Differenza ${PlanGuideAligner.formatSignedDiffComma(diff)} (> 20 cm).",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = palette.inkSecondary
                                )
                            }
                        }
                        Text(
                            text = "La misura vince sempre sulla pianta: vuoi rifare l'angolo o tenere la misura rilevata?"
                        )
                    }
                },
                confirmButton = {
                    Button(
                        onClick = {
                            if (scan.corners.isNotEmpty()) {
                                commandBus.requestUndoLastAnchor()
                            }
                            onRedoLastCornerForDiscrepancy()
                        }
                    ) {
                        Text("Rifai l'angolo")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissWallDiscrepancy) {
                        Text("Tieni la misura")
                    }
                }
            )
        }

        // Tappa B Point #2: Plan guide room & start/second corner picker
        if (showPlanGuidePicker) {
            PlanGuidePickerDialog(
                rooms = availableGuideRooms,
                unitSystem = state.unitSystem,
                existingCornersCount = scan.corners.size,
                onDismiss = { showPlanGuidePicker = false },
                onConfirm = { room, sIdx, secIdx ->
                    if (scan.corners.isNotEmpty()) {
                        showPlanGuidePicker = false
                        pendingPlanGuideStart = PendingPlanGuideStart(room, sIdx, secIdx)
                    } else if (onStartPlanGuide(room, sIdx, secIdx, false)) {
                        commandBus.requestClearAnchors()
                        showPlanGuidePicker = false
                    }
                }
            )
        }

        // Confirmation when starting plan guide while corners are already pinned
        pendingPlanGuideStart?.let { pending ->
            AlertDialog(
                onDismissRequest = { pendingPlanGuideStart = null },
                title = { Text("Hai già ${scan.corners.size} angoli fissati") },
                text = {
                    Text(
                        text = "Vuoi mantenere gli angoli già fissati oppure ricominciare da zero? " +
                            "Se li tieni, l'allineamento abbina per indice: il 1° e il 2° angolo scelti sulla pianta devono corrispondere ai primi due già fissati."
                    )
                },
                confirmButton = {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = {
                                if (onStartPlanGuide(pending.room, pending.startIdx, pending.secondIdx, true)) {
                                    pendingPlanGuideStart = null
                                }
                            }
                        ) {
                            Text("Tieni gli angoli già fissati")
                        }
                        Button(
                            modifier = Modifier.fillMaxWidth(),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFFD97706),
                                contentColor = Color.White
                            ),
                            onClick = {
                                if (onStartPlanGuide(pending.room, pending.startIdx, pending.secondIdx, false)) {
                                    commandBus.requestClearAnchors()
                                    pendingPlanGuideStart = null
                                }
                            }
                        ) {
                            Text("Ricomincia")
                        }
                        TextButton(
                            modifier = Modifier.fillMaxWidth(),
                            onClick = { pendingPlanGuideStart = null }
                        ) {
                            Text("Annulla")
                        }
                    }
                }
            )
        }

        // Tappa B Point #8: Live wall-by-wall comparison preview inside scanner
        if (showLivePlanComparison && scan.planGuide != null) {
            val rows = remember(scan.planGuide, scan.corners, scan.fromPlanCornerIndices, scan.isClosed) {
                PlanGuideAligner.buildWallComparisonTable(
                    orderedPlanCorners = scan.planGuide.orderedPlanCorners,
                    measuredCorners = scan.corners,
                    fromPlanCornerIndices = scan.fromPlanCornerIndices,
                    isMeasuredClosed = scan.isClosed || scan.corners.size == scan.planGuide.orderedPlanCorners.size
                )
            }
            PlanComparisonDialog(
                summary = PlanComparisonSummary(
                    roomName = scan.roomName,
                    sourcePlanName = scan.planGuide.sourceRoomName,
                    rows = rows,
                    measuredCornersCount = scan.corners.size,
                    planCornersCount = scan.planGuide.orderedPlanCorners.size
                ),
                onDismiss = { showLivePlanComparison = false }
            )
        }

        // Point #5: Exit confirmation when corners exist in live AR scanner
        if (showExitConfirmDialog) {
            AlertDialog(
                onDismissRequest = { showExitConfirmDialog = false },
                title = { Text("Chiudere lo scanner AR?") },
                text = {
                    Text(
                        text = "Hai ${scan.corners.size} angoli fissati non ancora salvati. " +
                            "Se esci adesso il rilievo corrente verrà azzerato."
                    )
                },
                confirmButton = {
                    Button(
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Color(0xFFEF4444),
                            contentColor = Color.White
                        ),
                        onClick = {
                            commandBus.requestClearAnchors()
                            onReset()
                            showExitConfirmDialog = false
                            onExitArScanner()
                        }
                    ) {
                        Text("Esci senza salvare")
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showExitConfirmDialog = false }) {
                        Text("Continua rilievo")
                    }
                }
            )
        }
    }
}

/**
 * Honest, dedicated Manual 2D Floorplan Drawing mode ("Disegno Manuale"):
 * Used on devices without ARCore or when the user chooses manual drafting.
 * Tap directly on the metric grid to place room corners; zero simulated AR telemetry.
 */
@Composable
private fun ManualDrawingContent(
    state: RoomScanUiState,
    canUseArCore: Boolean,
    isCheckingArCore: Boolean,
    canInstallArCore: Boolean,
    onInstallArCore: () -> Unit,
    onPlaceManualCorner: (Point2D) -> Unit,
    onAddOpening: (OpeningType) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onToggleSnap90: () -> Unit,
    onSelectMode: (ScannerMode) -> Unit,
    onSetCeilingHeight: (Float) -> Unit,
    onSetManualFloorPlan: (FloorPlanReference) -> Unit,
    onToggleFloorPlanVisibility: () -> Unit,
    onSetFloorPlanOpacity: (Float) -> Unit,
    onRemoveManualFloorPlan: () -> Unit,
    onShowMessage: (String) -> Unit,
    onSaveRoom: () -> Unit
) {
    val context = LocalContext.current
    val palette = SpatialColors.current
    val scan = state.scan
    val overlay = scan.floorPlanOverlay
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

    // Tappa A: Floor plan import & calibration states
    var showImportSourceDialog by remember { mutableStateOf(false) }
    var pendingPdfChoice by remember { mutableStateOf<Pair<Uri, Int>?>(null) }
    var pendingCalibrationBitmap by remember { mutableStateOf<Pair<Bitmap, Boolean>?>(null) }
    var loadedOverlayImage by remember { mutableStateOf<ImageBitmap?>(null) }
    var pendingOpenManualSave by remember { mutableStateOf<OpenRoomSavePrompt?>(null) }

    fun requestManualSaveWithOpenGuard() {
        val openPrompt = evaluateOpenRoomSavePrompt(
            corners = scan.corners,
            isClosed = scan.isClosed,
            planGuideCornerCount = null
        )
        if (openPrompt != null &&
            !RoomGeometryEngine.hasSelfIntersection(scan.corners, closed = true) &&
            RoomGeometryEngine.polygonArea(scan.corners) >= 0.10f
        ) {
            pendingOpenManualSave = openPrompt
        } else {
            onSaveRoom()
        }
    }

    LaunchedEffect(overlay?.reference?.imageFileName) {
        val fileName = overlay?.reference?.imageFileName
        loadedOverlayImage = if (fileName != null) {
            withContext(Dispatchers.IO) {
                FloorPlanStorage.loadSavedFloorPlanBitmap(context, fileName)?.asImageBitmap()
            }
        } else {
            null
        }
    }

    val imagePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                FloorPlanStorage.loadImageFromUri(context, uri)
            }
            when (res) {
                is FloorPlanLoadResult.Success -> pendingCalibrationBitmap = res.bitmap to false
                is FloorPlanLoadResult.Error -> onShowMessage(res.messageIt)
            }
        }
    }

    val pdfPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            when (val inspected = withContext(Dispatchers.IO) { FloorPlanStorage.inspectPdfPageCount(context, uri) }) {
                is PdfInspectResult.Error -> onShowMessage(inspected.messageIt)
                is PdfInspectResult.Success -> {
                    if (inspected.pageCount == 1) {
                        val rendered = withContext(Dispatchers.IO) {
                            FloorPlanStorage.renderPdfPage(context, uri, pageIndex = 0)
                        }
                        when (rendered) {
                            is FloorPlanLoadResult.Success -> pendingCalibrationBitmap = rendered.bitmap to true
                            is FloorPlanLoadResult.Error -> onShowMessage(rendered.messageIt)
                        }
                    } else {
                        pendingPdfChoice = uri to inspected.pageCount
                    }
                }
            }
        }
    }

    val dimPaint = remember(palette.inkPrimary) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.inkPrimary.toArgb()
            textSize = 24f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val dimBgPaint = remember(palette.dockGlassBg) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.dockGlassBg.toArgb()
            style = Paint.Style.FILL
        }
    }
    val dimBorderPaint = remember(palette.hairline) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = palette.hairline.toArgb()
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg)
            .navigationBarsPadding()
            .padding(bottom = 94.dp)
    ) {
        // Header explicitly labeled "Disegno Manuale"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (canUseArCore) {
                SpatialSegmentedControl(
                    options = listOf("ARCore", "Disegno Manuale"),
                    selectedIndex = 1,
                    onSelect = { idx -> if (idx == 0) onSelectMode(ScannerMode.ARCORE) },
                    modifier = Modifier.weight(1f)
                )
            } else {
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.Draw, contentDescription = null, tint = palette.spatialBlue, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text("Disegno Manuale", style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary)
                        Text(
                            text = when {
                                isCheckingArCore -> "Verifica supporto ARCore in corso..."
                                canInstallArCore -> "ARCore installabile · Oppure tocca la griglia per disegnare"
                                else -> "ARCore non disponibile · Tocca la griglia per tracciare gli angoli"
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkSecondary
                        )
                    }
                }
            }

            Spacer(Modifier.width(8.dp))

            Surface(
                modifier = Modifier.springBounce(onClick = onToggleSnap90),
                shape = RoundedCornerShape(999.dp),
                color = if (scan.snap90Enabled) palette.surfaceTinted else palette.surfacePure,
                border = BorderStroke(0.8.dp, if (scan.snap90Enabled) palette.spatialBlue.copy(alpha = 0.5f) else palette.hairline)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        Icons.Outlined.GridOn,
                        contentDescription = null,
                        tint = if (scan.snap90Enabled) palette.spatialBlue else palette.inkSecondary,
                        modifier = Modifier.size(14.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = if (scan.snap90Enabled) "Snap 90°" else "Libero",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (scan.snap90Enabled) palette.spatialBlue else palette.inkSecondary
                    )
                }
            }
        }

        // Tappa A: «Carica pianta» bar + overlay transparency & show/hide controls
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 8.dp),
            shape = RoundedCornerShape(16.dp),
            color = palette.surfacePure,
            border = BorderStroke(0.6.dp, palette.hairline)
        ) {
            if (overlay == null) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Hai già una pianta su carta o PDF?",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary,
                        modifier = Modifier.weight(1f)
                    )
                    Surface(
                        modifier = Modifier.springBounce(onClick = { showImportSourceDialog = true }),
                        shape = RoundedCornerShape(999.dp),
                        color = palette.surfaceTinted,
                        border = BorderStroke(0.8.dp, palette.spatialBlue.copy(alpha = 0.45f))
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Image,
                                contentDescription = null,
                                tint = palette.spatialBlue,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                text = "Carica pianta",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.spatialBlue,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            } else {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 10.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    IconButton(
                        onClick = onToggleFloorPlanVisibility,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Icon(
                            if (overlay.visible) Icons.Outlined.Visibility else Icons.Outlined.VisibilityOff,
                            contentDescription = if (overlay.visible) "Nascondi pianta" else "Mostra pianta",
                            tint = if (overlay.visible) palette.spatialBlue else palette.inkSecondary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Text(
                        text = "${(overlay.opacity * 100f).roundToInt()}%",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary
                    )
                    Slider(
                        value = overlay.opacity,
                        onValueChange = onSetFloorPlanOpacity,
                        valueRange = 0.15f..0.95f,
                        enabled = overlay.visible,
                        modifier = Modifier.weight(1f).height(24.dp),
                        colors = SliderDefaults.colors(
                            thumbColor = palette.spatialBlue,
                            activeTrackColor = palette.spatialBlue,
                            inactiveTrackColor = palette.hairline
                        )
                    )
                    Surface(
                        modifier = Modifier.springBounce(onClick = { showImportSourceDialog = true }),
                        shape = RoundedCornerShape(999.dp),
                        color = palette.canvasBg
                    ) {
                        Text(
                            text = "Cambia",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkPrimary,
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp)
                        )
                    }
                    IconButton(
                        onClick = onRemoveManualFloorPlan,
                        modifier = Modifier.size(32.dp)
                    ) {
                        Icon(
                            Icons.Outlined.Close,
                            contentDescription = "Rimuovi pianta",
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(17.dp)
                        )
                    }
                }
            }
        }

        if (canInstallArCore) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 8.dp)
                    .springBounce(onClick = onInstallArCore),
                shape = RoundedCornerShape(14.dp),
                color = palette.surfaceTinted,
                border = BorderStroke(0.8.dp, palette.spatialBlue.copy(alpha = 0.4f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Outlined.GetApp, contentDescription = null, tint = palette.spatialBlue, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Dispositivo compatibile: installa Google Play Services for AR",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.spatialBlue
                    )
                }
            }
        }

        // Interactive 2D Metric Drafting Board
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .shadow(6.dp, RoundedCornerShape(24.dp), ambientColor = palette.shadowTint, spotColor = palette.shadowTint),
            shape = RoundedCornerShape(24.dp),
            color = palette.blueprintPaper,
            border = if (palette.isDark) BorderStroke(0.8.dp, palette.hairline) else null
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .pointerInput(Unit) {
                        detectTransformGestures { _, pan, gestureZoom, _ ->
                            zoom = (zoom * gestureZoom).coerceIn(0.4f, 5.0f)
                            panX += pan.x
                            panY += pan.y
                        }
                    }
                    .pointerInput(zoom, panX, panY, scan.snap90Enabled, scan.isClosed, overlay != null) {
                        detectTapGestures { tapOffset ->
                            if (scan.isClosed) return@detectTapGestures
                            val pxPerMeter = FloorPlanOverlayMath.BASE_MANUAL_PX_PER_METER * zoom
                            val ox = size.width * 0.5f + panX
                            val oy = size.height * 0.5f + panY
                            val rawX = (tapOffset.x - ox) / pxPerMeter
                            val rawY = (tapOffset.y - oy) / pxPerMeter
                            // Tappa A #6: 1 cm rounding when a floor plan is loaded, 10 cm otherwise
                            val hasPlan = overlay != null
                            val gridX = FloorPlanOverlayMath.snapManualGridCoordinate(rawX, hasPlan)
                            val gridY = FloorPlanOverlayMath.snapManualGridCoordinate(rawY, hasPlan)
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPlaceManualCorner(Point2D(gridX, gridY))
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pxPerMeter = FloorPlanOverlayMath.BASE_MANUAL_PX_PER_METER * zoom
                    val ox = size.width * 0.5f + panX
                    val oy = size.height * 0.5f + panY

                    fun worldToPx(p: Point2D) = Offset(ox + p.x * pxPerMeter, oy + p.y * pxPerMeter)

                    // Tappa A #5: Draw calibrated floor plan UNDER the metric grid using (sx, sy), locked to zoom & pan
                    val bgImg = loadedOverlayImage
                    if (overlay != null && overlay.visible && bgImg != null) {
                        val rect = FloorPlanOverlayMath.computeOverlayScreenRect(
                            imageWidthPx = overlay.reference.imageWidthPx,
                            imageHeightPx = overlay.reference.imageHeightPx,
                            metersPerPixelX = overlay.reference.effectiveMetersPerPixelX,
                            metersPerPixelY = overlay.reference.effectiveMetersPerPixelY,
                            pxPerMeter = pxPerMeter,
                            originX = ox,
                            originY = oy
                        )
                        drawImage(
                            image = bgImg,
                            dstOffset = IntOffset(rect.left.roundToInt(), rect.top.roundToInt()),
                            dstSize = IntSize(
                                rect.width.roundToInt().coerceAtLeast(1),
                                rect.height.roundToInt().coerceAtLeast(1)
                            ),
                            alpha = overlay.opacity
                        )
                    }

                    // Metric drafting grid (0.5m minor, 1.0m major)
                    val stepHalf = pxPerMeter * 0.5f
                    val startGX = floor((-ox / stepHalf).toDouble()).toInt() - 1
                    val endGX = floor(((size.width - ox) / stepHalf).toDouble()).toInt() + 1
                    val startGY = floor((-oy / stepHalf).toDouble()).toInt() - 1
                    val endGY = floor(((size.height - oy) / stepHalf).toDouble()).toInt() + 1

                    for (gx in startGX..endGX) {
                        val x = ox + gx * stepHalf
                        val major = gx % 2 == 0
                        drawLine(
                            color = if (major) palette.blueprintGridMajor else palette.blueprintGridMinor,
                            start = Offset(x, 0f),
                            end = Offset(x, size.height),
                            strokeWidth = if (major) 1.4f else 0.7f
                        )
                    }
                    for (gy in startGY..endGY) {
                        val y = oy + gy * stepHalf
                        val major = gy % 2 == 0
                        drawLine(
                            color = if (major) palette.blueprintGridMajor else palette.blueprintGridMinor,
                            start = Offset(0f, y),
                            end = Offset(size.width, y),
                            strokeWidth = if (major) 1.4f else 0.7f
                        )
                    }

                    // Origin crosshair
                    drawCircle(palette.spatialBlue.copy(alpha = 0.25f), radius = 6f, center = Offset(ox, oy))

                    if (scan.corners.size >= 2) {
                        val path = Path()
                        scan.corners.forEachIndexed { idx, p ->
                            val pt = worldToPx(p)
                            if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                        }
                        if (scan.isClosed) {
                            path.close()
                            drawPath(path, color = palette.spatialBlue.copy(alpha = 0.12f))
                        }
                        drawPath(
                            path = path,
                            color = palette.blueprintWall,
                            style = Stroke(width = 8f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                        )
                    }

                    // Corner nodes (first corner green to show closure target)
                    scan.corners.forEachIndexed { idx, p ->
                        val pt = worldToPx(p)
                        if (idx == 0 && scan.corners.size >= 3 && !scan.isClosed) {
                            drawCircle(palette.sageGreen.copy(alpha = 0.22f), radius = 22f, center = pt)
                        }
                        drawCircle(
                            color = if (idx == 0) palette.sageGreen else palette.spatialBlue,
                            radius = 9f,
                            center = pt
                        )
                        drawCircle(color = palette.blueprintPaper, radius = 3.5f, center = pt)
                    }

                    // Live wall lengths along every drawn segment
                    val segCount = if (scan.isClosed) scan.corners.size else (scan.corners.size - 1).coerceAtLeast(0)
                    drawIntoCanvas { canvas ->
                        val native = canvas.nativeCanvas
                        for (i in 0 until segCount) {
                            val a = scan.corners[i]
                            val b = scan.corners[(i + 1) % scan.corners.size]
                            val len = RoomGeometryEngine.distance(a, b)
                            val pA = worldToPx(a)
                            val pB = worldToPx(b)
                            val mx = (pA.x + pB.x) * 0.5f
                            val my = (pA.y + pB.y) * 0.5f
                            val label = RoomGeometryEngine.formatLength(len, state.unitSystem)
                            val tw = dimPaint.measureText(label)
                            native.drawRoundRect(mx - tw * 0.5f - 10f, my - 15f, mx + tw * 0.5f + 10f, my + 15f, 15f, 15f, dimBgPaint)
                            native.drawRoundRect(mx - tw * 0.5f - 10f, my - 15f, mx + tw * 0.5f + 10f, my + 15f, 15f, 15f, dimBorderPaint)
                            native.drawText(label, mx, my + 8f, dimPaint)
                        }
                    }
                }

                // Live Area / Hint Pill
                val liveArea = remember(scan.corners) { RoomGeometryEngine.polygonArea(scan.corners) }
                Surface(
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = palette.dockGlassBg,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.6.dp, palette.hairline)
                ) {
                    val hint = when {
                        scan.corners.isEmpty() && overlay != null -> "Pianta attiva (precisione 1 cm) · Tocca gli angoli"
                        scan.corners.isEmpty() -> "Tocca la griglia (1 quadrato = 1 m) per fissare il 1° angolo"
                        scan.isClosed -> "Perimetro chiuso · ${RoomGeometryEngine.formatArea(liveArea, state.unitSystem)}"
                        scan.corners.size >= 3 -> "${RoomGeometryEngine.formatArea(liveArea, state.unitSystem)} · Tocca il punto verde per chiudere"
                        else -> "${scan.corners.size} angoli · Tocca la griglia per continuare"
                    }
                    Text(
                        text = hint,
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkPrimary,
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 6.dp)
                    )
                }
            }
        }

        // Bottom Manual Drafting Controls
        ScannerControlDock(
            scan = scan,
            unitSystem = state.unitSystem,
            primaryEnabled = scan.corners.size >= 3,
            primaryLabel = "Salva & 3D",
            onPlaceCorner = { requestManualSaveWithOpenGuard() },
            onAddOpening = onAddOpening,
            onUndo = onUndo,
            onReset = onReset,
            onSetCeilingHeight = onSetCeilingHeight,
            onSaveRoom = { requestManualSaveWithOpenGuard() },
            forceDarkDock = palette.isDark,
            manualModeDock = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }

    pendingOpenManualSave?.let { openPrompt ->
        AlertDialog(
            onDismissRequest = { pendingOpenManualSave = null },
            title = { Text("Stanza non ancora chiusa") },
            text = { Text(openPrompt.messageIt) },
            confirmButton = {
                Button(onClick = { pendingOpenManualSave = null }) {
                    Text("Continua il rilievo")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = {
                        pendingOpenManualSave = null
                        onSaveRoom()
                    }
                ) {
                    Text(openPrompt.confirmSaveLabelIt, color = Color(0xFFD97706))
                }
            }
        )
    }

    // Tappa A: Source picker dialog (Photo Picker for images, OpenDocument for PDFs — zero permissions!)
    if (showImportSourceDialog) {
        AlertDialog(
            onDismissRequest = { showImportSourceDialog = false },
            containerColor = palette.surfacePure,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Carica pianta di riferimento", color = palette.inkPrimary) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        text = "Scegli una foto della planimetria oppure un documento PDF locale. L'immagine resta salvata solo sul telefono e non viene inclusa nell'export JSON.",
                        style = MaterialTheme.typography.bodySmall,
                        color = palette.inkSecondary
                    )
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .springBounce(onClick = {
                                showImportSourceDialog = false
                                imagePickerLauncher.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            }),
                        shape = RoundedCornerShape(16.dp),
                        color = palette.surfaceTinted
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.Image, contentDescription = null, tint = palette.spatialBlue)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Immagine o Foto", style = MaterialTheme.typography.titleSmall, color = palette.inkPrimary, fontWeight = FontWeight.Bold)
                                Text("Apre il Photo Picker di Android (EXIF + raddrizzamento)", style = MaterialTheme.typography.labelSmall, color = palette.inkSecondary)
                            }
                        }
                    }
                    Surface(
                        modifier = Modifier
                            .fillMaxWidth()
                            .springBounce(onClick = {
                                showImportSourceDialog = false
                                pdfPickerLauncher.launch(arrayOf("application/pdf"))
                            }),
                        shape = RoundedCornerShape(16.dp),
                        color = palette.canvasBg,
                        border = BorderStroke(0.6.dp, palette.hairline)
                    ) {
                        Row(
                            modifier = Modifier.padding(14.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(Icons.Outlined.PictureAsPdf, contentDescription = null, tint = palette.warmOak)
                            Spacer(Modifier.width(12.dp))
                            Column {
                                Text("Documento PDF", style = MaterialTheme.typography.titleSmall, color = palette.inkPrimary, fontWeight = FontWeight.Bold)
                                Text("Scegli la pagina e imposta la scala metrica", style = MaterialTheme.typography.labelSmall, color = palette.inkSecondary)
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { showImportSourceDialog = false }) {
                    Text("Annulla", color = palette.inkSecondary)
                }
            }
        )
    }

    // Tappa A: Multi-page PDF selector
    pendingPdfChoice?.let { (pdfUri, pageCount) ->
        PdfPageSelectorDialog(
            pdfUri = pdfUri,
            pageCount = pageCount,
            onDismiss = { pendingPdfChoice = null },
            onPageSelected = { pageIndex ->
                pendingPdfChoice = null
                scope.launch {
                    val rendered = withContext(Dispatchers.IO) {
                        FloorPlanStorage.renderPdfPage(context, pdfUri, pageIndex = pageIndex)
                    }
                    when (rendered) {
                        is FloorPlanLoadResult.Success -> pendingCalibrationBitmap = rendered.bitmap to true
                        is FloorPlanLoadResult.Error -> onShowMessage(rendered.messageIt)
                    }
                }
            }
        )
    }

    // Tappa A: Full-screen 2-step calibration wizard (4-corner polyToPoly straighten + 2-point scale)
    pendingCalibrationBitmap?.let { (bmp, skipRectify) ->
        FloorPlanCalibrationDialog(
            initialBitmap = bmp,
            skipRectifyByDefault = skipRectify,
            unitSystem = state.unitSystem,
            onDismiss = { pendingCalibrationBitmap = null },
            onError = onShowMessage,
            onCompleted = { reference ->
                pendingCalibrationBitmap = null
                zoom = 1f
                panX = 0f
                panY = 0f
                onSetManualFloorPlan(reference)
            }
        )
    }
}

@Composable
private fun BoxScope.ArCoreFloorReticle(
    hasFloorLock: Boolean,
    isGuideActive: Boolean,
    guideLabel: String,
    guideWallLengthMeters: Float?,
    isProjectedContinuity: Boolean,
    requiresConfirmation: Boolean,
    hasWarning: Boolean,
    distanceMeters: Float?,
    hintText: String,
    snappedToClose: Boolean,
    snappedAngleDeg: Int?,
    unitSystem: UnitSystem
) {
    val accent by animateColorAsState(
        targetValue = when {
            hasWarning -> Color(0xFFF59E0B)
            snappedToClose -> Color(0xFF22C55E)
            isGuideActive && guideWallLengthMeters != null -> Color(0xFF22C55E)
            hasFloorLock && isProjectedContinuity -> Color(0xFF38BDF8)
            hasFloorLock -> Color(0xFFE8FF2A)
            else -> Color.White.copy(alpha = 0.7f)
        },
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "ar_reticle_color"
    )
    val scale by animateFloatAsState(
        targetValue = if (hasFloorLock && !hasWarning) 1.06f else 0.94f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "ar_reticle_scale"
    )

    // Crosshair circle centered strictly at (viewportWidth * 0.5, viewportHeight * 0.5)
    // with zero offset/padding so it matches hitTestArCore() pixel-for-pixel.
    Box(
        modifier = Modifier
            .align(Alignment.Center)
            .size(64.dp)
            .graphicsLayer { scaleX = scale; scaleY = scale },
        contentAlignment = Alignment.Center
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val r = size.minDimension * 0.43f
            drawCircle(color = accent.copy(alpha = if (hasFloorLock) 0.22f else 0.08f), radius = r)
            drawCircle(color = accent, radius = r, style = Stroke(width = 3f))
            drawCircle(color = accent, radius = 5.5f)
            if (isGuideActive) {
                // Vertical plumb hairline inside reticle to help sight the wall edge above furniture
                drawLine(
                    color = accent.copy(alpha = 0.85f),
                    start = Offset(center.x, 4f),
                    end = Offset(center.x, size.height - 4f),
                    strokeWidth = 2f
                )
            }
        }
    }

    // Distance/guide length label positioned independently below the crosshair circle.
    Surface(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(y = 56.dp)
            .padding(horizontal = 24.dp),
        shape = RoundedCornerShape(999.dp),
        color = Color(0xDE0E1017),
        border = BorderStroke(0.8.dp, accent.copy(alpha = 0.65f))
    ) {
        val label = when {
            hasWarning -> hintText
            isGuideActive && guideWallLengthMeters != null -> {
                val closeTag = if (snappedToClose) " · Chiudi" else ""
                "Guida $guideLabel · ${RoomGeometryEngine.formatLength(guideWallLengthMeters, unitSystem)}$closeTag"
            }
            hasFloorLock && distanceMeters != null -> {
                val continuityTag = when {
                    isProjectedContinuity && requiresConfirmation -> " · Stima (conferma)"
                    isProjectedContinuity -> " · Continuità"
                    else -> ""
                }
                val snapTag = when {
                    snappedToClose -> " · Chiudi"
                    snappedAngleDeg != null -> " · ${snappedAngleDeg}°"
                    else -> ""
                }
                "${RoomGeometryEngine.formatLength(distanceMeters, unitSystem)}$continuityTag$snapTag"
            }
            else -> hintText
        }
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (hasFloorLock || hasWarning) accent else Color.White,
            textAlign = TextAlign.Center,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun ScannerControlDock(
    scan: ActiveScanState,
    unitSystem: UnitSystem,
    primaryEnabled: Boolean,
    primaryLabel: String,
    autoApplyLabel: String? = null,
    autoApplyIsClosed: Boolean = false,
    showAutoCheckWarning: Boolean = false,
    onApplyAutoCorners: (() -> Unit)? = null,
    onPlaceCorner: () -> Unit,
    onAddOpening: (OpeningType) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onSetCeilingHeight: (Float) -> Unit,
    onSaveRoom: () -> Unit,
    forceDarkDock: Boolean,
    manualModeDock: Boolean = false,
    modifier: Modifier = Modifier
) {
    val palette = SpatialColors.current
    val dockBg = if (forceDarkDock) Color(0xEA0E1017) else SpatialColors.GlassWhite
    val dockInk = if (forceDarkDock) palette.inkPrimary else Color(0xFF1D1D1F)
    val dockSec = if (forceDarkDock) palette.inkSecondary else Color(0xFF6E6E73)
    val dockBorder = if (forceDarkDock) Color.White.copy(alpha = 0.14f) else Color.White

    Surface(
        modifier = modifier.shadow(16.dp, RoundedCornerShape(26.dp), ambientColor = Color(0x33000000), spotColor = Color(0x33000000)),
        shape = RoundedCornerShape(26.dp),
        color = dockBg,
        border = BorderStroke(1.dp, dockBorder)
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            if (showAutoCheckWarning) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(12.dp),
                    color = Color(0xFFF59E0B).copy(alpha = if (forceDarkDock) 0.18f else 0.14f),
                    border = BorderStroke(0.8.dp, Color(0xFFF59E0B).copy(alpha = 0.55f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.WarningAmber,
                            contentDescription = null,
                            tint = Color(0xFFD97706),
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = "Controlla gli angoli prima di salvare: un armadio alto a tutta parete può essere rilevato come muro.",
                            style = MaterialTheme.typography.labelSmall,
                            color = dockInk
                        )
                    }
                }
            }

            if (autoApplyLabel != null && onApplyAutoCorners != null) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .springBounce(pressedScale = 0.97f, onClick = onApplyAutoCorners),
                    shape = RoundedCornerShape(16.dp),
                    color = if (autoApplyIsClosed) palette.sageGreen else palette.spatialBlue,
                    shadowElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            Icons.Outlined.AutoAwesome,
                            contentDescription = null,
                            tint = if (autoApplyIsClosed) Color.White else palette.onPrimaryAccent,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = autoApplyLabel,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (autoApplyIsClosed) Color.White else palette.onPrimaryAccent,
                            fontWeight = FontWeight.Bold
                        )
                    }
                }
            }
            Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column {
                    Text(
                        text = "Soffitto (manuale)",
                        style = MaterialTheme.typography.labelSmall,
                        color = dockSec
                    )
                    Text(
                        text = RoomGeometryEngine.formatLength(scan.ceilingHeightMeters, unitSystem),
                        style = MaterialTheme.typography.labelMedium,
                        color = dockInk
                    )
                }
                Slider(
                    value = scan.ceilingHeightMeters,
                    onValueChange = onSetCeilingHeight,
                    valueRange = 2.20f..4.00f,
                    modifier = Modifier.weight(1f).padding(horizontal = 10.dp).height(24.dp),
                    colors = SliderDefaults.colors(
                        thumbColor = palette.spatialBlue,
                        activeTrackColor = palette.spatialBlue,
                        inactiveTrackColor = palette.hairline
                    )
                )
                Surface(shape = RoundedCornerShape(999.dp), color = palette.surfaceTinted) {
                    Text(
                        text = "${scan.corners.size} angoli",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.spatialBlue,
                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                    )
                }
            }

            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ScannerPillButton(
                    icon = Icons.Outlined.DoorFront,
                    label = "+ Porta",
                    tint = palette.warmOak,
                    bg = palette.warmOak.copy(alpha = if (forceDarkDock) 0.18f else 0.13f),
                    onClick = { onAddOpening(OpeningType.DOOR) },
                    modifier = Modifier.weight(1f)
                )
                ScannerPillButton(
                    icon = Icons.Outlined.Window,
                    label = "+ Finestra",
                    tint = palette.spatialBlueSoft,
                    bg = palette.spatialBlueSoft.copy(alpha = if (forceDarkDock) 0.18f else 0.13f),
                    onClick = { onAddOpening(OpeningType.WINDOW) },
                    modifier = Modifier.weight(1f)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onUndo, enabled = scan.corners.isNotEmpty() || scan.isClosed) {
                    Icon(
                        Icons.AutoMirrored.Outlined.Undo,
                        contentDescription = "Annulla",
                        tint = if (scan.corners.isNotEmpty()) dockInk else dockSec.copy(alpha = 0.45f)
                    )
                }

                if (manualModeDock) {
                    Surface(
                        modifier = if (primaryEnabled) Modifier.springBounce(onClick = onSaveRoom) else Modifier,
                        shape = RoundedCornerShape(999.dp),
                        color = if (primaryEnabled) palette.sageGreen else palette.surfaceSoft
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 22.dp, vertical = 11.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Check,
                                contentDescription = null,
                                tint = if (primaryEnabled) Color.White else dockSec,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = primaryLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (primaryEnabled) Color.White else dockSec,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                } else if (scan.isClosed || scan.corners.size >= 3) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!scan.isClosed) {
                            Surface(
                                modifier = if (primaryEnabled) Modifier.springBounce(onClick = onPlaceCorner) else Modifier,
                                shape = RoundedCornerShape(999.dp),
                                color = if (primaryEnabled) palette.surfaceSoft else palette.surfaceSoft.copy(alpha = 0.5f)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 13.dp, vertical = 11.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.Outlined.Add, contentDescription = null, tint = dockInk, modifier = Modifier.size(17.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Angolo", style = MaterialTheme.typography.labelMedium, color = dockInk)
                                }
                            }
                        }
                        Surface(
                            modifier = Modifier.springBounce(onClick = onSaveRoom),
                            shape = RoundedCornerShape(999.dp),
                            color = palette.sageGreen,
                            shadowElevation = 4.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 18.dp, vertical = 11.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Check, contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Salva & 3D", style = MaterialTheme.typography.labelMedium, color = Color.White, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                } else {
                    Surface(
                        modifier = if (primaryEnabled) Modifier.springBounce(pressedScale = 0.94f, onClick = onPlaceCorner) else Modifier,
                        shape = RoundedCornerShape(999.dp),
                        color = if (primaryEnabled) palette.spatialBlue else palette.surfaceSoft,
                        shadowElevation = if (primaryEnabled) 6.dp else 0.dp
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = null,
                                tint = if (primaryEnabled) palette.onPrimaryAccent else dockSec,
                                modifier = Modifier.size(18.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = primaryLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (primaryEnabled) palette.onPrimaryAccent else dockSec,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }

                IconButton(onClick = onReset) {
                    Icon(Icons.Outlined.Refresh, contentDescription = "Reset", tint = dockSec)
                }
            }
        }
    }
}

@Composable
private fun LiveScanMinimap(scan: ActiveScanState, unitSystem: UnitSystem) {
    val palette = SpatialColors.current
    val previewAreaCorners = if (scan.corners.size >= 3) scan.corners else scan.arLive.autoDetectedCorners
    val liveArea = remember(previewAreaCorners) { RoomGeometryEngine.polygonArea(previewAreaCorners) }
    val bg = if (palette.isDark) Color(0xEA0E1017) else SpatialColors.GlassWhite
    val lineCol = if (palette.isDark) Color(0xFFF3F5F8) else Color(0xFF1D1D1F)

    Surface(
        modifier = Modifier
            .size(width = 102.dp, height = 104.dp)
            .shadow(10.dp, RoundedCornerShape(18.dp)),
        shape = RoundedCornerShape(18.dp),
        color = bg,
        border = BorderStroke(1.dp, if (palette.isDark) Color.White.copy(alpha = 0.14f) else Color.White)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Pianta", style = MaterialTheme.typography.labelSmall, color = palette.inkSecondary)
                Text(
                    text = when {
                        scan.corners.size >= 3 -> RoomGeometryEngine.formatArea(liveArea, unitSystem)
                        scan.arLive.autoLoopClosed && scan.arLive.autoDetectedCorners.size >= 3 ->
                            "~${RoomGeometryEngine.formatArea(liveArea, unitSystem)}"
                        else -> "—"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.spatialBlue,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(4.dp))
            Canvas(modifier = Modifier.fillMaxSize()) {
                val previewPt = scan.arPreviewSnap?.point
                val autoPts = scan.arLive.autoDetectedCorners
                val planPts = scan.arLive.alignedPlanCorners
                val allPts = buildList {
                    addAll(scan.corners)
                    addAll(autoPts)
                    addAll(planPts)
                    if (!scan.isClosed && previewPt != null) add(previewPt)
                }
                if (allPts.isEmpty()) return@Canvas
                val b = RoomGeometryEngine.computeBounds(allPts)
                val pad = 0.6f
                val wSpan = (b.width + pad * 2).coerceAtLeast(3f)
                val hSpan = (b.height + pad * 2).coerceAtLeast(3f)
                val scale = minOf(size.width / wSpan, size.height / hSpan)
                val ox = size.width * 0.5f - b.centerX * scale
                val oy = size.height * 0.5f - b.centerY * scale

                fun toPx(p: Point2D) = Offset(ox + p.x * scale, oy + p.y * scale)

                // Dashed aligned reference plan outline on minimap
                if (planPts.size >= 3) {
                    val planPath = Path()
                    planPts.forEachIndexed { idx, p ->
                        val pt = toPx(p)
                        if (idx == 0) planPath.moveTo(pt.x, pt.y) else planPath.lineTo(pt.x, pt.y)
                    }
                    planPath.close()
                    drawPath(
                        planPath,
                        color = FromPlanCornerColor.copy(alpha = 0.85f),
                        style = Stroke(width = 2.0f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(5f, 4f)))
                    )
                    scan.arLive.nextExpectedPlanCorner?.let { nextPt ->
                        drawCircle(
                            color = FromPlanCornerColor,
                            radius = 4.5f,
                            center = toPx(nextPt),
                            style = Stroke(width = 1.8f)
                        )
                    }
                }

                // Translucent preview of auto-detected wall-wall corners
                if (autoPts.size >= 2 && scan.corners.isEmpty()) {
                    val autoPath = Path()
                    autoPts.forEachIndexed { idx, p ->
                        val pt = toPx(p)
                        if (idx == 0) autoPath.moveTo(pt.x, pt.y) else autoPath.lineTo(pt.x, pt.y)
                    }
                    if (scan.arLive.autoLoopClosed) {
                        autoPath.close()
                        drawPath(autoPath, color = Color(0xFF22C55E).copy(alpha = 0.14f))
                    }
                    drawPath(
                        autoPath,
                        color = Color(0xFF38BDF8).copy(alpha = 0.75f),
                        style = Stroke(width = 2.4f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
                    )
                }
                if (scan.corners.isEmpty()) {
                    autoPts.forEach { p ->
                        drawCircle(color = Color(0xFFE8FF2A), radius = 3.5f, center = toPx(p))
                    }
                }

                if (scan.corners.size >= 2) {
                    val path = Path()
                    scan.corners.forEachIndexed { idx, p ->
                        val pt = toPx(p)
                        if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                    }
                    if (scan.isClosed) {
                        path.close()
                        drawPath(path, color = palette.spatialBlue.copy(alpha = 0.16f))
                    }
                    drawPath(path, color = lineCol, style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }
                if (!scan.isClosed && scan.corners.isNotEmpty() && previewPt != null) {
                    drawLine(
                        color = palette.spatialBlueSoft,
                        start = toPx(scan.corners.last()),
                        end = toPx(previewPt),
                        strokeWidth = 2.2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                }
                scan.corners.forEachIndexed { i, p ->
                    val dotColor = when {
                        i in scan.fromPlanCornerIndices -> FromPlanCornerColor
                        i == 0 -> palette.sageGreen
                        else -> palette.spatialBlue
                    }
                    drawCircle(color = dotColor, radius = 4f, center = toPx(p))
                }
            }
        }
    }
}

@Composable
private fun ScannerPillButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    tint: Color,
    bg: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(modifier = modifier.springBounce(onClick = onClick), shape = RoundedCornerShape(14.dp), color = bg) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(icon, contentDescription = null, tint = tint, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(4.dp))
            Text(label, style = MaterialTheme.typography.labelSmall, color = tint, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

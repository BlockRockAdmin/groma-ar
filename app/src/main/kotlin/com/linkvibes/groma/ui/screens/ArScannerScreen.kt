package com.linkvibes.groma.ui.screens

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Paint
import androidx.activity.compose.rememberLauncherForActivityResult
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
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.Draw
import androidx.compose.material.icons.outlined.GetApp
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material.icons.outlined.Window
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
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
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.linkvibes.groma.ar.ArCoreCameraView
import com.linkvibes.groma.ar.ArCoreLiveFrameState
import com.linkvibes.groma.ar.ArCoreSupportStatus
import com.linkvibes.groma.ar.ArSessionCommandBus
import com.linkvibes.groma.ar.AutoMergeResult
import com.linkvibes.groma.ar.MotionStabilityState
import com.linkvibes.groma.ar.mergeManualAndAutoCorners
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.UnitSystem
import com.linkvibes.groma.ui.components.SpatialSegmentedControl
import com.linkvibes.groma.ui.components.springBounce
import com.linkvibes.groma.ui.theme.SpatialColors
import com.linkvibes.groma.ui.viewmodel.ActiveScanState
import com.linkvibes.groma.ui.viewmodel.RoomScanUiState
import com.linkvibes.groma.ui.viewmodel.ScannerMode
import kotlin.math.floor
import kotlin.math.roundToInt

@Composable
fun ArScannerScreen(
    state: RoomScanUiState,
    onArSessionStarted: (Long, Boolean, Boolean) -> Unit,
    onArSessionClosed: (Long) -> Unit,
    onArCoreFrameUpdate: (ArCoreLiveFrameState) -> Unit,
    onAnchorCornerAdded: (Point2D, Float) -> Boolean,
    onAutoCornersApplied: (List<Point2D>, Float, Boolean) -> Unit,
    onAutoCornersMerged: (List<Point2D>, List<Opening>, Float, Boolean) -> Unit,
    onAnchorPlaceRejected: (String) -> Unit,
    onCloseArPerimeter: () -> Unit,
    onPlaceManualCorner: (Point2D) -> Unit,
    onAddOpening: (OpeningType) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onToggleSnap90: () -> Unit,
    onSelectMode: (ScannerMode) -> Unit,
    onSetCeilingHeight: (Float) -> Unit,
    onSaveRoom: () -> Boolean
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
                onSwitchToManual = { onSelectMode(ScannerMode.MANUAL) }
            )
        } else {
            LiveArCoreScannerContent(
                state = state,
                onArSessionStarted = onArSessionStarted,
                onArSessionClosed = onArSessionClosed,
                onArCoreFrameUpdate = onArCoreFrameUpdate,
                onAnchorCornerAdded = onAnchorCornerAdded,
                onAutoCornersApplied = onAutoCornersApplied,
                onAutoCornersMerged = onAutoCornersMerged,
                onAnchorPlaceRejected = onAnchorPlaceRejected,
                onCloseArPerimeter = onCloseArPerimeter,
                onAddOpening = onAddOpening,
                onUndo = onUndo,
                onReset = onReset,
                onToggleSnap90 = onToggleSnap90,
                onSelectMode = onSelectMode,
                onSetCeilingHeight = onSetCeilingHeight,
                onSaveRoom = onSaveRoom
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
            onSaveRoom = { onSaveRoom() }
        )
    }
}

@Composable
private fun CameraPermissionPrompt(
    onRequestPermission: () -> Unit,
    onSwitchToManual: () -> Unit
) {
    val palette = SpatialColors.current
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg)
            .padding(horizontal = 24.dp, vertical = 32.dp),
        contentAlignment = Alignment.Center
    ) {
        Surface(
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

@Composable
private fun LiveArCoreScannerContent(
    state: RoomScanUiState,
    onArSessionStarted: (Long, Boolean, Boolean) -> Unit,
    onArSessionClosed: (Long) -> Unit,
    onArCoreFrameUpdate: (ArCoreLiveFrameState) -> Unit,
    onAnchorCornerAdded: (Point2D, Float) -> Boolean,
    onAutoCornersApplied: (List<Point2D>, Float, Boolean) -> Unit,
    onAutoCornersMerged: (List<Point2D>, List<Opening>, Float, Boolean) -> Unit,
    onAnchorPlaceRejected: (String) -> Unit,
    onCloseArPerimeter: () -> Unit,
    onAddOpening: (OpeningType) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onToggleSnap90: () -> Unit,
    onSelectMode: (ScannerMode) -> Unit,
    onSetCeilingHeight: (Float) -> Unit,
    onSaveRoom: () -> Boolean
) {
    val palette = SpatialColors.current
    val haptics = LocalHapticFeedback.current
    val commandBus = remember { ArSessionCommandBus() }
    val scan = state.scan
    val live = scan.arLive
    val hit = live.floorHit
    val hasFloorLock = live.isTracking && hit != null
    var pendingAutoApply by remember { mutableStateOf<PendingAutoApply?>(null) }

    LaunchedEffect(scan.arPreviewSnap?.snappedToClose) {
        if (scan.arPreviewSnap?.snappedToClose == true) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
    ) {
        // 1. Live OpenGL ES ARCore Camera Session with real per-corner Anchor tracking & vertical wall auto-detection
        ArCoreCameraView(
            commandBus = commandBus,
            isPerimeterClosed = scan.isClosed,
            onSessionStarted = onArSessionStarted,
            onSessionClosed = onArSessionClosed,
            onFrameState = onArCoreFrameUpdate,
            onAnchorCornerAdded = { pt, elevY ->
                val kept = onAnchorCornerAdded(pt, elevY)
                if (!kept) {
                    commandBus.requestUndoLastAnchor()
                }
            },
            onAutoCornersApplied = onAutoCornersApplied,
            onAutoCornersMerged = onAutoCornersMerged,
            onAnchorPlaceRejected = onAnchorPlaceRejected,
            modifier = Modifier.fillMaxSize()
        )

        // 2. Live AR Overlay: Auto-detected Wall Baselines + Wall-Wall Corners + Pinned Perimeter
        Canvas(modifier = Modifier.fillMaxSize()) {
            // Real ARCore detected vertical wall baselines on the floor
            for (seg in live.projectedAutoWalls) {
                drawLine(
                    color = Color(0xFF38BDF8).copy(alpha = 0.68f),
                    start = Offset(seg.startX, seg.startY),
                    end = Offset(seg.endX, seg.endY),
                    strokeWidth = 5f,
                    cap = StrokeCap.Round,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(16f, 10f))
                )
            }

            // Real ARCore auto-detected wall-wall corner diamonds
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

            // Pinned ARCore Anchor walls (near-plane clipped so lines never jump behind camera)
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
            if (!scan.isClosed && pts.isNotEmpty() && hasFloorLock) {
                val last = pts.last()
                drawLine(
                    color = Color(0xFFE8FF2A),
                    start = Offset(last.screenX, last.screenY),
                    end = center,
                    strokeWidth = 4f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 10f))
                )
            }
            pts.forEachIndexed { idx, p ->
                drawCircle(
                    color = if (idx == 0) Color(0xFF22C55E) else Color.White,
                    radius = 12f,
                    center = Offset(p.screenX, p.screenY)
                )
                drawCircle(
                    color = Color(0xFF07080B),
                    radius = 5f,
                    center = Offset(p.screenX, p.screenY)
                )
            }
        }

        // 3. Center ARCore Floor Hit-Test Reticle (circle strictly at exact screen center!)
        ArCoreFloorReticle(
            hasFloorLock = hasFloorLock,
            isProjectedContinuity = hit?.isProjectedContinuity == true,
            hasWarning = live.elevationWarningIt != null || live.motionStability != MotionStabilityState.SMOOTH,
            distanceMeters = hit?.distanceMeters,
            hintText = live.sessionError ?: live.motionGuidanceIt ?: live.trackingHintIt,
            snappedToClose = scan.arPreviewSnap?.snappedToClose == true,
            snappedAngleDeg = scan.arPreviewSnap?.snappedAngleDeg,
            unitSystem = state.unitSystem
        )

        // 4. Top HUD (Real ARCore Status + Mode Switch + Live Minimap)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = SpatialColors.GlassDark,
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.16f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(if (hasFloorLock) Color(0xFF22C55E) else Color(0xFFF59E0B))
                        )
                        Spacer(Modifier.width(7.dp))
                        val statusLabel = when {
                            live.sessionError != null -> "Errore ARCore"
                            live.motionStability == MotionStabilityState.ABRUPT_JERK -> "Giroscopio · movimento brusco"
                            live.motionStability == MotionStabilityState.FAST_TURN -> "Giroscopio · rallenta"
                            live.detectedWallsCount > 0 -> "ARCore · ${live.floorPlanesDetected} pav · ${live.detectedWallsCount} pareti"
                            hit != null && live.isTracking && hit.isProjectedContinuity -> "ARCore · continuità ostacolo"
                            hasFloorLock -> "ARCore · ${live.floorPlanesDetected} pav"
                            live.isTracking -> "ARCore · cerca pavimento/pareti"
                            else -> "ARCore · avvio..."
                        }
                        Text(statusLabel, style = MaterialTheme.typography.labelMedium, color = Color.White)
                    }
                }

                SpatialSegmentedControl(
                    options = listOf("ARCore", "Disegno Manuale"),
                    selectedIndex = 0,
                    onSelect = { idx -> if (idx == 1) onSelectMode(ScannerMode.MANUAL) },
                    forceDarkGlass = true,
                    modifier = Modifier.width(214.dp)
                )

                val snapBg by animateColorAsState(
                    targetValue = if (scan.snap90Enabled) Color.White.copy(alpha = 0.92f) else SpatialColors.GlassDark,
                    label = "snap_bg"
                )
                Surface(
                    modifier = Modifier.springBounce(onClick = onToggleSnap90),
                    shape = RoundedCornerShape(999.dp),
                    color = snapBg,
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.18f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.GridOn,
                            contentDescription = null,
                            tint = if (scan.snap90Enabled) Color(0xFF0071E3) else Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (scan.snap90Enabled) "Snap 90° ON" else "Misura Libera (Raw)",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (scan.snap90Enabled) Color(0xFF1D1D1F) else Color.White
                        )
                    }
                }
            }

            LiveScanMinimap(scan = scan, unitSystem = state.unitSystem)
        }

        // 5. Bottom ARCore Control Dock (Auto Wall-Corner Apply + Hybrid Manual Floor Hit)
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
        val showAutoApplyBanner = !scan.isClosed &&
            live.autoDetectedCorners.isNotEmpty() &&
            (scan.corners.isEmpty() || previewMerge is AutoMergeResult.Success || live.autoDetectedCorners.size > scan.corners.size)
        val autoApplyLabel = when {
            scan.corners.isNotEmpty() || scan.openings.isNotEmpty() ->
                "Unisci o applica ${live.autoDetectedCorners.size} angoli auto"
            live.autoLoopClosed && live.autoDetectedCorners.size >= 3 ->
                "Applica ${live.autoDetectedCorners.size} angoli rilevati (perimetro chiuso)"
            else ->
                "Usa ${live.autoDetectedCorners.size} angoli auto (+ completa a mano)"
        }

        ScannerControlDock(
            scan = scan,
            unitSystem = state.unitSystem,
            primaryEnabled = scan.isClosed || hasFloorLock,
            primaryLabel = when {
                !hasFloorLock && !scan.isClosed -> "Inquadra il pavimento..."
                scan.corners.isEmpty() -> "Fissa 1° Angolo"
                scan.arPreviewSnap?.snappedToClose == true -> "Chiudi Perimetro"
                else -> "Fissa Angolo (${scan.corners.size + 1})"
            },
            autoApplyLabel = if (showAutoApplyBanner) autoApplyLabel else null,
            autoApplyIsClosed = scan.corners.isEmpty() && live.autoLoopClosed && live.autoDetectedCorners.size >= 3,
            showAutoCheckWarning = scan.hasAutoDetectedCorners,
            onApplyAutoCorners = {
                haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                if (scan.corners.isEmpty() && scan.openings.isEmpty()) {
                    commandBus.requestApplyAutoCorners(live.autoDetectedCorners, live.autoLoopClosed)
                } else {
                    pendingAutoApply = PendingAutoApply(
                        corners = live.autoDetectedCorners,
                        closePerimeter = live.autoLoopClosed
                    )
                }
            },
            onPlaceCorner = {
                if (!scan.isClosed && scan.arPreviewSnap?.snappedToClose == true && scan.corners.size >= 3) {
                    onCloseArPerimeter()
                } else {
                    commandBus.requestPlaceCornerAnchor()
                }
            },
            onAddOpening = onAddOpening,
            onUndo = {
                if (!scan.isClosed && scan.corners.isNotEmpty()) {
                    commandBus.requestUndoLastAnchor()
                }
                onUndo()
            },
            onReset = {
                commandBus.requestClearAnchors()
                onReset()
            },
            onSetCeilingHeight = onSetCeilingHeight,
            onSaveRoom = {
                if (onSaveRoom()) {
                    commandBus.requestClearAnchors()
                }
            },
            forceDarkDock = palette.isDark,
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = 100.dp)
        )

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
    onSaveRoom: () -> Unit
) {
    val palette = SpatialColors.current
    val scan = state.scan
    val haptics = LocalHapticFeedback.current

    var zoom by remember { mutableFloatStateOf(1f) }
    var panX by remember { mutableFloatStateOf(0f) }
    var panY by remember { mutableFloatStateOf(0f) }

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
            .padding(bottom = 94.dp)
    ) {
        // Header explicitly labeled "Disegno Manuale"
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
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
                            zoom = (zoom * gestureZoom).coerceIn(0.6f, 3.0f)
                            panX += pan.x
                            panY += pan.y
                        }
                    }
                    .pointerInput(zoom, panX, panY, scan.snap90Enabled, scan.isClosed) {
                        detectTapGestures { tapOffset ->
                            if (scan.isClosed) return@detectTapGestures
                            val pxPerMeter = 96f * zoom
                            val ox = size.width * 0.5f + panX
                            val oy = size.height * 0.5f + panY
                            val rawX = (tapOffset.x - ox) / pxPerMeter
                            val rawY = (tapOffset.y - oy) / pxPerMeter
                            val gridX = (rawX * 10f).roundToInt() / 10f
                            val gridY = (rawY * 10f).roundToInt() / 10f
                            haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            onPlaceManualCorner(Point2D(gridX, gridY))
                        }
                    }
            ) {
                Canvas(modifier = Modifier.fillMaxSize()) {
                    val pxPerMeter = 96f * zoom
                    val ox = size.width * 0.5f + panX
                    val oy = size.height * 0.5f + panY

                    fun worldToPx(p: Point2D) = Offset(ox + p.x * pxPerMeter, oy + p.y * pxPerMeter)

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
            onPlaceCorner = onSaveRoom,
            onAddOpening = onAddOpening,
            onUndo = onUndo,
            onReset = onReset,
            onSetCeilingHeight = onSetCeilingHeight,
            onSaveRoom = onSaveRoom,
            forceDarkDock = palette.isDark,
            manualModeDock = true,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
        )
    }
}

@Composable
private fun BoxScope.ArCoreFloorReticle(
    hasFloorLock: Boolean,
    isProjectedContinuity: Boolean,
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
        }
    }

    // Distance/status label positioned independently below the crosshair circle.
    Surface(
        modifier = Modifier
            .align(Alignment.Center)
            .offset(y = 56.dp)
            .padding(horizontal = 24.dp),
        shape = RoundedCornerShape(999.dp),
        color = Color(0xDE0E1017),
        border = BorderStroke(0.8.dp, accent.copy(alpha = 0.65f))
    ) {
        val label = if (hasFloorLock && !hasWarning && distanceMeters != null) {
            val continuityTag = if (isProjectedContinuity) " · Continuità" else ""
            val snapTag = when {
                snappedToClose -> " · Chiudi"
                snappedAngleDeg != null -> " · ${snappedAngleDeg}°"
                else -> ""
            }
            "${RoomGeometryEngine.formatLength(distanceMeters, unitSystem)}$continuityTag$snapTag"
        } else {
            hintText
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
            .size(width = 118.dp, height = 122.dp)
            .shadow(10.dp, RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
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
                val allPts = buildList {
                    addAll(scan.corners)
                    addAll(autoPts)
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
                    drawCircle(color = if (i == 0) palette.sageGreen else palette.spatialBlue, radius = 4f, center = toPx(p))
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

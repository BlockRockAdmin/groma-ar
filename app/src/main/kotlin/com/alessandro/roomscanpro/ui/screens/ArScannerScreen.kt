package com.alessandro.roomscanpro.ui.screens

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.GridOn
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Window
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.alessandro.roomscanpro.domain.geometry.RoomGeometryEngine
import com.alessandro.roomscanpro.domain.model.OpeningType
import com.alessandro.roomscanpro.domain.model.Point2D
import com.alessandro.roomscanpro.domain.model.UnitSystem
import com.alessandro.roomscanpro.ui.components.SpatialSegmentedControl
import com.alessandro.roomscanpro.ui.components.springBounce
import com.alessandro.roomscanpro.ui.theme.SpatialColors
import com.alessandro.roomscanpro.ui.viewmodel.ActiveScanState
import com.alessandro.roomscanpro.ui.viewmodel.RoomScanUiState
import com.alessandro.roomscanpro.ui.viewmodel.ScannerBackgroundMode
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun ArScannerScreen(
    state: RoomScanUiState,
    onUpdateAim: (Float, Float) -> Unit,
    onPlaceCorner: () -> Unit,
    onAddOpening: (OpeningType) -> Unit,
    onUndo: () -> Unit,
    onReset: () -> Unit,
    onToggleSnap90: () -> Unit,
    onSetBackgroundMode: (ScannerBackgroundMode) -> Unit,
    onSetCeilingHeight: (Float) -> Unit,
    onRunAutoScan: () -> Unit,
    onSaveRoom: () -> Unit
) {
    val context = LocalContext.current
    val haptics = LocalHapticFeedback.current
    val scan = state.scan

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (granted) onSetBackgroundMode(ScannerBackgroundMode.LIVE_CAMERA)
    }

    // Silky Apple-style spring inertia for virtual camera pan/tilt
    val smoothYaw by animateFloatAsState(
        targetValue = scan.cameraYawDeg,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow),
        label = "smooth_yaw"
    )
    val smoothPitch by animateFloatAsState(
        targetValue = scan.cameraPitchDownDeg,
        animationSpec = spring(dampingRatio = 0.85f, stiffness = Spring.StiffnessLow),
        label = "smooth_pitch"
    )

    // Smoothly extruding 3D walls height factor (0 -> 1 as corners are scanned, RoomPlan style!)
    val wallExtrude by animateFloatAsState(
        targetValue = if (scan.corners.size >= 2) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.72f, stiffness = Spring.StiffnessVeryLow),
        label = "wall_extrude"
    )

    // Organic breathing spatial wave & gentle reticle respiration
    val infinite = rememberInfiniteTransition(label = "spatial_breath")
    val breath by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2600, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "breath"
    )
    val radarWave by infinite.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "radar"
    )

    // Subtle haptic feedback when corner snaps or closes
    LaunchedEffect(scan.currentSnap.snappedToClose) {
        if (scan.currentSnap.snappedToClose) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(SpatialColors.ScannerBgBot)
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    onUpdateAim(dragAmount.x * 0.24f, dragAmount.y * 0.14f)
                }
            }
    ) {
        // 1. Live CameraX OR Refined Apple RoomPlan 3D Spatial Canvas
        if (scan.backgroundMode == ScannerBackgroundMode.LIVE_CAMERA && hasCameraPermission) {
            CameraXLivePreview(modifier = Modifier.fillMaxSize())
            RoomPlanSpatialCanvas(
                scan = scan,
                smoothYaw = smoothYaw,
                smoothPitch = smoothPitch,
                wallExtrude = wallExtrude,
                radarPhase = radarWave,
                drawStudioBackdrop = false,
                modifier = Modifier.fillMaxSize()
            )
        } else {
            RoomPlanSpatialCanvas(
                scan = scan,
                smoothYaw = smoothYaw,
                smoothPitch = smoothPitch,
                wallExtrude = wallExtrude,
                radarPhase = radarWave,
                drawStudioBackdrop = true,
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. Breathing Apple Measure Reticle
        AppleMeasureReticle(
            scan = scan,
            unitSystem = state.unitSystem,
            breath = breath,
            modifier = Modifier.align(Alignment.Center).padding(bottom = 44.dp)
        )

        // 3. Top Frosted Glass HUD Bar + PiP 2D RoomPlan Minimap
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .padding(horizontal = 16.dp, vertical = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.Top
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                // Tracking Capsule
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = SpatialColors.GlassDark,
                    border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.14f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier
                                .size(8.dp)
                                .clip(CircleShape)
                                .background(Color(0xFF34D399))
                        )
                        Spacer(Modifier.width(7.dp))
                        Text(
                            text = "${scan.currentHit.planeTypeLabel} · ${(scan.currentHit.confidence * 100).toInt()}%",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White
                        )
                    }
                }

                // Sliding Liquid Glass Segmented Switch (Spazio 3D vs Camera)
                SpatialSegmentedControl(
                    options = listOf("Spazio 3D", "Camera"),
                    selectedIndex = if (scan.backgroundMode == ScannerBackgroundMode.VIRTUAL_LIDAR) 0 else 1,
                    onSelect = { idx ->
                        if (idx == 0) {
                            onSetBackgroundMode(ScannerBackgroundMode.VIRTUAL_LIDAR)
                        } else if (hasCameraPermission) {
                            onSetBackgroundMode(ScannerBackgroundMode.LIVE_CAMERA)
                        } else {
                            permissionLauncher.launch(Manifest.permission.CAMERA)
                        }
                    },
                    darkGlass = true,
                    modifier = Modifier.width(172.dp)
                )

                // Subtle Magnetic Snap Pill
                val snapBg by animateColorAsState(
                    targetValue = if (scan.snap90Enabled) SpatialColors.SpatialBlue else SpatialColors.GlassDark,
                    label = "snap_bg"
                )
                Surface(
                    modifier = Modifier.springBounce(onClick = onToggleSnap90),
                    shape = RoundedCornerShape(999.dp),
                    color = snapBg,
                    border = BorderStroke(0.8.dp, if (scan.snap90Enabled) SpatialColors.SpatialBlue else Color.White.copy(alpha = 0.18f))
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.GridOn,
                            contentDescription = null,
                            tint = if (scan.snap90Enabled) SpatialColors.OnPrimaryAccent else Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.size(14.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = if (scan.snap90Enabled) "Snap 90° Attivo" else "Snap Libero",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (scan.snap90Enabled) SpatialColors.OnPrimaryAccent else Color.White
                        )
                    }
                }
            }

            // Frosted White-Glass RoomPlan Minimap
            AppleLiveMinimap(
                scan = scan,
                unitSystem = state.unitSystem
            )
        }

        // 4. Floating Frosted Glass Scanner Dock (clears bottom floating nav bar cleanly!)
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .padding(start = 16.dp, end = 16.dp, bottom = 100.dp)
                .shadow(20.dp, RoundedCornerShape(28.dp), ambientColor = Color(0x44000000), spotColor = Color(0x44000000)),
            shape = RoundedCornerShape(28.dp),
            color = SpatialColors.GlassWhite,
            border = BorderStroke(1.dp, SpatialColors.Hairline)
        ) {
            Column(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                if (scan.isAutoScanning) {
                    val smoothProg by animateFloatAsState(
                        targetValue = scan.autoScanProgress,
                        animationSpec = spring(stiffness = Spring.StiffnessLow),
                        label = "auto_prog"
                    )
                    Column {
                        Text(
                            text = "Scansione spaziale 360° in corso...",
                            style = MaterialTheme.typography.labelMedium,
                            color = SpatialColors.SpatialBlue
                        )
                        Spacer(Modifier.height(6.dp))
                        LinearProgressIndicator(
                            progress = { smoothProg },
                            modifier = Modifier.fillMaxWidth().height(5.dp).clip(RoundedCornerShape(999.dp)),
                            color = SpatialColors.SpatialBlue,
                            trackColor = SpatialColors.SurfaceSoft
                        )
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "H ${RoomGeometryEngine.formatLength(scan.ceilingHeightMeters, state.unitSystem)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = SpatialColors.InkPrimary
                        )
                        Slider(
                            value = scan.ceilingHeightMeters,
                            onValueChange = onSetCeilingHeight,
                            valueRange = 2.20f..4.00f,
                            modifier = Modifier.weight(1f).padding(horizontal = 10.dp).height(24.dp),
                            colors = SliderDefaults.colors(
                                thumbColor = SpatialColors.SpatialBlue,
                                activeTrackColor = SpatialColors.SpatialBlue,
                                inactiveTrackColor = SpatialColors.Hairline
                            )
                        )
                        Surface(
                            shape = RoundedCornerShape(999.dp),
                            color = SpatialColors.SurfaceTinted
                        ) {
                            Text(
                                text = "${scan.corners.size} angoli",
                                style = MaterialTheme.typography.labelSmall,
                                color = SpatialColors.SpatialBlue,
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                            )
                        }
                    }
                }

                // Refined Quick Action Pills
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    ScannerPillButton(
                        icon = Icons.Outlined.AutoAwesome,
                        label = "Auto-Scan 360°",
                        tint = SpatialColors.SpatialBlue,
                        bg = SpatialColors.SurfaceTinted,
                        onClick = onRunAutoScan,
                        modifier = Modifier.weight(1.35f)
                    )
                    ScannerPillButton(
                        icon = Icons.Outlined.DoorFront,
                        label = "Porta",
                        tint = SpatialColors.WarmOak,
                        bg = Color(0x22F59E0B),
                        onClick = { onAddOpening(OpeningType.DOOR) },
                        modifier = Modifier.weight(1f)
                    )
                    ScannerPillButton(
                        icon = Icons.Outlined.Window,
                        label = "Finestra",
                        tint = SpatialColors.SpatialBlueSoft,
                        bg = Color(0x2238BDF8),
                        onClick = { onAddOpening(OpeningType.WINDOW) },
                        modifier = Modifier.weight(1f)
                    )
                }

                // Tactile Shutter Row
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = onUndo, enabled = scan.corners.isNotEmpty() || scan.isClosed) {
                        Icon(
                            Icons.AutoMirrored.Outlined.Undo,
                            contentDescription = "Annulla",
                            tint = if (scan.corners.isNotEmpty()) SpatialColors.InkPrimary else SpatialColors.InkTertiary
                        )
                    }

                    if (scan.isClosed || scan.corners.size >= 3) {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!scan.isClosed) {
                                Surface(
                                    modifier = Modifier.springBounce(onClick = onPlaceCorner),
                                    shape = RoundedCornerShape(999.dp),
                                    color = SpatialColors.SurfaceSoft
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 11.dp),
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Icon(Icons.Outlined.Add, contentDescription = null, tint = SpatialColors.InkPrimary, modifier = Modifier.size(18.dp))
                                        Spacer(Modifier.width(4.dp))
                                        Text("Angolo", style = MaterialTheme.typography.labelMedium, color = SpatialColors.InkPrimary)
                                    }
                                }
                            }
                            Surface(
                                modifier = Modifier.springBounce(onClick = onSaveRoom),
                                shape = RoundedCornerShape(999.dp),
                                color = SpatialColors.SageGreen,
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
                            modifier = Modifier.springBounce(pressedScale = 0.94f, onClick = onPlaceCorner),
                            shape = RoundedCornerShape(999.dp),
                            color = SpatialColors.SpatialBlue,
                            shadowElevation = 6.dp
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 24.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, tint = SpatialColors.OnPrimaryAccent, modifier = Modifier.size(19.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = if (scan.corners.isEmpty()) "Fissa 1° Angolo" else "Aggiungi Angolo (${scan.corners.size + 1})",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SpatialColors.OnPrimaryAccent,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }

                    IconButton(onClick = onReset) {
                        Icon(Icons.Outlined.Refresh, contentDescription = "Reset", tint = SpatialColors.InkSecondary)
                    }
                }
            }
        }
    }
}

@Composable
private fun CameraXLivePreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
    }

    DisposableEffect(lifecycleOwner) {
        val future = ProcessCameraProvider.getInstance(context)
        val executor = ContextCompat.getMainExecutor(context)
        var provider: ProcessCameraProvider? = null
        future.addListener({
            runCatching {
                provider = future.get()
                val preview = Preview.Builder().build().also {
                    it.surfaceProvider = previewView.surfaceProvider
                }
                provider?.unbindAll()
                val selector = if (provider?.hasCamera(CameraSelector.DEFAULT_BACK_CAMERA) == true) {
                    CameraSelector.DEFAULT_BACK_CAMERA
                } else {
                    CameraSelector.DEFAULT_FRONT_CAMERA
                }
                provider?.bindToLifecycle(lifecycleOwner, selector, preview)
            }
        }, executor)

        onDispose { runCatching { provider?.unbindAll() } }
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

/**
 * Apple RoomPlan-inspired spatial viewfinder:
 * Smooth soft studio gradient, luminous white-blue spatial floor mesh, pulsing sonar ring,
 * and live extruding translucent architectural walls as corners are detected!
 */
@Composable
private fun RoomPlanSpatialCanvas(
    scan: ActiveScanState,
    smoothYaw: Float,
    smoothPitch: Float,
    wallExtrude: Float,
    radarPhase: Float,
    drawStudioBackdrop: Boolean,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height
        val horizonY = h * (0.40f - (smoothPitch - 30f) * 0.0045f)
        val vpX = w * 0.5f

        if (drawStudioBackdrop) {
            drawRect(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        SpatialColors.ScannerBgTop,
                        SpatialColors.ScannerBgMid,
                        SpatialColors.ScannerBgBot
                    ),
                    startY = 0f,
                    endY = h
                )
            )
            // Soft architectural studio glow near horizon
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(Color(0x2860A5FA), Color.Transparent),
                    center = Offset(vpX, horizonY + h * 0.06f),
                    radius = w * 0.65f
                ),
                radius = w * 0.65f,
                center = Offset(vpX, horizonY + h * 0.06f)
            )

            // Refined soft-white perspective floor grid (minimal, never loud neon)
            val yawShift = ((smoothYaw % 25f) / 25f)
            for (i in 1..11) {
                val t = i / 11f
                val y = horizonY + (h - horizonY) * (t * t)
                drawLine(
                    color = Color.White.copy(alpha = (0.04f + t * 0.11f)),
                    start = Offset(0f, y),
                    end = Offset(w, y),
                    strokeWidth = 1f
                )
            }
            for (i in -6..6) {
                val bottomX = vpX + (i + yawShift) * (w * 0.16f)
                drawLine(
                    color = Color.White.copy(alpha = 0.09f),
                    start = Offset(vpX, horizonY),
                    end = Offset(bottomX, h),
                    strokeWidth = 1f
                )
            }
        }

        // Expanding Apple Spatial Sonar Ring centered around the aiming plane
        val sonarRadius = w * (0.08f + radarPhase * 0.42f)
        val sonarAlpha = (1f - radarPhase) * 0.30f
        drawCircle(
            color = Color(0xFF93C5FD).copy(alpha = sonarAlpha),
            radius = sonarRadius,
            center = Offset(vpX, h * 0.46f),
            style = Stroke(width = 2.2f)
        )

        // Live RoomPlan Translucent Extruded Walls Preview in 3D Perspective!
        if (scan.corners.size >= 2 && wallExtrude > 0.01f) {
            val yawRad = smoothYaw * PI / 180.0
            val cosY = cos(yawRad).toFloat()
            val sinY = sin(yawRad).toFloat()
            val b = RoomGeometryEngine.computeBounds(scan.corners)
            val cx = b.centerX
            val cz = b.centerY
            val wallH = scan.ceilingHeightMeters * wallExtrude

            fun project3D(px: Float, py: Float, pz: Float): Offset? {
                val rx = px - cx
                val rz = pz - cz
                val x1 = rx * cosY - rz * sinY
                val z1 = rx * sinY + rz * cosY + 6.4f
                if (z1 < 0.6f) return null
                val f = w * 0.72f
                val sy = (h * 0.46f) - ((py - 1.15f) / z1) * f
                val sx = (w * 0.5f) + (x1 / z1) * f
                return Offset(sx, sy)
            }

            val segCount = if (scan.isClosed) scan.corners.size else scan.corners.size - 1
            for (i in 0 until segCount) {
                val a = scan.corners[i]
                val c = scan.corners[(i + 1) % scan.corners.size]
                val b0 = project3D(a.x, 0f, a.y) ?: continue
                val b1 = project3D(c.x, 0f, c.y) ?: continue
                val t1 = project3D(c.x, wallH, c.y) ?: continue
                val t0 = project3D(a.x, wallH, a.y) ?: continue

                val wallPath = Path().apply {
                    moveTo(b0.x, b0.y)
                    lineTo(b1.x, b1.y)
                    lineTo(t1.x, t1.y)
                    lineTo(t0.x, t0.y)
                    close()
                }
                drawPath(wallPath, color = Color.White.copy(alpha = 0.14f))
                drawPath(
                    wallPath,
                    color = Color.White.copy(alpha = 0.78f),
                    style = Stroke(width = 2.6f, join = StrokeJoin.Round)
                )
            }
        }
    }
}

@Composable
private fun AppleMeasureReticle(
    scan: ActiveScanState,
    unitSystem: UnitSystem,
    breath: Float,
    modifier: Modifier = Modifier
) {
    val accent by animateColorAsState(
        targetValue = if (scan.currentSnap.snappedToClose) Color(0xFF34D399) else Color.White,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "reticle_color"
    )
    val snapScale by animateFloatAsState(
        targetValue = if (scan.currentSnap.snappedToClose || scan.currentSnap.snappedAngleDeg != null) 1.09f else 1.0f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "reticle_snap_scale"
    )
    val pulseScale = snapScale * (0.97f + breath * 0.06f)

    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Box(
            modifier = Modifier
                .size(68.dp)
                .graphicsLayer {
                    scaleX = pulseScale
                    scaleY = pulseScale
                },
            contentAlignment = Alignment.Center
        ) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val outerR = size.minDimension * 0.44f
                drawCircle(
                    color = accent.copy(alpha = 0.22f),
                    radius = outerR
                )
                drawCircle(
                    color = accent.copy(alpha = 0.92f),
                    radius = outerR,
                    style = Stroke(width = 2.6f)
                )
                drawCircle(
                    color = accent,
                    radius = 5.5f
                )
            }
        }
        Spacer(Modifier.height(8.dp))
        Surface(
            shape = RoundedCornerShape(999.dp),
            color = Color(0xEAFFFFFF),
            shadowElevation = 6.dp
        ) {
            val snapTag = when {
                scan.currentSnap.snappedToClose -> " · Chiudi"
                scan.currentSnap.snappedAngleDeg != null -> " · ${scan.currentSnap.snappedAngleDeg}°"
                else -> ""
            }
            Text(
                text = "${RoomGeometryEngine.formatLength(scan.currentHit.distanceMeters, unitSystem)}$snapTag",
                style = MaterialTheme.typography.labelMedium,
                color = if (scan.currentSnap.snappedToClose) SpatialColors.SageGreen else SpatialColors.InkPrimary,
                modifier = Modifier.padding(horizontal = 14.dp, vertical = 5.dp)
            )
        }
    }
}

@Composable
private fun AppleLiveMinimap(
    scan: ActiveScanState,
    unitSystem: UnitSystem
) {
    val liveArea = remember(scan.corners) { RoomGeometryEngine.polygonArea(scan.corners) }

    Surface(
        modifier = Modifier
            .size(width = 122.dp, height = 128.dp)
            .shadow(10.dp, RoundedCornerShape(20.dp)),
        shape = RoundedCornerShape(20.dp),
        color = SpatialColors.GlassWhite,
        border = BorderStroke(1.dp, SpatialColors.Hairline)
    ) {
        Column(modifier = Modifier.padding(10.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Pianta", style = MaterialTheme.typography.labelSmall, color = SpatialColors.InkSecondary)
                Text(
                    text = if (scan.corners.size >= 3) RoomGeometryEngine.formatArea(liveArea, unitSystem) else "—",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpatialColors.SpatialBlue,
                    fontWeight = FontWeight.Bold
                )
            }
            Spacer(Modifier.height(4.dp))
            Canvas(modifier = Modifier.fillMaxSize()) {
                val previewPts = if (scan.isClosed) scan.corners else scan.corners + scan.currentSnap.point
                if (previewPts.isEmpty()) return@Canvas
                val b = RoomGeometryEngine.computeBounds(previewPts + Point2D(0f, 0f))
                val pad = 0.6f
                val wSpan = (b.width + pad * 2).coerceAtLeast(3f)
                val hSpan = (b.height + pad * 2).coerceAtLeast(3f)
                val scale = minOf(size.width / wSpan, size.height / hSpan)
                val ox = size.width * 0.5f - b.centerX * scale
                val oy = size.height * 0.5f - b.centerY * scale

                fun toPx(p: Point2D) = Offset(ox + p.x * scale, oy + p.y * scale)

                if (scan.corners.size >= 2) {
                    val path = Path()
                    scan.corners.forEachIndexed { idx, p ->
                        val pt = toPx(p)
                        if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
                    }
                    if (scan.isClosed) {
                        path.close()
                        drawPath(path, color = SpatialColors.SpatialBlue.copy(alpha = 0.14f))
                    }
                    drawPath(path, color = SpatialColors.InkPrimary, style = Stroke(width = 3.2f, cap = StrokeCap.Round, join = StrokeJoin.Round))
                }

                if (!scan.isClosed && scan.corners.isNotEmpty()) {
                    drawLine(
                        color = SpatialColors.SpatialBlue,
                        start = toPx(scan.corners.last()),
                        end = toPx(scan.currentSnap.point),
                        strokeWidth = 2.2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                }

                scan.corners.forEachIndexed { i, p ->
                    drawCircle(
                        color = if (i == 0) SpatialColors.SageGreen else SpatialColors.SpatialBlue,
                        radius = 4f,
                        center = toPx(p)
                    )
                }
                if (!scan.isClosed) {
                    drawCircle(
                        color = SpatialColors.SpatialBlue.copy(alpha = 0.65f),
                        radius = 3.5f,
                        center = toPx(scan.currentSnap.point)
                    )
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
    Surface(
        modifier = modifier.springBounce(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = bg
    ) {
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

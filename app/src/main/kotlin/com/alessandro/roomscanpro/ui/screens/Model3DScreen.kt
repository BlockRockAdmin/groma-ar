package com.alessandro.roomscanpro.ui.screens

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculatePan
import androidx.compose.foundation.gestures.calculateRotation
import androidx.compose.foundation.gestures.calculateZoom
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
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Chair
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Layers
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.unit.dp
import com.alessandro.roomscanpro.domain.geometry.Face3D
import com.alessandro.roomscanpro.domain.geometry.FaceKind
import com.alessandro.roomscanpro.domain.geometry.RoomGeometryEngine
import com.alessandro.roomscanpro.domain.geometry.RoomMeshBuilder
import com.alessandro.roomscanpro.domain.geometry.Scene3D
import com.alessandro.roomscanpro.domain.model.Point3D
import com.alessandro.roomscanpro.domain.model.Render3DMode
import com.alessandro.roomscanpro.ui.components.SpatialSegmentedControl
import com.alessandro.roomscanpro.ui.components.rememberSpringEntranceProgress
import com.alessandro.roomscanpro.ui.components.springBounce
import com.alessandro.roomscanpro.ui.theme.SpatialColors
import com.alessandro.roomscanpro.ui.viewmodel.RoomScanUiState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun Model3DScreen(
    state: RoomScanUiState,
    onSetWholeHouse: (Boolean) -> Unit,
    onSetRenderMode: (Render3DMode) -> Unit,
    onToggleCeiling: () -> Unit,
    onToggleFurniture: () -> Unit,
    onToggleAutoOrbit: () -> Unit,
    onOpenExport: () -> Unit
) {
    val project = state.activeProject
    val rooms = remember(project, state.selectedRoomId, state.showWholeHouseIn3D) {
        when {
            project == null -> emptyList()
            state.showWholeHouseIn3D -> project.rooms
            else -> listOfNotNull(state.selectedRoom)
        }
    }

    val scene = remember(rooms, state.showCeiling3D, state.showFurniture3D) {
        RoomMeshBuilder.buildScene(
            rooms = rooms,
            includeCeiling = state.showCeiling3D,
            includeFurniture = state.showFurniture3D,
            cutawayWallHeightRatio = 1.0f
        )
    }

    // Target camera pose + velvety spring inertia (Apple Spatial Camera feel!)
    var targetYaw by remember { mutableFloatStateOf(38f) }
    var targetPitch by remember { mutableFloatStateOf(36f) }
    var targetZoom by remember { mutableFloatStateOf(1.10f) }

    val smoothYaw by animateFloatAsState(
        targetValue = targetYaw,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium),
        label = "3d_yaw"
    )
    val smoothPitch by animateFloatAsState(
        targetValue = targetPitch,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMedium),
        label = "3d_pitch"
    )
    val smoothZoom by animateFloatAsState(
        targetValue = targetZoom,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMedium),
        label = "3d_zoom"
    )

    // Apple Keynote-style architectural wall-rise pop-up animation on entry / room switch!
    val wallRise = rememberSpringEntranceProgress(key = "${state.showWholeHouseIn3D}_${state.selectedRoomId}")

    // Smooth 60fps continuous gentle orbit when enabled
    LaunchedEffect(state.autoOrbit3D) {
        if (!state.autoOrbit3D) return@LaunchedEffect
        var lastTime = 0L
        while (true) {
            withFrameNanos { now ->
                if (lastTime != 0L) {
                    val dt = (now - lastTime) / 1_000_000_000f
                    targetYaw += dt * 18f
                }
                lastTime = now
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SpatialColors.CanvasBg)
            .padding(bottom = 94.dp)
    ) {
        // Top Header: Whole House vs Single Room + Camera Reset + Export
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpatialSegmentedControl(
                options = listOf("Casa 3D", state.selectedRoom?.name?.take(12) ?: "Stanza"),
                selectedIndex = if (state.showWholeHouseIn3D) 0 else 1,
                onSelect = { idx -> onSetWholeHouse(idx == 0) },
                modifier = Modifier.weight(1f)
            )

            Spacer(Modifier.width(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    modifier = Modifier.springBounce(onClick = { targetYaw = 38f; targetPitch = 36f; targetZoom = 1.10f }),
                    shape = CircleShape,
                    color = SpatialColors.SurfacePure,
                    shadowElevation = 2.dp
                ) {
                    Icon(
                        Icons.Outlined.CenterFocusWeak,
                        contentDescription = "Reset Camera",
                        tint = SpatialColors.InkPrimary,
                        modifier = Modifier.padding(9.dp).size(18.dp)
                    )
                }
                Surface(
                    modifier = Modifier.springBounce(onClick = onOpenExport),
                    shape = CircleShape,
                    color = SpatialColors.SurfacePure,
                    shadowElevation = 2.dp
                ) {
                    Icon(
                        Icons.Outlined.IosShare,
                        contentDescription = "Esporta OBJ",
                        tint = SpatialColors.SpatialBlue,
                        modifier = Modifier.padding(9.dp).size(18.dp)
                    )
                }
            }
        }

        // Sliding 3D Style Segmented Control (Maquette | Vetro Spatial | Schizzo CAD)
        SpatialSegmentedControl(
            options = Render3DMode.entries.map { it.labelIt },
            selectedIndex = Render3DMode.entries.indexOf(state.render3DMode),
            onSelect = { idx -> onSetRenderMode(Render3DMode.entries[idx]) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(10.dp))

        // Sunlit Cupertino Architectural Studio 3D Viewport
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .shadow(10.dp, RoundedCornerShape(26.dp), ambientColor = SpatialColors.ShadowTint, spotColor = SpatialColors.ShadowTint),
            shape = RoundedCornerShape(26.dp),
            color = SpatialColors.SurfacePure
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(26.dp))
                    .pointerInput(state.autoOrbit3D) {
                        awaitEachGesture {
                            awaitFirstDown(requireUnconsumed = false)
                            if (state.autoOrbit3D) onToggleAutoOrbit()

                            val centerX = size.width * 0.5f
                            val centerY = size.height * 0.5f

                            do {
                                val event = awaitPointerEvent()
                                val pressedChanges = event.changes.filter { it.pressed }
                                if (pressedChanges.isEmpty()) break

                                if (pressedChanges.size >= 2) {
                                    // Two-finger smooth pinch zoom + twist rotation + pan pitch
                                    val zoomChange = event.calculateZoom()
                                    val rotChange = event.calculateRotation()
                                    val panChange = event.calculatePan()
                                    if (zoomChange != 1f) {
                                        targetZoom = (targetZoom * zoomChange).coerceIn(0.55f, 3.4f)
                                    }
                                    if (rotChange != 0f) {
                                        targetYaw += rotChange
                                    }
                                    if (panChange.y != 0f) {
                                        targetPitch = (targetPitch + panChange.y * 0.35f).coerceIn(5f, 89f)
                                    }
                                    pressedChanges.forEach { it.consume() }
                                } else {
                                    // Single-finger Smart Turntable: responsive from BOTH top and bottom!
                                    val change = pressedChanges.first()
                                    val prev = change.previousPosition
                                    val curr = change.position
                                    val dx = curr.x - prev.x
                                    val dy = curr.y - prev.y

                                    if (dx != 0f || dy != 0f) {
                                        // Smoothly blend linear yaw with natural circular turntable spin
                                        // when looking steeply from above (pitch > 58 deg) so dragging
                                        // along the top half feels 100% physically natural!
                                        val topDownBlend = ((targetPitch - 55f) / 30f).coerceIn(0f, 1f)
                                        val linearYawDelta = dx * 0.48f

                                        val prevAngle = atan2((prev.y - centerY).toDouble(), (prev.x - centerX).toDouble())
                                        val currAngle = atan2((curr.y - centerY).toDouble(), (curr.x - centerX).toDouble())
                                        var angDiffDeg = ((currAngle - prevAngle) * 180.0 / PI).toFloat()
                                        if (angDiffDeg > 180f) angDiffDeg -= 360f
                                        if (angDiffDeg < -180f) angDiffDeg += 360f
                                        // Prevent wild jump right over exact center pixel
                                        val distFromCenter = kotlin.math.hypot(curr.x - centerX, curr.y - centerY)
                                        val turntableYawDelta = if (distFromCenter > 42f) -angDiffDeg else linearYawDelta

                                        targetYaw += linearYawDelta * (1f - topDownBlend) + turntableYawDelta * topDownBlend
                                        // Responsive vertical tilt from 5 deg (eye-level) all the way to 89 deg (top-down)
                                        targetPitch = (targetPitch + dy * 0.40f).coerceIn(5f, 89f)
                                        change.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                AppleStudio3DCanvas(
                    scene = scene,
                    renderMode = state.render3DMode,
                    yawDeg = smoothYaw,
                    pitchDeg = smoothPitch,
                    zoom = smoothZoom,
                    wallRise = wallRise,
                    modifier = Modifier.fillMaxSize()
                )

                // Minimal Translucent Spatial Badge (top-left)
                val totalSqm = remember(rooms) {
                    rooms.sumOf { RoomGeometryEngine.polygonArea(it.corners).toDouble() }.toFloat()
                }
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xE8FFFFFF),
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.6.dp, SpatialColors.Hairline)
                ) {
                    Text(
                        text = "${rooms.size} ${if (rooms.size == 1) "stanza" else "stanze"} · ${RoomGeometryEngine.formatArea(totalSqm, state.unitSystem)} · ${smoothPitch.toInt()}°",
                        style = MaterialTheme.typography.labelSmall,
                        color = SpatialColors.SpatialBlue,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                // Quick Apple-style Camera Viewpoint Presets (bottom-center floating glass pills)
                Row(
                    modifier = Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 12.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    CameraPresetChip(
                        label = "Frontale",
                        selected = targetPitch < 22f,
                        onClick = { targetPitch = 14f }
                    )
                    CameraPresetChip(
                        label = "Isometrica",
                        selected = targetPitch in 22f..62f,
                        onClick = { targetPitch = 36f; targetYaw = 38f }
                    )
                    CameraPresetChip(
                        label = "Dall'Alto",
                        selected = targetPitch > 62f,
                        onClick = { targetPitch = 84f }
                    )
                }
            }
        }

        // Tactile Bottom Layer Controls Card
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .shadow(5.dp, RoundedCornerShape(20.dp), ambientColor = SpatialColors.ShadowTint, spotColor = SpatialColors.ShadowTint),
            shape = RoundedCornerShape(20.dp),
            color = SpatialColors.SurfacePure
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                StudioLayerPill(
                    icon = Icons.Outlined.Chair,
                    label = "Arredi",
                    active = state.showFurniture3D,
                    onClick = onToggleFurniture,
                    modifier = Modifier.weight(1f)
                )
                StudioLayerPill(
                    icon = Icons.Outlined.Layers,
                    label = "Soffitto",
                    active = state.showCeiling3D,
                    onClick = onToggleCeiling,
                    modifier = Modifier.weight(1f)
                )
                StudioLayerPill(
                    icon = if (state.autoOrbit3D) Icons.Outlined.Stop else Icons.Outlined.PlayArrow,
                    label = if (state.autoOrbit3D) "Stop" else "Orbita",
                    active = state.autoOrbit3D,
                    onClick = onToggleAutoOrbit,
                    modifier = Modifier.weight(1f)
                )
            }
        }
    }
}

@Composable
private fun CameraPresetChip(
    label: String,
    selected: Boolean,
    onClick: () -> Unit
) {
    Surface(
        modifier = Modifier.springBounce(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = if (selected) SpatialColors.SpatialBlue else Color(0xCC0E1017),
        shadowElevation = 2.dp,
        border = if (selected) null else BorderStroke(0.6.dp, SpatialColors.Hairline)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) SpatialColors.OnPrimaryAccent else SpatialColors.InkSecondary,
            modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
        )
    }
}

@Composable
private fun StudioLayerPill(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    Surface(
        modifier = modifier.springBounce(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (active) SpatialColors.SurfaceTinted else SpatialColors.CanvasBg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (active) SpatialColors.SpatialBlue else SpatialColors.InkSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) SpatialColors.SpatialBlue else SpatialColors.InkSecondary
            )
        }
    }
}

private data class ProjectedFace(
    val points: List<Offset>,
    val depth: Float,
    val face: Face3D,
    val shade: Float
)

@Composable
private fun AppleStudio3DCanvas(
    scene: Scene3D,
    renderMode: Render3DMode,
    yawDeg: Float,
    pitchDeg: Float,
    zoom: Float,
    wallRise: Float,
    modifier: Modifier = Modifier
) {
    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // GROMA Dark Obsidian Architectural Cyclorama Studio Backdrop
        val bgColors = when (renderMode) {
            Render3DMode.DOLLHOUSE -> listOf(Color(0xFF131826), Color(0xFF0A0D14), Color(0xFF06070A))
            Render3DMode.LIDAR_XRAY -> listOf(Color(0xFF0C1726), Color(0xFF070C14), Color(0xFF05070B))
            Render3DMode.WIREFRAME -> listOf(Color(0xFF11141C), Color(0xFF090B10), Color(0xFF050608))
        }
        drawRect(
            brush = Brush.radialGradient(
                colors = bgColors,
                center = Offset(w * 0.5f, h * 0.46f),
                radius = maxOf(w, h) * 0.80f
            )
        )

        if (scene.faces.isEmpty()) return@Canvas

        // Positive pitchDeg = bird's-eye camera looking DOWN into the dollhouse from above
        val yawRad = yawDeg * PI / 180.0
        val pitchRad = -pitchDeg * PI / 180.0
        val cosY = cos(yawRad).toFloat()
        val sinY = sin(yawRad).toFloat()
        val cosP = cos(pitchRad).toFloat()
        val sinP = sin(pitchRad).toFloat()

        val camDist = (scene.boundingRadius * 3.1f).coerceAtLeast(8.5f) / zoom
        val focalLength = minOf(w, h) * 1.06f
        val cx = w * 0.5f
        val cy = h * 0.49f
        val rise = wallRise.coerceIn(0.02f, 1.08f)

        fun transformPoint(p: Point3D, applyRise: Boolean = true): Point3D {
            val animatedY = if (applyRise) p.y * rise else p.y
            val rx = p.x - scene.center.x
            val ry = animatedY - (scene.center.y * rise)
            val rz = p.z - scene.center.z
            val x1 = rx * cosY - rz * sinY
            val z1 = rx * sinY + rz * cosY
            val y2 = ry * cosP - z1 * sinP
            val z2 = ry * sinP + z1 * cosP
            return Point3D(x1, y2, z2 + camDist)
        }

        fun project(cam: Point3D): Offset {
            val zSafe = cam.z.coerceAtLeast(0.4f)
            return Offset(
                cx + (cam.x / zSafe) * focalLength,
                cy - (cam.y / zSafe) * focalLength
            )
        }

        // Soft diffused ground studio contact shadow under maquette
        val shadowCenter = project(transformPoint(Point3D(0f, -0.05f, 0f), applyRise = false))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(Color(0x1E1D1D1F), Color.Transparent),
                center = shadowCenter,
                radius = minOf(w, h) * 0.42f * zoom.coerceAtMost(1.4f)
            ),
            radius = minOf(w, h) * 0.42f * zoom.coerceAtMost(1.4f),
            center = shadowCenter
        )

        // Ultra-subtle Studio Reference Floor Grid
        val gridHalf = (scene.boundingRadius + 1.5f).toInt().coerceIn(4, 9)
        val gridColor = when (renderMode) {
            Render3DMode.LIDAR_XRAY -> SpatialColors.SpatialBlue.copy(alpha = 0.12f)
            else -> Color(0xFFD5D7DD).copy(alpha = 0.55f)
        }
        for (i in -gridHalf..gridHalf) {
            val p1 = project(transformPoint(Point3D(i.toFloat(), -0.02f, -gridHalf.toFloat()), applyRise = false))
            val p2 = project(transformPoint(Point3D(i.toFloat(), -0.02f, gridHalf.toFloat()), applyRise = false))
            val p3 = project(transformPoint(Point3D(-gridHalf.toFloat(), -0.02f, i.toFloat()), applyRise = false))
            val p4 = project(transformPoint(Point3D(gridHalf.toFloat(), -0.02f, i.toFloat()), applyRise = false))
            drawLine(gridColor, p1, p2, strokeWidth = 1f)
            drawLine(gridColor, p3, p4, strokeWidth = 1f)
        }

        // Warm Natural Studio Key Light
        val lx = 0.42f
        val ly = 0.84f
        val lz = 0.34f

        val projected = ArrayList<ProjectedFace>(scene.faces.size)
        for (face in scene.faces) {
            var depthSum = 0f
            val pts2D = ArrayList<Offset>(face.vertices.size)
            for (v in face.vertices) {
                val camV = transformPoint(v)
                depthSum += camV.z
                pts2D.add(project(camV))
            }
            val avgDepth = depthSum / face.vertices.size
            val sortDepth = when (face.kind) {
                FaceKind.FLOOR -> avgDepth + 12.0f
                FaceKind.CEILING -> avgDepth - 12.0f
                FaceKind.FURNITURE -> avgDepth + 0.08f
                else -> avgDepth
            }
            val n = face.normal
            val dot = kotlin.math.abs(n.x * lx + n.y * ly + n.z * lz).coerceIn(0f, 1f)
            val shade = 0.72f + dot * 0.28f
            projected.add(ProjectedFace(pts2D, sortDepth, face, shade))
        }
        projected.sortByDescending { it.depth }

        val minWallDepth = projected.filter { it.face.kind == FaceKind.WALL }.minOfOrNull { it.depth } ?: 0f
        val maxWallDepth = projected.filter { it.face.kind == FaceKind.WALL }.maxOfOrNull { it.depth } ?: 1f
        val wallDepthSpan = (maxWallDepth - minWallDepth).coerceAtLeast(0.5f)

        for (pf in projected) {
            val path = Path()
            pf.points.forEachIndexed { idx, pt ->
                if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            path.close()

            val accent = Color(pf.face.roomAccentHex)
            when (renderMode) {
                Render3DMode.DOLLHOUSE -> {
                    val depthT = ((pf.depth - minWallDepth) / wallDepthSpan).coerceIn(0f, 1f)
                    val wallAlpha = 0.44f + depthT * 0.52f
                    val fillColor = when (pf.face.kind) {
                        FaceKind.FLOOR -> Color(
                            red = (0.10f + accent.red * 0.14f).coerceAtMost(1f),
                            green = (0.13f + accent.green * 0.14f).coerceAtMost(1f),
                            blue = (0.19f + accent.blue * 0.16f).coerceAtMost(1f),
                            alpha = 0.96f
                        )
                        FaceKind.WALL -> Color(
                            red = 0.16f * pf.shade,
                            green = 0.19f * pf.shade,
                            blue = 0.27f * pf.shade,
                            alpha = wallAlpha
                        )
                        FaceKind.GLASS_WINDOW -> SpatialColors.SpatialBlueSoft.copy(alpha = 0.36f)
                        FaceKind.DOOR_PANEL -> SpatialColors.WarmOak.copy(alpha = 0.80f * pf.shade)
                        FaceKind.FURNITURE -> Color(
                            red = (0.14f * pf.shade + accent.red * 0.16f).coerceAtMost(1f),
                            green = (0.16f * pf.shade + accent.green * 0.16f).coerceAtMost(1f),
                            blue = (0.22f * pf.shade + accent.blue * 0.18f).coerceAtMost(1f),
                            alpha = 0.94f
                        )
                        FaceKind.CEILING -> Color(0xFF38BDF8).copy(alpha = 0.12f)
                    }
                    val strokeColor = when (pf.face.kind) {
                        FaceKind.GLASS_WINDOW -> SpatialColors.SpatialBlueSoft
                        FaceKind.DOOR_PANEL -> SpatialColors.WarmOak
                        FaceKind.WALL -> SpatialColors.SpatialBlue.copy(alpha = 0.55f)
                        FaceKind.FURNITURE -> Color(0xFF64748B).copy(alpha = 0.70f)
                        else -> SpatialColors.SpatialBlueSoft.copy(alpha = 0.45f)
                    }
                    drawPath(path, color = fillColor)
                    drawPath(
                        path,
                        color = strokeColor,
                        style = Stroke(width = if (pf.face.kind == FaceKind.GLASS_WINDOW) 2.2f else 1.4f, join = StrokeJoin.Round)
                    )
                }

                Render3DMode.LIDAR_XRAY -> {
                    val fillColor = when (pf.face.kind) {
                        FaceKind.FLOOR -> SpatialColors.SpatialBlue.copy(alpha = 0.12f)
                        FaceKind.WALL -> SpatialColors.SpatialBlue.copy(alpha = 0.08f * pf.shade)
                        FaceKind.GLASS_WINDOW -> SpatialColors.SpatialBlueSoft.copy(alpha = 0.32f)
                        FaceKind.DOOR_PANEL -> SpatialColors.WarmOak.copy(alpha = 0.28f)
                        FaceKind.FURNITURE -> SpatialColors.SoftIris.copy(alpha = 0.22f)
                        FaceKind.CEILING -> SpatialColors.SpatialBlue.copy(alpha = 0.04f)
                    }
                    val edgeColor = when (pf.face.kind) {
                        FaceKind.DOOR_PANEL -> SpatialColors.WarmOak
                        FaceKind.FURNITURE -> SpatialColors.SoftIris
                        else -> SpatialColors.SpatialBlue.copy(alpha = 0.72f)
                    }
                    drawPath(path, color = fillColor)
                    drawPath(path, color = edgeColor, style = Stroke(width = 1.8f, join = StrokeJoin.Round))
                }

                Render3DMode.WIREFRAME -> {
                    val edgeColor = when (pf.face.kind) {
                        FaceKind.DOOR_PANEL -> SpatialColors.WarmOak
                        FaceKind.GLASS_WINDOW -> SpatialColors.SpatialBlue
                        FaceKind.FURNITURE -> Color(0xFF6E6E73)
                        FaceKind.FLOOR -> Color(0xFFB4B7C0)
                        else -> SpatialColors.InkPrimary
                    }
                    drawPath(path, color = edgeColor, style = Stroke(width = 1.6f, join = StrokeJoin.Round))
                }
            }
        }
    }
}

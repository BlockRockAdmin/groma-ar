package com.linkvibes.groma.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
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
import androidx.compose.foundation.layout.navigationBarsPadding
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
import com.linkvibes.groma.domain.geometry.Face3D
import com.linkvibes.groma.domain.geometry.FaceKind
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.geometry.RoomMeshBuilder
import com.linkvibes.groma.domain.geometry.Scene3D
import com.linkvibes.groma.domain.model.Point3D
import com.linkvibes.groma.domain.model.Render3DMode
import com.linkvibes.groma.ui.components.SpatialSegmentedControl
import com.linkvibes.groma.ui.components.rememberSpringEntranceProgress
import com.linkvibes.groma.ui.components.springBounce
import com.linkvibes.groma.ui.theme.SpatialColors
import com.linkvibes.groma.ui.viewmodel.RoomScanUiState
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
    val palette = SpatialColors.current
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

    var targetYaw by remember { mutableFloatStateOf(38f) }
    var targetPitch by remember { mutableFloatStateOf(38f) }
    var targetZoom by remember { mutableFloatStateOf(1.12f) }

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

    val wallRise = rememberSpringEntranceProgress(key = "${state.showWholeHouseIn3D}_${state.selectedRoomId}")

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
            .background(palette.canvasBg)
            .navigationBarsPadding()
            .padding(bottom = 94.dp)
    ) {
        // Top Header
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
                    modifier = Modifier.springBounce(onClick = { targetYaw = 38f; targetPitch = 38f; targetZoom = 1.12f }),
                    shape = CircleShape,
                    color = palette.surfacePure,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.6.dp, palette.hairline)
                ) {
                    Icon(
                        Icons.Outlined.CenterFocusWeak,
                        contentDescription = "Reset Camera",
                        tint = palette.inkPrimary,
                        modifier = Modifier.padding(9.dp).size(18.dp)
                    )
                }
                Surface(
                    modifier = Modifier.springBounce(onClick = onOpenExport),
                    shape = CircleShape,
                    color = palette.surfacePure,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.6.dp, palette.hairline)
                ) {
                    Icon(
                        Icons.Outlined.IosShare,
                        contentDescription = "Esporta OBJ",
                        tint = palette.spatialBlue,
                        modifier = Modifier.padding(9.dp).size(18.dp)
                    )
                }
            }
        }

        // Sliding 3D Style Segmented Control
        SpatialSegmentedControl(
            options = Render3DMode.entries.map { it.labelIt },
            selectedIndex = Render3DMode.entries.indexOf(state.render3DMode),
            onSelect = { idx -> onSetRenderMode(Render3DMode.entries[idx]) },
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
        )

        Spacer(Modifier.height(10.dp))

        // Studio 3D Viewport with Smooth Cross-Fade Between Render Modes
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .shadow(10.dp, RoundedCornerShape(26.dp), ambientColor = palette.shadowTint, spotColor = palette.shadowTint),
            shape = RoundedCornerShape(26.dp),
            color = palette.surfacePure,
            border = if (palette.isDark) BorderStroke(0.8.dp, palette.hairline) else null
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
                                    val change = pressedChanges.first()
                                    val prev = change.previousPosition
                                    val curr = change.position
                                    val dx = curr.x - prev.x
                                    val dy = curr.y - prev.y

                                    if (dx != 0f || dy != 0f) {
                                        val topDownBlend = ((targetPitch - 55f) / 30f).coerceIn(0f, 1f)
                                        val linearYawDelta = dx * 0.48f

                                        val prevAngle = atan2((prev.y - centerY).toDouble(), (prev.x - centerX).toDouble())
                                        val currAngle = atan2((curr.y - centerY).toDouble(), (curr.x - centerX).toDouble())
                                        var angDiffDeg = ((currAngle - prevAngle) * 180.0 / PI).toFloat()
                                        if (angDiffDeg > 180f) angDiffDeg -= 360f
                                        if (angDiffDeg < -180f) angDiffDeg += 360f
                                        val distFromCenter = kotlin.math.hypot(curr.x - centerX, curr.y - centerY)
                                        val turntableYawDelta = if (distFromCenter > 42f) -angDiffDeg else linearYawDelta

                                        targetYaw += linearYawDelta * (1f - topDownBlend) + turntableYawDelta * topDownBlend
                                        targetPitch = (targetPitch + dy * 0.40f).coerceIn(5f, 89f)
                                        change.consume()
                                    }
                                }
                            } while (event.changes.any { it.pressed })
                        }
                    }
            ) {
                // Smooth cross-fade when switching between Maquette, Vetro Spatial, and Schizzo CAD
                AnimatedContent(
                    targetState = state.render3DMode,
                    transitionSpec = { fadeIn(tween(260)) togetherWith fadeOut(tween(200)) },
                    label = "3d_mode_fade"
                ) { mode ->
                    AppleStudio3DCanvas(
                        scene = scene,
                        renderMode = mode,
                        isDark = palette.isDark,
                        yawDeg = smoothYaw,
                        pitchDeg = smoothPitch,
                        zoom = smoothZoom,
                        wallRise = wallRise,
                        modifier = Modifier.fillMaxSize()
                    )
                }

                // Minimal Translucent Spatial Badge
                val totalSqm = remember(rooms) {
                    rooms.sumOf { RoomGeometryEngine.polygonArea(it.corners).toDouble() }.toFloat()
                }
                Surface(
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = palette.dockGlassBg,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.6.dp, palette.hairline)
                ) {
                    Text(
                        text = "${rooms.size} ${if (rooms.size == 1) "stanza" else "stanze"} · ${RoomGeometryEngine.formatArea(totalSqm, state.unitSystem)} · ${smoothPitch.toInt()}°",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.spatialBlue,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }

                // Quick Apple Camera Viewpoint Presets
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
                        onClick = { targetPitch = 38f; targetYaw = 38f }
                    )
                    CameraPresetChip(
                        label = "Dall'Alto",
                        selected = targetPitch > 62f,
                        onClick = { targetPitch = 84f }
                    )
                }
            }
        }

        // Tactile Bottom Layer Controls
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp)
                .shadow(5.dp, RoundedCornerShape(20.dp), ambientColor = palette.shadowTint, spotColor = palette.shadowTint),
            shape = RoundedCornerShape(20.dp),
            color = palette.surfacePure,
            border = if (palette.isDark) BorderStroke(0.6.dp, palette.hairline) else null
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
    val palette = SpatialColors.current
    Surface(
        modifier = Modifier.springBounce(onClick = onClick),
        shape = RoundedCornerShape(999.dp),
        color = if (selected) palette.inkPrimary else palette.dockGlassBg,
        shadowElevation = 2.dp,
        border = if (selected) null else BorderStroke(0.6.dp, palette.hairline)
    ) {
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = if (selected) palette.canvasBg else palette.inkSecondary,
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
    val palette = SpatialColors.current
    Surface(
        modifier = modifier.springBounce(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = if (active) palette.surfaceTinted else palette.canvasBg
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center
        ) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (active) palette.spatialBlue else palette.inkSecondary,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(5.dp))
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (active) palette.spatialBlue else palette.inkSecondary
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
    isDark: Boolean,
    yawDeg: Float,
    pitchDeg: Float,
    zoom: Float,
    wallRise: Float,
    modifier: Modifier = Modifier
) {
    val palette = SpatialColors.current

    Canvas(modifier = modifier) {
        val w = size.width
        val h = size.height

        // Studio Cyclorama Backdrop adapting to Light Porcelain vs GROMA Obsidian (#07080B)
        val bgColors = if (isDark) {
            when (renderMode) {
                Render3DMode.DOLLHOUSE -> listOf(Color(0xFF141822), Color(0xFF0E1017), Color(0xFF07080B))
                Render3DMode.SPATIAL_GLASS -> listOf(Color(0xFF0E1929), Color(0xFF0B111C), Color(0xFF07080B))
                Render3DMode.WIREFRAME -> listOf(Color(0xFF12151E), Color(0xFF0C0E14), Color(0xFF07080B))
            }
        } else {
            when (renderMode) {
                Render3DMode.DOLLHOUSE -> listOf(Color(0xFFFFFFFF), Color(0xFFF4F2ED), Color(0xFFEAE7E0))
                Render3DMode.SPATIAL_GLASS -> listOf(Color(0xFFF8FBFF), Color(0xFFEDF4FD), Color(0xFFE1ECFA))
                Render3DMode.WIREFRAME -> listOf(Color(0xFFFCFBF8), Color(0xFFF6F3EC), Color(0xFFEEEAE0))
            }
        }
        drawRect(
            brush = Brush.radialGradient(
                colors = bgColors,
                center = Offset(w * 0.5f, h * 0.46f),
                radius = maxOf(w, h) * 0.80f
            )
        )

        if (scene.faces.isEmpty()) return@Canvas

        val yawRad = yawDeg * PI / 180.0
        val pitchRad = -pitchDeg * PI / 180.0
        val cosY = cos(yawRad).toFloat()
        val sinY = sin(yawRad).toFloat()
        val cosP = cos(pitchRad).toFloat()
        val sinP = sin(pitchRad).toFloat()

        val camDist = (scene.boundingRadius * 3.05f).coerceAtLeast(8.5f) / zoom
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

        // Soft diffused ground contact shadow
        val shadowCenter = project(transformPoint(Point3D(0f, -0.05f, 0f), applyRise = false))
        drawCircle(
            brush = Brush.radialGradient(
                colors = listOf(if (isDark) Color(0x55000000) else Color(0x221D1D1F), Color.Transparent),
                center = shadowCenter,
                radius = minOf(w, h) * 0.44f * zoom.coerceAtMost(1.4f)
            ),
            radius = minOf(w, h) * 0.44f * zoom.coerceAtMost(1.4f),
            center = shadowCenter
        )

        // Studio Floor Grid
        val gridHalf = (scene.boundingRadius + 1.5f).toInt().coerceIn(4, 9)
        val gridColor = when {
            renderMode == Render3DMode.SPATIAL_GLASS -> palette.spatialBlue.copy(alpha = 0.14f)
            isDark -> Color.White.copy(alpha = 0.06f)
            else -> Color(0xFFD5D7DD).copy(alpha = 0.50f)
        }
        for (i in -gridHalf..gridHalf) {
            val p1 = project(transformPoint(Point3D(i.toFloat(), -0.02f, -gridHalf.toFloat()), applyRise = false))
            val p2 = project(transformPoint(Point3D(i.toFloat(), -0.02f, gridHalf.toFloat()), applyRise = false))
            val p3 = project(transformPoint(Point3D(-gridHalf.toFloat(), -0.02f, i.toFloat()), applyRise = false))
            val p4 = project(transformPoint(Point3D(gridHalf.toFloat(), -0.02f, i.toFloat()), applyRise = false))
            drawLine(gridColor, p1, p2, strokeWidth = 1f)
            drawLine(gridColor, p3, p4, strokeWidth = 1f)
        }

        // Natural Key Light
        val lx = 0.44f
        val ly = 0.82f
        val lz = 0.36f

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
                FaceKind.FLOOR -> avgDepth + 20.0f
                FaceKind.CEILING -> avgDepth - 20.0f
                FaceKind.WALL_TOP -> avgDepth - 0.12f
                FaceKind.FURNITURE_WOOD, FaceKind.FURNITURE_FABRIC, FaceKind.FURNITURE_ACCENT -> avgDepth + 0.05f
                else -> avgDepth
            }
            val n = face.normal
            val dot = kotlin.math.abs(n.x * lx + n.y * ly + n.z * lz).coerceIn(0f, 1f)
            val shade = 0.70f + dot * 0.30f
            projected.add(ProjectedFace(pts2D, sortDepth, face, shade))
        }
        projected.sortByDescending { it.depth }

        val minWallDepth = projected.filter { it.face.kind == FaceKind.WALL }.minOfOrNull { it.depth } ?: 0f
        val maxWallDepth = projected.filter { it.face.kind == FaceKind.WALL }.maxOfOrNull { it.depth } ?: 1f
        val wallDepthSpan = (maxWallDepth - minWallDepth).coerceAtLeast(0.5f)

        var parquetDrawn = false

        for (pf in projected) {
            // Draw subtle parquet floor planks immediately after all FLOOR triangles are painted!
            if (!parquetDrawn && pf.face.kind != FaceKind.FLOOR) {
                parquetDrawn = true
                if (renderMode == Render3DMode.DOLLHOUSE) {
                    val plankColor = if (isDark) Color.White.copy(alpha = 0.07f) else Color(0xFF7B6F5F).copy(alpha = 0.14f)
                    for (fl in scene.floorLines) {
                        val s = project(transformPoint(fl.start, applyRise = true))
                        val e = project(transformPoint(fl.end, applyRise = true))
                        drawLine(plankColor, s, e, strokeWidth = 1.1f)
                    }
                }
            }

            val path = Path()
            pf.points.forEachIndexed { idx, pt ->
                if (idx == 0) path.moveTo(pt.x, pt.y) else path.lineTo(pt.x, pt.y)
            }
            path.close()

            val accent = Color(pf.face.roomAccentHex)
            when (renderMode) {
                Render3DMode.DOLLHOUSE -> {
                    val depthT = ((pf.depth - minWallDepth) / wallDepthSpan).coerceIn(0f, 1f)
                    val wallAlpha = 0.42f + depthT * 0.54f
                    val fillColor = when (pf.face.kind) {
                        FaceKind.FLOOR -> if (isDark) {
                            Color(
                                red = (0.20f + accent.red * 0.10f).coerceAtMost(1f),
                                green = (0.21f + accent.green * 0.10f).coerceAtMost(1f),
                                blue = (0.24f + accent.blue * 0.12f).coerceAtMost(1f),
                                alpha = 0.98f
                            )
                        } else {
                            Color(
                                red = (0.87f + accent.red * 0.08f).coerceAtMost(1f),
                                green = (0.85f + accent.green * 0.08f).coerceAtMost(1f),
                                blue = (0.81f + accent.blue * 0.10f).coerceAtMost(1f),
                                alpha = 0.98f
                            )
                        }
                        FaceKind.WALL -> if (isDark) {
                            Color(0.32f * pf.shade, 0.34f * pf.shade, 0.39f * pf.shade, alpha = wallAlpha)
                        } else {
                            Color(0.98f * pf.shade, 0.97f * pf.shade, 0.95f * pf.shade, alpha = wallAlpha)
                        }
                        FaceKind.WALL_TOP -> if (isDark) {
                            Color(0xFF474C59).copy(alpha = 0.92f)
                        } else {
                            Color(0xFFFFFFFF).copy(alpha = 0.96f)
                        }
                        FaceKind.GLASS_WINDOW -> palette.spatialBlueSoft.copy(alpha = 0.38f)
                        FaceKind.DOOR_PANEL -> palette.warmOak.copy(alpha = 0.85f * pf.shade)
                        FaceKind.FURNITURE_WOOD -> Color(
                            red = 0.78f * pf.shade,
                            green = 0.62f * pf.shade,
                            blue = 0.44f * pf.shade,
                            alpha = 0.98f
                        )
                        FaceKind.FURNITURE_FABRIC -> if (isDark) {
                            Color(0.55f * pf.shade, 0.58f * pf.shade, 0.64f * pf.shade, alpha = 0.96f)
                        } else {
                            Color(0.94f * pf.shade, 0.93f * pf.shade, 0.90f * pf.shade, alpha = 0.98f)
                        }
                        FaceKind.FURNITURE_ACCENT -> Color(
                            red = (accent.red * 0.72f + 0.18f) * pf.shade,
                            green = (accent.green * 0.72f + 0.18f) * pf.shade,
                            blue = (accent.blue * 0.72f + 0.18f) * pf.shade,
                            alpha = 0.98f
                        )
                        FaceKind.CEILING -> Color(0xFFFFFFFF).copy(alpha = if (isDark) 0.10f else 0.28f)
                    }

                    val strokeColor = when (pf.face.kind) {
                        FaceKind.GLASS_WINDOW -> palette.spatialBlueSoft
                        FaceKind.DOOR_PANEL -> Color(0xFF8C5A2B)
                        FaceKind.WALL_TOP -> if (isDark) Color(0xFF6B7280) else Color(0xFF9CA3AF)
                        FaceKind.WALL -> if (isDark) Color(0xFF1E2028).copy(alpha = 0.55f) else Color(0xFFA8ADB8).copy(alpha = 0.40f)
                        FaceKind.FURNITURE_WOOD, FaceKind.FURNITURE_FABRIC, FaceKind.FURNITURE_ACCENT ->
                            if (isDark) Color(0xFF181A20).copy(alpha = 0.6f) else Color(0xFF8E939E).copy(alpha = 0.42f)
                        else -> if (isDark) Color(0xFF2E323D) else Color(0xFFC7CBD4).copy(alpha = 0.55f)
                    }
                    drawPath(path, color = fillColor)
                    drawPath(
                        path,
                        color = strokeColor,
                        style = Stroke(
                            width = when (pf.face.kind) {
                                FaceKind.GLASS_WINDOW -> 2.1f
                                FaceKind.WALL_TOP -> 1.3f
                                else -> 1.1f
                            },
                            join = StrokeJoin.Round
                        )
                    )
                }

                Render3DMode.SPATIAL_GLASS -> {
                    val fillColor = when (pf.face.kind) {
                        FaceKind.FLOOR -> palette.spatialBlue.copy(alpha = 0.12f)
                        FaceKind.WALL -> palette.spatialBlue.copy(alpha = 0.06f * pf.shade)
                        FaceKind.WALL_TOP -> palette.spatialBlue.copy(alpha = 0.24f)
                        FaceKind.GLASS_WINDOW -> palette.spatialBlueSoft.copy(alpha = 0.34f)
                        FaceKind.DOOR_PANEL -> palette.warmOak.copy(alpha = 0.28f)
                        FaceKind.FURNITURE_WOOD, FaceKind.FURNITURE_FABRIC, FaceKind.FURNITURE_ACCENT -> palette.softIris.copy(alpha = 0.22f)
                        FaceKind.CEILING -> palette.spatialBlue.copy(alpha = 0.04f)
                    }
                    val edgeColor = when (pf.face.kind) {
                        FaceKind.DOOR_PANEL -> palette.warmOak
                        FaceKind.FURNITURE_WOOD, FaceKind.FURNITURE_FABRIC, FaceKind.FURNITURE_ACCENT -> palette.softIris
                        else -> palette.spatialBlue.copy(alpha = 0.68f)
                    }
                    drawPath(path, color = fillColor)
                    drawPath(path, color = edgeColor, style = Stroke(width = 1.5f, join = StrokeJoin.Round))
                }

                Render3DMode.WIREFRAME -> {
                    val edgeColor = when (pf.face.kind) {
                        FaceKind.DOOR_PANEL -> palette.warmOak
                        FaceKind.GLASS_WINDOW -> palette.spatialBlue
                        FaceKind.FURNITURE_WOOD, FaceKind.FURNITURE_FABRIC, FaceKind.FURNITURE_ACCENT -> palette.inkSecondary
                        FaceKind.FLOOR -> palette.inkTertiary.copy(alpha = 0.55f)
                        else -> palette.inkPrimary
                    }
                    drawPath(path, color = edgeColor, style = Stroke(width = 1.35f, join = StrokeJoin.Round))
                }
            }
        }
    }
}

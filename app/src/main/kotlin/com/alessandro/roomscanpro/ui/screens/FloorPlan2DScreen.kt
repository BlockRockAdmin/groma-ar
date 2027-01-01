package com.alessandro.roomscanpro.ui.screens

import android.graphics.Paint
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Window
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.alessandro.roomscanpro.domain.geometry.RoomGeometryEngine
import com.alessandro.roomscanpro.domain.model.OpeningType
import com.alessandro.roomscanpro.domain.model.Point2D
import com.alessandro.roomscanpro.domain.model.RoomModel
import com.alessandro.roomscanpro.domain.model.UnitSystem
import com.alessandro.roomscanpro.ui.components.SpatialSegmentedControl
import com.alessandro.roomscanpro.ui.components.rememberSpringEntranceProgress
import com.alessandro.roomscanpro.ui.components.springBounce
import com.alessandro.roomscanpro.ui.theme.SpatialColors
import com.alessandro.roomscanpro.ui.viewmodel.RoomScanUiState
import kotlin.math.PI
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

@Composable
fun FloorPlan2DScreen(
    state: RoomScanUiState,
    onSetWholeHouse: (Boolean) -> Unit,
    onSelectRoom: (String) -> Unit,
    onUpdateWallLength: (String, Int, Float) -> Unit,
    onAddOpening: (String, Int, OpeningType) -> Unit,
    onOpenExport: () -> Unit
) {
    val project = state.activeProject
    val roomsToShow = remember(project, state.selectedRoomId, state.showWholeHouseIn2D) {
        when {
            project == null -> emptyList()
            state.showWholeHouseIn2D -> project.rooms
            else -> listOfNotNull(state.selectedRoom)
        }
    }

    var targetZoom by remember { mutableFloatStateOf(1f) }
    var targetPanX by remember { mutableFloatStateOf(0f) }
    var targetPanY by remember { mutableFloatStateOf(0f) }
    var selectedWallIdx by remember(state.selectedRoomId) { mutableIntStateOf(0) }

    // Smooth spring-interpolated camera pan & zoom
    val smoothZoom by animateFloatAsState(
        targetValue = targetZoom,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
        label = "2d_zoom"
    )
    val smoothPanX by animateFloatAsState(
        targetValue = targetPanX,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
        label = "2d_panx"
    )
    val smoothPanY by animateFloatAsState(
        targetValue = targetPanY,
        animationSpec = spring(dampingRatio = 0.84f, stiffness = Spring.StiffnessMediumLow),
        label = "2d_pany"
    )

    val revealScale = rememberSpringEntranceProgress(key = "${state.showWholeHouseIn2D}_${state.selectedRoomId}")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(SpatialColors.CanvasBg)
            .padding(bottom = 94.dp)
    ) {
        // Clean Apple Top Bar with Sliding Segmented Control
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            SpatialSegmentedControl(
                options = listOf("Casa Intera", "Stanza"),
                selectedIndex = if (state.showWholeHouseIn2D) 0 else 1,
                onSelect = { idx ->
                    onSetWholeHouse(idx == 0)
                    targetZoom = 1f
                    targetPanX = 0f
                    targetPanY = 0f
                },
                modifier = Modifier.weight(1f)
            )

            Spacer(Modifier.width(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Surface(
                    modifier = Modifier.springBounce(onClick = { targetZoom = 1f; targetPanX = 0f; targetPanY = 0f }),
                    shape = CircleShape,
                    color = SpatialColors.SurfacePure,
                    shadowElevation = 2.dp
                ) {
                    Icon(
                        Icons.Outlined.CenterFocusWeak,
                        contentDescription = "Centra",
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
                        contentDescription = "Esporta SVG",
                        tint = SpatialColors.SpatialBlue,
                        modifier = Modifier.padding(9.dp).size(18.dp)
                    )
                }
            }
        }

        // Room Filter Pills
        if (project != null && project.rooms.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(7.dp)
            ) {
                project.rooms.forEach { room ->
                    val selected = room.id == state.selectedRoom?.id
                    val accent = Color(room.category.accentColorHex)
                    Surface(
                        modifier = Modifier.springBounce(onClick = {
                            onSelectRoom(room.id)
                            selectedWallIdx = 0
                        }),
                        shape = RoundedCornerShape(999.dp),
                        color = if (selected) accent else SpatialColors.SurfacePure,
                        shadowElevation = if (selected) 3.dp else 1.dp
                    ) {
                        Text(
                            text = room.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) Color.White else SpatialColors.InkSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Sunlit Architectural Drafting Paper Blueprint Canvas
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .shadow(8.dp, RoundedCornerShape(24.dp), ambientColor = SpatialColors.ShadowTint, spotColor = SpatialColors.ShadowTint),
            shape = RoundedCornerShape(24.dp),
            color = SpatialColors.SurfacePure
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .pointerInput(Unit) {
                        detectTransformGestures { _, gesturePan, gestureZoom, _ ->
                            targetZoom = (targetZoom * gestureZoom).coerceIn(0.6f, 4.5f)
                            targetPanX += gesturePan.x
                            targetPanY += gesturePan.y
                        }
                    }
            ) {
                ArchitecturalPaperCanvas(
                    rooms = roomsToShow,
                    highlightedRoomId = state.selectedRoom?.id,
                    highlightedWallIndex = if (!state.showWholeHouseIn2D) selectedWallIdx else -1,
                    unitSystem = state.unitSystem,
                    zoom = smoothZoom * (0.90f + revealScale * 0.10f),
                    pan = Offset(smoothPanX, smoothPanY),
                    modifier = Modifier.fillMaxSize()
                )

                // Soft Architectural Legend Pill
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = Color(0xECFFFFFF),
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.6.dp, SpatialColors.Hairline)
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LegendDot("Porta", SpatialColors.WarmOak)
                        LegendDot("Finestra", SpatialColors.SpatialBlueSoft)
                        LegendDot("Arco", SpatialColors.SageGreen)
                    }
                }
            }
        }

        // Clean White Wall Calibration Card
        val activeRoom = state.selectedRoom
        if (activeRoom != null && activeRoom.corners.size >= 3) {
            val metrics = remember(activeRoom) { RoomGeometryEngine.computeRoomMetrics(activeRoom) }
            val safeWallIdx = selectedWallIdx.coerceIn(0, metrics.wallLengths.lastIndex.coerceAtLeast(0))
            val currentLen = metrics.wallLengths.getOrElse(safeWallIdx) { 3.0f }

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .shadow(6.dp, RoundedCornerShape(22.dp), ambientColor = SpatialColors.ShadowTint, spotColor = SpatialColors.ShadowTint),
                shape = RoundedCornerShape(22.dp),
                color = SpatialColors.SurfacePure
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "${activeRoom.name} · ${RoomGeometryEngine.formatArea(metrics.floorAreaSqm, state.unitSystem)}",
                            style = MaterialTheme.typography.titleMedium,
                            color = SpatialColors.InkPrimary
                        )
                        Text(
                            text = "Calibrazione",
                            style = MaterialTheme.typography.labelSmall,
                            color = SpatialColors.SpatialBlue
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        metrics.wallLengths.forEachIndexed { idx, len ->
                            val isSel = idx == safeWallIdx
                            Surface(
                                modifier = Modifier.springBounce(onClick = {
                                    selectedWallIdx = idx
                                    if (state.showWholeHouseIn2D) onSetWholeHouse(false)
                                }),
                                shape = RoundedCornerShape(999.dp),
                                color = if (isSel) SpatialColors.SurfaceTinted else SpatialColors.CanvasBg,
                                border = if (isSel) BorderStroke(1.dp, SpatialColors.SpatialBlue.copy(alpha = 0.4f)) else null
                            ) {
                                Text(
                                    text = "P${idx + 1} · ${RoomGeometryEngine.formatLength(len, state.unitSystem)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSel) SpatialColors.SpatialBlue else SpatialColors.InkSecondary,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Surface(
                                modifier = Modifier.springBounce(onClick = { onUpdateWallLength(activeRoom.id, safeWallIdx, currentLen - 0.10f) }),
                                shape = CircleShape,
                                color = SpatialColors.CanvasBg
                            ) {
                                Icon(Icons.Outlined.Remove, contentDescription = "-10cm", tint = SpatialColors.InkPrimary, modifier = Modifier.padding(7.dp).size(17.dp))
                            }
                            Text(
                                text = "  ${RoomGeometryEngine.formatLength(currentLen, state.unitSystem)}  ",
                                style = MaterialTheme.typography.labelMedium,
                                color = SpatialColors.InkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                modifier = Modifier.springBounce(onClick = { onUpdateWallLength(activeRoom.id, safeWallIdx, currentLen + 0.10f) }),
                                shape = CircleShape,
                                color = SpatialColors.CanvasBg
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "+10cm", tint = SpatialColors.InkPrimary, modifier = Modifier.padding(7.dp).size(17.dp))
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                modifier = Modifier.springBounce(onClick = { onAddOpening(activeRoom.id, safeWallIdx, OpeningType.DOOR) }),
                                shape = RoundedCornerShape(999.dp),
                                color = Color(0x22F59E0B)
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.DoorFront, contentDescription = null, tint = SpatialColors.WarmOak, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("Porta", style = MaterialTheme.typography.labelSmall, color = SpatialColors.WarmOak)
                                }
                            }
                            Surface(
                                modifier = Modifier.springBounce(onClick = { onAddOpening(activeRoom.id, safeWallIdx, OpeningType.WINDOW) }),
                                shape = RoundedCornerShape(999.dp),
                                color = Color(0x2238BDF8)
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Window, contentDescription = null, tint = SpatialColors.SpatialBlueSoft, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("Finestra", style = MaterialTheme.typography.labelSmall, color = SpatialColors.SpatialBlueSoft)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = SpatialColors.InkSecondary)
    }
}

@Composable
private fun ArchitecturalPaperCanvas(
    rooms: List<RoomModel>,
    highlightedRoomId: String?,
    highlightedWallIndex: Int,
    unitSystem: UnitSystem,
    zoom: Float,
    pan: Offset,
    modifier: Modifier = Modifier
) {
    val dimBgPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#E60E1017")
            style = Paint.Style.FILL
            setShadowLayer(6f, 0f, 2f, android.graphics.Color.parseColor("#66000000"))
        }
    }
    val dimBorderPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#44E8FF2A")
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
    }
    val dimPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#E8FF2A")
            textSize = 24f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val roomTitlePaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#F3F5F8")
            textSize = 30f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val roomAreaPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#38BDF8")
            textSize = 26f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }

    Canvas(modifier = modifier) {
        if (rooms.isEmpty()) return@Canvas
        val bounds = RoomGeometryEngine.computeHouseBounds(rooms)
        val marginPx = 76f
        val baseScale = minOf(
            (size.width - marginPx * 2) / bounds.width,
            (size.height - marginPx * 2) / bounds.height
        ).coerceAtLeast(18f)
        val scale = baseScale * zoom
        val originX = size.width * 0.5f - bounds.centerX * scale + pan.x
        val originY = size.height * 0.5f - bounds.centerY * scale + pan.y

        fun worldToPx(p: Point2D) = Offset(originX + p.x * scale, originY + p.y * scale)

        // GROMA Obsidian CAD Blueprint Grid
        drawRect(color = Color(0xFF06070A))
        val startX = floor(((-originX) / scale).toDouble()).toInt() - 1
        val endX = floor(((size.width - originX) / scale).toDouble()).toInt() + 1
        val startY = floor(((-originY) / scale).toDouble()).toInt() - 1
        val endY = floor(((size.height - originY) / scale).toDouble()).toInt() + 1

        for (gx in startX..endX) {
            val x = originX + gx * scale
            drawLine(
                color = if (gx % 5 == 0) Color(0x1EFFFFFF) else Color(0x0DFFFFFF),
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = if (gx % 5 == 0) 1.4f else 0.8f
            )
        }
        for (gy in startY..endY) {
            val y = originY + gy * scale
            drawLine(
                color = if (gy % 5 == 0) Color(0x1EFFFFFF) else Color(0x0DFFFFFF),
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = if (gy % 5 == 0) 1.4f else 0.8f
            )
        }

        // PASS 1: Draw all rooms' floors, furniture, walls, openings, and corners
        for (room in rooms) {
            val wc = RoomGeometryEngine.worldCorners(room)
            if (wc.size < 3) continue
            val isHighlighted = room.id == highlightedRoomId
            val accent = Color(room.category.accentColorHex)

            // Soft pastel floor wash
            val polyPath = Path()
            wc.forEachIndexed { idx, p ->
                val pt = worldToPx(p)
                if (idx == 0) polyPath.moveTo(pt.x, pt.y) else polyPath.lineTo(pt.x, pt.y)
            }
            polyPath.close()
            drawPath(polyPath, color = accent.copy(alpha = if (isHighlighted) 0.11f else 0.06f))

            // Minimalist architectural furniture blocks
            for (item in room.furniture) {
                val cx = item.centerX + room.offsetX
                val cy = item.centerY + room.offsetY
                val hw = item.widthMeters * 0.5f
                val hd = item.depthMeters * 0.5f
                val topLeft = worldToPx(Point2D(cx - hw, cy - hd))
                val boxSize = Size(item.widthMeters * scale, item.depthMeters * scale)
                drawRect(color = Color(0xFF141822).copy(alpha = 0.88f), topLeft = topLeft, size = boxSize)
                drawRect(color = Color(0xFF334155), topLeft = topLeft, size = boxSize, style = Stroke(width = 1.6f))
            }

            // Crisp Charcoal Architectural Walls
            for (i in wc.indices) {
                val pA = worldToPx(wc[i])
                val pB = worldToPx(wc[(i + 1) % wc.size])
                val wallHighlight = isHighlighted && i == highlightedWallIndex
                drawLine(
                    color = if (wallHighlight) SpatialColors.SpatialBlue else SpatialColors.InkPrimary,
                    start = pA,
                    end = pB,
                    strokeWidth = if (wallHighlight) 11f else 8f,
                    cap = StrokeCap.Round
                )
            }

            // Openings: Warm Oak Doors with Quarter-Circle Swing Arc, Sky Blue Windows
            for (op in room.openings) {
                if (op.wallIndex !in wc.indices) continue
                val a = wc[op.wallIndex]
                val b = wc[(op.wallIndex + 1) % wc.size]
                val len = RoomGeometryEngine.distance(a, b)
                if (len < 0.05f) continue
                val ux = (b.x - a.x) / len
                val uy = (b.y - a.y) / len
                val oStart = worldToPx(Point2D(a.x + ux * op.offsetFromStartMeters, a.y + uy * op.offsetFromStartMeters))
                val oEnd = worldToPx(Point2D(a.x + ux * (op.offsetFromStartMeters + op.widthMeters), a.y + uy * (op.offsetFromStartMeters + op.widthMeters)))

                when (op.type) {
                    OpeningType.DOOR -> {
                        drawLine(Color(0xFF06070A), oStart, oEnd, strokeWidth = 9.5f)
                        val r = (oEnd - oStart).getDistance()
                        val wallAngleDeg = (atan2((oEnd.y - oStart.y).toDouble(), (oEnd.x - oStart.x).toDouble()) * 180.0 / PI).toFloat()
                        val perpRad = (wallAngleDeg + 90f) * PI / 180.0
                        val leafEnd = Offset(oStart.x + r * cos(perpRad).toFloat(), oStart.y + r * sin(perpRad).toFloat())
                        drawLine(SpatialColors.WarmOak, oStart, leafEnd, strokeWidth = 3.5f, cap = StrokeCap.Round)
                        drawArc(
                            color = SpatialColors.WarmOak.copy(alpha = 0.65f),
                            startAngle = wallAngleDeg,
                            sweepAngle = 90f,
                            useCenter = false,
                            topLeft = Offset(oStart.x - r, oStart.y - r),
                            size = Size(r * 2f, r * 2f),
                            style = Stroke(width = 2.2f)
                        )
                    }
                    OpeningType.WINDOW -> {
                        drawLine(Color(0xFF06070A), oStart, oEnd, strokeWidth = 10f)
                        drawLine(SpatialColors.SpatialBlueSoft, oStart, oEnd, strokeWidth = 7.5f, cap = StrokeCap.Butt)
                        drawLine(Color(0xFF06070A), oStart, oEnd, strokeWidth = 2.5f)
                    }
                    OpeningType.ARCHWAY -> {
                        drawLine(Color(0xFF06070A), oStart, oEnd, strokeWidth = 9.5f)
                        drawLine(SpatialColors.SageGreen, oStart, oEnd, strokeWidth = 2.8f)
                    }
                }
            }

            // Corner Vertex Nodes
            for (pt in wc) {
                val p = worldToPx(pt)
                drawCircle(color = Color(0xFF06070A), radius = 5.5f, center = p)
                drawCircle(color = SpatialColors.SpatialBlue, radius = 3.2f, center = p)
            }
        }

        // PASS 2: Draw all labels & dimension pills cleanly ON TOP of all walls/openings
        val drawnDimCenters = mutableListOf<Offset>()
        drawIntoCanvas { canvas ->
            val native = canvas.nativeCanvas
            for (room in rooms) {
                val wc = RoomGeometryEngine.worldCorners(room)
                if (wc.size < 3) continue
                val metrics = RoomGeometryEngine.computeRoomMetrics(room)
                val centroid = worldToPx(RoomGeometryEngine.polygonCentroid(wc))
                val roomBounds = RoomGeometryEngine.computeBounds(wc)
                val roomPxW = (roomBounds.width * scale).coerceAtLeast(60f)

                // Dimension pills (in multi-room mode, prefer exterior perimeter walls to avoid interior clutter)
                for (i in wc.indices) {
                    val wA = wc[i]
                    val wB = wc[(i + 1) % wc.size]
                    val a = worldToPx(wA)
                    val b = worldToPx(wB)
                    val segPx = (b - a).getDistance()
                    if (segPx < 88f) continue

                    val isOuterWall = rooms.size == 1 ||
                        kotlin.math.abs(wA.x - bounds.minX) < 0.08f && kotlin.math.abs(wB.x - bounds.minX) < 0.08f ||
                        kotlin.math.abs(wA.x - bounds.maxX) < 0.08f && kotlin.math.abs(wB.x - bounds.maxX) < 0.08f ||
                        kotlin.math.abs(wA.y - bounds.minY) < 0.08f && kotlin.math.abs(wB.y - bounds.minY) < 0.08f ||
                        kotlin.math.abs(wA.y - bounds.maxY) < 0.08f && kotlin.math.abs(wB.y - bounds.maxY) < 0.08f
                    if (!isOuterWall) continue

                    val mx = (a.x + b.x) * 0.5f
                    val my = (a.y + b.y) * 0.5f
                    val candidate = Offset(mx, my)
                    if (drawnDimCenters.any { (it - candidate).getDistance() < 78f }) continue
                    drawnDimCenters.add(candidate)

                    val label = RoomGeometryEngine.formatLength(metrics.wallLengths[i], unitSystem)
                    val textW = dimPaint.measureText(label)
                    val padH = 11f
                    val rectH = 32f
                    val left = mx - textW * 0.5f - padH
                    val top = my - rectH * 0.5f
                    val right = mx + textW * 0.5f + padH
                    val bottom = my + rectH * 0.5f
                    native.drawRoundRect(left, top, right, bottom, 16f, 16f, dimBgPaint)
                    native.drawRoundRect(left, top, right, bottom, 16f, 16f, dimBorderPaint)
                    native.drawText(label, mx, my + 8f, dimPaint)
                }

                // Auto-fit room title to stay crisply inside every room
                val maxTitleW = (roomPxW * 0.78f).coerceAtLeast(70f)
                roomTitlePaint.textSize = 28f
                val measured = roomTitlePaint.measureText(room.name)
                if (measured > maxTitleW) {
                    roomTitlePaint.textSize = (28f * (maxTitleW / measured)).coerceIn(16f, 28f)
                }
                roomAreaPaint.textSize = (roomTitlePaint.textSize * 0.86f).coerceIn(15f, 24f)

                native.drawText(room.name, centroid.x, centroid.y - 4f, roomTitlePaint)
                roomAreaPaint.color = (room.category.accentColorHex or 0xFF000000).toInt()
                native.drawText(
                    RoomGeometryEngine.formatArea(metrics.floorAreaSqm, unitSystem),
                    centroid.x,
                    centroid.y + roomAreaPaint.textSize + 4f,
                    roomAreaPaint
                )
            }
        }
    }
}

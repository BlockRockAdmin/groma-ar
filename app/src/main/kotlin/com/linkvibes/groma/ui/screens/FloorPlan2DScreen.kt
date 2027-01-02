package com.linkvibes.groma.ui.screens

import android.graphics.Paint
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.CenterFocusWeak
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoorFront
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.GridOn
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Bounds2D
import com.linkvibes.groma.domain.model.FurnitureItem
import com.linkvibes.groma.domain.model.FurnitureType
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.UnitSystem
import com.linkvibes.groma.ui.components.FromPlanCornerColor
import com.linkvibes.groma.ui.components.SpatialSegmentedControl
import com.linkvibes.groma.ui.components.rememberSpringEntranceProgress
import com.linkvibes.groma.ui.components.springBounce
import com.linkvibes.groma.ui.theme.SpatialColors
import com.linkvibes.groma.ui.viewmodel.RoomScanUiState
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
    onBeginRoomEdit: (String) -> Unit,
    onMoveRoomCorner: (String, Int, Point2D, Boolean) -> Boolean,
    onMoveRoomWallParallel: (RoomModel, Int, Point2D, Boolean) -> Boolean,
    onRemoveRoomCorner: (String, Int) -> Unit,
    onInsertCornerOnWall: (String, Int) -> Unit,
    onSquareUpRoom: (String) -> Unit,
    onUndoRoomEdit: (String) -> Unit,
    onAddOpening: (String, Int, OpeningType) -> Unit,
    onOpenExport: () -> Unit
) {
    val palette = SpatialColors.current
    val haptics = LocalHapticFeedback.current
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
    var editCornersMode by remember(state.selectedRoomId) { mutableStateOf(false) }
    var snapCornersOnDrag by remember { mutableStateOf(true) }
    var selectedCornerIdx by remember(state.selectedRoomId) { mutableIntStateOf(0) }
    var draggingCornerIdx by remember { mutableIntStateOf(-1) }
    var draggingWallIdx by remember { mutableIntStateOf(-1) }
    var frozenDragBounds by remember { mutableStateOf<Bounds2D?>(null) }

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
    val latestRooms by rememberUpdatedState(roomsToShow)
    val latestSelectedRoom by rememberUpdatedState(state.selectedRoom)
    val latestZoom by rememberUpdatedState(smoothZoom)
    val latestPan by rememberUpdatedState(Offset(smoothPanX, smoothPanY))
    val latestSnapOnDrag by rememberUpdatedState(snapCornersOnDrag)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg)
            .navigationBarsPadding()
            .padding(bottom = 94.dp)
    ) {
        // Top Bar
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
                    val whole = idx == 0
                    if (whole) editCornersMode = false
                    onSetWholeHouse(whole)
                    targetZoom = 1f
                    targetPanX = 0f
                    targetPanY = 0f
                },
                modifier = Modifier.weight(1f)
            )

            Spacer(Modifier.width(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                if (state.selectedRoom != null) {
                    Surface(
                        modifier = Modifier.springBounce(onClick = {
                            val next = !editCornersMode
                            editCornersMode = next
                            if (next && state.showWholeHouseIn2D) {
                                onSetWholeHouse(false)
                                targetZoom = 1f
                                targetPanX = 0f
                                targetPanY = 0f
                            }
                        }),
                        shape = RoundedCornerShape(999.dp),
                        color = if (editCornersMode) palette.spatialBlue else palette.surfacePure,
                        shadowElevation = 2.dp,
                        border = BorderStroke(0.6.dp, if (editCornersMode) palette.spatialBlue else palette.hairline)
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                if (editCornersMode) Icons.Outlined.Check else Icons.Outlined.Edit,
                                contentDescription = "Modifica planimetria",
                                tint = if (editCornersMode) palette.onPrimaryAccent else palette.inkPrimary,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = if (editCornersMode) "Fine" else "Modifica",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (editCornersMode) palette.onPrimaryAccent else palette.inkPrimary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                }
                Surface(
                    modifier = Modifier.springBounce(onClick = { targetZoom = 1f; targetPanX = 0f; targetPanY = 0f }),
                    shape = CircleShape,
                    color = palette.surfacePure,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.6.dp, palette.hairline)
                ) {
                    Icon(
                        Icons.Outlined.CenterFocusWeak,
                        contentDescription = "Centra",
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
                        contentDescription = "Esporta SVG",
                        tint = palette.spatialBlue,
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
                        color = if (selected) accent else palette.surfacePure,
                        shadowElevation = if (selected) 3.dp else 1.dp,
                        border = if (!selected && palette.isDark) BorderStroke(0.6.dp, palette.hairline) else null
                    ) {
                        Text(
                            text = room.name,
                            style = MaterialTheme.typography.labelSmall,
                            color = if (selected) Color.White else palette.inkSecondary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // Architectural Studio Blueprint Paper Canvas
        Surface(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .shadow(8.dp, RoundedCornerShape(24.dp), ambientColor = palette.shadowTint, spotColor = palette.shadowTint),
            shape = RoundedCornerShape(24.dp),
            color = palette.blueprintPaper,
            border = if (palette.isDark) BorderStroke(0.8.dp, palette.hairline) else null
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clip(RoundedCornerShape(24.dp))
                    .pointerInput(editCornersMode) {
                        if (editCornersMode) {
                            var activeDragScale = 1f
                            var activeDragWorld = Point2D(0f, 0f)
                            var dragStartRoom: RoomModel? = null
                            var cumulativeWallDelta = Point2D(0f, 0f)
                            var lastValidWallDelta = Point2D(0f, 0f)
                            var hasPushedUndoSnapshot = false
                            detectDragGestures(
                                onDragStart = { startOffset ->
                                    hasPushedUndoSnapshot = false
                                    dragStartRoom = null
                                    cumulativeWallDelta = Point2D(0f, 0f)
                                    lastValidWallDelta = Point2D(0f, 0f)
                                    val room = latestSelectedRoom ?: return@detectDragGestures
                                    val currentRooms = latestRooms
                                    if (currentRooms.isEmpty()) return@detectDragGestures
                                    val bounds = RoomGeometryEngine.computeHouseBounds(currentRooms)
                                    val marginPx = 76f
                                    val baseScale = minOf(
                                        (size.width - marginPx * 2) / bounds.width,
                                        (size.height - marginPx * 2) / bounds.height
                                    ).coerceAtLeast(18f)
                                    val scale = baseScale * latestZoom
                                    val ox = size.width * 0.5f - bounds.centerX * scale + latestPan.x
                                    val oy = size.height * 0.5f - bounds.centerY * scale + latestPan.y

                                    val wc = RoomGeometryEngine.worldCorners(room)
                                    var bestCornerIdx = -1
                                    var bestCornerDist = 64f // generous touch radius for corners
                                    wc.forEachIndexed { idx, pt ->
                                        val px = Offset(ox + pt.x * scale, oy + pt.y * scale)
                                        val d = (px - startOffset).getDistance()
                                        if (d < bestCornerDist) {
                                            bestCornerDist = d
                                            bestCornerIdx = idx
                                        }
                                    }
                                    if (bestCornerIdx >= 0) {
                                        draggingCornerIdx = bestCornerIdx
                                        draggingWallIdx = -1
                                        selectedCornerIdx = bestCornerIdx
                                        frozenDragBounds = bounds
                                        activeDragScale = scale
                                        activeDragWorld = wc[bestCornerIdx]
                                        haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                    } else {
                                        // Otherwise check if user grabbed a wall segment for parallel dragging
                                        var bestWallIdx = -1
                                        var bestWallDist = 44f
                                        for (i in wc.indices) {
                                            val pA = Offset(ox + wc[i].x * scale, oy + wc[i].y * scale)
                                            val pB = Offset(
                                                ox + wc[(i + 1) % wc.size].x * scale,
                                                oy + wc[(i + 1) % wc.size].y * scale
                                            )
                                            val d = distancePointToSegmentPx(startOffset, pA, pB)
                                            if (d < bestWallDist) {
                                                bestWallDist = d
                                                bestWallIdx = i
                                            }
                                        }
                                        if (bestWallIdx >= 0) {
                                            draggingCornerIdx = -1
                                            draggingWallIdx = bestWallIdx
                                            selectedWallIdx = bestWallIdx
                                            dragStartRoom = room
                                            frozenDragBounds = bounds
                                            activeDragScale = scale
                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                        } else {
                                            draggingCornerIdx = -1
                                            draggingWallIdx = -1
                                            frozenDragBounds = null
                                        }
                                    }
                                },
                                onDrag = { change, dragAmount ->
                                    val cIdx = draggingCornerIdx
                                    val wIdx = draggingWallIdx
                                    val room = latestSelectedRoom
                                    if (cIdx >= 0 && room != null) {
                                        change.consume()
                                        if (!hasPushedUndoSnapshot) {
                                            onBeginRoomEdit(room.id)
                                            hasPushedUndoSnapshot = true
                                        }
                                        val nextWorld = Point2D(
                                            activeDragWorld.x + dragAmount.x / activeDragScale,
                                            activeDragWorld.y + dragAmount.y / activeDragScale
                                        )
                                        if (onMoveRoomCorner(room.id, cIdx, nextWorld, latestSnapOnDrag)) {
                                            activeDragWorld = nextWorld
                                        }
                                    } else if (wIdx >= 0 && dragStartRoom != null) {
                                        val baseRoom = dragStartRoom!!
                                        change.consume()
                                        if (!hasPushedUndoSnapshot) {
                                            onBeginRoomEdit(baseRoom.id)
                                            hasPushedUndoSnapshot = true
                                        }
                                        cumulativeWallDelta = Point2D(
                                            cumulativeWallDelta.x + dragAmount.x / activeDragScale,
                                            cumulativeWallDelta.y + dragAmount.y / activeDragScale
                                        )
                                        // Apply TOTAL delta to initial room without cm rounding during drag
                                        if (onMoveRoomWallParallel(baseRoom, wIdx, cumulativeWallDelta, false)) {
                                            lastValidWallDelta = cumulativeWallDelta
                                        }
                                    } else {
                                        targetPanX += dragAmount.x
                                        targetPanY += dragAmount.y
                                    }
                                },
                                onDragEnd = {
                                    val wIdx = draggingWallIdx
                                    val base = dragStartRoom
                                    if (wIdx >= 0 && base != null && (lastValidWallDelta.x != 0f || lastValidWallDelta.y != 0f)) {
                                        // Round to centimeters & persist ONCE when drag ends
                                        if (!onMoveRoomWallParallel(base, wIdx, lastValidWallDelta, true)) {
                                            onMoveRoomWallParallel(
                                                base,
                                                wIdx,
                                                Point2D(lastValidWallDelta.x * 0.98f, lastValidWallDelta.y * 0.98f),
                                                true
                                            )
                                        }
                                    }
                                    draggingCornerIdx = -1
                                    draggingWallIdx = -1
                                    dragStartRoom = null
                                    cumulativeWallDelta = Point2D(0f, 0f)
                                    lastValidWallDelta = Point2D(0f, 0f)
                                    frozenDragBounds = null
                                    hasPushedUndoSnapshot = false
                                },
                                onDragCancel = {
                                    val wIdx = draggingWallIdx
                                    val base = dragStartRoom
                                    if (wIdx >= 0 && base != null && (lastValidWallDelta.x != 0f || lastValidWallDelta.y != 0f)) {
                                        onMoveRoomWallParallel(base, wIdx, lastValidWallDelta, true)
                                    }
                                    draggingCornerIdx = -1
                                    draggingWallIdx = -1
                                    dragStartRoom = null
                                    cumulativeWallDelta = Point2D(0f, 0f)
                                    lastValidWallDelta = Point2D(0f, 0f)
                                    frozenDragBounds = null
                                    hasPushedUndoSnapshot = false
                                }
                            )
                        } else {
                            detectTransformGestures { _, gesturePan, gestureZoom, _ ->
                                targetZoom = (targetZoom * gestureZoom).coerceIn(0.6f, 4.5f)
                                targetPanX += gesturePan.x
                                targetPanY += gesturePan.y
                            }
                        }
                    }
            ) {
                ArchitecturalPaperCanvas(
                    rooms = roomsToShow,
                    highlightedRoomId = state.selectedRoom?.id,
                    highlightedWallIndex = when {
                        state.showWholeHouseIn2D -> -1
                        editCornersMode -> draggingWallIdx
                        else -> selectedWallIdx
                    },
                    editCornersMode = editCornersMode && !state.showWholeHouseIn2D,
                    selectedCornerIndex = selectedCornerIdx,
                    draggingCornerIndex = draggingCornerIdx,
                    draggingWallIndex = draggingWallIdx,
                    frozenBounds = frozenDragBounds,
                    unitSystem = state.unitSystem,
                    zoom = smoothZoom * (0.90f + revealScale * 0.10f),
                    pan = Offset(smoothPanX, smoothPanY),
                    modifier = Modifier.fillMaxSize()
                )

                // Architectural North Compass Medallion (Top-Left)
                NorthCompassBadge(
                    modifier = Modifier.align(Alignment.TopStart).padding(12.dp)
                )

                // Architectural Legend Pill (Top-Right)
                Surface(
                    modifier = Modifier.align(Alignment.TopEnd).padding(12.dp),
                    shape = RoundedCornerShape(999.dp),
                    color = palette.dockGlassBg,
                    shadowElevation = 2.dp,
                    border = BorderStroke(0.6.dp, palette.hairline)
                ) {
                    val hasFromPlanCorners = roomsToShow.any { it.fromPlanCornerIndices.isNotEmpty() }
                    Row(
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        LegendDot("Porta", palette.warmOak)
                        LegendDot("Finestra", palette.spatialBlueSoft)
                        LegendDot("Arco", palette.sageGreen)
                        if (hasFromPlanCorners) {
                            LegendDot("Da pianta", FromPlanCornerColor)
                        }
                    }
                }
            }
        }

        // Bottom Card: Interactive Plan Editor (Modifica) OR Wall Precision Calibration
        val activeRoom = state.selectedRoom
        if (activeRoom != null && activeRoom.corners.size >= 3 && editCornersMode) {
            val metrics = remember(activeRoom) { RoomGeometryEngine.computeRoomMetrics(activeRoom) }
            val safeCornerIdx = selectedCornerIdx.coerceIn(0, activeRoom.corners.lastIndex)
            val canUndo = state.canUndoRoomEdit(activeRoom.id)

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .shadow(6.dp, RoundedCornerShape(22.dp), ambientColor = palette.shadowTint, spotColor = palette.shadowTint),
                shape = RoundedCornerShape(22.dp),
                color = palette.surfacePure,
                border = BorderStroke(1.dp, palette.spatialBlue.copy(alpha = 0.45f))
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
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Modifica · ${RoomGeometryEngine.formatArea(metrics.floorAreaSqm, state.unitSystem)}",
                                style = MaterialTheme.typography.titleSmall,
                                color = palette.inkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(
                                text = "Trascina una parete (resta parallela) o un angolo",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.inkSecondary
                            )
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                modifier = Modifier.then(
                                    if (canUndo) Modifier.springBounce(onClick = { onUndoRoomEdit(activeRoom.id) }) else Modifier
                                ),
                                shape = RoundedCornerShape(999.dp),
                                color = if (canUndo) palette.canvasBg else palette.canvasBg.copy(alpha = 0.5f),
                                border = BorderStroke(0.8.dp, if (canUndo) palette.inkSecondary.copy(alpha = 0.4f) else palette.hairline)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Outlined.Undo,
                                        contentDescription = "Annulla",
                                        tint = if (canUndo) palette.inkPrimary else palette.inkSecondary.copy(alpha = 0.35f),
                                        modifier = Modifier.size(14.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = "Annulla",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (canUndo) palette.inkPrimary else palette.inkSecondary.copy(alpha = 0.35f),
                                        fontWeight = FontWeight.SemiBold
                                    )
                                }
                            }
                            Surface(
                                modifier = Modifier.springBounce(onClick = { snapCornersOnDrag = !snapCornersOnDrag }),
                                shape = RoundedCornerShape(999.dp),
                                color = if (snapCornersOnDrag) palette.surfaceTinted else palette.canvasBg,
                                border = BorderStroke(0.8.dp, if (snapCornersOnDrag) palette.spatialBlue else palette.hairline)
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 5.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.GridOn,
                                        contentDescription = null,
                                        tint = if (snapCornersOnDrag) palette.spatialBlue else palette.inkSecondary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Spacer(Modifier.width(3.dp))
                                    Text(
                                        text = "90°",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (snapCornersOnDrag) palette.spatialBlue else palette.inkSecondary
                                    )
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        activeRoom.corners.indices.forEach { idx ->
                            val isSel = idx == safeCornerIdx
                            val isFromPlan = idx in activeRoom.fromPlanCornerIndices
                            Surface(
                                modifier = Modifier.springBounce(onClick = { selectedCornerIdx = idx }),
                                shape = RoundedCornerShape(999.dp),
                                color = when {
                                    isSel -> palette.spatialBlue
                                    isFromPlan -> FromPlanCornerColor.copy(alpha = 0.16f)
                                    else -> palette.canvasBg
                                },
                                border = if (isFromPlan && !isSel) BorderStroke(0.9.dp, FromPlanCornerColor) else null
                            ) {
                                Text(
                                    text = if (isFromPlan) "A${idx + 1} · P" else "A${idx + 1}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = when {
                                        isSel -> palette.onPrimaryAccent
                                        isFromPlan -> FromPlanCornerColor
                                        else -> palette.inkSecondary
                                    },
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            modifier = Modifier.weight(1.25f).springBounce(onClick = { onSquareUpRoom(activeRoom.id) }),
                            shape = RoundedCornerShape(14.dp),
                            color = palette.surfaceTinted
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.AutoFixHigh, contentDescription = null, tint = palette.spatialBlue, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Raddrizza a 90°", style = MaterialTheme.typography.labelSmall, color = palette.spatialBlue, fontWeight = FontWeight.Bold, maxLines = 1)
                            }
                        }
                        Surface(
                            modifier = Modifier.weight(0.95f).springBounce(onClick = { onInsertCornerOnWall(activeRoom.id, safeCornerIdx) }),
                            shape = RoundedCornerShape(14.dp),
                            color = palette.canvasBg
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 9.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = null, tint = palette.inkPrimary, modifier = Modifier.size(15.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Angolo", style = MaterialTheme.typography.labelSmall, color = palette.inkPrimary, fontWeight = FontWeight.SemiBold, maxLines = 1)
                            }
                        }
                        Surface(
                            modifier = Modifier
                                .then(
                                    if (activeRoom.corners.size > 3) {
                                        Modifier.springBounce(onClick = {
                                            onRemoveRoomCorner(activeRoom.id, safeCornerIdx)
                                            selectedCornerIdx = (safeCornerIdx - 1).coerceAtLeast(0)
                                        })
                                    } else {
                                        Modifier
                                    }
                                ),
                            shape = RoundedCornerShape(14.dp),
                            color = if (activeRoom.corners.size > 3) Color(0xFFEF4444).copy(alpha = 0.14f) else palette.canvasBg
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 9.dp),
                                horizontalArrangement = Arrangement.Center,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.DeleteOutline,
                                    contentDescription = "Elimina angolo",
                                    tint = if (activeRoom.corners.size > 3) Color(0xFFEF4444) else palette.inkSecondary.copy(alpha = 0.4f),
                                    modifier = Modifier.size(16.dp)
                                )
                            }
                        }
                    }
                }
            }
        } else if (activeRoom != null && activeRoom.corners.size >= 3) {
            val metrics = remember(activeRoom) { RoomGeometryEngine.computeRoomMetrics(activeRoom) }
            val safeWallIdx = selectedWallIdx.coerceIn(0, metrics.wallLengths.lastIndex.coerceAtLeast(0))
            val currentLen = metrics.wallLengths.getOrElse(safeWallIdx) { 3.0f }
            val canUndo = state.canUndoRoomEdit(activeRoom.id)

            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 10.dp)
                    .shadow(6.dp, RoundedCornerShape(22.dp), ambientColor = palette.shadowTint, spotColor = palette.shadowTint),
                shape = RoundedCornerShape(22.dp),
                color = palette.surfacePure,
                border = if (palette.isDark) BorderStroke(0.6.dp, palette.hairline) else null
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
                            color = palette.inkPrimary
                        )
                        if (canUndo) {
                            Surface(
                                modifier = Modifier.springBounce(onClick = { onUndoRoomEdit(activeRoom.id) }),
                                shape = RoundedCornerShape(999.dp),
                                color = palette.canvasBg
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(Icons.AutoMirrored.Outlined.Undo, contentDescription = "Annulla", tint = palette.inkPrimary, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text("Annulla", style = MaterialTheme.typography.labelSmall, color = palette.inkPrimary)
                                }
                            }
                        } else {
                            Text(
                                text = "Calibrazione",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.spatialBlue
                            )
                        }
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
                                color = if (isSel) palette.surfaceTinted else palette.canvasBg,
                                border = if (isSel) BorderStroke(1.dp, palette.spatialBlue.copy(alpha = 0.45f)) else null
                            ) {
                                Text(
                                    text = "P${idx + 1} · ${RoomGeometryEngine.formatLength(len, state.unitSystem)}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (isSel) palette.spatialBlue else palette.inkSecondary,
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
                                color = palette.canvasBg
                            ) {
                                Icon(Icons.Outlined.Remove, contentDescription = "-10cm", tint = palette.inkPrimary, modifier = Modifier.padding(7.dp).size(17.dp))
                            }
                            Text(
                                text = "  ${RoomGeometryEngine.formatLength(currentLen, state.unitSystem)}  ",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.inkPrimary,
                                fontWeight = FontWeight.Bold
                            )
                            Surface(
                                modifier = Modifier.springBounce(onClick = { onUpdateWallLength(activeRoom.id, safeWallIdx, currentLen + 0.10f) }),
                                shape = CircleShape,
                                color = palette.canvasBg
                            ) {
                                Icon(Icons.Outlined.Add, contentDescription = "+10cm", tint = palette.inkPrimary, modifier = Modifier.padding(7.dp).size(17.dp))
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Surface(
                                modifier = Modifier.springBounce(onClick = { onAddOpening(activeRoom.id, safeWallIdx, OpeningType.DOOR) }),
                                shape = RoundedCornerShape(999.dp),
                                color = palette.warmOak.copy(alpha = if (palette.isDark) 0.18f else 0.12f)
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.DoorFront, contentDescription = null, tint = palette.warmOak, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("Porta", style = MaterialTheme.typography.labelSmall, color = palette.warmOak)
                                }
                            }
                            Surface(
                                modifier = Modifier.springBounce(onClick = { onAddOpening(activeRoom.id, safeWallIdx, OpeningType.WINDOW) }),
                                shape = RoundedCornerShape(999.dp),
                                color = palette.spatialBlueSoft.copy(alpha = if (palette.isDark) 0.18f else 0.12f)
                            ) {
                                Row(modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Outlined.Window, contentDescription = null, tint = palette.spatialBlueSoft, modifier = Modifier.size(14.dp))
                                    Spacer(Modifier.width(3.dp))
                                    Text("Finestra", style = MaterialTheme.typography.labelSmall, color = palette.spatialBlueSoft)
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
private fun NorthCompassBadge(modifier: Modifier = Modifier) {
    val palette = SpatialColors.current
    Surface(
        modifier = modifier.size(34.dp),
        shape = CircleShape,
        color = palette.dockGlassBg,
        shadowElevation = 2.dp,
        border = BorderStroke(0.6.dp, palette.hairline)
    ) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(modifier = Modifier.fillMaxSize().padding(5.dp)) {
                val cx = size.width * 0.5f
                val arrow = Path().apply {
                    moveTo(cx, 2f)
                    lineTo(cx + 5f, size.height * 0.48f)
                    lineTo(cx, size.height * 0.36f)
                    lineTo(cx - 5f, size.height * 0.48f)
                    close()
                }
                drawPath(arrow, color = palette.spatialBlue)
            }
            Text(
                text = "N",
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkSecondary,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 2.dp)
            )
        }
    }
}

@Composable
private fun LegendDot(label: String, color: Color) {
    val palette = SpatialColors.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(modifier = Modifier.size(8.dp).clip(CircleShape).background(color))
        Spacer(Modifier.width(4.dp))
        Text(label, style = MaterialTheme.typography.labelSmall, color = palette.inkSecondary)
    }
}

@Composable
private fun ArchitecturalPaperCanvas(
    rooms: List<RoomModel>,
    highlightedRoomId: String?,
    highlightedWallIndex: Int,
    editCornersMode: Boolean,
    selectedCornerIndex: Int,
    draggingCornerIndex: Int,
    draggingWallIndex: Int,
    frozenBounds: Bounds2D?,
    unitSystem: UnitSystem,
    zoom: Float,
    pan: Offset,
    modifier: Modifier = Modifier
) {
    val palette = SpatialColors.current
    val dimBgColor = palette.dockGlassBg.toArgb()
    val dimBorderColor = palette.hairline.toArgb()
    val inkColor = palette.inkPrimary.toArgb()
    val secColor = palette.inkSecondary.toArgb()

    val dimBgPaint = remember(dimBgColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dimBgColor
            style = Paint.Style.FILL
            setShadowLayer(6f, 0f, 2f, android.graphics.Color.parseColor("#18000000"))
        }
    }
    val dimBorderPaint = remember(dimBorderColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = dimBorderColor
            style = Paint.Style.STROKE
            strokeWidth = 1.5f
        }
    }
    val dimPaint = remember(inkColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = 24f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val roomTitlePaint = remember(inkColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = inkColor
            textSize = 28f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val roomAreaPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 24f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val scaleLabelPaint = remember(secColor) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = secColor
            textSize = 21f
            isFakeBoldText = true
            textAlign = Paint.Align.LEFT
        }
    }

    Canvas(modifier = modifier) {
        if (rooms.isEmpty()) return@Canvas
        val bounds = frozenBounds ?: RoomGeometryEngine.computeHouseBounds(rooms)
        val marginPx = 76f
        val baseScale = minOf(
            (size.width - marginPx * 2) / bounds.width,
            (size.height - marginPx * 2) / bounds.height
        ).coerceAtLeast(18f)
        val scale = baseScale * zoom
        val originX = size.width * 0.5f - bounds.centerX * scale + pan.x
        val originY = size.height * 0.5f - bounds.centerY * scale + pan.y

        fun worldToPx(p: Point2D) = Offset(originX + p.x * scale, originY + p.y * scale)

        // Architectural Drafting Grid
        val startX = floor(((-originX) / scale).toDouble()).toInt() - 1
        val endX = floor(((size.width - originX) / scale).toDouble()).toInt() + 1
        val startY = floor(((-originY) / scale).toDouble()).toInt() - 1
        val endY = floor(((size.height - originY) / scale).toDouble()).toInt() + 1

        for (gx in startX..endX) {
            val x = originX + gx * scale
            drawLine(
                color = if (gx % 5 == 0) palette.blueprintGridMajor else palette.blueprintGridMinor,
                start = Offset(x, 0f),
                end = Offset(x, size.height),
                strokeWidth = if (gx % 5 == 0) 1.4f else 0.8f
            )
        }
        for (gy in startY..endY) {
            val y = originY + gy * scale
            drawLine(
                color = if (gy % 5 == 0) palette.blueprintGridMajor else palette.blueprintGridMinor,
                start = Offset(0f, y),
                end = Offset(size.width, y),
                strokeWidth = if (gy % 5 == 0) 1.4f else 0.8f
            )
        }

        val furnitureFill = if (palette.isDark) Color(0xFF2B2F3B) else Color(0xFFF0F1F5)
        val furnitureStroke = if (palette.isDark) Color(0xFF565D70) else Color(0xFFAEB4C0)

        // PASS 1: Room floors, True CAD Furniture Symbols, Thick Walls, Openings, Vertices
        for (room in rooms) {
            val wc = RoomGeometryEngine.worldCorners(room)
            if (wc.size < 3) continue
            val isHighlighted = room.id == highlightedRoomId
            val accent = Color(room.category.accentColorHex)

            val polyPath = Path()
            wc.forEachIndexed { idx, p ->
                val pt = worldToPx(p)
                if (idx == 0) polyPath.moveTo(pt.x, pt.y) else polyPath.lineTo(pt.x, pt.y)
            }
            polyPath.close()
            drawPath(polyPath, color = accent.copy(alpha = if (isHighlighted) 0.13f else 0.07f))

            // Detailed Architectural CAD Furniture Symbols
            for (item in room.furniture) {
                drawCadFurnitureSymbol(
                    item = item,
                    roomOffsetX = room.offsetX,
                    roomOffsetY = room.offsetY,
                    scale = scale,
                    worldToPx = ::worldToPx,
                    fill = furnitureFill,
                    stroke = furnitureStroke,
                    accent = accent
                )
            }

            // Crisp Thick Architectural Walls (highlights dragged wall in emerald during parallel move!)
            for (i in wc.indices) {
                val pA = worldToPx(wc[i])
                val pB = worldToPx(wc[(i + 1) % wc.size])
                val isDraggingThisWall = editCornersMode && isHighlighted && i == draggingWallIndex
                val wallHighlight = isHighlighted && i == highlightedWallIndex
                val wallColor = when {
                    isDraggingThisWall -> Color(0xFF22C55E)
                    wallHighlight -> palette.spatialBlue
                    else -> palette.blueprintWall
                }
                if (isDraggingThisWall) {
                    drawLine(
                        color = Color(0xFF22C55E).copy(alpha = 0.25f),
                        start = pA,
                        end = pB,
                        strokeWidth = 22f,
                        cap = StrokeCap.Round
                    )
                }
                drawLine(
                    color = wallColor,
                    start = pA,
                    end = pB,
                    strokeWidth = when {
                        isDraggingThisWall -> 13f
                        wallHighlight -> 11.5f
                        else -> 8.5f
                    },
                    cap = StrokeCap.Round
                )
            }

            // Openings: Warm Oak Doors with Swing Arcs, Sky Blue Windows, Sage Archways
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
                        drawLine(palette.blueprintPaper, oStart, oEnd, strokeWidth = 10f)
                        val r = (oEnd - oStart).getDistance()
                        val wallAngleDeg = (atan2((oEnd.y - oStart.y).toDouble(), (oEnd.x - oStart.x).toDouble()) * 180.0 / PI).toFloat()
                        val perpRad = (wallAngleDeg + 90f) * PI / 180.0
                        val leafEnd = Offset(oStart.x + r * cos(perpRad).toFloat(), oStart.y + r * sin(perpRad).toFloat())
                        drawLine(palette.warmOak, oStart, leafEnd, strokeWidth = 3.5f, cap = StrokeCap.Round)
                        drawArc(
                            color = palette.warmOak.copy(alpha = 0.65f),
                            startAngle = wallAngleDeg,
                            sweepAngle = 90f,
                            useCenter = false,
                            topLeft = Offset(oStart.x - r, oStart.y - r),
                            size = Size(r * 2f, r * 2f),
                            style = Stroke(width = 2.1f)
                        )
                    }
                    OpeningType.WINDOW -> {
                        drawLine(palette.blueprintPaper, oStart, oEnd, strokeWidth = 10.5f)
                        drawLine(palette.spatialBlueSoft, oStart, oEnd, strokeWidth = 7.5f, cap = StrokeCap.Butt)
                        drawLine(palette.blueprintPaper, oStart, oEnd, strokeWidth = 2.5f)
                    }
                    OpeningType.ARCHWAY -> {
                        drawLine(palette.blueprintPaper, oStart, oEnd, strokeWidth = 10f)
                        drawLine(palette.sageGreen, oStart, oEnd, strokeWidth = 2.8f)
                    }
                }
            }

            // Corner Vertex Dots (enlarged interactive drag handles in editCornersMode!)
            if (editCornersMode && isHighlighted) {
                val dragIdx = draggingCornerIndex.takeIf { it in wc.indices }
                if (dragIdx != null) {
                    val prevPt = worldToPx(wc[(dragIdx - 1 + wc.size) % wc.size])
                    val nextPt = worldToPx(wc[(dragIdx + 1) % wc.size])
                    val guideColor = Color(0xFF22C55E).copy(alpha = 0.55f)
                    val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 8f))
                    // 90° alignment crosshairs from both adjacent corners
                    drawLine(guideColor, Offset(prevPt.x, 0f), Offset(prevPt.x, size.height), strokeWidth = 2f, pathEffect = dash)
                    drawLine(guideColor, Offset(0f, prevPt.y), Offset(size.width, prevPt.y), strokeWidth = 2f, pathEffect = dash)
                    drawLine(guideColor, Offset(nextPt.x, 0f), Offset(nextPt.x, size.height), strokeWidth = 2f, pathEffect = dash)
                    drawLine(guideColor, Offset(0f, nextPt.y), Offset(size.width, nextPt.y), strokeWidth = 2f, pathEffect = dash)
                }
                wc.forEachIndexed { idx, pt ->
                    val p = worldToPx(pt)
                    val isDragging = idx == draggingCornerIndex
                    val isSelected = idx == selectedCornerIndex
                    val isFromPlan = idx in room.fromPlanCornerIndices
                    val handleColor = when {
                        isDragging -> Color(0xFF22C55E)
                        isSelected -> palette.spatialBlue
                        isFromPlan -> FromPlanCornerColor
                        else -> palette.blueprintWall
                    }
                    drawCircle(color = handleColor.copy(alpha = if (isDragging) 0.30f else 0.18f), radius = if (isDragging) 30f else 22f, center = p)
                    drawCircle(color = handleColor, radius = if (isDragging) 15f else 12f, center = p)
                    drawCircle(color = palette.blueprintPaper, radius = 5.5f, center = p)
                }
            } else {
                wc.forEachIndexed { idx, pt ->
                    val p = worldToPx(pt)
                    if (idx in room.fromPlanCornerIndices) {
                        // Distinct magenta marker for corners taken «da pianta» (Tappa B Point #7)
                        drawCircle(color = FromPlanCornerColor.copy(alpha = 0.24f), radius = 13f, center = p)
                        drawCircle(color = FromPlanCornerColor, radius = 7.2f, center = p)
                        drawCircle(color = palette.blueprintPaper, radius = 2.8f, center = p)
                    } else {
                        drawCircle(color = palette.blueprintPaper, radius = 5.5f, center = p)
                        drawCircle(color = palette.blueprintWall, radius = 3.2f, center = p)
                    }
                }
            }
        }

        // PASS 2: Dimension Pills, Room Titles, and Dynamic Metric Scale Bar ON TOP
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

                // Auto-fit Room Title cleanly inside room footprint
                val maxTitleW = (roomPxW * 0.78f).coerceAtLeast(70f)
                roomTitlePaint.textSize = 27f
                val measured = roomTitlePaint.measureText(room.name)
                if (measured > maxTitleW) {
                    roomTitlePaint.textSize = (27f * (maxTitleW / measured)).coerceIn(16f, 27f)
                }
                roomAreaPaint.textSize = (roomTitlePaint.textSize * 0.86f).coerceIn(15f, 23f)

                native.drawText(room.name, centroid.x, centroid.y - 4f, roomTitlePaint)
                roomAreaPaint.color = (room.category.accentColorHex or 0xFF000000).toInt()
                native.drawText(
                    RoomGeometryEngine.formatArea(metrics.floorAreaSqm, unitSystem),
                    centroid.x,
                    centroid.y + roomAreaPaint.textSize + 4f,
                    roomAreaPaint
                )
            }

            // Dynamic Live Architectural Scale Bar (bottom-left)
            val barMeters = if (scale > 130f) 1f else 2f
            val barPx = (barMeters * scale).coerceIn(64f, 190f)
            val bx = 28f
            val by = size.height - 26f
            native.drawText(
                if (unitSystem == UnitSystem.METRIC) "Scala ${barMeters.toInt()} m" else "Scale ${(barMeters * 3.28f).toInt()} ft",
                bx,
                by - 12f,
                scaleLabelPaint
            )
            // Alternating dark/light architectural scale segments drawn directly on Compose scope below
            drawLine(palette.inkPrimary, Offset(bx, by), Offset(bx + barPx, by), strokeWidth = 4f, cap = StrokeCap.Butt)
            drawLine(palette.inkPrimary, Offset(bx, by - 6f), Offset(bx, by + 6f), strokeWidth = 2.5f)
            drawLine(palette.inkPrimary, Offset(bx + barPx * 0.5f, by - 4f), Offset(bx + barPx * 0.5f, by + 4f), strokeWidth = 2f)
            drawLine(palette.inkPrimary, Offset(bx + barPx, by - 6f), Offset(bx + barPx, by + 6f), strokeWidth = 2.5f)
        }
    }
}

private fun DrawScope.drawCadFurnitureSymbol(
    item: FurnitureItem,
    roomOffsetX: Float,
    roomOffsetY: Float,
    scale: Float,
    worldToPx: (Point2D) -> Offset,
    fill: Color,
    stroke: Color,
    accent: Color
) {
    val cx = item.centerX + roomOffsetX
    val cy = item.centerY + roomOffsetY
    val hw = item.widthMeters * 0.5f
    val hd = item.depthMeters * 0.5f
    val tl = worldToPx(Point2D(cx - hw, cy - hd))
    val wPx = item.widthMeters * scale
    val hPx = item.depthMeters * scale
    val sz = Size(wPx, hPx)
    val cr = CornerRadius(6f, 6f)

    // Base furniture silhouette
    drawRoundRect(color = fill, topLeft = tl, size = sz, cornerRadius = cr)
    drawRoundRect(color = stroke, topLeft = tl, size = sz, cornerRadius = cr, style = Stroke(width = 1.6f))

    when (item.type) {
        FurnitureType.SOFA -> {
            // Backrest strip + armrests + 3 seat cushion dividers
            val backH = hPx * 0.26f
            val armW = wPx * 0.12f
            drawLine(stroke, Offset(tl.x + armW, tl.y + backH), Offset(tl.x + wPx - armW, tl.y + backH), 1.5f)
            drawLine(stroke, Offset(tl.x + armW, tl.y), Offset(tl.x + armW, tl.y + hPx), 1.5f)
            drawLine(stroke, Offset(tl.x + wPx - armW, tl.y), Offset(tl.x + wPx - armW, tl.y + hPx), 1.5f)
            val innerW = wPx - armW * 2
            drawLine(stroke.copy(alpha = 0.6f), Offset(tl.x + armW + innerW / 3f, tl.y + backH), Offset(tl.x + armW + innerW / 3f, tl.y + hPx), 1.2f)
            drawLine(stroke.copy(alpha = 0.6f), Offset(tl.x + armW + innerW * 2f / 3f, tl.y + backH), Offset(tl.x + armW + innerW * 2f / 3f, tl.y + hPx), 1.2f)
        }

        FurnitureType.BED -> {
            // Headboard line + 2 rounded pillows + duvet fold line
            val headH = hPx * 0.08f
            drawLine(stroke, Offset(tl.x, tl.y + headH), Offset(tl.x + wPx, tl.y + headH), 2.4f)
            val pW = wPx * 0.36f
            val pH = hPx * 0.20f
            val pY = tl.y + headH + hPx * 0.06f
            drawRoundRect(accent.copy(alpha = 0.18f), Offset(tl.x + wPx * 0.09f, pY), Size(pW, pH), CornerRadius(5f, 5f))
            drawRoundRect(stroke, Offset(tl.x + wPx * 0.09f, pY), Size(pW, pH), CornerRadius(5f, 5f), style = Stroke(1.3f))
            drawRoundRect(accent.copy(alpha = 0.18f), Offset(tl.x + wPx * 0.55f, pY), Size(pW, pH), CornerRadius(5f, 5f))
            drawRoundRect(stroke, Offset(tl.x + wPx * 0.55f, pY), Size(pW, pH), CornerRadius(5f, 5f), style = Stroke(1.3f))
            drawLine(stroke.copy(alpha = 0.7f), Offset(tl.x, tl.y + hPx * 0.44f), Offset(tl.x + wPx, tl.y + hPx * 0.44f), 1.5f)
        }

        FurnitureType.TABLE -> {
            // 4 architectural chairs tucked around tabletop
            val cw = (wPx * 0.24f).coerceIn(10f, 24f)
            val ch = 6f
            drawRoundRect(stroke.copy(alpha = 0.55f), Offset(tl.x + wPx * 0.18f, tl.y - ch - 2f), Size(cw, ch), CornerRadius(3f, 3f), style = Stroke(1.4f))
            drawRoundRect(stroke.copy(alpha = 0.55f), Offset(tl.x + wPx * 0.58f, tl.y - ch - 2f), Size(cw, ch), CornerRadius(3f, 3f), style = Stroke(1.4f))
            drawRoundRect(stroke.copy(alpha = 0.55f), Offset(tl.x + wPx * 0.18f, tl.y + hPx + 2f), Size(cw, ch), CornerRadius(3f, 3f), style = Stroke(1.4f))
            drawRoundRect(stroke.copy(alpha = 0.55f), Offset(tl.x + wPx * 0.58f, tl.y + hPx + 2f), Size(cw, ch), CornerRadius(3f, 3f), style = Stroke(1.4f))
        }

        FurnitureType.KITCHEN_COUNTER -> {
            // Sink basin + 4 induction stove burner rings
            val isVertical = hPx >= wPx
            if (isVertical) {
                val sinkTop = Offset(tl.x + wPx * 0.18f, tl.y + hPx * 0.12f)
                drawRoundRect(accent.copy(alpha = 0.16f), sinkTop, Size(wPx * 0.64f, hPx * 0.22f), CornerRadius(4f, 4f))
                drawRoundRect(stroke, sinkTop, Size(wPx * 0.64f, hPx * 0.22f), CornerRadius(4f, 4f), style = Stroke(1.3f))
                val r = (wPx * 0.14f).coerceIn(4f, 9f)
                val stoveCy = tl.y + hPx * 0.72f
                drawCircle(stroke, r, Offset(tl.x + wPx * 0.34f, stoveCy - r * 1.4f), style = Stroke(1.3f))
                drawCircle(stroke, r, Offset(tl.x + wPx * 0.66f, stoveCy - r * 1.4f), style = Stroke(1.3f))
                drawCircle(stroke, r, Offset(tl.x + wPx * 0.34f, stoveCy + r * 1.4f), style = Stroke(1.3f))
                drawCircle(stroke, r, Offset(tl.x + wPx * 0.66f, stoveCy + r * 1.4f), style = Stroke(1.3f))
            } else {
                val sinkTop = Offset(tl.x + wPx * 0.12f, tl.y + hPx * 0.18f)
                drawRoundRect(stroke, sinkTop, Size(wPx * 0.24f, hPx * 0.64f), CornerRadius(4f, 4f), style = Stroke(1.3f))
                val r = (hPx * 0.16f).coerceIn(4f, 9f)
                drawCircle(stroke, r, Offset(tl.x + wPx * 0.74f, tl.y + hPx * 0.36f), style = Stroke(1.3f))
                drawCircle(stroke, r, Offset(tl.x + wPx * 0.74f, tl.y + hPx * 0.66f), style = Stroke(1.3f))
            }
        }

        FurnitureType.DESK -> {
            // Slim display bar + ergonomic swivel chair circle
            drawLine(accent, Offset(tl.x + wPx * 0.26f, tl.y + hPx * 0.22f), Offset(tl.x + wPx * 0.74f, tl.y + hPx * 0.22f), 2.8f, cap = StrokeCap.Round)
            val chairR = (wPx * 0.14f).coerceIn(7f, 16f)
            drawCircle(stroke.copy(alpha = 0.65f), chairR, Offset(tl.x + wPx * 0.5f, tl.y + hPx + chairR * 0.7f), style = Stroke(1.4f))
        }

        FurnitureType.BATHTUB -> {
            // Rounded inner oval tub rim + drain dot
            val pad = (minOf(wPx, hPx) * 0.14f).coerceAtLeast(4f)
            drawRoundRect(
                color = accent.copy(alpha = 0.16f),
                topLeft = Offset(tl.x + pad, tl.y + pad),
                size = Size((wPx - pad * 2).coerceAtLeast(4f), (hPx - pad * 2).coerceAtLeast(4f)),
                cornerRadius = CornerRadius(14f, 14f)
            )
            drawRoundRect(
                color = stroke,
                topLeft = Offset(tl.x + pad, tl.y + pad),
                size = Size((wPx - pad * 2).coerceAtLeast(4f), (hPx - pad * 2).coerceAtLeast(4f)),
                cornerRadius = CornerRadius(14f, 14f),
                style = Stroke(1.4f)
            )
            drawCircle(stroke, 3f, Offset(tl.x + wPx * 0.24f, tl.y + hPx * 0.5f))
        }

        FurnitureType.WARDROBE -> {
            // Architectural closet diagonal cross-hatch
            drawLine(stroke.copy(alpha = 0.5f), tl, Offset(tl.x + wPx, tl.y + hPx), 1.2f)
            drawLine(stroke.copy(alpha = 0.5f), Offset(tl.x + wPx, tl.y), Offset(tl.x, tl.y + hPx), 1.2f)
        }
    }
}

private fun distancePointToSegmentPx(p: Offset, a: Offset, b: Offset): Float {
    val vx = b.x - a.x
    val vy = b.y - a.y
    val lenSq = vx * vx + vy * vy
    if (lenSq < 1e-4f) return (p - a).getDistance()
    val t = (((p.x - a.x) * vx + (p.y - a.y) * vy) / lenSq).coerceIn(0f, 1f)
    val proj = Offset(a.x + t * vx, a.y + t * vy)
    return (p - proj).getDistance()
}

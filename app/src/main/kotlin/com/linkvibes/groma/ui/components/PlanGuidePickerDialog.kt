package com.linkvibes.groma.ui.components

import android.graphics.Paint
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Explore
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.TableChart
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.linkvibes.groma.domain.geometry.PlanGuideAligner
import com.linkvibes.groma.domain.geometry.PlanWallComparisonRow
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.UnitSystem
import com.linkvibes.groma.ui.theme.SpatialColors
import com.linkvibes.groma.ui.viewmodel.PlanComparisonSummary
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

val FromPlanCornerColor = Color(0xFFD946EF)

/**
 * Computes corner badge labels for [PlanGuidePickerDialog]:
 * - Before first tap (`startIdx == null`): geometric indices `"1".."N"` (all unique).
 * - After first tap (`startIdx != null && secondIdx == null`): ONLY [startIdx] shows `"1"`,
 *   the two adjacent candidates show `"2?"`, and all other corners show `""` (never two `"1"`s!).
 * - After second tap (`startIdx != null && secondIdx != null`): exact traversal order `"1".."N"`.
 */
fun planPickerCornerLabels(
    totalCorners: Int,
    startIdx: Int?,
    secondIdx: Int?
): List<String> {
    if (totalCorners <= 0) return emptyList()
    if (startIdx == null || startIdx !in 0 until totalCorners) {
        return List(totalCorners) { "${it + 1}" }
    }
    val fwd = (startIdx + 1) % totalCorners
    val bwd = (startIdx - 1 + totalCorners) % totalCorners
    if (secondIdx == null || (secondIdx != fwd && secondIdx != bwd)) {
        return List(totalCorners) { idx ->
            when (idx) {
                startIdx -> "1"
                fwd, bwd -> "2?"
                else -> ""
            }
        }
    }
    val step = if (secondIdx == fwd) 1 else -1
    val order = IntArray(totalCorners)
    for (k in 0 until totalCorners) {
        val idx = ((startIdx + k * step) % totalCorners + totalCorners) % totalCorners
        order[idx] = k + 1
    }
    return List(totalCorners) { "${order[it]}" }
}

/**
 * Places a wall-length label center perpendicularly OFF the wall line (especially preventing
 * vertical wall lines from striking through centered text!). Chooses the outward normal away from
 * [polyCentroidPx], flipping inward if the outward position would clip the canvas margin.
 */
fun computeWallLabelCenterPx(
    pa: Point2D,
    pb: Point2D,
    polyCentroidPx: Point2D,
    canvasW: Float,
    canvasH: Float,
    offsetPx: Float = 24f,
    marginX: Float = 36f,
    marginY: Float = 18f
): Point2D {
    val mx = (pa.x + pb.x) * 0.5f
    val my = (pa.y + pb.y) * 0.5f
    val dx = pb.x - pa.x
    val dy = pb.y - pa.y
    val len = hypot(dx, dy)
    if (len < 1e-3f) return Point2D(mx, my)

    // Unit normal candidates perpendicular to the wall segment
    var nx = -dy / len
    var ny = dx / len
    // Pick the normal pointing AWAY from polygon centroid (outward)
    val toMidX = mx - polyCentroidPx.x
    val toMidY = my - polyCentroidPx.y
    if (nx * toMidX + ny * toMidY < 0f) {
        nx = -nx
        ny = -ny
    }

    // For near-vertical walls (|dx| < |dy|), give slightly extra horizontal clearance so the label text
    // width does not overlap the vertical line itself.
    val effectiveOffset = if (abs(dx) < abs(dy)) offsetPx + 14f else offsetPx
    val outX = mx + nx * effectiveOffset
    val outY = my + ny * effectiveOffset
    val inX = mx - nx * effectiveOffset
    val inY = my - ny * effectiveOffset

    val outFits = outX in marginX..(canvasW - marginX) && outY in marginY..(canvasH - marginY)
    val chosenX = if (outFits) outX else inX
    val chosenY = if (outFits) outY else inY
    return Point2D(
        x = chosenX.coerceIn(marginX, (canvasW - marginX).coerceAtLeast(marginX)),
        y = chosenY.coerceIn(marginY, (canvasH - marginY).coerceAtLeast(marginY))
    )
}

/**
 * Tappa B («Usa una pianta come guida»):
 * Lets the user pick ANY existing room in the project (even without a background image) and tap:
 * 1) the starting corner on the plan, then
 * 2) one of the two adjacent corners to specify the exact 1st wall and traversal direction
 *    (accepting BOTH directions; never guesses the wall from length).
 */
@Composable
fun PlanGuidePickerDialog(
    rooms: List<RoomModel>,
    unitSystem: UnitSystem,
    existingCornersCount: Int = 0,
    onDismiss: () -> Unit,
    onConfirm: (room: RoomModel, startIdx: Int, secondIdx: Int) -> Unit
) {
    val palette = SpatialColors.current
    val haptics = LocalHapticFeedback.current
    val validRooms = remember(rooms) { rooms.filter { it.corners.size >= 3 } }
    var selectedRoomId by remember(validRooms) { mutableStateOf(validRooms.firstOrNull()?.id) }
    val selectedRoom = validRooms.firstOrNull { it.id == selectedRoomId } ?: validRooms.firstOrNull()

    var startIdx by remember(selectedRoom?.id) { mutableStateOf<Int?>(null) }
    var secondIdx by remember(selectedRoom?.id) { mutableStateOf<Int?>(null) }
    var selectionHint by remember(selectedRoom?.id) { mutableStateOf<String?>(null) }

    val orderedPreview = remember(selectedRoom, startIdx, secondIdx) {
        if (selectedRoom != null && startIdx != null && secondIdx != null) {
            PlanGuideAligner.orderPlanCorners(selectedRoom.corners, startIdx!!, secondIdx!!)
        } else {
            null
        }
    }

    val numPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.WHITE
            textSize = 26f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val wallLenPaint = remember(palette.isDark) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (palette.isDark) android.graphics.Color.parseColor("#E2E8F0") else android.graphics.Color.parseColor("#1E293B")
            textSize = 23f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }
    val wallLenBgPaint = remember(palette.isDark) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (palette.isDark) android.graphics.Color.parseColor("#EE141822") else android.graphics.Color.parseColor("#F2FFFFFF")
            style = Paint.Style.FILL
        }
    }
    val wallLenBorderPaint = remember(palette.isDark) {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = if (palette.isDark) android.graphics.Color.parseColor("#5594A3B8") else android.graphics.Color.parseColor("#4464748B")
            style = Paint.Style.STROKE
            strokeWidth = 1.4f
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 20.dp),
            shape = RoundedCornerShape(26.dp),
            color = palette.surfacePure,
            shadowElevation = 12.dp,
            border = BorderStroke(0.8.dp, palette.hairline)
        ) {
            Column(
                modifier = Modifier
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Outlined.Explore,
                            contentDescription = null,
                            tint = FromPlanCornerColor,
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Usa una pianta come guida",
                            style = MaterialTheme.typography.titleMedium,
                            color = palette.inkPrimary,
                            fontWeight = FontWeight.Bold
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Chiudi", tint = palette.inkSecondary)
                    }
                }

                if (validRooms.isEmpty()) {
                    Text(
                        text = "Non c'è ancora nessuna stanza disegnata nel progetto corrente. Disegna prima una pianta in Disegno Manuale (anche senza foto) oppure carica un progetto esistente.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary
                    )
                    Button(
                        onClick = onDismiss,
                        modifier = Modifier.align(Alignment.End),
                        shape = RoundedCornerShape(999.dp)
                    ) {
                        Text("Chiudi")
                    }
                } else {
                    // Room selector chips (works for ANY saved room, with or without background image)
                    if (validRooms.size > 1) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            validRooms.forEach { room ->
                                val isSelected = room.id == selectedRoom?.id
                                Surface(
                                    modifier = Modifier.springBounce(onClick = {
                                        selectedRoomId = room.id
                                        startIdx = null
                                        secondIdx = null
                                        selectionHint = null
                                    }),
                                    shape = RoundedCornerShape(999.dp),
                                    color = if (isSelected) palette.spatialBlue else palette.canvasBg,
                                    border = BorderStroke(
                                        0.8.dp,
                                        if (isSelected) palette.spatialBlue else palette.hairline
                                    )
                                ) {
                                    Text(
                                        text = "${room.name} (${room.corners.size})",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = if (isSelected) palette.onPrimaryAccent else palette.inkPrimary,
                                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
                                    )
                                }
                            }
                        }
                    }

                    // Step instruction pill
                    val stepMessage = when {
                        selectionHint != null -> selectionHint!!
                        startIdx == null && existingCornersCount > 0 ->
                            "1. Tocca l'angolo di partenza (se tieni i $existingCornersCount angoli già fissati, scegli gli stessi 1° e 2° da cui sei partito)"
                        startIdx == null -> "1. Tocca l'angolo di partenza (1° angolo da cui inizi il rilievo)"
                        secondIdx == null -> "2. Ora tocca uno dei due angoli adiacenti per scegliere parete e verso"
                        else -> "Pronto! Segui la freccia verde 1 → 2 sul pavimento (funziona in 90°, Dritto e Libero)."
                    }
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                        color = when {
                            selectionHint != null -> Color(0x22F59E0B)
                            secondIdx != null -> Color(0x1F22C55E)
                            else -> palette.surfaceTinted
                        },
                        border = BorderStroke(
                            0.8.dp,
                            when {
                                selectionHint != null -> Color(0xFFD97706)
                                secondIdx != null -> Color(0xFF16A34A)
                                else -> palette.spatialBlue.copy(alpha = 0.4f)
                            }
                        )
                    ) {
                        Text(
                            text = stepMessage,
                            style = MaterialTheme.typography.labelMedium,
                            color = palette.inkPrimary,
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp)
                        )
                    }

                    // Interactive 2D plan polygon with tappable corners
                    selectedRoom?.let { room ->
                        val corners = room.corners
                        val n = corners.size
                        val adjSet = remember(startIdx, n) {
                            startIdx?.let { s -> setOf((s + 1) % n, (s - 1 + n) % n) } ?: emptySet()
                        }

                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(270.dp),
                            shape = RoundedCornerShape(18.dp),
                            color = palette.blueprintPaper,
                            border = BorderStroke(1.dp, palette.hairline)
                        ) {
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(room.id, startIdx, secondIdx) {
                                        detectTapGestures { tap ->
                                            val bounds = RoomGeometryEngine.computeBounds(corners)
                                            val pad = 56f
                                            val availW = (size.width - pad * 2).coerceAtLeast(40f)
                                            val availH = (size.height - pad * 2).coerceAtLeast(40f)
                                            val scale = minOf(availW / bounds.width, availH / bounds.height)
                                            val ox = size.width * 0.5f - bounds.centerX * scale
                                            val oy = size.height * 0.5f - bounds.centerY * scale

                                            var bestIdx = -1
                                            var bestDist = 66f
                                            for (i in corners.indices) {
                                                val px = Offset(ox + corners[i].x * scale, oy + corners[i].y * scale)
                                                val d = (px - tap).getDistance()
                                                if (d < bestDist) {
                                                    bestDist = d
                                                    bestIdx = i
                                                }
                                            }
                                            if (bestIdx < 0) return@detectTapGestures

                                            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
                                            val curStart = startIdx
                                            when {
                                                curStart == null -> {
                                                    startIdx = bestIdx
                                                    secondIdx = null
                                                    selectionHint = null
                                                }
                                                bestIdx == curStart -> {
                                                    startIdx = null
                                                    secondIdx = null
                                                    selectionHint = null
                                                }
                                                bestIdx == (curStart + 1) % n || bestIdx == (curStart - 1 + n) % n -> {
                                                    secondIdx = bestIdx
                                                    selectionHint = null
                                                }
                                                secondIdx != null -> {
                                                    // Start a fresh selection from this corner
                                                    startIdx = bestIdx
                                                    secondIdx = null
                                                    selectionHint = null
                                                }
                                                else -> {
                                                    selectionHint = "Tocca uno dei due angoli evidenziati adiacenti al 1° angolo (oppure tocca di nuovo il 1° per cambiare)."
                                                }
                                            }
                                        }
                                    }
                            ) {
                                val bounds = RoomGeometryEngine.computeBounds(corners)
                                val pad = 56f
                                val availW = (size.width - pad * 2).coerceAtLeast(40f)
                                val availH = (size.height - pad * 2).coerceAtLeast(40f)
                                val scale = minOf(availW / bounds.width, availH / bounds.height)
                                val ox = size.width * 0.5f - bounds.centerX * scale
                                val oy = size.height * 0.5f - bounds.centerY * scale
                                fun toPx(p: Point2D) = Offset(ox + p.x * scale, oy + p.y * scale)
                                val polyCentroid = RoomGeometryEngine.polygonCentroid(corners)
                                val centroidPx = Point2D(ox + polyCentroid.x * scale, oy + polyCentroid.y * scale)

                                val path = Path()
                                corners.forEachIndexed { idx, p ->
                                    val px = toPx(p)
                                    if (idx == 0) path.moveTo(px.x, px.y) else path.lineTo(px.x, px.y)
                                }
                                path.close()
                                drawPath(path, color = FromPlanCornerColor.copy(alpha = 0.08f))
                                drawPath(
                                    path,
                                    color = palette.blueprintWall,
                                    style = Stroke(width = 5f, cap = StrokeCap.Round, join = StrokeJoin.Round)
                                )

                                // Highlight chosen 1st wall with directional arrow 1 -> 2
                                val sIdx = startIdx
                                val secIdx = secondIdx
                                if (sIdx != null && secIdx != null) {
                                    val p1 = toPx(corners[sIdx])
                                    val p2 = toPx(corners[secIdx])
                                    drawLine(
                                        color = Color(0xFF16A34A),
                                        start = p1,
                                        end = p2,
                                        strokeWidth = 8.5f,
                                        cap = StrokeCap.Round
                                    )
                                    // Directional arrowhead at midpoint
                                    val mid = Offset((p1.x + p2.x) * 0.5f, (p1.y + p2.y) * 0.5f)
                                    val ang = atan2((p2.y - p1.y).toDouble(), (p2.x - p1.x).toDouble())
                                    val arrowLen = 18f
                                    val leftWing = Offset(
                                        mid.x - arrowLen * cos(ang - 0.55).toFloat(),
                                        mid.y - arrowLen * sin(ang - 0.55).toFloat()
                                    )
                                    val rightWing = Offset(
                                        mid.x - arrowLen * cos(ang + 0.55).toFloat(),
                                        mid.y - arrowLen * sin(ang + 0.55).toFloat()
                                    )
                                    drawLine(Color(0xFF16A34A), mid, leftWing, strokeWidth = 5f, cap = StrokeCap.Round)
                                    drawLine(Color(0xFF16A34A), mid, rightWing, strokeWidth = 5f, cap = StrokeCap.Round)
                                }

                                // Wall length pills offset perpendicularly OFF the wall line (never covered on vertical walls!)
                                drawIntoCanvas { canvas ->
                                    val native = canvas.nativeCanvas
                                    for (i in corners.indices) {
                                        val a = corners[i]
                                        val b = corners[(i + 1) % n]
                                        val pa = toPx(a)
                                        val pb = toPx(b)
                                        if ((pb - pa).getDistance() < 46f) continue
                                        val label = RoomGeometryEngine.formatLength(
                                            RoomGeometryEngine.distance(a, b),
                                            unitSystem
                                        )
                                        val tw = wallLenPaint.measureText(label)
                                        val halfPillW = tw * 0.5f + 8f
                                        val labelCenter = computeWallLabelCenterPx(
                                            pa = Point2D(pa.x, pa.y),
                                            pb = Point2D(pb.x, pb.y),
                                            polyCentroidPx = centroidPx,
                                            canvasW = size.width,
                                            canvasH = size.height,
                                            offsetPx = 22f,
                                            marginX = halfPillW + 4f,
                                            marginY = 16f
                                        )
                                        native.drawRoundRect(
                                            labelCenter.x - halfPillW,
                                            labelCenter.y - 13f,
                                            labelCenter.x + halfPillW,
                                            labelCenter.y + 13f,
                                            11f,
                                            11f,
                                            wallLenBgPaint
                                        )
                                        native.drawRoundRect(
                                            labelCenter.x - halfPillW,
                                            labelCenter.y - 13f,
                                            labelCenter.x + halfPillW,
                                            labelCenter.y + 13f,
                                            11f,
                                            11f,
                                            wallLenBorderPaint
                                        )
                                        native.drawText(label, labelCenter.x, labelCenter.y + 8f, wallLenPaint)
                                    }
                                }

                                // Draw tappable corner circles (strictly unique "1" after first tap!)
                                val cornerLabels = planPickerCornerLabels(n, sIdx, secIdx)
                                drawIntoCanvas { canvas ->
                                    val native = canvas.nativeCanvas
                                    corners.forEachIndexed { idx, p ->
                                        val px = toPx(p)
                                        val isStart = idx == sIdx
                                        val isSecond = idx == secIdx
                                        val isAdjCandidate = sIdx != null && secIdx == null && idx in adjSet

                                        val fillColor = when {
                                            isStart -> Color(0xFF16A34A)
                                            isSecond -> Color(0xFF0284C7)
                                            isAdjCandidate -> Color(0xFFF59E0B)
                                            else -> palette.blueprintWall
                                        }
                                        val radius = when {
                                            isStart || isSecond -> 21f
                                            isAdjCandidate -> 20f
                                            else -> 15f
                                        }
                                        if (isStart || isSecond || isAdjCandidate) {
                                            drawCircle(
                                                color = fillColor.copy(alpha = 0.25f),
                                                radius = radius + 10f,
                                                center = px
                                            )
                                        }
                                        drawCircle(color = fillColor, radius = radius, center = px)
                                        drawCircle(
                                            color = Color.White,
                                            radius = radius,
                                            center = px,
                                            style = Stroke(width = 2.4f)
                                        )
                                        val label = cornerLabels[idx]
                                        if (label.isNotEmpty()) {
                                            native.drawText(label, px.x, px.y + 9f, numPaint)
                                        }
                                    }
                                }
                            }
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        TextButton(
                            enabled = startIdx != null,
                            onClick = {
                                startIdx = null
                                secondIdx = null
                                selectionHint = null
                            }
                        ) {
                            Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("Riscegli")
                        }
                        Button(
                            modifier = Modifier.weight(1f),
                            enabled = selectedRoom != null && orderedPreview != null,
                            shape = RoundedCornerShape(999.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Color(0xFF16A34A),
                                contentColor = Color.White
                            ),
                            onClick = {
                                val r = selectedRoom ?: return@Button
                                val s = startIdx ?: return@Button
                                val sec = secondIdx ?: return@Button
                                onConfirm(r, s, sec)
                            }
                        ) {
                            Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Avvia guida")
                        }
                    }
                }
            }
        }
    }
}

/**
 * Tappa B Point #8: Wall-by-wall comparison table (Pianta | Rilevata | Differenza),
 * highlighting discrepancies > 20 cm and walls touching a corner taken «da pianta».
 */
@Composable
fun PlanComparisonDialog(
    summary: PlanComparisonSummary,
    onDismiss: () -> Unit
) {
    val palette = SpatialColors.current
    val hasFromPlan = summary.rows.any { it.usesFromPlanCorner }
    val hasOppositeTurn = summary.rows.any { it.hasOppositeTurnSign }
    val hasTurnMismatch = summary.rows.any { it.hasTurnMismatch }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfacePure,
        shape = RoundedCornerShape(24.dp),
        title = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.TableChart,
                    contentDescription = null,
                    tint = palette.spatialBlue,
                    modifier = Modifier.size(21.dp)
                )
                Spacer(Modifier.width(8.dp))
                Column {
                    Text(
                        text = "Confronto parete per parete",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = "${summary.roomName} vs pianta «${summary.sourcePlanName}»",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary
                    )
                }
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                summary.partialHeaderIt?.let { partialMsg ->
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0x1FF59E0B),
                        border = BorderStroke(0.8.dp, Color(0xFFD97706))
                    ) {
                        Text(
                            text = partialMsg,
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFB45309),
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                if (hasTurnMismatch) {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                        color = Color(0x1FEF4444),
                        border = BorderStroke(0.8.dp, Color(0xFFEF4444))
                    ) {
                        Text(
                            text = if (hasOppositeTurn) {
                                PlanGuideAligner.TURN_MISMATCH_WARNING_IT
                            } else {
                                "Attenzione: una o più pareti hanno un angolo diverso rispetto alla pianta."
                            },
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFFDC2626),
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                        )
                    }
                }

                // Header row
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "Parete",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1.05f)
                    )
                    Text(
                        text = "Pianta",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.95f)
                    )
                    Text(
                        text = "Rilevata",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.0f)
                    )
                    Text(
                        text = "Diff.",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.0f)
                    )
                }
                HorizontalDivider(color = palette.hairline)

                summary.rows.forEach { row ->
                    PlanComparisonRowItem(row = row)
                }

                // Totals row (on partial scans, compare only paired measured walls so missing walls never distort the diff)
                val isPartial = summary.partialHeaderIt != null
                val totalRows = if (isPartial) {
                    summary.rows.filter { it.planMeters != null && it.measuredMeters != null }
                } else {
                    summary.rows
                }
                val totalPlan = totalRows.mapNotNull { it.planMeters }.sum()
                val totalMeasured = totalRows.mapNotNull { it.measuredMeters }.sum()
                val totalDiff = totalMeasured - totalPlan
                HorizontalDivider(color = palette.hairline)
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = if (isPartial) "Parziale (${totalRows.size})" else "Perimetro",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.inkPrimary,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.weight(1.05f)
                    )
                    Text(
                        text = "${PlanGuideAligner.formatMetersComma(totalPlan)} m",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkPrimary,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(0.95f)
                    )
                    Text(
                        text = "${PlanGuideAligner.formatMetersComma(totalMeasured)} m",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkPrimary,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.0f)
                    )
                    Text(
                        text = PlanGuideAligner.formatSignedDiffComma(totalDiff),
                        style = MaterialTheme.typography.labelSmall,
                        color = if (abs(totalDiff) > 0.20f) Color(0xFFD97706) else palette.sageGreen,
                        fontWeight = FontWeight.Bold,
                        textAlign = TextAlign.End,
                        modifier = Modifier.weight(1.0f)
                    )
                }

                if (hasFromPlan) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .size(9.dp)
                                .clip(CircleShape)
                                .background(FromPlanCornerColor)
                        )
                        Text(
                            text = "Le pareti segnate «da pianta» usano almeno un angolo coperto stimato dalla pianta.",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.inkSecondary
                        )
                    }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = onDismiss,
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.spatialBlue,
                    contentColor = palette.onPrimaryAccent
                )
            ) {
                Text("Chiudi")
            }
        }
    )
}

@Composable
private fun PlanComparisonRowItem(row: PlanWallComparisonRow) {
    val palette = SpatialColors.current
    val over20Cm = row.diffMeters != null && abs(row.diffMeters) > PlanGuideAligner.DISCREPANCY_THRESHOLD_METERS
    val diffColor = when {
        row.diffMeters == null -> palette.inkSecondary
        over20Cm -> Color(0xFFD97706)
        else -> palette.sageGreen
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 3.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1.05f)) {
            Text(
                text = "P${row.wallIndex + 1}",
                style = MaterialTheme.typography.labelMedium,
                color = if (row.hasTurnMismatch) Color(0xFFDC2626) else palette.inkPrimary,
                fontWeight = FontWeight.SemiBold
            )
            if (row.hasTurnMismatch) {
                Text(
                    text = if (row.hasOppositeTurnSign) "verso ≠" else "angolo ≠",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color(0xFFDC2626),
                    fontWeight = FontWeight.Bold
                )
            }
            if (row.usesFromPlanCorner) {
                Text(
                    text = "da pianta",
                    style = MaterialTheme.typography.labelSmall,
                    color = FromPlanCornerColor,
                    fontWeight = FontWeight.Bold
                )
            }
        }
        Text(
            text = row.planMeters?.let { "${PlanGuideAligner.formatMetersComma(it)} m" } ?: "—",
            style = MaterialTheme.typography.labelSmall,
            color = palette.inkSecondary,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(0.95f)
        )
        Text(
            text = row.measuredMeters?.let { "${PlanGuideAligner.formatMetersComma(it)} m" } ?: "—",
            style = MaterialTheme.typography.labelSmall,
            color = palette.inkPrimary,
            fontWeight = FontWeight.SemiBold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.0f)
        )
        Text(
            text = row.diffMeters?.let { PlanGuideAligner.formatSignedDiffComma(it) } ?: "—",
            style = MaterialTheme.typography.labelSmall,
            color = diffColor,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.End,
            modifier = Modifier.weight(1.0f)
        )
    }
}

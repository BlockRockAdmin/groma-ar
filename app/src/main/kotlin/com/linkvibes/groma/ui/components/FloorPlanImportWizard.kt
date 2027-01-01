package com.linkvibes.groma.ui.components

import android.graphics.Bitmap
import android.graphics.Paint
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Straighten
import androidx.compose.material.icons.outlined.WarningAmber
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.linkvibes.groma.data.FloorPlanLoadResult
import com.linkvibes.groma.data.FloorPlanStorage
import com.linkvibes.groma.domain.geometry.FloorPlanOverlayMath
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.geometry.ScaleCalibrationResult
import com.linkvibes.groma.domain.model.FloorPlanReference
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.UnitSystem
import com.linkvibes.groma.ui.theme.SpatialColors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * Dialog letting the user choose which page of a multi-page PDF to import as a floor plan,
 * with a live preview rendered offline via Android's built-in PdfRenderer.
 */
@Composable
fun PdfPageSelectorDialog(
    pdfUri: Uri,
    pageCount: Int,
    onDismiss: () -> Unit,
    onPageSelected: (Int) -> Unit
) {
    val context = LocalContext.current
    val palette = SpatialColors.current
    var selectedPage by remember(pdfUri) { mutableIntStateOf(0) }
    var previewBitmap by remember(pdfUri) { mutableStateOf<Bitmap?>(null) }
    var isLoadingPreview by remember(pdfUri) { mutableStateOf(true) }
    var previewError by remember(pdfUri) { mutableStateOf<String?>(null) }

    LaunchedEffect(pdfUri, selectedPage) {
        isLoadingPreview = true
        previewError = null
        val res = withContext(Dispatchers.IO) {
            FloorPlanStorage.renderPdfPage(context, pdfUri, selectedPage, maxSidePx = 768)
        }
        when (res) {
            is FloorPlanLoadResult.Success -> previewBitmap = res.bitmap
            is FloorPlanLoadResult.Error -> previewError = res.messageIt
        }
        isLoadingPreview = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfacePure,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Scegli la pagina del PDF ($pageCount pagine)", color = palette.inkPrimary) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(220.dp),
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF0E1017),
                    border = BorderStroke(0.8.dp, palette.hairline)
                ) {
                    Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                        when {
                            isLoadingPreview -> CircularProgressIndicator(color = palette.spatialBlue)
                            previewError != null -> Text(
                                text = previewError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = Color(0xFFEF4444),
                                modifier = Modifier.padding(16.dp)
                            )
                            previewBitmap != null -> {
                                val img = remember(previewBitmap) { previewBitmap!!.asImageBitmap() }
                                Canvas(modifier = Modifier.fillMaxSize().padding(8.dp)) {
                                    val fit = minOf(size.width / img.width, size.height / img.height)
                                    val w = (img.width * fit).roundToInt().coerceAtLeast(1)
                                    val h = (img.height * fit).roundToInt().coerceAtLeast(1)
                                    val ox = ((size.width - w) * 0.5f).roundToInt()
                                    val oy = ((size.height - h) * 0.5f).roundToInt()
                                    drawImage(
                                        image = img,
                                        dstOffset = IntOffset(ox, oy),
                                        dstSize = IntSize(w, h)
                                    )
                                }
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    for (idx in 0 until pageCount) {
                        val isSel = idx == selectedPage
                        Surface(
                            modifier = Modifier.springBounce(onClick = { selectedPage = idx }),
                            shape = RoundedCornerShape(999.dp),
                            color = if (isSel) palette.spatialBlue else palette.canvasBg,
                            border = BorderStroke(0.8.dp, if (isSel) palette.spatialBlue else palette.hairline)
                        ) {
                            Text(
                                text = "Pag. ${idx + 1}",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isSel) palette.onPrimaryAccent else palette.inkPrimary,
                                fontWeight = if (isSel) FontWeight.Bold else FontWeight.Medium,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = !isLoadingPreview && previewError == null,
                onClick = { onPageSelected(selectedPage) },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.spatialBlue,
                    contentColor = palette.onPrimaryAccent
                )
            ) {
                Text("Usa Pagina ${selectedPage + 1}")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text("Annulla", color = palette.inkSecondary)
            }
        }
    )
}

private enum class CalibrationStep {
    RECTIFY,
    SCALE
}

/**
 * Full-screen calibration wizard for Tappa A («Carica pianta»):
 * 1) Optional perspective straightening: tap the 4 corners of a photographed sheet -> Matrix.setPolyToPoly.
 *    (PDFs start directly at step 2 with skipRectifyByDefault = true.)
 * 2) Scale calibration:
 *    - After «Raddrizza foglio»: TWO perpendicular wall measurements (A-B and C-D) are MANDATORY
 *      to recover exact independent X and Y scales (metersPerPixelX, metersPerPixelY).
 *    - On «Già dritta» / PDF: 1st wall (A-B) is required and 2nd perpendicular wall (C-D) is
 *      optional; if both are entered and sx, sy differ by > 3%, displays an explicit warning.
 * Saves the calibrated bitmap strictly into context.filesDir/floorplans/.
 */
@Composable
fun FloorPlanCalibrationDialog(
    initialBitmap: Bitmap,
    skipRectifyByDefault: Boolean,
    unitSystem: UnitSystem,
    onDismiss: () -> Unit,
    onError: (String) -> Unit,
    onCompleted: (FloorPlanReference) -> Unit
) {
    val context = LocalContext.current
    val palette = SpatialColors.current
    val haptics = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()

    var step by remember(initialBitmap) {
        mutableStateOf(if (skipRectifyByDefault) CalibrationStep.SCALE else CalibrationStep.RECTIFY)
    }
    var wasRectified by remember(initialBitmap) { mutableStateOf(false) }
    var activeBitmap by remember(initialBitmap) { mutableStateOf(initialBitmap) }
    var quadPoints by remember(initialBitmap) { mutableStateOf<List<Point2D>>(emptyList()) }

    // 2-wall scale calibration state: Wall 1 (A-B) and Wall 2 (C-D, perpendicular)
    var activeScaleWall by remember(initialBitmap) { mutableIntStateOf(0) }
    var wall1Points by remember(initialBitmap) { mutableStateOf<List<Point2D>>(emptyList()) }
    var wall2Points by remember(initialBitmap) { mutableStateOf<List<Point2D>>(emptyList()) }
    var wall1MetersText by remember(initialBitmap) { mutableStateOf("") }
    var wall2MetersText by remember(initialBitmap) { mutableStateOf("") }
    var isProcessing by remember { mutableStateOf(false) }

    var zoom by remember(step, activeBitmap) { mutableFloatStateOf(1f) }
    var panX by remember(step, activeBitmap) { mutableFloatStateOf(0f) }
    var panY by remember(step, activeBitmap) { mutableFloatStateOf(0f) }

    val labelPaint = remember {
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = android.graphics.Color.parseColor("#07080B")
            textSize = 26f
            isFakeBoldText = true
            textAlign = Paint.Align.CENTER
        }
    }

    val orderedQuad = remember(quadPoints) {
        if (quadPoints.size == 4) FloorPlanOverlayMath.orderQuadCornersClockwise(quadPoints) else null
    }
    val parsedM1 = wall1MetersText.trim().replace(',', '.').toFloatOrNull()
    val parsedM2 = wall2MetersText.trim().replace(',', '.').toFloatOrNull()
    val hasWall1 = wall1Points.size == 2 && parsedM1 != null
    val hasWall2 = wall2Points.size == 2 && parsedM2 != null
    val startedWall2 = wall2Points.isNotEmpty() || wall2MetersText.isNotBlank()

    val scaleEval: ScaleCalibrationResult? = remember(
        wasRectified, wall1Points, wall2Points, parsedM1, parsedM2, startedWall2
    ) {
        when {
            wasRectified -> {
                if (hasWall1 && hasWall2) {
                    FloorPlanOverlayMath.solveAnisotropicScale(
                        p1a = wall1Points[0],
                        p1b = wall1Points[1],
                        realLength1Meters = parsedM1,
                        p2a = wall2Points[0],
                        p2b = wall2Points[1],
                        realLength2Meters = parsedM2
                    )
                } else {
                    null
                }
            }
            hasWall1 && hasWall2 -> {
                FloorPlanOverlayMath.solveAnisotropicScale(
                    p1a = wall1Points[0],
                    p1b = wall1Points[1],
                    realLength1Meters = parsedM1,
                    p2a = wall2Points[0],
                    p2b = wall2Points[1],
                    realLength2Meters = parsedM2
                )
            }
            hasWall1 && !startedWall2 -> {
                val iso = FloorPlanOverlayMath.computeMetersPerPixel(wall1Points[0], wall1Points[1], parsedM1)
                if (iso != null) {
                    ScaleCalibrationResult.Valid(
                        metersPerPixelX = iso,
                        metersPerPixelY = iso,
                        mismatchRatio = 0f
                    )
                } else {
                    ScaleCalibrationResult.Invalid("Inserisci una misura valida e due punti distanti.")
                }
            }
            else -> null
        }
    }

    val validScale = scaleEval as? ScaleCalibrationResult.Valid
    val scaleError = (scaleEval as? ScaleCalibrationResult.Invalid)?.reasonIt

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false
        )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF07080B))
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (step == CalibrationStep.SCALE && !skipRectifyByDefault) {
                                activeBitmap = initialBitmap
                                wasRectified = false
                                wall1Points = emptyList()
                                wall2Points = emptyList()
                                activeScaleWall = 0
                                step = CalibrationStep.RECTIFY
                            } else {
                                onDismiss()
                            }
                        }
                    ) {
                        Icon(
                            if (step == CalibrationStep.SCALE && !skipRectifyByDefault) {
                                Icons.AutoMirrored.Outlined.ArrowBack
                            } else {
                                Icons.Outlined.Close
                            },
                            contentDescription = "Chiudi",
                            tint = Color.White
                        )
                    }
                    Spacer(Modifier.width(4.dp))
                    Column {
                        Text(
                            text = when {
                                step == CalibrationStep.RECTIFY -> "1/2 · Raddrizza foto"
                                skipRectifyByDefault && !wasRectified -> "Imposta scala"
                                else -> "2/2 · Imposta scala"
                            },
                            style = MaterialTheme.typography.titleMedium,
                            color = Color.White,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "${activeBitmap.width} × ${activeBitmap.height} px · pizzica per zoom",
                            style = MaterialTheme.typography.labelSmall,
                            color = Color(0xFF9CA3AF)
                        )
                    }
                }

                if (step == CalibrationStep.RECTIFY) {
                    Surface(
                        modifier = Modifier.springBounce(onClick = {
                            wasRectified = false
                            activeBitmap = initialBitmap
                            wall1Points = emptyList()
                            wall2Points = emptyList()
                            activeScaleWall = 0
                            step = CalibrationStep.SCALE
                        }),
                        shape = RoundedCornerShape(999.dp),
                        color = Color(0xFF1E293B),
                        border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.22f))
                    ) {
                        Text(
                            text = "Già dritta",
                            style = MaterialTheme.typography.labelMedium,
                            color = Color.White,
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 7.dp)
                        )
                    }
                } else {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        if (skipRectifyByDefault && !wasRectified) {
                            Surface(
                                modifier = Modifier.springBounce(onClick = {
                                    quadPoints = emptyList()
                                    step = CalibrationStep.RECTIFY
                                }),
                                shape = RoundedCornerShape(999.dp),
                                color = Color(0xFF1E293B),
                                border = BorderStroke(0.8.dp, Color.White.copy(alpha = 0.2f))
                            ) {
                                Text(
                                    text = "Raddrizza",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = Color.White,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.Outlined.Close, contentDescription = "Chiudi", tint = Color.White)
                        }
                    }
                }
            }

            // Guidance banner
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 3.dp),
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF111827),
                border = BorderStroke(0.8.dp, Color(0xFF38BDF8).copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(
                        if (step == CalibrationStep.RECTIFY) Icons.Outlined.CropFree else Icons.Outlined.Straighten,
                        contentDescription = null,
                        tint = Color(0xFFE8FF2A),
                        modifier = Modifier.size(18.dp)
                    )
                    Spacer(Modifier.width(9.dp))
                    Text(
                        text = when {
                            step == CalibrationStep.RECTIFY ->
                                "Foto storta? Tocca i 4 angoli del foglio (${quadPoints.size}/4) per raddrizzarla, oppure «Già dritta»."
                            wasRectified ->
                                "Dopo il raddrizzamento servono 2 pareti perpendicolari (A–B e C–D) per ripristinare le proporzioni vere. Usa le pareti più lunghe."
                            else ->
                                "Tocca 2 punti su una parete nota (A–B) e scrivi la misura (consiglio: la parete più lunga). La 2ª parete (C–D) è facoltativa."
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White
                    )
                }
            }

            // Interactive zoomable/pannable image canvas
            Box(
                modifier = Modifier
                    .weight(1f)
                    .heightIn(min = 120.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp)
                    .clip(RoundedCornerShape(18.dp))
                    .background(Color(0xFF0E1017))
            ) {
                val imgBitmap = remember(activeBitmap) { activeBitmap.asImageBitmap() }

                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .pointerInput(step, activeBitmap) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                zoom = (zoom * gestureZoom).coerceIn(0.8f, 5.0f)
                                panX += pan.x
                                panY += pan.y
                            }
                        }
                        .pointerInput(
                            step, activeBitmap, zoom, panX, panY,
                            quadPoints, activeScaleWall, wall1Points, wall2Points, wasRectified
                        ) {
                            detectTapGestures { tap ->
                                val bmpW = activeBitmap.width.toFloat()
                                val bmpH = activeBitmap.height.toFloat()
                                val fit = minOf(size.width / bmpW, size.height / bmpH) * 0.94f
                                val drawScale = fit * zoom
                                val left = (size.width - bmpW * drawScale) * 0.5f + panX
                                val top = (size.height - bmpH * drawScale) * 0.5f + panY
                                val pxX = ((tap.x - left) / drawScale).coerceIn(0f, bmpW)
                                val pxY = ((tap.y - top) / drawScale).coerceIn(0f, bmpH)
                                val pt = Point2D(pxX, pxY)
                                haptics.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                if (step == CalibrationStep.RECTIFY) {
                                    quadPoints = if (quadPoints.size < 4) quadPoints + pt else listOf(pt)
                                } else if (activeScaleWall == 0) {
                                    val next = if (wall1Points.size < 2) wall1Points + pt else listOf(pt)
                                    wall1Points = next
                                    if (next.size == 2 && wasRectified && wall2Points.isEmpty()) {
                                        activeScaleWall = 1
                                    }
                                } else {
                                    wall2Points = if (wall2Points.size < 2) wall2Points + pt else listOf(pt)
                                }
                            }
                        }
                ) {
                    val bmpW = imgBitmap.width.toFloat()
                    val bmpH = imgBitmap.height.toFloat()
                    val fit = minOf(size.width / bmpW, size.height / bmpH) * 0.94f
                    val drawScale = fit * zoom
                    val drawW = (bmpW * drawScale).roundToInt().coerceAtLeast(1)
                    val drawH = (bmpH * drawScale).roundToInt().coerceAtLeast(1)
                    val left = (size.width - drawW) * 0.5f + panX
                    val top = (size.height - drawH) * 0.5f + panY

                    drawImage(
                        image = imgBitmap,
                        dstOffset = IntOffset(left.roundToInt(), top.roundToInt()),
                        dstSize = IntSize(drawW, drawH)
                    )

                    fun bmpToScreen(p: Point2D) = Offset(left + p.x * drawScale, top + p.y * drawScale)

                    if (step == CalibrationStep.RECTIFY) {
                        val poly = orderedQuad ?: quadPoints
                        if (poly.size >= 2) {
                            val path = Path()
                            poly.forEachIndexed { idx, p ->
                                val o = bmpToScreen(p)
                                if (idx == 0) path.moveTo(o.x, o.y) else path.lineTo(o.x, o.y)
                            }
                            if (poly.size == 4) {
                                path.close()
                                drawPath(
                                    path,
                                    color = if (orderedQuad != null) Color(0x3322C55E) else Color(0x33EF4444)
                                )
                            }
                            drawPath(
                                path,
                                color = if (orderedQuad != null || poly.size < 4) Color(0xFFE8FF2A) else Color(0xFFEF4444),
                                style = Stroke(width = 4.5f, cap = StrokeCap.Round)
                            )
                        }
                        drawIntoCanvas { canvas ->
                            quadPoints.forEachIndexed { idx, p ->
                                val o = bmpToScreen(p)
                                drawCircle(Color(0xFFE8FF2A).copy(alpha = 0.25f), radius = 26f, center = o)
                                drawCircle(Color(0xFFE8FF2A), radius = 17f, center = o)
                                drawCircle(Color(0xFF07080B), radius = 17f, center = o, style = Stroke(2.2f))
                                canvas.nativeCanvas.drawText("${idx + 1}", o.x, o.y + 9f, labelPaint)
                            }
                        }
                    } else {
                        if (wall1Points.size == 2) {
                            drawLine(
                                color = Color(0xFF38BDF8),
                                start = bmpToScreen(wall1Points[0]),
                                end = bmpToScreen(wall1Points[1]),
                                strokeWidth = 5.5f,
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f))
                            )
                        }
                        if (wall2Points.size == 2) {
                            drawLine(
                                color = Color(0xFF22C55E),
                                start = bmpToScreen(wall2Points[0]),
                                end = bmpToScreen(wall2Points[1]),
                                strokeWidth = 5.5f,
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f))
                            )
                        }
                        drawIntoCanvas { canvas ->
                            wall1Points.forEachIndexed { idx, p ->
                                val o = bmpToScreen(p)
                                val lbl = if (idx == 0) "A" else "B"
                                drawCircle(Color(0xFF38BDF8).copy(alpha = 0.26f), radius = 25f, center = o)
                                drawCircle(Color(0xFF38BDF8), radius = 16f, center = o)
                                drawCircle(Color(0xFF07080B), radius = 16f, center = o, style = Stroke(2.2f))
                                canvas.nativeCanvas.drawText(lbl, o.x, o.y + 9f, labelPaint)
                            }
                            wall2Points.forEachIndexed { idx, p ->
                                val o = bmpToScreen(p)
                                val lbl = if (idx == 0) "C" else "D"
                                drawCircle(Color(0xFF22C55E).copy(alpha = 0.26f), radius = 25f, center = o)
                                drawCircle(Color(0xFF22C55E), radius = 16f, center = o)
                                drawCircle(Color(0xFF07080B), radius = 16f, center = o, style = Stroke(2.2f))
                                canvas.nativeCanvas.drawText(lbl, o.x, o.y + 9f, labelPaint)
                            }
                        }
                    }
                }

                if (isProcessing) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(Color.Black.copy(alpha = 0.55f)),
                        contentAlignment = Alignment.Center
                    ) {
                        CircularProgressIndicator(color = Color(0xFFE8FF2A))
                    }
                }
            }

            // Bottom action controls (scrollable so «Applica pianta» stays reachable with keyboard open)
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .padding(horizontal = 14.dp, vertical = 8.dp),
                shape = RoundedCornerShape(22.dp),
                color = palette.surfacePure
            ) {
                Column(
                    modifier = Modifier
                        .verticalScroll(rememberScrollState())
                        .padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(9.dp)
                ) {
                    if (step == CalibrationStep.RECTIFY) {
                        if (quadPoints.size == 4 && orderedQuad == null) {
                            Text(
                                text = "I 4 angoli non formano un foglio convesso valido: azzera e riprova.",
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFEF4444)
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TextButton(
                                onClick = { quadPoints = emptyList() },
                                enabled = quadPoints.isNotEmpty() && !isProcessing
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Azzera punti")
                            }
                            Button(
                                modifier = Modifier.weight(1f),
                                enabled = orderedQuad != null && !isProcessing,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.spatialBlue,
                                    contentColor = palette.onPrimaryAccent
                                ),
                                onClick = {
                                    val pts = quadPoints
                                    isProcessing = true
                                    scope.launch {
                                        val rectified = withContext(Dispatchers.Default) {
                                            FloorPlanStorage.rectifyPerspective(activeBitmap, pts)
                                        }
                                        isProcessing = false
                                        if (rectified != null) {
                                            activeBitmap = rectified
                                            wasRectified = true
                                            wall1Points = emptyList()
                                            wall2Points = emptyList()
                                            wall1MetersText = ""
                                            wall2MetersText = ""
                                            activeScaleWall = 0
                                            step = CalibrationStep.SCALE
                                        } else {
                                            onError("Impossibile raddrizzare la prospettiva: verifica i 4 angoli.")
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Outlined.CropFree, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Raddrizza foglio")
                            }
                        }
                    } else {
                        // Active wall segment selector chips (A-B vs C-D perpendicular)
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .springBounce(onClick = { activeScaleWall = 0 }),
                                shape = RoundedCornerShape(12.dp),
                                color = if (activeScaleWall == 0) Color(0x2238BDF8) else palette.canvasBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (activeScaleWall == 0) Color(0xFF0284C7) else palette.hairline
                                )
                            ) {
                                Text(
                                    text = "Parete 1 (A–B) · ${wall1Points.size}/2",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (activeScaleWall == 0) palette.spatialBlue else palette.inkSecondary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                            Surface(
                                modifier = Modifier
                                    .weight(1f)
                                    .springBounce(onClick = { activeScaleWall = 1 }),
                                shape = RoundedCornerShape(12.dp),
                                color = if (activeScaleWall == 1) Color(0x2222C55E) else palette.canvasBg,
                                border = BorderStroke(
                                    1.dp,
                                    if (activeScaleWall == 1) Color(0xFF16A34A) else palette.hairline
                                )
                            ) {
                                Text(
                                    text = if (wasRectified) {
                                        "Parete 2 (C–D) · ${wall2Points.size}/2 *"
                                    } else {
                                        "Parete 2 (C–D) · ${wall2Points.size}/2"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (activeScaleWall == 1) Color(0xFF15803D) else palette.inkSecondary,
                                    fontWeight = FontWeight.Bold,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp)
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            OutlinedTextField(
                                value = wall1MetersText,
                                onValueChange = { wall1MetersText = it },
                                label = { Text("Misura A–B") },
                                placeholder = { Text("es. 5,40") },
                                suffix = { Text("m") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                            OutlinedTextField(
                                value = wall2MetersText,
                                onValueChange = { wall2MetersText = it },
                                label = { Text(if (wasRectified) "Misura C–D *" else "C–D (opz.)") },
                                placeholder = { Text("es. 3,80") },
                                suffix = { Text("m") },
                                singleLine = true,
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                                modifier = Modifier.weight(1f)
                            )
                        }

                        if (scaleError != null) {
                            Text(
                                text = scaleError,
                                style = MaterialTheme.typography.labelSmall,
                                color = Color(0xFFEF4444),
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        // On «Già dritta» / PDF with optional 2nd measurement, warn if sx & sy differ > 3%
                        if (!wasRectified && validScale != null && hasWall2 && validScale.exceedsThreePercentWarning) {
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = Color(0x1FF59E0B),
                                border = BorderStroke(0.8.dp, Color(0xFFD97706))
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Icon(
                                        Icons.Outlined.WarningAmber,
                                        contentDescription = null,
                                        tint = Color(0xFFD97706),
                                        modifier = Modifier.size(16.dp)
                                    )
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        text = "Le due scale differiscono del ${validScale.mismatchPercent.roundToInt()}% (> 3%): la foto potrebbe essere inclinata o una misura imprecisa.",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = palette.inkPrimary
                                    )
                                }
                            }
                        }

                        if (validScale != null) {
                            val planW = activeBitmap.width * validScale.metersPerPixelX
                            val planH = activeBitmap.height * validScale.metersPerPixelY
                            Text(
                                text = "Scala pronta · Foglio: ${RoomGeometryEngine.formatLength(planW, unitSystem)} × ${RoomGeometryEngine.formatLength(planH, unitSystem)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = palette.sageGreen,
                                fontWeight = FontWeight.SemiBold
                            )
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            TextButton(
                                onClick = {
                                    if (activeScaleWall == 0) {
                                        wall1Points = emptyList()
                                    } else {
                                        wall2Points = emptyList()
                                    }
                                },
                                enabled = ((activeScaleWall == 0 && wall1Points.isNotEmpty()) ||
                                    (activeScaleWall == 1 && wall2Points.isNotEmpty())) && !isProcessing
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text(if (activeScaleWall == 0) "Rifà A–B" else "Rifà C–D")
                            }
                            Button(
                                modifier = Modifier.weight(1f),
                                enabled = validScale != null && !isProcessing,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.sageGreen,
                                    contentColor = Color.White
                                ),
                                onClick = {
                                    val sc = validScale ?: return@Button
                                    val bmpToSave = activeBitmap
                                    isProcessing = true
                                    scope.launch {
                                        val savedName = withContext(Dispatchers.IO) {
                                            FloorPlanStorage.saveFloorPlanBitmap(context, bmpToSave)
                                        }
                                        isProcessing = false
                                        if (savedName != null) {
                                            onCompleted(
                                                FloorPlanReference(
                                                    imageFileName = savedName,
                                                    imageWidthPx = bmpToSave.width,
                                                    imageHeightPx = bmpToSave.height,
                                                    metersPerPixel = sc.averageMetersPerPixel,
                                                    metersPerPixelX = sc.metersPerPixelX,
                                                    metersPerPixelY = sc.metersPerPixelY,
                                                    opacity = 0.55f
                                                )
                                            )
                                        } else {
                                            onError("Errore durante il salvataggio locale della pianta.")
                                        }
                                    }
                                }
                            ) {
                                Icon(Icons.Outlined.Check, contentDescription = null, modifier = Modifier.size(17.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Applica pianta")
                            }
                        }
                    }
                }
            }
        }
    }
}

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CropFree
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Straighten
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
 * Full-screen two-step calibration wizard for Tappa A («Carica pianta»):
 * 1) Optional perspective straightening: tap the 4 corners of a photographed sheet -> Matrix.setPolyToPoly.
 * 2) Scale calibration: tap 2 endpoints of a known wall (recommends the longest wall) and enter real length.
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
    var activeBitmap by remember(initialBitmap) { mutableStateOf(initialBitmap) }
    var quadPoints by remember(initialBitmap) { mutableStateOf<List<Point2D>>(emptyList()) }
    var scalePoints by remember(initialBitmap) { mutableStateOf<List<Point2D>>(emptyList()) }
    var scaleMetersText by remember(initialBitmap) { mutableStateOf("") }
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
    val parsedMeters = scaleMetersText.trim().replace(',', '.').toFloatOrNull()
    val computedMetersPerPx = remember(scalePoints, parsedMeters) {
        if (scalePoints.size == 2 && parsedMeters != null) {
            FloorPlanOverlayMath.computeMetersPerPixel(scalePoints[0], scalePoints[1], parsedMeters)
        } else {
            null
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF07080B))
                .statusBarsPadding()
                .navigationBarsPadding()
        ) {
            // Top bar
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    IconButton(
                        onClick = {
                            if (step == CalibrationStep.SCALE && !skipRectifyByDefault) {
                                activeBitmap = initialBitmap
                                scalePoints = emptyList()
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
                            text = if (step == CalibrationStep.RECTIFY) "1/2 · Raddrizza foto" else "2/2 · Imposta scala",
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
                            scalePoints = emptyList()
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
                    IconButton(onClick = onDismiss) {
                        Icon(Icons.Outlined.Close, contentDescription = "Chiudi", tint = Color.White)
                    }
                }
            }

            // Instructional guidance banner
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 4.dp),
                shape = RoundedCornerShape(14.dp),
                color = Color(0xFF111827),
                border = BorderStroke(0.8.dp, Color(0xFF38BDF8).copy(alpha = 0.35f))
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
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
                        text = if (step == CalibrationStep.RECTIFY) {
                            "Foto storta? Tocca i 4 angoli del foglio (${quadPoints.size}/4) per raddrizzarla, oppure premi «Già dritta»."
                        } else {
                            "Tocca 2 punti alle estremità di una parete nota (${scalePoints.size}/2) e scrivi la misura reale. Consiglio: usa la parete più lunga."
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
                    .fillMaxWidth()
                    .padding(12.dp)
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
                        .pointerInput(step, activeBitmap, zoom, panX, panY, quadPoints, scalePoints) {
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
                                } else {
                                    scalePoints = if (scalePoints.size < 2) scalePoints + pt else listOf(pt)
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
                        if (scalePoints.size == 2) {
                            val a = bmpToScreen(scalePoints[0])
                            val b = bmpToScreen(scalePoints[1])
                            drawLine(
                                color = Color(0xFF38BDF8),
                                start = a,
                                end = b,
                                strokeWidth = 5.5f,
                                cap = StrokeCap.Round,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 8f))
                            )
                        }
                        drawIntoCanvas { canvas ->
                            scalePoints.forEachIndexed { idx, p ->
                                val o = bmpToScreen(p)
                                val label = if (idx == 0) "A" else "B"
                                drawCircle(Color(0xFF38BDF8).copy(alpha = 0.25f), radius = 26f, center = o)
                                drawCircle(Color(0xFF38BDF8), radius = 17f, center = o)
                                drawCircle(Color(0xFF07080B), radius = 17f, center = o, style = Stroke(2.2f))
                                canvas.nativeCanvas.drawText(label, o.x, o.y + 9f, labelPaint)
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

            // Bottom action controls
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                shape = RoundedCornerShape(22.dp),
                color = palette.surfacePure
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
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
                                            scalePoints = emptyList()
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
                        OutlinedTextField(
                            value = scaleMetersText,
                            onValueChange = { scaleMetersText = it },
                            label = { Text("Misura reale tra A e B (metri)") },
                            placeholder = { Text("es. 5,40 (usa la parete più lunga)") },
                            suffix = { Text("m") },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                            modifier = Modifier.fillMaxWidth(),
                            isError = scaleMetersText.isNotBlank() && scalePoints.size == 2 && computedMetersPerPx == null
                        )

                        if (computedMetersPerPx != null) {
                            val planW = activeBitmap.width * computedMetersPerPx
                            val planH = activeBitmap.height * computedMetersPerPx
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
                                onClick = { scalePoints = emptyList() },
                                enabled = scalePoints.isNotEmpty() && !isProcessing
                            ) {
                                Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Rifà punti")
                            }
                            Button(
                                modifier = Modifier.weight(1f),
                                enabled = computedMetersPerPx != null && !isProcessing,
                                shape = RoundedCornerShape(999.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = palette.sageGreen,
                                    contentColor = Color.White
                                ),
                                onClick = {
                                    val mPerPx = computedMetersPerPx ?: return@Button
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
                                                    metersPerPixel = mPerPx,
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

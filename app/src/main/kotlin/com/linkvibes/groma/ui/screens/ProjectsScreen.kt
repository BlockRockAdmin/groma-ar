package com.linkvibes.groma.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.DarkMode
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.LightMode
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.PrivacyTip
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Sensors
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.ViewInAr
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import com.linkvibes.groma.BuildConfig
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.UnitSystem
import com.linkvibes.groma.ui.components.AnimatedMetricText
import com.linkvibes.groma.ui.components.StaggeredSpringEntrance
import com.linkvibes.groma.ui.components.springBounce
import com.linkvibes.groma.ui.theme.SpatialColors
import com.linkvibes.groma.ui.viewmodel.AppTab
import com.linkvibes.groma.ui.viewmodel.RoomScanUiState

@Composable
fun ProjectsScreen(
    state: RoomScanUiState,
    onSelectProject: (String) -> Unit,
    onCreateProject: (String, String) -> Unit,
    onSelectRoom: (String, AppTab) -> Unit,
    onDeleteRoom: (String) -> Unit,
    onRestoreDemo: () -> Unit,
    onStartScan: () -> Unit,
    onToggleUnits: () -> Unit,
    onToggleDarkTheme: () -> Unit,
    onOpenExport: () -> Unit,
    onOpenWholeHouse2D: () -> Unit,
    onOpenWholeHouse3D: () -> Unit
) {
    val palette = SpatialColors.current
    val activeProject = state.activeProject
    var showNewProjectDialog by remember { mutableStateOf(false) }
    var showCreditsDialog by remember { mutableStateOf(false) }
    var pendingDeleteRoom by remember { mutableStateOf<RoomModel?>(null) }
    val navBarBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(palette.canvasBg),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = navBarBottom + 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Editorial Header with Sun/Moon Theme Switcher, Unit Pill, Export
        item {
            StaggeredSpringEntrance(index = 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Groma",
                            style = MaterialTheme.typography.displaySmall,
                            color = palette.inkPrimary
                        )
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(palette.sageGreen)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = state.capabilities.activePipelineLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.inkSecondary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        // App Info & Credits Dialog Trigger
                        Surface(
                            modifier = Modifier.springBounce(onClick = { showCreditsDialog = true }),
                            shape = CircleShape,
                            color = palette.surfacePure,
                            shadowElevation = 2.dp,
                            border = BorderStroke(0.6.dp, palette.hairline)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.Info,
                                contentDescription = "Info e Crediti",
                                tint = palette.inkSecondary,
                                modifier = Modifier.padding(8.dp).size(18.dp)
                            )
                        }
                        // Light Porcelain <-> Apple Midnight Glass Toggle
                        Surface(
                            modifier = Modifier.springBounce(onClick = onToggleDarkTheme),
                            shape = CircleShape,
                            color = palette.surfacePure,
                            shadowElevation = 2.dp,
                            border = BorderStroke(0.6.dp, palette.hairline)
                        ) {
                            Icon(
                                imageVector = if (state.isDarkTheme) Icons.Outlined.LightMode else Icons.Outlined.DarkMode,
                                contentDescription = "Cambia Tema",
                                tint = if (state.isDarkTheme) Color(0xFFFBBF24) else palette.inkPrimary,
                                modifier = Modifier.padding(8.dp).size(18.dp)
                            )
                        }
                        Surface(
                            modifier = Modifier.springBounce(onClick = onToggleUnits),
                            shape = RoundedCornerShape(999.dp),
                            color = palette.surfacePure,
                            shadowElevation = 2.dp,
                            border = BorderStroke(0.6.dp, palette.hairline)
                        ) {
                            Text(
                                text = if (state.unitSystem == UnitSystem.METRIC) "m²" else "ft²",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.inkPrimary,
                                modifier = Modifier.padding(horizontal = 11.dp, vertical = 8.dp)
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
                                imageVector = Icons.Outlined.IosShare,
                                contentDescription = "Esporta",
                                tint = palette.spatialBlue,
                                modifier = Modifier.padding(8.dp).size(18.dp)
                            )
                        }
                    }
                }
            }
        }

        // Clean Project Pill Switcher
        item {
            StaggeredSpringEntrance(index = 1) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    state.projects.forEach { proj ->
                        val selected = proj.id == activeProject?.id
                        Surface(
                            modifier = Modifier.springBounce(onClick = { onSelectProject(proj.id) }),
                            shape = RoundedCornerShape(999.dp),
                            color = if (selected) palette.inkPrimary else palette.surfacePure,
                            shadowElevation = if (selected) 4.dp else 1.dp,
                            border = if (selected) null else BorderStroke(0.6.dp, palette.hairline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.HomeWork,
                                    contentDescription = null,
                                    tint = if (selected) palette.canvasBg else palette.inkSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = proj.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) palette.canvasBg else palette.inkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier.springBounce(onClick = { showNewProjectDialog = true }),
                        shape = RoundedCornerShape(999.dp),
                        color = palette.surfaceTinted
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = null,
                                tint = palette.spatialBlue,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Nuova Casa",
                                style = MaterialTheme.typography.labelMedium,
                                color = palette.spatialBlue
                            )
                        }
                    }
                }
            }
        }

        // Hero Spatial Architectural Card
        if (activeProject != null) {
            item {
                StaggeredSpringEntrance(index = 2) {
                    AppleHouseHeroCard(
                        project = activeProject,
                        unitSystem = state.unitSystem,
                        onStartScan = onStartScan,
                        onOpenWholeHouse2D = onOpenWholeHouse2D,
                        onOpenWholeHouse3D = onOpenWholeHouse3D
                    )
                }
            }

            // Rooms Header
            item {
                StaggeredSpringEntrance(index = 3) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Ambienti (${activeProject.rooms.size})",
                            style = MaterialTheme.typography.titleLarge,
                            color = palette.inkPrimary
                        )
                        Surface(
                            modifier = Modifier.springBounce(onClick = onStartScan),
                            shape = RoundedCornerShape(999.dp),
                            color = palette.surfaceTinted
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Add,
                                    contentDescription = null,
                                    tint = palette.spatialBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Scansiona",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = palette.spatialBlue
                                )
                            }
                        }
                    }
                }
            }

            if (activeProject.rooms.isEmpty()) {
                item {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(24.dp),
                        color = palette.surfacePure,
                        shadowElevation = 4.dp,
                        border = if (palette.isDark) BorderStroke(0.6.dp, palette.hairline) else null
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(palette.surfaceTinted),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Sensors,
                                    contentDescription = null,
                                    tint = palette.spatialBlue,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Pronto per il primo rilievo", style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Apri lo Scanner AR per rilevare pareti, finestre e creare il modello 3D.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = palette.inkSecondary
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = onStartScan,
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = palette.spatialBlue,
                                        contentColor = palette.onPrimaryAccent
                                    )
                                ) {
                                    Text("Avvia Scanner")
                                }
                                TextButton(onClick = onRestoreDemo) {
                                    Text("Carica Demo", color = palette.spatialBlue)
                                }
                            }
                        }
                    }
                }
            } else {
                itemsIndexed(activeProject.rooms, key = { _, room -> room.id }) { idx, room ->
                    StaggeredSpringEntrance(index = idx + 4) {
                        SpatialRoomCard(
                            room = room,
                            isSelected = room.id == state.selectedRoomId,
                            unitSystem = state.unitSystem,
                            onOpen2D = { onSelectRoom(room.id, AppTab.FLOORPLAN) },
                            onOpen3D = { onSelectRoom(room.id, AppTab.VIEWER_3D) },
                            onDelete = { pendingDeleteRoom = room }
                        )
                    }
                }
            }
        }

        // Required Google Play Services for AR (ARCore) Privacy Disclosure
        item {
            StaggeredSpringEntrance(index = 6) {
                ArCorePrivacyNoticeCard()
            }
        }

        // Subtle Portfolio & Credits Footer Row
        item {
            StaggeredSpringEntrance(index = 7) {
                CreditsFooterRow(onClick = { showCreditsDialog = true })
            }
        }
    }

    if (showCreditsDialog) {
        AppCreditsDialog(onDismiss = { showCreditsDialog = false })
    }

    if (showNewProjectDialog) {
        NewProjectDialog(
            onDismiss = { showNewProjectDialog = false },
            onConfirm = { name, sub ->
                showNewProjectDialog = false
                onCreateProject(name, sub)
            }
        )
    }

    pendingDeleteRoom?.let { roomToDelete ->
        AlertDialog(
            onDismissRequest = { pendingDeleteRoom = null },
            containerColor = palette.surfacePure,
            shape = RoundedCornerShape(24.dp),
            title = { Text("Eliminare \"${roomToDelete.name}\"?", color = palette.inkPrimary) },
            text = {
                Text(
                    text = "La stanza \"${roomToDelete.name}\" verrà rimossa dal progetto corrente.",
                    color = palette.inkSecondary
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        onDeleteRoom(roomToDelete.id)
                        pendingDeleteRoom = null
                    },
                    shape = RoundedCornerShape(999.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFFEF4444),
                        contentColor = Color.White
                    )
                ) {
                    Text("Elimina")
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteRoom = null }) {
                    Text("Annulla", color = palette.inkSecondary)
                }
            }
        )
    }
}

@Composable
private fun AppleHouseHeroCard(
    project: HouseProject,
    unitSystem: UnitSystem,
    onStartScan: () -> Unit,
    onOpenWholeHouse2D: () -> Unit,
    onOpenWholeHouse3D: () -> Unit
) {
    val palette = SpatialColors.current
    val metrics = remember(project) { RoomGeometryEngine.computeHouseMetrics(project) }
    val areaVal = if (unitSystem == UnitSystem.METRIC) metrics.totalFloorAreaSqm else metrics.totalFloorAreaSqm * 10.76391f
    val wallVal = if (unitSystem == UnitSystem.METRIC) metrics.totalNetWallAreaSqm else metrics.totalNetWallAreaSqm * 10.76391f

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 12.dp,
                shape = RoundedCornerShape(26.dp),
                ambientColor = palette.shadowTint,
                spotColor = palette.shadowTint
            ),
        shape = RoundedCornerShape(26.dp),
        color = palette.surfacePure,
        border = if (palette.isDark) BorderStroke(0.8.dp, palette.hairline) else null
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        colors = listOf(palette.surfacePure, palette.heroGradientEnd)
                    )
                )
                .padding(20.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.Top
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = project.name,
                        style = MaterialTheme.typography.titleLarge,
                        color = palette.inkPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = project.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = palette.inkSecondary
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    AnimatedMetricText(
                        targetValue = areaVal,
                        suffix = unitSystem.areaSuffix,
                        decimals = 1,
                        style = MaterialTheme.typography.headlineMedium,
                        color = palette.spatialBlue
                    )
                    Text(
                        text = "Superficie netta",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkTertiary
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoftMetricBox(label = "Pareti Nette", modifier = Modifier.weight(1f)) {
                    AnimatedMetricText(
                        targetValue = wallVal,
                        suffix = unitSystem.areaSuffix,
                        decimals = 0,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary
                    )
                }
                SoftMetricBox(label = "Pittura (2m)", modifier = Modifier.weight(1f)) {
                    AnimatedMetricText(
                        targetValue = metrics.totalPaintLitersTwoCoats,
                        suffix = "L",
                        decimals = 1,
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary
                    )
                }
                SoftMetricBox(label = "Infissi", modifier = Modifier.weight(1f)) {
                    Text(
                        text = "${metrics.totalDoors}P · ${metrics.totalWindows}F",
                        style = MaterialTheme.typography.titleMedium,
                        color = palette.inkPrimary
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier.weight(1.25f).springBounce(onClick = onStartScan),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.spatialBlue,
                    shadowElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.CameraAlt, contentDescription = null, tint = palette.onPrimaryAccent, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Scansiona", style = MaterialTheme.typography.labelMedium, color = palette.onPrimaryAccent, fontWeight = FontWeight.SemiBold)
                    }
                }

                Surface(
                    modifier = Modifier.weight(1f).springBounce(onClick = onOpenWholeHouse2D),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surfaceSoft
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Outlined.Map, contentDescription = null, tint = palette.inkPrimary, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Pianta", style = MaterialTheme.typography.labelMedium, color = palette.inkPrimary)
                    }
                }

                Surface(
                    modifier = Modifier.weight(1f).springBounce(onClick = onOpenWholeHouse3D),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surfaceTinted
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Rounded.ViewInAr, contentDescription = null, tint = palette.spatialBlue, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("3D", style = MaterialTheme.typography.labelMedium, color = palette.spatialBlue)
                    }
                }
            }
        }
    }
}

@Composable
private fun SoftMetricBox(
    label: String,
    modifier: Modifier = Modifier,
    valueContent: @Composable () -> Unit
) {
    val palette = SpatialColors.current
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = palette.canvasBg
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = palette.inkSecondary)
            Spacer(Modifier.height(3.dp))
            valueContent()
        }
    }
}

@Composable
private fun SpatialRoomCard(
    room: RoomModel,
    isSelected: Boolean,
    unitSystem: UnitSystem,
    onOpen2D: () -> Unit,
    onOpen3D: () -> Unit,
    onDelete: () -> Unit
) {
    val palette = SpatialColors.current
    val metrics = remember(room) { RoomGeometryEngine.computeRoomMetrics(room) }
    val accent = Color(room.category.accentColorHex)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .springBounce(pressedScale = 0.98f, onClick = onOpen2D)
            .shadow(
                elevation = if (isSelected) 8.dp else 4.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = palette.shadowTint,
                spotColor = palette.shadowTint
            ),
        shape = RoundedCornerShape(22.dp),
        color = palette.surfacePure,
        border = when {
            isSelected -> BorderStroke(1.2.dp, accent.copy(alpha = 0.55f))
            palette.isDark -> BorderStroke(0.6.dp, palette.hairline)
            else -> null
        }
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                modifier = Modifier.size(62.dp),
                shape = RoundedCornerShape(15.dp),
                color = accent.copy(alpha = if (palette.isDark) 0.16f else 0.09f)
            ) {
                Canvas(modifier = Modifier.fillMaxSize().padding(9.dp)) {
                    if (room.corners.size >= 3) {
                        val b = RoomGeometryEngine.computeBounds(room.corners)
                        val scale = minOf(size.width / b.width, size.height / b.height) * 0.86f
                        val ox = (size.width - b.width * scale) * 0.5f
                        val oy = (size.height - b.height * scale) * 0.5f
                        val path = Path()
                        room.corners.forEachIndexed { idx, p ->
                            val x = ox + (p.x - b.minX) * scale
                            val y = oy + (p.y - b.minY) * scale
                            if (idx == 0) path.moveTo(x, y) else path.lineTo(x, y)
                        }
                        path.close()
                        drawPath(path, color = accent.copy(alpha = 0.24f))
                        drawPath(path, color = accent, style = Stroke(width = 3.2f, join = StrokeJoin.Round))
                    }
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = room.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = palette.inkPrimary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = RoomGeometryEngine.formatArea(metrics.floorAreaSqm, unitSystem),
                        style = MaterialTheme.typography.labelMedium,
                        color = accent,
                        fontWeight = FontWeight.Bold
                    )
                    Text(
                        text = " · H ${RoomGeometryEngine.formatLength(room.ceilingHeightMeters, unitSystem)}",
                        style = MaterialTheme.typography.labelSmall,
                        color = palette.inkSecondary
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Perim. ${RoomGeometryEngine.formatLength(metrics.perimeterMeters, unitSystem)} · ${metrics.doorCount} porte, ${metrics.windowCount} finestre",
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.springBounce(onClick = onOpen3D),
                    shape = CircleShape,
                    color = palette.surfaceTinted
                ) {
                    Icon(
                        Icons.Outlined.ViewInAr,
                        contentDescription = "Apri 3D",
                        tint = palette.spatialBlue,
                        modifier = Modifier.padding(8.dp).size(19.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Elimina",
                        tint = palette.inkTertiary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ArCorePrivacyNoticeCard() {
    val palette = SpatialColors.current
    val linkColor = if (palette.isDark) palette.spatialBlueSoft else palette.spatialBlue
    val linkStyles = TextLinkStyles(
        style = SpanStyle(
            color = linkColor,
            fontWeight = FontWeight.Medium,
            textDecoration = TextDecoration.Underline
        )
    )
    val noticeText = buildAnnotatedString {
        append("This application runs on ")
        withLink(
            LinkAnnotation.Url(
                url = "https://play.google.com/store/apps/details?id=com.google.ar.core",
                styles = linkStyles
            )
        ) {
            append("Google Play Services for AR")
        }
        append(" (ARCore), which is provided by Google and governed by the ")
        withLink(
            LinkAnnotation.Url(
                url = "https://policies.google.com/privacy",
                styles = linkStyles
            )
        ) {
            append("Google Privacy Policy.")
        }
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        color = palette.surfacePure,
        border = BorderStroke(0.6.dp, palette.hairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Icon(
                imageVector = Icons.Outlined.Info,
                contentDescription = null,
                tint = palette.inkTertiary,
                modifier = Modifier.padding(top = 2.dp).size(16.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text = noticeText,
                style = MaterialTheme.typography.labelSmall,
                color = palette.inkSecondary
            )
        }
    }
}

@Composable
private fun CreditsFooterRow(onClick: () -> Unit) {
    val palette = SpatialColors.current
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .springBounce(onClick = onClick)
            .padding(vertical = 4.dp),
        horizontalArrangement = Arrangement.Center,
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = "GROMA v${BuildConfig.VERSION_NAME} · Alessandro Lupi — LinkVibes · ",
            style = MaterialTheme.typography.labelSmall,
            color = palette.inkTertiary,
            textAlign = TextAlign.Center
        )
        Text(
            text = "Crediti",
            style = MaterialTheme.typography.labelSmall,
            color = palette.spatialBlue,
            fontWeight = FontWeight.SemiBold,
            textDecoration = TextDecoration.Underline
        )
    }
}

@Composable
private fun AppCreditsDialog(onDismiss: () -> Unit) {
    val palette = SpatialColors.current
    val uriHandler = LocalUriHandler.current

    fun openUrlSafely(url: String) {
        runCatching { uriHandler.openUri(url) }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfacePure,
        shape = RoundedCornerShape(26.dp),
        title = {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "GROMA",
                    style = MaterialTheme.typography.titleLarge,
                    color = palette.inkPrimary,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Versione ${BuildConfig.VERSION_NAME} · senza permesso Internet",
                    style = MaterialTheme.typography.labelMedium,
                    color = palette.inkSecondary
                )
            }
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = palette.surfaceTinted,
                    border = BorderStroke(0.6.dp, palette.spatialBlue.copy(alpha = 0.25f))
                ) {
                    Column(
                        modifier = Modifier.padding(horizontal = 13.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        Text(
                            text = "Autore & Portfolio",
                            style = MaterialTheme.typography.labelSmall,
                            color = palette.spatialBlue,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Alessandro Lupi — LinkVibes",
                            style = MaterialTheme.typography.titleSmall,
                            color = palette.inkPrimary,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Rilievo ambienti con ARCore, planimetrie 2D quotate e modelli 3D locali.",
                            style = MaterialTheme.typography.bodySmall,
                            color = palette.inkSecondary
                        )
                    }
                }

                CreditsLinkRow(
                    icon = Icons.Outlined.Public,
                    title = "Scheda GROMA",
                    subtitle = "linkvibes.netlify.app/groma/",
                    onClick = { openUrlSafely("https://linkvibes.netlify.app/groma/") }
                )
                CreditsLinkRow(
                    icon = Icons.Outlined.Language,
                    title = "Portfolio LinkVibes",
                    subtitle = "linkvibes.netlify.app",
                    onClick = { openUrlSafely("https://linkvibes.netlify.app/") }
                )
                CreditsLinkRow(
                    icon = Icons.Outlined.Code,
                    title = "Repository GitHub",
                    subtitle = "github.com/BlockRockAdmin/groma-ar",
                    onClick = { openUrlSafely("https://github.com/BlockRockAdmin/groma-ar") }
                )
                CreditsLinkRow(
                    icon = Icons.Outlined.PrivacyTip,
                    title = "Privacy Policy",
                    subtitle = "linkvibes.netlify.app/groma/privacy/",
                    onClick = { openUrlSafely("https://linkvibes.netlify.app/groma/privacy/") }
                )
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
private fun CreditsLinkRow(
    icon: ImageVector,
    title: String,
    subtitle: String,
    onClick: () -> Unit
) {
    val palette = SpatialColors.current
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .springBounce(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        color = palette.canvasBg,
        border = BorderStroke(0.6.dp, palette.hairline)
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = palette.spatialBlue,
                modifier = Modifier.size(18.dp)
            )
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.labelLarge,
                    color = palette.inkPrimary,
                    fontWeight = FontWeight.SemiBold
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = palette.inkSecondary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Icon(
                imageVector = Icons.AutoMirrored.Outlined.OpenInNew,
                contentDescription = null,
                tint = palette.inkTertiary,
                modifier = Modifier.size(15.dp)
            )
        }
    }
}

@Composable
private fun NewProjectDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    val palette = SpatialColors.current
    var name by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = palette.surfacePure,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Nuovo Progetto Casa", color = palette.inkPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Nome immobile") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
                OutlinedTextField(
                    value = subtitle,
                    onValueChange = { subtitle = it },
                    label = { Text("Indirizzo o piano") },
                    singleLine = true,
                    shape = RoundedCornerShape(14.dp)
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onConfirm(name, subtitle) },
                shape = RoundedCornerShape(999.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = palette.spatialBlue,
                    contentColor = palette.onPrimaryAccent
                )
            ) { Text("Crea e Scansiona") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla", color = palette.inkSecondary) }
        }
    )
}

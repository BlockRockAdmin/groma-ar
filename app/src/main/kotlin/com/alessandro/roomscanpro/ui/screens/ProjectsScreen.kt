package com.alessandro.roomscanpro.ui.screens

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
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.HomeWork
import androidx.compose.material.icons.outlined.IosShare
import androidx.compose.material.icons.outlined.Map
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.alessandro.roomscanpro.domain.geometry.RoomGeometryEngine
import com.alessandro.roomscanpro.domain.model.HouseProject
import com.alessandro.roomscanpro.domain.model.RoomModel
import com.alessandro.roomscanpro.domain.model.UnitSystem
import com.alessandro.roomscanpro.ui.components.AnimatedMetricText
import com.alessandro.roomscanpro.ui.components.StaggeredSpringEntrance
import com.alessandro.roomscanpro.ui.components.springBounce
import com.alessandro.roomscanpro.ui.theme.SpatialColors
import com.alessandro.roomscanpro.ui.viewmodel.AppTab
import com.alessandro.roomscanpro.ui.viewmodel.RoomScanUiState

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
    onOpenExport: () -> Unit,
    onOpenWholeHouse2D: () -> Unit,
    onOpenWholeHouse3D: () -> Unit
) {
    val activeProject = state.activeProject
    var showNewProjectDialog by remember { mutableStateOf(false) }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .background(SpatialColors.CanvasBg),
        contentPadding = PaddingValues(start = 18.dp, end = 18.dp, top = 14.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        // Apple-style Editorial Header
        item {
            StaggeredSpringEntrance(index = 0) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(9.dp)
                                    .clip(CircleShape)
                                    .background(SpatialColors.SpatialBlue)
                            )
                            Spacer(Modifier.width(9.dp))
                            Text(
                                text = "GROMA",
                                style = MaterialTheme.typography.displaySmall,
                                color = SpatialColors.InkPrimary
                            )
                        }
                        Spacer(Modifier.height(2.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(
                                modifier = Modifier
                                    .size(6.dp)
                                    .clip(CircleShape)
                                    .background(SpatialColors.SageGreen)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                text = state.capabilities.activePipelineLabel,
                                style = MaterialTheme.typography.labelMedium,
                                color = SpatialColors.InkSecondary
                            )
                        }
                    }

                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Surface(
                            modifier = Modifier.springBounce(onClick = onToggleUnits),
                            shape = RoundedCornerShape(999.dp),
                            color = SpatialColors.SurfacePure,
                            shadowElevation = 2.dp,
                            border = BorderStroke(0.6.dp, SpatialColors.Hairline)
                        ) {
                            Text(
                                text = if (state.unitSystem == UnitSystem.METRIC) "m²" else "ft²",
                                style = MaterialTheme.typography.labelMedium,
                                color = SpatialColors.InkPrimary,
                                modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp)
                            )
                        }
                        Surface(
                            modifier = Modifier.springBounce(onClick = onOpenExport),
                            shape = CircleShape,
                            color = SpatialColors.SurfacePure,
                            shadowElevation = 2.dp,
                            border = BorderStroke(0.6.dp, SpatialColors.Hairline)
                        ) {
                            Icon(
                                imageVector = Icons.Outlined.IosShare,
                                contentDescription = "Esporta",
                                tint = SpatialColors.SpatialBlue,
                                modifier = Modifier.padding(9.dp).size(19.dp)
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
                            color = if (selected) SpatialColors.SpatialBlue else SpatialColors.SurfacePure,
                            shadowElevation = if (selected) 4.dp else 1.dp,
                            border = if (selected) null else BorderStroke(0.6.dp, SpatialColors.Hairline)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.HomeWork,
                                    contentDescription = null,
                                    tint = if (selected) SpatialColors.OnPrimaryAccent else SpatialColors.InkSecondary,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    text = proj.name,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (selected) SpatialColors.OnPrimaryAccent else SpatialColors.InkPrimary,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                    }

                    Surface(
                        modifier = Modifier.springBounce(onClick = { showNewProjectDialog = true }),
                        shape = RoundedCornerShape(999.dp),
                        color = SpatialColors.SurfaceTinted
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Icon(
                                Icons.Outlined.Add,
                                contentDescription = null,
                                tint = SpatialColors.SpatialBlue,
                                modifier = Modifier.size(15.dp)
                            )
                            Spacer(Modifier.width(4.dp))
                            Text(
                                text = "Nuova Casa",
                                style = MaterialTheme.typography.labelMedium,
                                color = SpatialColors.SpatialBlue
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
                            color = SpatialColors.InkPrimary
                        )
                        Surface(
                            modifier = Modifier.springBounce(onClick = onStartScan),
                            shape = RoundedCornerShape(999.dp),
                            color = SpatialColors.SurfaceTinted
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(
                                    Icons.Outlined.Add,
                                    contentDescription = null,
                                    tint = SpatialColors.SpatialBlue,
                                    modifier = Modifier.size(15.dp)
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(
                                    text = "Scansiona",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = SpatialColors.SpatialBlue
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
                        color = SpatialColors.SurfacePure,
                        shadowElevation = 4.dp
                    ) {
                        Column(
                            modifier = Modifier.padding(28.dp).fillMaxWidth(),
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(56.dp)
                                    .clip(CircleShape)
                                    .background(SpatialColors.SurfaceTinted),
                                contentAlignment = Alignment.Center
                            ) {
                                Icon(
                                    Icons.Outlined.Sensors,
                                    contentDescription = null,
                                    tint = SpatialColors.SpatialBlue,
                                    modifier = Modifier.size(28.dp)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            Text("Pronto per il primo rilievo", style = MaterialTheme.typography.titleMedium)
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "Apri lo Scanner AR per rilevare pareti, finestre e creare il modello 3D.",
                                style = MaterialTheme.typography.bodyMedium,
                                color = SpatialColors.InkSecondary
                            )
                            Spacer(Modifier.height(16.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                Button(
                                    onClick = onStartScan,
                                    shape = RoundedCornerShape(999.dp),
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = SpatialColors.SpatialBlue,
                                        contentColor = SpatialColors.OnPrimaryAccent
                                    )
                                ) {
                                    Text("Avvia Scanner")
                                }
                                TextButton(onClick = onRestoreDemo) {
                                    Text("Carica Demo", color = SpatialColors.SpatialBlue)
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
                            onDelete = { onDeleteRoom(room.id) }
                        )
                    }
                }
            }
        }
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
}

@Composable
private fun AppleHouseHeroCard(
    project: HouseProject,
    unitSystem: UnitSystem,
    onStartScan: () -> Unit,
    onOpenWholeHouse2D: () -> Unit,
    onOpenWholeHouse3D: () -> Unit
) {
    val metrics = remember(project) { RoomGeometryEngine.computeHouseMetrics(project) }
    val areaVal = if (unitSystem == UnitSystem.METRIC) metrics.totalFloorAreaSqm else metrics.totalFloorAreaSqm * 10.76391f
    val wallVal = if (unitSystem == UnitSystem.METRIC) metrics.totalNetWallAreaSqm else metrics.totalNetWallAreaSqm * 10.76391f

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .shadow(
                elevation = 12.dp,
                shape = RoundedCornerShape(26.dp),
                ambientColor = SpatialColors.ShadowTint,
                spotColor = SpatialColors.ShadowTint
            ),
        shape = RoundedCornerShape(26.dp),
        color = SpatialColors.SurfacePure,
        border = BorderStroke(0.8.dp, SpatialColors.Hairline)
    ) {
        Column(
            modifier = Modifier
                .background(
                    Brush.linearGradient(
                        colors = listOf(Color(0xFF121622), Color(0xFF0A0C11))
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
                        color = SpatialColors.InkPrimary
                    )
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = project.subtitle,
                        style = MaterialTheme.typography.bodyMedium,
                        color = SpatialColors.InkSecondary
                    )
                }

                Column(horizontalAlignment = Alignment.End) {
                    AnimatedMetricText(
                        targetValue = areaVal,
                        suffix = unitSystem.areaSuffix,
                        decimals = 1,
                        style = MaterialTheme.typography.headlineMedium,
                        color = SpatialColors.SpatialBlue
                    )
                    Text(
                        text = "Superficie netta",
                        style = MaterialTheme.typography.labelSmall,
                        color = SpatialColors.InkTertiary
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Clean Soft Inset Metrics Strip
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                SoftMetricBox(
                    label = "Pareti Nette",
                    modifier = Modifier.weight(1f)
                ) {
                    AnimatedMetricText(
                        targetValue = wallVal,
                        suffix = unitSystem.areaSuffix,
                        decimals = 0,
                        style = MaterialTheme.typography.titleMedium,
                        color = SpatialColors.InkPrimary
                    )
                }
                SoftMetricBox(
                    label = "Pittura (2m)",
                    modifier = Modifier.weight(1f)
                ) {
                    AnimatedMetricText(
                        targetValue = metrics.totalPaintLitersTwoCoats,
                        suffix = "L",
                        decimals = 1,
                        style = MaterialTheme.typography.titleMedium,
                        color = SpatialColors.InkPrimary
                    )
                }
                SoftMetricBox(
                    label = "Infissi",
                    modifier = Modifier.weight(1f)
                ) {
                    Text(
                        text = "${metrics.totalDoors}P · ${metrics.totalWindows}F",
                        style = MaterialTheme.typography.titleMedium,
                        color = SpatialColors.InkPrimary
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // Tactile Apple Pill CTAs
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    modifier = Modifier
                        .weight(1.25f)
                        .springBounce(onClick = onStartScan),
                    shape = RoundedCornerShape(16.dp),
                    color = SpatialColors.SpatialBlue,
                    shadowElevation = 4.dp
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 12.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.CameraAlt,
                            contentDescription = null,
                            tint = SpatialColors.OnPrimaryAccent,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = "Scansiona",
                            style = MaterialTheme.typography.labelMedium,
                            color = SpatialColors.OnPrimaryAccent,
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .springBounce(onClick = onOpenWholeHouse2D),
                    shape = RoundedCornerShape(16.dp),
                    color = SpatialColors.SurfaceSoft
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Outlined.Map,
                            contentDescription = null,
                            tint = SpatialColors.InkPrimary,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "Pianta",
                            style = MaterialTheme.typography.labelMedium,
                            color = SpatialColors.InkPrimary
                        )
                    }
                }

                Surface(
                    modifier = Modifier
                        .weight(1f)
                        .springBounce(onClick = onOpenWholeHouse3D),
                    shape = RoundedCornerShape(16.dp),
                    color = SpatialColors.SurfaceTinted
                ) {
                    Row(
                        modifier = Modifier.padding(vertical = 12.dp, horizontal = 10.dp),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Rounded.ViewInAr,
                            contentDescription = null,
                            tint = SpatialColors.SpatialBlue,
                            modifier = Modifier.size(17.dp)
                        )
                        Spacer(Modifier.width(5.dp))
                        Text(
                            text = "3D",
                            style = MaterialTheme.typography.labelMedium,
                            color = SpatialColors.SpatialBlue
                        )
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
    Surface(
        modifier = modifier,
        shape = RoundedCornerShape(14.dp),
        color = SpatialColors.CanvasBg
    ) {
        Column(modifier = Modifier.padding(horizontal = 11.dp, vertical = 10.dp)) {
            Text(label, style = MaterialTheme.typography.labelSmall, color = SpatialColors.InkSecondary)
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
    val metrics = remember(room) { RoomGeometryEngine.computeRoomMetrics(room) }
    val accent = Color(room.category.accentColorHex)

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .springBounce(pressedScale = 0.98f, onClick = onOpen2D)
            .shadow(
                elevation = if (isSelected) 8.dp else 4.dp,
                shape = RoundedCornerShape(22.dp),
                ambientColor = SpatialColors.ShadowTint,
                spotColor = SpatialColors.ShadowTint
            ),
        shape = RoundedCornerShape(22.dp),
        color = SpatialColors.SurfacePure,
        border = if (isSelected) BorderStroke(1.2.dp, accent.copy(alpha = 0.45f)) else null
    ) {
        Row(
            modifier = Modifier.padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            // Architectural Paper Mini Blueprint
            Surface(
                modifier = Modifier.size(62.dp),
                shape = RoundedCornerShape(15.dp),
                color = accent.copy(alpha = 0.08f)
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
                        drawPath(path, color = accent.copy(alpha = 0.22f))
                        drawPath(path, color = accent, style = Stroke(width = 3.2f, join = StrokeJoin.Round))
                    }
                }
            }

            Spacer(Modifier.width(14.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = room.name,
                    style = MaterialTheme.typography.titleMedium,
                    color = SpatialColors.InkPrimary,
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
                        color = SpatialColors.InkSecondary
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "Perim. ${RoomGeometryEngine.formatLength(metrics.perimeterMeters, unitSystem)} · ${metrics.doorCount} porte, ${metrics.windowCount} finestre",
                    style = MaterialTheme.typography.labelSmall,
                    color = SpatialColors.InkTertiary,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Surface(
                    modifier = Modifier.springBounce(onClick = onOpen3D),
                    shape = CircleShape,
                    color = SpatialColors.SurfaceTinted
                ) {
                    Icon(
                        Icons.Outlined.ViewInAr,
                        contentDescription = "Apri 3D",
                        tint = SpatialColors.SpatialBlue,
                        modifier = Modifier.padding(8.dp).size(19.dp)
                    )
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        Icons.Outlined.DeleteOutline,
                        contentDescription = "Elimina",
                        tint = SpatialColors.InkTertiary,
                        modifier = Modifier.size(19.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun NewProjectDialog(
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit
) {
    var name by remember { mutableStateOf("") }
    var subtitle by remember { mutableStateOf("") }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SpatialColors.SurfacePure,
        shape = RoundedCornerShape(24.dp),
        title = { Text("Nuovo Progetto Casa", color = SpatialColors.InkPrimary) },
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
                    containerColor = SpatialColors.SpatialBlue,
                    contentColor = SpatialColors.OnPrimaryAccent
                )
            ) { Text("Crea e Scansiona") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Annulla", color = SpatialColors.InkSecondary) }
        }
    )
}

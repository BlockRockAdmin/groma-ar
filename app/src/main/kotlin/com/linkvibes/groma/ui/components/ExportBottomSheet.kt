package com.linkvibes.groma.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Code
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Map
import androidx.compose.material.icons.outlined.ViewInAr
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import com.linkvibes.groma.data.ExportFormat
import com.linkvibes.groma.data.ExportResult
import com.linkvibes.groma.ui.theme.SpatialColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExportBottomSheet(
    projectName: String,
    selectedRoomName: String?,
    lastExport: ExportResult?,
    onDismiss: () -> Unit,
    onExport: (ExportFormat, Boolean) -> Unit
) {
    val palette = SpatialColors.current
    var onlyRoom by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        containerColor = palette.surfacePure,
        contentColor = palette.inkPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                text = "Esporta Rilievo",
                style = MaterialTheme.typography.titleLarge,
                color = palette.inkPrimary
            )
            Text(
                text = "Condividi modelli 3D, planimetrie CAD o computo metrico di $projectName",
                style = MaterialTheme.typography.bodyMedium,
                color = palette.inkSecondary
            )

            if (selectedRoomName != null) {
                SpatialSegmentedControl(
                    options = listOf("Casa Intera", "Solo $selectedRoomName"),
                    selectedIndex = if (onlyRoom) 1 else 0,
                    onSelect = { onlyRoom = it == 1 },
                    modifier = Modifier.fillMaxWidth()
                )
            }

            ExportFormatRow(
                format = ExportFormat.OBJ,
                icon = Icons.Outlined.ViewInAr,
                accent = palette.spatialBlue,
                onClick = { onExport(ExportFormat.OBJ, onlyRoom) }
            )
            ExportFormatRow(
                format = ExportFormat.SVG,
                icon = Icons.Outlined.Map,
                accent = palette.sageGreen,
                onClick = { onExport(ExportFormat.SVG, onlyRoom) }
            )
            ExportFormatRow(
                format = ExportFormat.REPORT,
                icon = Icons.Outlined.Description,
                accent = palette.warmOak,
                onClick = { onExport(ExportFormat.REPORT, onlyRoom) }
            )
            ExportFormatRow(
                format = ExportFormat.JSON,
                icon = Icons.Outlined.Code,
                accent = palette.softIris,
                onClick = { onExport(ExportFormat.JSON, onlyRoom) }
            )

            if (lastExport != null) {
                Spacer(Modifier.height(2.dp))
                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = palette.sageGreen.copy(alpha = 0.14f),
                    border = BorderStroke(0.8.dp, palette.sageGreen.copy(alpha = 0.35f))
                ) {
                    Text(
                        text = "Salvato: ${lastExport.file.name} (${lastExport.sizeBytes} byte)",
                        style = MaterialTheme.typography.labelMedium,
                        color = palette.sageGreen,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun ExportFormatRow(
    format: ExportFormat,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    accent: Color,
    onClick: () -> Unit
) {
    val palette = SpatialColors.current
    Surface(
        modifier = Modifier.springBounce(onClick = onClick),
        shape = RoundedCornerShape(18.dp),
        color = palette.canvasBg
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = accent.copy(alpha = 0.15f)
            ) {
                Icon(icon, contentDescription = null, tint = accent, modifier = Modifier.padding(9.dp).size(22.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(format.titleIt, style = MaterialTheme.typography.titleMedium, color = palette.inkPrimary)
                Text(format.subtitleIt, style = MaterialTheme.typography.labelSmall, color = palette.inkSecondary)
            }
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = palette.surfacePure
            ) {
                Text(
                    text = ".${format.extension.uppercase()}",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent,
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 4.dp)
                )
            }
        }
    }
}

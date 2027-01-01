package com.alessandro.roomscanpro.data

import android.content.Context
import android.content.Intent
import androidx.core.content.FileProvider
import com.alessandro.roomscanpro.BuildConfig
import java.io.File

enum class ExportFormat(
    val extension: String,
    val mimeType: String,
    val titleIt: String,
    val subtitleIt: String
) {
    OBJ("obj", "text/plain", "Modello 3D Wavefront (.OBJ)", "Compatibile con Blender, SketchUp, AutoCAD, MeshLab"),
    SVG("svg", "image/svg+xml", "Planimetria Vettoriale CAD (.SVG)", "Scala metrica precisa con quote, porte e finestre"),
    REPORT("txt", "text/plain", "Computo Metrico & Pittura (.TXT)", "Superfici calpestabili, pareti nette, stima litri pittura"),
    JSON("json", "application/json", "Backup Progetto Completo (.JSON)", "Dati geometrici completi riutilizzabili")
}

data class ExportResult(
    val file: File,
    val format: ExportFormat,
    val sizeBytes: Long
)

object ExportManager {

    fun writeExportFile(
        context: Context,
        projectName: String,
        format: ExportFormat,
        content: String
    ): ExportResult {
        val dir = File(context.filesDir, "exports").apply { mkdirs() }
        val safeBase = projectName
            .lowercase()
            .replace(Regex("[^a-z0-9]+"), "_")
            .trim('_')
            .ifBlank { "roomscan" }
        val file = File(dir, "${safeBase}.${format.extension}")
        file.writeText(content)
        return ExportResult(
            file = file,
            format = format,
            sizeBytes = file.length()
        )
    }

    fun shareExportFile(context: Context, result: ExportResult) {
        val uri = FileProvider.getUriForFile(
            context,
            "${BuildConfig.APPLICATION_ID}.fileprovider",
            result.file
        )
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = result.format.mimeType
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_SUBJECT, "RoomScan Pro — ${result.file.name}")
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        val chooser = Intent.createChooser(intent, "Condividi ${result.format.titleIt}")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(chooser)
    }
}

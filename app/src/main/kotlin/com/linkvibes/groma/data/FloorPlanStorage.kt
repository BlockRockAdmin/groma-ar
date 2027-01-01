package com.linkvibes.groma.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.pdf.PdfRenderer
import android.media.ExifInterface
import android.net.Uri
import com.linkvibes.groma.domain.geometry.FloorPlanOverlayMath
import com.linkvibes.groma.domain.model.Point2D
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

sealed interface FloorPlanLoadResult {
    data class Success(val bitmap: Bitmap) : FloorPlanLoadResult
    data class Error(val messageIt: String) : FloorPlanLoadResult
}

sealed interface PdfInspectResult {
    data class Success(val pageCount: Int) : PdfInspectResult
    data class Error(val messageIt: String) : PdfInspectResult
}

/**
 * Local-only storage and image/PDF processor for background floor plans (Tappa A):
 * - Uses Photo Picker / OpenDocument content URIs (zero extra permissions, zero network).
 * - Respects EXIF orientation and downscales to max 2048 px on the longest side.
 * - Perspective rectification via Matrix.setPolyToPoly from 4 user-tapped corners.
 * - Stores files strictly in context.filesDir/floorplans/ and cleans them up with rooms/projects.
 */
object FloorPlanStorage {

    private const val DIR_NAME = "floorplans"

    private fun floorPlansDir(context: Context): File =
        File(context.filesDir, DIR_NAME).apply { if (!exists()) mkdirs() }

    fun fileForName(context: Context, fileName: String): File =
        File(floorPlansDir(context), File(fileName).name)

    /**
     * Decodes a Photo Picker image URI respecting EXIF orientation and capping at 2048 px.
     */
    fun loadImageFromUri(context: Context, uri: Uri): FloorPlanLoadResult {
        val resolver = context.contentResolver
        return try {
            val exifOrientation = runCatching {
                resolver.openInputStream(uri)?.use { stream ->
                    ExifInterface(stream).getAttributeInt(
                        ExifInterface.TAG_ORIENTATION,
                        ExifInterface.ORIENTATION_NORMAL
                    )
                } ?: ExifInterface.ORIENTATION_NORMAL
            }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

            val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val openedBounds = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOpts)
                true
            } ?: false
            if (!openedBounds || boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) {
                return FloorPlanLoadResult.Error("Immagine non valida o file rovinato.")
            }

            val sampleSize = FloorPlanOverlayMath.computeInSampleSize(
                width = boundsOpts.outWidth,
                height = boundsOpts.outHeight,
                maxSidePx = FloorPlanOverlayMath.MAX_IMAGE_SIDE_PX
            )
            val decodeOpts = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }
            val decoded = resolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOpts)
            } ?: return FloorPlanLoadResult.Error("Impossibile decodificare l'immagine selezionata.")

            val oriented = applyExifOrientation(decoded, exifOrientation)
            if (oriented !== decoded) decoded.recycle()

            val finalBitmap = downscaleIfNeeded(oriented, FloorPlanOverlayMath.MAX_IMAGE_SIDE_PX)
            if (finalBitmap !== oriented) oriented.recycle()

            FloorPlanLoadResult.Success(finalBitmap)
        } catch (_: OutOfMemoryError) {
            FloorPlanLoadResult.Error("Immagine troppo grande per la memoria disponibile.")
        } catch (_: Exception) {
            FloorPlanLoadResult.Error("Impossibile aprire l'immagine: file rovinato o formato non supportato.")
        }
    }

    /**
     * Inspects a PDF URI opened via OpenDocument to count its pages.
     */
    fun inspectPdfPageCount(context: Context, uri: Uri): PdfInspectResult {
        return try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return PdfInspectResult.Error("Impossibile leggere il file PDF selezionato.")
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    val count = renderer.pageCount
                    if (count <= 0) {
                        PdfInspectResult.Error("Il PDF selezionato non contiene pagine.")
                    } else {
                        PdfInspectResult.Success(count)
                    }
                }
            }
        } catch (_: SecurityException) {
            PdfInspectResult.Error("Il PDF è protetto da password e non può essere aperto.")
        } catch (_: Exception) {
            PdfInspectResult.Error("File PDF rovinato o non supportato.")
        }
    }

    /**
     * Renders [pageIndex] of a PDF URI onto a white ARGB_8888 bitmap capped at [maxSidePx].
     */
    fun renderPdfPage(
        context: Context,
        uri: Uri,
        pageIndex: Int,
        maxSidePx: Int = FloorPlanOverlayMath.MAX_IMAGE_SIDE_PX
    ): FloorPlanLoadResult {
        return try {
            val pfd = context.contentResolver.openFileDescriptor(uri, "r")
                ?: return FloorPlanLoadResult.Error("Impossibile leggere il file PDF selezionato.")
            pfd.use { descriptor ->
                PdfRenderer(descriptor).use { renderer ->
                    if (pageIndex !in 0 until renderer.pageCount) {
                        return FloorPlanLoadResult.Error("Numero di pagina PDF non valido.")
                    }
                    renderer.openPage(pageIndex).use { page ->
                        val srcW = page.width.coerceAtLeast(1)
                        val srcH = page.height.coerceAtLeast(1)
                        // Render at crisp vector resolution up to maxSidePx (never exceeding 2048 px)
                        val targetScale = (maxSidePx.toFloat() / maxOf(srcW, srcH).toFloat()).coerceAtMost(3.0f)
                        val outW = (srcW * targetScale).toInt().coerceIn(1, maxSidePx)
                        val outH = (srcH * targetScale).toInt().coerceIn(1, maxSidePx)
                        val bitmap = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
                        bitmap.eraseColor(Color.WHITE)
                        page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                        FloorPlanLoadResult.Success(bitmap)
                    }
                }
            }
        } catch (_: SecurityException) {
            FloorPlanLoadResult.Error("Il PDF è protetto da password e non può essere aperto.")
        } catch (_: OutOfMemoryError) {
            FloorPlanLoadResult.Error("Pagina PDF troppo grande per la memoria disponibile.")
        } catch (_: Exception) {
            FloorPlanLoadResult.Error("Impossibile renderizzare la pagina PDF: file rovinato o non supportato.")
        }
    }

    /**
     * Straightens a skewed floor plan photo using [Matrix.setPolyToPoly] from 4 user-tapped sheet corners.
     */
    fun rectifyPerspective(source: Bitmap, rawQuadCornersPx: List<Point2D>): Bitmap? {
        val ordered = FloorPlanOverlayMath.orderQuadCornersClockwise(rawQuadCornersPx) ?: return null
        val (outW, outH) = FloorPlanOverlayMath.computeRectifiedOutputSize(
            orderedQuad = ordered,
            maxSidePx = FloorPlanOverlayMath.MAX_IMAGE_SIDE_PX
        ) ?: return null

        val src = floatArrayOf(
            ordered[0].x, ordered[0].y,
            ordered[1].x, ordered[1].y,
            ordered[2].x, ordered[2].y,
            ordered[3].x, ordered[3].y
        )
        val dst = floatArrayOf(
            0f, 0f,
            outW.toFloat(), 0f,
            outW.toFloat(), outH.toFloat(),
            0f, outH.toFloat()
        )
        val matrix = Matrix()
        if (!matrix.setPolyToPoly(src, 0, dst, 0, 4)) return null

        return try {
            val rectified = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)
            rectified.eraseColor(Color.WHITE)
            val canvas = Canvas(rectified)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(source, matrix, paint)
            rectified
        } catch (_: OutOfMemoryError) {
            null
        }
    }

    /**
     * Saves the processed floor plan strictly inside context.filesDir/floorplans/ as JPEG.
     */
    fun saveFloorPlanBitmap(context: Context, bitmap: Bitmap): String? {
        return try {
            val fileName = "plan_${UUID.randomUUID()}.jpg"
            val outFile = fileForName(context, fileName)
            FileOutputStream(outFile).use { fos ->
                bitmap.compress(Bitmap.CompressFormat.JPEG, 90, fos)
            }
            fileName
        } catch (_: Exception) {
            null
        }
    }

    fun loadSavedFloorPlanBitmap(context: Context, fileName: String): Bitmap? {
        return try {
            val file = fileForName(context, fileName)
            if (!file.exists()) return null
            BitmapFactory.decodeFile(file.absolutePath)
        } catch (_: Exception) {
            null
        }
    }

    fun deleteFloorPlanFile(context: Context, fileName: String?) {
        if (fileName.isNullOrBlank()) return
        runCatching {
            val file = fileForName(context, fileName)
            if (file.exists()) file.delete()
        }
    }

    /**
     * Deletes any files in `filesDir/floorplans/` not referenced by [referencedFileNames].
     * Called on startup after loading projects and whenever demo rooms are reloaded so crashes
     * or interrupted edits never leave orphan JPEGs behind.
     */
    fun deleteOrphanFloorPlanFiles(context: Context, referencedFileNames: Set<String>): Int =
        deleteOrphanFilesInDir(floorPlansDir(context), referencedFileNames)

    internal fun deleteOrphanFilesInDir(dir: File, referencedFileNames: Set<String>): Int {
        if (!dir.exists() || !dir.isDirectory) return 0
        val keep = referencedFileNames.map { File(it).name }.toSet()
        var deleted = 0
        dir.listFiles()?.forEach { file ->
            if (file.isFile && file.name !in keep) {
                if (runCatching { file.delete() }.getOrDefault(false)) {
                    deleted++
                }
            }
        }
        return deleted
    }

    private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
        val spec = FloorPlanOverlayMath.exifTransformSpec(orientation)
        if (spec.rotationDeg == 0f && spec.postScaleX == 1f && spec.postScaleY == 1f) {
            return bitmap
        }
        val m = Matrix()
        if (spec.rotationDeg != 0f) {
            m.postRotate(spec.rotationDeg)
        }
        if (spec.postScaleX != 1f || spec.postScaleY != 1f) {
            m.postScale(spec.postScaleX, spec.postScaleY)
        }
        return runCatching {
            Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
        }.getOrDefault(bitmap)
    }

    private fun downscaleIfNeeded(bitmap: Bitmap, maxSidePx: Int): Bitmap {
        val (targetW, targetH) = FloorPlanOverlayMath.computeDownsampleDimensions(
            width = bitmap.width,
            height = bitmap.height,
            maxSidePx = maxSidePx
        )
        if (targetW == bitmap.width && targetH == bitmap.height) return bitmap
        return Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
    }
}

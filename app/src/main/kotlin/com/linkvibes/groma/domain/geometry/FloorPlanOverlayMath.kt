package com.linkvibes.groma.domain.geometry

import com.linkvibes.groma.domain.model.FloorPlanReference
import com.linkvibes.groma.domain.model.Point2D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

data class OverlayScreenRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

data class ExifTransformSpec(
    val rotationDeg: Float,
    val postScaleX: Float = 1f,
    val postScaleY: Float = 1f
)

sealed interface ScaleCalibrationResult {
    data class Valid(
        val metersPerPixelX: Float,
        val metersPerPixelY: Float,
        val mismatchRatio: Float
    ) : ScaleCalibrationResult {
        val averageMetersPerPixel: Float get() = (metersPerPixelX + metersPerPixelY) * 0.5f
        val mismatchPercent: Float get() = mismatchRatio * 100f
        val exceedsThreePercentWarning: Boolean get() = mismatchRatio > 0.03f
    }

    data class Invalid(val reasonIt: String) : ScaleCalibrationResult
}

/**
 * Pure JVM geometry and scaling helpers for Tappa A («Carica pianta» in Manual Drawing):
 * downsampling bounds, 4-corner sheet ordering, rectified output sizing, scale calibration,
 * grid rounding (1 cm with plan vs 10 cm without), and zoom/pan screen projection.
 */
object FloorPlanOverlayMath {

    const val MAX_IMAGE_SIDE_PX = 2048
    const val BASE_MANUAL_PX_PER_METER = 96f

    /**
     * Computes power-of-2 BitmapFactory inSampleSize so very large camera photos decode
     * safely without OOM before final scaling to [maxSidePx].
     */
    fun computeInSampleSize(width: Int, height: Int, maxSidePx: Int = MAX_IMAGE_SIDE_PX): Int {
        if (width <= 0 || height <= 0 || maxSidePx <= 0) return 1
        var sample = 1
        val longest = max(width, height)
        while (longest / (sample * 2) >= maxSidePx) {
            sample *= 2
        }
        return sample
    }

    /**
     * Computes aspect-preserving dimensions capped so max(w, h) <= [maxSidePx].
     * Never upscales images that are already within the cap.
     */
    fun computeDownsampleDimensions(
        width: Int,
        height: Int,
        maxSidePx: Int = MAX_IMAGE_SIDE_PX
    ): Pair<Int, Int> {
        if (width <= 0 || height <= 0) return 0 to 0
        val longest = max(width, height)
        if (longest <= maxSidePx) return width to height
        val scale = maxSidePx.toFloat() / longest.toFloat()
        val outW = (width * scale).roundToInt().coerceAtLeast(1)
        val outH = (height * scale).roundToInt().coerceAtLeast(1)
        return outW to outH
    }

    /**
     * Orders 4 user-tapped sheet corners into canonical image order:
     * `[topLeft, topRight, bottomRight, bottomLeft]` (screen/image coordinates: +X right, +Y down).
     * Returns null if fewer than 4 points, degenerate, or non-convex/self-intersecting.
     */
    fun orderQuadCornersClockwise(points: List<Point2D>): List<Point2D>? {
        if (points.size != 4) return null
        val cx = points.map { it.x }.average().toFloat()
        val cy = points.map { it.y }.average().toFloat()
        // Sort by polar angle around centroid (in +X right, +Y down, ascending atan2 is clockwise)
        val sorted = points.sortedBy { atan2((it.y - cy).toDouble(), (it.x - cx).toDouble()) }
        if (RoomGeometryEngine.hasSelfIntersection(sorted, closed = true)) return null
        if (RoomGeometryEngine.polygonArea(sorted) < 100f) return null

        // Rotate list so index 0 is the top-left corner (smallest x + y)
        val tlIdx = sorted.indices.minByOrNull { sorted[it].x + sorted[it].y } ?: return null
        val ordered = List(4) { i -> sorted[(tlIdx + i) % 4] }

        // Verify convexity: all 4 cross products must share the same sign
        var sign = 0f
        for (i in 0 until 4) {
            val a = ordered[i]
            val b = ordered[(i + 1) % 4]
            val c = ordered[(i + 2) % 4]
            val cross = (b.x - a.x) * (c.y - b.y) - (b.y - a.y) * (c.x - b.x)
            if (kotlin.math.abs(cross) < 1e-2f) return null
            if (sign == 0f) {
                sign = cross
            } else if (sign * cross < 0f) {
                return null
            }
        }
        return ordered
    }

    /**
     * Computes natural output dimensions `(outW, outH)` for perspective rectification of
     * [orderedQuad] (`[TL, TR, BR, BL]`), capped to [maxSidePx] on the longer side.
     */
    fun computeRectifiedOutputSize(
        orderedQuad: List<Point2D>,
        maxSidePx: Int = MAX_IMAGE_SIDE_PX
    ): Pair<Int, Int>? {
        if (orderedQuad.size != 4) return null
        val topW = hypot(orderedQuad[1].x - orderedQuad[0].x, orderedQuad[1].y - orderedQuad[0].y)
        val botW = hypot(orderedQuad[2].x - orderedQuad[3].x, orderedQuad[2].y - orderedQuad[3].y)
        val leftH = hypot(orderedQuad[3].x - orderedQuad[0].x, orderedQuad[3].y - orderedQuad[0].y)
        val rightH = hypot(orderedQuad[2].x - orderedQuad[1].x, orderedQuad[2].y - orderedQuad[1].y)
        val rawW = max(topW, botW).roundToInt()
        val rawH = max(leftH, rightH).roundToInt()
        if (rawW < 32 || rawH < 32) return null
        return computeDownsampleDimensions(rawW, rawH, maxSidePx)
    }

    /**
     * Computes isotropic meters per pixel from a single known wall (valid when the sheet has
     * no perspective distortion, e.g. PDF or flat capture).
     */
    fun computeMetersPerPixel(
        p1Px: Point2D,
        p2Px: Point2D,
        realDistanceMeters: Float
    ): Float? {
        if (!realDistanceMeters.isFinite() || realDistanceMeters < 0.10f || realDistanceMeters > 200.0f) {
            return null
        }
        val distPx = hypot(p2Px.x - p1Px.x, p2Px.y - p1Px.y)
        if (!distPx.isFinite() || distPx < 8f) return null
        val mPerPx = realDistanceMeters / distPx
        return if (mPerPx.isFinite() && mPerPx > 0f) mPerPx else null
    }

    /**
     * Solves independent X and Y metric scale factors `(sx, sy)` from two measurements on
     * (approximately) perpendicular walls after perspective rectification:
     *   dx1² * sx² + dy1² * sy² = L1²
     *   dx2² * sx² + dy2² * sy² = L2²
     *
     * Rejects nearly singular systems or non-positive sx²/sy² with
     * «Scegli due pareti perpendicolari».
     */
    fun solveAnisotropicScale(
        p1a: Point2D,
        p1b: Point2D,
        realLength1Meters: Float,
        p2a: Point2D,
        p2b: Point2D,
        realLength2Meters: Float
    ): ScaleCalibrationResult {
        if (!realLength1Meters.isFinite() || realLength1Meters < 0.10f || realLength1Meters > 200.0f ||
            !realLength2Meters.isFinite() || realLength2Meters < 0.10f || realLength2Meters > 200.0f
        ) {
            return ScaleCalibrationResult.Invalid("Inserisci due misure valide in metri.")
        }
        val dx1 = (p1b.x - p1a.x).toDouble()
        val dy1 = (p1b.y - p1a.y).toDouble()
        val dx2 = (p2b.x - p2a.x).toDouble()
        val dy2 = (p2b.y - p2a.y).toDouble()

        val dist1 = hypot(dx1, dy1)
        val dist2 = hypot(dx2, dy2)
        if (!dist1.isFinite() || dist1 < 8.0 || !dist2.isFinite() || dist2 < 8.0) {
            return ScaleCalibrationResult.Invalid("I due punti della parete sono troppo vicini.")
        }

        val a11 = dx1 * dx1
        val a12 = dy1 * dy1
        val a21 = dx2 * dx2
        val a22 = dy2 * dy2

        val r1 = a11 + a12
        val r2 = a21 + a22
        val det = a11 * a22 - a12 * a21
        val normDet = if (r1 > 0.0 && r2 > 0.0) abs(det) / (r1 * r2) else 0.0

        if (!det.isFinite() || normDet < 0.15) {
            return ScaleCalibrationResult.Invalid("Scegli due pareti perpendicolari")
        }

        val b1 = realLength1Meters.toDouble() * realLength1Meters.toDouble()
        val b2 = realLength2Meters.toDouble() * realLength2Meters.toDouble()

        val sxSq = (b1 * a22 - a12 * b2) / det
        val sySq = (a11 * b2 - b1 * a21) / det
        if (!sxSq.isFinite() || !sySq.isFinite() || sxSq <= 0.0 || sySq <= 0.0) {
            return ScaleCalibrationResult.Invalid("Scegli due pareti perpendicolari")
        }

        val sx = sqrt(sxSq).toFloat()
        val sy = sqrt(sySq).toFloat()
        if (!sx.isFinite() || !sy.isFinite() || sx <= 1e-6f || sy <= 1e-6f) {
            return ScaleCalibrationResult.Invalid("Scegli due pareti perpendicolari")
        }

        val ratio = max(sx, sy) / min(sx, sy)
        if (ratio > 10.0f) {
            return ScaleCalibrationResult.Invalid("Scegli due pareti perpendicolari")
        }

        val mismatchRatio = abs(sx - sy) / max(sx, sy)
        return ScaleCalibrationResult.Valid(
            metersPerPixelX = sx,
            metersPerPixelY = sy,
            mismatchRatio = mismatchRatio
        )
    }

    /**
     * Exact EXIF 1..8 orientation transform expressed as post-rotation (CW degrees in image space,
     * +X right, +Y down) followed by post-scale in destination coordinates:
     * - EXIF 5 (TRANSPOSE): postRotate(90) then postScale(-1, 1) -> (x, y) -> (y, x)
     * - EXIF 7 (TRANSVERSE): postRotate(270) then postScale(-1, 1) -> (x, y) -> (-y, -x)
     */
    fun exifTransformSpec(exifOrientation: Int): ExifTransformSpec = when (exifOrientation) {
        2 -> ExifTransformSpec(rotationDeg = 0f, postScaleX = -1f, postScaleY = 1f)     // FLIP_HORIZONTAL
        3 -> ExifTransformSpec(rotationDeg = 180f, postScaleX = 1f, postScaleY = 1f)    // ROTATE_180
        4 -> ExifTransformSpec(rotationDeg = 0f, postScaleX = 1f, postScaleY = -1f)     // FLIP_VERTICAL
        5 -> ExifTransformSpec(rotationDeg = 90f, postScaleX = -1f, postScaleY = 1f)    // TRANSPOSE: (x,y)->(y,x)
        6 -> ExifTransformSpec(rotationDeg = 90f, postScaleX = 1f, postScaleY = 1f)     // ROTATE_90: (x,y)->(-y,x)
        7 -> ExifTransformSpec(rotationDeg = 270f, postScaleX = -1f, postScaleY = 1f)   // TRANSVERSE: (x,y)->(-y,-x)
        8 -> ExifTransformSpec(rotationDeg = 270f, postScaleX = 1f, postScaleY = 1f)    // ROTATE_270: (x,y)->(y,-x)
        else -> ExifTransformSpec(rotationDeg = 0f, postScaleX = 1f, postScaleY = 1f)   // NORMAL
    }

    /**
     * Pure JVM mirror of Android Matrix `postRotate(deg); postScale(sx, sy)` on a point `(x, y)`
     * in image coordinates (+X right, +Y down) for unit testing EXIF tags 1..8.
     */
    fun applyExifTransformToPoint(point: Point2D, exifOrientation: Int): Point2D {
        val spec = exifTransformSpec(exifOrientation)
        val rad = spec.rotationDeg * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        // CW rotation in +X right, +Y down: (x', y') = (x*cos - y*sin, x*sin + y*cos)
        val rx = point.x * c - point.y * s
        val ry = point.x * s + point.y * c
        return Point2D(rx * spec.postScaleX, ry * spec.postScaleY)
    }

    /**
     * Manual grid rounding rule (Tappa A #6):
     * - With a background floor plan loaded: rounds to 1 cm (0.01 m).
     * - Without a background floor plan: rounds to 10 cm (0.10 m).
     */
    fun snapManualGridCoordinate(rawMeters: Float, hasBackgroundPlan: Boolean): Float =
        if (hasBackgroundPlan) {
            (rawMeters * 100f).roundToInt() / 100f
        } else {
            (rawMeters * 10f).roundToInt() / 10f
        }

    /**
     * Projects the calibrated floor plan image onto the Manual Drawing canvas using independent
     * X and Y metric scale factors (`metersPerPixelX`, `metersPerPixelY`) so rectified photos
     * render with true proportions and stay locked to zoom (`96f * zoom`) and pan (`originX, originY`).
     */
    fun computeOverlayScreenRect(
        imageWidthPx: Int,
        imageHeightPx: Int,
        metersPerPixelX: Float,
        metersPerPixelY: Float,
        pxPerMeter: Float,
        originX: Float,
        originY: Float
    ): OverlayScreenRect {
        val screenW = imageWidthPx * metersPerPixelX * pxPerMeter
        val screenH = imageHeightPx * metersPerPixelY * pxPerMeter
        return OverlayScreenRect(
            left = originX - screenW * 0.5f,
            top = originY - screenH * 0.5f,
            width = screenW,
            height = screenH
        )
    }

    /**
     * Maps a pixel coordinate `(u, v)` on a saved background floor plan into the saved room's
     * local metric coordinates, applying the exact `(rotationDeg, offsetX, offsetY)` recorded when
     * `alignRoomToFirstWallAxesWithTransform` rotated and normalized the room on save.
     */
    fun planPixelToRoomMeters(pixel: Point2D, reference: FloorPlanReference): Point2D {
        val sx = reference.effectiveMetersPerPixelX.toDouble()
        val sy = reference.effectiveMetersPerPixelY.toDouble()
        val planX = (pixel.x.toDouble() - reference.imageWidthPx * 0.5) * sx
        val planY = (pixel.y.toDouble() - reference.imageHeightPx * 0.5) * sy
        val rad = reference.rotationDeg.toDouble() * PI / 180.0
        val cosR = cos(rad)
        val sinR = sin(rad)
        val rx = planX * cosR - planY * sinR + reference.offsetX.toDouble()
        val ry = planX * sinR + planY * cosR + reference.offsetY.toDouble()
        return Point2D(rx.toFloat(), ry.toFloat())
    }

    /**
     * Inverse of [planPixelToRoomMeters]: maps a saved room corner `(x, y)` in meters back to its
     * exact pixel coordinate `(u, v)` on the saved background floor plan image.
     */
    fun roomMetersToPlanPixel(roomPoint: Point2D, reference: FloorPlanReference): Point2D? {
        val sx = reference.effectiveMetersPerPixelX.toDouble()
        val sy = reference.effectiveMetersPerPixelY.toDouble()
        if (sx <= 1e-9 || sy <= 1e-9) return null
        val tx = roomPoint.x.toDouble() - reference.offsetX.toDouble()
        val ty = roomPoint.y.toDouble() - reference.offsetY.toDouble()
        val rad = -reference.rotationDeg.toDouble() * PI / 180.0
        val cosR = cos(rad)
        val sinR = sin(rad)
        val planX = tx * cosR - ty * sinR
        val planY = tx * sinR + ty * cosR
        val u = planX / sx + reference.imageWidthPx * 0.5
        val v = planY / sy + reference.imageHeightPx * 0.5
        return Point2D(u.toFloat(), v.toFloat())
    }
}

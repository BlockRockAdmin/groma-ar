package com.linkvibes.groma.domain.geometry

import com.linkvibes.groma.domain.model.Point2D
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

data class OverlayScreenRect(
    val left: Float,
    val top: Float,
    val width: Float,
    val height: Float
)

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
     * Computes meters per pixel from two calibration points tapped on the floor plan image and
     * the real measured length in meters (e.g. longest wall).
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
     * Projects the calibrated floor plan image onto the Manual Drawing canvas so it stays
     * mathematically locked to zoom (`pxPerMeter = 96f * zoom`) and pan (`originX, originY`).
     */
    fun computeOverlayScreenRect(
        imageWidthPx: Int,
        imageHeightPx: Int,
        metersPerPixel: Float,
        pxPerMeter: Float,
        originX: Float,
        originY: Float
    ): OverlayScreenRect {
        val screenW = imageWidthPx * metersPerPixel * pxPerMeter
        val screenH = imageHeightPx * metersPerPixel * pxPerMeter
        return OverlayScreenRect(
            left = originX - screenW * 0.5f,
            top = originY - screenH * 0.5f,
            width = screenW,
            height = screenH
        )
    }
}

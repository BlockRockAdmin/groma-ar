package com.alessandro.roomscanpro.domain.geometry

import com.alessandro.roomscanpro.domain.model.Bounds2D
import com.alessandro.roomscanpro.domain.model.HouseMetrics
import com.alessandro.roomscanpro.domain.model.HouseProject
import com.alessandro.roomscanpro.domain.model.OpeningType
import com.alessandro.roomscanpro.domain.model.Point2D
import com.alessandro.roomscanpro.domain.model.RoomMetrics
import com.alessandro.roomscanpro.domain.model.RoomModel
import com.alessandro.roomscanpro.domain.model.SnapResult
import com.alessandro.roomscanpro.domain.model.UnitSystem
import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.math.sin

object RoomGeometryEngine {

    private const val METERS_TO_FEET = 3.28084f
    private const val SQM_TO_SQFT = 10.76391f
    private const val CBM_TO_CBFT = 35.31467f
    private const val PAINT_COVERAGE_SQM_PER_LITER_PER_COAT = 10.0f

    fun distance(a: Point2D, b: Point2D): Float = hypot(b.x - a.x, b.y - a.y)

    fun worldCorners(room: RoomModel): List<Point2D> =
        room.corners.map { Point2D(it.x + room.offsetX, it.y + room.offsetY) }

    fun signedPolygonArea(points: List<Point2D>): Float {
        if (points.size < 3) return 0f
        var sum = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            sum += (a.x.toDouble() * b.y.toDouble()) - (b.x.toDouble() * a.y.toDouble())
        }
        return (sum * 0.5).toFloat()
    }

    fun polygonArea(points: List<Point2D>): Float = abs(signedPolygonArea(points))

    fun polygonCentroid(points: List<Point2D>): Point2D {
        if (points.isEmpty()) return Point2D(0f, 0f)
        val signedArea = signedPolygonArea(points)
        if (abs(signedArea) < 1e-5f) {
            return Point2D(
                x = points.map { it.x }.average().toFloat(),
                y = points.map { it.y }.average().toFloat()
            )
        }
        var cx = 0.0
        var cy = 0.0
        for (i in points.indices) {
            val a = points[i]
            val b = points[(i + 1) % points.size]
            val cross = (a.x.toDouble() * b.y.toDouble()) - (b.x.toDouble() * a.y.toDouble())
            cx += (a.x + b.x) * cross
            cy += (a.y + b.y) * cross
        }
        val factor = 1.0 / (6.0 * signedArea.toDouble())
        return Point2D((cx * factor).toFloat(), (cy * factor).toFloat())
    }

    fun wallLengths(corners: List<Point2D>, closed: Boolean = true): List<Float> {
        if (corners.size < 2) return emptyList()
        val count = if (closed && corners.size >= 3) corners.size else corners.size - 1
        return List(count) { i ->
            distance(corners[i], corners[(i + 1) % corners.size])
        }
    }

    fun cornerAnglesDeg(corners: List<Point2D>): List<Float> {
        if (corners.size < 3) return emptyList()
        val n = corners.size
        return List(n) { i ->
            val prev = corners[(i - 1 + n) % n]
            val curr = corners[i]
            val next = corners[(i + 1) % n]
            val v1x = prev.x - curr.x
            val v1y = prev.y - curr.y
            val v2x = next.x - curr.x
            val v2y = next.y - curr.y
            val mag1 = hypot(v1x, v1y)
            val mag2 = hypot(v2x, v2y)
            if (mag1 < 1e-5f || mag2 < 1e-5f) {
                0f
            } else {
                val dot = ((v1x * v2x + v1y * v2y) / (mag1 * mag2)).coerceIn(-1f, 1f)
                (acos(dot.toDouble()) * 180.0 / PI).toFloat()
            }
        }
    }

    fun computeRoomMetrics(room: RoomModel): RoomMetrics {
        val area = polygonArea(room.corners)
        val lengths = wallLengths(room.corners, closed = true)
        val perimeter = lengths.sum()
        val volume = area * room.ceilingHeightMeters
        val grossWall = perimeter * room.ceilingHeightMeters
        val openingsArea = room.openings.sumOf { opening ->
            val wallLen = lengths.getOrNull(opening.wallIndex) ?: 0f
            val clampedW = opening.widthMeters.coerceAtMost(wallLen)
            val clampedH = opening.heightMeters.coerceAtMost(room.ceilingHeightMeters)
            (clampedW * clampedH).toDouble()
        }.toFloat()
        val netWall = (grossWall - openingsArea).coerceAtLeast(0f)
        // 2 coats standard interior paint
        val paintLiters = (netWall * 2f) / PAINT_COVERAGE_SQM_PER_LITER_PER_COAT
        val doors = room.openings.count { it.type == OpeningType.DOOR }
        val windows = room.openings.count { it.type == OpeningType.WINDOW }
        return RoomMetrics(
            floorAreaSqm = area,
            perimeterMeters = perimeter,
            volumeCubicMeters = volume,
            grossWallAreaSqm = grossWall,
            openingsAreaSqm = openingsArea,
            netWallAreaSqm = netWall,
            paintLitersTwoCoats = paintLiters,
            wallLengths = lengths,
            cornerAnglesDeg = cornerAnglesDeg(room.corners),
            doorCount = doors,
            windowCount = windows
        )
    }

    fun computeHouseMetrics(project: HouseProject): HouseMetrics {
        val roomMetrics = project.rooms.map { computeRoomMetrics(it) }
        return HouseMetrics(
            totalFloorAreaSqm = roomMetrics.sumOf { it.floorAreaSqm.toDouble() }.toFloat(),
            totalPerimeterMeters = roomMetrics.sumOf { it.perimeterMeters.toDouble() }.toFloat(),
            totalVolumeCubicMeters = roomMetrics.sumOf { it.volumeCubicMeters.toDouble() }.toFloat(),
            totalNetWallAreaSqm = roomMetrics.sumOf { it.netWallAreaSqm.toDouble() }.toFloat(),
            totalPaintLitersTwoCoats = roomMetrics.sumOf { it.paintLitersTwoCoats.toDouble() }.toFloat(),
            totalDoors = roomMetrics.sumOf { it.doorCount },
            totalWindows = roomMetrics.sumOf { it.windowCount },
            roomCount = project.rooms.size
        )
    }

    fun computeBounds(points: List<Point2D>): Bounds2D {
        if (points.isEmpty()) return Bounds2D(-2f, -2f, 2f, 2f)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (p in points) {
            if (p.x < minX) minX = p.x
            if (p.y < minY) minY = p.y
            if (p.x > maxX) maxX = p.x
            if (p.y > maxY) maxY = p.y
        }
        return Bounds2D(minX, minY, maxX, maxY)
    }

    fun computeHouseBounds(rooms: List<RoomModel>): Bounds2D {
        val allPoints = rooms.flatMap { worldCorners(it) }
        return computeBounds(allPoints)
    }

    /**
     * Architectural magnetic snapping:
     * 1) Closes polygon cleanly if near the first corner (>= 3 corners placed).
     * 2) Snaps wall angles to 0/45/90/135/180/225/270/315 deg within tolerance.
     * 3) Aligns candidate X or Y to the first corner's axis when closing a rectangular/L-shaped room.
     */
    fun snapCorner(
        candidate: Point2D,
        existingCorners: List<Point2D>,
        snapEnabled: Boolean,
        angleToleranceDeg: Float = 12f,
        closeSnapMeters: Float = 0.30f
    ): SnapResult {
        if (existingCorners.isEmpty()) return SnapResult(roundToCm(candidate))

        val first = existingCorners.first()
        if (existingCorners.size >= 3 && distance(candidate, first) <= closeSnapMeters) {
            return SnapResult(point = first, snappedToClose = true)
        }

        if (!snapEnabled) return SnapResult(roundToCm(candidate))

        val prev = existingCorners.last()
        val dx = candidate.x - prev.x
        val dy = candidate.y - prev.y
        val len = hypot(dx, dy)
        if (len < 0.05f) return SnapResult(roundToCm(candidate))

        val rawDeg = ((atan2(dy.toDouble(), dx.toDouble()) * 180.0 / PI) + 360.0) % 360.0
        val snapTargets = intArrayOf(0, 45, 90, 135, 180, 225, 270, 315, 360)
        var bestSnap: Int? = null
        var bestDiff = Double.MAX_VALUE
        for (target in snapTargets) {
            val diff = abs(rawDeg - target)
            if (diff <= angleToleranceDeg && diff < bestDiff) {
                bestDiff = diff
                bestSnap = target % 360
            }
        }

        var snappedX = candidate.x
        var snappedY = candidate.y
        if (bestSnap != null) {
            val rad = bestSnap * PI / 180.0
            snappedX = (prev.x + len * cos(rad)).toFloat()
            snappedY = (prev.y + len * sin(rad)).toFloat()
        }

        // Axis closure alignment with first vertex for crisp 90-degree final walls
        var aligned = false
        if (existingCorners.size >= 2) {
            if (abs(snappedX - first.x) <= 0.16f && (bestSnap == 0 || bestSnap == 180 || bestSnap == null)) {
                snappedX = first.x
                aligned = true
            }
            if (abs(snappedY - first.y) <= 0.16f && (bestSnap == 90 || bestSnap == 270 || bestSnap == null)) {
                snappedY = first.y
                aligned = true
            }
        }

        return SnapResult(
            point = roundToCm(Point2D(snappedX, snappedY)),
            snappedToClose = false,
            snappedAngleDeg = bestSnap,
            alignedToFirstAxis = aligned
        )
    }

    fun roundToCm(p: Point2D): Point2D =
        Point2D(
            x = (p.x * 100f).roundToInt() / 100f,
            y = (p.y * 100f).roundToInt() / 100f
        )

    /**
     * Adjusts the length of wall [wallIndex] cleanly by shifting endpoint (wallIndex + 1) along the wall vector.
     */
    fun updateWallLength(room: RoomModel, wallIndex: Int, newLengthMeters: Float): RoomModel {
        if (room.corners.size < 3 || wallIndex !in room.corners.indices) return room
        val clamped = newLengthMeters.coerceIn(0.40f, 30.0f)
        val n = room.corners.size
        val start = room.corners[wallIndex]
        val endIdx = (wallIndex + 1) % n
        val end = room.corners[endIdx]
        val dx = end.x - start.x
        val dy = end.y - start.y
        val currentLen = hypot(dx, dy)
        if (currentLen < 1e-4f) return room
        val deltaX = (dx / currentLen) * (clamped - currentLen)
        val deltaY = (dy / currentLen) * (clamped - currentLen)
        val updated = room.corners.toMutableList()
        updated[endIdx] = roundToCm(Point2D(end.x + deltaX, end.y + deltaY))
        // If room is a clean axis-aligned 4-corner rectangle, also shift the opposite parallel corner to preserve 90 deg angles
        if (n == 4) {
            val nextIdx = (endIdx + 1) % n
            val next = room.corners[nextIdx]
            val adjDx = next.x - end.x
            val adjDy = next.y - end.y
            val dot = abs(dx * adjDx + dy * adjDy) / (currentLen * hypot(adjDx, adjDy).coerceAtLeast(1e-4f))
            if (dot < 0.08f) {
                updated[nextIdx] = roundToCm(Point2D(next.x + deltaX, next.y + deltaY))
            }
        }
        return room.copy(corners = updated)
    }

    /**
     * Ensures polygon winding is counter-clockwise (positive signed area) for consistent 3D wall normals and ear-clipping.
     */
    fun ensureCounterClockwise(points: List<Point2D>): List<Point2D> {
        if (points.size < 3) return points
        return if (signedPolygonArea(points) < 0f) points.reversed() else points
    }

    /**
     * Robust Ear-Clipping triangulation for arbitrary simple (convex or concave) 2D polygons.
     * Returns triangles as triples of indices into the returned CCW vertex list.
     */
    fun triangulatePolygon(rawPoints: List<Point2D>): Pair<List<Point2D>, List<Triple<Int, Int, Int>>> {
        val pts = ensureCounterClockwise(rawPoints)
        if (pts.size < 3) return pts to emptyList()
        val indices = pts.indices.toMutableList()
        val triangles = mutableListOf<Triple<Int, Int, Int>>()
        var guard = 0
        val maxIterations = pts.size * pts.size * 2

        while (indices.size > 3 && guard < maxIterations) {
            guard++
            var earFound = false
            val m = indices.size
            for (i in 0 until m) {
                val iPrev = indices[(i - 1 + m) % m]
                val iCurr = indices[i]
                val iNext = indices[(i + 1) % m]
                val a = pts[iPrev]
                val b = pts[iCurr]
                val c = pts[iNext]

                // Convex vertex check in CCW polygon
                if (cross(a, b, c) <= 1e-6f) continue

                var containsOther = false
                for (j in indices) {
                    if (j == iPrev || j == iCurr || j == iNext) continue
                    if (pointInTriangle(pts[j], a, b, c)) {
                        containsOther = true
                        break
                    }
                }
                if (!containsOther) {
                    triangles.add(Triple(iPrev, iCurr, iNext))
                    indices.removeAt(i)
                    earFound = true
                    break
                }
            }
            if (!earFound) break
        }
        if (indices.size == 3) {
            triangles.add(Triple(indices[0], indices[1], indices[2]))
        }
        return pts to triangles
    }

    private fun cross(a: Point2D, b: Point2D, c: Point2D): Float =
        (b.x - a.x) * (c.y - a.y) - (b.y - a.y) * (c.x - a.x)

    private fun pointInTriangle(p: Point2D, a: Point2D, b: Point2D, c: Point2D): Boolean {
        val c1 = cross(a, b, p)
        val c2 = cross(b, c, p)
        val c3 = cross(c, a, p)
        return c1 >= -1e-5f && c2 >= -1e-5f && c3 >= -1e-5f
    }

    fun formatLength(meters: Float, unit: UnitSystem): String {
        val value = if (unit == UnitSystem.METRIC) meters else meters * METERS_TO_FEET
        return String.format(Locale.US, "%.2f %s", value, unit.lengthSuffix)
    }

    fun formatArea(sqm: Float, unit: UnitSystem): String {
        val value = if (unit == UnitSystem.METRIC) sqm else sqm * SQM_TO_SQFT
        return String.format(Locale.US, "%.1f %s", value, unit.areaSuffix)
    }

    fun formatVolume(cbm: Float, unit: UnitSystem): String {
        val value = if (unit == UnitSystem.METRIC) cbm else cbm * CBM_TO_CBFT
        return String.format(Locale.US, "%.1f %s", value, unit.volumeSuffix)
    }
}

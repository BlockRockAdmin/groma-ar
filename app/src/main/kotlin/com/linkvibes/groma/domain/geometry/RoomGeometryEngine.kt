package com.linkvibes.groma.domain.geometry

import com.linkvibes.groma.domain.model.Bounds2D
import com.linkvibes.groma.domain.model.HouseMetrics
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomMetrics
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.SnapResult
import com.linkvibes.groma.domain.model.UnitSystem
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
     * 3) Aligns candidate to the first corner's axes when closing a rectangular/L-shaped room.
     *
     * When [relativeToFirstWall] is true (ARCore mode), the room's reference coordinate frame
     * (u, v) is anchored to the first wall (corners[0] -> corners[1]) instead of ARCore's
     * arbitrary world axes, preventing wall distortion when the room is rotated relative to the
     * initial phone orientation. When false (Manual 2D drafting board), snapping aligns to the
     * 2D grid axes.
     */
    fun snapCorner(
        candidate: Point2D,
        existingCorners: List<Point2D>,
        snapEnabled: Boolean,
        angleToleranceDeg: Float = 12f,
        closeSnapMeters: Float = 0.30f,
        relativeToFirstWall: Boolean = false
    ): SnapResult {
        if (existingCorners.isEmpty()) return SnapResult(roundToCm(candidate))

        val first = existingCorners.first()
        if (existingCorners.size >= 3 && distance(candidate, first) <= closeSnapMeters) {
            return SnapResult(point = first, snappedToClose = true)
        }

        if (!snapEnabled) return SnapResult(roundToCm(candidate))

        // In ARCore mode, the second corner defines the room's reference wall direction and must
        // never be rotated onto ARCore's arbitrary startup world axes.
        if (relativeToFirstWall && existingCorners.size < 2) {
            return SnapResult(roundToCm(candidate))
        }

        val ux: Double
        val uy: Double
        if (relativeToFirstWall) {
            val second = existingCorners[1]
            val fx = (second.x - first.x).toDouble()
            val fy = (second.y - first.y).toDouble()
            val fLen = hypot(fx, fy)
            if (fLen < 0.05) return SnapResult(roundToCm(candidate))
            ux = fx / fLen
            uy = fy / fLen
        } else {
            ux = 1.0
            uy = 0.0
        }
        val vx = -uy
        val vy = ux

        val prev = existingCorners.last()
        val prevRelX = (prev.x - first.x).toDouble()
        val prevRelY = (prev.y - first.y).toDouble()
        val prevU = prevRelX * ux + prevRelY * uy
        val prevV = prevRelX * vx + prevRelY * vy

        val candRelX = (candidate.x - first.x).toDouble()
        val candRelY = (candidate.y - first.y).toDouble()
        val candU = candRelX * ux + candRelY * uy
        val candV = candRelX * vx + candRelY * vy

        val du = candU - prevU
        val dv = candV - prevV
        val len = hypot(du, dv)
        if (len < 0.05) return SnapResult(roundToCm(candidate))

        val rawDeg = ((atan2(dv, du) * 180.0 / PI) + 360.0) % 360.0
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

        var snappedU = candU
        var snappedV = candV
        if (bestSnap != null) {
            val rad = bestSnap * PI / 180.0
            snappedU = prevU + len * cos(rad)
            snappedV = prevV + len * sin(rad)
        }

        // Axis closure alignment with first vertex (0, 0) in the room's own (u, v) frame
        var aligned = false
        if (existingCorners.size >= 2) {
            if (abs(snappedU) <= 0.16 && (bestSnap == 0 || bestSnap == 180 || bestSnap == null)) {
                snappedU = 0.0
                aligned = true
            }
            if (abs(snappedV) <= 0.16 && (bestSnap == 90 || bestSnap == 270 || bestSnap == null)) {
                snappedV = 0.0
                aligned = true
            }
        }

        val worldX = (first.x + snappedU * ux + snappedV * vx).toFloat()
        val worldY = (first.y + snappedU * uy + snappedV * vy).toFloat()

        return SnapResult(
            point = roundToCm(Point2D(worldX, worldY)),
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

    data class AlignedRoomResult(
        val corners: List<Point2D>,
        val rotationDeg: Float,
        val translationX: Float,
        val translationY: Float
    )

    /**
     * Rotates [corners] rigidly around the 1st corner so the first wall (`corners[0] -> corners[1]`)
     * becomes strictly parallel to the nearest cardinal axis (X or Y, rotating at most ±45°), then
     * translates the bounding box to (0, 0) and rounds to centimeters.
     * Returns both the aligned corners AND the exact rigid transform `(rotationDeg, translationX,
     * translationY)` around the origin (`p_saved = R(rotationDeg) * p_raw + (translationX, translationY)`)
     * so any background floor plan stays mathematically locked to every saved room corner.
     */
    fun alignRoomToFirstWallAxesWithTransform(corners: List<Point2D>): AlignedRoomResult {
        if (corners.size < 2) {
            return AlignedRoomResult(corners, rotationDeg = 0f, translationX = 0f, translationY = 0f)
        }
        val c0 = corners[0]
        val c1 = corners[1]
        val dx = (c1.x - c0.x).toDouble()
        val dy = (c1.y - c0.y).toDouble()
        val len = hypot(dx, dy)

        val deltaRot: Double
        val cosR: Double
        val sinR: Double
        val rotated: List<Point2D>
        if (len >= 1e-4) {
            val angleRad = atan2(dy, dx)
            val halfPi = PI * 0.5
            val nearestAxisRad = (angleRad / halfPi).roundToInt() * halfPi
            deltaRot = nearestAxisRad - angleRad
            cosR = cos(deltaRot)
            sinR = sin(deltaRot)
            rotated = corners.map { p ->
                val px = (p.x - c0.x).toDouble()
                val py = (p.y - c0.y).toDouble()
                val rx = px * cosR - py * sinR
                val ry = px * sinR + py * cosR
                Point2D(
                    x = if (abs(rx) < 1e-5) 0f else rx.toFloat(),
                    y = if (abs(ry) < 1e-5) 0f else ry.toFloat()
                )
            }
        } else {
            deltaRot = 0.0
            cosR = 1.0
            sinR = 0.0
            rotated = corners.map { Point2D(it.x - c0.x, it.y - c0.y) }
        }

        val bounds = computeBounds(rotated)
        val normalized = rotated.map { p ->
            roundToCm(Point2D(p.x - bounds.minX, p.y - bounds.minY))
        }
        // Combined origin-based transform: p_saved = R(deltaRot) * p_raw + (tx, ty)
        val tx = (-c0.x.toDouble() * cosR + c0.y.toDouble() * sinR - bounds.minX.toDouble()).toFloat()
        val ty = (-c0.x.toDouble() * sinR - c0.y.toDouble() * cosR - bounds.minY.toDouble()).toFloat()
        return AlignedRoomResult(
            corners = normalized,
            rotationDeg = Math.toDegrees(deltaRot).toFloat(),
            translationX = tx,
            translationY = ty
        )
    }

    fun alignRoomToFirstWallAxes(corners: List<Point2D>): List<Point2D> =
        alignRoomToFirstWallAxesWithTransform(corners).corners

    /**
     * Adjusts the length of wall [wallIndex] cleanly by shifting endpoint (wallIndex + 1) along the
     * wall vector. For any polygon with n >= 4 (rectangles, L-shapes, U-shapes), if the following
     * wall (endIdx -> nextIdx) is perpendicular to wall [wallIndex], also shifts nextIdx by the
     * same delta so 90° corners stay exact instead of skewing. Blocks self-intersecting results.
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
        var shiftedNextIdx = -1
        if (n >= 4) {
            val nextIdx = (endIdx + 1) % n
            val next = room.corners[nextIdx]
            val adjDx = next.x - end.x
            val adjDy = next.y - end.y
            val adjLen = hypot(adjDx, adjDy)
            if (adjLen >= 1e-4f) {
                val dot = abs(dx * adjDx + dy * adjDy) / (currentLen * adjLen)
                if (dot < 0.10f) {
                    updated[nextIdx] = roundToCm(Point2D(next.x + deltaX, next.y + deltaY))
                    shiftedNextIdx = nextIdx
                }
            }
        }
        val origSigned = signedPolygonArea(room.corners)
        val newSigned = signedPolygonArea(updated)
        if (origSigned != 0f && origSigned * newSigned <= 0f) return room
        // Reject if shifting nextIdx reversed the orientation of wall (nextIdx -> nextNextIdx)
        if (shiftedNextIdx >= 0) {
            val nnIdx = (shiftedNextIdx + 1) % n
            val oldEdgeX = room.corners[shiftedNextIdx].x - room.corners[nnIdx].x
            val oldEdgeY = room.corners[shiftedNextIdx].y - room.corners[nnIdx].y
            val newEdgeX = updated[shiftedNextIdx].x - updated[nnIdx].x
            val newEdgeY = updated[shiftedNextIdx].y - updated[nnIdx].y
            if (oldEdgeX * newEdgeX + oldEdgeY * newEdgeY <= 0f) return room
        }
        val lengths = wallLengths(updated, closed = true)
        if (lengths.any { it < 0.20f } || hasSelfIntersection(updated, closed = true) || polygonArea(updated) < 0.20f) {
            return room
        }
        val clampedOpenings = room.openings.mapNotNull { op ->
            val wLen = lengths.getOrNull(op.wallIndex) ?: return@mapNotNull null
            if (wLen < 0.45f) return@mapNotNull null
            val w = op.widthMeters.coerceAtMost((wLen - 0.15f).coerceAtLeast(0.35f))
            val off = op.offsetFromStartMeters.coerceIn(0.05f, (wLen - w - 0.05f).coerceAtLeast(0.05f))
            op.copy(widthMeters = w, offsetFromStartMeters = off)
        }
        return room.copy(corners = updated, openings = clampedOpenings)
    }

    /**
     * Translates wall [wallIndex] strictly along its normal so the wall stays parallel to its
     * original direction (preserving 90° angles with perpendicular adjacent walls on rectangles,
     * L-shapes, and U-shapes). Pass [roundResult] = false while dragging from the initial room
     * snapshot so sub-centimeter motions never get quantized away, and true once on drag end.
     */
    fun moveWallParallel(
        room: RoomModel,
        wallIndex: Int,
        deltaWorld: Point2D,
        roundResult: Boolean = true
    ): RoomModel? {
        val n = room.corners.size
        if (n < 3 || wallIndex !in room.corners.indices) return null
        val i0 = wallIndex
        val i1 = (wallIndex + 1) % n
        val a = room.corners[i0]
        val b = room.corners[i1]
        val wx = b.x - a.x
        val wy = b.y - a.y
        val len = hypot(wx, wy)
        if (len < 1e-4f) return null
        val nx = -wy / len
        val ny = wx / len
        val shift = deltaWorld.x * nx + deltaWorld.y * ny
        val dx = nx * shift
        val dy = ny * shift

        val updated = room.corners.toMutableList()
        val movedA = Point2D(a.x + dx, a.y + dy)
        val movedB = Point2D(b.x + dx, b.y + dy)
        updated[i0] = if (roundResult) roundToCm(movedA) else movedA
        updated[i1] = if (roundResult) roundToCm(movedB) else movedB

        // Prevent pushing a wall completely past an opposite wall (which would invert winding
        // or reverse the direction of adjacent walls without crossing edges)
        val origSigned = signedPolygonArea(room.corners)
        val newSigned = signedPolygonArea(updated)
        if (origSigned != 0f && origSigned * newSigned <= 0f) return null

        val prevIdx = (i0 - 1 + n) % n
        val nextIdx = (i1 + 1) % n
        val oldPrevX = a.x - room.corners[prevIdx].x
        val oldPrevY = a.y - room.corners[prevIdx].y
        val newPrevX = updated[i0].x - updated[prevIdx].x
        val newPrevY = updated[i0].y - updated[prevIdx].y
        if (oldPrevX * newPrevX + oldPrevY * newPrevY <= 0f) return null

        val oldNextX = b.x - room.corners[nextIdx].x
        val oldNextY = b.y - room.corners[nextIdx].y
        val newNextX = updated[i1].x - updated[nextIdx].x
        val newNextY = updated[i1].y - updated[nextIdx].y
        if (oldNextX * newNextX + oldNextY * newNextY <= 0f) return null

        val lengths = wallLengths(updated, closed = true)
        if (lengths.any { it < 0.30f }) return null
        if (hasSelfIntersection(updated, closed = true) || polygonArea(updated) < 0.20f) return null

        val clampedOpenings = room.openings.mapNotNull { op ->
            val wLen = lengths.getOrNull(op.wallIndex) ?: return@mapNotNull null
            if (wLen < 0.45f) return@mapNotNull null
            val w = op.widthMeters.coerceAtMost((wLen - 0.15f).coerceAtLeast(0.35f))
            val off = op.offsetFromStartMeters.coerceIn(0.05f, (wLen - w - 0.05f).coerceAtLeast(0.05f))
            op.copy(widthMeters = w, offsetFromStartMeters = off)
        }
        return room.copy(corners = updated, openings = clampedOpenings)
    }

    /**
     * Moves a single corner of [room] to [newWorldPos] (in house world coordinates) for direct
     * interactive editing in 2D Planimetria. Optionally snaps magnetically to the X/Y alignment
     * of its two adjacent corners (within 12 cm) for crisp 90° walls, and rejects any move that
     * would create a self-intersecting or degenerate polygon.
     */
    fun moveRoomCorner(
        room: RoomModel,
        cornerIndex: Int,
        newWorldPos: Point2D,
        snapToNeighbors: Boolean = true
    ): RoomModel? {
        val n = room.corners.size
        if (n < 3 || cornerIndex !in room.corners.indices) return null
        var localX = newWorldPos.x - room.offsetX
        var localY = newWorldPos.y - room.offsetY

        if (snapToNeighbors) {
            val prev = room.corners[(cornerIndex - 1 + n) % n]
            val next = room.corners[(cornerIndex + 1) % n]
            val snapTol = 0.12f
            when {
                abs(localX - prev.x) <= snapTol -> localX = prev.x
                abs(localX - next.x) <= snapTol -> localX = next.x
            }
            when {
                abs(localY - prev.y) <= snapTol -> localY = prev.y
                abs(localY - next.y) <= snapTol -> localY = next.y
            }
        }

        val updated = room.corners.toMutableList()
        updated[cornerIndex] = roundToCm(Point2D(localX, localY))
        if (hasSelfIntersection(updated, closed = true)) return null
        if (polygonArea(updated) < 0.20f) return null

        val newLengths = wallLengths(updated, closed = true)
        val clampedOpenings = room.openings.mapNotNull { op ->
            val len = newLengths.getOrNull(op.wallIndex) ?: return@mapNotNull null
            if (len < 0.45f) return@mapNotNull null
            val w = op.widthMeters.coerceAtMost((len - 0.15f).coerceAtLeast(0.35f))
            val off = op.offsetFromStartMeters.coerceIn(0.05f, (len - w - 0.05f).coerceAtLeast(0.05f))
            op.copy(widthMeters = w, offsetFromStartMeters = off)
        }
        return room.copy(corners = updated, openings = clampedOpenings)
    }

    /**
     * Deletes [cornerIndex] from [room] (requires > 3 corners), remapping remaining openings and
     * verifying the resulting polygon does not self-intersect.
     */
    fun removeRoomCorner(room: RoomModel, cornerIndex: Int): RoomModel? {
        val n = room.corners.size
        if (n <= 3 || cornerIndex !in room.corners.indices) return null
        val trimmed = room.corners.filterIndexed { idx, _ -> idx != cornerIndex }
        if (hasSelfIntersection(trimmed, closed = true) || polygonArea(trimmed) < 0.20f) return null

        val prevWall = (cornerIndex - 1 + n) % n
        val remappedOpenings = room.openings.mapNotNull { op ->
            when {
                op.wallIndex == cornerIndex || op.wallIndex == prevWall -> null
                op.wallIndex > cornerIndex -> op.copy(wallIndex = op.wallIndex - 1)
                else -> op
            }
        }
        val remappedFromPlan = room.fromPlanCornerIndices.mapNotNull { idx ->
            when {
                idx == cornerIndex -> null
                idx > cornerIndex -> idx - 1
                else -> idx
            }
        }.toSet()
        return room.copy(
            corners = trimmed,
            openings = remappedOpenings,
            fromPlanCornerIndices = remappedFromPlan
        )
    }

    /**
     * Splits [wallIndex] at its midpoint to add a new editable corner (useful for shaping L-rooms
     * or niches directly in 2D Planimetria).
     */
    fun insertCornerOnWall(room: RoomModel, wallIndex: Int): RoomModel {
        val n = room.corners.size
        if (n < 3 || wallIndex !in room.corners.indices) return room
        val a = room.corners[wallIndex]
        val b = room.corners[(wallIndex + 1) % n]
        val mid = roundToCm(Point2D((a.x + b.x) * 0.5f, (a.y + b.y) * 0.5f))
        val updated = room.corners.toMutableList()
        updated.add(wallIndex + 1, mid)
        val remappedOpenings = room.openings.map { op ->
            if (op.wallIndex > wallIndex) op.copy(wallIndex = op.wallIndex + 1) else op
        }
        val remappedFromPlan = room.fromPlanCornerIndices.map { idx ->
            if (idx > wallIndex) idx + 1 else idx
        }.toSet()
        return room.copy(
            corners = updated,
            openings = remappedOpenings,
            fromPlanCornerIndices = remappedFromPlan
        )
    }

    /**
     * Regularizes a scanned room to crisp 90°/45° architectural angles relative to its first wall,
     * preserving room orientation and validating against self-intersections.
     */
    fun squareUpRoomTo90(room: RoomModel): RoomModel {
        if (room.corners.size < 3) return room
        val squared = mutableListOf<Point2D>()
        for (raw in room.corners) {
            val snap = snapCorner(
                candidate = raw,
                existingCorners = squared,
                snapEnabled = true,
                angleToleranceDeg = 20.5f,
                closeSnapMeters = 0f,
                relativeToFirstWall = true
            )
            squared.add(snap.point)
        }
        // Also close the final corner at exact 90° with the first wall when within 20° tolerance
        if (squared.size >= 4) {
            val c0 = squared[0]
            val c1 = squared[1]
            val prev = squared[squared.size - 2]
            val last = squared.last()
            val fDx = c1.x - c0.x
            val fDy = c1.y - c0.y
            val fLen = hypot(fDx, fDy)
            val pDx = last.x - prev.x
            val pDy = last.y - prev.y
            val pLen = hypot(pDx, pDy)
            if (fLen >= 0.10f && pLen >= 0.10f) {
                val uPrevX = pDx / pLen
                val uPrevY = pDy / pLen
                val uFirstX = fDx / fLen
                val uFirstY = fDy / fLen
                val alignDot = abs(uPrevX * uFirstX + uPrevY * uFirstY)
                // Works when the final edge is either parallel (>=0.95) OR perpendicular (<=0.15) to wall 0
                if (alignDot >= 0.95f || alignDot <= 0.15f) {
                    val t = (c0.x - prev.x) * uPrevX + (c0.y - prev.y) * uPrevY
                    val exactLast = roundToCm(Point2D(prev.x + t * uPrevX, prev.y + t * uPrevY))
                    val maxAllowedShift = maxOf(0.45f, distance(last, c0) * 0.40f)
                    if (distance(exactLast, last) <= maxAllowedShift &&
                        distance(exactLast, prev) >= 0.25f &&
                        distance(exactLast, c0) >= 0.25f
                    ) {
                        squared[squared.lastIndex] = exactLast
                    }
                }
            }
        }
        if (hasSelfIntersection(squared, closed = true) || polygonArea(squared) < 0.20f) {
            return room
        }
        return room.copy(corners = squared)
    }

    /**
     * Checks whether a polyline (when [closed] is false) or closed polygon (when [closed] is true)
     * self-intersects (including non-adjacent edge crossings, collinear overlaps, and 180-degree
     * adjacent fold-backs).
     */
    fun hasSelfIntersection(points: List<Point2D>, closed: Boolean = true): Boolean {
        val n = points.size
        if (n < 3) return false
        val edgeCount = if (closed) n else n - 1
        if (edgeCount < 2) return false

        // Reject 180-degree fold-backs on consecutive edges (A -> B -> back onto AB)
        val cornerCount = if (closed) n else n - 2
        for (i in 0 until cornerCount) {
            val a = points[i]
            val b = points[(i + 1) % n]
            val c = points[(i + 2) % n]
            if (adjacentEdgesFoldBack(a, b, c)) return true
        }

        if (edgeCount < 3) return false

        for (i in 0 until edgeCount) {
            val a = points[i]
            val b = points[(i + 1) % n]
            for (j in i + 1 until edgeCount) {
                val adjacent = (j == i + 1) || (closed && i == 0 && j == edgeCount - 1)
                if (adjacent) continue
                val c = points[j]
                val d = points[(j + 1) % n]
                if (segmentsIntersect(a, b, c, d)) return true
            }
        }
        return false
    }

    private fun adjacentEdgesFoldBack(a: Point2D, b: Point2D, c: Point2D): Boolean {
        val v1x = (a.x - b.x).toDouble()
        val v1y = (a.y - b.y).toDouble()
        val v2x = (c.x - b.x).toDouble()
        val v2y = (c.y - b.y).toDouble()
        val len1 = hypot(v1x, v1y)
        val len2 = hypot(v2x, v2y)
        if (len1 < 1e-4 || len2 < 1e-4) return true
        val crossNorm = abs(v1x * v2y - v1y * v2x) / (len1 * len2)
        val dotNorm = (v1x * v2x + v1y * v2y) / (len1 * len2)
        return crossNorm <= 1e-3 && dotNorm > 0.999
    }

    private fun segmentsIntersect(a: Point2D, b: Point2D, c: Point2D, d: Point2D): Boolean {
        val eps = 1e-5
        val o1 = orient2d(a, b, c)
        val o2 = orient2d(a, b, d)
        val o3 = orient2d(c, d, a)
        val o4 = orient2d(c, d, b)

        if (((o1 > eps && o2 < -eps) || (o1 < -eps && o2 > eps)) &&
            ((o3 > eps && o4 < -eps) || (o3 < -eps && o4 > eps))
        ) {
            return true
        }
        if (abs(o1) <= eps && pointOnSegmentBox(c, a, b)) return true
        if (abs(o2) <= eps && pointOnSegmentBox(d, a, b)) return true
        if (abs(o3) <= eps && pointOnSegmentBox(a, c, d)) return true
        if (abs(o4) <= eps && pointOnSegmentBox(b, c, d)) return true
        return false
    }

    private fun orient2d(a: Point2D, b: Point2D, c: Point2D): Double =
        (b.x - a.x).toDouble() * (c.y - a.y).toDouble() -
            (b.y - a.y).toDouble() * (c.x - a.x).toDouble()

    private fun pointOnSegmentBox(p: Point2D, a: Point2D, b: Point2D): Boolean {
        val eps = 1e-4f
        val minX = minOf(a.x, b.x) - eps
        val maxX = maxOf(a.x, b.x) + eps
        val minY = minOf(a.y, b.y) - eps
        val maxY = maxOf(a.y, b.y) + eps
        return p.x in minX..maxX && p.y in minY..maxY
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

    sealed interface OpeningPlacementResult {
        data class Placed(val opening: Opening) : OpeningPlacementResult
        data class NoSpace(val reasonIt: String) : OpeningPlacementResult
    }

    /**
     * Places a new [Opening] of [type] on [wallIndex] inside the FIRST free non-overlapping span
     * along `[marginMeters, wallLengthMeters - marginMeters]`, respecting [gapMeters] clearance
     * from every existing opening on the same wall.
     * - Prefers full [OpeningType.defaultWidthMeters]; falls back to the first free span >= [minWidthMeters].
     * - If no free span can accommodate the opening, returns [OpeningPlacementResult.NoSpace].
     */
    fun placeOpeningWithoutOverlap(
        wallIndex: Int,
        wallLengthMeters: Float,
        ceilingHeightMeters: Float,
        existingOpenings: List<Opening>,
        type: OpeningType,
        marginMeters: Float = 0.10f,
        gapMeters: Float = 0.10f,
        minWidthMeters: Float = 0.45f
    ): OpeningPlacementResult {
        val usableEnd = wallLengthMeters - marginMeters
        if (usableEnd - marginMeters < minWidthMeters - 1e-4f) {
            return OpeningPlacementResult.NoSpace(
                "Parete ${wallIndex + 1} troppo corta per aggiungere ${type.displayNameIt}."
            )
        }

        val onWall = existingOpenings
            .filter { it.wallIndex == wallIndex }
            .sortedBy { it.offsetFromStartMeters }

        val freeSpans = mutableListOf<Pair<Float, Float>>()
        var cursor = marginMeters
        for (op in onWall) {
            val blockedStart = (op.offsetFromStartMeters - gapMeters).coerceAtLeast(marginMeters)
            if (blockedStart - cursor >= 1e-4f) {
                freeSpans.add(cursor to blockedStart)
            }
            val blockedEnd = op.offsetFromStartMeters + op.widthMeters + gapMeters
            if (blockedEnd > cursor) {
                cursor = blockedEnd
            }
        }
        if (usableEnd - cursor >= 1e-4f) {
            freeSpans.add(cursor to usableEnd)
        }

        // Pass 1: first free span fitting the full default width
        val fullSpan = freeSpans.firstOrNull { (start, end) ->
            end - start >= type.defaultWidthMeters - 1e-4f
        }
        val chosen = if (fullSpan != null) {
            fullSpan.first to type.defaultWidthMeters
        } else {
            // Pass 2: first free span fitting at least minWidthMeters
            val reducedSpan = freeSpans.firstOrNull { (start, end) ->
                end - start >= minWidthMeters - 1e-4f
            }
            if (reducedSpan != null) {
                val fittedW = ((reducedSpan.second - reducedSpan.first) * 100f).toInt() / 100f
                if (fittedW >= minWidthMeters) {
                    reducedSpan.first to fittedW.coerceAtMost(type.defaultWidthMeters)
                } else {
                    null
                }
            } else {
                null
            }
        } ?: return OpeningPlacementResult.NoSpace(
            "Nessuno spazio libero sulla parete ${wallIndex + 1} per aggiungere ${type.displayNameIt}."
        )

        val roundedOffset = (chosen.first * 100f).roundToInt() / 100f
        val roundedWidth = (chosen.second * 100f).roundToInt() / 100f
        val opening = Opening(
            wallIndex = wallIndex,
            type = type,
            offsetFromStartMeters = roundedOffset.coerceIn(marginMeters, (usableEnd - roundedWidth).coerceAtLeast(marginMeters)),
            widthMeters = roundedWidth,
            heightMeters = type.defaultHeightMeters.coerceAtMost(ceilingHeightMeters - 0.15f),
            sillHeightMeters = type.defaultSillMeters
        )
        return OpeningPlacementResult.Placed(opening)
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

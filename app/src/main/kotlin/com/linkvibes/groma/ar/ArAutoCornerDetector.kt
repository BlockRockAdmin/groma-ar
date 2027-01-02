package com.linkvibes.groma.ar

import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Point2D
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min

/**
 * A real vertical plane patch observed from ARCore (`Plane.Type.VERTICAL`), projected onto the
 * horizontal XZ floor plane with its real world height bounds [minY]..[maxY].
 */
data class RawVerticalPlaneObservation(
    val start: Point2D,
    val end: Point2D,
    val normalX: Float,
    val normalZ: Float,
    val minY: Float,
    val maxY: Float,
    val widthMeters: Float,
    val heightMeters: Float
)

/**
 * A unified physical wall segment obtained by merging coplanar ARCore vertical plane fragments
 * (for example, wall sections separated by a doorway, window, or wardrobe).
 */
data class MergedWallSegment(
    val start: Point2D,
    val end: Point2D,
    val normalX: Float,
    val normalZ: Float,
    val lineOffset: Float,
    val minS: Float,
    val maxS: Float,
    val observedWidthMeters: Float
)

/**
 * Result of real-time ARCore wall merging and wall-wall corner intersection.
 */
data class AutoCornerDetectionResult(
    val mergedWalls: List<MergedWallSegment> = emptyList(),
    val corners: List<Point2D> = emptyList(),
    val isClosedLoop: Boolean = false
)

/**
 * Pure, deterministic geometric room-corner solver powered strictly by real ARCore vertical wall
 * planes (`Plane.Type.VERTICAL`).
 *
 * Why this works even when furniture blocks floor corners:
 * - Low furniture surfaces (beds, sofas, low cabinets) are filtered out via height & top-elevation
 *   thresholds (`maxY >= floorY + 0.85 m`).
 * - Coplanar wall fragments split by doors/wardrobes/curtains are merged into single wall lines.
 * - Real room corners are computed by intersecting adjacent wall lines in the XZ floor plane,
 *   allowing corners behind sofas, radiators, or beds to be recovered accurately.
 * - Wall-corner topology is reconstructed via a degree-<=2 dual graph so both convex rectangles
 *   and concave L-shaped rooms (as well as partial 2-3 wall scans) are ordered cleanly.
 */
object ArAutoCornerDetector {

    private const val MIN_PATCH_WIDTH_METERS = 0.40f
    private const val MIN_PATCH_HEIGHT_METERS = 0.45f
    private const val MIN_WALL_TOP_ABOVE_FLOOR_METERS = 0.85f
    private const val MIN_MERGED_WALL_WIDTH_METERS = 0.55f

    // Coplanar merging thresholds
    private const val COPLANAR_NORMAL_DOT_MIN = 0.966f // cos(15°)
    private const val COPLANAR_OFFSET_MAX_METERS = 0.14f
    private const val COPLANAR_TANGENT_GAP_MAX_METERS = 2.20f

    // Corner intersection thresholds (kept at 1.35 m to bridge real corner furniture without
    // creating phantom intersections across hallways or concave L-shape returns)
    private const val MIN_CORNER_SIN_ANGLE = 0.50f // sin(30°) -> 30°..150° wall meetings
    private const val MAX_CORNER_EXTENSION_METERS = 1.35f
    private const val MIN_CLOSED_ROOM_AREA_SQM = 0.50f

    fun detect(
        rawPlanes: List<RawVerticalPlaneObservation>,
        floorY: Float?
    ): AutoCornerDetectionResult {
        if (rawPlanes.isEmpty()) return AutoCornerDetectionResult()

        // 1. Filter out narrow/low patches (table legs, sofa sides, bed frames, small boxes)
        val wallPatches = rawPlanes.mapNotNull { obs ->
            if (obs.widthMeters < MIN_PATCH_WIDTH_METERS) return@mapNotNull null
            if (obs.heightMeters < MIN_PATCH_HEIGHT_METERS) return@mapNotNull null
            if (floorY != null && obs.maxY < floorY + MIN_WALL_TOP_ABOVE_FLOOR_METERS) {
                return@mapNotNull null
            }
            val nLen = hypot(obs.normalX, obs.normalZ)
            if (nLen < 0.5f) return@mapNotNull null
            val nx = obs.normalX / nLen
            val nz = obs.normalZ / nLen
            val tx = -nz
            val tz = nx
            val d = ((obs.start.x + obs.end.x) * 0.5f) * nx + ((obs.start.y + obs.end.y) * 0.5f) * nz
            val s0 = obs.start.x * tx + obs.start.y * tz
            val s1 = obs.end.x * tx + obs.end.y * tz
            WallCluster(
                nx = nx,
                nz = nz,
                d = d,
                minS = min(s0, s1),
                maxS = max(s0, s1),
                weight = obs.widthMeters,
                observedWidth = obs.widthMeters
            )
        }

        if (wallPatches.isEmpty()) return AutoCornerDetectionResult()

        // 2. Iteratively merge coplanar wall fragments belonging to the same physical wall
        val clusters = wallPatches.sortedByDescending { it.weight }.toMutableList()
        var mergedAny = true
        while (mergedAny) {
            mergedAny = false
            outer@ for (i in clusters.indices) {
                for (j in i + 1 until clusters.size) {
                    val a = clusters[i]
                    val b = clusters[j]
                    val dot = a.nx * b.nx + a.nz * b.nz
                    if (dot < COPLANAR_NORMAL_DOT_MIN) continue

                    // Evaluate B's endpoints in A's (n, t) frame to check perpendicular offset & tangent gap
                    val aTx = -a.nz
                    val aTz = a.nx
                    val bStart = b.toPoint(b.minS)
                    val bEnd = b.toPoint(b.maxS)
                    val bOff0 = bStart.x * a.nx + bStart.y * a.nz
                    val bOff1 = bEnd.x * a.nx + bEnd.y * a.nz
                    val avgBOff = (bOff0 + bOff1) * 0.5f
                    if (abs(avgBOff - a.d) > COPLANAR_OFFSET_MAX_METERS) continue

                    val bS0 = bStart.x * aTx + bStart.y * aTz
                    val bS1 = bEnd.x * aTx + bEnd.y * aTz
                    val bMinInA = min(bS0, bS1)
                    val bMaxInA = max(bS0, bS1)
                    val gap = max(0f, max(bMinInA - a.maxS, a.minS - bMaxInA))
                    if (gap > COPLANAR_TANGENT_GAP_MAX_METERS) continue

                    // Weighted merge
                    val totalW = a.weight + b.weight
                    val rawNx = (a.nx * a.weight + b.nx * b.weight)
                    val rawNz = (a.nz * a.weight + b.nz * b.weight)
                    val normLen = hypot(rawNx, rawNz).coerceAtLeast(1e-5f)
                    val mNx = rawNx / normLen
                    val mNz = rawNz / normLen
                    val mTx = -mNz
                    val mTz = mNx

                    val allPts = listOf(a.toPoint(a.minS), a.toPoint(a.maxS), bStart, bEnd)
                    val aMid = a.toPoint((a.minS + a.maxS) * 0.5f)
                    val bMid = b.toPoint((b.minS + b.maxS) * 0.5f)
                    val mD = (
                        (aMid.x * mNx + aMid.y * mNz) * a.weight +
                            (bMid.x * mNx + bMid.y * mNz) * b.weight
                        ) / totalW
                    val sVals = allPts.map { it.x * mTx + it.y * mTz }
                    clusters[i] = WallCluster(
                        nx = mNx,
                        nz = mNz,
                        d = mD,
                        minS = sVals.min(),
                        maxS = sVals.max(),
                        weight = totalW,
                        observedWidth = a.observedWidth + b.observedWidth
                    )
                    clusters.removeAt(j)
                    mergedAny = true
                    break@outer
                }
            }
        }

        val mergedWalls = clusters
            .filter { it.observedWidth >= MIN_MERGED_WALL_WIDTH_METERS }
            .map { c ->
                MergedWallSegment(
                    start = c.toPoint(c.minS),
                    end = c.toPoint(c.maxS),
                    normalX = c.nx,
                    normalZ = c.nz,
                    lineOffset = c.d,
                    minS = c.minS,
                    maxS = c.maxS,
                    observedWidthMeters = c.observedWidth
                )
            }

        if (mergedWalls.size < 2) {
            return AutoCornerDetectionResult(mergedWalls = mergedWalls)
        }

        // 3. Find all valid wall-wall intersections within extension tolerance
        val candidates = mutableListOf<CornerEdge>()
        for (i in mergedWalls.indices) {
            val wi = mergedWalls[i]
            val tix = -wi.normalZ
            val tiz = wi.normalX
            val midSi = (wi.minS + wi.maxS) * 0.5f

            for (j in i + 1 until mergedWalls.size) {
                val wj = mergedWalls[j]
                val det = wi.normalX * wj.normalZ - wi.normalZ * wj.normalX
                if (abs(det) < MIN_CORNER_SIN_ANGLE) continue

                val px = (wi.lineOffset * wj.normalZ - wi.normalZ * wj.lineOffset) / det
                val pz = (wi.normalX * wj.lineOffset - wi.lineOffset * wj.normalX) / det

                val si = px * tix + pz * tiz
                val extI = distanceOutside(si, wi.minS, wi.maxS)
                if (extI > MAX_CORNER_EXTENSION_METERS) continue

                val tjx = -wj.normalZ
                val tjz = wj.normalX
                val sj = px * tjx + pz * tjz
                val extJ = distanceOutside(sj, wj.minS, wj.maxS)
                if (extJ > MAX_CORNER_EXTENSION_METERS) continue

                val midSj = (wj.minS + wj.maxS) * 0.5f
                candidates.add(
                    CornerEdge(
                        wallA = i,
                        sideA = if (si <= midSi) 0 else 1,
                        wallB = j,
                        sideB = if (sj <= midSj) 0 else 1,
                        point = RoomGeometryEngine.roundToCm(Point2D(px, pz)),
                        extensionScore = extI + extJ
                    )
                )
            }
        }

        if (candidates.isEmpty()) {
            return AutoCornerDetectionResult(mergedWalls = mergedWalls)
        }

        // 4. Greedily attach at most 1 corner per wall endpoint (low / high), creating a
        // degree <= 2 wall-adjacency graph that decomposes into exact cycles and open chains.
        val lowEdge = arrayOfNulls<CornerEdge>(mergedWalls.size)
        val highEdge = arrayOfNulls<CornerEdge>(mergedWalls.size)

        for (cand in candidates.sortedBy { it.extensionScore }) {
            val slotAFree = if (cand.sideA == 0) lowEdge[cand.wallA] == null else highEdge[cand.wallA] == null
            val slotBFree = if (cand.sideB == 0) lowEdge[cand.wallB] == null else highEdge[cand.wallB] == null
            if (slotAFree && slotBFree) {
                if (cand.sideA == 0) lowEdge[cand.wallA] = cand else highEdge[cand.wallA] = cand
                if (cand.sideB == 0) lowEdge[cand.wallB] = cand else highEdge[cand.wallB] = cand
            }
        }

        // 5. Extract the best closed room cycle (if any), otherwise the longest open corner chain
        val adj = Array(mergedWalls.size) { w ->
            listOfNotNull(lowEdge[w], highEdge[w])
        }

        val visited = BooleanArray(mergedWalls.size)
        var bestCycle: List<Point2D>? = null
        var bestCycleArea = 0f
        var bestChain: List<Point2D> = emptyList()

        for (startWall in mergedWalls.indices) {
            if (visited[startWall] || adj[startWall].isEmpty()) continue

            // Collect connected component
            val component = mutableListOf<Int>()
            val queue = ArrayDeque<Int>()
            queue.add(startWall)
            visited[startWall] = true
            while (queue.isNotEmpty()) {
                val curr = queue.removeFirst()
                component.add(curr)
                for (edge in adj[curr]) {
                    val nxt = edge.otherWall(curr)
                    if (!visited[nxt]) {
                        visited[nxt] = true
                        queue.add(nxt)
                    }
                }
            }

            val endpoints = component.filter { adj[it].size == 1 }
            if (endpoints.isEmpty() && component.size >= 3) {
                // Closed cycle of walls! Walk around to emit corners in perimeter order.
                val cycleCorners = walkGraphCorners(component.first(), adj, isCycle = true)
                val area = RoomGeometryEngine.polygonArea(cycleCorners)
                if (cycleCorners.size >= 3 && area >= MIN_CLOSED_ROOM_AREA_SQM && area > bestCycleArea) {
                    bestCycleArea = area
                    bestCycle = cycleCorners
                }
            } else if (endpoints.isNotEmpty()) {
                // Open chain of walls (e.g. 2 or 3 walls detected while another wall is occluded)
                val chainCorners = walkGraphCorners(endpoints.first(), adj, isCycle = false)
                if (chainCorners.size > bestChain.size) {
                    bestChain = chainCorners
                }
            }
        }

        return if (bestCycle != null) {
            AutoCornerDetectionResult(
                mergedWalls = mergedWalls,
                corners = RoomGeometryEngine.ensureCounterClockwise(bestCycle),
                isClosedLoop = true
            )
        } else {
            AutoCornerDetectionResult(
                mergedWalls = mergedWalls,
                corners = bestChain,
                isClosedLoop = false
            )
        }
    }

    private fun walkGraphCorners(
        startWall: Int,
        adj: Array<List<CornerEdge>>,
        isCycle: Boolean
    ): List<Point2D> {
        val corners = mutableListOf<Point2D>()
        var prevWall = -1
        var currWall = startWall
        val maxSteps = adj.size + 1

        for (step in 0 until maxSteps) {
            val nextEdge = adj[currWall].firstOrNull { edge ->
                edge.otherWall(currWall) != prevWall
            } ?: break
            corners.add(nextEdge.point)
            val nextWall = nextEdge.otherWall(currWall)
            prevWall = currWall
            currWall = nextWall
            if (isCycle && currWall == startWall) break
        }
        return corners
    }

    private fun distanceOutside(s: Float, minS: Float, maxS: Float): Float = when {
        s < minS -> minS - s
        s > maxS -> s - maxS
        else -> 0f
    }

    private data class WallCluster(
        val nx: Float,
        val nz: Float,
        val d: Float,
        val minS: Float,
        val maxS: Float,
        val weight: Float,
        val observedWidth: Float
    ) {
        fun toPoint(s: Float): Point2D {
            val tx = -nz
            val tz = nx
            return Point2D(d * nx + s * tx, d * nz + s * tz)
        }
    }

    private data class CornerEdge(
        val wallA: Int,
        val sideA: Int,
        val wallB: Int,
        val sideB: Int,
        val point: Point2D,
        val extensionScore: Float
    ) {
        fun otherWall(wall: Int): Int = if (wall == wallA) wallB else wallA
    }
}

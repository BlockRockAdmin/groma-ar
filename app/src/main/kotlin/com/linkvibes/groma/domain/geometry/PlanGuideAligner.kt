package com.linkvibes.groma.domain.geometry

import com.linkvibes.groma.domain.model.Point2D
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.sqrt

/**
 * Pure rigid-motion (SE(2): rotation + translation ONLY — never reflection, never scale)
 * alignment of a reference 2D floor plan onto live ARCore floor anchors.
 */
data class RigidPlanAlignment(
    val rotationRad: Float,
    val cosR: Float,
    val sinR: Float,
    val tx: Float,
    val ty: Float,
    val alignedPlanCorners: List<Point2D>,
    val nextCornerIndex: Int?,
    val nextExpectedCorner: Point2D?,
    val rmsResidualMeters: Float
) {
    fun transformPoint(p: Point2D): Point2D = Point2D(
        x = cosR * p.x - sinR * p.y + tx,
        y = sinR * p.x + cosR * p.y + ty
    )
}

/**
 * Alert emitted when a newly placed corner/wall disagrees with the reference plan:
 * - Wall length differs by > 20 cm («pianta X,XX · rilevata Y,YY»),
 * - Signed turn angle from previous wall differs by > 20° (e.g. mirrored plan or wrong direction:
 *   «La pianta gira dall'altra parte: controlla verso e angolo di partenza»),
 * - More corners placed than exist in the reference plan («La pianta ha N angoli, questo è in più»).
 */
data class WallDiscrepancyAlert(
    val wallIndex: Int,
    val planLengthMeters: Float? = null,
    val measuredLengthMeters: Float? = null,
    val diffMeters: Float? = null,
    val lengthExceedsTolerance: Boolean = false,
    val planTurnDeg: Float? = null,
    val measuredTurnDeg: Float? = null,
    val turnDiffDeg: Float? = null,
    val turnExceedsTolerance: Boolean = false,
    val extraCornerPlanCount: Int? = null
) {
    val isExtraCorner: Boolean
        get() = extraCornerPlanCount != null

    val formattedComparisonIt: String?
        get() = if (planLengthMeters != null && measuredLengthMeters != null) {
            "pianta ${PlanGuideAligner.formatMetersComma(planLengthMeters)} · " +
                "rilevata ${PlanGuideAligner.formatMetersComma(measuredLengthMeters)}"
        } else {
            null
        }

    val turnWarningMessageIt: String?
        get() = if (turnExceedsTolerance) PlanGuideAligner.TURN_MISMATCH_WARNING_IT else null

    val extraCornerMessageIt: String?
        get() = extraCornerPlanCount?.let { n -> "La pianta ha $n angoli, questo è in più" }
}

/**
 * Single row of the final wall-by-wall comparison table (Pianta vs Rilevata vs Differenza),
 * also flagging walls touching a corner taken «da pianta» and walls with a mismatched signed turn.
 */
data class PlanWallComparisonRow(
    val wallIndex: Int,
    val planMeters: Float?,
    val measuredMeters: Float?,
    val diffMeters: Float?,
    val usesFromPlanCorner: Boolean,
    val turnDiffDeg: Float? = null,
    val hasTurnMismatch: Boolean = false
)

/**
 * Tappa B pure domain engine for «Usa una pianta come guida» in ARCore (works in 90°, Dritto, and Libero).
 *
 * Coordinate convention:
 * - 2D floor plan: +X right, +Y down.
 * - ARCore floor (x, z) viewed from above (+Y looking down): +X right, +Z down.
 * Both share the EXACT same handedness, so aligning a plan to live ARCore anchors requires ONLY
 * a proper 2D rigid motion in SE(2) (pure rotation R(θ) with det(R) = +1 and translation t;
 * NEVER reflection/mirror and NEVER scale).
 */
object PlanGuideAligner {

    const val DISCREPANCY_THRESHOLD_METERS = 0.20f
    const val TURN_DISCREPANCY_THRESHOLD_DEG = 20.0f
    const val TURN_MISMATCH_WARNING_IT =
        "La pianta gira dall'altra parte: controlla verso e angolo di partenza"

    /**
     * Orders [corners] starting at [startIndex] and proceeding toward adjacent [secondIndex].
     * Accepts BOTH traversal directions (+1 and -1). Never guesses the wall from length.
     * Returns null if [secondIndex] is not adjacent to [startIndex] or if the polygon has < 3 corners.
     */
    fun orderPlanCorners(
        corners: List<Point2D>,
        startIndex: Int,
        secondIndex: Int
    ): List<Point2D>? {
        val n = corners.size
        if (n < 3 || startIndex !in corners.indices || secondIndex !in corners.indices) return null
        val forwardNext = (startIndex + 1) % n
        val backwardNext = (startIndex - 1 + n) % n
        val step = when (secondIndex) {
            forwardNext -> 1
            backwardNext -> -1
            else -> return null
        }
        return List(n) { i ->
            val idx = ((startIndex + i * step) % n + n) % n
            corners[idx]
        }
    }

    /**
     * Aligns [orderedPlanCorners] onto [liveAnchors] by closed-form 2D least-squares Procrustes
     * constrained strictly to SE(2) (rotation + translation only; det(R) = +1, scale = 1.0).
     *
     * Requires at least 2 placed anchors. Corners in [fromPlanCornerIndices] are excluded from the
     * fit whenever at least 2 real physically measured anchors exist, ensuring measurements always
     * govern the alignment.
     */
    fun alignPlanToAnchors(
        orderedPlanCorners: List<Point2D>,
        liveAnchors: List<Point2D>,
        fromPlanCornerIndices: Set<Int> = emptySet()
    ): RigidPlanAlignment? {
        val n = orderedPlanCorners.size
        if (n < 3 || liveAnchors.size < 2) return null

        val pairedCount = minOf(n, liveAnchors.size)
        val allPaired = (0 until pairedCount).toList()
        val realMeasured = allPaired.filter { it !in fromPlanCornerIndices }
        val fitIndices = if (realMeasured.size >= 2) realMeasured else allPaired

        val k = fitIndices.size.toDouble()
        var meanPx = 0.0
        var meanPy = 0.0
        var meanQx = 0.0
        var meanQy = 0.0
        for (i in fitIndices) {
            val p = orderedPlanCorners[i]
            val q = liveAnchors[i]
            meanPx += p.x
            meanPy += p.y
            meanQx += q.x
            meanQy += q.y
        }
        meanPx /= k
        meanPy /= k
        meanQx /= k
        meanQy /= k

        // Minimize sum || R(theta) * (p_i - meanP) - (q_i - meanQ) ||^2 over SO(2):
        //   C = sum(px * qx + py * qy)
        //   S = sum(px * qy - py * qx)
        //   theta = atan2(S, C)   (strictly det(R) = +1, scale = 1.0)
        var cSum = 0.0
        var sSum = 0.0
        for (i in fitIndices) {
            val p = orderedPlanCorners[i]
            val q = liveAnchors[i]
            val dxP = p.x - meanPx
            val dyP = p.y - meanPy
            val dxQ = q.x - meanQx
            val dyQ = q.y - meanQy
            cSum += dxP * dxQ + dyP * dyQ
            sSum += dxP * dyQ - dyP * dxQ
        }

        val norm = hypot(cSum, sSum)
        if (norm < 1e-6) return null

        val cosR = cSum / norm
        val sinR = sSum / norm
        val theta = atan2(sinR, cosR)
        val tx = meanQx - (cosR * meanPx - sinR * meanPy)
        val ty = meanQy - (sinR * meanPx + cosR * meanPy)

        val aligned = orderedPlanCorners.map { p ->
            Point2D(
                x = (cosR * p.x - sinR * p.y + tx).toFloat(),
                y = (sinR * p.x + cosR * p.y + ty).toFloat()
            )
        }

        var sumSqErr = 0.0
        for (i in fitIndices) {
            val a = aligned[i]
            val q = liveAnchors[i]
            val ex = (a.x - q.x).toDouble()
            val ey = (a.y - q.y).toDouble()
            sumSqErr += ex * ex + ey * ey
        }
        val rms = sqrt(sumSqErr / k).toFloat()

        val nextIdx = liveAnchors.size.takeIf { it < n }
        return RigidPlanAlignment(
            rotationRad = theta.toFloat(),
            cosR = cosR.toFloat(),
            sinR = sinR.toFloat(),
            tx = tx.toFloat(),
            ty = ty.toFloat(),
            alignedPlanCorners = aligned,
            nextCornerIndex = nextIdx,
            nextExpectedCorner = nextIdx?.let { aligned[it] },
            rmsResidualMeters = rms
        )
    }

    /**
     * Signed turn angle in degrees (`(-180, +180]`) from wall `a -> b` to wall `b -> c`.
     * Strictly invariant under rigid 2D rotation + translation, while flipping sign under mirroring.
     */
    fun signedTurnDeg(a: Point2D, b: Point2D, c: Point2D): Float? {
        val ux = (b.x - a.x).toDouble()
        val uy = (b.y - a.y).toDouble()
        val vx = (c.x - b.x).toDouble()
        val vy = (c.y - b.y).toDouble()
        if (hypot(ux, uy) < 0.05 || hypot(vx, vy) < 0.05) return null
        val cross = ux * vy - uy * vx
        val dot = ux * vx + uy * vy
        return Math.toDegrees(atan2(cross, dot)).toFloat()
    }

    /**
     * Smallest unsigned angular distance in degrees (`[0, 180]`) between two signed turn angles.
     */
    fun angularDifferenceDeg(aDeg: Float, bDeg: Float): Float {
        val wrapped = ((aDeg - bDeg) % 360f + 540f) % 360f - 180f
        return abs(wrapped)
    }

    /**
     * Checks the latest open wall just created after placing a corner (`measuredCorners.size >= 2`):
     * - If `measuredCorners.size > orderedPlanCorners.size` (`wallIdx > n - 2`), does NOT compare
     *   against the closing wall; instead returns an extra-corner alert
     *   («La pianta ha N angoli, questo è in più»).
     * - For `wallIdx in 0..(n - 2)`: compares wall length (> 20 cm) AND, from the 3rd corner
     *   onward (`wallIdx >= 1`), compares the signed turn from wall `wallIdx - 1` to `wallIdx`
     *   (> 20° -> «La pianta gira dall'altra parte: controlla verso e angolo di partenza»).
     */
    fun checkOpenWallDiscrepancy(
        orderedPlanCorners: List<Point2D>,
        measuredCorners: List<Point2D>,
        lengthThresholdMeters: Float = DISCREPANCY_THRESHOLD_METERS,
        turnThresholdDeg: Float = TURN_DISCREPANCY_THRESHOLD_DEG
    ): WallDiscrepancyAlert? {
        val n = orderedPlanCorners.size
        val m = measuredCorners.size
        if (n < 3 || m < 2) return null
        val wallIdx = m - 2
        if (wallIdx > n - 2) {
            return WallDiscrepancyAlert(
                wallIndex = wallIdx,
                extraCornerPlanCount = n
            )
        }
        return checkWallDiscrepancy(
            orderedPlanCorners = orderedPlanCorners,
            measuredCorners = measuredCorners,
            wallIndex = wallIdx,
            isClosingWall = false,
            lengthThresholdMeters = lengthThresholdMeters,
            turnThresholdDeg = turnThresholdDeg
        )
    }

    /**
     * Checks the closing wall (`(n - 1) -> 0`) once the room closes with `measuredCorners.size == n`,
     * evaluating BOTH closing length (> 20 cm) and signed turn at corner `n - 1` (> 20°).
     */
    fun checkClosingWallDiscrepancy(
        orderedPlanCorners: List<Point2D>,
        measuredCorners: List<Point2D>,
        fromPlanCornerIndices: Set<Int> = emptySet(),
        lengthThresholdMeters: Float = DISCREPANCY_THRESHOLD_METERS,
        turnThresholdDeg: Float = TURN_DISCREPANCY_THRESHOLD_DEG
    ): WallDiscrepancyAlert? {
        val n = orderedPlanCorners.size
        if (n < 3 || measuredCorners.size != n) return null
        val lastIdx = n - 1
        if (lastIdx in fromPlanCornerIndices || 0 in fromPlanCornerIndices) return null
        return checkWallDiscrepancy(
            orderedPlanCorners = orderedPlanCorners,
            measuredCorners = measuredCorners,
            wallIndex = lastIdx,
            isClosingWall = true,
            lengthThresholdMeters = lengthThresholdMeters,
            turnThresholdDeg = turnThresholdDeg
        )
    }

    /**
     * Checks wall [wallIndex] for length discrepancy (> 20 cm) and signed turn discrepancy (> 20°,
     * from corner #3 onward).
     * - When [isClosingWall] is false, [wallIndex] is strictly capped to `0..(n - 2)`; any index
     *   beyond `n - 2` returns an extra-corner alert instead of falsely comparing against closing wall `n - 1`.
     * - When [isClosingWall] is true, evaluates closing wall `(n - 1) -> 0` when `measuredCorners.size == n`.
     */
    fun checkWallDiscrepancy(
        orderedPlanCorners: List<Point2D>,
        measuredCorners: List<Point2D>,
        wallIndex: Int,
        isClosingWall: Boolean = false,
        lengthThresholdMeters: Float = DISCREPANCY_THRESHOLD_METERS,
        turnThresholdDeg: Float = TURN_DISCREPANCY_THRESHOLD_DEG
    ): WallDiscrepancyAlert? {
        val n = orderedPlanCorners.size
        if (n < 3 || wallIndex < 0) return null

        val aIdx: Int
        val bIdx: Int
        if (isClosingWall) {
            if (wallIndex != n - 1 || measuredCorners.size != n) return null
            aIdx = n - 1
            bIdx = 0
        } else {
            if (wallIndex > n - 2) {
                return WallDiscrepancyAlert(
                    wallIndex = wallIndex,
                    extraCornerPlanCount = n
                )
            }
            aIdx = wallIndex
            bIdx = wallIndex + 1
        }
        if (aIdx !in measuredCorners.indices || bIdx !in measuredCorners.indices) return null

        val planLen = RoomGeometryEngine.distance(orderedPlanCorners[aIdx], orderedPlanCorners[bIdx])
        val measuredLen = RoomGeometryEngine.distance(measuredCorners[aIdx], measuredCorners[bIdx])
        val diff = measuredLen - planLen
        val lengthExceeds = abs(diff) > lengthThresholdMeters + 0.0005f

        var planTurn: Float? = null
        var measTurn: Float? = null
        var turnDiff: Float? = null
        var turnExceeds = false
        if (wallIndex >= 1) {
            val prevIdx = wallIndex - 1
            if (prevIdx in measuredCorners.indices) {
                planTurn = signedTurnDeg(
                    orderedPlanCorners[prevIdx],
                    orderedPlanCorners[aIdx],
                    orderedPlanCorners[bIdx]
                )
                measTurn = signedTurnDeg(
                    measuredCorners[prevIdx],
                    measuredCorners[aIdx],
                    measuredCorners[bIdx]
                )
                if (planTurn != null && measTurn != null) {
                    val td = angularDifferenceDeg(planTurn, measTurn)
                    turnDiff = td
                    turnExceeds = td > turnThresholdDeg + 0.01f
                }
            }
        }

        return if (lengthExceeds || turnExceeds) {
            WallDiscrepancyAlert(
                wallIndex = wallIndex,
                planLengthMeters = planLen,
                measuredLengthMeters = measuredLen,
                diffMeters = diff,
                lengthExceedsTolerance = lengthExceeds,
                planTurnDeg = planTurn,
                measuredTurnDeg = measTurn,
                turnDiffDeg = turnDiff,
                turnExceedsTolerance = turnExceeds
            )
        } else {
            null
        }
    }

    /**
     * Builds the final wall-by-wall comparison table (Pianta, Rilevata, Differenza),
     * marking walls touching «da pianta» corners and walls whose signed turn differs by > 20°.
     */
    fun buildWallComparisonTable(
        orderedPlanCorners: List<Point2D>,
        measuredCorners: List<Point2D>,
        fromPlanCornerIndices: Set<Int> = emptySet(),
        isMeasuredClosed: Boolean = true,
        turnThresholdDeg: Float = TURN_DISCREPANCY_THRESHOLD_DEG
    ): List<PlanWallComparisonRow> {
        val n = orderedPlanCorners.size
        val m = measuredCorners.size
        val planLengths = if (n >= 3) {
            RoomGeometryEngine.wallLengths(orderedPlanCorners, closed = true)
        } else {
            emptyList()
        }
        val closedMeasured = isMeasuredClosed && m >= 3
        val measuredLengths = if (m >= 2) {
            RoomGeometryEngine.wallLengths(measuredCorners, closed = closedMeasured)
        } else {
            emptyList()
        }
        val sameCornerCount = n >= 3 && m == n
        val totalWalls = maxOf(planLengths.size, measuredLengths.size)

        return List(totalWalls) { idx ->
            // When corner counts differ, never pair an extra open wall (idx >= n - 1) against the plan's closing wall
            val pairWithPlan = sameCornerCount || idx <= n - 2
            val pLen = if (pairWithPlan) planLengths.getOrNull(idx) else null
            val mLen = measuredLengths.getOrNull(idx)
            val diff = if (pLen != null && mLen != null) mLen - pLen else null
            val bIdx = if (m > 0) (idx + 1) % m else -1
            val touchesFromPlan = (mLen != null) &&
                (idx in fromPlanCornerIndices || bIdx in fromPlanCornerIndices)

            val turnDiff: Float? = when {
                sameCornerCount && closedMeasured && idx in 0 until n -> {
                    val prev = (idx - 1 + n) % n
                    val next = (idx + 1) % n
                    val pt = signedTurnDeg(orderedPlanCorners[prev], orderedPlanCorners[idx], orderedPlanCorners[next])
                    val mt = signedTurnDeg(measuredCorners[prev], measuredCorners[idx], measuredCorners[next])
                    if (pt != null && mt != null) angularDifferenceDeg(pt, mt) else null
                }
                idx >= 1 && idx <= n - 2 && idx <= m - 2 -> {
                    val pt = signedTurnDeg(orderedPlanCorners[idx - 1], orderedPlanCorners[idx], orderedPlanCorners[idx + 1])
                    val mt = signedTurnDeg(measuredCorners[idx - 1], measuredCorners[idx], measuredCorners[idx + 1])
                    if (pt != null && mt != null) angularDifferenceDeg(pt, mt) else null
                }
                else -> null
            }
            val turnMismatch = turnDiff != null && turnDiff > turnThresholdDeg + 0.01f

            PlanWallComparisonRow(
                wallIndex = idx,
                planMeters = pLen,
                measuredMeters = mLen,
                diffMeters = diff,
                usesFromPlanCorner = touchesFromPlan,
                turnDiffDeg = turnDiff,
                hasTurnMismatch = turnMismatch
            )
        }
    }

    fun formatMetersComma(meters: Float): String =
        String.format(Locale.ITALY, "%.2f", meters)

    fun formatSignedDiffComma(diffMeters: Float): String {
        val sign = if (diffMeters >= 0f) "+" else "−"
        return "$sign${String.format(Locale.ITALY, "%.2f", abs(diffMeters))} m"
    }
}

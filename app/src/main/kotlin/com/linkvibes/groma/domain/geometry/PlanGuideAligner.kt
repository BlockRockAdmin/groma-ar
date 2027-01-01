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
 * Alert emitted whenever a newly measured wall differs by more than 20 cm from the reference plan.
 */
data class WallDiscrepancyAlert(
    val wallIndex: Int,
    val planLengthMeters: Float,
    val measuredLengthMeters: Float,
    val diffMeters: Float
) {
    val formattedComparisonIt: String
        get() = "pianta ${PlanGuideAligner.formatMetersComma(planLengthMeters)} · " +
            "rilevata ${PlanGuideAligner.formatMetersComma(measuredLengthMeters)}"
}

/**
 * Single row of the final wall-by-wall comparison table (Pianta vs Rilevata vs Differenza).
 */
data class PlanWallComparisonRow(
    val wallIndex: Int,
    val planMeters: Float?,
    val measuredMeters: Float?,
    val diffMeters: Float?,
    val usesFromPlanCorner: Boolean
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
     * Checks wall [wallIndex] (`wallIndex -> (wallIndex + 1) % n`) for a discrepancy exceeding
     * [thresholdMeters] (default 20 cm). Works for the 1st wall (`wallIndex = 0`) as soon as
     * the 2nd corner is fixed, and also for the closing wall (`wallIndex = n - 1`) once all
     * `n` corners are present.
     */
    fun checkWallDiscrepancy(
        orderedPlanCorners: List<Point2D>,
        measuredCorners: List<Point2D>,
        wallIndex: Int,
        thresholdMeters: Float = DISCREPANCY_THRESHOLD_METERS
    ): WallDiscrepancyAlert? {
        val n = orderedPlanCorners.size
        if (n < 3 || wallIndex !in 0 until n) return null
        val aIdx = wallIndex
        val bIdx = (wallIndex + 1) % n
        if (aIdx !in measuredCorners.indices || bIdx !in measuredCorners.indices) return null

        val planLen = RoomGeometryEngine.distance(orderedPlanCorners[aIdx], orderedPlanCorners[bIdx])
        val measuredLen = RoomGeometryEngine.distance(measuredCorners[aIdx], measuredCorners[bIdx])
        val diff = measuredLen - planLen
        return if (abs(diff) > thresholdMeters + 0.0005f) {
            WallDiscrepancyAlert(
                wallIndex = wallIndex,
                planLengthMeters = planLen,
                measuredLengthMeters = measuredLen,
                diffMeters = diff
            )
        } else {
            null
        }
    }

    /**
     * Builds the final wall-by-wall comparison table (Pianta, Rilevata, Differenza) for every wall.
     */
    fun buildWallComparisonTable(
        orderedPlanCorners: List<Point2D>,
        measuredCorners: List<Point2D>,
        fromPlanCornerIndices: Set<Int> = emptySet(),
        isMeasuredClosed: Boolean = true
    ): List<PlanWallComparisonRow> {
        val planLengths = if (orderedPlanCorners.size >= 3) {
            RoomGeometryEngine.wallLengths(orderedPlanCorners, closed = true)
        } else {
            emptyList()
        }
        val measuredLengths = if (measuredCorners.size >= 2) {
            RoomGeometryEngine.wallLengths(measuredCorners, closed = isMeasuredClosed && measuredCorners.size >= 3)
        } else {
            emptyList()
        }
        val totalWalls = maxOf(planLengths.size, measuredLengths.size)
        val measuredCount = measuredCorners.size

        return List(totalWalls) { idx ->
            val pLen = planLengths.getOrNull(idx)
            val mLen = measuredLengths.getOrNull(idx)
            val diff = if (pLen != null && mLen != null) mLen - pLen else null
            val bIdx = if (measuredCount > 0) (idx + 1) % measuredCount else -1
            val touchesFromPlan = idx in fromPlanCornerIndices ||
                (mLen != null && bIdx in fromPlanCornerIndices)
            PlanWallComparisonRow(
                wallIndex = idx,
                planMeters = pLen,
                measuredMeters = mLen,
                diffMeters = diff,
                usesFromPlanCorner = touchesFromPlan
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

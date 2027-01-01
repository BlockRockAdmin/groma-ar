package com.linkvibes.groma.ar

import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Point2D
import kotlin.math.abs

/**
 * Result of validating a candidate horizontal ARCore hit against the room's floor elevation.
 */
sealed interface FloorElevationCheck {
    data class Accepted(val referenceFloorY: Float) : FloorElevationCheck
    data class RejectedTooHighOrOffPlane(
        val deltaMeters: Float,
        val referenceFloorY: Float,
        val reasonIt: String
    ) : FloorElevationCheck
}

/**
 * Pure, deterministic policy preventing elevated horizontal surfaces (tables, beds, counters)
 * from being accepted as floor corners during ARCore room measurement.
 */
object FloorPlanePolicy {
    const val FLOOR_TOLERANCE_METERS = 0.05f

    /**
     * Validates a candidate horizontal upward-facing hit at [hitY]:
     * - Before the first corner ([lockedFloorY] == null): accepts only hits within ±5 cm of the
     *   lowest tracked horizontal plane ([lowestTrackedPlaneY]) so tables/beds above the floor are rejected.
     * - After the first corner ([lockedFloorY] != null): accepts only hits within ±5 cm of [lockedFloorY].
     */
    fun evaluate(
        hitY: Float,
        lockedFloorY: Float?,
        lowestTrackedPlaneY: Float?,
        toleranceMeters: Float = FLOOR_TOLERANCE_METERS
    ): FloorElevationCheck {
        val referenceY = lockedFloorY ?: lowestTrackedPlaneY ?: hitY
        val delta = hitY - referenceY
        return if (abs(delta) <= toleranceMeters) {
            FloorElevationCheck.Accepted(referenceFloorY = referenceY)
        } else {
            val deltaCm = (delta * 100f).toInt()
            val sign = if (deltaCm > 0) "+" else ""
            val msg = if (lockedFloorY == null) {
                "Piano rialzato (${sign}${deltaCm} cm): inquadra il pavimento più basso"
            } else {
                "Quota diversa dal pavimento (${sign}${deltaCm} cm): punta a terra"
            }
            FloorElevationCheck.RejectedTooHighOrOffPlane(
                deltaMeters = delta,
                referenceFloorY = referenceY,
                reasonIt = msg
            )
        }
    }
}

/**
 * Pure policy preventing ARCore coordinate-system mixing when the user leaves the Rilievo tab
 * or when the Activity/Session is recreated mid-scan.
 */
data class SessionInterruptEvaluation(
    val shouldResetArScan: Boolean,
    val warningMessageIt: String?
)

object ArScanSessionGuard {

    const val INTERRUPTED_TAB_WARNING_IT =
        "Rilievo AR interrotto: gli angoli non salvati sono stati azzerati per evitare errori tra sessioni diverse."

    const val RECREATED_SESSION_WARNING_IT =
        "Nuova sessione ARCore avviata: rilievo precedente azzerato per mantenere coordinate coerenti."

    /**
     * Evaluates whether switching away from the scanner or disposing the ARCore session must
     * reset the in-progress scan. Only ARCore scans with placed corners are reset;
     * Manual Drawing scans are coordinate-independent and preserved.
     */
    fun onArSessionClosed(
        isArCoreMode: Boolean,
        placedCorners: List<Point2D>
    ): SessionInterruptEvaluation {
        if (!isArCoreMode || placedCorners.isEmpty()) {
            return SessionInterruptEvaluation(shouldResetArScan = false, warningMessageIt = null)
        }
        return SessionInterruptEvaluation(
            shouldResetArScan = true,
            warningMessageIt = INTERRUPTED_TAB_WARNING_IT
        )
    }

    /**
     * Evaluates whether a newly created ARCore session ID conflicts with corners recorded in an
     * earlier session (e.g. after Activity recreation).
     */
    fun onNewArSessionStarted(
        isArCoreMode: Boolean,
        previousSessionId: Long?,
        newSessionId: Long,
        placedCorners: List<Point2D>
    ): SessionInterruptEvaluation {
        if (!isArCoreMode || placedCorners.isEmpty()) {
            return SessionInterruptEvaluation(shouldResetArScan = false, warningMessageIt = null)
        }
        return if (previousSessionId != null && previousSessionId != newSessionId) {
            SessionInterruptEvaluation(
                shouldResetArScan = true,
                warningMessageIt = RECREATED_SESSION_WARNING_IT
            )
        } else {
            SessionInterruptEvaluation(shouldResetArScan = false, warningMessageIt = null)
        }
    }
}

/**
 * Rebuilds the room's 2D corner list from live ARCore Anchor poses, preserving exact cm-rounded
 * Anchor coordinates when [snap90Enabled] is false, or applying architectural angle snapping
 * strictly relative to the first wall's orientation (independent of ARCore world axes) without
 * prematurely closing distinct Anchors into corner #0.
 */
fun rebuildCornersFromAnchors(
    anchorPoints: List<Point2D>,
    snap90Enabled: Boolean
): List<Point2D> {
    if (anchorPoints.isEmpty()) return emptyList()
    if (!snap90Enabled) return anchorPoints.map { RoomGeometryEngine.roundToCm(it) }
    val result = mutableListOf<Point2D>()
    for (raw in anchorPoints) {
        val snap = RoomGeometryEngine.snapCorner(
            candidate = raw,
            existingCorners = result,
            snapEnabled = true,
            closeSnapMeters = 0f,
            relativeToFirstWall = true
        )
        result.add(snap.point)
    }
    return result
}

/**
 * Selects only those auto-detected corners that are not already covered by existing manual corners
 * (within [duplicateToleranceMeters]), preserving every manual corner and opening when merging.
 */
fun selectNewAutoCornersForMerge(
    existingCorners: List<Point2D>,
    autoCorners: List<Point2D>,
    duplicateToleranceMeters: Float = 0.35f
): List<Point2D> {
    if (autoCorners.isEmpty()) return emptyList()
    val accepted = mutableListOf<Point2D>()
    for (candidate in autoCorners) {
        val nearExisting = existingCorners.any {
            RoomGeometryEngine.distance(it, candidate) <= duplicateToleranceMeters
        }
        val nearAccepted = accepted.any {
            RoomGeometryEngine.distance(it, candidate) <= duplicateToleranceMeters
        }
        if (!nearExisting && !nearAccepted) {
            accepted.add(candidate)
        }
    }
    return accepted
}

package com.linkvibes.groma.ar

import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Opening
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
 * Identifies each vertex slot in a perimeter-ordered merge of manual and auto-detected corners,
 * allowing GL `cornerAnchors`, `rawAnchorCorners`, `corners`, and `openings` to be reordered
 * strictly together in 1:1 correspondence.
 */
sealed interface MergedCornerSlot {
    val point: Point2D
    data class ExistingManual(val manualIndex: Int, override val point: Point2D) : MergedCornerSlot
    data class NewAuto(override val point: Point2D) : MergedCornerSlot
}

sealed interface AutoMergeResult {
    data class Success(
        val slots: List<MergedCornerSlot>,
        val mergedRawCorners: List<Point2D>,
        val remappedOpenings: List<Opening>,
        val shouldClosePerimeter: Boolean,
        val addedAutoCount: Int
    ) : AutoMergeResult

    data class Rejected(val reasonIt: String) : AutoMergeResult
}

/**
 * Perimeter-preserving merge of existing manual ARCore corners + openings with newly detected
 * auto-corners:
 * - Closed auto loop: follows the closed loop's exact cyclic order (trying both directions and
 *   rotating so manual[0] leads), substituting nearby auto vertices with the user's exact manual
 *   corners so manual points are never lost and the perimeter never crosses itself.
 * - Open auto chain: evaluates in-chain substitution plus attaching unmatched auto corners in both
 *   directions (forward / reversed) at both head (in testa) and tail (in coda).
 * - Remaps every existing manual opening's [Opening.wallIndex] (and mirrors offset if a wall's
 *   direction flipped) and rejects any candidate that breaks a manual opening or produces a
 *   self-intersecting perimeter.
 */
fun mergeManualAndAutoCorners(
    manualCorners: List<Point2D>,
    manualOpenings: List<Opening>,
    autoCorners: List<Point2D>,
    autoLoopClosed: Boolean,
    matchToleranceMeters: Float = 0.35f
): AutoMergeResult {
    if (autoCorners.isEmpty()) {
        return AutoMergeResult.Rejected("Nessun angolo automatico disponibile da unire.")
    }
    if (manualCorners.isEmpty()) {
        val pts = autoCorners.map { RoomGeometryEngine.roundToCm(it) }
        val close = autoLoopClosed && pts.size >= 3
        if (RoomGeometryEngine.hasSelfIntersection(pts, closed = close)) {
            return AutoMergeResult.Rejected("Gli angoli rilevati formano un perimetro incrociato.")
        }
        return AutoMergeResult.Success(
            slots = pts.map { MergedCornerSlot.NewAuto(it) },
            mergedRawCorners = pts,
            remappedOpenings = emptyList(),
            shouldClosePerimeter = close,
            addedAutoCount = pts.size
        )
    }

    val candidates = mutableListOf<CandidateSlots>()

    if (autoLoopClosed && autoCorners.size >= 3) {
        // 1. Closed auto loop: 1-to-1 greedy nearest match between manual corners and loop vertices
        val (manualToAuto, autoToManual) = matchManualToAuto(manualCorners, autoCorners, matchToleranceMeters)
        if (manualToAuto.size != manualCorners.size) {
            return AutoMergeResult.Rejected(
                "Gli angoli auto non combaciano con tutti i tuoi punti manuali: impossibile unirli senza deformare il perimetro."
            )
        }
        val baseRing = autoCorners.mapIndexed { idx, autoPt ->
            val mIdx = autoToManual[idx]
            if (mIdx != null) {
                MergedCornerSlot.ExistingManual(mIdx, manualCorners[mIdx])
            } else {
                MergedCornerSlot.NewAuto(autoPt)
            }
        }
        // Try both cyclic windings, rotated so manual[0] starts at index 0
        for (ring in listOf(baseRing, baseRing.reversed())) {
            val startPos = ring.indexOfFirst { it is MergedCornerSlot.ExistingManual && it.manualIndex == 0 }
                .coerceAtLeast(0)
            val rotated = List(ring.size) { k -> ring[(startPos + k) % ring.size] }
            candidates.add(CandidateSlots(rotated, shouldClose = true))
        }
    } else {
        // 2. Open auto chain: try BOTH directions (forward and reversed), in-chain substitution,
        //    tail attachment (in coda), and head attachment (in testa).
        val manualSlots = manualCorners.mapIndexed { idx, pt -> MergedCornerSlot.ExistingManual(idx, pt) }

        for (dirAuto in listOf(autoCorners, autoCorners.reversed())) {
            val (manualToAuto, autoToManual) = matchManualToAuto(manualCorners, dirAuto, matchToleranceMeters)

            // 2a. If every manual corner matched a vertex in dirAuto, substitute inside dirAuto's
            //     exact chain order (handles manual corners lying in the middle of the open chain).
            if (manualToAuto.size == manualCorners.size) {
                val substituted = dirAuto.mapIndexed { idx, autoPt ->
                    val mIdx = autoToManual[idx]
                    if (mIdx != null) {
                        MergedCornerSlot.ExistingManual(mIdx, manualCorners[mIdx])
                    } else {
                        MergedCornerSlot.NewAuto(autoPt)
                    }
                }
                candidates.add(CandidateSlots(substituted, shouldClose = false))
            }

            // 2b. Collect unmatched auto corners in dirAuto's order and test tail (in coda) & head (in testa)
            val unmatchedAutoSlots = mutableListOf<MergedCornerSlot.NewAuto>()
            for (idx in dirAuto.indices) {
                if (idx in autoToManual) continue
                val pt = dirAuto[idx]
                val dupInAdded = unmatchedAutoSlots.any {
                    RoomGeometryEngine.distance(it.point, pt) <= matchToleranceMeters
                }
                if (!dupInAdded) {
                    unmatchedAutoSlots.add(MergedCornerSlot.NewAuto(pt))
                }
            }
            if (unmatchedAutoSlots.isNotEmpty()) {
                candidates.add(CandidateSlots(manualSlots + unmatchedAutoSlots, shouldClose = false))
                candidates.add(CandidateSlots(unmatchedAutoSlots + manualSlots, shouldClose = false))
            }
        }
    }

    var bestResult: ScoredMerge? = null
    var sawAlreadyCovered = false

    for (cand in candidates) {
        val slots = cand.slots
        val addedCount = slots.count { it is MergedCornerSlot.NewAuto }
        if (addedCount == 0) {
            sawAlreadyCovered = true
            continue
        }
        val pts = slots.map { it.point }

        // Require non-self-intersecting open polyline AND non-self-intersecting closed perimeter
        // (for >= 3 corners) so we never emit a crossed bowtie or broken room.
        if (RoomGeometryEngine.hasSelfIntersection(pts, closed = false)) continue
        if (pts.size >= 3 && RoomGeometryEngine.hasSelfIntersection(pts, closed = true)) continue
        if (cand.shouldClose && RoomGeometryEngine.polygonArea(pts) < 0.25f) continue

        // Remap all existing manual openings; reject if any manual wall was broken/split
        val remap = remapOpeningsForMergedSlots(
            openings = manualOpenings,
            manualCorners = manualCorners,
            slots = slots,
            isClosed = cand.shouldClose || pts.size >= 3
        ) ?: continue

        val closedPerimeter = RoomGeometryEngine.wallLengths(pts, closed = true).sum()
        val openLength = if (cand.shouldClose) 0f else RoomGeometryEngine.wallLengths(pts, closed = false).sum()
        val firstManualPos = slots.indexOfFirst { it is MergedCornerSlot.ExistingManual && it.manualIndex == 0 }
            .coerceAtLeast(0)
        val orderViolations = countManualOrderViolations(manualCorners.size, slots, cand.shouldClose || pts.size >= 3)

        // Score priority: shortest closed perimeter > preserve manual traversal & forward opening
        // direction > shortest open seam (open chains only) > smallest index shift for manual[0]
        val score = MergeScore(
            reversedManualWalls = remap.reversedCount + orderViolations,
            closedPerimeterMeters = closedPerimeter,
            openPathMeters = openLength,
            manualStartShift = firstManualPos
        )
        val result = AutoMergeResult.Success(
            slots = slots,
            mergedRawCorners = pts,
            remappedOpenings = remap.openings,
            shouldClosePerimeter = cand.shouldClose,
            addedAutoCount = addedCount
        )
        if (bestResult == null || score < bestResult.score) {
            bestResult = ScoredMerge(result, score)
        }
    }

    return bestResult?.result ?: if (sawAlreadyCovered) {
        AutoMergeResult.Rejected("Tutti gli angoli rilevati sono già presenti nel rilievo.")
    } else {
        AutoMergeResult.Rejected(
            "Impossibile unire gli angoli auto senza incrociare il perimetro: aggiungi gli angoli mancanti col mirino o usa Sostituisci."
        )
    }
}

private data class CandidateSlots(
    val slots: List<MergedCornerSlot>,
    val shouldClose: Boolean
)

private data class RemapResult(
    val openings: List<Opening>,
    val reversedCount: Int
)

private data class MergeScore(
    val reversedManualWalls: Int,
    val closedPerimeterMeters: Float,
    val openPathMeters: Float,
    val manualStartShift: Int
) : Comparable<MergeScore> {
    override fun compareTo(other: MergeScore): Int {
        // Closed perimeter difference > 2 cm dominates (avoids crossed / detour paths)
        val perimDiff = closedPerimeterMeters - other.closedPerimeterMeters
        if (abs(perimDiff) > 0.02f) return perimDiff.compareTo(0f)
        if (reversedManualWalls != other.reversedManualWalls) {
            return reversedManualWalls.compareTo(other.reversedManualWalls)
        }
        val openDiff = openPathMeters - other.openPathMeters
        if (abs(openDiff) > 0.02f) return openDiff.compareTo(0f)
        return manualStartShift.compareTo(other.manualStartShift)
    }
}

private data class ScoredMerge(
    val result: AutoMergeResult.Success,
    val score: MergeScore
)

private fun matchManualToAuto(
    manualCorners: List<Point2D>,
    autoCorners: List<Point2D>,
    toleranceMeters: Float
): Pair<Map<Int, Int>, Map<Int, Int>> {
    data class PairDist(val manualIdx: Int, val autoIdx: Int, val dist: Float)
    val pairs = mutableListOf<PairDist>()
    for (m in manualCorners.indices) {
        for (a in autoCorners.indices) {
            val d = RoomGeometryEngine.distance(manualCorners[m], autoCorners[a])
            if (d <= toleranceMeters) {
                pairs.add(PairDist(m, a, d))
            }
        }
    }
    pairs.sortBy { it.dist }
    val manualToAuto = mutableMapOf<Int, Int>()
    val autoToManual = mutableMapOf<Int, Int>()
    for (p in pairs) {
        if (p.manualIdx !in manualToAuto && p.autoIdx !in autoToManual) {
            manualToAuto[p.manualIdx] = p.autoIdx
            autoToManual[p.autoIdx] = p.manualIdx
        }
    }
    return manualToAuto to autoToManual
}

private fun countManualOrderViolations(
    manualCount: Int,
    slots: List<MergedCornerSlot>,
    isClosed: Boolean
): Int {
    if (manualCount < 2) return 0
    val manualToPos = mutableMapOf<Int, Int>()
    slots.forEachIndexed { idx, slot ->
        if (slot is MergedCornerSlot.ExistingManual) {
            manualToPos[slot.manualIndex] = idx
        }
    }
    val m = slots.size
    var violations = 0
    for (i in 0 until manualCount - 1) {
        val posA = manualToPos[i] ?: continue
        val posB = manualToPos[i + 1] ?: continue
        val forward = (posB == posA + 1) || (isClosed && posA == m - 1 && posB == 0)
        if (!forward) violations++
    }
    return violations
}

private fun remapOpeningsForMergedSlots(
    openings: List<Opening>,
    manualCorners: List<Point2D>,
    slots: List<MergedCornerSlot>,
    isClosed: Boolean
): RemapResult? {
    if (openings.isEmpty()) return RemapResult(emptyList(), reversedCount = 0)
    if (manualCorners.size < 2) return null

    val manualToNewIdx = mutableMapOf<Int, Int>()
    slots.forEachIndexed { idx, slot ->
        if (slot is MergedCornerSlot.ExistingManual) {
            manualToNewIdx[slot.manualIndex] = idx
        }
    }

    val m = slots.size
    val remapped = mutableListOf<Opening>()
    var reversedCount = 0

    for (opening in openings) {
        val startManual = opening.wallIndex
        if (startManual !in manualCorners.indices) return null
        val endManual = (startManual + 1) % manualCorners.size
        val posA = manualToNewIdx[startManual] ?: return null
        val posB = manualToNewIdx[endManual] ?: return null

        val forwardAdjacent = (posB == posA + 1) || (isClosed && posA == m - 1 && posB == 0)
        val reverseAdjacent = (posA == posB + 1) || (isClosed && posB == m - 1 && posA == 0)

        when {
            forwardAdjacent -> {
                remapped.add(opening.copy(wallIndex = posA))
            }
            reverseAdjacent -> {
                reversedCount++
                val wallLen = RoomGeometryEngine.distance(slots[posB].point, slots[posA].point)
                val mirroredOffset = (wallLen - opening.offsetFromStartMeters - opening.widthMeters)
                    .coerceIn(0.05f, (wallLen - opening.widthMeters).coerceAtLeast(0.05f))
                remapped.add(
                    opening.copy(
                        wallIndex = posB,
                        offsetFromStartMeters = mirroredOffset
                    )
                )
            }
            else -> {
                // This merge split an existing manual wall that holds an opening -> invalid!
                return null
            }
        }
    }
    return RemapResult(remapped, reversedCount)
}

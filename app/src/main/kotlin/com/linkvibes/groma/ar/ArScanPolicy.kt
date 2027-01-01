package com.linkvibes.groma.ar

import com.linkvibes.groma.domain.geometry.PlanGuideAligner
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot
import kotlin.math.sin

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

            // 2b. Collect unmatched auto corners in dirAuto's order ONLY when they form a
            //     contiguous segment (so manual corners in the middle of dirAuto do not create a
            //     broken jump across unmatched prefix+suffix). Test tail (in coda) & head (in testa).
            val unmatchedIndices = dirAuto.indices.filter { it !in autoToManual }
            val isContiguous = unmatchedIndices.isNotEmpty() &&
                (unmatchedIndices.last() - unmatchedIndices.first() + 1 == unmatchedIndices.size)
            if (isContiguous) {
                val unmatchedAutoSlots = mutableListOf<MergedCornerSlot.NewAuto>()
                for (idx in unmatchedIndices) {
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

        // Remap all existing manual openings; for open chains only map onto actual open walls
        val remap = remapOpeningsForMergedSlots(
            openings = manualOpenings,
            manualCorners = manualCorners,
            slots = slots,
            isClosed = cand.shouldClose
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

/**
 * Active ARCore corner-placement guide mode (default: ORTHO_90 referenced strictly to the 1st wall).
 */
enum class GuideMode(val labelIt: String) {
    ORTHO_90("90°"),
    STRAIGHT("Dritto"),
    FREE("Libero")
}

data class GuideLine2D(
    val origin: Point2D,
    val dirX: Float,
    val dirZ: Float
)

sealed interface GuideRayResult {
    data class Hit(
        val cornerPoint: Point2D,
        val signedLengthMeters: Float,
        val cameraDistanceMeters: Float,
        val guide: GuideLine2D
    ) : GuideRayResult

    data class TooParallel(val reasonIt: String) : GuideRayResult
    data class BehindCamera(val reasonIt: String) : GuideRayResult
    data object Unavailable : GuideRayResult
}

sealed interface CloseAt90Result {
    data class AddCornerAndClose(val missingCorner: Point2D) : CloseAt90Result
    data object DirectClose : CloseAt90Result
    data class Unavailable(val reasonIt: String) : CloseAt90Result
}

data class ClosingWallDeviation(
    val deviationDeg: Float,
    val exceedsTolerance: Boolean
)

data class NearlyOrthoSaveCheck(
    val maxWallDeviationDeg: Float,
    val squaredCorners: List<Point2D>?,
    val maxCornerShiftMeters: Float
)

/**
 * Pure 2D planar (x, z) guide solver for ARCore scanning behind furniture/obstacles.
 *
 * From the 3rd corner onward (`corners.size >= 2`), places corners strictly along the guide line
 * perpendicular (`90°`) or parallel (`Dritto`) to the previous wall (referenced to the 1st wall's
 * orthonormal frame) using ONLY horizontal camera aim intersection — no visible floor required!
 */
object Guide90Solver {
    // sin(20°) = 0.34202014: reject near-parallel aim rays where small angle noise explodes distance
    private val MIN_CROSS_SIN = sin(Math.toRadians(20.0)).toFloat()
    private const val MIN_CAMERA_DIST_METERS = 0.15f
    private const val MAX_CAMERA_DIST_METERS = 20.0f
    private const val MIN_WALL_STEP_METERS = 0.15f
    private const val MAX_WALL_STEP_METERS = 15.0f

    /**
     * Computes the active guide line passing through `corners.last()` for [guideMode], anchored to
     * the 1st wall's orthonormal basis (`corners[0] -> corners[1]`).
     */
    fun computeGuideLine(corners: List<Point2D>, guideMode: GuideMode): GuideLine2D? {
        if (guideMode == GuideMode.FREE || corners.size < 2) return null
        val c0 = corners[0]
        val c1 = corners[1]
        val fDx = c1.x - c0.x
        val fDz = c1.y - c0.y
        val fLen = hypot(fDx, fDz)
        if (fLen < 0.05f) return null
        val u0x = fDx / fLen
        val u0z = fDz / fLen
        val v0x = -u0z
        val v0z = u0x

        val prev = corners[corners.size - 2]
        val last = corners.last()
        val pDx = last.x - prev.x
        val pDz = last.y - prev.y
        val pLen = hypot(pDx, pDz)
        if (pLen < 0.05f) return null
        val pUx = pDx / pLen
        val pUz = pDz / pLen

        // Snap previous wall axis onto the 1st wall's orthonormal frame when within 25° so
        // cumulative drift never tilts subsequent 90° walls in L/U rooms.
        val alongU0 = abs(pUx * u0x + pUz * u0z)
        val alongV0 = abs(pUx * v0x + pUz * v0z)
        val prevAxisX: Float
        val prevAxisZ: Float
        when {
            alongU0 >= 0.90f -> {
                val sign = if (pUx * u0x + pUz * u0z >= 0f) 1f else -1f
                prevAxisX = u0x * sign
                prevAxisZ = u0z * sign
            }
            alongV0 >= 0.90f -> {
                val sign = if (pUx * v0x + pUz * v0z >= 0f) 1f else -1f
                prevAxisX = v0x * sign
                prevAxisZ = v0z * sign
            }
            else -> {
                prevAxisX = pUx
                prevAxisZ = pUz
            }
        }

        return when (guideMode) {
            GuideMode.ORTHO_90 -> GuideLine2D(origin = last, dirX = -prevAxisZ, dirZ = prevAxisX)
            GuideMode.STRAIGHT -> GuideLine2D(origin = last, dirX = prevAxisX, dirZ = prevAxisZ)
            GuideMode.FREE -> null
        }
    }

    /**
     * Exact planar (x, z) ray-guide intersection (no floor needed):
     *   c = normalized horizontal camera aim direction
     *   u = unit guide line direction
     *   w = ultimoAngolo - camera
     *   k = c.x * u.z - c.z * u.x       (reject if |k| < sin(20°))
     *   s = (w.x * u.z - w.z * u.x) / k (must be > 0, in front of camera)
     *   t = (w.x * c.z - w.z * c.x) / k
     *   angolo = ultimoAngolo + t * u
     */
    fun intersectAimWithGuide(
        camX: Float,
        camZ: Float,
        aimDirX: Float,
        aimDirZ: Float,
        guide: GuideLine2D
    ): GuideRayResult {
        val cLen = hypot(aimDirX, aimDirZ)
        if (cLen < 0.15f) return GuideRayResult.Unavailable
        val cx = aimDirX / cLen
        val cz = aimDirZ / cLen

        val ux = guide.dirX
        val uz = guide.dirZ
        val wx = guide.origin.x - camX
        val wz = guide.origin.y - camZ

        val k = cx * uz - cz * ux
        if (abs(k) < MIN_CROSS_SIN) {
            return GuideRayResult.TooParallel("Spostati di lato: mira quasi parallela alla guida")
        }

        val s = (wx * uz - wz * ux) / k
        if (!s.isFinite() || s <= MIN_CAMERA_DIST_METERS || s > MAX_CAMERA_DIST_METERS) {
            return GuideRayResult.BehindCamera("Inquadra lo spigolo lungo la linea guida")
        }

        val t = (wx * cz - wz * cx) / k
        if (!t.isFinite() || abs(t) < MIN_WALL_STEP_METERS || abs(t) > MAX_WALL_STEP_METERS) {
            return GuideRayResult.BehindCamera("Avvicina o allontana la mira lungo la guida")
        }

        val corner = RoomGeometryEngine.roundToCm(
            Point2D(guide.origin.x + t * ux, guide.origin.y + t * uz)
        )
        return GuideRayResult.Hit(
            cornerPoint = corner,
            signedLengthMeters = t,
            cameraDistanceMeters = s,
            guide = guide
        )
    }

    /**
     * Computes an exact corner at [lengthMeters] (entered from a tape measure) along [guide]
     * in direction [directionSign] (+1f or -1f).
     */
    fun pointAtMeasuredLength(
        guide: GuideLine2D,
        lengthMeters: Float,
        directionSign: Float = 1f
    ): Point2D? {
        if (!lengthMeters.isFinite() || lengthMeters < 0.10f || lengthMeters > 25.0f) return null
        val sign = if (directionSign >= 0f) 1f else -1f
        return RoomGeometryEngine.roundToCm(
            Point2D(
                guide.origin.x + sign * lengthMeters * guide.dirX,
                guide.origin.y + sign * lengthMeters * guide.dirZ
            )
        )
    }

    /**
     * «Chiudi a 90°»: when the last wall is perpendicular to the 1st wall (rectangles, L-shapes,
     * U-shapes), computes the missing 90° closing corner automatically and validates against
     * self-intersections. Also supports direct closure if the last corner already sits on c0's
     * perpendicular axis.
     */
    fun computeCloseAt90(corners: List<Point2D>): CloseAt90Result {
        if (corners.size < 3) return CloseAt90Result.Unavailable("Servono almeno 3 angoli")
        val c0 = corners[0]
        val c1 = corners[1]
        val fDx = c1.x - c0.x
        val fDz = c1.y - c0.y
        val fLen = hypot(fDx, fDz)
        if (fLen < 0.10f) return CloseAt90Result.Unavailable("1ª parete troppo corta")
        val u0x = fDx / fLen
        val u0z = fDz / fLen
        val v0x = -u0z
        val v0z = u0x

        val prev = corners[corners.size - 2]
        val last = corners.last()
        val lDx = last.x - prev.x
        val lDz = last.y - prev.y
        val lLen = hypot(lDx, lDz)
        if (lLen < 0.10f) return CloseAt90Result.Unavailable("Ultima parete troppo corta")
        val uLx = lDx / lLen
        val uLz = lDz / lLen

        val dotFirstLast = abs(u0x * uLx + u0z * uLz)
        val relX = last.x - c0.x
        val relZ = last.y - c0.y
        val du = relX * u0x + relZ * u0z
        val dv = relX * v0x + relZ * v0z

        // Case A: last wall is perpendicular to first wall -> compute missing corner c0 + dv * v0
        if (dotFirstLast <= 0.26f) { // within 90° ± 15°
            val missing = RoomGeometryEngine.roundToCm(Point2D(c0.x + dv * v0x, c0.y + dv * v0z))
            if (RoomGeometryEngine.distance(missing, c0) < 0.20f ||
                RoomGeometryEngine.distance(missing, last) < 0.20f
            ) {
                return CloseAt90Result.Unavailable("Ultimo angolo già vicino al 1°")
            }
            val candidate = corners + missing
            if (RoomGeometryEngine.hasSelfIntersection(candidate, closed = true) ||
                RoomGeometryEngine.polygonArea(candidate) < 0.25f
            ) {
                return CloseAt90Result.Unavailable("La chiusura incrocerebbe una parete")
            }
            return CloseAt90Result.AddCornerAndClose(missing)
        }

        // Case B: last wall is parallel to first wall and already ends on c0's perpendicular axis
        if (dotFirstLast >= 0.90f) {
            if (dotFirstLast >= 0.96f && abs(du) <= 0.20f && abs(dv) >= 0.20f) {
                return if (!RoomGeometryEngine.hasSelfIntersection(corners, closed = true) &&
                    RoomGeometryEngine.polygonArea(corners) >= 0.25f
                ) {
                    CloseAt90Result.DirectClose
                } else {
                    CloseAt90Result.Unavailable("La chiusura incrocerebbe una parete")
                }
            }
            return CloseAt90Result.Unavailable("Ultima parete parallela alla 1ª")
        }

        return CloseAt90Result.Unavailable("Ultima parete non a 90° con la 1ª")
    }
}

/**
 * Measures how many degrees the closing wall (`corners.last() -> corners.first()`) deviates from
 * the 1st wall's orthogonal axes (`u0` parallel or `v0` perpendicular).
 * In 90° mode, a deviation > 5° warns the user before saving to inspect corner #1.
 */
fun evaluateClosingWall90Deviation(
    corners: List<Point2D>,
    maxDeviationDeg: Float = 5.0f
): ClosingWallDeviation? {
    if (corners.size < 3) return null
    val c0 = corners[0]
    val c1 = corners[1]
    val fDx = c1.x - c0.x
    val fDz = c1.y - c0.y
    val fLen = hypot(fDx, fDz)
    if (fLen < 0.05f) return null
    val u0x = fDx / fLen
    val u0z = fDz / fLen
    val v0x = -u0z
    val v0z = u0x

    val last = corners.last()
    val cDx = c0.x - last.x
    val cDz = c0.y - last.y
    val cLen = hypot(cDx, cDz)
    if (cLen < 0.05f) return null
    val uCx = cDx / cLen
    val uCz = cDz / cLen

    val cosAlign = maxOf(
        abs(uCx * u0x + uCz * u0z),
        abs(uCx * v0x + uCz * v0z)
    ).coerceIn(0f, 1f)
    val deviationDeg = Math.toDegrees(acos(cosAlign.toDouble())).toFloat()
    return ClosingWallDeviation(
        deviationDeg = deviationDeg,
        exceedsTolerance = deviationDeg > maxDeviationDeg
    )
}

/**
 * Computes the maximum deviation in degrees of ANY wall `i -> (i + 1) % n` (closing wall included!)
 * from the 1st wall's orthogonal axes (`u0` parallel or `v0` perpendicular).
 */
fun maxWallDeviationFromFirstWallAxesDeg(corners: List<Point2D>): Float? {
    val n = corners.size
    if (n < 3) return null
    val c0 = corners[0]
    val c1 = corners[1]
    val fDx = c1.x - c0.x
    val fDz = c1.y - c0.y
    val fLen = hypot(fDx, fDz)
    if (fLen < 0.05f) return null
    val u0x = fDx / fLen
    val u0z = fDz / fLen
    val v0x = -u0z
    val v0z = u0x

    var maxDevDeg = 0f
    for (i in 0 until n) {
        val a = corners[i]
        val b = corners[(i + 1) % n]
        val dx = b.x - a.x
        val dz = b.y - a.y
        val len = hypot(dx, dz)
        if (len < 0.05f) continue
        val ux = dx / len
        val uz = dz / len
        val cosAlign = maxOf(
            abs(ux * u0x + uz * u0z),
            abs(ux * v0x + uz * v0z)
        ).coerceIn(0f, 1f)
        val deg = Math.toDegrees(acos(cosAlign.toDouble())).toFloat()
        if (deg > maxDevDeg) maxDevDeg = deg
    }
    return maxDevDeg
}

/**
 * Evaluates a room before saving in ANY scanner mode (90°, Dritto, OR Libero):
 * - Checks every wall `i -> (i + 1) % n` (including the closing wall!) against the 1st wall's
 *   orthogonal axes (`u0` parallel or `v0` perpendicular).
 * - If ALL walls are within [maxOrthoRoomDeg] (20°) of the 1st wall's axes (rectilinear room)
 *   AND at least one wall deviates by more than [warnThresholdDeg] (5°):
 *   Attempts `squareUpRoomTo90` and RE-CHECKS EVERY WALL (including the closing wall!).
 *   Offers `squaredCorners` ONLY if every wall of the squared room is within [maxSquaredResidualDeg] (1°);
 *   otherwise returns `squaredCorners = null` so the UI does not offer a broken «Raddrizza a 90°»
 *   and instead warns «La stanza non si chiude a 90°: ricontrolla il 1° angolo».
 * - Returns null if the room intentionally has non-orthogonal walls (> 20°) or all walls are <= 5°.
 */
fun evaluateNearlyOrthoSaveCheck(
    corners: List<Point2D>,
    warnThresholdDeg: Float = 5.0f,
    maxOrthoRoomDeg: Float = 20.0f,
    maxSquaredResidualDeg: Float = 1.0f
): NearlyOrthoSaveCheck? {
    val maxDevDeg = maxWallDeviationFromFirstWallAxesDeg(corners) ?: return null
    if (maxDevDeg > maxOrthoRoomDeg) {
        // Room has an intentional diagonal/non-orthogonal wall (> 20°) -> do not nag
        return null
    }
    if (maxDevDeg <= warnThresholdDeg) return null

    val tempRoom = RoomModel(name = "", corners = corners)
    val squared = RoomGeometryEngine.squareUpRoomTo90(tempRoom).corners
    val squaredMaxDev = maxWallDeviationFromFirstWallAxesDeg(squared)
    val canSquare = squared.size == corners.size &&
        squared != corners &&
        !RoomGeometryEngine.hasSelfIntersection(squared, closed = true) &&
        RoomGeometryEngine.polygonArea(squared) >= 0.20f &&
        squaredMaxDev != null &&
        squaredMaxDev <= maxSquaredResidualDeg
    val maxShift = if (canSquare) {
        corners.indices.maxOf { idx -> RoomGeometryEngine.distance(corners[idx], squared[idx]) }
    } else {
        0f
    }
    return NearlyOrthoSaveCheck(
        maxWallDeviationDeg = maxDevDeg,
        squaredCorners = if (canSquare) squared else null,
        maxCornerShiftMeters = maxShift
    )
}

/**
 * Confirmation prompt required before saving an OPEN (unclosed) room so the user never saves
 * a half-finished scan by mistake.
 */
sealed interface OpenRoomSavePrompt {
    val closingWallMeters: Float
    val messageIt: String
    val confirmSaveLabelIt: String

    data class WithPlanGuide(
        val placedCorners: Int,
        val planCorners: Int,
        override val closingWallMeters: Float
    ) : OpenRoomSavePrompt {
        override val messageIt: String
            get() = if (placedCorners < planCorners) {
                "Hai fissato $placedCorners angoli su $planCorners della pianta."
            } else {
                "Hai fissato $placedCorners angoli su $planCorners della pianta. " +
                    "La stanza è ancora aperta: la chiudo con una parete di " +
                    "${PlanGuideAligner.formatMetersComma(closingWallMeters)} m?"
            }
        override val confirmSaveLabelIt: String
            get() = if (placedCorners < planCorners) "Salva lo stesso" else "Chiudi e salva"
    }

    data class WithoutPlanGuide(
        val placedCorners: Int,
        override val closingWallMeters: Float
    ) : OpenRoomSavePrompt {
        override val messageIt: String
            get() = "La stanza è ancora aperta: la chiudo con una parete di " +
                "${PlanGuideAligner.formatMetersComma(closingWallMeters)} m?"
        override val confirmSaveLabelIt: String
            get() = "Chiudi e salva"
    }
}

/**
 * Evaluates whether saving requires an open-room confirmation prompt:
 * - Closed rooms or < 3 corners: returns null (no open-room confirmation needed).
 * - Open room with an active plan guide: returns [OpenRoomSavePrompt.WithPlanGuide]
 *   («Hai fissato 3 angoli su 8 della pianta» -> «Continua il rilievo» / «Salva lo stesso»).
 * - Open room without a plan guide: returns [OpenRoomSavePrompt.WithoutPlanGuide]
 *   («La stanza è ancora aperta: la chiudo con una parete di X,XX m?»).
 */
fun evaluateOpenRoomSavePrompt(
    corners: List<Point2D>,
    isClosed: Boolean,
    planGuideCornerCount: Int?
): OpenRoomSavePrompt? {
    if (isClosed || corners.size < 3) return null
    val closingMeters = RoomGeometryEngine.distance(corners.last(), corners.first())
    return if (planGuideCornerCount != null && planGuideCornerCount >= 3) {
        OpenRoomSavePrompt.WithPlanGuide(
            placedCorners = corners.size,
            planCorners = planGuideCornerCount,
            closingWallMeters = closingMeters
        )
    } else {
        OpenRoomSavePrompt.WithoutPlanGuide(
            placedCorners = corners.size,
            closingWallMeters = closingMeters
        )
    }
}

/**
 * Realigns all existing corners by the drift delta observed when re-aiming at [cornerIndex]
 * after a temporary tracking loss.
 */
fun shiftCornersForRealignment(
    corners: List<Point2D>,
    cornerIndex: Int,
    realignedCornerPos: Point2D
): Pair<List<Point2D>, Float> {
    if (cornerIndex !in corners.indices) return corners to 0f
    val old = corners[cornerIndex]
    val dx = realignedCornerPos.x - old.x
    val dy = realignedCornerPos.y - old.y
    val shiftMeters = hypot(dx, dy)
    val shifted = corners.map { p ->
        RoomGeometryEngine.roundToCm(Point2D(p.x + dx, p.y + dy))
    }
    return shifted to shiftMeters
}

package com.linkvibes.groma

import com.linkvibes.groma.ar.GuideMode
import com.linkvibes.groma.ar.OpenRoomSavePrompt
import com.linkvibes.groma.ar.evaluateOpenRoomSavePrompt
import com.linkvibes.groma.data.ProjectRepository
import com.linkvibes.groma.domain.geometry.PlanGuideAligner
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.geometry.RoomMeshBuilder
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.UnitSystem
import com.linkvibes.groma.ui.components.computeWallLabelCenterPx
import com.linkvibes.groma.ui.components.planPickerCornerLabels
import com.linkvibes.groma.ui.viewmodel.ActivePlanGuideState
import com.linkvibes.groma.ui.viewmodel.ActiveScanState
import com.linkvibes.groma.ui.viewmodel.ScannerMode
import com.linkvibes.groma.ui.viewmodel.applyRedoLastCornerForDiscrepancy
import com.linkvibes.groma.ui.viewmodel.applySelectScannerMode
import com.linkvibes.groma.ui.viewmodel.applyStartPlanGuide
import com.linkvibes.groma.ui.viewmodel.resetScanAfterArInterruption
import com.linkvibes.groma.ui.viewmodel.resolvePostSavePlanGuideAndComparison
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class PlanGuideAlignerTest {

    private val rectangle4x3 = listOf(
        Point2D(0.0f, 0.0f),
        Point2D(4.05f, 0.0f),
        Point2D(4.05f, 3.10f),
        Point2D(0.0f, 3.10f)
    )

    private val lShape6 = listOf(
        Point2D(0.0f, 0.0f),
        Point2D(5.20f, 0.0f),
        Point2D(5.20f, 2.40f),
        Point2D(2.60f, 2.40f),
        Point2D(2.60f, 4.60f),
        Point2D(0.0f, 4.60f)
    )

    private val uShape8 = listOf(
        Point2D(0.0f, 0.0f),
        Point2D(6.00f, 0.0f),
        Point2D(6.00f, 4.20f),
        Point2D(4.30f, 4.20f),
        Point2D(4.30f, 2.10f),
        Point2D(1.80f, 2.10f),
        Point2D(1.80f, 4.20f),
        Point2D(0.0f, 4.20f)
    )

    private fun rigidTransform(
        pts: List<Point2D>,
        angleDeg: Double,
        tx: Float,
        ty: Float
    ): List<Point2D> {
        val rad = angleDeg * PI / 180.0
        val c = cos(rad).toFloat()
        val s = sin(rad).toFloat()
        return pts.map { p ->
            Point2D(
                x = c * p.x - s * p.y + tx,
                y = s * p.x + c * p.y + ty
            )
        }
    }

    private fun assertAllStartsAndDirectionsAlignStrictlySE2(
        plan: List<Point2D>,
        label: String,
        worldAngleDeg: Double,
        tx: Float,
        ty: Float
    ) {
        val n = plan.size
        for (startIdx in 0 until n) {
            val forwardAdj = (startIdx + 1) % n
            val backwardAdj = (startIdx - 1 + n) % n

            // Non-adjacent corner MUST be rejected (never guess the wall from length!)
            if (n >= 4) {
                val oppositeIdx = (startIdx + 2) % n
                assertNull(
                    "$label start=$startIdx opposite=$oppositeIdx must be rejected",
                    PlanGuideAligner.orderPlanCorners(plan, startIdx, oppositeIdx)
                )
            }

            for (secondIdx in listOf(forwardAdj, backwardAdj)) {
                val dirLabel = if (secondIdx == forwardAdj) "CW/+1" else "CCW/-1"
                val ordered = PlanGuideAligner.orderPlanCorners(plan, startIdx, secondIdx)
                assertNotNull("$label start=$startIdx dir=$dirLabel must order cleanly", ordered)
                assertEquals(n, ordered!!.size)
                assertEquals(plan[startIdx], ordered[0])
                assertEquals(plan[secondIdx], ordered[1])

                // Simulate phone walking the room in an arbitrary rotated/translated ARCore world frame
                val worldTrue = rigidTransform(ordered, worldAngleDeg, tx, ty)

                // Alignment requires at least 2 corners
                assertNull(PlanGuideAligner.alignPlanToAnchors(ordered, worldTrue.take(1)))

                // From corner 2 up to n: least-squares SE(2) alignment must recover exact rotation +
                // translation (NO mirror, NO scale) and accurately predict the next corner!
                for (k in 2..n) {
                    val noisyAnchors = worldTrue.take(k).mapIndexed { i, pt ->
                        // Deterministic 1.5 cm real AR jitter
                        val jx = if (i % 2 == 0) 0.012f else -0.010f
                        val jy = if (i % 3 == 0) -0.011f else 0.013f
                        Point2D(pt.x + jx, pt.y + jy)
                    }
                    val alignment = PlanGuideAligner.alignPlanToAnchors(ordered, noisyAnchors)
                    assertNotNull("$label start=$startIdx dir=$dirLabel k=$k must align", alignment)
                    val al = alignment!!

                    // Strict SO(2) orthogonality: det(R) = cos^2 + sin^2 = +1 (never mirror, never scale)
                    val detR = al.cosR * al.cosR + al.sinR * al.sinR
                    assertEquals("$label det(R) must be +1", 1.0f, detR, 1e-4f)

                    // Every wall length of aligned plan must equal exact original plan length (no scale!)
                    val origLens = RoomGeometryEngine.wallLengths(ordered, closed = true)
                    val alignedLens = RoomGeometryEngine.wallLengths(al.alignedPlanCorners, closed = true)
                    for (w in origLens.indices) {
                        assertEquals(
                            "$label wall $w length must stay unscaled",
                            origLens[w],
                            alignedLens[w],
                            0.002f
                        )
                    }

                    // Orientation (signed area) must be preserved (NEVER mirrored!)
                    val origSignedArea = signedArea2(ordered)
                    val alignedSignedArea = signedArea2(al.alignedPlanCorners)
                    assertEquals(
                        "$label signed area must preserve handedness (no reflection!)",
                        origSignedArea,
                        alignedSignedArea,
                        0.05f
                    )

                    if (k < n) {
                        assertEquals(k, al.nextCornerIndex)
                        assertNotNull(al.nextExpectedCorner)
                        val predErr = RoomGeometryEngine.distance(al.nextExpectedCorner!!, worldTrue[k])
                        assertTrue(
                            "$label start=$startIdx dir=$dirLabel k=$k predicted corner error too large: $predErr m",
                            predErr < 0.08f
                        )
                    } else {
                        assertNull(al.nextCornerIndex)
                        assertNull(al.nextExpectedCorner)
                    }
                }
            }
        }
    }

    private fun signedArea2(pts: List<Point2D>): Float {
        var s = 0.0
        for (i in pts.indices) {
            val a = pts[i]
            val b = pts[(i + 1) % pts.size]
            s += (a.x.toDouble() * b.y.toDouble() - b.x.toDouble() * a.y.toDouble())
        }
        return s.toFloat()
    }

    @Test
    fun rectangle_allCornersAndBothDirections_alignsStrictlyWithoutMirrorOrScale() {
        assertAllStartsAndDirectionsAlignStrictlySE2(
            plan = rectangle4x3,
            label = "Rectangle 4.05x3.10",
            worldAngleDeg = 37.5,
            tx = -2.4f,
            ty = 1.85f
        )
    }

    @Test
    fun lShape_allCornersAndBothDirections_alignsStrictlyWithoutMirrorOrScale() {
        assertAllStartsAndDirectionsAlignStrictlySE2(
            plan = lShape6,
            label = "L-Shape 6v",
            worldAngleDeg = -118.0,
            tx = 3.10f,
            ty = -4.25f
        )
    }

    @Test
    fun uShape_allCornersAndBothDirections_alignsStrictlyWithoutMirrorOrScale() {
        assertAllStartsAndDirectionsAlignStrictlySE2(
            plan = uShape8,
            label = "U-Shape 8v",
            worldAngleDeg = 143.0,
            tx = -0.90f,
            ty = 5.40f
        )
    }

    @Test
    fun wrongFirstWall_triggersDiscrepancyAlertImmediatelyAtCorner2WithExactValues() {
        // Plan 1st wall = 4.05 m; user accidentally walks/measures a 2.31 m wall first!
        val ordered = PlanGuideAligner.orderPlanCorners(rectangle4x3, startIndex = 0, secondIndex = 1)!!
        val measuredWrongFirst = listOf(
            Point2D(1.00f, 2.00f),
            Point2D(1.00f, 4.31f) // distance = 2.31 m vs plan 4.05 m -> diff = -1.74 m (> 20 cm)
        )

        val alert = PlanGuideAligner.checkWallDiscrepancy(
            orderedPlanCorners = ordered,
            measuredCorners = measuredWrongFirst,
            wallIndex = 0
        )
        assertNotNull("Wrong 1st wall MUST warn immediately as soon as 2nd corner is fixed", alert)
        assertEquals(0, alert!!.wallIndex)
        assertTrue(alert.lengthExceedsTolerance)
        assertFalse(alert.turnExceedsTolerance)
        assertEquals(4.05f, alert.planLengthMeters!!, 0.005f)
        assertEquals(2.31f, alert.measuredLengthMeters!!, 0.005f)
        assertEquals(-1.74f, alert.diffMeters!!, 0.005f)
        assertEquals("pianta 4,05 · rilevata 2,31", alert.formattedComparisonIt)

        // Measurement ALWAYS wins: alignment stays strictly unscaled (plan wall 0 stays 4.05 m!)
        val align = PlanGuideAligner.alignPlanToAnchors(ordered, measuredWrongFirst)!!
        val alignedWall0 = RoomGeometryEngine.distance(align.alignedPlanCorners[0], align.alignedPlanCorners[1])
        assertEquals("Plan must NEVER be scaled to match wrong 2.31 m wall", 4.05f, alignedWall0, 0.002f)

        // Within 20 cm tolerance (e.g. 3.86 m -> -19 cm) must NOT trigger alert
        val withinTol = listOf(Point2D(0f, 0f), Point2D(3.86f, 0f))
        assertNull(PlanGuideAligner.checkWallDiscrepancy(ordered, withinTol, wallIndex = 0))

        // Just over 20 cm (e.g. 3.84 m -> -21 cm) MUST trigger alert
        val justOver = listOf(Point2D(0f, 0f), Point2D(3.84f, 0f))
        val overAlert = PlanGuideAligner.checkWallDiscrepancy(ordered, justOver, wallIndex = 0)
        assertNotNull(overAlert)
        assertEquals("pianta 4,05 · rilevata 3,84", overAlert!!.formattedComparisonIt)
    }

    @Test
    fun fromPlanCorner_excludedFromLeastSquaresFit_andMarkedInComparisonTableReportAndJson() {
        val ordered = PlanGuideAligner.orderPlanCorners(lShape6, startIndex = 0, secondIndex = 1)!!
        val worldTrue = rigidTransform(ordered, angleDeg = 22.0, tx = 1.5f, ty = -0.8f)

        // User measures corners 0, 1, 2 physically, then corner 3 is behind a tall wardrobe ->
        // pins corner 3 via «Usa la pianta», then measures corner 4 and 5 physically!
        val alignAt3 = PlanGuideAligner.alignPlanToAnchors(ordered, worldTrue.take(3))!!
        val corner3FromPlan = alignAt3.nextExpectedCorner!!
        val measuredCorners = listOf(
            worldTrue[0],
            worldTrue[1],
            worldTrue[2],
            Point2D(corner3FromPlan.x + 0.50f, corner3FromPlan.y + 0.50f), // even if offset, excluded from fit!
            worldTrue[4],
            worldTrue[5]
        )
        val fromPlanSet = setOf(3)

        // Fit with fromPlanSet excluded must still recover exact true rigid alignment with ~0 RMS!
        val alignWithExcluded = PlanGuideAligner.alignPlanToAnchors(
            orderedPlanCorners = ordered,
            liveAnchors = measuredCorners,
            fromPlanCornerIndices = fromPlanSet
        )!!
        assertEquals(0.0f, alignWithExcluded.rmsResidualMeters, 0.002f)

        // Wall-by-wall comparison table: walls 2 (2->3) and 3 (3->4) touch corner 3 ("da pianta")
        val table = PlanGuideAligner.buildWallComparisonTable(
            orderedPlanCorners = ordered,
            measuredCorners = measuredCorners,
            fromPlanCornerIndices = fromPlanSet,
            isMeasuredClosed = true
        )
        assertEquals(6, table.size)
        assertFalse(table[0].usesFromPlanCorner)
        assertFalse(table[1].usesFromPlanCorner)
        assertTrue(table[2].usesFromPlanCorner)
        assertTrue(table[3].usesFromPlanCorner)
        assertFalse(table[4].usesFromPlanCorner)
        assertFalse(table[5].usesFromPlanCorner)
        assertEquals(5.20f, table[0].planMeters!!, 0.01f)
        assertEquals(5.20f, table[0].measuredMeters!!, 0.01f)
        assertEquals(0.00f, table[0].diffMeters!!, 0.01f)

        // Verify RoomModel JSON export + legacy deserialization + Technical Report marking!
        val room = RoomModel(
            name = "Salone Guidato",
            corners = ordered,
            scannedWithArCore = true,
            fromPlanCornerIndices = fromPlanSet
        )
        val project = HouseProject(name = "Casa Test", rooms = listOf(room))

        val exportedJson = ProjectRepository.serializeProjectForExport(project)
        assertTrue("Exported JSON must include fromPlanCornerIndices", exportedJson.contains("fromPlanCornerIndices"))
        val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
        val roundTripped = json.decodeFromString<HouseProject>(exportedJson)
        assertEquals(setOf(3), roundTripped.rooms.first().fromPlanCornerIndices)

        // Legacy JSON without fromPlanCornerIndices must still deserialize cleanly with emptySet()
        val legacyJson = """{"id":"r1","name":"Vecchia Stanza","corners":[{"x":0,"y":0},{"x":4,"y":0},{"x":4,"y":3},{"x":0,"y":3}]}"""
        val legacyRoom = json.decodeFromString<RoomModel>(legacyJson)
        assertTrue(legacyRoom.fromPlanCornerIndices.isEmpty())

        // Technical report must explicitly list corners taken from plan
        val report = RoomMeshBuilder.exportTechnicalReport(project, UnitSystem.METRIC)
        assertTrue(
            "Technical report must mark corners from plan (A4)",
            report.contains("Angoli da pianta") && report.contains("A4")
        )
    }

    @Test
    fun editCorners_remapsFromPlanCornerIndicesOnInsertAndRemove() {
        val room = RoomModel(
            name = "Test",
            corners = lShape6,
            fromPlanCornerIndices = setOf(2, 4)
        )
        // Insert a corner on wall 1 (between index 1 and 2) -> indices > 1 shift +1 -> {3, 5}
        val inserted = RoomGeometryEngine.insertCornerOnWall(room, wallIndex = 1)
        assertEquals(setOf(3, 5), inserted.fromPlanCornerIndices)

        // Remove corner 3 (which was fromPlan) -> corner 3 dropped, corner 5 shifts -1 -> {4}
        val removed = RoomGeometryEngine.removeRoomCorner(inserted, cornerIndex = 3)
        assertNotNull(removed)
        assertEquals(setOf(4), removed!!.fromPlanCornerIndices)
    }

    @Test
    fun alignPlanToAnchors_handlesPureRotation90And180AndTranslationExact() {
        // Explicit check that hypot(cosR, sinR) == 1 across all 4 quadrants without ambiguity
        for (deg in listOf(0.0, 45.0, 90.0, 135.0, 180.0, -90.0, -135.0)) {
            val world = rigidTransform(rectangle4x3, deg, tx = 2.5f, ty = -3.2f)
            val aligned = PlanGuideAligner.alignPlanToAnchors(rectangle4x3, world.take(2))!!
            assertEquals(1.0f, hypot(aligned.cosR, aligned.sinR), 1e-4f)
            for (i in rectangle4x3.indices) {
                assertEquals(world[i].x, aligned.alignedPlanCorners[i].x, 0.002f)
                assertEquals(world[i].y, aligned.alignedPlanCorners[i].y, 0.002f)
            }
        }
    }

    @Test
    fun mirroredLAndU_bothDirections_triggerSignedTurnAlertAtCorner3AndFlagFinalTable() {
        val shapes = listOf("L-Shape" to lShape6, "U-Shape" to uShape8)
        for ((label, shape) in shapes) {
            val n = shape.size
            for (secondIdx in listOf(1, n - 1)) {
                val dirLabel = if (secondIdx == 1) "+1" else "-1"
                val orderedPlan = PlanGuideAligner.orderPlanCorners(shape, startIndex = 0, secondIndex = secondIdx)!!

                // Mirror the room across the X-axis (y -> -y) and apply an arbitrary ARCore rotation + translation:
                // EVERY wall length is identical (0.00 m length diff), yet every turn has opposite sign!
                val mirroredBase = orderedPlan.map { Point2D(it.x, -it.y) }
                val mirroredWorld = rigidTransform(mirroredBase, angleDeg = 27.0, tx = 1.2f, ty = -0.7f)

                // Corner 2 (1st wall): same length -> no alert yet (no previous turn)
                assertNull(
                    "$label ($dirLabel) wall 0 has identical length and no turn yet",
                    PlanGuideAligner.checkOpenWallDiscrepancy(orderedPlan, mirroredWorld.take(2))
                )

                // Corner 3 (2nd wall): exact same length (diff == 0.00), OPPOSITE signed turn (180° diff > 20°) -> MUST warn!
                val alert3 = PlanGuideAligner.checkOpenWallDiscrepancy(orderedPlan, mirroredWorld.take(3))
                assertNotNull("$label ($dirLabel) mirrored room MUST alert at corner #3", alert3)
                assertFalse("$label ($dirLabel) length matches", alert3!!.lengthExceedsTolerance)
                assertTrue("$label ($dirLabel) signed turn differs", alert3.turnExceedsTolerance)
                assertEquals(PlanGuideAligner.TURN_MISMATCH_WARNING_IT, alert3.turnWarningMessageIt)
                assertEquals(180f, alert3.turnDiffDeg!!, 1.0f)

                // Final comparison table MUST flag walls with mismatched turn even when all length diffs are 0.00 m
                val table = PlanGuideAligner.buildWallComparisonTable(
                    orderedPlanCorners = orderedPlan,
                    measuredCorners = mirroredWorld,
                    isMeasuredClosed = true
                )
                assertEquals(n, table.size)
                assertTrue(
                    "$label ($dirLabel) all walls on mirrored closed polygon must be flagged hasTurnMismatch",
                    table.all { it.hasTurnMismatch }
                )
                table.forEach { row ->
                    assertEquals(0.0f, row.diffMeters!!, 0.01f)
                }
            }
        }
    }

    @Test
    fun singleWallOffBy50Cm_notMirrored_warnsOnlyOnceInsteadOfEverySubsequentCorner() {
        // Plan is 4.05 x 3.10 m; real room is 4.55 x 3.10 m (wall 0 is +50 cm longer, wall 2 is +50 cm longer,
        // walls 1 & 3 are exact 3.10 m; turns are all +90°).
        // Even better: L-shape where ONLY wall 0 is shifted +50 cm (extending right side outward so wall 0 is +50 cm,
        // wall 1..3 keep exact lengths, wall 4 compensates or check corners 1..4)!
        val plan = listOf(
            Point2D(0f, 0f),
            Point2D(4.00f, 0f),
            Point2D(4.00f, 2.00f),
            Point2D(2.00f, 2.00f),
            Point2D(2.00f, 4.00f),
            Point2D(0f, 4.00f)
        )
        // Wall 0 is 4.50 m (+50 cm), walls 1, 2, 3 all keep EXACT plan lengths (2.00, 2.00, 2.00) and exact 90° turns!
        val measured = listOf(
            Point2D(0f, 0f),
            Point2D(4.50f, 0f), // wall 0: +50 cm -> alerts ONCE
            Point2D(4.50f, 2.00f), // wall 1: 2.00 m exact, +90° turn exact -> NO alert!
            Point2D(2.50f, 2.00f), // wall 2: 2.00 m exact, +90° turn exact -> NO alert!
            Point2D(2.50f, 4.00f)  // wall 3: 2.00 m exact, -90° turn exact -> NO alert!
        )
        assertNotNull("Wall 0 (+50 cm) must warn", PlanGuideAligner.checkOpenWallDiscrepancy(plan, measured.take(2)))
        assertNull("Wall 1 must NOT re-warn", PlanGuideAligner.checkOpenWallDiscrepancy(plan, measured.take(3)))
        assertNull("Wall 2 must NOT re-warn", PlanGuideAligner.checkOpenWallDiscrepancy(plan, measured.take(4)))
        assertNull("Wall 3 must NOT re-warn", PlanGuideAligner.checkOpenWallDiscrepancy(plan, measured.take(5)))
    }

    @Test
    fun startPlanGuide_withExistingCorners_supportsKeepOrRestartAndPreservesOnInvalidPick() {
        val room = RoomModel(id = "r-plan", name = "Soggiorno", corners = rectangle4x3)
        val existingCorners = listOf(
            Point2D(0f, 0f),
            Point2D(4.05f, 0f),
            Point2D(4.05f, 3.10f)
        )
        val existingOpening = Opening(wallIndex = 0, type = OpeningType.DOOR, offsetFromStartMeters = 1.0f)
        val scan = ActiveScanState(
            mode = ScannerMode.ARCORE,
            guideMode = GuideMode.FREE,
            corners = existingCorners,
            rawAnchorCorners = existingCorners,
            openings = listOf(existingOpening),
            arCornerCount = 3
        )

        // Invalid non-adjacent pick (0 -> 2) returns null and never touches existing corners
        assertNull(applyStartPlanGuide(scan, room, startCornerIdx = 0, secondCornerIdx = 2, keepExistingCorners = false))

        // Choice 1: «Tieni gli angoli già fissati» keeps all 3 corners & openings and attaches guide
        val kept = applyStartPlanGuide(scan, room, startCornerIdx = 0, secondCornerIdx = 1, keepExistingCorners = true)
        assertNotNull(kept)
        assertEquals(existingCorners, kept!!.corners)
        assertEquals(existingCorners, kept.rawAnchorCorners)
        assertEquals(1, kept.openings.size)
        assertEquals(3, kept.arCornerCount)
        assertEquals("Soggiorno", kept.planGuide?.sourceRoomName)
        assertEquals(GuideMode.FREE, kept.guideMode)

        // Choice 2: «Ricomincia» clears corners & openings and attaches guide
        val restarted = applyStartPlanGuide(scan, room, startCornerIdx = 0, secondCornerIdx = 1, keepExistingCorners = false)
        assertNotNull(restarted)
        assertTrue(restarted!!.corners.isEmpty())
        assertTrue(restarted.rawAnchorCorners.isEmpty())
        assertTrue(restarted.openings.isEmpty())
        assertEquals(0, restarted.arCornerCount)
        assertEquals("Soggiorno", restarted.planGuide?.sourceRoomName)
        assertEquals(GuideMode.FREE, restarted.guideMode)
    }

    @Test
    fun interruptionInLiberoWithActivePlanGuide_preservesGuideModeAndPlanGuide() {
        val activeGuide = ActivePlanGuideState(
            sourceRoomId = "r1",
            sourceRoomName = "Cucina",
            orderedPlanCorners = rectangle4x3
        )
        val inProgress = ActiveScanState(
            mode = ScannerMode.ARCORE,
            guideMode = GuideMode.FREE,
            corners = listOf(Point2D(0f, 0f), Point2D(4.05f, 0f)),
            rawAnchorCorners = listOf(Point2D(0f, 0f), Point2D(4.05f, 0f)),
            arSessionId = 10L,
            arCornerCount = 2,
            planGuide = activeGuide,
            fromPlanCornerIndices = setOf(1)
        )

        // Session closed interruption -> clears AR corners/anchors, preserves Libero + planGuide!
        val afterClose = resetScanAfterArInterruption(inProgress, nextRoomName = "Stanza 2", newSessionId = null)
        assertTrue(afterClose.corners.isEmpty())
        assertTrue(afterClose.rawAnchorCorners.isEmpty())
        assertTrue(afterClose.fromPlanCornerIndices.isEmpty())
        assertEquals(GuideMode.FREE, afterClose.guideMode)
        assertEquals(activeGuide, afterClose.planGuide)

        // Session recreated interruption -> clears AR corners, sets new sessionId, preserves Libero + planGuide!
        val afterRestart = resetScanAfterArInterruption(inProgress, nextRoomName = "Stanza 2", newSessionId = 11L)
        assertEquals(11L, afterRestart.arSessionId)
        assertEquals(GuideMode.FREE, afterRestart.guideMode)
        assertEquals(activeGuide, afterRestart.planGuide)

        // Switching scanner mode Manual <-> ARCore -> preserves guideMode (Libero)
        val switchedToManual = applySelectScannerMode(inProgress, nextRoomName = "Stanza 2", mode = ScannerMode.MANUAL)
        assertEquals(ScannerMode.MANUAL, switchedToManual.mode)
        assertEquals(GuideMode.FREE, switchedToManual.guideMode)
        val switchedBackToAr = applySelectScannerMode(switchedToManual, nextRoomName = "Stanza 2", mode = ScannerMode.ARCORE)
        assertEquals(ScannerMode.ARCORE, switchedBackToAr.mode)
        assertEquals(GuideMode.FREE, switchedBackToAr.guideMode)
    }

    @Test
    fun redoLastCornerForDiscrepancy_whenRoomClosed_unclosesAndRemovesLastCornerAndAnchor() {
        val corners = listOf(
            Point2D(0f, 0f),
            Point2D(4.05f, 0f),
            Point2D(4.05f, 3.10f),
            Point2D(0.00f, 3.60f) // closing wall = 3.60 m vs plan 3.10 m (+50 cm > 20 cm)
        )
        val closingAlert = PlanGuideAligner.checkClosingWallDiscrepancy(rectangle4x3, corners)
        assertNotNull("Closing wall discrepancy must fire", closingAlert)
        assertTrue(closingAlert!!.lengthExceedsTolerance)
        assertEquals("pianta 3,10 · rilevata 3,60", closingAlert.formattedComparisonIt)

        val closedScan = ActiveScanState(
            mode = ScannerMode.ARCORE,
            guideMode = GuideMode.FREE,
            corners = corners,
            rawAnchorCorners = corners,
            isClosed = true,
            arCornerCount = 4,
            fromPlanCornerIndices = setOf(3),
            pendingWallDiscrepancy = closingAlert
        )

        val afterRedo = applyRedoLastCornerForDiscrepancy(closedScan)
        assertFalse("Room MUST be reopened", afterRedo.isClosed)
        assertEquals("Last corner MUST be removed", 3, afterRedo.corners.size)
        assertEquals("Last raw anchor MUST be removed", 3, afterRedo.rawAnchorCorners.size)
        assertEquals(3, afterRedo.arCornerCount)
        assertTrue("fromPlan index 3 MUST be pruned", afterRedo.fromPlanCornerIndices.isEmpty())
        assertNull("Alert MUST be cleared", afterRedo.pendingWallDiscrepancy)
    }

    @Test
    fun extraCornerBeyondPlan_capsWallIndexAtNMinus2AndReportsExtraCornerMessage() {
        // 4-corner plan (n = 4, valid open walls are 0, 1, 2 -> max wallIdx = n - 2 = 2)
        // User places 5 corners (wallIdx = 3 > 2): must NOT check closing wall 3->0!
        val fiveMeasured = listOf(
            Point2D(0.00f, 0.00f),
            Point2D(4.05f, 0.00f),
            Point2D(4.05f, 3.10f),
            Point2D(0.00f, 3.10f),
            Point2D(0.00f, 1.50f) // 5th corner (extra!)
        )
        val extraAlert = PlanGuideAligner.checkOpenWallDiscrepancy(rectangle4x3, fiveMeasured)
        assertNotNull("5th corner on 4-corner plan MUST emit extra-corner alert", extraAlert)
        assertTrue(extraAlert!!.isExtraCorner)
        assertEquals(4, extraAlert.extraCornerPlanCount)
        assertEquals("La pianta ha 4 angoli, questo è in più", extraAlert.extraCornerMessageIt)
        assertFalse("Must NOT treat extra wall as length mismatch against closing wall", extraAlert.lengthExceedsTolerance)
        assertFalse("Must NOT treat extra wall as turn mismatch against closing wall", extraAlert.turnExceedsTolerance)
        assertNull(extraAlert.formattedComparisonIt)

        // Direct checkWallDiscrepancy with isClosingWall = false and wallIndex = 3 (> n - 2) also caps safely
        val directExtra = PlanGuideAligner.checkWallDiscrepancy(
            orderedPlanCorners = rectangle4x3,
            measuredCorners = fiveMeasured,
            wallIndex = 3,
            isClosingWall = false
        )
        assertNotNull(directExtra)
        assertTrue(directExtra!!.isExtraCorner)
        assertEquals("La pianta ha 4 angoli, questo è in più", directExtra.extraCornerMessageIt)
    }

    @Test
    fun manualSave_doesNotCreateComparisonSummary_andPreservesPlanGuideForArCore() {
        val activeGuide = ActivePlanGuideState(
            sourceRoomId = "r1",
            sourceRoomName = "Soggiorno",
            orderedPlanCorners = uShape8
        )
        val manualRes = resolvePostSavePlanGuideAndComparison(
            mode = ScannerMode.MANUAL,
            planGuide = activeGuide,
            savedRoomName = "Nuova Pianta Manuale",
            savedCorners = rectangle4x3,
            savedFromPlanCornerIndices = emptySet()
        )
        assertNull("MANUAL save MUST NOT create comparisonSummary", manualRes.comparisonSummary)
        assertEquals("MANUAL save MUST preserve planGuide for returning to ARCore", activeGuide, manualRes.remainingPlanGuide)

        // Contrast with completed ARCore save (8/8 corners): creates comparison AND clears planGuide
        val arFullRes = resolvePostSavePlanGuideAndComparison(
            mode = ScannerMode.ARCORE,
            planGuide = activeGuide,
            savedRoomName = "Rilievo AR",
            savedCorners = uShape8,
            savedFromPlanCornerIndices = emptySet()
        )
        assertNotNull(arFullRes.comparisonSummary)
        assertEquals(8, arFullRes.comparisonSummary!!.rows.size)
        assertNull("Completed ARCore save clears planGuide", arFullRes.remainingPlanGuide)
    }

    @Test
    fun turnDiscrepancy_oppositeSignWarnsWrongDirection_sameSignReportsRealCornerAngles() {
        val orderedPlan = rectangle4x3 // Wall 0: +X (4.05), Wall 1: +Y (3.10) -> +90° turn (90° corner)

        // Case A: Opposite sign (mirrored: -90° turn) -> «La pianta gira dall'altra parte...»
        val oppositeMeasured = listOf(
            Point2D(0f, 0f),
            Point2D(4.05f, 0f),
            Point2D(4.05f, -3.10f)
        )
        val oppAlert = PlanGuideAligner.checkOpenWallDiscrepancy(orderedPlan, oppositeMeasured)!!
        assertTrue(oppAlert.turnExceedsTolerance)
        assertTrue(oppAlert.isOppositeTurnDirection)
        assertEquals(PlanGuideAligner.TURN_MISMATCH_WARNING_IT, oppAlert.turnWarningMessageIt)

        // Case B: Same sign (+115° turn -> sharp 65° corner between walls, same length 3.10 m)
        val rad115 = 115.0 * PI / 180.0
        val sameSignAcute65 = listOf(
            Point2D(0f, 0f),
            Point2D(4.05f, 0f),
            Point2D(
                4.05f + (3.10 * cos(rad115)).toFloat(),
                (3.10 * sin(rad115)).toFloat()
            )
        )
        val acuteAlert = PlanGuideAligner.checkOpenWallDiscrepancy(orderedPlan, sameSignAcute65)!!
        assertTrue(acuteAlert.turnExceedsTolerance)
        assertFalse("Same sign MUST NOT claim opposite direction", acuteAlert.isOppositeTurnDirection)
        assertFalse(acuteAlert.lengthExceedsTolerance)
        assertEquals("Angolo diverso: pianta 90° · rilevato 65°", acuteAlert.turnWarningMessageIt)

        // Case C: Same sign (+65° turn -> wide 115° corner between walls, same length 3.10 m)
        val rad65 = 65.0 * PI / 180.0
        val sameSignObtuse115 = listOf(
            Point2D(0f, 0f),
            Point2D(4.05f, 0f),
            Point2D(
                4.05f + (3.10 * cos(rad65)).toFloat(),
                (3.10 * sin(rad65)).toFloat()
            )
        )
        val obtuseAlert = PlanGuideAligner.checkOpenWallDiscrepancy(orderedPlan, sameSignObtuse115)!!
        assertTrue(obtuseAlert.turnExceedsTolerance)
        assertFalse(obtuseAlert.isOppositeTurnDirection)
        assertEquals("Angolo diverso: pianta 90° · rilevato 115°", obtuseAlert.turnWarningMessageIt)

        // Comparison table distinguishes same-sign angle mismatch (hasOppositeTurnSign = false) from mirror
        val tableAcute = PlanGuideAligner.buildWallComparisonTable(orderedPlan, sameSignAcute65, isMeasuredClosed = false)
        assertTrue(tableAcute[1].hasTurnMismatch)
        assertFalse(tableAcute[1].hasOppositeTurnSign)
    }

    @Test
    fun keepExistingCornersOnStartPlanGuide_immediatelyChecksPresentWallsAndReportsFirstDiscrepancy() {
        val planRoom = RoomModel(id = "r-rect", name = "Camera", corners = rectangle4x3)
        // Wall 0 is exact (4.05 m), Wall 1 is +60 cm off (3.70 m vs 3.10 m), Wall 2 is also off!
        val existingWithWall1Error = listOf(
            Point2D(0f, 0f),
            Point2D(4.05f, 0f),
            Point2D(4.05f, 3.70f),
            Point2D(1.00f, 3.70f)
        )
        val scan = ActiveScanState(
            mode = ScannerMode.ARCORE,
            guideMode = GuideMode.FREE,
            corners = existingWithWall1Error,
            rawAnchorCorners = existingWithWall1Error,
            arCornerCount = 4
        )

        val kept = applyStartPlanGuide(scan, planRoom, startCornerIdx = 0, secondCornerIdx = 1, keepExistingCorners = true)!!
        assertEquals(existingWithWall1Error, kept.corners)
        val firstAlert = kept.pendingWallDiscrepancy
        assertNotNull("Must immediately report first discrepancy on existing walls", firstAlert)
        assertEquals("First discrepancy must be Wall 1 (not Wall 2)", 1, firstAlert!!.wallIndex)
        assertEquals("pianta 3,10 · rilevata 3,70", firstAlert.formattedComparisonIt)

        // Clean matching corners produce no immediate alert
        val cleanScan = scan.copy(corners = rectangle4x3.take(3), rawAnchorCorners = rectangle4x3.take(3), arCornerCount = 3)
        val keptClean = applyStartPlanGuide(cleanScan, planRoom, startCornerIdx = 0, secondCornerIdx = 1, keepExistingCorners = true)!!
        assertNull(keptClean.pendingWallDiscrepancy)
    }

    @Test
    fun planPickerCornerLabels_afterFirstTap_neverShowsTwoOnes() {
        for (n in listOf(4, 6, 8)) {
            val initial = planPickerCornerLabels(n, startIdx = null, secondIdx = null)
            assertEquals(n, initial.size)
            assertEquals(1, initial.count { it == "1" })

            for (start in 0 until n) {
                val afterFirstTap = planPickerCornerLabels(n, startIdx = start, secondIdx = null)
                assertEquals("n=$n start=$start must have EXACTLY ONE corner labeled '1'", 1, afterFirstTap.count { it == "1" })
                assertEquals("1", afterFirstTap[start])
                assertEquals("2?", afterFirstTap[(start + 1) % n])
                assertEquals("2?", afterFirstTap[(start - 1 + n) % n])

                for (sec in listOf((start + 1) % n, (start - 1 + n) % n)) {
                    val afterSecond = planPickerCornerLabels(n, startIdx = start, secondIdx = sec)
                    assertEquals((1..n).map { "$it" }.toSet(), afterSecond.toSet())
                    assertEquals("1", afterSecond[start])
                    assertEquals("2", afterSecond[sec])
                }
            }
        }
    }

    @Test
    fun wallLabelCenter_verticalWall_isOffsetPerpendicularlyOffTheWallLine() {
        // Left vertical wall at x = 100, y in [50..250], room interior centroid at x = 250
        val center = computeWallLabelCenterPx(
            pa = Point2D(100f, 50f),
            pb = Point2D(100f, 250f),
            polyCentroidPx = Point2D(250f, 150f),
            canvasW = 500f,
            canvasH = 300f,
            offsetPx = 22f,
            marginX = 36f,
            marginY = 16f
        )
        val perpDistFromLine = kotlin.math.abs(center.x - 100f)
        assertTrue("Vertical wall label must sit well off x=100 line (got x=${center.x})", perpDistFromLine >= 24f)
        assertTrue("Label must stay within canvas bounds", center.x in 36f..464f && center.y in 16f..284f)

        // Vertical wall close to left edge (x = 40): flips inward rather than sitting on x = 40 or clipping
        val nearEdge = computeWallLabelCenterPx(
            pa = Point2D(40f, 50f),
            pb = Point2D(40f, 250f),
            polyCentroidPx = Point2D(250f, 150f),
            canvasW = 500f,
            canvasH = 300f,
            offsetPx = 22f,
            marginX = 36f,
            marginY = 16f
        )
        assertTrue("Near-edge vertical wall label must flip inward off x=40 (got x=${nearEdge.x})", nearEdge.x >= 70f)
    }

    @Test
    fun openRoomSavePrompt_withAndWithoutGuide_andPartialSavePreservesGuide() {
        val threeOfEight = uShape8.take(3)

        // Open room WITH 8-corner guide (3 corners placed)
        val withGuide = evaluateOpenRoomSavePrompt(
            corners = threeOfEight,
            isClosed = false,
            planGuideCornerCount = 8
        )
        assertTrue(withGuide is OpenRoomSavePrompt.WithPlanGuide)
        assertEquals("Hai fissato 3 angoli su 8 della pianta.", withGuide!!.messageIt)
        assertEquals("Salva lo stesso", withGuide.confirmSaveLabelIt)
        assertTrue(withGuide.confirmSaveLabelIt.contains("Salva", ignoreCase = true))

        // Saving those 3 corners (< 8) in ARCore MUST preserve the plan guide!
        val guide8 = ActivePlanGuideState("r8", "Salone U", uShape8)
        val partialPostSave = resolvePostSavePlanGuideAndComparison(
            mode = ScannerMode.ARCORE,
            planGuide = guide8,
            savedRoomName = "Rilievo parziale",
            savedCorners = threeOfEight,
            savedFromPlanCornerIndices = emptySet()
        )
        assertEquals("Partial save (< plan corners) MUST keep planGuide", guide8, partialPostSave.remainingPlanGuide)

        // Open room WITHOUT guide: closing wall from (0, 3.50) -> (0, 0) = 3,50 m
        val openNoGuideCorners = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(0f, 3.50f))
        val noGuide = evaluateOpenRoomSavePrompt(
            corners = openNoGuideCorners,
            isClosed = false,
            planGuideCornerCount = null
        )
        assertTrue(noGuide is OpenRoomSavePrompt.WithoutPlanGuide)
        assertEquals("La stanza è ancora aperta: la chiudo con una parete di 3,50 m?", noGuide!!.messageIt)
        assertTrue(noGuide.confirmSaveLabelIt.contains("Salva", ignoreCase = true))

        // Already closed room -> no open-room prompt
        assertNull(evaluateOpenRoomSavePrompt(threeOfEight, isClosed = true, planGuideCornerCount = 8))
    }

    @Test
    fun partialScan3Of8_comparesOnly2OpenWalls_noClosingDiff_andEmitsPartialHeader() {
        // 8-corner U-shape plan; user saved/previewed halfway with 3 corners.
        // Closing wall (corner 3 -> corner 1) MUST NOT be paired against plan wall #3!
        val threeOfEight = uShape8.take(3)
        val guide8 = ActivePlanGuideState("r8", "Salone U", uShape8)

        // Post-save resolution (previously passed isMeasuredClosed = true and created a bogus diff on wall #3)
        val postSave = resolvePostSavePlanGuideAndComparison(
            mode = ScannerMode.ARCORE,
            planGuide = guide8,
            savedRoomName = "Rilievo parziale",
            savedCorners = threeOfEight,
            savedFromPlanCornerIndices = emptySet()
        )
        val summary = postSave.comparisonSummary
        assertNotNull(summary)
        assertEquals("Rilievo parziale: 3 angoli su 8", summary!!.partialHeaderIt)
        assertEquals(8, summary.rows.size)

        // Walls 0 and 1 (the 2 open walls between corners 0-1 and 1-2) are compared cleanly
        assertNotNull(summary.rows[0].measuredMeters)
        assertEquals(0.0f, summary.rows[0].diffMeters!!, 0.01f)
        assertNotNull(summary.rows[1].measuredMeters)
        assertEquals(0.0f, summary.rows[1].diffMeters!!, 0.01f)

        // Wall 2..7 MUST NOT pair the artificial closing wall 3->1: measured & diff must be null («—»)
        for (i in 2 until 8) {
            assertNotNull("Plan wall $i length remains visible", summary.rows[i].planMeters)
            assertNull("Partial scan wall $i must show '—' instead of closing wall", summary.rows[i].measuredMeters)
            assertNull("Partial scan wall $i must have NO diff on closing", summary.rows[i].diffMeters)
        }

        // Direct buildWallComparisonTable with isMeasuredClosed = true ALSO guards against partial closing wall
        val directRows = PlanGuideAligner.buildWallComparisonTable(
            orderedPlanCorners = uShape8,
            measuredCorners = threeOfEight,
            isMeasuredClosed = true
        )
        assertEquals(2, directRows.count { it.measuredMeters != null })
        assertNull(directRows[2].measuredMeters)
        assertNull(directRows[2].diffMeters)

        // Full 8/8 scan has NO partial header
        val fullPostSave = resolvePostSavePlanGuideAndComparison(
            mode = ScannerMode.ARCORE,
            planGuide = guide8,
            savedRoomName = "Rilievo completo",
            savedCorners = uShape8,
            savedFromPlanCornerIndices = emptySet()
        )
        val fullSummary = fullPostSave.comparisonSummary
        assertNotNull(fullSummary)
        assertNull(fullSummary!!.partialHeaderIt)
        assertEquals(8, fullSummary.rows.count { it.measuredMeters != null })
    }
}

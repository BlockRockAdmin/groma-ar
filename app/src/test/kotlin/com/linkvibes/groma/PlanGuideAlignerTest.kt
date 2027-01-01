package com.linkvibes.groma

import com.linkvibes.groma.data.ProjectRepository
import com.linkvibes.groma.domain.geometry.PlanGuideAligner
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.geometry.RoomMeshBuilder
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.UnitSystem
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
        assertEquals(4.05f, alert.planLengthMeters, 0.005f)
        assertEquals(2.31f, alert.measuredLengthMeters, 0.005f)
        assertEquals(-1.74f, alert.diffMeters, 0.005f)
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
}

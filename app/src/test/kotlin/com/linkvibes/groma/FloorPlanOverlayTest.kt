package com.linkvibes.groma

import com.linkvibes.groma.data.ProjectRepository
import com.linkvibes.groma.domain.geometry.FloorPlanOverlayMath
import com.linkvibes.groma.domain.model.FloorPlanReference
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FloorPlanOverlayTest {

    private val json = Json {
        prettyPrint = true
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    @Test
    fun legacySavedProjectJson_withoutBackgroundPlanField_deserializesCleanly() {
        // Exact JSON structure produced before Tappa A (no backgroundPlan field at all)
        val legacyJson = """
            [
              {
                "id": "proj-legacy-1",
                "name": "Casa Vecchia",
                "subtitle": "Piano 2",
                "rooms": [
                  {
                    "id": "room-legacy-1",
                    "name": "Soggiorno",
                    "category": "LIVING",
                    "corners": [
                      { "x": 0.0, "y": 0.0 },
                      { "x": 4.5, "y": 0.0 },
                      { "x": 4.5, "y": 3.2 },
                      { "x": 0.0, "y": 3.2 }
                    ],
                    "ceilingHeightMeters": 2.8,
                    "wallThicknessMeters": 0.14,
                    "offsetX": 0.0,
                    "offsetY": 0.0,
                    "openings": [
                      {
                        "id": "op-1",
                        "wallIndex": 0,
                        "type": "DOOR",
                        "offsetFromStartMeters": 1.2,
                        "widthMeters": 0.9,
                        "heightMeters": 2.1,
                        "sillHeightMeters": 0.0
                      }
                    ],
                    "furniture": [],
                    "scannedWithArCore": true,
                    "depthSamplesCount": 0,
                    "createdAtMillis": 1700000000000
                  }
                ],
                "updatedAtMillis": 1700000000000
              }
            ]
        """.trimIndent()

        val decoded = json.decodeFromString<List<HouseProject>>(legacyJson)
        assertEquals(1, decoded.size)
        val project = decoded[0]
        assertEquals("Casa Vecchia", project.name)
        assertEquals(1, project.rooms.size)
        val room = project.rooms[0]
        assertEquals("Soggiorno", room.name)
        assertEquals(4, room.corners.size)
        assertEquals(1, room.openings.size)
        assertNull("Legacy saved room must default backgroundPlan to null", room.backgroundPlan)
    }

    @Test
    fun exportProjectJson_stripsLocalBackgroundPlanReference() {
        val roomWithPlan = RoomModel(
            name = "Cucina",
            corners = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(4f, 3f), Point2D(0f, 3f)),
            openings = listOf(
                Opening(
                    wallIndex = 0,
                    type = OpeningType.WINDOW,
                    offsetFromStartMeters = 1.0f,
                    widthMeters = 1.2f,
                    heightMeters = 1.4f,
                    sillHeightMeters = 0.9f
                )
            ),
            backgroundPlan = FloorPlanReference(
                imageFileName = "plan_private_local_1234.jpg",
                imageWidthPx = 1800,
                imageHeightPx = 1200,
                metersPerPixel = 0.008f,
                opacity = 0.6f
            )
        )
        val project = HouseProject(
            name = "Appartamento Test",
            rooms = listOf(roomWithPlan)
        )

        val exported = ProjectRepository.serializeProjectForExport(project, json)
        assertFalse(
            "Exported JSON must never reference local background plan files",
            exported.contains("plan_private_local_1234.jpg")
        )
        val reparsed = json.decodeFromString<HouseProject>(exported)
        assertEquals(1, reparsed.rooms.size)
        assertNull(reparsed.rooms[0].backgroundPlan)
        assertEquals(4, reparsed.rooms[0].corners.size)
        assertEquals(1, reparsed.rooms[0].openings.size)
    }

    @Test
    fun downsampleAndInSampleSize_capsLongestSideAt2048px() {
        val (w1, h1) = FloorPlanOverlayMath.computeDownsampleDimensions(4032, 3024)
        assertEquals(2048, w1)
        assertEquals(1536, h1)

        val (w2, h2) = FloorPlanOverlayMath.computeDownsampleDimensions(3000, 6000)
        assertEquals(1024, w2)
        assertEquals(2048, h2)

        // Smaller image must never be upscaled
        val (w3, h3) = FloorPlanOverlayMath.computeDownsampleDimensions(1200, 900)
        assertEquals(1200, w3)
        assertEquals(900, h3)

        assertTrue(FloorPlanOverlayMath.computeInSampleSize(8192, 6144) >= 4)
        assertEquals(1, FloorPlanOverlayMath.computeInSampleSize(1600, 1200))
    }

    @Test
    fun quadCornerOrderingAndRectifiedSize_handlesArbitraryTapOrderAndRejectsNonConvex() {
        val tl = Point2D(120f, 100f)
        val tr = Point2D(1080f, 140f)
        val br = Point2D(1120f, 820f)
        val bl = Point2D(90f, 790f)

        // Shuffled user tap order: BR, TL, BL, TR
        val ordered = FloorPlanOverlayMath.orderQuadCornersClockwise(listOf(br, tl, bl, tr))
        assertNotNull(ordered)
        assertEquals(listOf(tl, tr, br, bl), ordered)

        val outSize = FloorPlanOverlayMath.computeRectifiedOutputSize(ordered!!)
        assertNotNull(outSize)
        assertTrue(outSize!!.first in 950..2048)
        assertTrue(outSize.second in 650..2048)

        // Non-convex dart quad (4th point inside triangle) must be rejected
        val concave = listOf(
            Point2D(100f, 100f),
            Point2D(900f, 100f),
            Point2D(500f, 900f),
            Point2D(500f, 350f)
        )
        assertNull(FloorPlanOverlayMath.orderQuadCornersClockwise(concave))
    }

    @Test
    fun scaleCalibrationAndManualGridRounding_uses1cmWithPlanAnd10cmWithout() {
        val mPerPx = FloorPlanOverlayMath.computeMetersPerPixel(
            p1Px = Point2D(100f, 200f),
            p2Px = Point2D(640f, 200f),
            realDistanceMeters = 5.40f
        )
        assertNotNull(mPerPx)
        assertEquals(0.01f, mPerPx!!, 1e-5f)

        // Reject degenerate pixel span or out-of-range length
        assertNull(FloorPlanOverlayMath.computeMetersPerPixel(Point2D(10f, 10f), Point2D(12f, 11f), 4.0f))
        assertNull(FloorPlanOverlayMath.computeMetersPerPixel(Point2D(0f, 0f), Point2D(500f, 0f), 0.02f))

        // Tappa A #6: 1 cm precision with plan loaded vs 10 cm without
        assertEquals(2.35f, FloorPlanOverlayMath.snapManualGridCoordinate(2.347f, hasBackgroundPlan = true), 1e-4f)
        assertEquals(2.30f, FloorPlanOverlayMath.snapManualGridCoordinate(2.347f, hasBackgroundPlan = false), 1e-4f)
        assertEquals(-1.28f, FloorPlanOverlayMath.snapManualGridCoordinate(-1.284f, hasBackgroundPlan = true), 1e-4f)
        assertEquals(-1.30f, FloorPlanOverlayMath.snapManualGridCoordinate(-1.284f, hasBackgroundPlan = false), 1e-4f)

        // Tappa A #5: Overlay screen rect matches 96 px/m * zoom and pan exactly
        val zoom = 2.5f
        val pxPerMeter = FloorPlanOverlayMath.BASE_MANUAL_PX_PER_METER * zoom // 240 px/m
        val rect = FloorPlanOverlayMath.computeOverlayScreenRect(
            imageWidthPx = 1000, // 10.00 m wide at 0.01 m/px
            imageHeightPx = 600, // 6.00 m tall at 0.01 m/px
            metersPerPixel = 0.01f,
            pxPerMeter = pxPerMeter,
            originX = 500f,
            originY = 400f
        )
        assertEquals(2400f, rect.width, 0.01f)
        assertEquals(1440f, rect.height, 0.01f)
        assertEquals(500f - 1200f, rect.left, 0.01f)
        assertEquals(400f - 720f, rect.top, 0.01f)
    }
}

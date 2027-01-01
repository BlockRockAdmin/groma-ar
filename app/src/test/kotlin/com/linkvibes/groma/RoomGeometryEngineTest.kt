package com.linkvibes.groma

import com.linkvibes.groma.data.ProjectRepository
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.geometry.RoomMeshBuilder
import com.linkvibes.groma.domain.model.HouseProject
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.OpeningType
import com.linkvibes.groma.domain.model.Point2D
import com.linkvibes.groma.domain.model.RoomModel
import com.linkvibes.groma.domain.model.UnitSystem
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomGeometryEngineTest {

    @Test
    fun rectangularRoomMetrics_computesExactAreaPerimeterAndNetWalls() {
        val room = RoomModel(
            name = "Test Room",
            corners = listOf(
                Point2D(0f, 0f),
                Point2D(5.0f, 0f),
                Point2D(5.0f, 4.0f),
                Point2D(0f, 4.0f)
            ),
            ceilingHeightMeters = 3.0f,
            openings = listOf(
                Opening(wallIndex = 0, type = OpeningType.DOOR, offsetFromStartMeters = 1f, widthMeters = 1.0f, heightMeters = 2.0f, sillHeightMeters = 0f),
                Opening(wallIndex = 1, type = OpeningType.WINDOW, offsetFromStartMeters = 1f, widthMeters = 1.5f, heightMeters = 1.0f, sillHeightMeters = 1.0f)
            )
        )

        val m = RoomGeometryEngine.computeRoomMetrics(room)
        assertEquals(20.0f, m.floorAreaSqm, 0.01f)
        assertEquals(18.0f, m.perimeterMeters, 0.01f)
        assertEquals(60.0f, m.volumeCubicMeters, 0.01f)
        assertEquals(54.0f, m.grossWallAreaSqm, 0.01f)
        assertEquals(3.5f, m.openingsAreaSqm, 0.01f)
        assertEquals(50.5f, m.netWallAreaSqm, 0.01f)
        assertEquals(1, m.doorCount)
        assertEquals(1, m.windowCount)
    }

    @Test
    fun concaveLShapedPolygon_shoelaceAndEarClippingMatch() {
        val lShape = listOf(
            Point2D(0f, 0f),
            Point2D(4.0f, 0f),
            Point2D(4.0f, 2.0f),
            Point2D(2.0f, 2.0f),
            Point2D(2.0f, 4.0f),
            Point2D(0f, 4.0f)
        )
        val area = RoomGeometryEngine.polygonArea(lShape)
        assertEquals(12.0f, area, 0.01f)

        val (pts, tris) = RoomGeometryEngine.triangulatePolygon(lShape)
        assertEquals(4, tris.size)
        val triangulatedArea = tris.sumOf { (i0, i1, i2) ->
            RoomGeometryEngine.polygonArea(listOf(pts[i0], pts[i1], pts[i2])).toDouble()
        }.toFloat()
        assertEquals(12.0f, triangulatedArea, 0.01f)
    }

    @Test
    fun orthogonalSnapAndCloseSnap_workAccurately() {
        val existing = listOf(Point2D(0f, 0f), Point2D(4.0f, 0f))
        val snapped = RoomGeometryEngine.snapCorner(Point2D(4.12f, 3.0f), existing, snapEnabled = true)
        assertEquals(90, snapped.snappedAngleDeg)
        assertEquals(4.0f, snapped.point.x, 0.02f)

        val almostClosed = listOf(Point2D(0f, 0f), Point2D(4.0f, 0f), Point2D(4.0f, 3.0f), Point2D(0f, 3.0f))
        val close = RoomGeometryEngine.snapCorner(Point2D(0.10f, 0.12f), almostClosed, snapEnabled = true)
        assertTrue(close.snappedToClose)
        assertEquals(Point2D(0f, 0f), close.point)
    }

    @Test
    fun demoApartment_buildsValidObjAndSvgExportsWithWallLengths() {
        val demo = ProjectRepository.createDemoApartment()
        val house = RoomGeometryEngine.computeHouseMetrics(demo)
        assertEquals(73.8f, house.totalFloorAreaSqm, 0.05f)
        assertEquals(5, house.roomCount)

        val obj = RoomMeshBuilder.exportToObj(demo)
        assertTrue(obj.contains("o Room_Soggiorno_Living"))
        assertTrue(obj.contains("\nv "))
        assertTrue(obj.contains("\nf "))

        val svg = RoomMeshBuilder.exportToSvg(demo, unitSystem = UnitSystem.METRIC)
        assertTrue(svg.startsWith("<svg"))
        assertTrue(svg.contains("Appartamento Via Roma 14"))
        assertTrue(svg.contains("5.60 m"))
        assertTrue(svg.contains("4.40 m"))
        assertTrue(svg.contains("3.40 m"))
        assertTrue(svg.contains("</svg>"))
    }

    @Test
    fun projectJsonPersistence_roundTripPreservesRoomsAndOpenings() {
        val json = Json { prettyPrint = true; ignoreUnknownKeys = true; encodeDefaults = true }
        val demo = ProjectRepository.createDemoApartment()
        val encoded = json.encodeToString(listOf(demo))
        val decoded = json.decodeFromString<List<HouseProject>>(encoded)
        assertEquals(1, decoded.size)
        assertEquals(demo.name, decoded.first().name)
        assertEquals(demo.rooms.size, decoded.first().rooms.size)
        assertEquals(demo.rooms.first().openings.size, decoded.first().rooms.first().openings.size)
    }

    @Test
    fun interactive2dCornerEditing_moveSnapSquareInsertRemoveAndBlockSelfIntersection() {
        val room = RoomModel(
            name = "Cucina",
            corners = listOf(
                Point2D(0.0f, 0.0f),
                Point2D(2.0f, 0.05f),
                Point2D(2.08f, 1.55f),
                Point2D(0.06f, 1.50f)
            )
        )

        // 1. 1-tap square up to crisp 90° relative to first wall
        val squared = RoomGeometryEngine.squareUpRoomTo90(room)
        RoomGeometryEngine.cornerAnglesDeg(squared.corners).forEach { deg ->
            assertEquals(90.0f, deg, 1.0f)
        }

        // 2. Drag corner #2 near neighbor alignment -> magnetically snaps X/Y
        val moved = RoomGeometryEngine.moveRoomCorner(
            room = squared,
            cornerIndex = 2,
            newWorldPos = Point2D(2.04f, 2.00f),
            snapToNeighbors = true
        )
        assertTrue(moved != null)
        assertEquals(squared.corners[1].x, moved!!.corners[2].x, 0.02f)

        // 3. Drag corner #2 to (-1, 0.5) so edge (1->2) crosses opposite wall (3->0) -> rejected (null)
        val crossed = RoomGeometryEngine.moveRoomCorner(
            room = squared,
            cornerIndex = 2,
            newWorldPos = Point2D(-1.0f, 0.5f),
            snapToNeighbors = false
        )
        assertTrue("Self-intersecting corner drag must be rejected", crossed == null)

        // 4. Insert corner on wall 1 -> 5 corners; then remove it -> back to 4 corners
        val split = RoomGeometryEngine.insertCornerOnWall(squared, wallIndex = 1)
        assertEquals(5, split.corners.size)
        val removed = RoomGeometryEngine.removeRoomCorner(split, cornerIndex = 2)
        assertTrue(removed != null)
        assertEquals(4, removed!!.corners.size)
    }

    private fun assertAllCornersAre90Degrees(corners: List<Point2D>, label: String) {
        val n = corners.size
        for (i in corners.indices) {
            val prev = corners[(i - 1 + n) % n]
            val curr = corners[i]
            val next = corners[(i + 1) % n]
            val v1x = prev.x - curr.x
            val v1y = prev.y - curr.y
            val v2x = next.x - curr.x
            val v2y = next.y - curr.y
            val len1 = kotlin.math.hypot(v1x, v1y)
            val len2 = kotlin.math.hypot(v2x, v2y)
            assertTrue("$label wall too short at corner $i", len1 > 0.1f && len2 > 0.1f)
            val cosAngle = kotlin.math.abs((v1x * v2x + v1y * v2y) / (len1 * len2))
            assertTrue(
                "$label corner $i deviated from 90° (|cos| = $cosAngle)",
                cosAngle < 0.02f
            )
        }
    }

    @Test
    fun updateWallLength_onLShape500to530_andUShape_preservesExact90DegreeCorners() {
        // Point #7 exact regression test: L-shape with 5.00 m wall edited to 5.30 m
        val lRoom = RoomModel(
            name = "Cucina a L",
            corners = listOf(
                Point2D(0f, 0f),
                Point2D(5.0f, 0f),
                Point2D(5.0f, 2.0f),
                Point2D(3.0f, 2.0f),
                Point2D(3.0f, 4.0f),
                Point2D(0f, 4.0f)
            )
        )
        val resizedL = RoomGeometryEngine.updateWallLength(lRoom, wallIndex = 0, newLengthMeters = 5.30f)
        val lLengths = RoomGeometryEngine.wallLengths(resizedL.corners, closed = true)
        assertEquals(5.30f, lLengths[0], 0.02f)
        assertEquals(2.00f, lLengths[1], 0.02f)
        assertEquals(2.30f, lLengths[2], 0.02f)
        assertAllCornersAre90Degrees(resizedL.corners, "Resized L-shape")
        assertEquals(16.6f, RoomGeometryEngine.polygonArea(resizedL.corners), 0.05f)

        // U-shape: resize wall 0 from 6.00 m -> 6.50 m
        val uRoom = RoomModel(
            name = "Salone a U",
            corners = listOf(
                Point2D(0f, 0f),
                Point2D(6.0f, 0f),
                Point2D(6.0f, 4.0f),
                Point2D(4.0f, 4.0f),
                Point2D(4.0f, 2.0f),
                Point2D(2.0f, 2.0f),
                Point2D(2.0f, 4.0f),
                Point2D(0f, 4.0f)
            )
        )
        val resizedU = RoomGeometryEngine.updateWallLength(uRoom, wallIndex = 0, newLengthMeters = 6.50f)
        val uLengths = RoomGeometryEngine.wallLengths(resizedU.corners, closed = true)
        assertEquals(6.50f, uLengths[0], 0.02f)
        assertAllCornersAre90Degrees(resizedU.corners, "Resized U-shape")
        assertEquals(22.0f, RoomGeometryEngine.polygonArea(resizedU.corners), 0.05f)

        // Self-intersecting wall shrink (wall 0 shrunk to 1.0 m so (1,2) crosses inner recess at x=3) must be blocked!
        val blockedL = RoomGeometryEngine.updateWallLength(lRoom, wallIndex = 0, newLengthMeters = 1.0f)
        assertEquals("Self-intersecting resize must keep original room", lRoom.corners, blockedL.corners)
    }

    @Test
    fun moveWallParallel_onRectangleLAndU_keepsWallParallelAndBlocksSelfIntersection() {
        // 1. Rectangle: drag top wall (0->1) with diagonal finger motion (dx=+0.80, dy=-0.50)
        // Only the normal component (dy=-0.50) must move the wall, keeping all 4 corners 90°!
        val rect = RoomModel(
            name = "Rettangolo",
            corners = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(4f, 3f), Point2D(0f, 3f))
        )
        val movedRect = RoomGeometryEngine.moveWallParallel(rect, wallIndex = 0, deltaWorld = Point2D(0.80f, -0.50f))
        assertTrue(movedRect != null)
        assertEquals(Point2D(0f, -0.50f), movedRect!!.corners[0])
        assertEquals(Point2D(4f, -0.50f), movedRect.corners[1])
        assertAllCornersAre90Degrees(movedRect.corners, "Parallel-dragged rectangle")
        assertEquals(14.0f, RoomGeometryEngine.polygonArea(movedRect.corners), 0.05f)

        // Pushing top wall past bottom wall (dy=+3.50) -> self-intersection -> MUST return null
        val crossedRect = RoomGeometryEngine.moveWallParallel(rect, wallIndex = 0, deltaWorld = Point2D(0f, 3.50f))
        assertTrue("Self-intersecting parallel wall drag must be rejected", crossedRect == null)

        // 2. L-shape: drag inner vertical wall (3->4: (3,2)->(3,4)) right by +0.50 m
        val lRoom = RoomModel(
            name = "L",
            corners = listOf(
                Point2D(0f, 0f), Point2D(5f, 0f), Point2D(5f, 2f),
                Point2D(3f, 2f), Point2D(3f, 4f), Point2D(0f, 4f)
            )
        )
        val movedL = RoomGeometryEngine.moveWallParallel(lRoom, wallIndex = 3, deltaWorld = Point2D(0.50f, 0.90f))
        assertTrue(movedL != null)
        assertEquals(3.50f, movedL!!.corners[3].x, 0.01f)
        assertEquals(3.50f, movedL.corners[4].x, 0.01f)
        assertAllCornersAre90Degrees(movedL.corners, "Parallel-dragged L-shape")
        assertEquals(17.0f, RoomGeometryEngine.polygonArea(movedL.corners), 0.05f)

        // 3. U-shape: drag inner recess bottom wall (4->5: (4,2)->(2,2)) down by +0.40 m
        val uRoom = RoomModel(
            name = "U",
            corners = listOf(
                Point2D(0f, 0f), Point2D(6f, 0f), Point2D(6f, 4f), Point2D(4f, 4f),
                Point2D(4f, 2f), Point2D(2f, 2f), Point2D(2f, 4f), Point2D(0f, 4f)
            )
        )
        val movedU = RoomGeometryEngine.moveWallParallel(uRoom, wallIndex = 4, deltaWorld = Point2D(-0.75f, 0.40f))
        assertTrue(movedU != null)
        assertEquals(2.40f, movedU!!.corners[4].y, 0.01f)
        assertEquals(2.40f, movedU.corners[5].y, 0.01f)
        assertAllCornersAre90Degrees(movedU.corners, "Parallel-dragged U-shape")
        assertEquals(20.8f, RoomGeometryEngine.polygonArea(movedU.corners), 0.05f)
    }

    @Test
    fun squareUpRoomTo90_closesFinalCornerExactlyAt90Degrees() {
        val skewedRect = RoomModel(
            name = "Stanza storta",
            corners = listOf(
                Point2D(0f, 0f),
                Point2D(4.00f, 0.00f),
                Point2D(4.08f, 3.00f),
                Point2D(0.10f, 3.06f)
            )
        )
        val squared = RoomGeometryEngine.squareUpRoomTo90(skewedRect)
        assertAllCornersAre90Degrees(squared.corners, "Squared rectangle")
    }
}

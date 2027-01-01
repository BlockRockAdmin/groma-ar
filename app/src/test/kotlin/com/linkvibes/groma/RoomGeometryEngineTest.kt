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
}

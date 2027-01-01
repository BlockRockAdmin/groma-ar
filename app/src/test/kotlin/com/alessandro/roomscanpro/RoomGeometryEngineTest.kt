package com.alessandro.roomscanpro

import com.alessandro.roomscanpro.data.ProjectRepository
import com.alessandro.roomscanpro.domain.geometry.RoomGeometryEngine
import com.alessandro.roomscanpro.domain.geometry.RoomMeshBuilder
import com.alessandro.roomscanpro.domain.model.Opening
import com.alessandro.roomscanpro.domain.model.OpeningType
import com.alessandro.roomscanpro.domain.model.Point2D
import com.alessandro.roomscanpro.domain.model.RoomModel
import com.alessandro.roomscanpro.domain.model.UnitSystem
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
        // Expected area = 4*2 + 2*2 = 12.0 m²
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
        // Slightly off 90 deg (x = 4.12, y = 3.0) -> snaps cleanly to x = 4.0
        val snapped = RoomGeometryEngine.snapCorner(Point2D(4.12f, 3.0f), existing, snapEnabled = true)
        assertEquals(90, snapped.snappedAngleDeg)
        assertEquals(4.0f, snapped.point.x, 0.02f)

        val almostClosed = listOf(Point2D(0f, 0f), Point2D(4.0f, 0f), Point2D(4.0f, 3.0f), Point2D(0f, 3.0f))
        val close = RoomGeometryEngine.snapCorner(Point2D(0.10f, 0.12f), almostClosed, snapEnabled = true)
        assertTrue(close.snappedToClose)
        assertEquals(Point2D(0f, 0f), close.point)
    }

    @Test
    fun demoApartment_buildsValidObjAndSvgExports() {
        val demo = ProjectRepository.createDemoApartment()
        val house = RoomGeometryEngine.computeHouseMetrics(demo)
        // 9.0m x 8.2m = 73.8 m²
        assertEquals(73.8f, house.totalFloorAreaSqm, 0.05f)
        assertEquals(5, house.roomCount)

        val obj = RoomMeshBuilder.exportToObj(demo)
        assertTrue(obj.contains("o Room_Soggiorno_Living"))
        assertTrue(obj.contains("\nv "))
        assertTrue(obj.contains("\nf "))

        val svg = RoomMeshBuilder.exportToSvg(demo, unitSystem = UnitSystem.METRIC)
        assertTrue(svg.startsWith("<svg"))
        assertTrue(svg.contains("Appartamento Via Roma 14"))
        assertTrue(svg.contains("</svg>"))
    }
}

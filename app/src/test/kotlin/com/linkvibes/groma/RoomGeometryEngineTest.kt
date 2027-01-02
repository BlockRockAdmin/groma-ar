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

    @Test
    fun moveWallParallel_rotated9DegRectangle_70cmIn60Steps_preservesFullShiftAndParallelism() {
        val rad = Math.toRadians(9.0)
        val cos9 = kotlin.math.cos(rad).toFloat()
        val sin9 = kotlin.math.sin(rad).toFloat()
        fun rot(x: Float, y: Float) = Point2D(x * cos9 - y * sin9, x * sin9 + y * cos9)

        // 4.00 m x 3.00 m rectangle rotated by 9°
        val startRoom = RoomModel(
            name = "Rettangolo 9°",
            corners = listOf(rot(0f, 0f), rot(4f, 0f), rot(4f, 3f), rot(0f, 3f))
        )

        // Outward normal of wall 0 (rot(0,0) -> rot(4,0)): wall dir = (cos9, sin9), outward normal = (sin9, -cos9)
        val totalShiftMeters = 0.70f
        val steps = 60
        val stepDx = (sin9 * totalShiftMeters) / steps
        val stepDy = (-cos9 * totalShiftMeters) / steps

        var cumulativeX = 0f
        var cumulativeY = 0f
        var liveRoom: RoomModel? = startRoom
        for (step in 1..steps) {
            cumulativeX += stepDx
            cumulativeY += stepDy
            liveRoom = RoomGeometryEngine.moveWallParallel(
                room = startRoom,
                wallIndex = 0,
                deltaWorld = Point2D(cumulativeX, cumulativeY),
                roundResult = false
            )
            assertTrue("Step $step failed", liveRoom != null)
        }
        // Round to centimeters ONCE on drag end
        val finalRoom = RoomGeometryEngine.moveWallParallel(
            room = startRoom,
            wallIndex = 0,
            deltaWorld = Point2D(cumulativeX, cumulativeY),
            roundResult = true
        )
        assertTrue(finalRoom != null)
        val lengths = RoomGeometryEngine.wallLengths(finalRoom!!.corners, closed = true)
        assertEquals("Wall 0 length unchanged", 4.00f, lengths[0], 0.02f)
        assertEquals("Adjacent wall 1 must grow by exact 70 cm", 3.70f, lengths[1], 0.02f)
        assertEquals("Opposite wall 2 length unchanged", 4.00f, lengths[2], 0.02f)
        assertEquals("Adjacent wall 3 must grow by exact 70 cm", 3.70f, lengths[3], 0.02f)
        assertEquals("Area must grow from 12.0 to 14.8 m²", 14.80f, RoomGeometryEngine.polygonArea(finalRoom.corners), 0.10f)
        assertAllCornersAre90Degrees(finalRoom.corners, "Rotated 9° wall dragged 70cm in 60 steps")

        // Verify wall 0 stayed parallel to its initial 9° direction
        val wDx = finalRoom.corners[1].x - finalRoom.corners[0].x
        val wDy = finalRoom.corners[1].y - finalRoom.corners[0].y
        val wLen = kotlin.math.hypot(wDx, wDy)
        val cross = kotlin.math.abs((wDx / wLen) * sin9 - (wDy / wLen) * cos9)
        assertTrue("Wall 0 must stay parallel to 9° orientation (cross=$cross)", cross < 0.01f)
    }

    @Test
    fun alignRoomToFirstWallAxes_straightensArRotatedRoomsForXySnapping() {
        fun rotateCorners(pts: List<Point2D>, deg: Double, tx: Float, ty: Float): List<Point2D> {
            val rad = Math.toRadians(deg)
            val c = kotlin.math.cos(rad).toFloat()
            val s = kotlin.math.sin(rad).toFloat()
            return pts.map { p -> Point2D(p.x * c - p.y * s + tx, p.x * s + p.y * c + ty) }
        }

        val baseRect = listOf(Point2D(0f, 0f), Point2D(4f, 0f), Point2D(4f, 3f), Point2D(0f, 3f))
        for (deg in listOf(9.0, 37.0, 128.0, -22.0)) {
            val tilted = rotateCorners(baseRect, deg, tx = -1.73f, ty = 2.41f)
            val aligned = RoomGeometryEngine.alignRoomToFirstWallAxes(tilted)
            val b = RoomGeometryEngine.computeBounds(aligned)
            assertEquals("minX normalized ($deg°)", 0f, b.minX, 0.01f)
            assertEquals("minY normalized ($deg°)", 0f, b.minY, 0.01f)
            val w0Dx = kotlin.math.abs(aligned[1].x - aligned[0].x)
            val w0Dy = kotlin.math.abs(aligned[1].y - aligned[0].y)
            assertTrue(
                "First wall must be parallel to X or Y axis ($deg°): dx=$w0Dx dy=$w0Dy",
                w0Dx < 0.01f || w0Dy < 0.01f
            )
            assertEquals("Area preserved ($deg°)", 12.0f, RoomGeometryEngine.polygonArea(aligned), 0.08f)
            assertAllCornersAre90Degrees(aligned, "Axis-aligned rectangle ($deg°)")

            // Verify 2D X/Y 90° corner snapping now works directly on the saved room
            val savedRoom = RoomModel(name = "AR $deg", corners = aligned)
            val c2 = savedRoom.corners[2]
            val snapped = RoomGeometryEngine.moveRoomCorner(
                room = savedRoom,
                cornerIndex = 2,
                newWorldPos = Point2D(c2.x + 0.06f, c2.y + 0.05f),
                snapToNeighbors = true
            )
            assertTrue(snapped != null)
            assertEquals(c2.x, snapped!!.corners[2].x, 0.01f)
            assertEquals(c2.y, snapped.corners[2].y, 0.01f)
        }

        // L-shape rotated by 23°
        val baseL = listOf(
            Point2D(0f, 0f), Point2D(5f, 0f), Point2D(5f, 2f),
            Point2D(3f, 2f), Point2D(3f, 4f), Point2D(0f, 4f)
        )
        val alignedL = RoomGeometryEngine.alignRoomToFirstWallAxes(rotateCorners(baseL, 23.0, 0.8f, -3.2f))
        assertEquals(16.0f, RoomGeometryEngine.polygonArea(alignedL), 0.08f)
        assertAllCornersAre90Degrees(alignedL, "Axis-aligned L-shape (23°)")
        assertTrue(kotlin.math.abs(alignedL[1].y - alignedL[0].y) < 0.01f)
    }

    @Test
    fun placeOpeningWithoutOverlap_findsFirstFreeSpanAroundCenteredOpeningAndRejectsTinyWall() {
        // Wall 4.00 m with a pre-existing centered Door at [1.55, 2.40]:
        // First free span is [0.10, 1.45] (1.35 m >= 1.30 m default Window!) -> Window placed at 0.10..1.40!
        val centeredDoor = com.linkvibes.groma.domain.model.Opening(
            wallIndex = 0,
            type = com.linkvibes.groma.domain.model.OpeningType.DOOR,
            offsetFromStartMeters = 1.55f,
            widthMeters = 0.85f
        )
        val res1 = RoomGeometryEngine.placeOpeningWithoutOverlap(
            wallIndex = 0,
            wallLengthMeters = 4.00f,
            ceilingHeightMeters = 2.70f,
            existingOpenings = listOf(centeredDoor),
            type = com.linkvibes.groma.domain.model.OpeningType.WINDOW
        )
        assertTrue(res1 is RoomGeometryEngine.OpeningPlacementResult.Placed)
        val win1 = (res1 as RoomGeometryEngine.OpeningPlacementResult.Placed).opening
        assertEquals(0.10f, win1.offsetFromStartMeters, 0.01f)
        assertEquals(1.30f, win1.widthMeters, 0.01f)

        // Second Window goes into the right-hand free span [2.50, 3.90] (1.40 m >= 1.30 m) -> 2.50..3.80!
        val res2 = RoomGeometryEngine.placeOpeningWithoutOverlap(
            wallIndex = 0,
            wallLengthMeters = 4.00f,
            ceilingHeightMeters = 2.70f,
            existingOpenings = listOf(centeredDoor, win1),
            type = com.linkvibes.groma.domain.model.OpeningType.WINDOW
        )
        assertTrue(res2 is RoomGeometryEngine.OpeningPlacementResult.Placed)
        val win2 = (res2 as RoomGeometryEngine.OpeningPlacementResult.Placed).opening
        assertEquals(2.50f, win2.offsetFromStartMeters, 0.01f)
        assertEquals(1.30f, win2.widthMeters, 0.01f)

        // Third opening on the now-full 4.00 m wall -> NoSpace!
        val res3 = RoomGeometryEngine.placeOpeningWithoutOverlap(
            wallIndex = 0,
            wallLengthMeters = 4.00f,
            ceilingHeightMeters = 2.70f,
            existingOpenings = listOf(centeredDoor, win1, win2),
            type = com.linkvibes.groma.domain.model.OpeningType.DOOR
        )
        assertTrue(res3 is RoomGeometryEngine.OpeningPlacementResult.NoSpace)

        // Too-short wall (0.55 m -> usable 0.35 m < 0.45 m min) -> NoSpace!
        val tooShort = RoomGeometryEngine.placeOpeningWithoutOverlap(
            wallIndex = 1,
            wallLengthMeters = 0.55f,
            ceilingHeightMeters = 2.70f,
            existingOpenings = emptyList(),
            type = com.linkvibes.groma.domain.model.OpeningType.DOOR
        )
        assertTrue(tooShort is RoomGeometryEngine.OpeningPlacementResult.NoSpace)
    }
}

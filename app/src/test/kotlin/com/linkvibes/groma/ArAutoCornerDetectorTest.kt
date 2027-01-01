package com.linkvibes.groma

import com.linkvibes.groma.ar.ArAutoCornerDetector
import com.linkvibes.groma.ar.RawVerticalPlaneObservation
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Point2D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

class ArAutoCornerDetectorTest {

    private fun wallPatch(
        a: Point2D,
        b: Point2D,
        inwardNormalX: Float,
        inwardNormalZ: Float,
        minY: Float = -1.10f,
        maxY: Float = 1.20f
    ): RawVerticalPlaneObservation {
        val w = hypot(b.x - a.x, b.y - a.y)
        return RawVerticalPlaneObservation(
            start = a,
            end = b,
            normalX = inwardNormalX,
            normalZ = inwardNormalZ,
            minY = minY,
            maxY = maxY,
            widthMeters = w,
            heightMeters = maxY - minY
        )
    }

    private fun rotate(p: Point2D, deg: Double): Point2D {
        val r = deg * PI / 180.0
        val c = cos(r)
        val s = sin(r)
        return Point2D((p.x * c - p.y * s).toFloat(), (p.x * s + p.y * c).toFloat())
    }

    @Test
    fun rotatedFourWallRoomWithOccludedCorners_recoversExactClosedRectangle() {
        val floorY = -1.20f
        val deg = 22.0
        val r = deg * PI / 180.0
        val c = cos(r).toFloat()
        val s = sin(r).toFloat()

        // 4.0 m x 3.0 m room where every wall stops 0.6 m short of the corners (e.g. sofas/cabinets in corners)
        val patches = listOf(
            // Bottom wall y=0, inward normal (0, +1)
            wallPatch(rotate(Point2D(0.6f, 0.0f), deg), rotate(Point2D(3.4f, 0.0f), deg), -s, c),
            // Right wall x=4, inward normal (-1, 0)
            wallPatch(rotate(Point2D(4.0f, 0.6f), deg), rotate(Point2D(4.0f, 2.4f), deg), -c, -s),
            // Top wall y=3, inward normal (0, -1)
            wallPatch(rotate(Point2D(3.4f, 3.0f), deg), rotate(Point2D(0.6f, 3.0f), deg), s, -c),
            // Left wall x=0, inward normal (+1, 0)
            wallPatch(rotate(Point2D(0.0f, 2.4f), deg), rotate(Point2D(0.0f, 0.6f), deg), c, s)
        )

        val result = ArAutoCornerDetector.detect(patches, floorY)
        assertEquals(4, result.mergedWalls.size)
        assertTrue(result.isClosedLoop)
        assertEquals(4, result.corners.size)
        assertEquals(12.0f, RoomGeometryEngine.polygonArea(result.corners), 0.15f)

        val lengths = RoomGeometryEngine.wallLengths(result.corners, closed = true).sorted()
        assertEquals(3.0f, lengths[0], 0.05f)
        assertEquals(3.0f, lengths[1], 0.05f)
        assertEquals(4.0f, lengths[2], 0.05f)
        assertEquals(4.0f, lengths[3], 0.05f)
    }

    @Test
    fun coplanarFragmentsSplitByDoorwayAndFurnitureInsideRoom_mergesWallsAndIgnoresLowFurniture() {
        val floorY = -1.20f
        val patches = listOf(
            // Bottom wall split by a 1.0 m doorway (0.3..1.6 and 2.6..3.8)
            wallPatch(Point2D(0.3f, 0.0f), Point2D(1.6f, 0.02f), 0f, 1f),
            wallPatch(Point2D(2.6f, -0.01f), Point2D(3.8f, 0.01f), 0f, 1f),
            // Right wall
            wallPatch(Point2D(4.0f, 0.4f), Point2D(4.0f, 2.6f), -1f, 0f),
            // Top wall (observed only above a sideboard: minY=-0.20, maxY=1.20 -> height 1.40, top=+2.40 above floor!)
            wallPatch(Point2D(3.5f, 3.0f), Point2D(0.5f, 3.0f), 0f, -1f, minY = -0.20f, maxY = 1.20f),
            // Left wall
            wallPatch(Point2D(0.0f, 2.5f), Point2D(0.0f, 0.5f), 1f, 0f),
            // Low sofa side inside the room (top at floorY + 0.65 m < 0.85 m -> must be rejected!)
            wallPatch(Point2D(1.0f, 1.2f), Point2D(2.8f, 1.2f), 0f, 1f, minY = floorY, maxY = floorY + 0.65f),
            // Narrow furniture edge (width 0.25 m < 0.40 m -> must be rejected!)
            wallPatch(Point2D(2.0f, 1.5f), Point2D(2.25f, 1.5f), 0f, -1f, minY = floorY, maxY = floorY + 1.5f)
        )

        val result = ArAutoCornerDetector.detect(patches, floorY)
        assertEquals(4, result.mergedWalls.size)
        assertTrue(result.isClosedLoop)
        assertEquals(4, result.corners.size)
        assertEquals(12.0f, RoomGeometryEngine.polygonArea(result.corners), 0.25f)
    }

    @Test
    fun partialThreeWallRoom_returnsOrderedOpenChainForManualCompletion() {
        val floorY = -1.20f
        // Only 3 walls visible (4th wall covered by full-height mirror/wardrobe)
        val patches = listOf(
            wallPatch(Point2D(0.3f, 0.0f), Point2D(3.6f, 0.0f), 0f, 1f),
            wallPatch(Point2D(4.0f, 0.3f), Point2D(4.0f, 2.6f), -1f, 0f),
            wallPatch(Point2D(3.6f, 3.0f), Point2D(0.5f, 3.0f), 0f, -1f)
        )

        val result = ArAutoCornerDetector.detect(patches, floorY)
        assertEquals(3, result.mergedWalls.size)
        assertFalse(result.isClosedLoop)
        assertEquals(2, result.corners.size)
        // Must detect (4, 0) and (4, 3) separated by 3.0 m
        assertEquals(3.0f, RoomGeometryEngine.distance(result.corners[0], result.corners[1]), 0.05f)
    }

    @Test
    fun concaveLShapedSixWallRoom_recoversExactSixCornerLoopAndArea() {
        val floorY = -1.20f
        // L-shape: (0,0)-(4,0)-(4,2)-(2,2)-(2,4)-(0,4), area = 12 m²
        val patches = listOf(
            wallPatch(Point2D(0.4f, 0.0f), Point2D(3.6f, 0.0f), 0f, 1f),
            wallPatch(Point2D(4.0f, 0.4f), Point2D(4.0f, 1.6f), -1f, 0f),
            wallPatch(Point2D(3.6f, 2.0f), Point2D(2.4f, 2.0f), 0f, -1f),
            wallPatch(Point2D(2.0f, 2.4f), Point2D(2.0f, 3.6f), -1f, 0f),
            wallPatch(Point2D(1.6f, 4.0f), Point2D(0.4f, 4.0f), 0f, -1f),
            wallPatch(Point2D(0.0f, 3.6f), Point2D(0.0f, 0.4f), 1f, 0f)
        )

        val result = ArAutoCornerDetector.detect(patches, floorY)
        assertEquals(6, result.mergedWalls.size)
        assertTrue(result.isClosedLoop)
        assertEquals(6, result.corners.size)
        assertEquals(12.0f, RoomGeometryEngine.polygonArea(result.corners), 0.15f)
    }
}

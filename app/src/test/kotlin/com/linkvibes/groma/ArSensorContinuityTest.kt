package com.linkvibes.groma

import com.linkvibes.groma.ar.ArAutoCornerDetector
import com.linkvibes.groma.ar.FloorRayProjectionResult
import com.linkvibes.groma.ar.FloorRayProjector
import com.linkvibes.groma.ar.GyroMotionGuard
import com.linkvibes.groma.ar.MergedWallSegment
import com.linkvibes.groma.ar.MotionStabilityState
import com.linkvibes.groma.ar.PersistentWallMemory
import com.linkvibes.groma.ar.RawVerticalPlaneObservation
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Point2D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class ArSensorContinuityTest {

    /**
     * Simulates ARCore 1.47.0 `Session.getAllTrackables(Plane)` behavior: allocates a brand-new
     * Java wrapper instance on every call (distinct System.identityHashCode), while equals/hashCode
     * compare only the underlying native handle.
     */
    private class SimulatedArCorePlaneWrapper(
        val nativeHandle: Long,
        @Suppress("unused") val allocationFrame: Int
    ) {
        override fun equals(other: Any?): Boolean =
            other is SimulatedArCorePlaneWrapper && other.nativeHandle == nativeHandle

        override fun hashCode(): Int = nativeHandle.hashCode()
    }

    @Test
    fun gyroMotionGuard_allowsContinuityWhenSmoothAndFreezesOnAbruptJerkWithCooldown() {
        val guard = GyroMotionGuard()

        val smooth = guard.onAngularSpeedDegPerSec(25f, nowMs = 1000L)
        assertEquals(MotionStabilityState.SMOOTH, smooth.state)
        assertTrue(smooth.allowWallMapUpdates)
        assertTrue(smooth.allowOccludedFloorProjection)
        assertTrue(guard.canBridgeBriefTrackingPause(900L))
        assertFalse(guard.canBridgeBriefTrackingPause(2500L))

        val fast = guard.onAngularSpeedDegPerSec(105f, nowMs = 1050L)
        assertEquals(MotionStabilityState.FAST_TURN, fast.state)
        assertFalse(fast.allowWallMapUpdates)
        assertFalse(fast.allowOccludedFloorProjection)
        assertNotNull(fast.guidanceIt)

        val jerk = guard.onAngularSpeedDegPerSec(180f, nowMs = 1100L)
        assertEquals(MotionStabilityState.ABRUPT_JERK, jerk.state)
        assertFalse(jerk.allowWallMapUpdates)
        assertFalse(jerk.allowOccludedFloorProjection)
        assertFalse(guard.canBridgeBriefTrackingPause(200L))

        val duringCooldown = guard.onAngularSpeedDegPerSec(10f, nowMs = 1300L)
        assertEquals(MotionStabilityState.ABRUPT_JERK, duringCooldown.state)

        var recovered = guard.onAngularSpeedDegPerSec(5f, nowMs = 1600L)
        for (t in 1..10) {
            recovered = guard.onAngularSpeedDegPerSec(5f, nowMs = 1600L + t * 50L)
        }
        assertEquals(MotionStabilityState.SMOOTH, recovered.state)
        assertTrue(recovered.allowWallMapUpdates)
        assertTrue(recovered.allowOccludedFloorProjection)
    }

    @Test
    fun floorRayProjector_neverProjectsForFirstCorner() {
        val invSqrt2 = (1.0 / sqrt(2.0)).toFloat()
        val result = FloorRayProjector.projectCenterRayToFloor(
            camX = 0f, camY = 1.40f, camZ = 0f,
            forwardX = 0f, forwardY = -invSqrt2, forwardZ = -invSqrt2,
            lockedFloorY = 0f,
            hasPlacedFirstCorner = false
        )
        assertTrue(result is FloorRayProjectionResult.Unavailable)
    }

    @Test
    fun floorRayProjector_rejectsRayHittingWallBeforeFloor_140cmPhone3mWall10cmAboveFloor() {
        // Exact PR #3 scenario: phone at 1.40 m, wall at x = 3.00 m (normal -X, lineOffset = -3.0),
        // aiming 10 cm above the floor on the wall -> unobstructed floor hit would overshoot 23 cm
        // beyond the wall (x = 3.23 m), so it MUST be rejected as BlockedByWall!
        val wallAt3m = MergedWallSegment(
            start = Point2D(3.0f, -2.0f),
            end = Point2D(3.0f, 2.0f),
            normalX = -1f,
            normalZ = 0f,
            lineOffset = -3.0f,
            minS = -2.0f,
            maxS = 2.0f,
            observedWidthMeters = 4.0f
        )

        val blocked = FloorRayProjector.projectCenterRayToFloor(
            camX = 0.0f,
            camY = 1.40f,
            camZ = 0.0f,
            forwardX = 3.00f,
            forwardY = -1.30f, // aims at (3.00, +0.10, 0.00): 10 cm above floor!
            forwardZ = 0.0f,
            lockedFloorY = 0.0f,
            hasPlacedFirstCorner = true,
            knownWalls = listOf(wallAt3m)
        )
        assertTrue("Ray hitting wall before floor must be rejected", blocked is FloorRayProjectionResult.BlockedByWall)
        val wallBlock = blocked as FloorRayProjectionResult.BlockedByWall
        assertTrue(wallBlock.wallDistanceMeters < wallBlock.floorDistanceMeters)

        // Aiming at floor IN FRONT of the same wall (x = 2.60 m < 3.00 m) -> accepted without confirmation!
        val acceptedInFront = FloorRayProjector.projectCenterRayToFloor(
            camX = 0.0f,
            camY = 1.40f,
            camZ = 0.0f,
            forwardX = 2.60f,
            forwardY = -1.40f,
            forwardZ = 0.0f,
            lockedFloorY = 0.0f,
            hasPlacedFirstCorner = true,
            knownWalls = listOf(wallAt3m)
        )
        assertTrue(acceptedInFront is FloorRayProjectionResult.Projected)
        val ok = acceptedInFront as FloorRayProjectionResult.Projected
        assertFalse(ok.requiresUserConfirmation)
        assertEquals(2.60f, ok.hit.floorPoint.x, 0.02f)

        // Also rejects via ARCore direct vertical hit distance even if wall not yet in mergedWalls
        val blockedByDirectHit = FloorRayProjector.projectCenterRayToFloor(
            camX = 0.0f, camY = 1.40f, camZ = 0.0f,
            forwardX = 3.00f, forwardY = -1.30f, forwardZ = 0.0f,
            lockedFloorY = 0.0f,
            hasPlacedFirstCorner = true,
            knownWalls = emptyList(),
            nearestVerticalHitDistanceMeters = 3.27f
        )
        assertTrue(blockedByDirectHit is FloorRayProjectionResult.BlockedByWall)
    }

    @Test
    fun floorRayProjector_requiresUserConfirmationWhenNoKnownWallBoundsRay() {
        val invSqrt2 = (1.0 / sqrt(2.0)).toFloat()
        val result = FloorRayProjector.projectCenterRayToFloor(
            camX = 0.0f,
            camY = 1.40f,
            camZ = 0.0f,
            forwardX = 0.0f,
            forwardY = -invSqrt2,
            forwardZ = -invSqrt2,
            lockedFloorY = 0.0f,
            hasPlacedFirstCorner = true,
            knownWalls = emptyList()
        )
        assertTrue(result is FloorRayProjectionResult.Projected)
        val proj = result as FloorRayProjectionResult.Projected
        assertTrue(proj.requiresUserConfirmation)
        assertTrue(proj.hit.isProjectedContinuity)
        assertTrue(proj.hit.requiresConfirmation)
        assertEquals(-1.40f, proj.hit.floorPoint.y, 0.02f)

        // Upward ray still returns Unavailable
        val sky = FloorRayProjector.projectCenterRayToFloor(
            camX = 0f, camY = 1.40f, camZ = 0f,
            forwardX = 0f, forwardY = 0.1f, forwardZ = -1f,
            lockedFloorY = 0f,
            hasPlacedFirstCorner = true
        )
        assertTrue(sky is FloorRayProjectionResult.Unavailable)
    }

    @Test
    fun persistentWallMemory_1000UpdatesOf4WallsWithFreshWrappers_keepsSizeAt4() {
        val memory = PersistentWallMemory<SimulatedArCorePlaneWrapper>()
        val handles = listOf(1001L, 1002L, 1003L, 1004L)
        val firstFrameWrappers = handles.map { SimulatedArCorePlaneWrapper(it, allocationFrame = 0) }
        val secondFrameWrappers = handles.map { SimulatedArCorePlaneWrapper(it, allocationFrame = 1) }

        // Prove wrapper identity differs (would have broken System.identityHashCode!)
        assertNotEquals(
            System.identityHashCode(firstFrameWrappers[0]),
            System.identityHashCode(secondFrameWrappers[0])
        )

        for (frame in 0 until 1000) {
            val batch = HashMap<SimulatedArCorePlaneWrapper, RawVerticalPlaneObservation>()
            for ((idx, handle) in handles.withIndex()) {
                val freshWrapper = SimulatedArCorePlaneWrapper(handle, allocationFrame = frame)
                val jitter = (frame % 3) * 0.002f
                batch[freshWrapper] = RawVerticalPlaneObservation(
                    start = Point2D(idx.toFloat(), jitter),
                    end = Point2D(idx.toFloat() + 2.0f, jitter),
                    normalX = 0f,
                    normalZ = 1f,
                    minY = -1.1f,
                    maxY = 1.2f,
                    widthMeters = 2.0f,
                    heightMeters = 2.3f
                )
            }
            val walls = memory.update(batch, emptySet(), allowUpdates = true)
            assertEquals("Frame $frame must keep exactly 4 unique walls", 4, memory.size)
            assertEquals(4, walls.size)
        }

        // Removing a stopped plane via a brand-new wrapper must match by equals/hashCode!
        val stoppedWrapper = SimulatedArCorePlaneWrapper(1002L, allocationFrame = 1001)
        memory.update(emptyMap(), setOf(stoppedWrapper), allowUpdates = true)
        assertEquals(3, memory.size)
    }

    @Test
    fun persistentWallMemory_and135cmExtensionLimit_bridgesBoxAndRejectsDistantPhantomWall() {
        val memory = PersistentWallMemory<SimulatedArCorePlaneWrapper>()
        val wallA = RawVerticalPlaneObservation(
            start = Point2D(0.5f, 0.0f), end = Point2D(2.9f, 0.0f), // 1.10 m from corner (4,0) -> within 1.35 m
            normalX = 0f, normalZ = 1f, minY = -1.1f, maxY = 1.2f, widthMeters = 2.4f, heightMeters = 2.3f
        )
        val wallB = RawVerticalPlaneObservation(
            start = Point2D(4.0f, 1.1f), end = Point2D(4.0f, 3.0f), // 1.10 m from corner (4,0) -> within 1.35 m
            normalX = -1f, normalZ = 0f, minY = -1.1f, maxY = 1.2f, widthMeters = 1.9f, heightMeters = 2.3f
        )
        val distantWallC = RawVerticalPlaneObservation(
            start = Point2D(4.0f, 1.85f), end = Point2D(4.0f, 3.5f), // 1.85 m from (4,0) -> exceeds 1.35 m!
            normalX = -1f, normalZ = 0f, minY = -1.1f, maxY = 1.2f, widthMeters = 1.65f, heightMeters = 2.3f
        )

        val keyA = SimulatedArCorePlaneWrapper(1L, 0)
        val keyB = SimulatedArCorePlaneWrapper(2L, 0)

        memory.update(mapOf(keyA to wallA), emptySet(), allowUpdates = true)
        // Smooth pan: Wall A pauses while Wall B appears -> both persist and intersect at (4,0)
        val both = memory.update(mapOf(keyB to wallB), emptySet(), allowUpdates = true)
        val detected = ArAutoCornerDetector.detect(both, floorY = -1.2f)
        assertEquals(1, detected.corners.size)
        assertEquals(0.0f, RoomGeometryEngine.distance(detected.corners.first(), Point2D(4.0f, 0.0f)), 0.05f)

        // With 1.35 m limit restored, a 1.85 m distant wall must NOT fabricate a phantom corner
        val noPhantom = ArAutoCornerDetector.detect(listOf(wallA, distantWallC), floorY = -1.2f)
        assertTrue(noPhantom.corners.isEmpty())
    }
}

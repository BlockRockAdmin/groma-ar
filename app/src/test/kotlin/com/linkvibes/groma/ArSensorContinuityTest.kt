package com.linkvibes.groma

import com.linkvibes.groma.ar.ArAutoCornerDetector
import com.linkvibes.groma.ar.FloorRayProjector
import com.linkvibes.groma.ar.GyroMotionGuard
import com.linkvibes.groma.ar.MotionStabilityState
import com.linkvibes.groma.ar.PersistentWallMemory
import com.linkvibes.groma.ar.RawVerticalPlaneObservation
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Point2D
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.sqrt

class ArSensorContinuityTest {

    @Test
    fun gyroMotionGuard_allowsContinuityWhenSmoothAndFreezesOnAbruptJerkWithCooldown() {
        val guard = GyroMotionGuard()

        // Smooth pan at 25 deg/s -> full continuity & wall updates enabled
        val smooth = guard.onAngularSpeedDegPerSec(25f, nowMs = 1000L)
        assertEquals(MotionStabilityState.SMOOTH, smooth.state)
        assertTrue(smooth.allowWallMapUpdates)
        assertTrue(smooth.allowOccludedFloorProjection)
        assertTrue(guard.canBridgeBriefTrackingPause(900L))
        assertFalse(guard.canBridgeBriefTrackingPause(2500L))

        // Fast pan at 105 deg/s -> warn & pause wall updates
        val fast = guard.onAngularSpeedDegPerSec(105f, nowMs = 1050L)
        assertEquals(MotionStabilityState.FAST_TURN, fast.state)
        assertFalse(fast.allowWallMapUpdates)
        assertFalse(fast.allowOccludedFloorProjection)
        assertNotNull(fast.guidanceIt)

        // Sudden jerk at 180 deg/s -> ABRUPT_JERK, continuity frozen
        val jerk = guard.onAngularSpeedDegPerSec(180f, nowMs = 1100L)
        assertEquals(MotionStabilityState.ABRUPT_JERK, jerk.state)
        assertFalse(jerk.allowWallMapUpdates)
        assertFalse(jerk.allowOccludedFloorProjection)
        assertFalse(guard.canBridgeBriefTrackingPause(200L))

        // Still inside cooldown (200 ms later) -> remains ABRUPT_JERK even if instant speed drops
        val duringCooldown = guard.onAngularSpeedDegPerSec(10f, nowMs = 1300L)
        assertEquals(MotionStabilityState.ABRUPT_JERK, duringCooldown.state)

        // After cooldown and sustained steady holding -> recovers cleanly to SMOOTH
        var recovered = guard.onAngularSpeedDegPerSec(5f, nowMs = 1600L)
        for (t in 1..10) {
            recovered = guard.onAngularSpeedDegPerSec(5f, nowMs = 1600L + t * 50L)
        }
        assertEquals(MotionStabilityState.SMOOTH, recovered.state)
        assertTrue(recovered.allowWallMapUpdates)
        assertTrue(recovered.allowOccludedFloorProjection)
    }

    @Test
    fun floorRayProjector_intersectsLockedFloorThroughOccludedCorner() {
        // Camera at 1.40 m above floor (y = 0.0), tilted 45 deg downward along -Z
        val invSqrt2 = (1.0 / sqrt(2.0)).toFloat()
        val hit = FloorRayProjector.projectCenterRayToFloor(
            camX = 0.0f,
            camY = 1.40f,
            camZ = 0.0f,
            forwardX = 0.0f,
            forwardY = -invSqrt2,
            forwardZ = -invSqrt2,
            lockedFloorY = 0.0f
        )
        assertNotNull(hit)
        assertTrue(hit!!.isProjectedContinuity)
        assertEquals(0.0f, hit.floorPoint.x, 0.01f)
        assertEquals(-1.40f, hit.floorPoint.y, 0.02f)
        assertEquals(1.40f * sqrt(2.0).toFloat(), hit.distanceMeters, 0.02f)

        // Aiming horizontally or upward must never project a bogus floor corner
        val skyHit = FloorRayProjector.projectCenterRayToFloor(
            camX = 0f, camY = 1.40f, camZ = 0f,
            forwardX = 0f, forwardY = 0.1f, forwardZ = -1f,
            lockedFloorY = 0f
        )
        assertNull(skyHit)
    }

    @Test
    fun persistentWallMemory_keepsPausedWallsDuringSmoothPanAndBlocksUpdatesDuringJerk() {
        val memory = PersistentWallMemory()
        val wallA = RawVerticalPlaneObservation(
            start = Point2D(0.5f, 0.0f), end = Point2D(2.3f, 0.0f),
            normalX = 0f, normalZ = 1f, minY = -1.1f, maxY = 1.2f, widthMeters = 1.8f, heightMeters = 2.3f
        )
        val wallB = RawVerticalPlaneObservation(
            start = Point2D(4.0f, 1.7f), end = Point2D(4.0f, 3.0f),
            normalX = -1f, normalZ = 0f, minY = -1.1f, maxY = 1.2f, widthMeters = 1.3f, heightMeters = 2.3f
        )
        val noisyWall = RawVerticalPlaneObservation(
            start = Point2D(1.0f, 1.0f), end = Point2D(2.5f, 1.0f),
            normalX = 0f, normalZ = -1f, minY = -1.1f, maxY = 1.2f, widthMeters = 1.5f, heightMeters = 2.3f
        )

        // Frame 1 (smooth): observe Wall A
        val step1 = memory.update(mapOf(1 to wallA), emptySet(), allowUpdates = true)
        assertEquals(1, step1.size)

        // Frame 2 (abrupt jerk): noisy wall rejected while Wall A stays preserved
        val step2 = memory.update(mapOf(99 to noisyWall), emptySet(), allowUpdates = false)
        assertEquals(1, step2.size)

        // Frame 3 (smooth pan past a big box/plant blocking 1.7 m of the corner):
        // Wall A is temporarily PAUSED (not in trackedWalls), Wall B becomes TRACKING
        val step3 = memory.update(mapOf(2 to wallB), emptySet(), allowUpdates = true)
        assertEquals(2, step3.size)

        // Even with 1.7 m occluded by a box/potted tree right on the corner (4.0, 0.0),
        // persistent Wall A + Wall B intersect accurately at (4.0, 0.0)!
        val detected = ArAutoCornerDetector.detect(step3, floorY = -1.2f)
        assertEquals(2, detected.mergedWalls.size)
        assertEquals(1, detected.corners.size)
        assertEquals(0.0f, RoomGeometryEngine.distance(detected.corners.first(), Point2D(4.0f, 0.0f)), 0.05f)

        // Frame 4: ARCore explicitly marks Wall A as STOPPED -> evicted cleanly
        val step4 = memory.update(emptyMap(), setOf(1), allowUpdates = true)
        assertEquals(1, step4.size)
    }
}

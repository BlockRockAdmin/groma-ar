package com.linkvibes.groma.ar

import com.linkvibes.groma.domain.model.Point2D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Real-time rotational stability state derived from the device's hardware gyroscope
 * (with ARCore pose-delta fallback).
 *
 * Mirrors the sensor-fusion gating used in production AR scanners:
 * - SMOOTH: allows wall-map updates, persistent wall continuity, and ray-plane floor continuity
 *   across occluded corners (boxes, plants, shadows).
 * - FAST_TURN: warns the user to pan slower and freezes new wall ingestion so motion blur does
 *   not corrupt wall geometry.
 * - ABRUPT_JERK: pauses extrapolated continuity and waits for the device to steady (hysteresis)
 *   plus ARCore visual relocalization before resuming wall/corner updates.
 */
enum class MotionStabilityState {
    SMOOTH,
    FAST_TURN,
    ABRUPT_JERK
}

data class MotionGuardSnapshot(
    val state: MotionStabilityState = MotionStabilityState.SMOOTH,
    val angularSpeedDegPerSec: Float = 0f,
    val allowWallMapUpdates: Boolean = true,
    val allowOccludedFloorProjection: Boolean = true,
    val guidanceIt: String? = null
)

/**
 * Thread-safe gyroscope angular-velocity filter with hysteresis cooldown after abrupt movements.
 */
class GyroMotionGuard(
    private val fastTurnThresholdDegPerSec: Float = 80f,
    private val abruptJerkThresholdDegPerSec: Float = 150f,
    private val recoveryThresholdDegPerSec: Float = 55f,
    private val jerkCooldownMs: Long = 350L,
    private val maxPauseBridgeMs: Long = 2000L
) {
    private val lock = Any()
    private var smoothedDegPerSec: Float = 0f
    private var currentState: MotionStabilityState = MotionStabilityState.SMOOTH
    private var jerkRecoveryDeadlineMs: Long = 0L

    fun onGyroSampleRadPerSec(wx: Float, wy: Float, wz: Float, nowMs: Long): MotionGuardSnapshot {
        val magRad = sqrt(wx * wx + wy * wy + wz * wz)
        val degPerSec = (magRad * 180.0 / PI).toFloat()
        return onAngularSpeedDegPerSec(degPerSec, nowMs)
    }

    fun onAngularSpeedDegPerSec(instantDegPerSec: Float, nowMs: Long): MotionGuardSnapshot {
        synchronized(lock) {
            val clamped = instantDegPerSec.coerceAtLeast(0f)
            // Fast attack / smooth release EMA so sudden jerks trigger immediately
            val alpha = if (clamped > smoothedDegPerSec) 0.55f else 0.25f
            smoothedDegPerSec = smoothedDegPerSec + alpha * (clamped - smoothedDegPerSec)

            val effectiveSpeed = maxOf(clamped, smoothedDegPerSec)
            when {
                effectiveSpeed >= abruptJerkThresholdDegPerSec -> {
                    currentState = MotionStabilityState.ABRUPT_JERK
                    jerkRecoveryDeadlineMs = nowMs + jerkCooldownMs
                }
                currentState == MotionStabilityState.ABRUPT_JERK -> {
                    if (nowMs >= jerkRecoveryDeadlineMs && smoothedDegPerSec <= recoveryThresholdDegPerSec) {
                        currentState = if (smoothedDegPerSec >= fastTurnThresholdDegPerSec) {
                            MotionStabilityState.FAST_TURN
                        } else {
                            MotionStabilityState.SMOOTH
                        }
                    }
                }
                effectiveSpeed >= fastTurnThresholdDegPerSec -> {
                    currentState = MotionStabilityState.FAST_TURN
                }
                else -> {
                    currentState = MotionStabilityState.SMOOTH
                }
            }
            return buildSnapshotLocked()
        }
    }

    fun snapshot(): MotionGuardSnapshot = synchronized(lock) { buildSnapshotLocked() }

    /**
     * Allows bridging a brief ARCore PAUSED tracking gap (e.g. panning smoothly across a
     * featureless white corner or behind a plant) ONLY when motion stays smooth and short.
     */
    fun canBridgeBriefTrackingPause(pauseElapsedMs: Long): Boolean = synchronized(lock) {
        currentState == MotionStabilityState.SMOOTH && pauseElapsedMs in 0L..maxPauseBridgeMs
    }

    fun reset() {
        synchronized(lock) {
            smoothedDegPerSec = 0f
            currentState = MotionStabilityState.SMOOTH
            jerkRecoveryDeadlineMs = 0L
        }
    }

    private fun buildSnapshotLocked(): MotionGuardSnapshot {
        val guidance = when (currentState) {
            MotionStabilityState.SMOOTH -> null
            MotionStabilityState.FAST_TURN -> "Ruota più piano per mantenere l'allineamento"
            MotionStabilityState.ABRUPT_JERK -> "Movimento brusco: rallenta per riallineare ARCore"
        }
        return MotionGuardSnapshot(
            state = currentState,
            angularSpeedDegPerSec = smoothedDegPerSec,
            allowWallMapUpdates = currentState == MotionStabilityState.SMOOTH,
            allowOccludedFloorProjection = currentState == MotionStabilityState.SMOOTH,
            guidanceIt = guidance
        )
    }
}

/**
 * Pure geometric ray-plane intersection against the already-locked real ARCore floor elevation.
 *
 * When a box, potted plant, chair, or shadow covers the floor corner so ARCore's floor plane
 * polygon stops short (`isPoseInPolygon == false`), intersecting the camera's gyro-fused optical
 * ray with the locked horizontal floor plane `y = floorY` lets tracking continue smoothly right
 * across the obstacle without getting stuck.
 */
object FloorRayProjector {
    private const val MIN_DOWNWARD_RAY_Y = -0.10f
    private const val MIN_CAMERA_ABOVE_FLOOR_METERS = 0.20f
    private const val MIN_DISTANCE_METERS = 0.30f
    private const val MAX_DISTANCE_METERS = 9.00f

    fun projectCenterRayToFloor(
        camX: Float,
        camY: Float,
        camZ: Float,
        forwardX: Float,
        forwardY: Float,
        forwardZ: Float,
        lockedFloorY: Float
    ): RaycastHitResult? {
        if (camY - lockedFloorY < MIN_CAMERA_ABOVE_FLOOR_METERS) return null
        val fLen = sqrt(forwardX * forwardX + forwardY * forwardY + forwardZ * forwardZ)
        if (fLen < 1e-4f) return null
        val dx = forwardX / fLen
        val dy = forwardY / fLen
        val dz = forwardZ / fLen
        if (dy > MIN_DOWNWARD_RAY_Y) return null

        val t = (lockedFloorY - camY) / dy
        if (!t.isFinite() || t < MIN_DISTANCE_METERS || t > MAX_DISTANCE_METERS) return null

        val hitX = camX + t * dx
        val hitZ = camZ + t * dz
        if (abs(hitX) > 200f || abs(hitZ) > 200f) return null

        return RaycastHitResult(
            floorPoint = Point2D(hitX, hitZ),
            floorElevationY = lockedFloorY,
            distanceMeters = t,
            planeTypeLabel = "Continuità pavimento AR",
            isProjectedContinuity = true
        )
    }
}

/**
 * Session-scoped memory of real ARCore vertical wall observations.
 *
 * Keeps previously tracked walls alive when the user pans smoothly around the room (e.g. past a
 * box/plant or turning toward the next wall, where ARCore may temporarily mark earlier walls as
 * PAUSED), while immediately updating poses when ARCore resumes them and evicting any plane that
 * ARCore marks STOPPED or SUBSUMED.
 */
class PersistentWallMemory {
    private val wallsById = LinkedHashMap<Int, RawVerticalPlaneObservation>()

    fun update(
        trackedWalls: Map<Int, RawVerticalPlaneObservation>,
        removedOrSubsumedIds: Set<Int>,
        allowUpdates: Boolean
    ): List<RawVerticalPlaneObservation> {
        for (id in removedOrSubsumedIds) {
            wallsById.remove(id)
        }
        if (allowUpdates) {
            for ((id, obs) in trackedWalls) {
                wallsById[id] = obs
            }
        }
        return wallsById.values.toList()
    }

    fun clear() {
        wallsById.clear()
    }

    val size: Int
        get() = wallsById.size
}

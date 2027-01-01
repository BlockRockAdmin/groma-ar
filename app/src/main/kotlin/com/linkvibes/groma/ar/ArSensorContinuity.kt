package com.linkvibes.groma.ar

import com.linkvibes.groma.domain.model.Point2D
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Real-time rotational stability state derived from the device's hardware gyroscope
 * (with ARCore pose-delta fallback).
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

sealed interface FloorRayProjectionResult {
    data class Projected(
        val hit: RaycastHitResult,
        val requiresUserConfirmation: Boolean
    ) : FloorRayProjectionResult

    data class BlockedByWall(
        val wallDistanceMeters: Float,
        val floorDistanceMeters: Float,
        val reasonIt: String,
        val forcedFloorCandidate: RaycastHitResult? = null
    ) : FloorRayProjectionResult

    data object Unavailable : FloorRayProjectionResult
}

/**
 * Pure geometric ray-plane intersection against the already-locked real ARCore floor elevation,
 * with strict safeguards against behind-wall overshoot:
 * 1) NEVER projects for the 1st corner ([hasPlacedFirstCorner] must be true).
 * 2) Rejects the projection ([FloorRayProjectionResult.BlockedByWall]) if the ray intersects a
 *    known vertical wall plane BEFORE reaching the floor (e.g. aiming 10 cm above the floor on a
 *    wall at 3 m from 1.4 m height would otherwise place the corner 23 cm behind the wall).
 * 3) If no known wall bounds the ray behind the floor point, marks [requiresUserConfirmation] = true
 *    so the UI asks explicit user confirmation before anchoring an unverified projection.
 */
object FloorRayProjector {
    private const val MIN_DOWNWARD_RAY_Y = -0.10f
    private const val MIN_CAMERA_ABOVE_FLOOR_METERS = 0.20f
    private const val MIN_DISTANCE_METERS = 0.30f
    private const val MAX_DISTANCE_METERS = 9.00f
    private const val WALL_HIT_MARGIN_METERS = 0.02f
    private const val WALL_SPAN_MARGIN_METERS = 0.50f

    fun projectCenterRayToFloor(
        camX: Float,
        camY: Float,
        camZ: Float,
        forwardX: Float,
        forwardY: Float,
        forwardZ: Float,
        lockedFloorY: Float,
        hasPlacedFirstCorner: Boolean,
        knownWalls: List<MergedWallSegment> = emptyList(),
        nearestVerticalHitDistanceMeters: Float? = null
    ): FloorRayProjectionResult {
        // Never project the 1st corner: the room's floor reference must come from a real floor hit
        if (!hasPlacedFirstCorner) return FloorRayProjectionResult.Unavailable
        if (camY - lockedFloorY < MIN_CAMERA_ABOVE_FLOOR_METERS) return FloorRayProjectionResult.Unavailable

        val fLen = sqrt(forwardX * forwardX + forwardY * forwardY + forwardZ * forwardZ)
        if (fLen < 1e-4f) return FloorRayProjectionResult.Unavailable
        val dx = forwardX / fLen
        val dy = forwardY / fLen
        val dz = forwardZ / fLen
        if (dy > MIN_DOWNWARD_RAY_Y) return FloorRayProjectionResult.Unavailable

        val tFloor = (lockedFloorY - camY) / dy
        if (!tFloor.isFinite() || tFloor < MIN_DISTANCE_METERS || tFloor > MAX_DISTANCE_METERS) {
            return FloorRayProjectionResult.Unavailable
        }

        val hitX = camX + tFloor * dx
        val hitZ = camZ + tFloor * dz
        if (abs(hitX) > 200f || abs(hitZ) > 200f) return FloorRayProjectionResult.Unavailable
        val rawFloorHit = RaycastHitResult(
            floorPoint = Point2D(hitX, hitZ),
            floorElevationY = lockedFloorY,
            distanceMeters = tFloor,
            planeTypeLabel = "Forzato dietro ostacolo",
            isProjectedContinuity = true,
            requiresConfirmation = true
        )

        // Check direct ARCore vertical hit along the center ray first
        if (nearestVerticalHitDistanceMeters != null &&
            nearestVerticalHitDistanceMeters > 0.05f &&
            nearestVerticalHitDistanceMeters < tFloor - WALL_HIT_MARGIN_METERS
        ) {
            return FloorRayProjectionResult.BlockedByWall(
                wallDistanceMeters = nearestVerticalHitDistanceMeters,
                floorDistanceMeters = tFloor,
                reasonIt = "Ostacolo o parete davanti: abbassa a terra oppure forza su guida 90°",
                forcedFloorCandidate = rawFloorHit
            )
        }

        // Check ray intersection against all known merged wall planes in XZ
        var hasKnownWallBehindOrAtHit = false
        for (wall in knownWalls) {
            val denom = dx * wall.normalX + dz * wall.normalZ
            if (abs(denom) < 1e-5f) continue
            val tWall = (wall.lineOffset - (camX * wall.normalX + camZ * wall.normalZ)) / denom
            if (!tWall.isFinite() || tWall <= 0.05f) continue

            val hitWallX = camX + tWall * dx
            val hitWallZ = camZ + tWall * dz
            val tx = -wall.normalZ
            val tz = wall.normalX
            val sWall = hitWallX * tx + hitWallZ * tz
            val withinWallSpan = sWall in (wall.minS - WALL_SPAN_MARGIN_METERS)..(wall.maxS + WALL_SPAN_MARGIN_METERS)
            if (!withinWallSpan) continue

            if (tWall < tFloor - WALL_HIT_MARGIN_METERS) {
                return FloorRayProjectionResult.BlockedByWall(
                    wallDistanceMeters = tWall,
                    floorDistanceMeters = tFloor,
                    reasonIt = "Ostacolo o parete davanti: abbassa a terra oppure forza su guida 90°",
                    forcedFloorCandidate = rawFloorHit
                )
            } else {
                hasKnownWallBehindOrAtHit = true
            }
        }

        val needsConfirmation = !hasKnownWallBehindOrAtHit
        return FloorRayProjectionResult.Projected(
            hit = rawFloorHit.copy(
                planeTypeLabel = if (needsConfirmation) "Stima pavimento (da confermare)" else "Continuità pavimento AR",
                requiresConfirmation = needsConfirmation
            ),
            requiresUserConfirmation = needsConfirmation
        )
    }
}

/**
 * Session-scoped memory of real ARCore vertical wall observations.
 *
 * Keyed directly by [K] (in production, ARCore's `Plane`, whose `equals`/`hashCode` compare the
 * underlying native ARCore handle — NOT `System.identityHashCode`, because `Session.getAllTrackables`
 * allocates fresh Java wrapper instances on every call in ARCore 1.47.0!).
 *
 * Callers sharing an instance across threads must synchronize access (e.g. via `sessionLock`).
 */
class PersistentWallMemory<K : Any> {
    private val wallsByKey = LinkedHashMap<K, RawVerticalPlaneObservation>()

    fun update(
        trackedWalls: Map<K, RawVerticalPlaneObservation>,
        removedOrSubsumedKeys: Set<K>,
        allowUpdates: Boolean
    ): List<RawVerticalPlaneObservation> {
        for (key in removedOrSubsumedKeys) {
            wallsByKey.remove(key)
        }
        if (allowUpdates) {
            for ((key, obs) in trackedWalls) {
                wallsByKey[key] = obs
            }
        }
        return wallsByKey.values.toList()
    }

    fun clear() {
        wallsByKey.clear()
    }

    val size: Int
        get() = wallsByKey.size
}

package com.linkvibes.groma.ar

import com.google.ar.core.Frame
import com.google.ar.core.HitResult
import com.google.ar.core.Plane
import com.google.ar.core.TrackingFailureReason
import com.google.ar.core.TrackingState
import com.linkvibes.groma.domain.model.Point2D
import kotlin.math.sqrt

data class RaycastHitResult(
    val floorPoint: Point2D,
    val floorElevationY: Float,
    val distanceMeters: Float,
    val planeTypeLabel: String
)

data class ArFloorHitMatch(
    val hitResult: HitResult,
    val measurement: RaycastHitResult
)

sealed interface ArHitEvaluation {
    data class FloorHit(val match: ArFloorHitMatch) : ArHitEvaluation
    data class RejectedElevation(val reasonIt: String) : ArHitEvaluation
    data object NoFloorHit : ArHitEvaluation
}

data class ProjectedCorner2D(
    val screenX: Float,
    val screenY: Float
)

data class ProjectedSegment2D(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float
)

data class ArCoreLiveFrameState(
    val sessionId: Long = 0L,
    val isTracking: Boolean = false,
    val trackingHintIt: String = "Muovi lentamente il telefono puntando pavimento e pareti",
    val floorPlanesDetected: Int = 0,
    val detectedWallsCount: Int = 0,
    val floorHit: RaycastHitResult? = null,
    val elevationWarningIt: String? = null,
    val realDepthSamples: Int = 0,
    val liveAnchorCorners: List<Point2D> = emptyList(),
    val projectedCorners: List<ProjectedCorner2D> = emptyList(),
    val projectedPinnedSegments: List<ProjectedSegment2D> = emptyList(),
    val autoDetectedCorners: List<Point2D> = emptyList(),
    val autoLoopClosed: Boolean = false,
    val projectedAutoWalls: List<ProjectedSegment2D> = emptyList(),
    val projectedAutoCorners: List<ProjectedCorner2D> = emptyList(),
    val sessionError: String? = null
)

/**
 * Real ARCore floor-plane hit-testing & depth/point-cloud telemetry extractor.
 * Enforces FloorPlanePolicy (±5 cm floor elevation lock; lowest tracked plane for corner #1)
 * so tables, beds, and countertops are never accepted as floor corners.
 */
object ArCoreHitTester {

    /**
     * Performs a real ARCore hit-test at exact screen coordinates (screenX, screenY),
     * filtering strictly against FloorPlanePolicy so elevated surfaces (tables/beds) are rejected.
     */
    fun hitTestArCore(
        frame: Frame,
        screenX: Float,
        screenY: Float,
        lockedFloorY: Float?,
        lowestTrackedPlaneY: Float?
    ): ArHitEvaluation {
        if (frame.camera.trackingState != TrackingState.TRACKING) return ArHitEvaluation.NoFloorHit
        val hits = frame.hitTest(screenX, screenY)

        val camPose = frame.camera.pose

        for (hit in hits) {
            val trackable = hit.trackable
            if (trackable !is Plane ||
                trackable.trackingState != TrackingState.TRACKING ||
                trackable.subsumedBy != null ||
                trackable.type != Plane.Type.HORIZONTAL_UPWARD_FACING ||
                !trackable.isPoseInPolygon(hit.hitPose)
            ) {
                continue
            }

            // Evaluate the nearest horizontal upward-facing surface under the reticle:
            // if the user is pointing at a table/bed (+50..90 cm above floor), reject it
            // immediately instead of piercing through to an occluded floor plane underneath.
            val hitPose = hit.hitPose
            return when (val check = FloorPlanePolicy.evaluate(hitPose.ty(), lockedFloorY, lowestTrackedPlaneY)) {
                is FloorElevationCheck.Accepted -> {
                    val dx = hitPose.tx() - camPose.tx()
                    val dy = hitPose.ty() - camPose.ty()
                    val dz = hitPose.tz() - camPose.tz()
                    val dist = sqrt(dx * dx + dy * dy + dz * dz)
                    ArHitEvaluation.FloorHit(
                        ArFloorHitMatch(
                            hitResult = hit,
                            measurement = RaycastHitResult(
                                floorPoint = Point2D(hitPose.tx(), hitPose.tz()),
                                floorElevationY = hitPose.ty(),
                                distanceMeters = dist,
                                planeTypeLabel = "Pavimento AR"
                            )
                        )
                    )
                }
                is FloorElevationCheck.RejectedTooHighOrOffPlane -> {
                    ArHitEvaluation.RejectedElevation(check.reasonIt)
                }
            }
        }

        return ArHitEvaluation.NoFloorHit
    }

    /**
     * Reads real depth/feature point count from the live ARCore frame.
     * Uses Depth API 16-bit depth image when available; otherwise reads ARCore's real 3D PointCloud.
     * Returns 0 if no real data is available in the current frame.
     */
    fun readRealDepthSamples(frame: Frame): Int {
        val depthCount = runCatching {
            frame.acquireDepthImage16Bits().use { image ->
                val plane = image.planes.firstOrNull() ?: return@use 0
                val buffer = plane.buffer.asShortBuffer()
                val total = buffer.remaining()
                val step = (total / 1200).coerceAtLeast(1)
                var valid = 0
                var i = 0
                while (i < total) {
                    val depthMm = buffer.get(i).toInt() and 0xFFFF
                    if (depthMm in 150..12000) valid++
                    i += step
                }
                valid * step
            }
        }.getOrDefault(0)

        if (depthCount > 0) return depthCount

        return runCatching {
            frame.acquirePointCloud().use { cloud ->
                cloud.points.remaining() / 4
            }
        }.getOrDefault(0)
    }

    fun trackingFailureHintIt(reason: TrackingFailureReason): String = when (reason) {
        TrackingFailureReason.NONE -> "Muovi lentamente il telefono puntando il pavimento"
        TrackingFailureReason.BAD_STATE -> "Inizializzazione tracciamento ARCore..."
        TrackingFailureReason.INSUFFICIENT_LIGHT -> "Ambiente troppo buio: aumenta l'illuminazione"
        TrackingFailureReason.EXCESSIVE_MOTION -> "Muovi il telefono più lentamente"
        TrackingFailureReason.INSUFFICIENT_FEATURES -> "Inquadra il pavimento con più dettagli visibili"
        TrackingFailureReason.CAMERA_UNAVAILABLE -> "Fotocamera occupata da un'altra app"
    }
}

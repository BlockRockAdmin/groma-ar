package com.linkvibes.groma.ar

import com.google.ar.core.Frame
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

data class ProjectedCorner2D(
    val screenX: Float,
    val screenY: Float
)

data class ArCoreLiveFrameState(
    val isTracking: Boolean = false,
    val trackingHintIt: String = "Muovi lentamente il telefono puntando il pavimento",
    val floorPlanesDetected: Int = 0,
    val floorHit: RaycastHitResult? = null,
    val realDepthSamples: Int = 0,
    val projectedCorners: List<ProjectedCorner2D> = emptyList(),
    val sessionError: String? = null
)

/**
 * Real ARCore floor-plane hit-testing & depth/point-cloud telemetry extractor.
 * Contains zero simulated or synthetic fallback measurements.
 */
object ArCoreHitTester {

    /**
     * Performs a real ARCore hit-test at screen coordinates (screenX, screenY),
     * accepting strictly tracked upward-facing horizontal floor planes.
     */
    fun hitTestArCore(frame: Frame, screenX: Float, screenY: Float): RaycastHitResult? {
        if (frame.camera.trackingState != TrackingState.TRACKING) return null
        val hits = frame.hitTest(screenX, screenY)
        val bestFloorHit = hits.firstOrNull { hit ->
            val trackable = hit.trackable
            trackable is Plane &&
                trackable.trackingState == TrackingState.TRACKING &&
                trackable.subsumedBy == null &&
                trackable.type == Plane.Type.HORIZONTAL_UPWARD_FACING &&
                trackable.isPoseInPolygon(hit.hitPose)
        } ?: return null

        val hitPose = bestFloorHit.hitPose
        val camPose = frame.camera.pose
        val dx = hitPose.tx() - camPose.tx()
        val dy = hitPose.ty() - camPose.ty()
        val dz = hitPose.tz() - camPose.tz()
        val dist = sqrt(dx * dx + dy * dy + dz * dz)

        return RaycastHitResult(
            floorPoint = Point2D(hitPose.tx(), hitPose.tz()),
            floorElevationY = hitPose.ty(),
            distanceMeters = dist,
            planeTypeLabel = "Pavimento AR"
        )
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
                // Stride-sample across the real 16-bit depth buffer to keep 60fps smooth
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

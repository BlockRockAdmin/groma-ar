package com.alessandro.roomscanpro.ar

import com.alessandro.roomscanpro.domain.model.Point2D
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.TrackingState
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin
import kotlin.math.tan

data class RaycastHitResult(
    val floorPoint: Point2D,
    val distanceMeters: Float,
    val confidence: Float,
    val planeTypeLabel: String
)

/**
 * Unified raycaster bridging real ARCore Hit-Test (when ARCore is installed and tracking)
 * and calibrated Hybrid Camera/IMU/Virtual LiDAR floor-plane projection (for emulators & non-ARCore devices).
 */
object HybridRaycaster {

    const val DEFAULT_EYE_HEIGHT_METERS = 1.55f

    /**
     * Real ARCore Hit-Test at screen center (x, y), returning metric floor coordinates (x, z)
     * and true Euclidean camera-to-surface distance.
     */
    fun hitTestArCore(frame: Frame, screenX: Float, screenY: Float): RaycastHitResult? {
        if (frame.camera.trackingState != TrackingState.TRACKING) return null
        val hits = frame.hitTest(screenX, screenY)
        val best = hits.firstOrNull { hit ->
            val trackable = hit.trackable
            trackable is Plane &&
                trackable.trackingState == TrackingState.TRACKING &&
                trackable.isPoseInPolygon(hit.hitPose)
        } ?: return null

        val hitPose = best.hitPose
        val camPose = frame.camera.pose
        val dx = hitPose.tx() - camPose.tx()
        val dy = hitPose.ty() - camPose.ty()
        val dz = hitPose.tz() - camPose.tz()
        val dist = kotlin.math.sqrt(dx * dx + dy * dy + dz * dz)

        val plane = best.trackable as Plane
        val planeLabel = when (plane.type) {
            Plane.Type.HORIZONTAL_UPWARD_FACING -> "Pavimento AR"
            Plane.Type.HORIZONTAL_DOWNWARD_FACING -> "Soffitto AR"
            Plane.Type.VERTICAL -> "Parete AR"
        }

        return RaycastHitResult(
            floorPoint = Point2D(hitPose.tx(), hitPose.tz()),
            distanceMeters = dist,
            confidence = 0.96f,
            planeTypeLabel = planeLabel
        )
    }

    /**
     * Mathematical ground-plane intersection from virtual/IMU camera pose (observerX, observerY, eyeHeight)
     * aimed at (yawDeg, pitchDownDeg). Produces exact metric floor coordinates in meters.
     */
    fun raycastFloorPlane(
        observerX: Float,
        observerY: Float,
        yawDeg: Float,
        pitchDownDeg: Float,
        eyeHeightMeters: Float = DEFAULT_EYE_HEIGHT_METERS
    ): RaycastHitResult {
        val clampedPitch = pitchDownDeg.coerceIn(10f, 75f)
        val pitchRad = clampedPitch * PI / 180.0
        val groundDist = (eyeHeightMeters / tan(pitchRad)).toFloat().coerceIn(0.60f, 8.50f)
        val yawRad = yawDeg * PI / 180.0
        val hitX = observerX + groundDist * sin(yawRad).toFloat()
        val hitY = observerY - groundDist * cos(yawRad).toFloat()
        val slantDist = hypot(groundDist, eyeHeightMeters)
        val confidence = (1f - (groundDist / 12f)).coerceIn(0.72f, 0.99f)

        return RaycastHitResult(
            floorPoint = Point2D(hitX, hitY),
            distanceMeters = slantDist,
            confidence = confidence,
            planeTypeLabel = if (clampedPitch < 24f) "Base Parete" else "Piano Pavimento"
        )
    }
}

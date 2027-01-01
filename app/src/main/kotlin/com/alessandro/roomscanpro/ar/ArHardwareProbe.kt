package com.alessandro.roomscanpro.ar

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session

enum class ArCoreSupportStatus(val labelIt: String) {
    READY("ARCore Attivo"),
    NEEDS_INSTALL("ARCore Installabile"),
    UNSUPPORTED("Modalità Ibrida LiDAR"),
    CHECKING("Verifica sensori...")
}

data class DeviceArCapabilities(
    val arCoreStatus: ArCoreSupportStatus = ArCoreSupportStatus.CHECKING,
    val depthApiSupported: Boolean = false,
    val rawDepthSupported: Boolean = false,
    val hasCamera: Boolean = false,
    val hasGyroscope: Boolean = false,
    val hasRotationVector: Boolean = false
) {
    val activePipelineLabel: String
        get() = when {
            arCoreStatus == ArCoreSupportStatus.READY && depthApiSupported -> "ARCore + Depth API"
            arCoreStatus == ArCoreSupportStatus.READY -> "ARCore Plane Tracking"
            hasCamera && hasGyroscope -> "CameraX + IMU + LiDAR Sim"
            else -> "Virtual LiDAR Studio"
        }
}

object ArHardwareProbe {

    fun inspect(context: Context): DeviceArCapabilities {
        val pm = context.packageManager
        val hasCamera = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasGyro = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val hasRotVec = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null

        val availability = runCatching {
            ArCoreApk.getInstance().checkAvailability(context)
        }.getOrNull()

        val status = when (availability) {
            ArCoreApk.Availability.SUPPORTED_INSTALLED -> ArCoreSupportStatus.READY
            ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD,
            ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> ArCoreSupportStatus.NEEDS_INSTALL
            else -> ArCoreSupportStatus.UNSUPPORTED
        }

        var depthSupported = false
        var rawDepthSupported = false
        if (status == ArCoreSupportStatus.READY) {
            runCatching {
                val testSession = Session(context)
                depthSupported = testSession.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
                rawDepthSupported = testSession.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)
                testSession.close()
            }
        }

        return DeviceArCapabilities(
            arCoreStatus = status,
            depthApiSupported = depthSupported,
            rawDepthSupported = rawDepthSupported,
            hasCamera = hasCamera,
            hasGyroscope = hasGyro,
            hasRotationVector = hasRotVec
        )
    }

    /**
     * Creates a fully tuned ARCore Session configured for architectural room scanning:
     * Horizontal + Vertical Plane detection, Depth API (when available), and HDR Light Estimation.
     */
    fun createConfiguredSession(context: Context): Session? {
        return runCatching {
            val session = Session(context)
            val config = Config(session).apply {
                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                lightEstimationMode = Config.LightEstimationMode.ENVIRONMENTAL_HDR
                focusMode = Config.FocusMode.AUTO
                updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                depthMode = when {
                    session.isDepthModeSupported(Config.DepthMode.AUTOMATIC) -> Config.DepthMode.AUTOMATIC
                    session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY) -> Config.DepthMode.RAW_DEPTH_ONLY
                    else -> Config.DepthMode.DISABLED
                }
            }
            session.configure(config)
            session
        }.getOrNull()
    }
}

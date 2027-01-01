package com.linkvibes.groma.ar

import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import kotlinx.coroutines.delay

enum class ArCoreSupportStatus(val labelIt: String) {
    READY("ARCore Attivo"),
    NEEDS_INSTALL("ARCore Installabile"),
    UNSUPPORTED("Disegno Manuale"),
    CHECKING("Verifica ARCore...")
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
            arCoreStatus == ArCoreSupportStatus.NEEDS_INSTALL -> "Disegno Manuale · ARCore installabile"
            arCoreStatus == ArCoreSupportStatus.CHECKING -> "Verifica supporto ARCore..."
            else -> "Disegno Manuale"
        }
}

object ArHardwareProbe {

    /**
     * Inspects device ARCore & sensor capabilities, properly polling when ARCore returns
     * UNKNOWN_CHECKING (as documented by Google) instead of misclassifying it as UNSUPPORTED.
     */
    suspend fun inspectAsync(context: Context, maxRetries: Int = 10, retryDelayMs: Long = 200L): DeviceArCapabilities {
        val pm = context.packageManager
        val hasCamera = pm.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
        val hasGyro = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE) != null
        val hasRotVec = sensorManager?.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR) != null

        var availability: ArCoreApk.Availability? = null
        for (attempt in 0 until maxRetries) {
            availability = runCatching {
                ArCoreApk.getInstance().checkAvailability(context)
            }.getOrNull()
            if (availability != ArCoreApk.Availability.UNKNOWN_CHECKING) break
            delay(retryDelayMs)
        }

        val status = mapAvailability(availability)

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

    internal fun mapAvailability(availability: ArCoreApk.Availability?): ArCoreSupportStatus = when (availability) {
        ArCoreApk.Availability.SUPPORTED_INSTALLED -> ArCoreSupportStatus.READY
        ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD,
        ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED -> ArCoreSupportStatus.NEEDS_INSTALL
        ArCoreApk.Availability.UNKNOWN_CHECKING -> ArCoreSupportStatus.CHECKING
        else -> ArCoreSupportStatus.UNSUPPORTED
    }

    /**
     * Creates a configured ARCore Session for real floor-plane room scanning:
     * Horizontal + Vertical Plane detection, Depth API (where supported), and Auto Focus.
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

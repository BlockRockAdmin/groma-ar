package com.linkvibes.groma.ar

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.hardware.Sensor
import android.hardware.SensorManager
import android.util.Log
import androidx.core.content.ContextCompat
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.Session
import com.google.ar.core.exceptions.CameraNotAvailableException
import com.google.ar.core.exceptions.UnavailableApkTooOldException
import com.google.ar.core.exceptions.UnavailableArcoreNotInstalledException
import com.google.ar.core.exceptions.UnavailableDeviceNotCompatibleException
import com.google.ar.core.exceptions.UnavailableSdkTooOldException
import com.google.ar.core.exceptions.UnavailableUserDeclinedInstallationException
import kotlinx.coroutines.delay

private const val TAG = "GromaAR"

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

sealed interface ArSessionCreationResult {
    data class Success(
        val session: Session,
        val depthApiSupported: Boolean,
        val rawDepthSupported: Boolean
    ) : ArSessionCreationResult

    data class Failure(
        val userMessageIt: String,
        val technicalDetail: String
    ) : ArSessionCreationResult
}

object ArHardwareProbe {

    /**
     * Inspects device ARCore & sensor capabilities without opening a throwaway ARCore Session.
     * Creating a temporary Session here (especially on ON_RESUME right after granting CAMERA
     * permission) can collide with ArCoreCameraView's active Session on real devices.
     * Depth capabilities are instead read directly once the real Session starts.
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
        Log.i(TAG, "ARCore availability=$availability -> status=$status")

        return DeviceArCapabilities(
            arCoreStatus = status,
            depthApiSupported = false,
            rawDepthSupported = false,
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
     * Creates a configured ARCore Session for real floor-plane room scanning with progressive
     * configuration fallback and explicit error diagnostics:
     * 1) Preferred config: Horizontal plane finding, Auto Focus, Depth API (when supported),
     *    no unused HDR light estimation.
     * 2) Safe fallback config: Horizontal plane finding + Depth DISABLED + default focus mode,
     *    so devices rejecting optional features still run ARCore reliably.
     */
    fun createConfiguredSession(context: Context): ArSessionCreationResult {
        val camGranted = ContextCompat.checkSelfPermission(
            context,
            Manifest.permission.CAMERA
        ) == PackageManager.PERMISSION_GRANTED
        if (!camGranted) {
            return ArSessionCreationResult.Failure(
                userMessageIt = "Permesso fotocamera non concesso per ARCore.",
                technicalDetail = "SecurityException: CAMERA permission missing"
            )
        }

        val session = try {
            Session(context)
        } catch (t: Throwable) {
            Log.e(TAG, "Failed to instantiate ARCore Session", t)
            return ArSessionCreationResult.Failure(
                userMessageIt = describeSessionErrorIt(t),
                technicalDetail = "${t.javaClass.simpleName}: ${t.message.orEmpty()}"
            )
        }

        val autoDepthSupported = runCatching {
            session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)
        }.getOrDefault(false)
        val rawDepthSupported = runCatching {
            session.isDepthModeSupported(Config.DepthMode.RAW_DEPTH_ONLY)
        }.getOrDefault(false)

        val preferredConfig = Config(session).apply {
            planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
            lightEstimationMode = Config.LightEstimationMode.DISABLED
            focusMode = Config.FocusMode.AUTO
            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            depthMode = when {
                autoDepthSupported -> Config.DepthMode.AUTOMATIC
                rawDepthSupported -> Config.DepthMode.RAW_DEPTH_ONLY
                else -> Config.DepthMode.DISABLED
            }
        }

        val preferredOk = runCatching {
            session.configure(preferredConfig)
            true
        }.onFailure { err ->
            Log.w(TAG, "Preferred ARCore config rejected (${err.javaClass.simpleName}: ${err.message}); retrying fallback", err)
        }.getOrDefault(false)

        if (preferredOk) {
            return ArSessionCreationResult.Success(
                session = session,
                depthApiSupported = autoDepthSupported,
                rawDepthSupported = rawDepthSupported
            )
        }

        // Progressive fallback 1: HORIZONTAL_AND_VERTICAL without optional Depth / AutoFocus
        val wallsFallbackConfig = Config(session).apply {
            planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
            lightEstimationMode = Config.LightEstimationMode.DISABLED
            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            depthMode = Config.DepthMode.DISABLED
        }
        val wallsFallbackOk = runCatching {
            session.configure(wallsFallbackConfig)
            true
        }.onFailure { err ->
            Log.w(TAG, "HORIZONTAL_AND_VERTICAL fallback rejected (${err.javaClass.simpleName}); retrying HORIZONTAL-only", err)
        }.getOrDefault(false)

        if (wallsFallbackOk) {
            return ArSessionCreationResult.Success(
                session = session,
                depthApiSupported = false,
                rawDepthSupported = false
            )
        }

        // Progressive fallback 2: minimal guaranteed HORIZONTAL-only ARCore config
        val minimalConfig = Config(session).apply {
            planeFindingMode = Config.PlaneFindingMode.HORIZONTAL
            lightEstimationMode = Config.LightEstimationMode.DISABLED
            updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
            depthMode = Config.DepthMode.DISABLED
        }

        return try {
            session.configure(minimalConfig)
            ArSessionCreationResult.Success(
                session = session,
                depthApiSupported = false,
                rawDepthSupported = false
            )
        } catch (t: Throwable) {
            Log.e(TAG, "Minimal ARCore config also failed", t)
            runCatching { session.close() }
            ArSessionCreationResult.Failure(
                userMessageIt = describeSessionErrorIt(t),
                technicalDetail = "${t.javaClass.simpleName}: ${t.message.orEmpty()}"
            )
        }
    }

    internal fun describeSessionErrorIt(t: Throwable): String = when (t) {
        is UnavailableArcoreNotInstalledException,
        is UnavailableUserDeclinedInstallationException ->
            "Google Play Services for AR non è installato."
        is UnavailableApkTooOldException ->
            "Aggiorna Google Play Services for AR dal Play Store."
        is UnavailableSdkTooOldException ->
            "Versione ARCore SDK non compatibile con questo dispositivo."
        is UnavailableDeviceNotCompatibleException ->
            "Dispositivo non compatibile con ARCore. Usa Disegno Manuale."
        is CameraNotAvailableException ->
            "Fotocamera occupata o non disponibile: chiudi altre app fotocamera."
        else -> {
            val detail = t.message?.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty()
            "Errore avvio ARCore (${t.javaClass.simpleName}$detail)"
        }
    }
}

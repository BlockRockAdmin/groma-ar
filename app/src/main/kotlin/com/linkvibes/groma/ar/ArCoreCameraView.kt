package com.linkvibes.groma.ar

import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.ar.core.Anchor
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Pose
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.linkvibes.groma.domain.geometry.PlanGuideAligner
import com.linkvibes.groma.domain.geometry.RoomGeometryEngine
import com.linkvibes.groma.domain.model.Opening
import com.linkvibes.groma.domain.model.Point2D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.acos
import kotlin.math.hypot

sealed interface ArAnchorCommand {
    data class PlaceAtCenter(val allowUnverifiedProjection: Boolean = false) : ArAnchorCommand
    data class PlaceAtExactPoint(
        val point: Point2D,
        val floorElevationY: Float? = null,
        val closeAfter: Boolean = false,
        val markFromPlan: Boolean = false
    ) : ArAnchorCommand
    data class TruncateAfter(val keepUpToIndex: Int) : ArAnchorCommand
    data class RealignAllAnchors(
        val cornerIndex: Int,
        val targetPoint: Point2D,
        val targetFloorY: Float
    ) : ArAnchorCommand
    data object UndoLast : ArAnchorCommand
    data object ClearAll : ArAnchorCommand
    data class ApplyAutoCorners(val corners: List<Point2D>, val closePerimeter: Boolean) : ArAnchorCommand
    data class MergeAutoCorners(
        val slots: List<MergedCornerSlot>,
        val remappedOpenings: List<Opening>,
        val closePerimeter: Boolean
    ) : ArAnchorCommand
}

/**
 * Thread-safe bridge allowing Compose/ViewModel UI actions to create, undo, or clear real
 * ARCore Anchors strictly on the OpenGL render thread where Session.update() executes.
 */
class ArSessionCommandBus {
    internal val queue = ConcurrentLinkedQueue<ArAnchorCommand>()

    fun requestPlaceCornerAnchor(allowUnverifiedProjection: Boolean = false) {
        queue.add(ArAnchorCommand.PlaceAtCenter(allowUnverifiedProjection = allowUnverifiedProjection))
    }

    fun requestPlaceExactAnchor(
        point: Point2D,
        floorElevationY: Float? = null,
        closeAfter: Boolean = false,
        markFromPlan: Boolean = false
    ) {
        queue.add(ArAnchorCommand.PlaceAtExactPoint(point, floorElevationY, closeAfter, markFromPlan))
    }

    fun requestTruncateAfter(keepUpToIndex: Int) {
        queue.add(ArAnchorCommand.TruncateAfter(keepUpToIndex))
    }

    fun requestRealignAllAnchors(cornerIndex: Int, targetPoint: Point2D, targetFloorY: Float) {
        queue.add(ArAnchorCommand.RealignAllAnchors(cornerIndex, targetPoint, targetFloorY))
    }

    fun requestUndoLastAnchor() {
        queue.add(ArAnchorCommand.UndoLast)
    }

    fun requestClearAnchors() {
        queue.add(ArAnchorCommand.ClearAll)
    }

    fun requestApplyAutoCorners(corners: List<Point2D>, closePerimeter: Boolean) {
        if (corners.isNotEmpty()) {
            queue.add(ArAnchorCommand.ApplyAutoCorners(corners, closePerimeter))
        }
    }

    fun requestMergeAutoCorners(
        slots: List<MergedCornerSlot>,
        remappedOpenings: List<Opening>,
        closePerimeter: Boolean
    ) {
        if (slots.isNotEmpty()) {
            queue.add(ArAnchorCommand.MergeAutoCorners(slots, remappedOpenings, closePerimeter))
        }
    }
}

private val sessionIdCounter = AtomicLong(1L)

/**
 * Full-screen live OpenGL ES ARCore Camera + Floor Plane Hit-Test + Anchor Tracking View.
 * - Every corner is pinned to a real ARCore Anchor created from hitTestArCore().
 * - Anchor poses are re-read every frame so ARCore drift corrections update room dimensions live.
 * - Closing/disposing the session notifies the ViewModel via [onSessionClosed] so coordinates from
 *   two separate ARCore sessions are never mixed.
 */
@Composable
fun ArCoreCameraView(
    commandBus: ArSessionCommandBus,
    isPerimeterClosed: Boolean,
    guideMode: GuideMode,
    isRealigning: Boolean,
    guidePlanCorners: List<Point2D>,
    fromPlanCornerIndices: Set<Int>,
    onSessionStarted: (Long, Boolean, Boolean) -> Unit,
    onSessionClosed: (Long) -> Unit,
    onFrameState: (ArCoreLiveFrameState) -> Unit,
    onAnchorCornerAdded: (Point2D, Float) -> Unit,
    onExactCornerAnchored: (Point2D, Float, Boolean, Boolean) -> Unit,
    onTruncatedAfterCorner: (Int) -> Unit,
    onAllAnchorsRealigned: (List<Point2D>, Float, Float) -> Unit,
    onAutoCornersApplied: (List<Point2D>, Float, Boolean) -> Unit,
    onAutoCornersMerged: (List<Point2D>, List<Opening>, Float, Boolean) -> Unit,
    onAnchorPlaceRejected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestIsClosed = rememberUpdatedState(isPerimeterClosed)
    val latestGuideMode = rememberUpdatedState(guideMode)
    val latestIsRealigning = rememberUpdatedState(isRealigning)
    val latestGuidePlanCorners = rememberUpdatedState(guidePlanCorners)
    val latestFromPlanCornerIndices = rememberUpdatedState(fromPlanCornerIndices)
    val latestOnStarted = rememberUpdatedState(onSessionStarted)
    val latestOnClosed = rememberUpdatedState(onSessionClosed)
    val latestOnFrame = rememberUpdatedState(onFrameState)
    val latestOnAdded = rememberUpdatedState(onAnchorCornerAdded)
    val latestOnExact = rememberUpdatedState(onExactCornerAnchored)
    val latestOnTruncated = rememberUpdatedState(onTruncatedAfterCorner)
    val latestOnRealigned = rememberUpdatedState(onAllAnchorsRealigned)
    val latestOnAutoApplied = rememberUpdatedState(onAutoCornersApplied)
    val latestOnAutoMerged = rememberUpdatedState(onAutoCornersMerged)
    val latestOnRejected = rememberUpdatedState(onAnchorPlaceRejected)

    val controller = remember(context, commandBus) {
        ArCoreGlController(
            context = context,
            commandBus = commandBus,
            isPerimeterClosedProvider = { latestIsClosed.value },
            guideModeProvider = { latestGuideMode.value },
            isRealigningProvider = { latestIsRealigning.value },
            guidePlanCornersProvider = { latestGuidePlanCorners.value },
            fromPlanCornerIndicesProvider = { latestFromPlanCornerIndices.value },
            onSessionStarted = { id, depth, rawDepth -> latestOnStarted.value(id, depth, rawDepth) },
            onSessionClosed = { latestOnClosed.value(it) },
            onFrameState = { latestOnFrame.value(it) },
            onAnchorCornerAdded = { pt, elevY -> latestOnAdded.value(pt, elevY) },
            onExactCornerAnchored = { pt, elevY, close, fromPlan -> latestOnExact.value(pt, elevY, close, fromPlan) },
            onTruncatedAfterCorner = { idx -> latestOnTruncated.value(idx) },
            onAllAnchorsRealigned = { pts, elevY, shiftM -> latestOnRealigned.value(pts, elevY, shiftM) },
            onAutoCornersApplied = { pts, elevY, closed -> latestOnAutoApplied.value(pts, elevY, closed) },
            onAutoCornersMerged = { pts, openings, elevY, closed -> latestOnAutoMerged.value(pts, openings, elevY, closed) },
            onAnchorPlaceRejected = { latestOnRejected.value(it) }
        )
    }

    val glSurfaceView = remember(context, controller) {
        GLSurfaceView(context).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(controller)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    DisposableEffect(lifecycleOwner, glSurfaceView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    controller.resumeSession()
                    glSurfaceView.onResume()
                }
                Lifecycle.Event.ON_PAUSE -> {
                    glSurfaceView.onPause()
                    controller.pauseSession()
                }
                Lifecycle.Event.ON_DESTROY -> {
                    controller.closeSession()
                }
                else -> Unit
            }
        }
        // addObserver automatically dispatches catch-up ON_RESUME if the lifecycle is already
        // RESUMED, so we must NOT call resumeSession() / glSurfaceView.onResume() a second time.
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glSurfaceView.onPause()
            controller.closeSession()
        }
    }

    AndroidView(
        factory = { glSurfaceView },
        modifier = modifier
    )
}

private class ArCoreGlController(
    private val context: Context,
    private val commandBus: ArSessionCommandBus,
    private val isPerimeterClosedProvider: () -> Boolean,
    private val guideModeProvider: () -> GuideMode,
    private val isRealigningProvider: () -> Boolean,
    private val guidePlanCornersProvider: () -> List<Point2D>,
    private val fromPlanCornerIndicesProvider: () -> Set<Int>,
    private val onSessionStarted: (Long, Boolean, Boolean) -> Unit,
    private val onSessionClosed: (Long) -> Unit,
    private val onFrameState: (ArCoreLiveFrameState) -> Unit,
    private val onAnchorCornerAdded: (Point2D, Float) -> Unit,
    private val onExactCornerAnchored: (Point2D, Float, Boolean, Boolean) -> Unit,
    private val onTruncatedAfterCorner: (Int) -> Unit,
    private val onAllAnchorsRealigned: (List<Point2D>, Float, Float) -> Unit,
    private val onAutoCornersApplied: (List<Point2D>, Float, Boolean) -> Unit,
    private val onAutoCornersMerged: (List<Point2D>, List<Opening>, Float, Boolean) -> Unit,
    private val onAnchorPlaceRejected: (String) -> Unit
) : GLSurfaceView.Renderer {

    private val sessionLock = Any()
    private var session: Session? = null
    private var activeSessionId: Long = 0L
    private var isResumed = false
    private var cameraTextureBound = false

    // Real ARCore Anchors owned by this session; poses update automatically every frame!
    private val cornerAnchors = mutableListOf<Anchor>()
    private var lastLockedFloorY: Float? = null
    private var lastKnownFloorY: Float? = null

    // Hardware gyroscope + persistent vertical wall memory (keyed by ARCore Plane equals/hashCode
    // and strictly guarded by sessionLock across GL thread updates and closeSession clears)
    private val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as? SensorManager
    private val gyroSensor = sensorManager?.getDefaultSensor(Sensor.TYPE_GYROSCOPE)
    private val gyroGuard = GyroMotionGuard()
    private val wallMemory = PersistentWallMemory<Plane>()
    @Volatile
    private var lastHardwareGyroMs = 0L
    private var lastPoseQuat: FloatArray? = null
    private var lastPoseTimeMs = 0L
    private var trackingPausedSinceMs = 0L

    private val gyroListener = object : SensorEventListener {
        override fun onSensorChanged(event: SensorEvent) {
            if (event.sensor.type != Sensor.TYPE_GYROSCOPE || event.values.size < 3) return
            val now = System.currentTimeMillis()
            lastHardwareGyroMs = now
            gyroGuard.onGyroSampleRadPerSec(event.values[0], event.values[1], event.values[2], now)
        }
        override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
    }

    private val backgroundRenderer = ArCoreBackgroundRenderer()
    private val mainHandler = Handler(Looper.getMainLooper())
    private var viewportWidth = 0
    private var viewportHeight = 0
    private var displayGeometryDirty = true
    private var lastUiDispatchMs = 0L

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val vpMatrix = FloatArray(16)
    private val worldVec = FloatArray(4)
    private val clipVec = FloatArray(4)
    private val clipVecA = FloatArray(4)
    private val clipVecB = FloatArray(4)

    fun resumeSession() {
        var startedInfo: Triple<Long, Boolean, Boolean>? = null
        synchronized(sessionLock) {
            if (isResumed && session != null) return
            if (session == null) {
                when (val created = ArHardwareProbe.createConfiguredSession(context)) {
                    is ArSessionCreationResult.Success -> {
                        session = created.session
                        cameraTextureBound = false
                        displayGeometryDirty = true
                        activeSessionId = sessionIdCounter.getAndIncrement()
                        startedInfo = Triple(activeSessionId, created.depthApiSupported, created.rawDepthSupported)
                    }
                    is ArSessionCreationResult.Failure -> {
                        Log.e("GromaAR", "ARCore session creation failed: ${created.technicalDetail}")
                        dispatchState(
                            ArCoreLiveFrameState(
                                isTracking = false,
                                sessionError = created.userMessageIt
                            )
                        )
                        return
                    }
                }
            }
            val s = session ?: return
            runCatching {
                s.resume()
                isResumed = true
            }.onFailure { err ->
                Log.e("GromaAR", "ARCore session.resume() failed", err)
                isResumed = false
                dispatchState(
                    ArCoreLiveFrameState(
                        sessionId = activeSessionId,
                        isTracking = false,
                        sessionError = ArHardwareProbe.describeSessionErrorIt(err)
                    )
                )
            }
        }
        if (isResumed && gyroSensor != null) {
            sensorManager?.registerListener(gyroListener, gyroSensor, SensorManager.SENSOR_DELAY_GAME)
        }
        startedInfo?.let { (id, depth, rawDepth) ->
            mainHandler.post { onSessionStarted(id, depth, rawDepth) }
        }
    }

    fun pauseSession() {
        sensorManager?.unregisterListener(gyroListener)
        synchronized(sessionLock) {
            isResumed = false
            runCatching { session?.pause() }
        }
    }

    fun closeSession() {
        sensorManager?.unregisterListener(gyroListener)
        var closedSessionId: Long? = null
        synchronized(sessionLock) {
            isResumed = false
            cameraTextureBound = false
            detachAllAnchorsLocked()
            lastKnownFloorY = null
            lastPoseQuat = null
            trackingPausedSinceMs = 0L
            gyroGuard.reset()
            wallMemory.clear()
            commandBus.queue.clear()
            if (session != null) {
                closedSessionId = activeSessionId
                runCatching { session?.pause() }
                runCatching { session?.close() }
                session = null
            }
        }
        closedSessionId?.let { id ->
            mainHandler.post { onSessionClosed(id) }
        }
    }

    private fun detachAllAnchorsLocked() {
        for (a in cornerAnchors) {
            runCatching { a.detach() }
        }
        cornerAnchors.clear()
        lastLockedFloorY = null
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.03f, 0.03f, 0.05f, 1.0f)
        backgroundRenderer.createOnGlThread()
        synchronized(sessionLock) {
            cameraTextureBound = false
        }
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewportWidth = width
        viewportHeight = height
        displayGeometryDirty = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)

        val frame: Frame
        val floorPlanes: List<Plane>
        val allVerticalPlanes: List<Plane>
        val currentSessionId: Long
        val activeSession: Session
        synchronized(sessionLock) {
            val s = session
            if (s == null || !isResumed) return
            if (!cameraTextureBound) {
                s.setCameraTextureName(backgroundRenderer.textureId)
                cameraTextureBound = true
            }
            if (displayGeometryDirty && viewportWidth > 0 && viewportHeight > 0) {
                s.setDisplayGeometry(currentDisplayRotation(), viewportWidth, viewportHeight)
                displayGeometryDirty = false
            }
            frame = runCatching { s.update() }.getOrElse { return }
            activeSession = s
            currentSessionId = activeSessionId
            val allSessionPlanes = s.getAllTrackables(Plane::class.java)
            floorPlanes = allSessionPlanes.filter { p ->
                p.trackingState == TrackingState.TRACKING &&
                    p.subsumedBy == null &&
                    p.type == Plane.Type.HORIZONTAL_UPWARD_FACING
            }
            allVerticalPlanes = allSessionPlanes.filter { it.type == Plane.Type.VERTICAL }
        }

        backgroundRenderer.draw(frame)

        val nowMs = System.currentTimeMillis()
        val camera = frame.camera
        val isTracking = camera.trackingState == TrackingState.TRACKING
        if (isTracking) {
            trackingPausedSinceMs = 0L
        } else if (trackingPausedSinceMs == 0L) {
            trackingPausedSinceMs = nowMs
        }

        // Cross-check motion stability using hardware gyroscope (or ARCore pose delta fallback)
        if (isTracking && nowMs - lastHardwareGyroMs > 250L) {
            val q = camera.pose.rotationQuaternion
            val prevQ = lastPoseQuat
            val dtSec = (nowMs - lastPoseTimeMs) / 1000f
            if (prevQ != null && dtSec in 0.008f..0.5f) {
                val dot = abs(prevQ[0] * q[0] + prevQ[1] * q[1] + prevQ[2] * q[2] + prevQ[3] * q[3]).coerceIn(0f, 1f)
                val deltaDeg = (2.0 * acos(dot.toDouble()) * 180.0 / PI).toFloat()
                gyroGuard.onAngularSpeedDegPerSec(deltaDeg / dtSec, nowMs)
            }
            lastPoseQuat = q.copyOf()
            lastPoseTimeMs = nowMs
        }
        val motion = gyroGuard.snapshot()

        // Determine reference floor elevation:
        // - If anchor #0 exists, track its continuously-updated ARCore Anchor Y (keeping lastLockedFloorY
        //   if anchor #0 briefly pauses while behind the user).
        // - Otherwise use the lowest tracked horizontal plane Y (persisted across brief smooth gaps).
        val lowestTrackedY = floorPlanes.minOfOrNull { it.centerPose.ty() }
        val (lockedFloorY, hasPlacedFirstCorner) = synchronized(sessionLock) {
            val firstAnchor = cornerAnchors.firstOrNull()
            if (firstAnchor == null) {
                lastLockedFloorY = null
                null to false
            } else {
                if (firstAnchor.trackingState == TrackingState.TRACKING) {
                    lastLockedFloorY = firstAnchor.pose.ty()
                }
                lastLockedFloorY to true
            }
        }
        val effectiveFloorY = lockedFloorY ?: lowestTrackedY ?: lastKnownFloorY
        if (lockedFloorY != null) {
            lastKnownFloorY = lockedFloorY
        } else if (lowestTrackedY != null) {
            lastKnownFloorY = lowestTrackedY
        }

        // Update persistent vertical wall memory keyed directly by ARCore Plane (equals/hashCode),
        // protected strictly by sessionLock, BEFORE FloorRayProjector so known walls block behind-wall hits.
        val trackedVerticalMap = HashMap<Plane, RawVerticalPlaneObservation>()
        val removedVerticalKeys = HashSet<Plane>()
        for (vp in allVerticalPlanes) {
            if (vp.trackingState == TrackingState.STOPPED || vp.subsumedBy != null) {
                removedVerticalKeys.add(vp)
            } else if (vp.trackingState == TrackingState.TRACKING) {
                extractVerticalPlaneObservation(vp)?.let { trackedVerticalMap[vp] = it }
            }
        }
        val persistedVerticals = synchronized(sessionLock) {
            wallMemory.update(
                trackedWalls = trackedVerticalMap,
                removedOrSubsumedKeys = removedVerticalKeys,
                allowUpdates = isTracking && motion.allowWallMapUpdates
            )
        }
        val autoDetection = ArAutoCornerDetector.detect(persistedVerticals, effectiveFloorY)

        val activeGuideMode = guideModeProvider()
        val isRealigning = isRealigningProvider()
        val isClosedNow = isPerimeterClosedProvider()
        val currentAnchorPts2D = synchronized(sessionLock) {
            cornerAnchors.map { Point2D(it.pose.tx(), it.pose.tz()) }
        }
        val activeGuideLine: GuideLine2D? = if (
            !isClosedNow &&
            !isRealigning &&
            activeGuideMode != GuideMode.FREE &&
            currentAnchorPts2D.size >= 2 &&
            lockedFloorY != null
        ) {
            Guide90Solver.computeGuideLine(currentAnchorPts2D, activeGuideMode)
        } else {
            null
        }

        // Point #1: When 90° / Dritto guide is active (from 3rd corner onward), compute the corner
        // strictly in plan (x, z) along the guide line — no visible floor needed and NEVER blocked
        // by «Il mirino punta sulla parete» so the user can aim at the visible corner above furniture!
        val guideRayResult: GuideRayResult = if (isTracking && activeGuideLine != null) {
            val camPose = camera.pose
            val zAxis = camPose.zAxis
            Guide90Solver.intersectAimWithGuide(
                camX = camPose.tx(),
                camZ = camPose.tz(),
                aimDirX = -zAxis[0],
                aimDirZ = -zAxis[2],
                guide = activeGuideLine
            )
        } else {
            GuideRayResult.Unavailable
        }
        val guideHitResult: RaycastHitResult? = if (guideRayResult is GuideRayResult.Hit && lockedFloorY != null) {
            RaycastHitResult(
                floorPoint = guideRayResult.cornerPoint,
                floorElevationY = lockedFloorY,
                distanceMeters = guideRayResult.cameraDistanceMeters,
                planeTypeLabel = "Guida ${activeGuideMode.labelIt}",
                isProjectedContinuity = false,
                requiresConfirmation = false
            )
        } else {
            null
        }
        val guideSignedLength: Float? = (guideRayResult as? GuideRayResult.Hit)?.signedLengthMeters
        val guideWarning: String? = when (guideRayResult) {
            is GuideRayResult.TooParallel -> guideRayResult.reasonIt
            is GuideRayResult.BehindCamera -> guideRayResult.reasonIt
            else -> null
        }

        val hitEval = if (isTracking && viewportWidth > 0 && viewportHeight > 0 && activeGuideLine == null) {
            ArCoreHitTester.hitTestArCore(
                frame = frame,
                screenX = viewportWidth * 0.5f,
                screenY = viewportHeight * 0.5f,
                // During realignment after a tracking drift, accept the live tracked floor height
                // so RealignAllAnchors can re-anchor every corner to the new floor elevation.
                lockedFloorY = if (isRealigning) null else lockedFloorY,
                lowestTrackedPlaneY = lowestTrackedY
            )
        } else {
            ArHitEvaluation.NoFloorHit
        }

        // FloorRayProjector only runs when NOT using the 90°/Dritto guide (i.e. Libero or Realign,
        // NEVER for corner #1, rejects walls before floor, and asks confirmation when no known wall).
        val projectionResult: FloorRayProjectionResult = if (
            activeGuideLine == null &&
            isTracking &&
            hitEval is ArHitEvaluation.NoFloorHit &&
            motion.allowOccludedFloorProjection &&
            hasPlacedFirstCorner &&
            lockedFloorY != null &&
            viewportWidth > 0 &&
            viewportHeight > 0
        ) {
            val camPose = camera.pose
            val zAxis = camPose.zAxis
            val nearestVertDist = ArCoreHitTester.nearestVerticalWallHitDistance(
                frame = frame,
                screenX = viewportWidth * 0.5f,
                screenY = viewportHeight * 0.5f
            )
            FloorRayProjector.projectCenterRayToFloor(
                camX = camPose.tx(),
                camY = camPose.ty(),
                camZ = camPose.tz(),
                forwardX = -zAxis[0],
                forwardY = -zAxis[1],
                forwardZ = -zAxis[2],
                lockedFloorY = lockedFloorY,
                hasPlacedFirstCorner = true,
                knownWalls = autoDetection.mergedWalls,
                nearestVerticalHitDistanceMeters = nearestVertDist
            )
        } else {
            FloorRayProjectionResult.Unavailable
        }
        val continuityFloorHit = (projectionResult as? FloorRayProjectionResult.Projected)?.hit
        val blockedObstacleCandidate = (projectionResult as? FloorRayProjectionResult.BlockedByWall)?.forcedFloorCandidate
        val wallBlockedWarning = (projectionResult as? FloorRayProjectionResult.BlockedByWall)?.reasonIt

        // Process pending UI Anchor commands strictly on the GL thread
        var commandProcessed = false
        while (true) {
            val cmd = commandBus.queue.poll() ?: break
            commandProcessed = true
            when (cmd) {
                ArAnchorCommand.ClearAll -> synchronized(sessionLock) {
                    detachAllAnchorsLocked()
                    wallMemory.clear()
                }
                ArAnchorCommand.UndoLast -> synchronized(sessionLock) {
                    if (cornerAnchors.isNotEmpty()) {
                        val removed = cornerAnchors.removeAt(cornerAnchors.lastIndex)
                        runCatching { removed.detach() }
                        if (cornerAnchors.isEmpty()) {
                            lastLockedFloorY = null
                        }
                    }
                }
                is ArAnchorCommand.TruncateAfter -> {
                    var ok = false
                    synchronized(sessionLock) {
                        if (cmd.keepUpToIndex in cornerAnchors.indices) {
                            while (cornerAnchors.size > cmd.keepUpToIndex + 1) {
                                val removed = cornerAnchors.removeAt(cornerAnchors.lastIndex)
                                runCatching { removed.detach() }
                            }
                            ok = true
                        }
                    }
                    if (ok) {
                        mainHandler.post { onTruncatedAfterCorner(cmd.keepUpToIndex) }
                    }
                }
                is ArAnchorCommand.RealignAllAnchors -> {
                    if (!isTracking) {
                        mainHandler.post {
                            onAnchorPlaceRejected("Tracciamento ARCore non attivo: riprova tra un attimo.")
                        }
                    } else {
                        val shiftedAnchors = mutableListOf<Anchor>()
                        val shiftedPoints = mutableListOf<Point2D>()
                        var shiftMeters = 0f
                        var failed = false
                        synchronized(sessionLock) {
                            if (session === activeSession && isResumed && cmd.cornerIndex in cornerAnchors.indices) {
                                val oldPoses = cornerAnchors.map { it.pose }
                                val refPose = oldPoses[cmd.cornerIndex]
                                val dx = cmd.targetPoint.x - refPose.tx()
                                val dz = cmd.targetPoint.y - refPose.tz()
                                shiftMeters = hypot(dx, dz)
                                for (p in oldPoses) {
                                    val anchor = runCatching {
                                        activeSession.createAnchor(
                                            Pose.makeTranslation(p.tx() + dx, cmd.targetFloorY, p.tz() + dz)
                                        )
                                    }.getOrNull()
                                    if (anchor == null) {
                                        failed = true
                                        break
                                    }
                                    shiftedAnchors.add(anchor)
                                    shiftedPoints.add(Point2D(anchor.pose.tx(), anchor.pose.tz()))
                                }
                                if (!failed && shiftedAnchors.size == oldPoses.size) {
                                    detachAllAnchorsLocked()
                                    cornerAnchors.addAll(shiftedAnchors)
                                    lastLockedFloorY = cmd.targetFloorY
                                } else {
                                    for (a in shiftedAnchors) runCatching { a.detach() }
                                }
                            } else {
                                failed = true
                            }
                        }
                        if (!failed && shiftedPoints.isNotEmpty()) {
                            mainHandler.post {
                                onAllAnchorsRealigned(shiftedPoints, cmd.targetFloorY, shiftMeters)
                            }
                        } else {
                            mainHandler.post {
                                onAnchorPlaceRejected("Impossibile riallineare gli ancoraggi in questo frame: riprova.")
                            }
                        }
                    }
                }
                is ArAnchorCommand.PlaceAtExactPoint -> {
                    val targetY = cmd.floorElevationY ?: lockedFloorY ?: effectiveFloorY
                    if (!isTracking || targetY == null) {
                        mainHandler.post {
                            onAnchorPlaceRejected("Tracciamento ARCore non attivo o pavimento non bloccato.")
                        }
                    } else {
                        val created = synchronized(sessionLock) {
                            if (session === activeSession && isResumed) {
                                runCatching {
                                    activeSession.createAnchor(
                                        Pose.makeTranslation(cmd.point.x, targetY, cmd.point.y)
                                    )
                                }.getOrNull()?.also { anchor ->
                                    cornerAnchors.add(anchor)
                                    if (cornerAnchors.size == 1) {
                                        lastLockedFloorY = anchor.pose.ty()
                                    }
                                }
                            } else {
                                null
                            }
                        }
                        if (created != null) {
                            val p = created.pose
                            val pt = Point2D(p.tx(), p.tz())
                            val y = p.ty()
                            mainHandler.post { onExactCornerAnchored(pt, y, cmd.closeAfter, cmd.markFromPlan) }
                        } else {
                            mainHandler.post {
                                onAnchorPlaceRejected("Impossibile fissare l'ancoraggio in questo frame: riprova.")
                            }
                        }
                    }
                }
                is ArAnchorCommand.PlaceAtCenter -> {
                    if (motion.state == MotionStabilityState.ABRUPT_JERK) {
                        mainHandler.post {
                            onAnchorPlaceRejected("Movimento brusco: rallenta un attimo per riallineare ARCore.")
                        }
                    } else if (activeGuideLine != null) {
                        when (guideRayResult) {
                            is GuideRayResult.Hit -> {
                                val targetY = lockedFloorY ?: effectiveFloorY
                                val created = if (targetY != null) {
                                    synchronized(sessionLock) {
                                        if (session === activeSession && isResumed) {
                                            runCatching {
                                                activeSession.createAnchor(
                                                    Pose.makeTranslation(
                                                        guideRayResult.cornerPoint.x,
                                                        targetY,
                                                        guideRayResult.cornerPoint.y
                                                    )
                                                )
                                            }.getOrNull()?.also { cornerAnchors.add(it) }
                                        } else {
                                            null
                                        }
                                    }
                                } else {
                                    null
                                }
                                if (created != null) {
                                    val p = created.pose
                                    mainHandler.post { onAnchorCornerAdded(Point2D(p.tx(), p.tz()), p.ty()) }
                                } else {
                                    mainHandler.post {
                                        onAnchorPlaceRejected("Impossibile ancorare il punto sulla guida: riprova.")
                                    }
                                }
                            }
                            is GuideRayResult.TooParallel -> {
                                mainHandler.post { onAnchorPlaceRejected(guideRayResult.reasonIt) }
                            }
                            is GuideRayResult.BehindCamera -> {
                                mainHandler.post { onAnchorPlaceRejected(guideRayResult.reasonIt) }
                            }
                            GuideRayResult.Unavailable -> {
                                mainHandler.post {
                                    onAnchorPlaceRejected("Inquadra lo spigolo lungo la guida 90°.")
                                }
                            }
                        }
                    } else {
                        when (hitEval) {
                            is ArHitEvaluation.FloorHit -> {
                                val created = runCatching { hitEval.match.hitResult.createAnchor() }.getOrNull()
                                if (created != null) {
                                    val pose = created.pose
                                    synchronized(sessionLock) {
                                        cornerAnchors.add(created)
                                        if (cornerAnchors.size == 1) {
                                            lastLockedFloorY = pose.ty()
                                        }
                                    }
                                    val pt = Point2D(pose.tx(), pose.tz())
                                    val y = pose.ty()
                                    mainHandler.post { onAnchorCornerAdded(pt, y) }
                                } else {
                                    mainHandler.post {
                                        onAnchorPlaceRejected("Impossibile creare l'Anchor ARCore in questo punto.")
                                    }
                                }
                            }
                            is ArHitEvaluation.RejectedElevation -> {
                                mainHandler.post { onAnchorPlaceRejected(hitEval.reasonIt) }
                            }
                            ArHitEvaluation.NoFloorHit -> {
                                when (projectionResult) {
                                    is FloorRayProjectionResult.BlockedByWall -> {
                                        mainHandler.post { onAnchorPlaceRejected(projectionResult.reasonIt) }
                                    }
                                    is FloorRayProjectionResult.Projected -> {
                                        if (projectionResult.requiresUserConfirmation && !cmd.allowUnverifiedProjection) {
                                            mainHandler.post {
                                                onAnchorPlaceRejected(
                                                    "Nessuna parete nota in questa direzione: conferma prima di fissare l'angolo stimato."
                                                )
                                            }
                                        } else {
                                            val projected = projectionResult.hit
                                            val created = synchronized(sessionLock) {
                                                if (session === activeSession && isResumed && cornerAnchors.isNotEmpty()) {
                                                    runCatching {
                                                        activeSession.createAnchor(
                                                            Pose.makeTranslation(
                                                                projected.floorPoint.x,
                                                                projected.floorElevationY,
                                                                projected.floorPoint.y
                                                            )
                                                        )
                                                    }.getOrNull()?.also { anchor ->
                                                        cornerAnchors.add(anchor)
                                                    }
                                                } else {
                                                    null
                                                }
                                            }
                                            if (created != null) {
                                                val pose = created.pose
                                                val pt = Point2D(pose.tx(), pose.tz())
                                                val y = pose.ty()
                                                mainHandler.post { onAnchorCornerAdded(pt, y) }
                                            } else {
                                                mainHandler.post {
                                                    onAnchorPlaceRejected("Impossibile ancorare il punto su continuità pavimento: riprova.")
                                                }
                                            }
                                        }
                                    }
                                    FloorRayProjectionResult.Unavailable -> {
                                        mainHandler.post {
                                            onAnchorPlaceRejected("Pavimento non ancora agganciato: punta il mirino a terra.")
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                is ArAnchorCommand.ApplyAutoCorners -> {
                    val targetFloorY = effectiveFloorY
                    if (!isTracking || targetFloorY == null) {
                        mainHandler.post {
                            onAnchorPlaceRejected("Inquadra prima il pavimento per fissare la quota degli angoli rilevati.")
                        }
                    } else {
                        val newAnchors = mutableListOf<Anchor>()
                        val anchoredPoints = mutableListOf<Point2D>()
                        synchronized(sessionLock) {
                            if (session === activeSession && isResumed) {
                                for (pt in cmd.corners) {
                                    val anchor = runCatching {
                                        activeSession.createAnchor(Pose.makeTranslation(pt.x, targetFloorY, pt.y))
                                    }.getOrNull()
                                    if (anchor != null) {
                                        newAnchors.add(anchor)
                                        val p = anchor.pose
                                        anchoredPoints.add(Point2D(p.tx(), p.tz()))
                                    }
                                }
                                if (newAnchors.isNotEmpty()) {
                                    detachAllAnchorsLocked()
                                    cornerAnchors.addAll(newAnchors)
                                    lastLockedFloorY = targetFloorY
                                }
                            }
                        }
                        if (anchoredPoints.isNotEmpty()) {
                            mainHandler.post {
                                onAutoCornersApplied(anchoredPoints, targetFloorY, cmd.closePerimeter)
                            }
                        } else {
                            mainHandler.post {
                                onAnchorPlaceRejected("Impossibile ancorare gli angoli rilevati in questo frame: riprova.")
                            }
                        }
                    }
                }
                is ArAnchorCommand.MergeAutoCorners -> {
                    val targetFloorY = effectiveFloorY
                    if (!isTracking || targetFloorY == null) {
                        mainHandler.post {
                            onAnchorPlaceRejected("Inquadra prima il pavimento per fissare la quota degli angoli rilevati.")
                        }
                    } else {
                        val reorderedAnchors = mutableListOf<Anchor>()
                        val reorderedPoints = mutableListOf<Point2D>()
                        val newlyCreatedAnchors = mutableListOf<Anchor>()
                        var failed = false
                        synchronized(sessionLock) {
                            if (session === activeSession && isResumed) {
                                for (slot in cmd.slots) {
                                    when (slot) {
                                        is MergedCornerSlot.ExistingManual -> {
                                            val existing = cornerAnchors.getOrNull(slot.manualIndex)
                                            if (existing != null) {
                                                reorderedAnchors.add(existing)
                                                val p = existing.pose
                                                reorderedPoints.add(Point2D(p.tx(), p.tz()))
                                            } else {
                                                val fallback = runCatching {
                                                    activeSession.createAnchor(
                                                        Pose.makeTranslation(slot.point.x, targetFloorY, slot.point.y)
                                                    )
                                                }.getOrNull()
                                                if (fallback == null) {
                                                    failed = true
                                                    break
                                                }
                                                newlyCreatedAnchors.add(fallback)
                                                reorderedAnchors.add(fallback)
                                                val p = fallback.pose
                                                reorderedPoints.add(Point2D(p.tx(), p.tz()))
                                            }
                                        }
                                        is MergedCornerSlot.NewAuto -> {
                                            val created = runCatching {
                                                activeSession.createAnchor(
                                                    Pose.makeTranslation(slot.point.x, targetFloorY, slot.point.y)
                                                )
                                            }.getOrNull()
                                            if (created == null) {
                                                failed = true
                                                break
                                            }
                                            newlyCreatedAnchors.add(created)
                                            reorderedAnchors.add(created)
                                            val p = created.pose
                                            reorderedPoints.add(Point2D(p.tx(), p.tz()))
                                        }
                                    }
                                }
                                if (!failed && reorderedAnchors.size == cmd.slots.size) {
                                    val keptSet = reorderedAnchors.toSet()
                                    for (old in cornerAnchors) {
                                        if (old !in keptSet) runCatching { old.detach() }
                                    }
                                    cornerAnchors.clear()
                                    cornerAnchors.addAll(reorderedAnchors)
                                    if (lastLockedFloorY == null) {
                                        lastLockedFloorY = targetFloorY
                                    }
                                } else {
                                    for (a in newlyCreatedAnchors) runCatching { a.detach() }
                                }
                            } else {
                                failed = true
                            }
                        }
                        if (!failed && reorderedPoints.size == cmd.slots.size) {
                            mainHandler.post {
                                onAutoCornersMerged(
                                    reorderedPoints,
                                    cmd.remappedOpenings,
                                    targetFloorY,
                                    cmd.closePerimeter
                                )
                            }
                        } else {
                            mainHandler.post {
                                onAnchorPlaceRejected("Impossibile unire gli angoli in questo frame: riprova.")
                            }
                        }
                    }
                }
            }
        }

        if (!commandProcessed && nowMs - lastUiDispatchMs < 60L) return
        lastUiDispatchMs = nowMs

        val directFloorHit = (hitEval as? ArHitEvaluation.FloorHit)?.match?.measurement
        val effectiveHit = guideHitResult ?: directFloorHit ?: continuityFloorHit
        val elevationWarning = (hitEval as? ArHitEvaluation.RejectedElevation)?.reasonIt
        val depthSamples = if (isTracking) ArCoreHitTester.readRealDepthSamples(frame) else 0

        val pauseElapsedMs = if (trackingPausedSinceMs > 0L) nowMs - trackingPausedSinceMs else 0L
        val bridgingPause = !isTracking && gyroGuard.canBridgeBriefTrackingPause(pauseElapsedMs)

        val hint = when {
            motion.guidanceIt != null -> motion.guidanceIt
            guideWarning != null -> guideWarning
            elevationWarning != null -> elevationWarning
            wallBlockedWarning != null -> wallBlockedWarning
            bridgingPause -> "Continuità giroscopio — muoviti piano verso una parete o il pavimento"
            guideHitResult != null -> "Guida ${activeGuideMode.labelIt} · mira lo spigolo sopra i mobili"
            autoDetection.isClosedLoop && autoDetection.corners.size >= 3 ->
                "${autoDetection.corners.size} angoli rilevati dalle pareti — tocca Conferma o fissa a mano"
            autoDetection.corners.isNotEmpty() ->
                "${autoDetection.corners.size} angoli auto rilevati (${autoDetection.mergedWalls.size} pareti) — gira nella stanza"
            effectiveHit?.isProjectedContinuity == true && effectiveHit.requiresConfirmation ->
                "Stima pavimento senza parete nota — richiesta conferma"
            effectiveHit?.isProjectedContinuity == true ->
                "Continuità pavimento davanti alla parete — puoi fissare l'angolo"
            effectiveHit != null -> "Pavimento agganciato — inquadra le pareti o fissa l'angolo"
            isTracking -> "Muovi lentamente inquadrando pavimento e pareti"
            else -> ArCoreHitTester.trackingFailureHintIt(camera.trackingFailureReason)
        }

        val canProject = isTracking && viewportWidth > 0 && viewportHeight > 0
        if (canProject) {
            frame.camera.getViewMatrix(viewMatrix, 0)
            frame.camera.getProjectionMatrix(projMatrix, 0, 0.1f, 50f)
            Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
        }

        // Read continuously updated 3D Anchor poses from ARCore (drift-corrected every frame!)
        val updatedAnchorCorners = mutableListOf<Point2D>()
        val projectedCorners = mutableListOf<ProjectedCorner2D>()
        val projectedPinnedSegments = mutableListOf<ProjectedSegment2D>()
        val projectedGuide90Rays = mutableListOf<ProjectedSegment2D>()
        var projectedGuideTarget: ProjectedCorner2D? = null
        var projectedGuideVerticalEdge: ProjectedSegment2D? = null
        synchronized(sessionLock) {
            if (cornerAnchors.isNotEmpty()) {
                val anchorPoses = cornerAnchors.map { it.pose }
                anchorPoses.forEachIndexed { idx, p ->
                    updatedAnchorCorners.add(Point2D(p.tx(), p.tz()))
                    if (canProject) {
                        projectPointToScreen(p.tx(), p.ty(), p.tz())
                            ?.let { projectedCorners.add(it.copy(cornerIndex = idx)) }
                    }
                }
                val closed = isPerimeterClosedProvider()
                if (canProject && anchorPoses.size >= 2) {
                    val segCount = if (closed) anchorPoses.size else anchorPoses.size - 1
                    for (i in 0 until segCount) {
                        val a = anchorPoses[i]
                        val b = anchorPoses[(i + 1) % anchorPoses.size]
                        projectSegmentToScreen(a.tx(), a.ty(), a.tz(), b.tx(), b.ty(), b.tz())
                            ?.let { projectedPinnedSegments.add(it) }
                    }

                    // Project the active guide line (90° or Dritto) on the locked floor plane,
                    // plus a 2.2 m vertical plumb laser line rising from the live guide target corner
                    // so the user aligns it directly against the visible wall edge above furniture!
                    if (!closed && activeGuideLine != null && lockedFloorY != null) {
                        val raySpan = 6.5f
                        projectSegmentToScreen(
                            activeGuideLine.origin.x - activeGuideLine.dirX * raySpan,
                            lockedFloorY,
                            activeGuideLine.origin.y - activeGuideLine.dirZ * raySpan,
                            activeGuideLine.origin.x + activeGuideLine.dirX * raySpan,
                            lockedFloorY,
                            activeGuideLine.origin.y + activeGuideLine.dirZ * raySpan
                        )?.let { projectedGuide90Rays.add(it) }

                        if (guideRayResult is GuideRayResult.Hit) {
                            val pt = guideRayResult.cornerPoint
                            projectedGuideTarget = projectPointToScreen(pt.x, lockedFloorY, pt.y)
                            projectedGuideVerticalEdge = projectSegmentToScreen(
                                pt.x, lockedFloorY, pt.y,
                                pt.x, lockedFloorY + 2.20f, pt.y
                            )
                        }
                    }
                }
            }
        }

        // Tappa B: Least-squares rigid SE(2) plan-guide alignment using live-updated ARCore anchors.
        // Works identically in 90°, Dritto, AND Libero. Strictly visual/advisory: never alters hits or anchors.
        val guidePlanCorners = guidePlanCornersProvider()
        val fromPlanIndices = fromPlanCornerIndicesProvider()
        val planAlignment = if (guidePlanCorners.size >= 3 && updatedAnchorCorners.size >= 2) {
            PlanGuideAligner.alignPlanToAnchors(
                orderedPlanCorners = guidePlanCorners,
                liveAnchors = updatedAnchorCorners,
                fromPlanCornerIndices = fromPlanIndices
            )
        } else {
            null
        }
        val alignedPlanCorners = planAlignment?.alignedPlanCorners.orEmpty()
        val planClosedNow = isPerimeterClosedProvider()
        val nextExpectedPlanCorner = if (!planClosedNow) planAlignment?.nextExpectedCorner else null
        val nextExpectedPlanCornerIndex = if (!planClosedNow) planAlignment?.nextCornerIndex else null
        val projectedPlanGuideSegments = mutableListOf<ProjectedSegment2D>()
        var projectedNextPlanCorner: ProjectedCorner2D? = null
        var projectedNextPlanVerticalBeacon: ProjectedSegment2D? = null
        val planFloorY = lockedFloorY ?: effectiveFloorY
        if (canProject && planFloorY != null && alignedPlanCorners.size >= 3) {
            for (i in alignedPlanCorners.indices) {
                val a = alignedPlanCorners[i]
                val b = alignedPlanCorners[(i + 1) % alignedPlanCorners.size]
                projectSegmentToScreen(
                    a.x, planFloorY, a.y,
                    b.x, planFloorY, b.y
                )?.let { projectedPlanGuideSegments.add(it) }
            }
            if (nextExpectedPlanCorner != null && nextExpectedPlanCornerIndex != null) {
                projectedNextPlanCorner = projectPointToScreen(
                    nextExpectedPlanCorner.x, planFloorY, nextExpectedPlanCorner.y
                )?.copy(cornerIndex = nextExpectedPlanCornerIndex)
                projectedNextPlanVerticalBeacon = projectSegmentToScreen(
                    nextExpectedPlanCorner.x, planFloorY, nextExpectedPlanCorner.y,
                    nextExpectedPlanCorner.x, planFloorY + 1.50f, nextExpectedPlanCorner.y
                )
            }
        }

        // Project real auto-detected wall baselines & wall-wall corners onto the floor plane
        val projectedAutoWalls = mutableListOf<ProjectedSegment2D>()
        val projectedAutoCorners = mutableListOf<ProjectedCorner2D>()
        if (canProject && effectiveFloorY != null) {
            for (wall in autoDetection.mergedWalls) {
                projectSegmentToScreen(
                    wall.start.x, effectiveFloorY, wall.start.y,
                    wall.end.x, effectiveFloorY, wall.end.y
                )?.let { projectedAutoWalls.add(it) }
            }
            for (corner in autoDetection.corners) {
                projectPointToScreen(corner.x, effectiveFloorY, corner.y)
                    ?.let { projectedAutoCorners.add(it) }
            }
        }

        dispatchState(
            ArCoreLiveFrameState(
                sessionId = currentSessionId,
                isTracking = isTracking,
                trackingHintIt = hint,
                floorPlanesDetected = floorPlanes.size,
                detectedWallsCount = autoDetection.mergedWalls.size,
                floorHit = effectiveHit,
                blockedObstacleCandidate = blockedObstacleCandidate,
                elevationWarningIt = elevationWarning,
                wallBlockedWarningIt = wallBlockedWarning,
                guideHit = guideHitResult,
                guideSignedLengthMeters = guideSignedLength,
                guideWarningIt = guideWarning,
                motionStability = motion.state,
                motionGuidanceIt = motion.guidanceIt,
                realDepthSamples = depthSamples,
                liveAnchorCorners = updatedAnchorCorners,
                projectedCorners = projectedCorners,
                projectedPinnedSegments = projectedPinnedSegments,
                projectedGuide90Rays = projectedGuide90Rays,
                projectedGuideVerticalEdge = projectedGuideVerticalEdge,
                projectedGuideTarget = projectedGuideTarget,
                autoDetectedCorners = autoDetection.corners,
                autoLoopClosed = autoDetection.isClosedLoop,
                projectedAutoWalls = projectedAutoWalls,
                projectedAutoCorners = projectedAutoCorners,
                alignedPlanCorners = alignedPlanCorners,
                projectedPlanGuideSegments = projectedPlanGuideSegments,
                projectedNextPlanCorner = projectedNextPlanCorner,
                projectedNextPlanVerticalBeacon = projectedNextPlanVerticalBeacon,
                nextExpectedPlanCorner = nextExpectedPlanCorner,
                nextExpectedPlanCornerIndex = nextExpectedPlanCornerIndex,
                sessionError = null
            )
        )
    }

    private fun extractVerticalPlaneObservation(plane: Plane): RawVerticalPlaneObservation? {
        val pose = plane.centerPose
        val yAxis = pose.yAxis
        val horizNormLen = hypot(yAxis[0], yAxis[2])
        if (horizNormLen < 0.85f) return null
        val nx = yAxis[0] / horizNormLen
        val nz = yAxis[2] / horizNormLen
        val tx = -nz
        val tz = nx

        var minY = Float.POSITIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        var minS = Float.POSITIVE_INFINITY
        var maxS = Float.NEGATIVE_INFINITY

        val poly = plane.polygon
        val localPt = FloatArray(3)
        val worldPt = FloatArray(3)
        if (poly.remaining() >= 6) {
            val dup = poly.duplicate()
            while (dup.remaining() >= 2) {
                localPt[0] = dup.get()
                localPt[1] = 0f
                localPt[2] = dup.get()
                pose.transformPoint(localPt, 0, worldPt, 0)
                if (worldPt[1] < minY) minY = worldPt[1]
                if (worldPt[1] > maxY) maxY = worldPt[1]
                val s = worldPt[0] * tx + worldPt[2] * tz
                if (s < minS) minS = s
                if (s > maxS) maxS = s
            }
        } else {
            val hx = plane.extentX * 0.5f
            val hz = plane.extentZ * 0.5f
            val cornersLocal = arrayOf(
                floatArrayOf(-hx, 0f, -hz),
                floatArrayOf(hx, 0f, -hz),
                floatArrayOf(hx, 0f, hz),
                floatArrayOf(-hx, 0f, hz)
            )
            for (c in cornersLocal) {
                pose.transformPoint(c, 0, worldPt, 0)
                if (worldPt[1] < minY) minY = worldPt[1]
                if (worldPt[1] > maxY) maxY = worldPt[1]
                val s = worldPt[0] * tx + worldPt[2] * tz
                if (s < minS) minS = s
                if (s > maxS) maxS = s
            }
        }

        if (!minY.isFinite() || !minS.isFinite()) return null
        val d = pose.tx() * nx + pose.tz() * nz
        val start = Point2D(d * nx + minS * tx, d * nz + minS * tz)
        val end = Point2D(d * nx + maxS * tx, d * nz + maxS * tz)
        return RawVerticalPlaneObservation(
            start = start,
            end = end,
            normalX = nx,
            normalZ = nz,
            minY = minY,
            maxY = maxY,
            widthMeters = (maxS - minS).coerceAtLeast(0f),
            heightMeters = (maxY - minY).coerceAtLeast(0f)
        )
    }

    private fun projectPointToScreen(wx: Float, wy: Float, wz: Float): ProjectedCorner2D? {
        worldVec[0] = wx
        worldVec[1] = wy
        worldVec[2] = wz
        worldVec[3] = 1f
        Matrix.multiplyMV(clipVec, 0, vpMatrix, 0, worldVec, 0)
        val w = clipVec[3]
        if (w <= 0.08f) return null
        val sx = ((clipVec[0] / w) + 1f) * 0.5f * viewportWidth
        val sy = (1f - (clipVec[1] / w)) * 0.5f * viewportHeight
        return ProjectedCorner2D(sx, sy)
    }

    /**
     * Projects a 3D world segment onto the screen with near-plane clip-space clipping (w >= 0.08),
     * preventing lines from jumping across the viewport when one corner lies behind the camera.
     */
    private fun projectSegmentToScreen(
        ax: Float, ay: Float, az: Float,
        bx: Float, by: Float, bz: Float
    ): ProjectedSegment2D? {
        worldVec[0] = ax; worldVec[1] = ay; worldVec[2] = az; worldVec[3] = 1f
        Matrix.multiplyMV(clipVecA, 0, vpMatrix, 0, worldVec, 0)
        worldVec[0] = bx; worldVec[1] = by; worldVec[2] = bz; worldVec[3] = 1f
        Matrix.multiplyMV(clipVecB, 0, vpMatrix, 0, worldVec, 0)

        val nearW = 0.08f
        var axc = clipVecA[0]; var ayc = clipVecA[1]; var aw = clipVecA[3]
        var bxc = clipVecB[0]; var byc = clipVecB[1]; var bw = clipVecB[3]

        if (aw < nearW && bw < nearW) return null
        if (aw < nearW) {
            val t = (nearW - aw) / (bw - aw)
            axc += t * (bxc - axc)
            ayc += t * (byc - ayc)
            aw = nearW
        } else if (bw < nearW) {
            val t = (nearW - bw) / (aw - bw)
            bxc += t * (axc - bxc)
            byc += t * (ayc - byc)
            bw = nearW
        }

        val sx0 = ((axc / aw) + 1f) * 0.5f * viewportWidth
        val sy0 = (1f - (ayc / aw)) * 0.5f * viewportHeight
        val sx1 = ((bxc / bw) + 1f) * 0.5f * viewportWidth
        val sy1 = (1f - (byc / bw)) * 0.5f * viewportHeight
        return ProjectedSegment2D(sx0, sy0, sx1, sy1)
    }

    @Suppress("DEPRECATION")
    private fun currentDisplayRotation(): Int {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            runCatching { context.display.rotation }.getOrDefault(Surface.ROTATION_0)
        } else {
            val wm = context.getSystemService(Context.WINDOW_SERVICE) as? WindowManager
            wm?.defaultDisplay?.rotation ?: Surface.ROTATION_0
        }
    }

    private fun dispatchState(state: ArCoreLiveFrameState) {
        mainHandler.post { onFrameState(state) }
    }
}

private class ArCoreBackgroundRenderer {

    var textureId: Int = -1
        private set

    private var program = 0
    private var positionAttrib = 0
    private var texCoordAttrib = 0
    private var hasTransformedTexCoords = false

    private val quadCoords: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(-1f, -1f, +1f, -1f, -1f, +1f, +1f, +1f))
            position(0)
        }

    private val quadTexCoords: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
            position(0)
        }

    private val transformedTexCoords: FloatBuffer = ByteBuffer.allocateDirect(8 * 4)
        .order(ByteOrder.nativeOrder())
        .asFloatBuffer()
        .apply {
            put(floatArrayOf(0f, 1f, 1f, 1f, 0f, 0f, 1f, 0f))
            position(0)
        }

    fun createOnGlThread() {
        hasTransformedTexCoords = false
        val textures = IntArray(1)
        GLES20.glGenTextures(1, textures, 0)
        textureId = textures[0]
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_S, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_WRAP_T, GLES20.GL_CLAMP_TO_EDGE)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)

        val vs = compileShader(GLES20.GL_VERTEX_SHADER, VERTEX_SHADER)
        val fs = compileShader(GLES20.GL_FRAGMENT_SHADER, FRAGMENT_SHADER)
        program = GLES20.glCreateProgram().also {
            GLES20.glAttachShader(it, vs)
            GLES20.glAttachShader(it, fs)
            GLES20.glLinkProgram(it)
        }
        positionAttrib = GLES20.glGetAttribLocation(program, "a_Position")
        texCoordAttrib = GLES20.glGetAttribLocation(program, "a_TexCoord")
    }

    fun draw(frame: Frame) {
        if (!hasTransformedTexCoords || frame.hasDisplayGeometryChanged()) {
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                quadCoords,
                Coordinates2d.TEXTURE_NORMALIZED,
                transformedTexCoords
            )
            transformedTexCoords.position(0)
            hasTransformedTexCoords = true
        }
        if (frame.timestamp == 0L) return

        GLES20.glDisable(GLES20.GL_DEPTH_TEST)
        GLES20.glDepthMask(false)

        GLES20.glUseProgram(program)
        GLES20.glActiveTexture(GLES20.GL_TEXTURE0)
        GLES20.glBindTexture(GLES11Ext.GL_TEXTURE_EXTERNAL_OES, textureId)

        quadCoords.position(0)
        GLES20.glVertexAttribPointer(positionAttrib, 2, GLES20.GL_FLOAT, false, 0, quadCoords)
        GLES20.glEnableVertexAttribArray(positionAttrib)

        transformedTexCoords.position(0)
        GLES20.glVertexAttribPointer(texCoordAttrib, 2, GLES20.GL_FLOAT, false, 0, transformedTexCoords)
        GLES20.glEnableVertexAttribArray(texCoordAttrib)

        GLES20.glDrawArrays(GLES20.GL_TRIANGLE_STRIP, 0, 4)

        GLES20.glDisableVertexAttribArray(positionAttrib)
        GLES20.glDisableVertexAttribArray(texCoordAttrib)
        GLES20.glDepthMask(true)
        GLES20.glEnable(GLES20.GL_DEPTH_TEST)
    }

    private fun compileShader(type: Int, src: String): Int {
        val shader = GLES20.glCreateShader(type)
        GLES20.glShaderSource(shader, src)
        GLES20.glCompileShader(shader)
        return shader
    }

    companion object {
        private const val VERTEX_SHADER = """
            attribute vec4 a_Position;
            attribute vec2 a_TexCoord;
            varying vec2 v_TexCoord;
            void main() {
                gl_Position = a_Position;
                v_TexCoord = a_TexCoord;
            }
        """

        private const val FRAGMENT_SHADER = """
            #extension GL_OES_EGL_image_external : require
            precision mediump float;
            varying vec2 v_TexCoord;
            uniform samplerExternalOES u_Texture;
            void main() {
                gl_FragColor = texture2D(u_Texture, v_TexCoord);
            }
        """
    }
}

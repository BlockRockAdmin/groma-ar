package com.linkvibes.groma.ar

import android.content.Context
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
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.linkvibes.groma.domain.model.Point2D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicLong
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

enum class ArAnchorCommand {
    PLACE_AT_CENTER,
    UNDO_LAST,
    CLEAR_ALL
}

/**
 * Thread-safe bridge allowing Compose/ViewModel UI actions to create, undo, or clear real
 * ARCore Anchors strictly on the OpenGL render thread where Session.update() executes.
 */
class ArSessionCommandBus {
    internal val queue = ConcurrentLinkedQueue<ArAnchorCommand>()

    fun requestPlaceCornerAnchor() {
        queue.add(ArAnchorCommand.PLACE_AT_CENTER)
    }

    fun requestUndoLastAnchor() {
        queue.add(ArAnchorCommand.UNDO_LAST)
    }

    fun requestClearAnchors() {
        queue.add(ArAnchorCommand.CLEAR_ALL)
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
    onSessionStarted: (Long, Boolean, Boolean) -> Unit,
    onSessionClosed: (Long) -> Unit,
    onFrameState: (ArCoreLiveFrameState) -> Unit,
    onAnchorCornerAdded: (Point2D, Float) -> Unit,
    onAnchorPlaceRejected: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnStarted = rememberUpdatedState(onSessionStarted)
    val latestOnClosed = rememberUpdatedState(onSessionClosed)
    val latestOnFrame = rememberUpdatedState(onFrameState)
    val latestOnAdded = rememberUpdatedState(onAnchorCornerAdded)
    val latestOnRejected = rememberUpdatedState(onAnchorPlaceRejected)

    val controller = remember(context, commandBus) {
        ArCoreGlController(
            context = context,
            commandBus = commandBus,
            onSessionStarted = { id, depth, rawDepth -> latestOnStarted.value(id, depth, rawDepth) },
            onSessionClosed = { latestOnClosed.value(it) },
            onFrameState = { latestOnFrame.value(it) },
            onAnchorCornerAdded = { pt, elevY -> latestOnAdded.value(pt, elevY) },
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
    private val onSessionStarted: (Long, Boolean, Boolean) -> Unit,
    private val onSessionClosed: (Long) -> Unit,
    private val onFrameState: (ArCoreLiveFrameState) -> Unit,
    private val onAnchorCornerAdded: (Point2D, Float) -> Unit,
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
        startedInfo?.let { (id, depth, rawDepth) ->
            mainHandler.post { onSessionStarted(id, depth, rawDepth) }
        }
    }

    fun pauseSession() {
        synchronized(sessionLock) {
            isResumed = false
            runCatching { session?.pause() }
        }
    }

    fun closeSession() {
        var closedSessionId: Long? = null
        synchronized(sessionLock) {
            isResumed = false
            cameraTextureBound = false
            detachAllAnchorsLocked()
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
        val currentSessionId: Long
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
            currentSessionId = activeSessionId
            floorPlanes = s.getAllTrackables(Plane::class.java).filter { p ->
                p.trackingState == TrackingState.TRACKING &&
                    p.subsumedBy == null &&
                    p.type == Plane.Type.HORIZONTAL_UPWARD_FACING
            }
        }

        backgroundRenderer.draw(frame)

        val camera = frame.camera
        val isTracking = camera.trackingState == TrackingState.TRACKING

        // Determine reference floor elevation:
        // - If anchor #0 exists, track its continuously-updated ARCore Anchor Y (keeping lastLockedFloorY
        //   if anchor #0 briefly pauses while behind the user).
        // - Otherwise use the lowest tracked horizontal plane Y so tables/beds are rejected.
        val lowestTrackedY = floorPlanes.minOfOrNull { it.centerPose.ty() }
        val lockedFloorY = synchronized(sessionLock) {
            val firstAnchor = cornerAnchors.firstOrNull()
            if (firstAnchor == null) {
                lastLockedFloorY = null
                null
            } else {
                if (firstAnchor.trackingState == TrackingState.TRACKING) {
                    lastLockedFloorY = firstAnchor.pose.ty()
                }
                lastLockedFloorY
            }
        }

        val hitEval = if (isTracking && viewportWidth > 0 && viewportHeight > 0) {
            ArCoreHitTester.hitTestArCore(
                frame = frame,
                screenX = viewportWidth * 0.5f,
                screenY = viewportHeight * 0.5f,
                lockedFloorY = lockedFloorY,
                lowestTrackedPlaneY = lowestTrackedY
            )
        } else {
            ArHitEvaluation.NoFloorHit
        }

        // Process pending UI Anchor commands strictly on the GL thread
        var commandProcessed = false
        while (true) {
            val cmd = commandBus.queue.poll() ?: break
            commandProcessed = true
            when (cmd) {
                ArAnchorCommand.CLEAR_ALL -> synchronized(sessionLock) { detachAllAnchorsLocked() }
                ArAnchorCommand.UNDO_LAST -> synchronized(sessionLock) {
                    if (cornerAnchors.isNotEmpty()) {
                        val removed = cornerAnchors.removeAt(cornerAnchors.lastIndex)
                        runCatching { removed.detach() }
                        if (cornerAnchors.isEmpty()) {
                            lastLockedFloorY = null
                        }
                    }
                }
                ArAnchorCommand.PLACE_AT_CENTER -> {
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
                            mainHandler.post {
                                onAnchorPlaceRejected("Pavimento non ancora agganciato: punta il mirino a terra.")
                            }
                        }
                    }
                }
            }
        }

        val now = System.currentTimeMillis()
        if (!commandProcessed && now - lastUiDispatchMs < 60L) return
        lastUiDispatchMs = now

        val floorHit = (hitEval as? ArHitEvaluation.FloorHit)?.match?.measurement
        val elevationWarning = (hitEval as? ArHitEvaluation.RejectedElevation)?.reasonIt
        val depthSamples = if (isTracking) ArCoreHitTester.readRealDepthSamples(frame) else 0

        val hint = when {
            elevationWarning != null -> elevationWarning
            floorHit != null -> "Pavimento agganciato — tocca per fissare l'angolo"
            isTracking -> "Punta il mirino sul pavimento per rilevare l'angolo"
            else -> ArCoreHitTester.trackingFailureHintIt(camera.trackingFailureReason)
        }

        // Read continuously updated 3D Anchor poses from ARCore (drift-corrected every frame!)
        val updatedAnchorCorners = mutableListOf<Point2D>()
        val projectedCorners = mutableListOf<ProjectedCorner2D>()
        synchronized(sessionLock) {
            if (cornerAnchors.isNotEmpty()) {
                val canProject = isTracking && viewportWidth > 0 && viewportHeight > 0
                if (canProject) {
                    frame.camera.getViewMatrix(viewMatrix, 0)
                    frame.camera.getProjectionMatrix(projMatrix, 0, 0.1f, 50f)
                    Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
                }
                for (anchor in cornerAnchors) {
                    val p = anchor.pose
                    updatedAnchorCorners.add(Point2D(p.tx(), p.tz()))
                    if (canProject) {
                        worldVec[0] = p.tx()
                        worldVec[1] = p.ty()
                        worldVec[2] = p.tz()
                        worldVec[3] = 1f
                        Matrix.multiplyMV(clipVec, 0, vpMatrix, 0, worldVec, 0)
                        val w = clipVec[3]
                        if (w > 0.05f) {
                            val sx = ((clipVec[0] / w) + 1f) * 0.5f * viewportWidth
                            val sy = (1f - (clipVec[1] / w)) * 0.5f * viewportHeight
                            projectedCorners.add(ProjectedCorner2D(sx, sy))
                        }
                    }
                }
            }
        }

        dispatchState(
            ArCoreLiveFrameState(
                sessionId = currentSessionId,
                isTracking = isTracking,
                trackingHintIt = hint,
                floorPlanesDetected = floorPlanes.size,
                floorHit = floorHit,
                elevationWarningIt = elevationWarning,
                realDepthSamples = depthSamples,
                liveAnchorCorners = updatedAnchorCorners,
                projectedCorners = projectedCorners,
                sessionError = null
            )
        )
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

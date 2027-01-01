package com.linkvibes.groma.ar

import android.content.Context
import android.opengl.GLES11Ext
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.os.Build
import android.os.Handler
import android.os.Looper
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
import com.google.ar.core.Coordinates2d
import com.google.ar.core.Frame
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import com.linkvibes.groma.domain.model.Point2D
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.util.concurrent.atomic.AtomicReference
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * Full-screen live OpenGL ES ARCore Camera + Floor Plane Hit-Test View.
 * Wires ArHardwareProbe.createConfiguredSession() and ArCoreHitTester.hitTestArCore()
 * directly to the live camera frame stream.
 */
@Composable
fun ArCoreCameraView(
    placedCorners: List<Point2D>,
    floorElevationY: Float,
    onFrameState: (ArCoreLiveFrameState) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCallback = rememberUpdatedState(onFrameState)

    val cornersRef = remember { AtomicReference<List<Point2D>>(emptyList()) }
    cornersRef.set(placedCorners)
    val floorYRef = remember { AtomicReference(0f) }
    floorYRef.set(floorElevationY)

    val controller = remember(context) {
        ArCoreGlController(
            context = context,
            cornersRef = cornersRef,
            floorYRef = floorYRef,
            onFrameState = { state -> latestCallback.value(state) }
        )
    }

    val glSurfaceView = remember(context) {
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
        lifecycleOwner.lifecycle.addObserver(observer)
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
            controller.resumeSession()
            glSurfaceView.onResume()
        }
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
    private val cornersRef: AtomicReference<List<Point2D>>,
    private val floorYRef: AtomicReference<Float>,
    private val onFrameState: (ArCoreLiveFrameState) -> Unit
) : GLSurfaceView.Renderer {

    private val sessionLock = Any()
    private var session: Session? = null
    private var isResumed = false
    private var cameraTextureBound = false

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
        synchronized(sessionLock) {
            if (session == null) {
                session = ArHardwareProbe.createConfiguredSession(context)
                cameraTextureBound = false
                displayGeometryDirty = true
            }
            val s = session
            if (s == null) {
                dispatchState(
                    ArCoreLiveFrameState(
                        isTracking = false,
                        sessionError = "Impossibile avviare la sessione ARCore su questo dispositivo."
                    )
                )
                return
            }
            runCatching {
                s.resume()
                isResumed = true
            }.onFailure { err ->
                isResumed = false
                dispatchState(
                    ArCoreLiveFrameState(
                        isTracking = false,
                        sessionError = err.message ?: "Errore avvio fotocamera ARCore."
                    )
                )
            }
        }
    }

    fun pauseSession() {
        synchronized(sessionLock) {
            isResumed = false
            runCatching { session?.pause() }
        }
    }

    fun closeSession() {
        synchronized(sessionLock) {
            isResumed = false
            cameraTextureBound = false
            runCatching { session?.pause() }
            runCatching { session?.close() }
            session = null
        }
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
        val floorPlanes: Int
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
            floorPlanes = s.getAllTrackables(Plane::class.java).count { p ->
                p.trackingState == TrackingState.TRACKING &&
                    p.subsumedBy == null &&
                    p.type == Plane.Type.HORIZONTAL_UPWARD_FACING
            }
        }

        // Render live ARCore camera feed onto OpenGL viewport
        backgroundRenderer.draw(frame)

        // Throttle Compose HUD telemetry to ~16 Hz for crisp responsiveness without UI jitter
        val now = System.currentTimeMillis()
        if (now - lastUiDispatchMs < 60L) return
        lastUiDispatchMs = now

        val camera = frame.camera
        val isTracking = camera.trackingState == TrackingState.TRACKING
        val hit = if (isTracking && viewportWidth > 0 && viewportHeight > 0) {
            ArCoreHitTester.hitTestArCore(frame, viewportWidth * 0.5f, viewportHeight * 0.5f)
        } else {
            null
        }
        val depthSamples = if (isTracking) ArCoreHitTester.readRealDepthSamples(frame) else 0
        val hint = if (hit != null) {
            "Pavimento agganciato — tocca per fissare l'angolo"
        } else if (isTracking) {
            "Punta il mirino sul pavimento per rilevare l'angolo"
        } else {
            ArCoreHitTester.trackingFailureHintIt(camera.trackingFailureReason)
        }

        val projected = if (isTracking && viewportWidth > 0 && viewportHeight > 0) {
            projectWorldCornersToScreen(frame, cornersRef.get(), floorYRef.get())
        } else {
            emptyList()
        }

        dispatchState(
            ArCoreLiveFrameState(
                isTracking = isTracking,
                trackingHintIt = hint,
                floorPlanesDetected = floorPlanes,
                floorHit = hit,
                realDepthSamples = depthSamples,
                projectedCorners = projected,
                sessionError = null
            )
        )
    }

    private fun projectWorldCornersToScreen(
        frame: Frame,
        corners: List<Point2D>,
        floorY: Float
    ): List<ProjectedCorner2D> {
        if (corners.isEmpty()) return emptyList()
        frame.camera.getViewMatrix(viewMatrix, 0)
        frame.camera.getProjectionMatrix(projMatrix, 0, 0.1f, 50f)
        Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)

        val result = ArrayList<ProjectedCorner2D>(corners.size)
        for (c in corners) {
            worldVec[0] = c.x
            worldVec[1] = floorY
            worldVec[2] = c.y
            worldVec[3] = 1f
            Matrix.multiplyMV(clipVec, 0, vpMatrix, 0, worldVec, 0)
            val w = clipVec[3]
            if (w > 0.05f) {
                val ndcX = clipVec[0] / w
                val ndcY = clipVec[1] / w
                val sx = (ndcX + 1f) * 0.5f * viewportWidth
                val sy = (1f - ndcY) * 0.5f * viewportHeight
                result.add(ProjectedCorner2D(sx, sy))
            }
        }
        return result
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

    fun createOnGlThread() {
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
        if (frame.hasDisplayGeometryChanged()) {
            frame.transformCoordinates2d(
                Coordinates2d.OPENGL_NORMALIZED_DEVICE_COORDINATES,
                quadCoords,
                Coordinates2d.TEXTURE_NORMALIZED,
                transformedTexCoords
            )
            transformedTexCoords.position(0)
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

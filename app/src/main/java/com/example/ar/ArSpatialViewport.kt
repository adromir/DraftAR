package com.example.ar

import android.app.Activity
import android.content.Context
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.opengl.Matrix
import android.util.Log
import android.view.Surface
import android.view.WindowManager
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.domain.Point2D
import com.example.util.findActivity
import com.google.ar.core.ArCoreApk
import com.google.ar.core.Config
import com.google.ar.core.DepthPoint
import com.google.ar.core.InstantPlacementPoint
import com.google.ar.core.Plane
import com.google.ar.core.Session
import com.google.ar.core.TrackingState
import kotlinx.coroutines.delay
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.cos
import kotlin.math.sin
import kotlin.math.tan

enum class SpatialEngineMode {
    CHECKING,
    ARCORE_ACTIVE,
    CAMERA_IMU_FALLBACK
}

data class Point3D(
    val x: Double,
    val y: Double,
    val z: Double
) {
    fun toPlanPoint2D(): Point2D = Point2D(x = x, y = z)
}

data class ProjectedCorner(
    val index: Int,
    val screenX: Float,
    val screenY: Float,
    val worldPoint: Point3D
)

data class ArTrackingSnapshot(
    val mode: SpatialEngineMode = SpatialEngineMode.CHECKING,
    val statusText: String = "Initializing ARCore...",
    val isTracking: Boolean = false,
    val hasSurfaceLock: Boolean = false,
    val planeCount: Int = 0,
    val reticleWorldPoint: Point3D? = null,
    val floorElevationY: Double = 0.0,
    val projectedCorners: List<ProjectedCorner> = emptyList(),
    val viewProjMatrix: List<Float> = emptyList(),
    val viewportWidth: Int = 0,
    val viewportHeight: Int = 0,
    val floorPlaneSelection: FloorPlaneSelection = FloorPlaneSelection()
)

/**
 * Spatial Camera Viewport that activates native ARCore 6DoF plane tracking and depth raycasting
 * on ARCore-supported phones, and automatically falls back to CameraX + IMU Sensor Triangulation
 * on devices/emulators without ARCore services.
 */
@Composable
fun ArSpatialViewport(
    placedCorners3D: List<Point3D>,
    onSnapshotUpdate: (ArTrackingSnapshot) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestCorners by rememberUpdatedState(placedCorners3D)
    val latestCallback by rememberUpdatedState(onSnapshotUpdate)

    var engineMode by remember { mutableStateOf(SpatialEngineMode.CHECKING) }

    // Check ARCore availability asynchronously without blocking UI
    LaunchedEffect(Unit) {
        val availability = runCatching {
            var avail = ArCoreApk.getInstance().checkAvailability(context)
            var retries = 0
            while (avail.isTransient && retries < 6) {
                delay(200)
                avail = ArCoreApk.getInstance().checkAvailability(context)
                retries++
            }
            avail
        }.getOrNull()

        val canUseArCore = availability != null &&
            (availability == ArCoreApk.Availability.SUPPORTED_INSTALLED ||
                availability == ArCoreApk.Availability.SUPPORTED_APK_TOO_OLD ||
                availability == ArCoreApk.Availability.SUPPORTED_NOT_INSTALLED)

        if (canUseArCore) {
            val activity = context.findActivity()
            val installStatus = runCatching {
                if (activity != null) {
                    ArCoreApk.getInstance().requestInstall(activity, false)
                } else {
                    ArCoreApk.InstallStatus.INSTALLED
                }
            }.getOrNull()

            if (installStatus == ArCoreApk.InstallStatus.INSTALLED) {
                engineMode = SpatialEngineMode.ARCORE_ACTIVE
            } else {
                engineMode = SpatialEngineMode.CAMERA_IMU_FALLBACK
            }
        } else {
            engineMode = SpatialEngineMode.CAMERA_IMU_FALLBACK
        }
    }

    when (engineMode) {
        SpatialEngineMode.CHECKING -> {
            Box(modifier = modifier.fillMaxSize())
        }
        SpatialEngineMode.ARCORE_ACTIVE -> {
            ArCoreGlSurfaceHost(
                placedCornersProvider = { latestCorners },
                onSnapshot = { latestCallback(it) },
                onFallbackRequired = { engineMode = SpatialEngineMode.CAMERA_IMU_FALLBACK },
                modifier = modifier
            )
        }
        SpatialEngineMode.CAMERA_IMU_FALLBACK -> {
            CameraImuFallbackViewport(
                placedCorners3D = placedCorners3D,
                onSnapshot = { latestCallback(it) },
                modifier = modifier
            )
        }
    }
}

@Composable
private fun ArCoreGlSurfaceHost(
    placedCornersProvider: () -> List<Point3D>,
    onSnapshot: (ArTrackingSnapshot) -> Unit,
    onFallbackRequired: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val sessionHolder = remember { mutableStateOf<Session?>(null) }

    val renderer = remember {
        ArCoreSessionRenderer(
            context = context,
            sessionProvider = { sessionHolder.value },
            cornersProvider = placedCornersProvider,
            onSnapshot = onSnapshot
        )
    }

    val glSurfaceView = remember {
        GLSurfaceView(context).apply {
            preserveEGLContextOnPause = true
            setEGLContextClientVersion(2)
            setEGLConfigChooser(8, 8, 8, 8, 16, 0)
            setRenderer(renderer)
            renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> {
                    try {
                        if (sessionHolder.value == null) {
                            val session = Session(context)
                            val config = Config(session).apply {
                                planeFindingMode = Config.PlaneFindingMode.HORIZONTAL_AND_VERTICAL
                                focusMode = Config.FocusMode.AUTO
                                updateMode = Config.UpdateMode.LATEST_CAMERA_IMAGE
                                instantPlacementMode = Config.InstantPlacementMode.LOCAL_Y_UP
                                if (session.isDepthModeSupported(Config.DepthMode.AUTOMATIC)) {
                                    depthMode = Config.DepthMode.AUTOMATIC
                                }
                            }
                            session.configure(config)
                            sessionHolder.value = session
                        }
                        sessionHolder.value?.resume()
                        glSurfaceView.onResume()
                    } catch (e: Exception) {
                        Log.w("DraftAR", "ARCore session failed to start, switching to Camera+IMU fallback", e)
                        sessionHolder.value?.close()
                        sessionHolder.value = null
                        onFallbackRequired()
                    }
                }
                Lifecycle.Event.ON_PAUSE -> {
                    glSurfaceView.onPause()
                    runCatching { sessionHolder.value?.pause() }
                }
                Lifecycle.Event.ON_DESTROY -> {
                    runCatching { sessionHolder.value?.close() }
                    sessionHolder.value = null
                }
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            glSurfaceView.onPause()
            runCatching {
                sessionHolder.value?.pause()
                sessionHolder.value?.close()
            }
            sessionHolder.value = null
        }
    }

    AndroidView(
        factory = { glSurfaceView },
        modifier = modifier.fillMaxSize()
    )
}

private class ArCoreSessionRenderer(
    private val context: Context,
    private val sessionProvider: () -> Session?,
    private val cornersProvider: () -> List<Point3D>,
    private val onSnapshot: (ArTrackingSnapshot) -> Unit
) : GLSurfaceView.Renderer {

    private val backgroundRenderer = ArBackgroundRenderer()
    private var viewportWidth = 0
    private var viewportHeight = 0
    private var viewportChanged = false
    private var lastFloorY = 0.0

    private val viewMatrix = FloatArray(16)
    private val projMatrix = FloatArray(16)
    private val viewProjMatrix = FloatArray(16)

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        GLES20.glClearColor(0.05f, 0.07f, 0.12f, 1.0f)
        backgroundRenderer.createOnGlThread()
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        GLES20.glViewport(0, 0, width, height)
        viewportWidth = width
        viewportHeight = height
        viewportChanged = true
    }

    override fun onDrawFrame(gl: GL10?) {
        GLES20.glClear(GLES20.GL_COLOR_BUFFER_BIT or GLES20.GL_DEPTH_BUFFER_BIT)
        val session = sessionProvider() ?: return

        try {
            if (viewportChanged && viewportWidth > 0 && viewportHeight > 0) {
                @Suppress("DEPRECATION")
                val wm = context.getSystemService(Context.WINDOW_SERVICE) as WindowManager
                val rotation = wm.defaultDisplay?.rotation ?: Surface.ROTATION_0
                session.setDisplayGeometry(rotation, viewportWidth, viewportHeight)
                viewportChanged = false
            }

            session.setCameraTextureName(backgroundRenderer.cameraTextureId)
            val frame = session.update()
            backgroundRenderer.draw(frame)

            val camera = frame.camera
            val isTracking = camera.trackingState == TrackingState.TRACKING
            val allPlanes = session.getAllTrackables(Plane::class.java)
            val trackingPlanes = allPlanes.count { it.trackingState == TrackingState.TRACKING }

            if (!isTracking) {
                onSnapshot(
                    ArTrackingSnapshot(
                        mode = SpatialEngineMode.ARCORE_ACTIVE,
                        statusText = "Move phone slowly to map floor & walls...",
                        isTracking = false,
                        hasSurfaceLock = false,
                        planeCount = trackingPlanes,
                        viewportWidth = viewportWidth,
                        viewportHeight = viewportHeight,
                        floorPlaneSelection = FloorPlaneSelection(alignmentState = FloorAlignmentState.SEARCHING)
                    )
                )
                return
            }

            camera.getViewMatrix(viewMatrix, 0)
            camera.getProjectionMatrix(projMatrix, 0, 0.05f, 100.0f)
            Matrix.multiplyMM(viewProjMatrix, 0, projMatrix, 0, viewMatrix, 0)

            val cx = viewportWidth * 0.5f
            val cy = viewportHeight * 0.5f

            // Primary hit-test against detected planes or depth points
            val hits = frame.hitTest(cx, cy)
            val bestHit = hits.firstOrNull { hit ->
                val trackable = hit.trackable
                (trackable is Plane && trackable.isPoseInPolygon(hit.hitPose)) || trackable is DepthPoint
            } ?: frame.hitTestInstantPlacement(cx, cy, 2.0f).firstOrNull { it.trackable is InstantPlacementPoint }

            val hitPlane = bestHit?.trackable as? Plane
            val reticlePt = bestHit?.hitPose?.let { pose ->
                val pt = Point3D(pose.tx().toDouble(), pose.ty().toDouble(), pose.tz().toDouble())
                if (hitPlane != null && hitPlane.type == Plane.Type.HORIZONTAL_UPWARD_FACING) {
                    lastFloorY = pt.y
                }
                pt
            }

            val cameraTiltDown = PlaneSelector.computeCameraTiltDownDegrees(viewMatrix)
            val floorSelection = PlaneSelector.selectFromArCore(
                planes = allPlanes,
                cameraPositionY = camera.pose.ty().toDouble(),
                hitPlane = hitPlane,
                reticleWorldPoint = reticlePt,
                cameraTiltDownDegrees = cameraTiltDown,
                viewProjMatrix = viewProjMatrix,
                viewportWidth = viewportWidth,
                viewportHeight = viewportHeight
            )
            floorSelection.floorElevationY?.let { lastFloorY = it }

            val projected = cornersProvider().mapIndexedNotNull { idx, pt ->
                ArBackgroundRenderer.projectWorldToScreen(
                    pt.x.toFloat(),
                    pt.y.toFloat(),
                    pt.z.toFloat(),
                    viewProjMatrix,
                    viewportWidth,
                    viewportHeight
                )?.let { (sx, sy) ->
                    ProjectedCorner(idx, sx, sy, pt)
                }
            }

            val status = when {
                floorSelection.alignmentState == FloorAlignmentState.ALIGNED_READY ->
                    "ARCore Floor Lock • ${floorSelection.floorPlanes.size} floor plane${if (floorSelection.floorPlanes.size == 1) "" else "s"}"
                bestHit?.trackable is Plane -> "ARCore Surface Lock • $trackingPlanes plane${if (trackingPlanes == 1) "" else "s"}"
                bestHit?.trackable is DepthPoint -> "ARCore Depth Lock • $trackingPlanes planes"
                bestHit != null -> "ARCore Instant Placement • Scan floor"
                else -> "Aim crosshair at floor or wall corner"
            }

            onSnapshot(
                ArTrackingSnapshot(
                    mode = SpatialEngineMode.ARCORE_ACTIVE,
                    statusText = status,
                    isTracking = true,
                    hasSurfaceLock = bestHit != null,
                    planeCount = trackingPlanes,
                    reticleWorldPoint = reticlePt,
                    floorElevationY = lastFloorY,
                    projectedCorners = projected,
                    viewProjMatrix = viewProjMatrix.toList(),
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                    floorPlaneSelection = floorSelection
                )
            )
        } catch (e: Exception) {
            Log.w("DraftAR", "ARCore frame error: ${e.message}")
        }
    }
}

/**
 * Live CameraX + Android IMU Rotation Vector floor-plane raycaster for devices/emulators
 * without Google Play Services for AR. Supports both real gyroscope aiming and direct
 * touch-drag crosshair steering on stationary emulators.
 */
@Composable
private fun CameraImuFallbackViewport(
    placedCorners3D: List<Point3D>,
    onSnapshot: (ArTrackingSnapshot) -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val latestOnSnapshot by rememberUpdatedState(onSnapshot)
    val latestCorners by rememberUpdatedState(placedCorners3D)

    // Calibrated handheld camera height above floor (meters)
    val cameraHeightM = 1.45
    var yawRad by remember { mutableFloatStateOf(0f) }
    var pitchRad by remember { mutableFloatStateOf(0.58f) } // ~33 deg downward look
    var manualOffsetX by remember { mutableFloatStateOf(0f) }
    var manualOffsetZ by remember { mutableFloatStateOf(0f) }
    var sensorActive by remember { mutableStateOf(false) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }

    // Subscribe to real Android Rotation Vector IMU sensor
    DisposableEffect(context) {
        val sensorManager = context.getSystemService(Context.SENSOR_SERVICE) as SensorManager
        val rotationSensor = sensorManager.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR)
            ?: sensorManager.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR)
        val rotMatrix = FloatArray(9)
        val orientation = FloatArray(3)

        val listener = object : SensorEventListener {
            override fun onSensorChanged(event: SensorEvent) {
                SensorManager.getRotationMatrixFromVector(rotMatrix, event.values)
                SensorManager.getOrientation(rotMatrix, orientation)
                yawRad = orientation[0]
                // Convert device pitch to downward look angle from horizontal
                val downward = (-orientation[1]).coerceIn(0.18f, 1.38f)
                pitchRad = downward
                sensorActive = true
            }

            override fun onAccuracyChanged(sensor: Sensor?, accuracy: Int) = Unit
        }

        if (rotationSensor != null) {
            sensorManager.registerListener(listener, rotationSensor, SensorManager.SENSOR_DELAY_UI)
        }
        onDispose {
            sensorManager.unregisterListener(listener)
        }
    }

    // Continuous 20Hz floor-raycast & 3D perspective camera projection
    LaunchedEffect(Unit) {
        val viewMatrix = FloatArray(16)
        val projMatrix = FloatArray(16)
        val vpMatrix = FloatArray(16)
        while (true) {
            val groundDist = (cameraHeightM / tan(pitchRad.toDouble().coerceIn(0.18, 1.38))).coerceIn(0.4, 14.0)
            val wx = sin(yawRad.toDouble()) * groundDist + manualOffsetX.toDouble()
            val wz = -cos(yawRad.toDouble()) * groundDist + manualOffsetZ.toDouble()
            val reticle = Point3D(x = wx, y = 0.0, z = wz)

            val vw = viewportSize.width
            val vh = viewportSize.height
            val projected: List<ProjectedCorner>
            val vpList: List<Float>

            if (vw > 0 && vh > 0) {
                Matrix.setLookAtM(
                    viewMatrix, 0,
                    manualOffsetX, cameraHeightM.toFloat(), manualOffsetZ,
                    wx.toFloat(), 0f, wz.toFloat(),
                    0f, 1f, 0f
                )
                val aspect = vw.toFloat() / vh.toFloat().coerceAtLeast(1f)
                Matrix.perspectiveM(projMatrix, 0, 58f, aspect, 0.05f, 100f)
                Matrix.multiplyMM(vpMatrix, 0, projMatrix, 0, viewMatrix, 0)
                vpList = vpMatrix.toList()
                projected = latestCorners.mapIndexedNotNull { idx, pt ->
                    ArBackgroundRenderer.projectWorldToScreen(
                        pt.x.toFloat(),
                        pt.y.toFloat(),
                        pt.z.toFloat(),
                        vpMatrix,
                        vw,
                        vh
                    )?.let { (sx, sy) ->
                        ProjectedCorner(idx, sx, sy, pt)
                    }
                }
            } else {
                projected = emptyList()
                vpList = emptyList()
            }

            val floorSelection = if (vw > 0 && vh > 0) {
                val fallbackFloorCandidate = PlaneCandidate(
                    id = "imu_calibrated_floor",
                    kind = TrackedPlaneKind.HORIZONTAL_UPWARD_FACING,
                    isTracking = true,
                    isSubsumed = false,
                    centerWorld = Point3D(reticle.x, 0.0, reticle.z),
                    extentX = 3.6f,
                    extentZ = 3.6f,
                    worldPolygon = emptyList(),
                    yawRadians = 0f,
                    isReticleHit = true
                )
                PlaneSelector.select(
                    candidates = listOf(fallbackFloorCandidate),
                    cameraPositionY = cameraHeightM,
                    reticleWorldPoint = reticle,
                    cameraTiltDownDegrees = Math.toDegrees(pitchRad.toDouble()).toFloat(),
                    viewProjMatrix = vpMatrix,
                    viewportWidth = vw,
                    viewportHeight = vh
                )
            } else {
                FloorPlaneSelection()
            }

            latestOnSnapshot(
                ArTrackingSnapshot(
                    mode = SpatialEngineMode.CAMERA_IMU_FALLBACK,
                    statusText = if (sensorActive) {
                        "Camera + IMU Laser (ARCore unavailable on device) • Drag to fine-aim"
                    } else {
                        "Camera Optical Aim (ARCore unavailable) • Drag screen to steer crosshair"
                    },
                    isTracking = true,
                    hasSurfaceLock = true,
                    planeCount = 1,
                    reticleWorldPoint = reticle,
                    floorElevationY = 0.0,
                    projectedCorners = projected,
                    viewProjMatrix = vpList,
                    viewportWidth = vw,
                    viewportHeight = vh,
                    floorPlaneSelection = floorSelection
                )
            )
            delay(50)
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .onSizeChanged { viewportSize = it }
            .pointerInput(Unit) {
                detectDragGestures { change, dragAmount ->
                    change.consume()
                    // Allow fine steering on emulators or non-gyro hardware
                    manualOffsetX += dragAmount.x * 0.008f
                    manualOffsetZ += dragAmount.y * 0.008f
                }
            }
    ) {
        AndroidView(
            factory = { ctx ->
                val previewView = PreviewView(ctx).apply {
                    implementationMode = PreviewView.ImplementationMode.COMPATIBLE
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
                val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                cameraProviderFuture.addListener({
                    runCatching {
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.surfaceProvider = previewView.surfaceProvider
                        }
                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview
                        )
                    }
                }, ContextCompat.getMainExecutor(ctx))
                previewView
            },
            modifier = Modifier.fillMaxSize()
        )
    }
}

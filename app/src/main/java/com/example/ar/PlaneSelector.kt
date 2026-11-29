package com.example.ar

import com.google.ar.core.Plane
import com.google.ar.core.TrackingState
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin

/** Semantic orientation kind mirroring ARCore [Plane.Type] for pure-JVM testability. */
enum class TrackedPlaneKind {
    HORIZONTAL_UPWARD_FACING,
    HORIZONTAL_DOWNWARD_FACING,
    VERTICAL
}

/** Classification of a horizontal upward-facing plane relative to the detected floor elevation. */
enum class FloorPlaneRole {
    PRIMARY_FLOOR,
    SECONDARY_FLOOR,
    ELEVATED_SURFACE
}

/** Overall scanner alignment status driven by [PlaneSelector]. */
enum class FloorAlignmentState {
    /** No upward-facing floor plane tracked yet; user should sweep phone over the floor. */
    SEARCHING,
    /** Floor plane detected, but scanner crosshair is not yet centered/locked on the floor. */
    FLOOR_DETECTED,
    /** Floor plane locked and reticle aligned on the floor surface; ready to mark corners. */
    ALIGNED_READY
}

/** Pure-Kotlin representation of a tracked plane for scoring and projection. */
data class PlaneCandidate(
    val id: String,
    val kind: TrackedPlaneKind,
    val isTracking: Boolean,
    val isSubsumed: Boolean,
    val centerWorld: Point3D,
    val extentX: Float,
    val extentZ: Float,
    val worldPolygon: List<Point3D>,
    val yawRadians: Float = 0f,
    val isReticleHit: Boolean = false
) {
    val areaSqMeters: Double
        get() = max(0.0, extentX.toDouble() * extentZ.toDouble())
}

/** 2D projected screen-space point. */
data class ScreenPoint2D(
    val x: Float,
    val y: Float
)

/** Projected floor plane grid segment in screen coordinates. */
data class ProjectedGridLine(
    val start: ScreenPoint2D,
    val end: ScreenPoint2D
)

/**
 * Screen-space projection of an identified floor plane selected by [PlaneSelector],
 * ready for rendering by [com.example.ui.components.FloorPlaneIndicatorOverlay].
 */
data class ProjectedFloorPlane(
    val id: String,
    val role: FloorPlaneRole,
    val elevationY: Double,
    val areaSqMeters: Double,
    val isReticleOnPlane: Boolean,
    val screenPolygon: List<ScreenPoint2D>,
    val gridLines: List<ProjectedGridLine>,
    val centerScreen: ScreenPoint2D?
)

/** Complete frame output from [PlaneSelector] for floor-plane alignment visualization. */
data class FloorPlaneSelection(
    val alignmentState: FloorAlignmentState = FloorAlignmentState.SEARCHING,
    val floorPlanes: List<ProjectedFloorPlane> = emptyList(),
    val primaryFloorId: String? = null,
    val floorElevationY: Double? = null,
    val totalFloorAreaSqMeters: Double = 0.0,
    val isReticleOnFloor: Boolean = false,
    val reticleFloorRing: List<ScreenPoint2D> = emptyList(),
    val cameraTiltDownDegrees: Float = 0f,
    val alignmentProgress: Float = 0f
) {
    val primaryFloor: ProjectedFloorPlane?
        get() = floorPlanes.firstOrNull { it.id == primaryFloorId } ?: floorPlanes.firstOrNull()
}

/**
 * ARCore Floor [PlaneSelector].
 *
 * Inspects ARCore [Plane] trackables each frame, discards subsumed/vertical/ceiling planes,
 * separates true floor planes from elevated horizontal surfaces (tables/desks) using
 * elevation and footprint heuristics, and projects the selected floor polygons, 0.5 m CAD
 * alignment grids, and a ground-level reticle ring into screen space.
 */
object PlaneSelector {

    /** Maximum vertical deviation (meters) for coplanar secondary floor patches. */
    const val FLOOR_ELEVATION_TOLERANCE_M = 0.18

    /** Minimum expected drop below handheld camera for a strong floor prior (meters). */
    const val EXPECTED_MIN_FLOOR_DROP_M = 0.55

    /** Spacing between perspective floor grid lines (meters). */
    const val FLOOR_GRID_STEP_M = 0.50

    /** Maximum grid lines per axis per plane to keep frame rendering crisp and fast. */
    private const val MAX_GRID_LINES_PER_AXIS = 14

    /**
     * Selects and projects floor planes directly from ARCore [Plane] trackables.
     */
    fun selectFromArCore(
        planes: Collection<Plane>,
        cameraPositionY: Double,
        hitPlane: Plane?,
        reticleWorldPoint: Point3D?,
        cameraTiltDownDegrees: Float,
        viewProjMatrix: FloatArray,
        viewportWidth: Int,
        viewportHeight: Int
    ): FloorPlaneSelection {
        val candidates = planes.map { plane ->
            val pose = plane.centerPose
            val center = Point3D(pose.tx().toDouble(), pose.ty().toDouble(), pose.tz().toDouble())

            val worldPolygon = extractWorldPolygon(plane)
            val yaw = extractPlaneYawRadians(pose)

            val kind = when (plane.type) {
                Plane.Type.HORIZONTAL_UPWARD_FACING -> TrackedPlaneKind.HORIZONTAL_UPWARD_FACING
                Plane.Type.HORIZONTAL_DOWNWARD_FACING -> TrackedPlaneKind.HORIZONTAL_DOWNWARD_FACING
                Plane.Type.VERTICAL -> TrackedPlaneKind.VERTICAL
            }

            PlaneCandidate(
                id = System.identityHashCode(plane).toString(),
                kind = kind,
                isTracking = plane.trackingState == TrackingState.TRACKING,
                isSubsumed = plane.subsumedBy != null,
                centerWorld = center,
                extentX = plane.extentX,
                extentZ = plane.extentZ,
                worldPolygon = worldPolygon,
                yawRadians = yaw,
                isReticleHit = hitPlane != null && hitPlane == plane
            )
        }

        return select(
            candidates = candidates,
            cameraPositionY = cameraPositionY,
            reticleWorldPoint = reticleWorldPoint,
            cameraTiltDownDegrees = cameraTiltDownDegrees,
            viewProjMatrix = viewProjMatrix,
            viewportWidth = viewportWidth,
            viewportHeight = viewportHeight
        )
    }

    /**
     * Pure-Kotlin floor-plane selection and projection pipeline (testable on JVM without native ARCore).
     */
    fun select(
        candidates: List<PlaneCandidate>,
        cameraPositionY: Double,
        reticleWorldPoint: Point3D?,
        cameraTiltDownDegrees: Float,
        viewProjMatrix: FloatArray,
        viewportWidth: Int,
        viewportHeight: Int,
        projector: (Float, Float, Float, FloatArray, Int, Int) -> Pair<Float, Float>? =
            ArBackgroundRenderer::projectWorldToScreen
    ): FloorPlaneSelection {
        // 1. Keep only active, non-subsumed horizontal upward-facing planes with valid footprint
        val upwardPlanes = candidates.filter { c ->
            c.isTracking &&
                !c.isSubsumed &&
                c.kind == TrackedPlaneKind.HORIZONTAL_UPWARD_FACING &&
                c.extentX > 0.08f &&
                c.extentZ > 0.08f
        }

        if (upwardPlanes.isEmpty()) {
            val tiltHintProgress = (cameraTiltDownDegrees / 45f).coerceIn(0f, 0.25f)
            return FloorPlaneSelection(
                alignmentState = FloorAlignmentState.SEARCHING,
                cameraTiltDownDegrees = cameraTiltDownDegrees,
                alignmentProgress = tiltHintProgress
            )
        }

        // 2. Identify the true floor elevation reference:
        //    Prefer planes well below the camera (>= 0.55m drop), falling back to the lowest plane.
        val belowCameraPlanes = upwardPlanes.filter { (cameraPositionY - it.centerWorld.y) >= EXPECTED_MIN_FLOOR_DROP_M }
        val floorReferencePool = belowCameraPlanes.ifEmpty { upwardPlanes }
        val lowestFloorY = floorReferencePool.minOf { it.centerWorld.y }

        // 3. Score floor-level candidates to pick the PRIMARY_FLOOR plane
        val floorLevelCandidates = upwardPlanes.filter {
            abs(it.centerWorld.y - lowestFloorY) <= FLOOR_ELEVATION_TOLERANCE_M
        }

        val primaryCandidate = floorLevelCandidates.maxByOrNull { c ->
            val areaScore = min(c.areaSqMeters, 25.0) * 2.0
            val hitBonus = if (c.isReticleHit) 12.0 else 0.0
            val elevationBonus = (1.0 - (abs(c.centerWorld.y - lowestFloorY) / FLOOR_ELEVATION_TOLERANCE_M)) * 4.0
            areaScore + hitBonus + elevationBonus
        } ?: upwardPlanes.minBy { it.centerWorld.y }

        val primaryElevationY = primaryCandidate.centerWorld.y

        // 4. Project floor-level planes (primary + coplanar secondary patches)
        val hasProjection = viewProjMatrix.size == 16 && viewportWidth > 0 && viewportHeight > 0
        val projectedFloors = floorLevelCandidates.map { candidate ->
            val role = if (candidate.id == primaryCandidate.id) {
                FloorPlaneRole.PRIMARY_FLOOR
            } else {
                FloorPlaneRole.SECONDARY_FLOOR
            }

            val poly3D = candidate.worldPolygon.ifEmpty { buildRectWorldPolygon(candidate) }
            val screenPoly = if (hasProjection) {
                poly3D.mapNotNull { pt ->
                    projector(
                        pt.x.toFloat(),
                        pt.y.toFloat(),
                        pt.z.toFloat(),
                        viewProjMatrix,
                        viewportWidth,
                        viewportHeight
                    )?.let { (sx, sy) -> ScreenPoint2D(sx, sy) }
                }
            } else {
                emptyList()
            }

            val gridLines = if (hasProjection) {
                buildProjectedGridLines(
                    candidate = candidate,
                    viewProjMatrix = viewProjMatrix,
                    viewportWidth = viewportWidth,
                    viewportHeight = viewportHeight,
                    projector = projector
                )
            } else {
                emptyList()
            }

            val centerScreen = if (hasProjection) {
                projector(
                    candidate.centerWorld.x.toFloat(),
                    candidate.centerWorld.y.toFloat(),
                    candidate.centerWorld.z.toFloat(),
                    viewProjMatrix,
                    viewportWidth,
                    viewportHeight
                )?.let { (sx, sy) -> ScreenPoint2D(sx, sy) }
            } else {
                null
            }

            ProjectedFloorPlane(
                id = candidate.id,
                role = role,
                elevationY = candidate.centerWorld.y,
                areaSqMeters = candidate.areaSqMeters,
                isReticleOnPlane = candidate.isReticleHit,
                screenPolygon = screenPoly,
                gridLines = gridLines,
                centerScreen = centerScreen
            )
        }.sortedByDescending { it.role == FloorPlaneRole.PRIMARY_FLOOR }

        val totalFloorArea = floorLevelCandidates.sumOf { it.areaSqMeters }

        // Determine if reticle is currently locked onto a floor-level plane
        val reticleMatchesElevation = reticleWorldPoint != null &&
            abs(reticleWorldPoint.y - primaryElevationY) <= FLOOR_ELEVATION_TOLERANCE_M
        val isReticleOnFloor = floorLevelCandidates.any { it.isReticleHit } || reticleMatchesElevation

        // Project a 3D circular alignment ring directly on the floor at the reticle pose
        val floorRing = if (hasProjection && reticleWorldPoint != null && isReticleOnFloor) {
            buildReticleFloorRing(
                center = Point3D(reticleWorldPoint.x, primaryElevationY, reticleWorldPoint.z),
                radiusMeters = 0.22,
                segments = 24,
                viewProjMatrix = viewProjMatrix,
                viewportWidth = viewportWidth,
                viewportHeight = viewportHeight,
                projector = projector
            )
        } else {
            emptyList()
        }

        val alignmentState = when {
            isReticleOnFloor && totalFloorArea >= 0.25 -> FloorAlignmentState.ALIGNED_READY
            else -> FloorAlignmentState.FLOOR_DETECTED
        }

        val areaConfidence = (totalFloorArea / 2.0).toFloat().coerceIn(0f, 1f)
        val alignmentProgress = when (alignmentState) {
            FloorAlignmentState.SEARCHING -> 0.15f
            FloorAlignmentState.FLOOR_DETECTED -> (0.45f + areaConfidence * 0.30f).coerceIn(0.45f, 0.80f)
            FloorAlignmentState.ALIGNED_READY -> (0.85f + areaConfidence * 0.15f).coerceIn(0.85f, 1f)
        }

        return FloorPlaneSelection(
            alignmentState = alignmentState,
            floorPlanes = projectedFloors,
            primaryFloorId = primaryCandidate.id,
            floorElevationY = primaryElevationY,
            totalFloorAreaSqMeters = totalFloorArea,
            isReticleOnFloor = isReticleOnFloor,
            reticleFloorRing = floorRing,
            cameraTiltDownDegrees = cameraTiltDownDegrees,
            alignmentProgress = alignmentProgress
        )
    }

    /**
     * Computes camera downward tilt angle in degrees (0° = level horizon, 90° = straight down)
     * from an OpenGL 4x4 column-major view matrix.
     */
    fun computeCameraTiltDownDegrees(viewMatrix: FloatArray): Float {
        if (viewMatrix.size < 16) return 0f
        // In OpenGL view matrix (world->camera), camera forward in world space is (-m[2], -m[6], -m[10])
        val forwardY = -viewMatrix[6].toDouble()
        val horizLen = hypot(-viewMatrix[2].toDouble(), -viewMatrix[10].toDouble()).coerceAtLeast(1e-5)
        // Positive when looking downward (forwardY < 0)
        return Math.toDegrees(atan2(-forwardY, horizLen)).toFloat().coerceIn(-90f, 90f)
    }

    private fun extractWorldPolygon(plane: Plane): List<Point3D> {
        val polygon = plane.polygon ?: return emptyList()
        val pose = plane.centerPose
        val count = polygon.limit() / 2
        if (count < 3) return emptyList()

        val result = ArrayList<Point3D>(count)
        val localPt = FloatArray(3)
        val worldPt = FloatArray(3)
        for (i in 0 until count) {
            localPt[0] = polygon.get(i * 2)
            localPt[1] = 0f
            localPt[2] = polygon.get(i * 2 + 1)
            pose.transformPoint(localPt, 0, worldPt, 0)
            result.add(Point3D(worldPt[0].toDouble(), worldPt[1].toDouble(), worldPt[2].toDouble()))
        }
        return result
    }

    private fun extractPlaneYawRadians(pose: com.google.ar.core.Pose): Float {
        val xAxis = pose.xAxis
        return atan2(xAxis[2].toDouble(), xAxis[0].toDouble()).toFloat()
    }

    private fun buildRectWorldPolygon(candidate: PlaneCandidate): List<Point3D> {
        val hx = candidate.extentX * 0.5
        val hz = candidate.extentZ * 0.5
        val cosY = cos(candidate.yawRadians.toDouble())
        val sinY = sin(candidate.yawRadians.toDouble())

        fun localToWorld(lx: Double, lz: Double): Point3D {
            val wx = candidate.centerWorld.x + lx * cosY - lz * sinY
            val wz = candidate.centerWorld.z + lx * sinY + lz * cosY
            return Point3D(wx, candidate.centerWorld.y, wz)
        }

        return listOf(
            localToWorld(-hx, -hz),
            localToWorld(hx, -hz),
            localToWorld(hx, hz),
            localToWorld(-hx, hz)
        )
    }

    private fun buildProjectedGridLines(
        candidate: PlaneCandidate,
        viewProjMatrix: FloatArray,
        viewportWidth: Int,
        viewportHeight: Int,
        projector: (Float, Float, Float, FloatArray, Int, Int) -> Pair<Float, Float>?
    ): List<ProjectedGridLine> {
        val hx = (candidate.extentX * 0.5).coerceAtMost(4.5)
        val hz = (candidate.extentZ * 0.5).coerceAtMost(4.5)
        if (hx < 0.20 || hz < 0.20) return emptyList()

        val stepX = max(FLOOR_GRID_STEP_M, (hx * 2.0) / MAX_GRID_LINES_PER_AXIS)
        val stepZ = max(FLOOR_GRID_STEP_M, (hz * 2.0) / MAX_GRID_LINES_PER_AXIS)

        val cosY = cos(candidate.yawRadians.toDouble())
        val sinY = sin(candidate.yawRadians.toDouble())
        val y = candidate.centerWorld.y.toFloat()

        fun projectLocal(lx: Double, lz: Double): ScreenPoint2D? {
            val wx = (candidate.centerWorld.x + lx * cosY - lz * sinY).toFloat()
            val wz = (candidate.centerWorld.z + lx * sinY + lz * cosY).toFloat()
            return projector(wx, y, wz, viewProjMatrix, viewportWidth, viewportHeight)
                ?.let { (sx, sy) -> ScreenPoint2D(sx, sy) }
        }

        val lines = mutableListOf<ProjectedGridLine>()

        val startXi = ceil(-hx / stepX).toInt()
        val endXi = floor(hx / stepX).toInt()
        for (xi in startXi..endXi) {
            val lx = xi * stepX
            val p1 = projectLocal(lx, -hz)
            val p2 = projectLocal(lx, hz)
            if (p1 != null && p2 != null) {
                lines.add(ProjectedGridLine(p1, p2))
            }
        }

        val startZi = ceil(-hz / stepZ).toInt()
        val endZi = floor(hz / stepZ).toInt()
        for (zi in startZi..endZi) {
            val lz = zi * stepZ
            val p1 = projectLocal(-hx, lz)
            val p2 = projectLocal(hx, lz)
            if (p1 != null && p2 != null) {
                lines.add(ProjectedGridLine(p1, p2))
            }
        }

        return lines
    }

    private fun buildReticleFloorRing(
        center: Point3D,
        radiusMeters: Double,
        segments: Int,
        viewProjMatrix: FloatArray,
        viewportWidth: Int,
        viewportHeight: Int,
        projector: (Float, Float, Float, FloatArray, Int, Int) -> Pair<Float, Float>?
    ): List<ScreenPoint2D> {
        val pts = ArrayList<ScreenPoint2D>(segments)
        for (i in 0 until segments) {
            val angle = (2.0 * Math.PI * i) / segments
            val wx = (center.x + cos(angle) * radiusMeters).toFloat()
            val wz = (center.z + sin(angle) * radiusMeters).toFloat()
            projector(wx, center.y.toFloat(), wz, viewProjMatrix, viewportWidth, viewportHeight)
                ?.let { (sx, sy) -> pts.add(ScreenPoint2D(sx, sy)) }
        }
        return if (pts.size >= 8) pts else emptyList()
    }
}

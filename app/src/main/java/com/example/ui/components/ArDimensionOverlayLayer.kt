package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ar.Point3D
import com.example.ar.ProjectedCorner
import com.example.domain.FloorplanGeometry
import com.example.domain.OpeningType
import com.example.domain.UnitSystem
import com.example.domain.WallOpening
import com.example.domain.isDoor
import com.example.ui.ArScanState
import com.example.ui.ArToolMode
import com.example.ui.theme.ArchitectAmber
import com.example.ui.theme.BlueprintMidnight
import com.example.ui.theme.InkWhite
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LaserCyan
import com.example.ui.theme.PrecisionGreen
import com.example.ui.theme.PrecisionTeal
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class ArTrackedLineKind {
    LOCKED_WALL,
    ACTIVE_MEASUREMENT,
    CLOSING_GUIDE
}

data class ScreenSegment2D(
    val startX: Float,
    val startY: Float,
    val endX: Float,
    val endY: Float,
    val visibleStartX: Float,
    val visibleStartY: Float,
    val visibleEndX: Float,
    val visibleEndY: Float
)

data class ArTrackedLineSegment(
    val id: String,
    val kind: ArTrackedLineKind,
    val startScreenX: Float,
    val startScreenY: Float,
    val endScreenX: Float,
    val endScreenY: Float,
    val visibleStartX: Float,
    val visibleStartY: Float,
    val visibleEndX: Float,
    val visibleEndY: Float,
    val startWorld: Point3D,
    val endWorld: Point3D,
    val distanceMeters: Double,
    val wallIndex: Int? = null,
    val isSnapped90: Boolean = false,
    val isReadyToClose: Boolean = false
)

data class ArProjectedOpening(
    val id: String,
    val screenX: Float,
    val screenY: Float,
    val type: OpeningType,
    val widthMeters: Double
)

data class ArDimensionLabelPlacement(
    val segment: ArTrackedLineSegment,
    val anchorX: Float,
    val anchorY: Float,
    val labelX: Float,
    val labelY: Float,
    val lineAngleDeg: Float,
    val prefixTag: String?,
    val formattedDistance: String,
    val contentDescription: String
)

data class ArOverlayRenderData(
    val segments: List<ArTrackedLineSegment>,
    val labels: List<ArDimensionLabelPlacement>,
    val openings: List<ArProjectedOpening>,
    val projectedCorners: List<ProjectedCorner>,
    val liveTargetScreen: Pair<Float, Float>?
)

/**
 * Pure-Kotlin 3D-to-2D projection, near-plane/viewport clipping, and floating label
 * placement engine for real-time AR dimension overlays.
 */
object ArDimensionOverlayCalculator {

    private const val NEAR_CLIP_W = 0.05f

    /**
     * Projects a 3D world point to 2D screen coordinates using a column-major 4x4 VP matrix.
     * Returns null when behind the camera near plane.
     */
    fun projectPoint3D(
        point: Point3D,
        viewProjMatrix: List<Float>,
        viewportWidth: Float,
        viewportHeight: Float
    ): Pair<Float, Float>? {
        if (viewProjMatrix.size != 16 || viewportWidth <= 0f || viewportHeight <= 0f) return null
        val x = point.x.toFloat()
        val y = point.y.toFloat()
        val z = point.z.toFloat()
        val cx = viewProjMatrix[0] * x + viewProjMatrix[4] * y + viewProjMatrix[8] * z + viewProjMatrix[12]
        val cy = viewProjMatrix[1] * x + viewProjMatrix[5] * y + viewProjMatrix[9] * z + viewProjMatrix[13]
        val cw = viewProjMatrix[3] * x + viewProjMatrix[7] * y + viewProjMatrix[11] * z + viewProjMatrix[15]
        if (cw <= NEAR_CLIP_W) return null
        val sx = (cx / cw + 1f) * 0.5f * viewportWidth
        val sy = (1f - cy / cw) * 0.5f * viewportHeight
        return sx to sy
    }

    /**
     * Projects a 3D line segment into screen space with homogeneous near-plane clipping
     * and Liang-Barsky 2D viewport clipping so labels remain smoothly anchored above
     * the visible portion of long walls as the user pans the camera.
     */
    fun projectSegment3D(
        start: Point3D,
        end: Point3D,
        viewProjMatrix: List<Float>,
        viewportWidth: Float,
        viewportHeight: Float
    ): ScreenSegment2D? {
        if (viewProjMatrix.size != 16 || viewportWidth <= 0f || viewportHeight <= 0f) return null

        val sx0 = start.x.toFloat()
        val sy0 = start.y.toFloat()
        val sz0 = start.z.toFloat()
        val ex0 = end.x.toFloat()
        val ey0 = end.y.toFloat()
        val ez0 = end.z.toFloat()

        var ax = viewProjMatrix[0] * sx0 + viewProjMatrix[4] * sy0 + viewProjMatrix[8] * sz0 + viewProjMatrix[12]
        var ay = viewProjMatrix[1] * sx0 + viewProjMatrix[5] * sy0 + viewProjMatrix[9] * sz0 + viewProjMatrix[13]
        var aw = viewProjMatrix[3] * sx0 + viewProjMatrix[7] * sy0 + viewProjMatrix[11] * sz0 + viewProjMatrix[15]

        var bx = viewProjMatrix[0] * ex0 + viewProjMatrix[4] * ey0 + viewProjMatrix[8] * ez0 + viewProjMatrix[12]
        var by = viewProjMatrix[1] * ex0 + viewProjMatrix[5] * ey0 + viewProjMatrix[9] * ez0 + viewProjMatrix[13]
        var bw = viewProjMatrix[3] * ex0 + viewProjMatrix[7] * ey0 + viewProjMatrix[11] * ez0 + viewProjMatrix[15]

        if (aw <= NEAR_CLIP_W && bw <= NEAR_CLIP_W) return null

        if (aw <= NEAR_CLIP_W) {
            val t = (NEAR_CLIP_W - aw) / (bw - aw)
            ax += (bx - ax) * t
            ay += (by - ay) * t
            aw = NEAR_CLIP_W
        } else if (bw <= NEAR_CLIP_W) {
            val t = (NEAR_CLIP_W - bw) / (aw - bw)
            bx += (ax - bx) * t
            by += (ay - by) * t
            bw = NEAR_CLIP_W
        }

        val p1x = (ax / aw + 1f) * 0.5f * viewportWidth
        val p1y = (1f - ay / aw) * 0.5f * viewportHeight
        val p2x = (bx / bw + 1f) * 0.5f * viewportWidth
        val p2y = (1f - by / bw) * 0.5f * viewportHeight

        val clipped = clipSegmentToRect(p1x, p1y, p2x, p2y, 0f, 0f, viewportWidth, viewportHeight)
            ?: return null

        return ScreenSegment2D(
            startX = p1x,
            startY = p1y,
            endX = p2x,
            endY = p2y,
            visibleStartX = clipped[0],
            visibleStartY = clipped[1],
            visibleEndX = clipped[2],
            visibleEndY = clipped[3]
        )
    }

    /** Liang-Barsky 2D segment clipping against an axis-aligned rectangle. */
    fun clipSegmentToRect(
        x0: Float,
        y0: Float,
        x1: Float,
        y1: Float,
        minX: Float,
        minY: Float,
        maxX: Float,
        maxY: Float
    ): FloatArray? {
        val dx = x1 - x0
        val dy = y1 - y0
        var t0 = 0f
        var t1 = 1f

        val p = floatArrayOf(-dx, dx, -dy, dy)
        val q = floatArrayOf(x0 - minX, maxX - x0, y0 - minY, maxY - y0)

        for (i in 0 until 4) {
            if (abs(p[i]) < 1e-6f) {
                if (q[i] < 0f) return null
            } else {
                val r = q[i] / p[i]
                if (p[i] < 0f) {
                    if (r > t1) return null
                    if (r > t0) t0 = r
                } else {
                    if (r < t0) return null
                    if (r < t1) t1 = r
                }
            }
        }
        return floatArrayOf(
            x0 + t0 * dx,
            y0 + t0 * dy,
            x0 + t1 * dx,
            y0 + t1 * dy
        )
    }

    /**
     * Computes all AR-tracked lines, projected openings, and de-overlapped floating dimension
     * label coordinates above each visible AR-tracked line.
     */
    fun computeOverlay(
        placedCorners3D: List<Point3D>,
        openings: List<WallOpening>,
        projectedCornersFallback: List<ProjectedCorner>,
        viewProjMatrix: List<Float>,
        liveTargetPoint3D: Point3D?,
        isSnapped90: Boolean,
        isReadyToClose: Boolean,
        unitSystem: UnitSystem,
        viewportWidth: Float,
        viewportHeight: Float,
        topSafeInsetPx: Float,
        bottomSafeInsetPx: Float,
        horizontalMarginPx: Float,
        activeLabelOffsetPx: Float,
        wallLabelOffsetPx: Float,
        minWallScreenLengthPx: Float = 44f,
        minLabelHorizontalGapPx: Float = 132f,
        minLabelVerticalGapPx: Float = 44f
    ): ArOverlayRenderData {
        if (viewportWidth <= 0f || viewportHeight <= 0f) {
            return ArOverlayRenderData(emptyList(), emptyList(), emptyList(), emptyList(), null)
        }

        val hasMatrix = viewProjMatrix.size == 16
        val projectedCorners = if (hasMatrix) {
            placedCorners3D.mapIndexedNotNull { idx, pt ->
                projectPoint3D(pt, viewProjMatrix, viewportWidth, viewportHeight)?.let { (sx, sy) ->
                    ProjectedCorner(idx, sx, sy, pt)
                }
            }
        } else {
            projectedCornersFallback
        }
        val cornerByIndex = projectedCorners.associateBy { it.index }

        fun projectSeg(a: Point3D, b: Point3D, fallbackA: Pair<Float, Float>?, fallbackB: Pair<Float, Float>?): ScreenSegment2D? {
            if (hasMatrix) {
                return projectSegment3D(a, b, viewProjMatrix, viewportWidth, viewportHeight)
            }
            if (fallbackA == null || fallbackB == null) return null
            val clipped = clipSegmentToRect(
                fallbackA.first, fallbackA.second,
                fallbackB.first, fallbackB.second,
                0f, 0f, viewportWidth, viewportHeight
            ) ?: return null
            return ScreenSegment2D(
                fallbackA.first, fallbackA.second,
                fallbackB.first, fallbackB.second,
                clipped[0], clipped[1], clipped[2], clipped[3]
            )
        }

        val segments = mutableListOf<ArTrackedLineSegment>()

        // 1. Confirmed AR-tracked wall segments
        for (i in 0 until placedCorners3D.size - 1) {
            val a = placedCorners3D[i]
            val b = placedCorners3D[i + 1]
            val fa = cornerByIndex[i]?.let { it.screenX to it.screenY }
            val fb = cornerByIndex[i + 1]?.let { it.screenX to it.screenY }
            val seg2d = projectSeg(a, b, fa, fb) ?: continue
            val dist = hypot(b.x - a.x, b.z - a.z)
            segments.add(
                ArTrackedLineSegment(
                    id = "wall_${i + 1}",
                    kind = ArTrackedLineKind.LOCKED_WALL,
                    startScreenX = seg2d.startX,
                    startScreenY = seg2d.startY,
                    endScreenX = seg2d.endX,
                    endScreenY = seg2d.endY,
                    visibleStartX = seg2d.visibleStartX,
                    visibleStartY = seg2d.visibleStartY,
                    visibleEndX = seg2d.visibleEndX,
                    visibleEndY = seg2d.visibleEndY,
                    startWorld = a,
                    endWorld = b,
                    distanceMeters = dist,
                    wallIndex = i
                )
            )
        }

        // 2. Live camera-tracked rubber-band measurement segment (last corner -> live target)
        val liveTargetScreen = if (liveTargetPoint3D != null && hasMatrix) {
            projectPoint3D(liveTargetPoint3D, viewProjMatrix, viewportWidth, viewportHeight)
        } else if (liveTargetPoint3D != null) {
            (viewportWidth * 0.5f) to (viewportHeight * 0.5f)
        } else {
            null
        }

        if (placedCorners3D.isNotEmpty() && liveTargetPoint3D != null) {
            val lastIdx = placedCorners3D.lastIndex
            val lastPt = placedCorners3D[lastIdx]
            val targetPt = if (isReadyToClose && placedCorners3D.size >= 3) {
                placedCorners3D.first()
            } else {
                liveTargetPoint3D
            }
            val fa = cornerByIndex[lastIdx]?.let { it.screenX to it.screenY }
            val fb = if (isReadyToClose && placedCorners3D.size >= 3) {
                cornerByIndex[0]?.let { it.screenX to it.screenY } ?: liveTargetScreen
            } else {
                liveTargetScreen
            }
            val seg2d = projectSeg(lastPt, targetPt, fa, fb)
            if (seg2d != null) {
                val dist = hypot(targetPt.x - lastPt.x, targetPt.z - lastPt.z)
                segments.add(
                    ArTrackedLineSegment(
                        id = "active_live",
                        kind = ArTrackedLineKind.ACTIVE_MEASUREMENT,
                        startScreenX = seg2d.startX,
                        startScreenY = seg2d.startY,
                        endScreenX = seg2d.endX,
                        endScreenY = seg2d.endY,
                        visibleStartX = seg2d.visibleStartX,
                        visibleStartY = seg2d.visibleStartY,
                        visibleEndX = seg2d.visibleEndX,
                        visibleEndY = seg2d.visibleEndY,
                        startWorld = lastPt,
                        endWorld = targetPt,
                        distanceMeters = dist,
                        isSnapped90 = isSnapped90,
                        isReadyToClose = isReadyToClose
                    )
                )
            }
        }

        // 3. Closing guide preview when >= 3 corners are placed and not already closing
        if (placedCorners3D.size >= 3 && !isReadyToClose) {
            val lastPt = placedCorners3D.last()
            val firstPt = placedCorners3D.first()
            val fa = cornerByIndex[placedCorners3D.lastIndex]?.let { it.screenX to it.screenY }
            val fb = cornerByIndex[0]?.let { it.screenX to it.screenY }
            val seg2d = projectSeg(lastPt, firstPt, fa, fb)
            if (seg2d != null) {
                val dist = hypot(firstPt.x - lastPt.x, firstPt.z - lastPt.z)
                segments.add(
                    ArTrackedLineSegment(
                        id = "closing_guide",
                        kind = ArTrackedLineKind.CLOSING_GUIDE,
                        startScreenX = seg2d.startX,
                        startScreenY = seg2d.startY,
                        endScreenX = seg2d.endX,
                        endScreenY = seg2d.endY,
                        visibleStartX = seg2d.visibleStartX,
                        visibleStartY = seg2d.visibleStartY,
                        visibleEndX = seg2d.visibleEndX,
                        visibleEndY = seg2d.visibleEndY,
                        startWorld = lastPt,
                        endWorld = firstPt,
                        distanceMeters = dist
                    )
                )
            }
        }

        // 4. Project placed doors & windows onto their tracked wall segments
        val projectedOpenings = if (hasMatrix && placedCorners3D.size >= 2) {
            openings.mapNotNull { op ->
                val a = placedCorners3D.getOrNull(op.wallIndex) ?: return@mapNotNull null
                val b = placedCorners3D.getOrNull((op.wallIndex + 1) % placedCorners3D.size) ?: return@mapNotNull null
                val t = op.positionRatio
                val wp = Point3D(
                    x = a.x + (b.x - a.x) * t,
                    y = a.y + (b.y - a.y) * t,
                    z = a.z + (b.z - a.z) * t
                )
                projectPoint3D(wp, viewProjMatrix, viewportWidth, viewportHeight)?.let { (sx, sy) ->
                    if (sx in 0f..viewportWidth && sy in 0f..viewportHeight) {
                        ArProjectedOpening(op.id, sx, sy, op.type, op.widthMeters)
                    } else null
                }
            }
        } else {
            emptyList()
        }

        // 5. Compute label placements positioned strictly above each visible tracked line
        val safeMinX = horizontalMarginPx.coerceAtMost(viewportWidth * 0.45f)
        val safeMaxX = (viewportWidth - horizontalMarginPx).coerceAtLeast(safeMinX)
        val safeMinY = topSafeInsetPx.coerceAtMost(viewportHeight * 0.45f)
        val safeMaxY = (viewportHeight - bottomSafeInsetPx).coerceAtLeast(safeMinY)

        val rawLabels = mutableListOf<ArDimensionLabelPlacement>()
        for (seg in segments) {
            val vdx = seg.visibleEndX - seg.visibleStartX
            val vdy = seg.visibleEndY - seg.visibleStartY
            val visLen = hypot(vdx, vdy)
            if (seg.kind != ArTrackedLineKind.ACTIVE_MEASUREMENT && visLen < minWallScreenLengthPx) {
                continue
            }
            if (seg.distanceMeters < 0.01 && seg.kind != ArTrackedLineKind.ACTIVE_MEASUREMENT) {
                continue
            }

            val anchorX = (seg.visibleStartX + seg.visibleEndX) * 0.5f
            val anchorY = (seg.visibleStartY + seg.visibleEndY) * 0.5f

            val (nx, ny) = computeUpwardNormal(vdx, vdy)
            val offsetDist = when (seg.kind) {
                ArTrackedLineKind.ACTIVE_MEASUREMENT -> activeLabelOffsetPx
                ArTrackedLineKind.LOCKED_WALL -> wallLabelOffsetPx
                ArTrackedLineKind.CLOSING_GUIDE -> wallLabelOffsetPx * 0.85f
            }

            val rawX = anchorX + nx * offsetDist
            val rawY = anchorY + ny * offsetDist
            val clampedX = rawX.coerceIn(safeMinX, safeMaxX)
            val clampedY = rawY.coerceIn(safeMinY, safeMaxY)

            var angleDeg = Math.toDegrees(atan2(vdy.toDouble(), vdx.toDouble())).toFloat()
            if (angleDeg > 90f) angleDeg -= 180f
            if (angleDeg < -90f) angleDeg += 180f

            val formatted = FloorplanGeometry.formatLength(seg.distanceMeters, unitSystem)
            val prefixTag = when (seg.kind) {
                ArTrackedLineKind.LOCKED_WALL -> "W${(seg.wallIndex ?: 0) + 1}"
                ArTrackedLineKind.ACTIVE_MEASUREMENT -> when {
                    seg.isReadyToClose -> "CLOSE"
                    seg.isSnapped90 -> "90°"
                    else -> null
                }
                ArTrackedLineKind.CLOSING_GUIDE -> "CLOSE"
            }
            val desc = when (seg.kind) {
                ArTrackedLineKind.LOCKED_WALL -> "Wall ${(seg.wallIndex ?: 0) + 1} length $formatted"
                ArTrackedLineKind.ACTIVE_MEASUREMENT -> "Live tracked distance $formatted"
                ArTrackedLineKind.CLOSING_GUIDE -> "Closing span $formatted"
            }

            rawLabels.add(
                ArDimensionLabelPlacement(
                    segment = seg,
                    anchorX = anchorX,
                    anchorY = anchorY,
                    labelX = clampedX,
                    labelY = clampedY,
                    lineAngleDeg = angleDeg,
                    prefixTag = prefixTag,
                    formattedDistance = formatted,
                    contentDescription = desc
                )
            )
        }

        // 6. De-overlap closely spaced perspective labels while preserving active-line priority
        val resolvedLabels = resolveLabelCollisions(
            placements = rawLabels,
            safeMinY = safeMinY,
            safeMaxY = safeMaxY,
            minHorizontalGapPx = minLabelHorizontalGapPx,
            minVerticalGapPx = minLabelVerticalGapPx
        )

        return ArOverlayRenderData(
            segments = segments,
            labels = resolvedLabels,
            openings = projectedOpenings,
            projectedCorners = projectedCorners,
            liveTargetScreen = liveTargetScreen
        )
    }

    /**
     * Returns a unit normal perpendicular to (dx, dy) guaranteed to point upward on screen (ny <= 0).
     * For near-vertical lines, biases slightly upward-right so the label still reads cleanly above/beside.
     */
    internal fun computeUpwardNormal(dx: Float, dy: Float): Pair<Float, Float> {
        val len = hypot(dx, dy)
        if (len < 1e-3f) return 0f to -1f
        val ux = dx / len
        val uy = dy / len
        // Two perpendicular candidates
        val n1x = -uy
        val n1y = ux
        val n2x = uy
        val n2y = -ux

        var (nx, ny) = if (n1y <= n2y) (n1x to n1y) else (n2x to n2y)
        if (abs(ny) < 0.25f) {
            // Near-vertical line: bias upward and right for readability
            val bx = if (nx >= 0f) max(nx, 0.75f) else min(nx, -0.75f)
            val by = -0.65f
            val bLen = hypot(bx, by)
            nx = bx / bLen
            ny = by / bLen
        }
        return nx to ny
    }

    private fun resolveLabelCollisions(
        placements: List<ArDimensionLabelPlacement>,
        safeMinY: Float,
        safeMaxY: Float,
        minHorizontalGapPx: Float,
        minVerticalGapPx: Float
    ): List<ArDimensionLabelPlacement> {
        if (placements.size <= 1) return placements
        val working = placements.toMutableList()

        // Sort so ACTIVE_MEASUREMENT is placed first and holds its ideal spot
        working.sortBy {
            when (it.segment.kind) {
                ArTrackedLineKind.ACTIVE_MEASUREMENT -> 0
                ArTrackedLineKind.LOCKED_WALL -> 1
                ArTrackedLineKind.CLOSING_GUIDE -> 2
            }
        }

        repeat(3) {
            for (i in working.indices) {
                for (j in i + 1 until working.size) {
                    val a = working[i]
                    val b = working[j]
                    val dx = abs(b.labelX - a.labelX)
                    val dy = abs(b.labelY - a.labelY)
                    if (dx < minHorizontalGapPx && dy < minVerticalGapPx) {
                        val pushNeeded = (minVerticalGapPx - dy) + 4f
                        val preferUp = b.labelY <= a.labelY
                        var nextY = if (preferUp) b.labelY - pushNeeded else b.labelY + pushNeeded
                        if (nextY < safeMinY) nextY = (a.labelY + minVerticalGapPx + 4f).coerceAtMost(safeMaxY)
                        if (nextY > safeMaxY) nextY = (a.labelY - minVerticalGapPx - 4f).coerceAtLeast(safeMinY)
                        working[j] = b.copy(labelY = nextY)
                    }
                }
            }
        }
        return working
    }
}

/**
 * Full-screen Compose AR overlay layer that renders tracked wall lines, active laser tape,
 * door/window markers, center reticle, and dynamic real-time Compose dimension labels
 * floating above each AR-tracked line as the user moves the device camera.
 */
@Composable
fun ArDimensionOverlayLayer(
    scanState: ArScanState,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier,
    topHudClearance: Dp = 152.dp,
    bottomDockClearance: Dp = 208.dp
) {
    val density = LocalDensity.current

    BoxWithConstraints(modifier = modifier.fillMaxSize()) {
        val viewportWidthPx = constraints.maxWidth.toFloat()
        val viewportHeightPx = constraints.maxHeight.toFloat()

        val topSafePx = with(density) { topHudClearance.toPx() }
        val bottomSafePx = with(density) { bottomDockClearance.toPx() }
        val horizMarginPx = with(density) { 54.dp.toPx() }
        val activeOffsetPx = with(density) { 30.dp.toPx() }
        val wallOffsetPx = with(density) { 24.dp.toPx() }
        val minWallLenPx = with(density) { 34.dp.toPx() }
        val minLabelHorizGapPx = with(density) { 96.dp.toPx() }
        val minLabelVertGapPx = with(density) { 34.dp.toPx() }

        val isSnapped90 = scanState.liveSnapResult?.isSnappedTo90 == true && scanState.toolMode == ArToolMode.CORNER
        val closingDist = scanState.liveClosingDistanceMeters
        val isReadyToClose = scanState.toolMode == ArToolMode.CORNER &&
            (scanState.liveSnapResult?.isSnappedToClosure == true || (closingDist != null && closingDist <= 0.35))

        val liveTarget3D: Point3D? = remember(
            scanState.liveSnapResult,
            scanState.tracking.reticleWorldPoint,
            scanState.tracking.floorElevationY,
            scanState.toolMode
        ) {
            if (scanState.toolMode == ArToolMode.CORNER) {
                scanState.liveSnapResult?.snappedPoint?.let { sp ->
                    Point3D(sp.x, scanState.tracking.floorElevationY, sp.y)
                } ?: scanState.tracking.reticleWorldPoint
            } else {
                scanState.tracking.reticleWorldPoint
            }
        }

        val renderData = remember(
            scanState.placedCorners3D,
            scanState.pendingOpenings,
            scanState.tracking.projectedCorners,
            scanState.tracking.viewProjMatrix,
            liveTarget3D,
            isSnapped90,
            isReadyToClose,
            unitSystem,
            viewportWidthPx,
            viewportHeightPx
        ) {
            ArDimensionOverlayCalculator.computeOverlay(
                placedCorners3D = scanState.placedCorners3D,
                openings = scanState.pendingOpenings,
                projectedCornersFallback = scanState.tracking.projectedCorners,
                viewProjMatrix = scanState.tracking.viewProjMatrix,
                liveTargetPoint3D = liveTarget3D,
                isSnapped90 = isSnapped90,
                isReadyToClose = isReadyToClose,
                unitSystem = unitSystem,
                viewportWidth = viewportWidthPx,
                viewportHeight = viewportHeightPx,
                topSafeInsetPx = topSafePx,
                bottomSafeInsetPx = bottomSafePx,
                horizontalMarginPx = horizMarginPx,
                activeLabelOffsetPx = activeOffsetPx,
                wallLabelOffsetPx = wallOffsetPx,
                minWallScreenLengthPx = minWallLenPx,
                minLabelHorizontalGapPx = minLabelHorizGapPx,
                minLabelVerticalGapPx = minLabelVertGapPx
            )
        }

        // 1. Vector AR Tracked Lines, Leader Stems, Corner Beacons, Openings & Laser Reticle
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .testTag("ar_dimension_vector_canvas")
        ) {
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f

            // Draw tracked segments
            for (seg in renderData.segments) {
                val start = Offset(seg.visibleStartX, seg.visibleStartY)
                val end = Offset(seg.visibleEndX, seg.visibleEndY)
                when (seg.kind) {
                    ArTrackedLineKind.LOCKED_WALL -> {
                        // Soft architectural cyan glow + crisp core line
                        drawLine(
                            color = LaserCyan.copy(alpha = 0.28f),
                            start = start,
                            end = end,
                            strokeWidth = 14f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = LaserCyan,
                            start = start,
                            end = end,
                            strokeWidth = 5.5f,
                            cap = StrokeCap.Round
                        )
                        drawEndTicks(start, end, LaserCyan.copy(alpha = 0.85f), tickHalfLen = 9f)
                    }
                    ArTrackedLineKind.ACTIVE_MEASUREMENT -> {
                        val activeColor = when {
                            seg.isReadyToClose -> PrecisionGreen
                            seg.isSnapped90 -> PrecisionTeal
                            else -> ArchitectAmber
                        }
                        drawLine(
                            color = activeColor.copy(alpha = 0.24f),
                            start = start,
                            end = end,
                            strokeWidth = 12f,
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = activeColor,
                            start = start,
                            end = end,
                            strokeWidth = 4.5f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(18f, 11f))
                        )
                        drawEndTicks(start, end, activeColor, tickHalfLen = 10f)
                    }
                    ArTrackedLineKind.CLOSING_GUIDE -> {
                        drawLine(
                            color = LaserCyan.copy(alpha = 0.42f),
                            start = start,
                            end = end,
                            strokeWidth = 3f,
                            cap = StrokeCap.Round,
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 10f))
                        )
                    }
                }
            }

            // Draw subtle leader stems connecting each tracked line's visible midpoint up to its floating badge
            for (placement in renderData.labels) {
                val stemColor = when (placement.segment.kind) {
                    ArTrackedLineKind.LOCKED_WALL -> LaserCyan.copy(alpha = 0.72f)
                    ArTrackedLineKind.ACTIVE_MEASUREMENT -> when {
                        placement.segment.isReadyToClose -> PrecisionGreen.copy(alpha = 0.85f)
                        placement.segment.isSnapped90 -> PrecisionTeal.copy(alpha = 0.85f)
                        else -> ArchitectAmber.copy(alpha = 0.85f)
                    }
                    ArTrackedLineKind.CLOSING_GUIDE -> LaserCyan.copy(alpha = 0.45f)
                }
                val anchor = Offset(placement.anchorX, placement.anchorY)
                val target = Offset(placement.labelX, placement.labelY)
                drawLine(
                    color = stemColor,
                    start = anchor,
                    end = target,
                    strokeWidth = 2f
                )
                drawCircle(color = stemColor, radius = 4f, center = anchor)
            }

            // Draw projected door & window opening markers along tracked walls
            for (op in renderData.openings) {
                val opColor = if (op.type.isDoor()) ArchitectAmber else PrecisionTeal
                val center = Offset(op.screenX, op.screenY)
                drawCircle(color = opColor.copy(alpha = 0.25f), radius = 16f, center = center)
                drawCircle(color = opColor, radius = 7f, center = center)
                drawCircle(color = Color.White, radius = 2.8f, center = center)
            }

            // Draw projected AR corner beacon rings
            for (pt in renderData.projectedCorners) {
                val center = Offset(pt.screenX, pt.screenY)
                val isFirst = pt.index == 0 && isReadyToClose
                val beaconColor = if (isFirst) PrecisionGreen else LaserCyan
                drawCircle(color = beaconColor.copy(alpha = 0.24f), radius = if (isFirst) 24f else 18f, center = center)
                drawCircle(color = beaconColor, radius = 8.5f, center = center)
                drawCircle(color = Color.White, radius = 3.5f, center = center)
            }

            // Draw 90°-snapped floor target beacon if slightly offset from raw screen center
            val snappedTarget = renderData.liveTargetScreen
            if (isSnapped90 && snappedTarget != null && scanState.placedCorners3D.isNotEmpty()) {
                val tx = snappedTarget.first
                val ty = snappedTarget.second
                if (hypot(tx - cx, ty - cy) > 8f) {
                    drawLine(
                        color = PrecisionTeal.copy(alpha = 0.55f),
                        start = Offset(cx, cy),
                        end = Offset(tx, ty),
                        strokeWidth = 2f,
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
                    )
                    drawCircle(color = PrecisionTeal.copy(alpha = 0.30f), radius = 14f, center = Offset(tx, ty))
                    drawCircle(color = PrecisionTeal, radius = 5.5f, center = Offset(tx, ty))
                }
            }

            // Precision Architectural Laser Crosshair at viewport center
            val reticleColor = when {
                !scanState.tracking.hasSurfaceLock -> Color(0xAA94A3B8)
                isReadyToClose -> PrecisionGreen
                isSnapped90 -> PrecisionTeal
                scanState.toolMode == ArToolMode.DOOR -> ArchitectAmber
                scanState.toolMode == ArToolMode.WINDOW -> PrecisionTeal
                else -> LaserCyan
            }
            val r = 24f
            drawCircle(
                color = reticleColor.copy(alpha = 0.88f),
                radius = r,
                center = Offset(cx, cy),
                style = Stroke(width = 2.5f)
            )
            drawCircle(color = reticleColor, radius = 4f, center = Offset(cx, cy))
            val tickInner = r + 5f
            val tickOuter = r + 16f
            drawLine(reticleColor, Offset(cx - tickOuter, cy), Offset(cx - tickInner, cy), strokeWidth = 2.5f)
            drawLine(reticleColor, Offset(cx + tickInner, cy), Offset(cx + tickOuter, cy), strokeWidth = 2.5f)
            drawLine(reticleColor, Offset(cx, cy - tickOuter), Offset(cx, cy - tickInner), strokeWidth = 2.5f)
            drawLine(reticleColor, Offset(cx, cy + tickInner), Offset(cx, cy + tickOuter), strokeWidth = 2.5f)
        }

        // 2. Floating Compose Real-Time Dimension Labels positioned above each AR-tracked line
        if (renderData.labels.isNotEmpty()) {
            FloatingDimensionLabelsLayout(
                placements = renderData.labels,
                modifier = Modifier
                    .fillMaxSize()
                    .testTag("ar_dimension_labels_layer")
            ) { placement ->
                ArDimensionLabelPill(placement = placement)
            }
        }

        // 3. Fallback Center Distance Pill only when active measurement line is off-screen
        val hasOnScreenActiveLabel = renderData.labels.any { it.segment.kind == ArTrackedLineKind.ACTIVE_MEASUREMENT }
        val liveDist = scanState.liveDistanceMeters
        if (liveDist != null && (!hasOnScreenActiveLabel || isReadyToClose)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier
                    .align(Alignment.Center)
                    .padding(top = 86.dp)
            ) {
                Surface(
                    color = if (isReadyToClose) PrecisionGreen.copy(alpha = 0.94f) else BlueprintMidnight.copy(alpha = 0.88f),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.5.dp, if (isReadyToClose) Color.White else ArchitectAmber),
                    modifier = Modifier.testTag("ar_reticle_fallback_distance")
                ) {
                    val formattedLive = FloorplanGeometry.formatLength(liveDist, unitSystem)
                    Text(
                        text = if (isReadyToClose) {
                            stringResource(R.string.ar_snap_to_close, formattedLive)
                        } else {
                            formattedLive
                        },
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        fontWeight = FontWeight.Bold,
                        color = if (isReadyToClose) Color(0xFF052E16) else ArchitectAmber,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                    )
                }
                if (isSnapped90 && !isReadyToClose) {
                    Surface(
                        color = PrecisionTeal.copy(alpha = 0.92f),
                        shape = RoundedCornerShape(20.dp),
                        modifier = Modifier.testTag("ar_90_lock_badge")
                    ) {
                        Text(
                            text = stringResource(R.string.ar_90_lock),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.Bold,
                            color = Color(0xFF042F2E),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                        )
                    }
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawEndTicks(
    start: Offset,
    end: Offset,
    color: Color,
    tickHalfLen: Float
) {
    val dx = end.x - start.x
    val dy = end.y - start.y
    val len = hypot(dx, dy)
    if (len < 12f) return
    val nx = (-dy / len) * tickHalfLen
    val ny = (dx / len) * tickHalfLen
    drawLine(color, Offset(start.x - nx, start.y - ny), Offset(start.x + nx, start.y + ny), strokeWidth = 2.5f)
    drawLine(color, Offset(end.x - nx, end.y - ny), Offset(end.x + nx, end.y + ny), strokeWidth = 2.5f)
}

@Composable
private fun FloatingDimensionLabelsLayout(
    placements: List<ArDimensionLabelPlacement>,
    modifier: Modifier = Modifier,
    itemContent: @Composable (ArDimensionLabelPlacement) -> Unit
) {
    Layout(
        content = {
            placements.forEach { placement ->
                itemContent(placement)
            }
        },
        modifier = modifier
    ) { measurables, constraints ->
        val childConstraints = Constraints(
            minWidth = 0,
            maxWidth = constraints.maxWidth,
            minHeight = 0,
            maxHeight = constraints.maxHeight
        )
        val placeables = measurables.map { it.measure(childConstraints) }
        layout(constraints.maxWidth, constraints.maxHeight) {
            placeables.forEachIndexed { index, placeable ->
                val p = placements[index]
                val maxX = (constraints.maxWidth - placeable.width - 8).coerceAtLeast(0)
                val maxY = (constraints.maxHeight - placeable.height - 8).coerceAtLeast(0)
                val x = (p.labelX - placeable.width * 0.5f).roundToInt().coerceIn(8, maxX)
                val y = (p.labelY - placeable.height * 0.5f).roundToInt().coerceIn(8, maxY)
                placeable.placeRelative(x = x, y = y)
            }
        }
    }
}

@Composable
private fun ArDimensionLabelPill(
    placement: ArDimensionLabelPlacement
) {
    val seg = placement.segment
    val isLive = seg.kind == ArTrackedLineKind.ACTIVE_MEASUREMENT
    val isClosingGuide = seg.kind == ArTrackedLineKind.CLOSING_GUIDE

    val accentColor = when {
        isLive && seg.isReadyToClose -> PrecisionGreen
        isLive && seg.isSnapped90 -> PrecisionTeal
        isLive -> ArchitectAmber
        isClosingGuide -> LaserCyan.copy(alpha = 0.72f)
        else -> LaserCyan
    }

    val containerColor = when {
        isLive -> BlueprintMidnight.copy(alpha = 0.92f)
        isClosingGuide -> BlueprintMidnight.copy(alpha = 0.76f)
        else -> BlueprintMidnight.copy(alpha = 0.86f)
    }

    val localizedPrefix = when (seg.kind) {
        ArTrackedLineKind.LOCKED_WALL -> placement.prefixTag
        ArTrackedLineKind.ACTIVE_MEASUREMENT -> when {
            seg.isReadyToClose -> stringResource(R.string.ar_dim_prefix_close)
            seg.isSnapped90 -> "90°"
            else -> null
        }
        ArTrackedLineKind.CLOSING_GUIDE -> stringResource(R.string.ar_dim_prefix_close)
    }

    val localizedDescription = when (seg.kind) {
        ArTrackedLineKind.LOCKED_WALL -> stringResource(
            R.string.ar_dim_wall_cd,
            (seg.wallIndex ?: 0) + 1,
            placement.formattedDistance
        )
        ArTrackedLineKind.ACTIVE_MEASUREMENT -> stringResource(
            R.string.ar_dim_live_cd,
            placement.formattedDistance
        )
        ArTrackedLineKind.CLOSING_GUIDE -> stringResource(
            R.string.ar_dim_close_cd,
            placement.formattedDistance
        )
    }

    Surface(
        color = containerColor,
        shape = RoundedCornerShape(if (isLive) 12.dp else 9.dp),
        border = BorderStroke(if (isLive) 1.5.dp else 1.dp, accentColor.copy(alpha = if (isClosingGuide) 0.55f else 0.9f)),
        shadowElevation = if (isLive) 6.dp else 3.dp,
        modifier = Modifier
            .semantics { contentDescription = localizedDescription }
            .testTag("ar_dimension_label_${seg.id}")
    ) {
        Row(
            modifier = Modifier.padding(
                horizontal = if (isLive) 10.dp else 8.dp,
                vertical = if (isLive) 5.dp else 3.5.dp
            ),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            if (isLive) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(accentColor)
                )
            }
            if (localizedPrefix != null) {
                Text(
                    text = localizedPrefix,
                    style = MaterialTheme.typography.labelSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontSize = if (isLive) 10.sp else 9.5.sp,
                        fontWeight = FontWeight.Bold
                    ),
                    color = accentColor
                )
            }
            Text(
                text = placement.formattedDistance,
                style = MaterialTheme.typography.labelMedium.copy(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = if (isLive) 13.sp else 11.5.sp,
                    fontWeight = if (isLive) FontWeight.Bold else FontWeight.SemiBold,
                    fontFeatureSettings = "tnum"
                ),
                color = if (isClosingGuide) InkWhite.copy(alpha = 0.82f) else InkWhite
            )
        }
    }
}

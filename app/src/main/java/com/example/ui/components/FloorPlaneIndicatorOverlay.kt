package com.example.ui.components

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material.icons.filled.Radar
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.ar.FloorAlignmentState
import com.example.ar.FloorPlaneRole
import com.example.ar.FloorPlaneSelection
import com.example.ar.ScreenPoint2D
import com.example.domain.FloorplanGeometry
import com.example.domain.UnitSystem
import com.example.ui.theme.ArchitectAmber
import com.example.ui.theme.LaserCyan
import com.example.ui.theme.PrecisionGreen
import com.example.ui.theme.PrecisionTeal
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

/**
 * Visual Floor Plane Indicator Overlay driven by ARCore's [com.example.ar.PlaneSelector].
 *
 * Renders:
 * 1. Projected convex hull fills and 0.5 m perspective alignment grids for detected floor planes.
 * 2. A ground-projected alignment ellipse beneath the scanner reticle when locked to the floor.
 * 3. Directional alignment guide toward the nearest detected floor plane when aiming off-floor,
 *    or an animated floor-search sweep indicator when no floor plane is detected yet.
 * 4. A compact Material Design 3 alignment status pill with confidence progress bar.
 */
@Composable
fun FloorPlaneIndicatorOverlay(
    selection: FloorPlaneSelection,
    unitSystem: UnitSystem,
    showPlaneMesh: Boolean,
    modifier: Modifier = Modifier
) {
    val infiniteTransition = rememberInfiniteTransition(label = "floor_plane_pulse")
    val pulse by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 1600, easing = LinearEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )
    val sweepAngle by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = 360f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 2400, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "sweep_angle"
    )

    val alignmentDescription = when (selection.alignmentState) {
        FloorAlignmentState.SEARCHING -> stringResource(R.string.ar_floor_searching_title)
        FloorAlignmentState.FLOOR_DETECTED -> stringResource(R.string.ar_floor_detected_title)
        FloorAlignmentState.ALIGNED_READY -> stringResource(
            R.string.ar_floor_locked_title,
            FloorplanGeometry.formatArea(selection.totalFloorAreaSqMeters, unitSystem)
        )
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .semantics { contentDescription = alignmentDescription }
            .testTag("ar_floor_plane_indicator_overlay")
    ) {
        // 1. Perspective Floor Plane Mesh, Grid & Alignment Guides Canvas
        if (showPlaneMesh) {
            Canvas(modifier = Modifier.fillMaxSize()) {
                val center = Offset(size.width * 0.5f, size.height * 0.5f)
                val primaryAccent = when (selection.alignmentState) {
                    FloorAlignmentState.ALIGNED_READY -> PrecisionGreen
                    FloorAlignmentState.FLOOR_DETECTED -> LaserCyan
                    FloorAlignmentState.SEARCHING -> ArchitectAmber
                }

                // Draw each selected floor plane (secondary patches first, primary floor on top)
                val orderedPlanes = selection.floorPlanes.sortedBy { it.role == FloorPlaneRole.PRIMARY_FLOOR }
                orderedPlanes.forEach { plane ->
                    val poly = plane.screenPolygon
                    if (poly.size >= 3) {
                        val polyPath = Path().apply {
                            moveTo(poly.first().x, poly.first().y)
                            for (i in 1 until poly.size) {
                                lineTo(poly[i].x, poly[i].y)
                            }
                            close()
                        }

                        val isPrimary = plane.role == FloorPlaneRole.PRIMARY_FLOOR
                        val fillColor = if (isPrimary) primaryAccent else PrecisionTeal
                        val fillAlpha = if (isPrimary) {
                            0.11f + pulse * 0.05f
                        } else {
                            0.06f
                        }

                        // Translucent floor surface wash
                        drawPath(
                            path = polyPath,
                            color = fillColor.copy(alpha = fillAlpha)
                        )

                        // Perspective 0.5 m CAD floor grid clipped strictly to the floor polygon
                        clipPath(polyPath) {
                            val gridColor = fillColor.copy(alpha = if (isPrimary) 0.34f else 0.18f)
                            val gridStroke = if (isPrimary) 1.5.dp.toPx() else 1.dp.toPx()
                            plane.gridLines.forEach { seg ->
                                drawLine(
                                    color = gridColor,
                                    start = Offset(seg.start.x, seg.start.y),
                                    end = Offset(seg.end.x, seg.end.y),
                                    strokeWidth = gridStroke
                                )
                            }
                        }

                        // Perimeter outline with subtle CAD dash on secondary patches
                        drawPath(
                            path = polyPath,
                            color = fillColor.copy(alpha = if (isPrimary) 0.72f + pulse * 0.2f else 0.42f),
                            style = Stroke(
                                width = if (isPrimary) 2.2.dp.toPx() else 1.4.dp.toPx(),
                                join = StrokeJoin.Round,
                                pathEffect = if (isPrimary) {
                                    null
                                } else {
                                    PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                                }
                            )
                        )

                        // Subtle vertex ticks on the primary floor plane hull
                        if (isPrimary) {
                            poly.forEach { vertex ->
                                drawCircle(
                                    color = fillColor.copy(alpha = 0.85f),
                                    radius = 3.dp.toPx(),
                                    center = Offset(vertex.x, vertex.y)
                                )
                            }
                        }
                    }
                }

                // Draw ground-projected circular alignment pad under the reticle when locked on floor
                val floorRing = selection.reticleFloorRing
                if (floorRing.size >= 8) {
                    val ringPath = Path().apply {
                        moveTo(floorRing.first().x, floorRing.first().y)
                        for (i in 1 until floorRing.size) {
                            lineTo(floorRing[i].x, floorRing[i].y)
                        }
                        close()
                    }
                    drawPath(
                        path = ringPath,
                        color = PrecisionGreen.copy(alpha = 0.14f + pulse * 0.06f)
                    )
                    drawPath(
                        path = ringPath,
                        color = PrecisionGreen.copy(alpha = 0.88f),
                        style = Stroke(
                            width = 2.dp.toPx(),
                            pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
                        )
                    )
                }

                // Visual alignment cue based on FloorAlignmentState
                when (selection.alignmentState) {
                    FloorAlignmentState.SEARCHING -> {
                        // Animated radar sweep ring around screen center encouraging floor scan
                        val radius = 58.dp.toPx() + pulse * 10.dp.toPx()
                        drawCircle(
                            color = ArchitectAmber.copy(alpha = 0.28f),
                            radius = radius,
                            center = center,
                            style = Stroke(
                                width = 1.8.dp.toPx(),
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f))
                            )
                        )
                        val sweepRad = Math.toRadians(sweepAngle.toDouble())
                        val dotOffset = Offset(
                            x = center.x + (cos(sweepRad) * radius).toFloat(),
                            y = center.y + (sin(sweepRad) * radius).toFloat()
                        )
                        drawCircle(
                            color = ArchitectAmber,
                            radius = 4.dp.toPx(),
                            center = dotOffset
                        )
                    }

                    FloorAlignmentState.FLOOR_DETECTED -> {
                        // If a floor plane is visible off-center, draw a subtle directional chevron guiding aim
                        val floorCenter: ScreenPoint2D? = selection.primaryFloor?.centerScreen
                        if (floorCenter != null) {
                            val dx = floorCenter.x - center.x
                            val dy = floorCenter.y - center.y
                            val dist = hypot(dx, dy)
                            if (dist > 72.dp.toPx()) {
                                val angle = atan2(dy, dx)
                                val guideRadius = 56.dp.toPx()
                                val tip = Offset(
                                    x = center.x + cos(angle) * guideRadius,
                                    y = center.y + sin(angle) * guideRadius
                                )
                                val wing1 = Offset(
                                    x = tip.x - cos(angle - 0.55f) * 14.dp.toPx(),
                                    y = tip.y - sin(angle - 0.55f) * 14.dp.toPx()
                                )
                                val wing2 = Offset(
                                    x = tip.x - cos(angle + 0.55f) * 14.dp.toPx(),
                                    y = tip.y - sin(angle + 0.55f) * 14.dp.toPx()
                                )
                                drawLine(
                                    color = LaserCyan,
                                    start = wing1,
                                    end = tip,
                                    strokeWidth = 2.5.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                                drawLine(
                                    color = LaserCyan,
                                    start = wing2,
                                    end = tip,
                                    strokeWidth = 2.5.dp.toPx(),
                                    cap = StrokeCap.Round
                                )
                            }
                        }
                    }

                    FloorAlignmentState.ALIGNED_READY -> {
                        // Crisp horizontal level ticks flanking the reticle confirming floor alignment
                        val tickGap = 36.dp.toPx()
                        val tickLen = 10.dp.toPx()
                        drawLine(
                            color = PrecisionGreen.copy(alpha = 0.85f),
                            start = Offset(center.x - tickGap - tickLen, center.y),
                            end = Offset(center.x - tickGap, center.y),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                        drawLine(
                            color = PrecisionGreen.copy(alpha = 0.85f),
                            start = Offset(center.x + tickGap, center.y),
                            end = Offset(center.x + tickGap + tickLen, center.y),
                            strokeWidth = 2.dp.toPx(),
                            cap = StrokeCap.Round
                        )
                    }
                }
            }
        }

        // 2. Compact Material Design 3 Floor Alignment Status Pill (anchored cleanly above bottom sheet)
        FloorAlignmentStatusPill(
            selection = selection,
            unitSystem = unitSystem,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 178.dp, start = 16.dp, end = 16.dp)
        )
    }
}

@Composable
private fun FloorAlignmentStatusPill(
    selection: FloorPlaneSelection,
    unitSystem: UnitSystem,
    modifier: Modifier = Modifier
) {
    val accentColor: Color
    val icon = when (selection.alignmentState) {
        FloorAlignmentState.SEARCHING -> {
            accentColor = ArchitectAmber
            Icons.Default.Radar
        }
        FloorAlignmentState.FLOOR_DETECTED -> {
            accentColor = LaserCyan
            Icons.Default.MyLocation
        }
        FloorAlignmentState.ALIGNED_READY -> {
            accentColor = PrecisionGreen
            Icons.Default.CheckCircle
        }
    }

    val titleText = when (selection.alignmentState) {
        FloorAlignmentState.SEARCHING -> stringResource(R.string.ar_floor_searching_title)
        FloorAlignmentState.FLOOR_DETECTED -> stringResource(R.string.ar_floor_detected_title)
        FloorAlignmentState.ALIGNED_READY -> stringResource(
            R.string.ar_floor_locked_title,
            FloorplanGeometry.formatArea(selection.totalFloorAreaSqMeters, unitSystem)
        )
    }

    val subtitleText = when (selection.alignmentState) {
        FloorAlignmentState.SEARCHING -> {
            if (selection.cameraTiltDownDegrees < 18f) {
                stringResource(R.string.ar_floor_tilt_down_hint)
            } else {
                stringResource(R.string.ar_floor_pan_slowly_hint)
            }
        }
        FloorAlignmentState.FLOOR_DETECTED -> stringResource(R.string.ar_floor_aim_hint)
        FloorAlignmentState.ALIGNED_READY -> stringResource(
            R.string.ar_floor_locked_hint,
            selection.floorPlanes.size
        )
    }

    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = 0.90f),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, accentColor.copy(alpha = 0.55f)),
        tonalElevation = 3.dp,
        modifier = modifier.testTag("ar_floor_alignment_pill")
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(20.dp)
            )
            Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    text = titleText,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    text = subtitleText,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                LinearProgressIndicator(
                    progress = { selection.alignmentProgress.coerceIn(0f, 1f) },
                    color = accentColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.width(168.dp)
                )
            }
        }
    }
}

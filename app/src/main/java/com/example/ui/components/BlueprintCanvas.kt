package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import com.example.domain.DoorSwing
import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.OpeningType
import com.example.domain.Point2D
import com.example.domain.Room
import com.example.domain.SharedBoundaryAlignmentEngine
import com.example.domain.SnapGuide
import com.example.domain.UnitSystem
import com.example.domain.isDoor
import com.example.ui.theme.ArchitectAmber
import com.example.ui.theme.JetBrainsMonoFontFamily
import com.example.ui.theme.LaserCyan
import com.example.ui.theme.PrecisionTeal
import com.example.ui.theme.SpaceGroteskFontFamily
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.min

private val RoomFillPaletteDark = listOf(
    Color(0x2838BDF8),
    Color(0x282DD4BF),
    Color(0x28818CF8),
    Color(0x28F59E0B),
    Color(0x2834D399),
    Color(0x28F472B6)
)

private val RoomFillPaletteLight = listOf(
    Color(0x240284C7),
    Color(0x240D9488),
    Color(0x244F46E5),
    Color(0x24D97706),
    Color(0x24059669),
    Color(0x24DB2777)
)

/**
 * Interactive 2D Architectural Blueprint CAD Canvas supporting pinch-zoom, pan,
 * room/wall hit-testing, magnetic room dragging with live snap guide lines,
 * double-line walls, architectural doors with swing arcs, triple-line windows,
 * and live measurement labels.
 */
@Composable
fun BlueprintCanvas(
    project: FloorplanProject,
    unitSystem: UnitSystem,
    darkMode: Boolean,
    interactive: Boolean = true,
    isDragRoomMode: Boolean = false,
    selectedRoomId: String? = null,
    selectedWallIndex: Int? = null,
    snapGuides: List<SnapGuide> = emptyList(),
    onSelectRoomWall: (roomId: String?, wallIndex: Int?) -> Unit = { _, _ -> },
    onDragRoom: (roomId: String, deltaWorldX: Double, deltaWorldY: Double) -> Unit = { _, _, _ -> },
    onEndDragRoom: () -> Unit = {},
    modifier: Modifier = Modifier
) {
    val textMeasurer = rememberTextMeasurer()
    var canvasSize by remember { mutableStateOf(IntSize.Zero) }
    var userZoom by remember(project.id) { mutableFloatStateOf(1f) }
    var panOffset by remember(project.id) { mutableStateOf(Offset.Zero) }

    val latestProject by rememberUpdatedState(project)
    val latestSelectedRoomId by rememberUpdatedState(selectedRoomId)
    val latestDragMode by rememberUpdatedState(isDragRoomMode)

    val bounds = remember(project) { FloorplanGeometry.projectBounds(project) }
    val sharedBoundaries = remember(project.rooms) {
        if (project.rooms.size >= 2) {
            SharedBoundaryAlignmentEngine.detectAllActiveSharedBoundaries(project.rooms)
        } else {
            emptyList()
        }
    }
    val basePxPerMeter = remember(bounds, canvasSize) {
        if (canvasSize.width == 0 || canvasSize.height == 0) 60f
        else {
            val padM = if (interactive) 2.4 else 1.0
            val wM = (bounds.width + padM * 2).coerceAtLeast(2.5)
            val hM = (bounds.height + padM * 2).coerceAtLeast(2.5)
            min(canvasSize.width / wM.toFloat(), canvasSize.height / hM.toFloat()).coerceIn(12f, 220f)
        }
    }
    val pxPerMeter = (basePxPerMeter * userZoom).coerceIn(14f, 450f)
    val latestPxPerMeter by rememberUpdatedState(pxPerMeter)
    val latestBounds by rememberUpdatedState(bounds)

    fun worldToScreen(pt: Point2D, size: Size): Offset {
        val cx = size.width * 0.5f + panOffset.x
        val cy = size.height * 0.5f + panOffset.y
        return Offset(
            x = cx + ((pt.x - bounds.centerX) * pxPerMeter).toFloat(),
            y = cy + ((pt.y - bounds.centerY) * pxPerMeter).toFloat()
        )
    }

    fun screenToWorld(offset: Offset): Point2D {
        val cx = canvasSize.width * 0.5f + panOffset.x
        val cy = canvasSize.height * 0.5f + panOffset.y
        return Point2D(
            x = (offset.x - cx) / latestPxPerMeter.toDouble() + latestBounds.centerX,
            y = (offset.y - cy) / latestPxPerMeter.toDouble() + latestBounds.centerY
        )
    }

    val bgColor = if (darkMode) Color(0xFF0A1020) else Color(0xFFF8FAFC)
    val majorGridColor = if (darkMode) Color(0xFF1A2945) else Color(0xFFE2E8F0)
    val minorGridColor = if (darkMode) Color(0xFF111C31) else Color(0xFFF1F5F9)
    val wallColor = if (darkMode) Color(0xFFE2E8F0) else Color(0xFF0F172A)
    val wallSelectedColor = LaserCyan
    val doorColor = ArchitectAmber
    val windowColor = if (darkMode) Color(0xFF38BDF8) else Color(0xFF0284C7)
    val dimTextColor = if (darkMode) Color(0xFF94A3B8) else Color(0xFF475569)
    val labelPrimaryColor = if (darkMode) Color(0xFFF8FAFC) else Color(0xFF0F172A)

    val gestureModifier = if (interactive) {
        Modifier
            .pointerInput(Unit) {
                detectTapGestures { tapOffset ->
                    val worldTap = screenToWorld(tapOffset)
                    val wallHitThresholdM = (22f / latestPxPerMeter).toDouble().coerceIn(0.15, 0.55)

                    // First check if user tapped near a specific wall of any room
                    var hitRoomId: String? = null
                    var hitWallIdx: Int? = null
                    var bestDist = wallHitThresholdM

                    for (room in latestProject.rooms) {
                        for (wall in FloorplanGeometry.worldWalls(room)) {
                            val d = FloorplanGeometry.pointToSegmentDistance(worldTap, wall.start, wall.end)
                            if (d < bestDist) {
                                bestDist = d
                                hitRoomId = room.id
                                hitWallIdx = wall.wallIndex
                            }
                        }
                    }

                    if (hitRoomId != null) {
                        onSelectRoomWall(hitRoomId, hitWallIdx)
                    } else {
                        // Check if tap is inside a room polygon
                        val insideRoom = latestProject.rooms.firstOrNull { room ->
                            FloorplanGeometry.isPointInsidePolygon(worldTap, FloorplanGeometry.worldCorners(room))
                        }
                        onSelectRoomWall(insideRoom?.id, null)
                    }
                }
            }
            .pointerInput(isDragRoomMode, selectedRoomId) {
                if (latestDragMode && latestSelectedRoomId != null) {
                    detectDragGestures(
                        onDragEnd = { onEndDragRoom() },
                        onDragCancel = { onEndDragRoom() }
                    ) { change, dragAmount ->
                        change.consume()
                        val rid = latestSelectedRoomId ?: return@detectDragGestures
                        onDragRoom(
                            rid,
                            dragAmount.x / latestPxPerMeter.toDouble(),
                            dragAmount.y / latestPxPerMeter.toDouble()
                        )
                    }
                } else {
                    detectTransformGestures { _, pan, zoom, _ ->
                        userZoom = (userZoom * zoom).coerceIn(0.45f, 4.5f)
                        panOffset += pan
                    }
                }
            }
    } else {
        Modifier
    }

    Box(
        modifier = modifier
            .background(bgColor)
            .onSizeChanged { canvasSize = it }
            .then(gestureModifier)
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            // 1. Draw Architectural Blueprint Grid
            if (interactive) {
                val minWorld = screenToWorld(Offset.Zero)
                val maxWorld = screenToWorld(Offset(size.width, size.height))
                val step = if (pxPerMeter > 45f) 0.5 else 1.0
                val startX = floor(minWorld.x / step) * step
                val endX = ceil(maxWorld.x / step) * step
                val startY = floor(minWorld.y / step) * step
                val endY = ceil(maxWorld.y / step) * step

                var gx = startX
                while (gx <= endX) {
                    val isMajor = kotlin.math.abs(gx - kotlin.math.round(gx)) < 0.01
                    val sx = worldToScreen(Point2D(gx, 0.0), size).x
                    drawLine(
                        color = if (isMajor) majorGridColor else minorGridColor,
                        start = Offset(sx, 0f),
                        end = Offset(sx, size.height),
                        strokeWidth = if (isMajor) 1.2f else 0.7f
                    )
                    gx += step
                }
                var gy = startY
                while (gy <= endY) {
                    val isMajor = kotlin.math.abs(gy - kotlin.math.round(gy)) < 0.01
                    val sy = worldToScreen(Point2D(0.0, gy), size).y
                    drawLine(
                        color = if (isMajor) majorGridColor else minorGridColor,
                        start = Offset(0f, sy),
                        end = Offset(size.width, sy),
                        strokeWidth = if (isMajor) 1.2f else 0.7f
                    )
                    gy += step
                }
            }

            // 2. Draw Each Room
            val palette = if (darkMode) RoomFillPaletteDark else RoomFillPaletteLight
            for (room in project.rooms) {
                val isSelectedRoom = room.id == selectedRoomId
                drawRoomOnCanvas(
                    room = room,
                    isSelectedRoom = isSelectedRoom,
                    selectedWallIndex = if (isSelectedRoom) selectedWallIndex else null,
                    fillColor = palette[room.colorIndex % palette.size],
                    wallColor = if (isSelectedRoom) wallSelectedColor else wallColor,
                    doorColor = doorColor,
                    windowColor = windowColor,
                    dimTextColor = dimTextColor,
                    labelColor = labelPrimaryColor,
                    pxPerMeter = pxPerMeter,
                    unitSystem = unitSystem,
                    showLabels = interactive,
                    textMeasurer = textMeasurer,
                    worldToScreen = { pt -> worldToScreen(pt, size) }
                )
            }

            // 2.5 Highlight Automatically Detected Shared Walls between aligned rooms
            if (interactive && sharedBoundaries.isNotEmpty()) {
                for (boundary in sharedBoundaries) {
                    val s = worldToScreen(boundary.sharedSegmentStart, size)
                    val e = worldToScreen(boundary.sharedSegmentEnd, size)
                    drawLine(
                        color = PrecisionTeal.copy(alpha = 0.72f),
                        start = s,
                        end = e,
                        strokeWidth = 4.5f,
                        cap = StrokeCap.Round
                    )
                    drawCircle(color = PrecisionTeal, radius = 4f, center = s)
                    drawCircle(color = PrecisionTeal, radius = 4f, center = e)
                }
            }

            // 3. Draw Live Magnetic Alignment Snap Guides
            for (guide in snapGuides) {
                val s = worldToScreen(guide.start, size)
                val e = worldToScreen(guide.end, size)
                drawLine(
                    color = PrecisionTeal,
                    start = s,
                    end = e,
                    strokeWidth = 3.5f,
                    pathEffect = PathEffect.dashPathEffect(floatArrayOf(12f, 8f))
                )
                drawCircle(color = PrecisionTeal, radius = 6f, center = s)
                drawCircle(color = PrecisionTeal, radius = 6f, center = e)
            }
        }
    }
}

private fun DrawScope.drawRoomOnCanvas(
    room: Room,
    isSelectedRoom: Boolean,
    selectedWallIndex: Int?,
    fillColor: Color,
    wallColor: Color,
    doorColor: Color,
    windowColor: Color,
    dimTextColor: Color,
    labelColor: Color,
    pxPerMeter: Float,
    unitSystem: UnitSystem,
    showLabels: Boolean,
    textMeasurer: TextMeasurer,
    worldToScreen: (Point2D) -> Offset
) {
    val worldPts = FloorplanGeometry.worldCorners(room)
    if (worldPts.size < 3) return

    // Room floor fill
    val path = Path().apply {
        val first = worldToScreen(worldPts[0])
        moveTo(first.x, first.y)
        for (i in 1 until worldPts.size) {
            val pt = worldToScreen(worldPts[i])
            lineTo(pt.x, pt.y)
        }
        close()
    }
    drawPath(path = path, color = if (isSelectedRoom) fillColor.copy(alpha = 0.35f) else fillColor)

    val walls = FloorplanGeometry.worldWalls(room)
    val wallStrokePx = (room.wallThicknessMeters * pxPerMeter).toFloat().coerceIn(if (showLabels) 5f else 2.5f, 18f)

    for (wall in walls) {
        val isWallSelected = selectedWallIndex == wall.wallIndex
        val activeWallColor = if (isWallSelected) ArchitectAmber else wallColor
        val openings = room.openings
            .filter { it.wallIndex == wall.wallIndex }
            .sortedBy { it.positionRatio }

        val ux = (wall.end.x - wall.start.x) / wall.lengthMeters
        val uy = (wall.end.y - wall.start.y) / wall.lengthMeters

        var cursor = 0.0
        for (op in openings) {
            val halfW = (op.widthMeters * 0.5).coerceAtMost(wall.lengthMeters * 0.45)
            val centerD = (op.positionRatio * wall.lengthMeters).coerceIn(halfW, wall.lengthMeters - halfW)
            val s = (centerD - halfW).coerceAtLeast(cursor)
            val e = (centerD + halfW).coerceAtMost(wall.lengthMeters)

            if (s > cursor + 0.01) {
                drawLine(
                    color = activeWallColor,
                    start = worldToScreen(Point2D(wall.start.x + ux * cursor, wall.start.y + uy * cursor)),
                    end = worldToScreen(Point2D(wall.start.x + ux * s, wall.start.y + uy * s)),
                    strokeWidth = wallStrokePx,
                    cap = StrokeCap.Square
                )
            }

            // Draw Door or Window symbol
            val sp = Point2D(wall.start.x + ux * s, wall.start.y + uy * s)
            val ep = Point2D(wall.start.x + ux * e, wall.start.y + uy * e)
            val span = (e - s).coerceAtLeast(0.1)

            if (op.type.isDoor()) {
                val inward = op.swing == DoorSwing.INWARD_LEFT || op.swing == DoorSwing.INWARD_RIGHT
                val hingeAtStart = op.swing == DoorSwing.INWARD_LEFT || op.swing == DoorSwing.OUTWARD_LEFT
                val dirN = if (inward) -1.0 else 1.0

                when (op.type) {
                    OpeningType.SLIDING_DOOR -> {
                        val mp = Point2D((sp.x + ep.x) * 0.5, (sp.y + ep.y) * 0.5)
                        val off = 0.045
                        drawLine(
                            color = doorColor,
                            start = worldToScreen(Point2D(sp.x + wall.normalX * off, sp.y + wall.normalY * off)),
                            end = worldToScreen(Point2D(mp.x + wall.normalX * off, mp.y + wall.normalY * off)),
                            strokeWidth = 3f
                        )
                        drawLine(
                            color = doorColor,
                            start = worldToScreen(Point2D(mp.x - wall.normalX * off, mp.y - wall.normalY * off)),
                            end = worldToScreen(Point2D(ep.x - wall.normalX * off, ep.y - wall.normalY * off)),
                            strokeWidth = 3f
                        )
                    }
                    OpeningType.DOUBLE_DOOR -> {
                        val half = span * 0.5
                        drawComposeDoorLeaf(
                            worldToScreen(sp),
                            worldToScreen(Point2D(sp.x + ux * half, sp.y + uy * half)),
                            worldToScreen(Point2D(sp.x + wall.normalX * dirN * half, sp.y + wall.normalY * dirN * half)),
                            (half * pxPerMeter).toFloat(),
                            doorColor
                        )
                        drawComposeDoorLeaf(
                            worldToScreen(ep),
                            worldToScreen(Point2D(ep.x - ux * half, ep.y - uy * half)),
                            worldToScreen(Point2D(ep.x + wall.normalX * dirN * half, ep.y + wall.normalY * dirN * half)),
                            (half * pxPerMeter).toFloat(),
                            doorColor
                        )
                    }
                    else -> {
                        val hp = if (hingeAtStart) sp else ep
                        val cp = if (hingeAtStart) ep else sp
                        val opTip = Point2D(hp.x + wall.normalX * dirN * span, hp.y + wall.normalY * dirN * span)
                        drawComposeDoorLeaf(
                            worldToScreen(hp),
                            worldToScreen(cp),
                            worldToScreen(opTip),
                            (span * pxPerMeter).toFloat(),
                            doorColor
                        )
                    }
                }
            } else {
                // Architectural triple-line window
                for (f in listOf(-0.35, 0.0, 0.35)) {
                    val ox = wall.normalX * room.wallThicknessMeters * f
                    val oy = wall.normalY * room.wallThicknessMeters * f
                    drawLine(
                        color = windowColor,
                        start = worldToScreen(Point2D(sp.x + ox, sp.y + oy)),
                        end = worldToScreen(Point2D(ep.x + ox, ep.y + oy)),
                        strokeWidth = if (f == 0.0) 2.5f else 1.5f
                    )
                }
            }

            cursor = e
        }

        if (wall.lengthMeters > cursor + 0.01) {
            drawLine(
                color = activeWallColor,
                start = worldToScreen(Point2D(wall.start.x + ux * cursor, wall.start.y + uy * cursor)),
                end = worldToScreen(wall.end),
                strokeWidth = wallStrokePx,
                cap = StrokeCap.Square
            )
        }

        // Draw external wall length label
        if (showLabels && wall.lengthMeters * pxPerMeter > 36f) {
            val dimOffsetM = room.wallThicknessMeters + 0.30
            val midWorld = Point2D(
                (wall.start.x + wall.end.x) * 0.5 + wall.normalX * dimOffsetM,
                (wall.start.y + wall.end.y) * 0.5 + wall.normalY * dimOffsetM
            )
            val midPx = worldToScreen(midWorld)
            val sPx = worldToScreen(wall.start)
            val ePx = worldToScreen(wall.end)
            var deg = Math.toDegrees(atan2((ePx.y - sPx.y).toDouble(), (ePx.x - sPx.x).toDouble())).toFloat()
            if (deg > 90f || deg < -90f) deg += 180f

            val dimLabel = FloorplanGeometry.formatLength(wall.lengthMeters, unitSystem)
            val measured = textMeasurer.measure(
                text = dimLabel,
                style = TextStyle(
                    fontFamily = JetBrainsMonoFontFamily,
                    fontSize = 10.sp,
                    fontWeight = if (isWallSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isWallSelected) ArchitectAmber else dimTextColor
                )
            )
            rotate(degrees = deg, pivot = midPx) {
                drawText(
                    textLayoutResult = measured,
                    topLeft = Offset(midPx.x - measured.size.width * 0.5f, midPx.y - measured.size.height * 0.5f)
                )
            }
        }
    }

    // Corner node markers when room is selected
    if (showLabels && isSelectedRoom) {
        for (pt in worldPts) {
            val s = worldToScreen(pt)
            drawCircle(color = LaserCyan, radius = 5.5f, center = s)
            drawCircle(color = Color(0xFF0A1020), radius = 2.5f, center = s)
        }
    }

    // Centered room name + area
    if (showLabels) {
        val center = worldToScreen(FloorplanGeometry.centroid(worldPts))
        val titleLayout = textMeasurer.measure(
            text = room.name,
            style = TextStyle(
                fontFamily = SpaceGroteskFontFamily,
                fontSize = 13.sp,
                fontWeight = FontWeight.Bold,
                color = labelColor
            )
        )
        val areaLayout = textMeasurer.measure(
            text = FloorplanGeometry.formatArea(FloorplanGeometry.areaSqMeters(room), unitSystem),
            style = TextStyle(
                fontFamily = JetBrainsMonoFontFamily,
                fontSize = 11.sp,
                fontWeight = FontWeight.Medium,
                color = LaserCyan
            )
        )
        drawText(
            textLayoutResult = titleLayout,
            topLeft = Offset(center.x - titleLayout.size.width * 0.5f, center.y - titleLayout.size.height)
        )
        drawText(
            textLayoutResult = areaLayout,
            topLeft = Offset(center.x - areaLayout.size.width * 0.5f, center.y + 2f)
        )
    }
}

private fun DrawScope.drawComposeDoorLeaf(
    hinge: Offset,
    closedTip: Offset,
    openTip: Offset,
    radiusPx: Float,
    color: Color
) {
    drawLine(color = color, start = hinge, end = openTip, strokeWidth = 3f, cap = StrokeCap.Round)
    if (radiusPx < 4f) return
    val aClosed = Math.toDegrees(atan2((closedTip.y - hinge.y).toDouble(), (closedTip.x - hinge.x).toDouble())).toFloat()
    val aOpen = Math.toDegrees(atan2((openTip.y - hinge.y).toDouble(), (openTip.x - hinge.x).toDouble())).toFloat()
    var sweep = aOpen - aClosed
    while (sweep > 180f) sweep -= 360f
    while (sweep < -180f) sweep += 360f
    drawArc(
        color = color.copy(alpha = 0.7f),
        startAngle = aClosed,
        sweepAngle = sweep,
        useCenter = false,
        topLeft = Offset(hinge.x - radiusPx, hinge.y - radiusPx),
        size = Size(radiusPx * 2f, radiusPx * 2f),
        style = Stroke(
            width = 1.6f,
            pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f))
        )
    )
}

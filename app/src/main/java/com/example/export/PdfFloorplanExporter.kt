package com.example.export

import android.graphics.Canvas
import android.graphics.Color
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import com.example.domain.DoorSwing
import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.OpeningType
import com.example.domain.Point2D
import com.example.domain.Room
import com.example.domain.UnitSystem
import com.example.domain.WallOpening
import com.example.domain.WallSegment
import com.example.domain.isDoor
import java.io.OutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.ceil
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.min
import kotlin.math.sin

/**
 * Standard architectural scales for exact to-scale PDF rendering on A4 paper.
 */
enum class PdfScaleMode(val label: String, val fixedDenominator: Int?) {
    AUTO_STANDARD("Auto Scale", null),
    SCALE_1_50("1:50", 50),
    SCALE_1_75("1:75", 75),
    SCALE_1_100("1:100", 100),
    SCALE_1_150("1:150", 150),
    SCALE_1_200("1:200", 200)
}

data class PdfExportOptions(
    val scaleMode: PdfScaleMode = PdfScaleMode.AUTO_STANDARD,
    val showGrid: Boolean = true,
    val showDimensions: Boolean = true,
    val showOpeningTags: Boolean = true
)

data class PdfRenderMetadata(
    val scaleDenominator: Int,
    val pointsPerMeter: Float,
    val doorCount: Int,
    val windowCount: Int,
    val roomCount: Int
)

/**
 * Architectural PDF generation utility using Android's native vector [PdfDocument].
 *
 * Draws multi-room floorplans strictly to true architectural scale (72 pt/in = 2834.64567 pt/m)
 * on A4 Landscape sheets, including poché double-line walls, hinged/double/sliding door symbols
 * with swing arcs, triple-line window mullions, architectural dimension ticks, north arrow,
 * graphic scale bar, legend, and room/opening schedule title block.
 */
object PdfFloorplanExporter {

    const val PAGE_WIDTH_PT = 842 // A4 Landscape width (297 mm)
    const val PAGE_HEIGHT_PT = 595 // A4 Landscape height (210 mm)
    const val POINTS_PER_METER_1_TO_1 = 2834.64567 // 72 pt / 0.0254 m

    private val STANDARD_SCALES = listOf(20, 25, 50, 75, 100, 125, 150, 200, 250, 300, 500)

    private const val MARGIN_PT = 24f
    private const val TITLE_BLOCK_WIDTH_PT = 202f

    /**
     * Computes the exact standard architectural scale denominator (e.g., 50 for 1:50, 100 for 1:100)
     * that fits [project] inside the A4 drawing viewport with clean dimension margins.
     */
    fun computeExactScaleDenominator(
        project: FloorplanProject,
        scaleMode: PdfScaleMode = PdfScaleMode.AUTO_STANDARD
    ): Int {
        scaleMode.fixedDenominator?.let { return it }

        val drawWidthPt = (PAGE_WIDTH_PT - MARGIN_PT * 2 - TITLE_BLOCK_WIDTH_PT - 20f).toDouble()
        val drawHeightPt = (PAGE_HEIGHT_PT - MARGIN_PT * 2 - 24f).toDouble()
        val bounds = FloorplanGeometry.projectBounds(project)
        val padMeters = 1.6 // space for exterior wall dimensions & scale bar
        val requiredW = (bounds.width + padMeters * 2).coerceAtLeast(2.0)
        val requiredH = (bounds.height + padMeters * 2).coerceAtLeast(2.0)

        val maxPtPerMeter = min(drawWidthPt / requiredW, drawHeightPt / requiredH)
        val minDenominator = POINTS_PER_METER_1_TO_1 / maxPtPerMeter.coerceAtLeast(1.0)

        return STANDARD_SCALES.firstOrNull { it >= minDenominator }
            ?: (ceil(minDenominator / 50.0).toInt() * 50).coerceAtLeast(500)
    }

    /**
     * Renders the scaled architectural floorplan PDF into [outputStream] and returns the scale & count metadata.
     */
    fun exportToStream(
        project: FloorplanProject,
        unitSystem: UnitSystem,
        outputStream: OutputStream,
        options: PdfExportOptions = PdfExportOptions()
    ): PdfRenderMetadata {
        val scaleDenom = computeExactScaleDenominator(project, options.scaleMode)
        val ptPerMeter = (POINTS_PER_METER_1_TO_1 / scaleDenom.toDouble()).toFloat()

        val doc = PdfDocument()
        val pageInfo = PdfDocument.PageInfo.Builder(PAGE_WIDTH_PT, PAGE_HEIGHT_PT, 1).create()
        val page = doc.startPage(pageInfo)

        val counts = drawBlueprintPage(page.canvas, project, unitSystem, scaleDenom, ptPerMeter, options)

        doc.finishPage(page)
        doc.writeTo(outputStream)
        doc.close()

        return PdfRenderMetadata(
            scaleDenominator = scaleDenom,
            pointsPerMeter = ptPerMeter,
            doorCount = counts.first,
            windowCount = counts.second,
            roomCount = project.rooms.size
        )
    }

    private fun drawBlueprintPage(
        canvas: Canvas,
        project: FloorplanProject,
        unitSystem: UnitSystem,
        scaleDenom: Int,
        ptPerMeter: Float,
        options: PdfExportOptions
    ): Pair<Int, Int> {
        canvas.drawColor(Color.parseColor("#FAFBFD"))

        val drawRect = RectF(
            MARGIN_PT + 6f,
            MARGIN_PT + 6f,
            PAGE_WIDTH_PT - MARGIN_PT - TITLE_BLOCK_WIDTH_PT - 10f,
            PAGE_HEIGHT_PT - MARGIN_PT - 6f
        )
        val titleRect = RectF(
            PAGE_WIDTH_PT - MARGIN_PT - TITLE_BLOCK_WIDTH_PT,
            MARGIN_PT + 6f,
            PAGE_WIDTH_PT - MARGIN_PT - 6f,
            PAGE_HEIGHT_PT - MARGIN_PT - 6f
        )

        // Outer architectural sheet double-border
        val borderPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
        }
        canvas.drawRect(MARGIN_PT, MARGIN_PT, PAGE_WIDTH_PT - MARGIN_PT, PAGE_HEIGHT_PT - MARGIN_PT, borderPaint)
        borderPaint.strokeWidth = 0.65f
        canvas.drawRect(MARGIN_PT + 4f, MARGIN_PT + 4f, PAGE_WIDTH_PT - MARGIN_PT - 4f, PAGE_HEIGHT_PT - MARGIN_PT - 4f, borderPaint)

        val bounds = FloorplanGeometry.projectBounds(project)
        val worldCx = bounds.centerX
        val worldCy = bounds.centerY
        val pageCx = drawRect.centerX()
        val pageCy = drawRect.centerY()

        fun toX(wx: Double): Float = pageCx + ((wx - worldCx) * ptPerMeter).toFloat()
        fun toY(wy: Double): Float = pageCy + ((wy - worldCy) * ptPerMeter).toFloat()

        // Track numbered doors & windows across the floorplan for schedule & tags
        var doorSeq = 0
        var windowSeq = 0
        val openingSchedule = mutableListOf<String>()

        canvas.save()
        canvas.clipRect(drawRect)

        // 1. Optional scaled engineering grid (1m or 1ft spacing)
        if (options.showGrid) {
            val gridStepMeters = if (unitSystem == UnitSystem.IMPERIAL) 1.0 / FloorplanGeometry.METERS_TO_FEET else 1.0
            val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.parseColor("#E6ECF4")
                strokeWidth = 0.55f
            }
            val minGx = floor((bounds.minX - 6.0) / gridStepMeters).toInt()
            val maxGx = ceil((bounds.maxX + 6.0) / gridStepMeters).toInt()
            val minGy = floor((bounds.minY - 6.0) / gridStepMeters).toInt()
            val maxGy = ceil((bounds.maxY + 6.0) / gridStepMeters).toInt()
            for (gx in minGx..maxGx) {
                val sx = toX(gx * gridStepMeters)
                if (sx in drawRect.left..drawRect.right) {
                    canvas.drawLine(sx, drawRect.top, sx, drawRect.bottom, gridPaint)
                }
            }
            for (gy in minGy..maxGy) {
                val sy = toY(gy * gridStepMeters)
                if (sy in drawRect.top..drawRect.bottom) {
                    canvas.drawLine(drawRect.left, sy, drawRect.right, sy, gridPaint)
                }
            }
        }

        // Architectural drafting paints
        val roomFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#F0F7FF")
            style = Paint.Style.FILL
        }
        val wallFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            style = Paint.Style.FILL
        }
        val wallOutlinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
        }
        val doorLeafPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#B45309")
            style = Paint.Style.STROKE
            strokeWidth = 1.6f
            strokeCap = Paint.Cap.ROUND
        }
        val doorArcPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#D97706")
            style = Paint.Style.STROKE
            strokeWidth = 0.85f
            pathEffect = DashPathEffect(floatArrayOf(3.5f, 2.5f), 0f)
        }
        val windowFramePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0284C7")
            style = Paint.Style.STROKE
            strokeWidth = 1.15f
        }
        val windowFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#E0F2FE")
            style = Paint.Style.FILL
        }
        val dimLinePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#475569")
            style = Paint.Style.STROKE
            strokeWidth = 0.65f
        }
        val dimTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 7.8f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.MONOSPACE
        }
        val tagBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            style = Paint.Style.FILL
        }
        val tagTextPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 6.8f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val roomNamePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 10.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val roomAreaPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0369A1")
            textSize = 8.5f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.MONOSPACE
        }

        // 2. Render each room polygon, double-line poché walls, doors, windows & dimensions
        for (room in project.rooms) {
            val worldPts = FloorplanGeometry.worldCorners(room)
            if (worldPts.size < 3) continue

            // Floor tint polygon
            val roomPoly = Path().apply {
                moveTo(toX(worldPts[0].x), toY(worldPts[0].y))
                for (i in 1 until worldPts.size) lineTo(toX(worldPts[i].x), toY(worldPts[i].y))
                close()
            }
            canvas.drawPath(roomPoly, roomFillPaint)

            val walls = FloorplanGeometry.worldWalls(room)
            val wallT = room.wallThicknessMeters.coerceIn(0.08, 0.50)

            for (wall in walls) {
                val openings = room.openings
                    .filter { it.wallIndex == wall.wallIndex }
                    .sortedBy { it.positionRatio }

                val ux = (wall.end.x - wall.start.x) / wall.lengthMeters
                val uy = (wall.end.y - wall.start.y) / wall.lengthMeters
                val nx = wall.normalX
                val ny = wall.normalY

                // Draw poché wall segments split around openings
                var cursor = 0.0
                for (op in openings) {
                    val halfW = (op.widthMeters * 0.5).coerceAtMost(wall.lengthMeters * 0.45)
                    val centerD = (op.positionRatio * wall.lengthMeters).coerceIn(halfW, wall.lengthMeters - halfW)
                    val s = (centerD - halfW).coerceAtLeast(cursor)
                    val e = (centerD + halfW).coerceAtMost(wall.lengthMeters)

                    if (s > cursor + 0.01) {
                        drawWallSegmentBox(
                            canvas = canvas,
                            start = Point2D(wall.start.x + ux * cursor, wall.start.y + uy * cursor),
                            end = Point2D(wall.start.x + ux * s, wall.start.y + uy * s),
                            nx = nx,
                            ny = ny,
                            thicknessM = wallT,
                            toX = ::toX,
                            toY = ::toY,
                            fillPaint = wallFillPaint,
                            strokePaint = wallOutlinePaint
                        )
                    }

                    val sp = Point2D(wall.start.x + ux * s, wall.start.y + uy * s)
                    val ep = Point2D(wall.start.x + ux * e, wall.start.y + uy * e)
                    val span = (e - s).coerceAtLeast(0.1)

                    val tagCode: String
                    if (op.type.isDoor()) {
                        doorSeq++
                        tagCode = "D$doorSeq"
                        openingSchedule.add(
                            "$tagCode ${op.type.label.take(11)} ${FloorplanGeometry.formatLength(op.widthMeters, unitSystem)}"
                        )
                        drawArchitecturalDoor(
                            canvas = canvas,
                            sp = sp,
                            ep = ep,
                            ux = ux,
                            uy = uy,
                            nx = nx,
                            ny = ny,
                            span = span,
                            thicknessM = wallT,
                            opening = op,
                            ptPerMeter = ptPerMeter,
                            toX = ::toX,
                            toY = ::toY,
                            leafPaint = doorLeafPaint,
                            arcPaint = doorArcPaint,
                            jambPaint = wallOutlinePaint
                        )
                    } else {
                        windowSeq++
                        tagCode = "W$windowSeq"
                        openingSchedule.add(
                            "$tagCode ${op.type.label.take(11)} ${FloorplanGeometry.formatLength(op.widthMeters, unitSystem)}"
                        )
                        drawArchitecturalWindow(
                            canvas = canvas,
                            sp = sp,
                            ep = ep,
                            nx = nx,
                            ny = ny,
                            thicknessM = wallT,
                            toX = ::toX,
                            toY = ::toY,
                            fillPaint = windowFillPaint,
                            framePaint = windowFramePaint
                        )
                    }

                    // Draw small opening callout tag (D1 / W1)
                    if (options.showOpeningTags) {
                        val tagPos = Point2D(
                            (sp.x + ep.x) * 0.5 + nx * (wallT + 0.16),
                            (sp.y + ep.y) * 0.5 + ny * (wallT + 0.16)
                        )
                        val tx = toX(tagPos.x)
                        val ty = toY(tagPos.y)
                        val pill = RectF(tx - 9f, ty - 5.5f, tx + 9f, ty + 4.5f)
                        canvas.drawRoundRect(pill, 2.5f, 2.5f, tagBgPaint)
                        val borderColor = if (op.type.isDoor()) Color.parseColor("#B45309") else Color.parseColor("#0284C7")
                        tagTextPaint.color = borderColor
                        canvas.drawText(tagCode, tx, ty + 2f, tagTextPaint)
                    }

                    cursor = e
                }

                if (wall.lengthMeters > cursor + 0.01) {
                    drawWallSegmentBox(
                        canvas = canvas,
                        start = Point2D(wall.start.x + ux * cursor, wall.start.y + uy * cursor),
                        end = wall.end,
                        nx = nx,
                        ny = ny,
                        thicknessM = wallT,
                        toX = ::toX,
                        toY = ::toY,
                        fillPaint = wallFillPaint,
                        strokePaint = wallOutlinePaint
                    )
                }

                // 3. Architectural dimension line with witness lines & 45° tick marks
                if (options.showDimensions && wall.lengthMeters * ptPerMeter > 22f) {
                    drawArchitecturalDimension(
                        canvas = canvas,
                        wall = wall,
                        wallThicknessM = wallT,
                        unitSystem = unitSystem,
                        toX = ::toX,
                        toY = ::toY,
                        linePaint = dimLinePaint,
                        textPaint = dimTextPaint
                    )
                }
            }

            // Room name & area at centroid
            val center = FloorplanGeometry.centroid(worldPts)
            val rcx = toX(center.x)
            val rcy = toY(center.y)
            canvas.drawText(room.name, rcx, rcy - 2f, roomNamePaint)
            canvas.drawText(
                FloorplanGeometry.formatArea(FloorplanGeometry.areaSqMeters(room), unitSystem),
                rcx,
                rcy + 10f,
                roomAreaPaint
            )
        }

        // 4. Graphic Scale Bar (bottom-left) & North Arrow (top-right)
        drawGraphicScaleBar(canvas, drawRect.left + 16f, drawRect.bottom - 18f, ptPerMeter, scaleDenom, unitSystem)
        drawNorthArrow(canvas, drawRect.right - 26f, drawRect.top + 30f)

        canvas.restore()

        // 5. Right-Side Architectural Title Block + Room & Opening Schedules + Legend
        drawTitleBlock(
            canvas = canvas,
            rect = titleRect,
            project = project,
            unitSystem = unitSystem,
            scaleDenom = scaleDenom,
            doorCount = doorSeq,
            windowCount = windowSeq,
            openingSchedule = openingSchedule
        )

        return doorSeq to windowSeq
    }

    private fun drawWallSegmentBox(
        canvas: Canvas,
        start: Point2D,
        end: Point2D,
        nx: Double,
        ny: Double,
        thicknessM: Double,
        toX: (Double) -> Float,
        toY: (Double) -> Float,
        fillPaint: Paint,
        strokePaint: Paint
    ) {
        val p = Path().apply {
            moveTo(toX(start.x), toY(start.y))
            lineTo(toX(end.x), toY(end.y))
            lineTo(toX(end.x + nx * thicknessM), toY(end.y + ny * thicknessM))
            lineTo(toX(start.x + nx * thicknessM), toY(start.y + ny * thicknessM))
            close()
        }
        canvas.drawPath(p, fillPaint)
        canvas.drawPath(p, strokePaint)
    }

    private fun drawArchitecturalDoor(
        canvas: Canvas,
        sp: Point2D,
        ep: Point2D,
        ux: Double,
        uy: Double,
        nx: Double,
        ny: Double,
        span: Double,
        thicknessM: Double,
        opening: WallOpening,
        ptPerMeter: Float,
        toX: (Double) -> Float,
        toY: (Double) -> Float,
        leafPaint: Paint,
        arcPaint: Paint,
        jambPaint: Paint
    ) {
        // Jamb caps on both sides of the opening
        canvas.drawLine(toX(sp.x), toY(sp.y), toX(sp.x + nx * thicknessM), toY(sp.y + ny * thicknessM), jambPaint)
        canvas.drawLine(toX(ep.x), toY(ep.y), toX(ep.x + nx * thicknessM), toY(ep.y + ny * thicknessM), jambPaint)

        val inward = opening.swing == DoorSwing.INWARD_LEFT || opening.swing == DoorSwing.INWARD_RIGHT
        val hingeAtStart = opening.swing == DoorSwing.INWARD_LEFT || opening.swing == DoorSwing.OUTWARD_LEFT
        val dirN = if (inward) -1.0 else 1.0
        val hingeOffsetN = if (inward) 0.0 else thicknessM

        when (opening.type) {
            OpeningType.SLIDING_DOOR -> {
                val mx = (sp.x + ep.x) * 0.5
                val my = (sp.y + ep.y) * 0.5
                val o1 = thicknessM * 0.35
                val o2 = thicknessM * 0.65
                canvas.drawLine(
                    toX(sp.x + nx * o1), toY(sp.y + ny * o1),
                    toX(mx + ux * 0.05 + nx * o1), toY(my + uy * 0.05 + ny * o1),
                    leafPaint
                )
                canvas.drawLine(
                    toX(mx - ux * 0.05 + nx * o2), toY(my - uy * 0.05 + ny * o2),
                    toX(ep.x + nx * o2), toY(ep.y + ny * o2),
                    leafPaint
                )
            }
            OpeningType.DOUBLE_DOOR -> {
                val halfSpan = span * 0.5
                val lhX = sp.x + nx * hingeOffsetN
                val lhY = sp.y + ny * hingeOffsetN
                drawDoorLeafAndSwing(
                    canvas,
                    toX(lhX), toY(lhY),
                    toX(lhX + ux * halfSpan), toY(lhY + uy * halfSpan),
                    toX(lhX + nx * dirN * halfSpan), toY(lhY + ny * dirN * halfSpan),
                    (halfSpan * ptPerMeter).toFloat(),
                    leafPaint,
                    arcPaint
                )
                val rhX = ep.x + nx * hingeOffsetN
                val rhY = ep.y + ny * hingeOffsetN
                drawDoorLeafAndSwing(
                    canvas,
                    toX(rhX), toY(rhY),
                    toX(rhX - ux * halfSpan), toY(rhY - uy * halfSpan),
                    toX(rhX + nx * dirN * halfSpan), toY(rhY + ny * dirN * halfSpan),
                    (halfSpan * ptPerMeter).toFloat(),
                    leafPaint,
                    arcPaint
                )
            }
            else -> {
                val baseHinge = if (hingeAtStart) sp else ep
                val baseClosed = if (hingeAtStart) ep else sp
                val hx = baseHinge.x + nx * hingeOffsetN
                val hy = baseHinge.y + ny * hingeOffsetN
                val cx = baseClosed.x + nx * hingeOffsetN
                val cy = baseClosed.y + ny * hingeOffsetN
                val ox = hx + nx * dirN * span
                val oy = hy + ny * dirN * span
                drawDoorLeafAndSwing(
                    canvas,
                    toX(hx), toY(hy),
                    toX(cx), toY(cy),
                    toX(ox), toY(oy),
                    (span * ptPerMeter).toFloat(),
                    leafPaint,
                    arcPaint
                )
            }
        }
    }

    private fun drawDoorLeafAndSwing(
        canvas: Canvas,
        hx: Float,
        hy: Float,
        closedX: Float,
        closedY: Float,
        openX: Float,
        openY: Float,
        radiusPt: Float,
        leafPaint: Paint,
        arcPaint: Paint
    ) {
        canvas.drawLine(hx, hy, openX, openY, leafPaint)
        if (radiusPt < 2f) return
        val aClosed = Math.toDegrees(atan2((closedY - hy).toDouble(), (closedX - hx).toDouble())).toFloat()
        val aOpen = Math.toDegrees(atan2((openY - hy).toDouble(), (openX - hx).toDouble())).toFloat()
        var sweep = aOpen - aClosed
        while (sweep > 180f) sweep -= 360f
        while (sweep < -180f) sweep += 360f
        val oval = RectF(hx - radiusPt, hy - radiusPt, hx + radiusPt, hy + radiusPt)
        canvas.drawArc(oval, aClosed, sweep, false, arcPaint)
    }

    private fun drawArchitecturalWindow(
        canvas: Canvas,
        sp: Point2D,
        ep: Point2D,
        nx: Double,
        ny: Double,
        thicknessM: Double,
        toX: (Double) -> Float,
        toY: (Double) -> Float,
        fillPaint: Paint,
        framePaint: Paint
    ) {
        val box = Path().apply {
            moveTo(toX(sp.x), toY(sp.y))
            lineTo(toX(ep.x), toY(ep.y))
            lineTo(toX(ep.x + nx * thicknessM), toY(ep.y + ny * thicknessM))
            lineTo(toX(sp.x + nx * thicknessM), toY(sp.y + ny * thicknessM))
            close()
        }
        canvas.drawPath(box, fillPaint)
        canvas.drawPath(box, framePaint)
        // Center double glazing mullion lines
        for (f in listOf(0.38, 0.62)) {
            val ox = nx * thicknessM * f
            val oy = ny * thicknessM * f
            canvas.drawLine(toX(sp.x + ox), toY(sp.y + oy), toX(ep.x + ox), toY(ep.y + oy), framePaint)
        }
    }

    private fun drawArchitecturalDimension(
        canvas: Canvas,
        wall: WallSegment,
        wallThicknessM: Double,
        unitSystem: UnitSystem,
        toX: (Double) -> Float,
        toY: (Double) -> Float,
        linePaint: Paint,
        textPaint: Paint
    ) {
        val dimOffsetM = wallThicknessM + 0.36
        val extStartM = wallThicknessM + 0.08
        val extEndM = dimOffsetM + 0.08

        // Witness extension lines at both corners
        canvas.drawLine(
            toX(wall.start.x + wall.normalX * extStartM), toY(wall.start.y + wall.normalY * extStartM),
            toX(wall.start.x + wall.normalX * extEndM), toY(wall.start.y + wall.normalY * extEndM),
            linePaint
        )
        canvas.drawLine(
            toX(wall.end.x + wall.normalX * extStartM), toY(wall.end.y + wall.normalY * extStartM),
            toX(wall.end.x + wall.normalX * extEndM), toY(wall.end.y + wall.normalY * extEndM),
            linePaint
        )

        val dsx = toX(wall.start.x + wall.normalX * dimOffsetM)
        val dsy = toY(wall.start.y + wall.normalY * dimOffsetM)
        val dex = toX(wall.end.x + wall.normalX * dimOffsetM)
        val dey = toY(wall.end.y + wall.normalY * dimOffsetM)
        canvas.drawLine(dsx, dsy, dex, dey, linePaint)

        // 45° architectural tick marks at start & end
        val angleRad = atan2((dey - dsy).toDouble(), (dex - dsx).toDouble())
        val tickAngle = angleRad + Math.PI * 0.25
        val tdx = (cos(tickAngle) * 3.2).toFloat()
        val tdy = (sin(tickAngle) * 3.2).toFloat()
        canvas.drawLine(dsx - tdx, dsy - tdy, dsx + tdx, dsy + tdy, linePaint)
        canvas.drawLine(dex - tdx, dey - tdy, dex + tdx, dey + tdy, linePaint)

        val mx = (dsx + dex) * 0.5f
        val my = (dsy + dey) * 0.5f
        var deg = Math.toDegrees(angleRad).toFloat()
        if (deg > 90f || deg < -90f) deg += 180f
        canvas.save()
        canvas.rotate(deg, mx, my)
        canvas.drawText(FloorplanGeometry.formatLength(wall.lengthMeters, unitSystem), mx, my - 3f, textPaint)
        canvas.restore()
    }

    private fun drawGraphicScaleBar(
        canvas: Canvas,
        x: Float,
        y: Float,
        ptPerMeter: Float,
        scaleDenom: Int,
        unitSystem: UnitSystem
    ) {
        val barMeters = when {
            scaleDenom <= 50 -> 2.0
            scaleDenom <= 125 -> 4.0
            else -> 10.0
        }
        val totalPt = (barMeters * ptPerMeter).toFloat().coerceIn(30f, 180f)
        val segCount = 4
        val segPt = totalPt / segCount

        val darkFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.FILL
        }
        val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.STROKE
            strokeWidth = 0.8f
        }
        val labelPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 7.5f
            typeface = Typeface.MONOSPACE
        }

        for (i in 0 until segCount) {
            val left = x + i * segPt
            val r = RectF(left, y - 4f, left + segPt, y)
            if (i % 2 == 0) canvas.drawRect(r, darkFill)
            canvas.drawRect(r, stroke)
        }
        canvas.drawText("0", x - 1f, y - 7f, labelPaint)
        canvas.drawText(FloorplanGeometry.formatLength(barMeters * 0.5, unitSystem), x + totalPt * 0.5f - 10f, y - 7f, labelPaint)
        canvas.drawText(FloorplanGeometry.formatLength(barMeters, unitSystem), x + totalPt - 14f, y - 7f, labelPaint)
        canvas.drawText("TRUE SCALE 1:$scaleDenom (A4)", x, y + 9f, labelPaint)
    }

    private fun drawNorthArrow(canvas: Canvas, cx: Float, cy: Float) {
        val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.STROKE
            strokeWidth = 0.9f
        }
        canvas.drawCircle(cx, cy, 13f, ring)
        val arrow = Path().apply {
            moveTo(cx, cy - 10f)
            lineTo(cx - 4.5f, cy + 5f)
            lineTo(cx, cy + 1.5f)
            lineTo(cx + 4.5f, cy + 5f)
            close()
        }
        val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0284C7")
            style = Paint.Style.FILL
        }
        canvas.drawPath(arrow, fill)
        val nText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 8f
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
        }
        canvas.drawText("N", cx, cy - 16f, nText)
    }

    private fun drawTitleBlock(
        canvas: Canvas,
        rect: RectF,
        project: FloorplanProject,
        unitSystem: UnitSystem,
        scaleDenom: Int,
        doorCount: Int,
        windowCount: Int,
        openingSchedule: List<String>
    ) {
        val headerBg = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.FILL
        }
        canvas.drawRect(rect.left, rect.top, rect.right, rect.top + 64f, headerBg)

        val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            style = Paint.Style.STROKE
            strokeWidth = 1f
        }
        canvas.drawRect(rect, border)

        val brandPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#38BDF8")
            textSize = 8.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE
            textSize = 12.5f
            typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#94A3B8")
            textSize = 8f
        }

        canvas.drawText("DRAFTAR ARCHITECTURAL PLAN", rect.left + 10f, rect.top + 17f, brandPaint)
        canvas.drawText(project.name.take(24), rect.left + 10f, rect.top + 36f, titlePaint)
        canvas.drawText("${project.floorLevel} • ${unitSystem.shortLabel}", rect.left + 10f, rect.top + 52f, subPaint)

        val sectionPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#64748B")
            textSize = 7.2f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val valPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#0F172A")
            textSize = 9.5f
            typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        }
        val divPaint = Paint().apply {
            color = Color.parseColor("#CBD5E1")
            strokeWidth = 0.7f
        }

        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(project.updatedAt))
        var y = rect.top + 80f

        fun metric(label: String, value: String) {
            canvas.drawText(label, rect.left + 10f, y, sectionPaint)
            canvas.drawText(value, rect.left + 10f, y + 11f, valPaint)
            y += 24f
        }

        metric("ARCHITECTURAL SCALE", "1:$scaleDenom (A4 Landscape)")
        metric("TOTAL FLOOR AREA", FloorplanGeometry.formatArea(FloorplanGeometry.totalProjectAreaSqMeters(project), unitSystem))
        metric("SUMMARY", "${project.rooms.size} Rooms • ${doorCount}D / ${windowCount}W")
        metric("DATE", dateStr)

        // Symbol Legend
        canvas.drawLine(rect.left + 8f, y - 2f, rect.right - 8f, y - 2f, divPaint)
        y += 10f
        canvas.drawText("LEGEND", rect.left + 10f, y, sectionPaint)
        y += 11f
        val legText = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 7.8f
            typeface = Typeface.MONOSPACE
        }
        val wallSwatch = Paint().apply { color = Color.parseColor("#1E293B") }
        val doorSwatch = Paint().apply { color = Color.parseColor("#B45309"); strokeWidth = 2f }
        val winSwatch = Paint().apply { color = Color.parseColor("#0284C7"); strokeWidth = 2f }

        canvas.drawRect(rect.left + 10f, y - 5f, rect.left + 22f, y - 1f, wallSwatch)
        canvas.drawText("Wall", rect.left + 26f, y, legText)
        canvas.drawLine(rect.left + 64f, y - 3f, rect.left + 76f, y - 3f, doorSwatch)
        canvas.drawText("Door", rect.left + 80f, y, legText)
        canvas.drawLine(rect.left + 122f, y - 3f, rect.left + 134f, y - 3f, winSwatch)
        canvas.drawText("Window", rect.left + 138f, y, legText)
        y += 14f

        // Room Schedule
        canvas.drawLine(rect.left + 8f, y - 4f, rect.right - 8f, y - 4f, divPaint)
        y += 8f
        canvas.drawText("ROOM SCHEDULE", rect.left + 10f, y, sectionPaint)
        y += 12f

        val rowPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.parseColor("#1E293B")
            textSize = 8f
            typeface = Typeface.MONOSPACE
        }
        val rightPaint = Paint(rowPaint).apply { textAlign = Paint.Align.RIGHT }

        for (room in project.rooms.take(10)) {
            if (y > rect.bottom - 90f) break
            canvas.drawText(room.name.take(16), rect.left + 10f, y, rowPaint)
            canvas.drawText(
                FloorplanGeometry.formatArea(FloorplanGeometry.areaSqMeters(room), unitSystem),
                rect.right - 10f,
                y,
                rightPaint
            )
            y += 12f
        }

        // Door & Window Schedule
        if (openingSchedule.isNotEmpty() && y < rect.bottom - 34f) {
            y += 4f
            canvas.drawLine(rect.left + 8f, y - 4f, rect.right - 8f, y - 4f, divPaint)
            y += 8f
            canvas.drawText("OPENINGS SCHEDULE", rect.left + 10f, y, sectionPaint)
            y += 11f
            for (line in openingSchedule) {
                if (y > rect.bottom - 10f) break
                canvas.drawText(line.take(28), rect.left + 10f, y, rowPaint)
                y += 11f
            }
        }
    }
}

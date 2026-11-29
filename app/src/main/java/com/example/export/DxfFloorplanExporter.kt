package com.example.export

import com.example.domain.DoorSwing
import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.OpeningType
import com.example.domain.Point2D
import com.example.domain.UnitSystem
import com.example.domain.WallOpening
import com.example.domain.WallSegment
import com.example.domain.isDoor
import java.util.Locale
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.sin

/**
 * Generates an AutoCAD R12 (AC1009) standards-compliant ASCII DXF file containing
 * layered architectural walls (with thickness), doors with swing arcs, multi-line windows,
 * wall dimensions, and room area labels.
 */
object DxfFloorplanExporter {

    private fun fmt(v: Double): String = String.format(Locale.US, "%.4f", v)

    fun generateDxf(project: FloorplanProject, unitSystem: UnitSystem): String {
        val scale = if (unitSystem == UnitSystem.IMPERIAL) FloorplanGeometry.METERS_TO_FEET else 1.0
        val insUnits = if (unitSystem == UnitSystem.IMPERIAL) 2 else 6 // 6 = Meters, 2 = Feet
        val sb = StringBuilder(8192)

        // HEADER SECTION
        sb.appendLine("0\nSECTION\n2\nHEADER")
        sb.appendLine("9\n\$ACADVER\n1\nAC1009")
        sb.appendLine("9\n\$INSUNITS\n70\n$insUnits")
        sb.appendLine("0\nENDSEC")

        // TABLES SECTION (Layers)
        sb.appendLine("0\nSECTION\n2\nTABLES")
        sb.appendLine("0\nTABLE\n2\nLAYER\n70\n7")
        appendLayer(sb, "WALLS", 7)
        appendLayer(sb, "WALLS_OUTER", 4)
        appendLayer(sb, "DOORS", 2)
        appendLayer(sb, "DOOR_SWING", 8)
        appendLayer(sb, "WINDOWS", 5)
        appendLayer(sb, "DIMENSIONS", 3)
        appendLayer(sb, "ROOM_LABELS", 7)
        sb.appendLine("0\nENDTAB")
        sb.appendLine("0\nENDSEC")

        // ENTITIES SECTION
        sb.appendLine("0\nSECTION\n2\nENTITIES")

        for (room in project.rooms) {
            val walls = FloorplanGeometry.worldWalls(room)
            val thickness = room.wallThicknessMeters

            for (wall in walls) {
                val openings = room.openings
                    .filter { it.wallIndex == wall.wallIndex }
                    .sortedBy { it.positionRatio }

                val dx = wall.end.x - wall.start.x
                val dy = wall.end.y - wall.start.y
                val ux = dx / wall.lengthMeters
                val uy = dy / wall.lengthMeters
                val nx = wall.normalX
                val ny = wall.normalY

                // Build solid wall intervals split around openings
                val intervals = mutableListOf<Pair<Double, Double>>()
                var cursor = 0.0
                for (op in openings) {
                    val halfW = (op.widthMeters * 0.5).coerceAtMost(wall.lengthMeters * 0.45)
                    val centerD = (op.positionRatio * wall.lengthMeters).coerceIn(halfW, wall.lengthMeters - halfW)
                    val opStart = (centerD - halfW).coerceAtLeast(cursor)
                    val opEnd = (centerD + halfW).coerceAtMost(wall.lengthMeters)
                    if (opStart > cursor + 0.01) {
                        intervals.add(cursor to opStart)
                    }
                    // Emit opening CAD geometry
                    appendOpeningEntities(sb, wall, op, opStart, opEnd, thickness, ux, uy, nx, ny, scale)
                    cursor = opEnd
                }
                if (wall.lengthMeters > cursor + 0.01) {
                    intervals.add(cursor to wall.lengthMeters)
                }

                // Emit inner + outer double wall lines + end caps
                for ((t0, t1) in intervals) {
                    val ax = wall.start.x + ux * t0
                    val ay = wall.start.y + uy * t0
                    val bx = wall.start.x + ux * t1
                    val by = wall.start.y + uy * t1

                    // Inner wall face
                    appendLine(sb, "WALLS", ax * scale, -ay * scale, bx * scale, -by * scale)

                    // Outer wall face offset by wall thickness along outward normal
                    val oax = ax + nx * thickness
                    val oay = ay + ny * thickness
                    val obx = bx + nx * thickness
                    val oby = by + ny * thickness
                    appendLine(sb, "WALLS_OUTER", oax * scale, -oay * scale, obx * scale, -oby * scale)

                    // End caps
                    appendLine(sb, "WALLS", ax * scale, -ay * scale, oax * scale, -oay * scale)
                    appendLine(sb, "WALLS", bx * scale, -by * scale, obx * scale, -oby * scale)
                }

                // Emit wall dimension line & measurement text offset outside the wall
                val dimOffset = thickness + 0.35
                val midX = (wall.start.x + wall.end.x) * 0.5 + nx * dimOffset
                val midY = (wall.start.y + wall.end.y) * 0.5 + ny * dimOffset
                val dStartX = wall.start.x + nx * (dimOffset - 0.08)
                val dStartY = wall.start.y + ny * (dimOffset - 0.08)
                val dEndX = wall.end.x + nx * (dimOffset - 0.08)
                val dEndY = wall.end.y + ny * (dimOffset - 0.08)
                appendLine(sb, "DIMENSIONS", dStartX * scale, -dStartY * scale, dEndX * scale, -dEndY * scale)
                val lenText = FloorplanGeometry.formatLength(wall.lengthMeters, unitSystem)
                val rotDeg = Math.toDegrees(atan2(-(wall.end.y - wall.start.y), wall.end.x - wall.start.x))
                val readableRot = if (rotDeg > 90 || rotDeg < -90) rotDeg + 180.0 else rotDeg
                appendText(sb, "DIMENSIONS", midX * scale, -midY * scale, 0.14 * scale, readableRot, lenText)
            }

            // Room center label + area
            val center = FloorplanGeometry.centroid(FloorplanGeometry.worldCorners(room))
            val areaText = FloorplanGeometry.formatArea(FloorplanGeometry.areaSqMeters(room), unitSystem)
            appendText(sb, "ROOM_LABELS", center.x * scale, -(center.y - 0.12) * scale, 0.22 * scale, 0.0, room.name)
            appendText(sb, "ROOM_LABELS", center.x * scale, -(center.y + 0.18) * scale, 0.15 * scale, 0.0, areaText)
        }

        sb.appendLine("0\nENDSEC")
        sb.appendLine("0\nEOF")
        return sb.toString()
    }

    private fun appendOpeningEntities(
        sb: StringBuilder,
        wall: WallSegment,
        opening: WallOpening,
        tStart: Double,
        tEnd: Double,
        thickness: Double,
        ux: Double,
        uy: Double,
        nx: Double,
        ny: Double,
        scale: Double
    ) {
        val sx = wall.start.x + ux * tStart
        val sy = wall.start.y + uy * tStart
        val ex = wall.start.x + ux * tEnd
        val ey = wall.start.y + uy * tEnd
        val span = (tEnd - tStart).coerceAtLeast(0.1)

        if (opening.type.isDoor()) {
            // Jamb ticks
            appendLine(sb, "DOORS", sx * scale, -sy * scale, (sx + nx * thickness) * scale, -(sy + ny * thickness) * scale)
            appendLine(sb, "DOORS", ex * scale, -ey * scale, (ex + nx * thickness) * scale, -(ey + ny * thickness) * scale)

            when (opening.type) {
                OpeningType.SLIDING_DOOR -> {
                    val midX = (sx + ex) * 0.5
                    val midY = (sy + ey) * 0.5
                    val o1 = thickness * 0.35
                    val o2 = thickness * 0.65
                    appendLine(sb, "DOORS", (sx + nx * o1) * scale, -(sy + ny * o1) * scale, (midX + ux * 0.05 + nx * o1) * scale, -(midY + uy * 0.05 + ny * o1) * scale)
                    appendLine(sb, "DOORS", (midX - ux * 0.05 + nx * o2) * scale, -(midY - uy * 0.05 + ny * o2) * scale, (ex + nx * o2) * scale, -(ey + ny * o2) * scale)
                }
                OpeningType.DOUBLE_DOOR -> {
                    val leafLen = span * 0.5
                    val inward = opening.swing == DoorSwing.INWARD_LEFT || opening.swing == DoorSwing.INWARD_RIGHT
                    val dirN = if (inward) -1.0 else 1.0
                    // Left leaf hinged at start
                    val tipLx = sx + nx * dirN * leafLen
                    val tipLy = sy + ny * dirN * leafLen
                    appendLine(sb, "DOORS", sx * scale, -sy * scale, tipLx * scale, -tipLy * scale)
                    appendSwingArc(sb, sx, sy, leafLen, Point2D(sx + ux * leafLen, sy + uy * leafLen), Point2D(tipLx, tipLy), scale)

                    // Right leaf hinged at end
                    val tipRx = ex + nx * dirN * leafLen
                    val tipRy = ey + ny * dirN * leafLen
                    appendLine(sb, "DOORS", ex * scale, -ey * scale, tipRx * scale, -tipRy * scale)
                    appendSwingArc(sb, ex, ey, leafLen, Point2D(ex - ux * leafLen, ey - uy * leafLen), Point2D(tipRx, tipRy), scale)
                }
                else -> {
                    val inward = opening.swing == DoorSwing.INWARD_LEFT || opening.swing == DoorSwing.INWARD_RIGHT
                    val hingeAtStart = opening.swing == DoorSwing.INWARD_LEFT || opening.swing == DoorSwing.OUTWARD_LEFT
                    val dirN = if (inward) -1.0 else 1.0
                    val hx = if (hingeAtStart) sx else ex
                    val hy = if (hingeAtStart) sy else ey
                    val closedTipX = if (hingeAtStart) ex else sx
                    val closedTipY = if (hingeAtStart) ey else sy
                    val openTipX = hx + nx * dirN * span
                    val openTipY = hy + ny * dirN * span

                    appendLine(sb, "DOORS", hx * scale, -hy * scale, openTipX * scale, -openTipY * scale)
                    appendSwingArc(sb, hx, hy, span, Point2D(closedTipX, closedTipY), Point2D(openTipX, openTipY), scale)
                }
            }
        } else {
            // Window: outer frame + inner frame + center glazing line + jambs
            appendLine(sb, "WINDOWS", sx * scale, -sy * scale, (sx + nx * thickness) * scale, -(sy + ny * thickness) * scale)
            appendLine(sb, "WINDOWS", ex * scale, -ey * scale, (ex + nx * thickness) * scale, -(ey + ny * thickness) * scale)
            for (f in listOf(0.0, 0.5, 1.0)) {
                val ox = nx * thickness * f
                val oy = ny * thickness * f
                appendLine(sb, "WINDOWS", (sx + ox) * scale, -(sy + oy) * scale, (ex + ox) * scale, -(ey + oy) * scale)
            }
        }
    }

    private fun appendSwingArc(
        sb: StringBuilder,
        cx: Double,
        cy: Double,
        radius: Double,
        p1: Point2D,
        p2: Point2D,
        scale: Double
    ) {
        // Flip Y for CAD right-handed coordinates
        var a1 = Math.toDegrees(atan2(-(p1.y - cy), p1.x - cx))
        var a2 = Math.toDegrees(atan2(-(p2.y - cy), p2.x - cx))
        if (a1 < 0) a1 += 360.0
        if (a2 < 0) a2 += 360.0
        val ccwDiff = (a2 - a1 + 360.0) % 360.0
        val (startAngle, endAngle) = if (ccwDiff <= 180.0) a1 to a2 else a2 to a1
        sb.appendLine("0\nARC\n8\nDOOR_SWING")
        sb.appendLine("10\n${fmt(cx * scale)}\n20\n${fmt(-cy * scale)}\n30\n0.0")
        sb.appendLine("40\n${fmt(radius * scale)}")
        sb.appendLine("50\n${fmt(startAngle)}\n51\n${fmt(endAngle)}")
    }

    private fun appendLayer(sb: StringBuilder, name: String, colorIndex: Int) {
        sb.appendLine("0\nLAYER\n2\n$name\n70\n0\n62\n$colorIndex\n6\nCONTINUOUS")
    }

    private fun appendLine(sb: StringBuilder, layer: String, x1: Double, y1: Double, x2: Double, y2: Double) {
        sb.appendLine("0\nLINE\n8\n$layer")
        sb.appendLine("10\n${fmt(x1)}\n20\n${fmt(y1)}\n30\n0.0")
        sb.appendLine("11\n${fmt(x2)}\n21\n${fmt(y2)}\n31\n0.0")
    }

    private fun appendText(sb: StringBuilder, layer: String, x: Double, y: Double, height: Double, rotationDeg: Double, text: String) {
        val clean = text.replace("\n", " ").replace("²", "2")
        sb.appendLine("0\nTEXT\n8\n$layer")
        sb.appendLine("10\n${fmt(x)}\n20\n${fmt(y)}\n30\n0.0")
        sb.appendLine("40\n${fmt(height.coerceAtLeast(0.08))}")
        sb.appendLine("50\n${fmt(rotationDeg)}")
        sb.appendLine("1\n$clean")
    }
}

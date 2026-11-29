package com.example.domain

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.round
import kotlin.math.roundToInt
import kotlin.math.sin

object FloorplanGeometry {

    const val METERS_TO_FEET = 3.280839895
    const val SQ_METERS_TO_SQ_FEET = 10.763910417

    fun transformPoint(point: Point2D, offsetX: Double, offsetY: Double, rotationDeg: Double): Point2D {
        val rad = Math.toRadians(rotationDeg)
        val c = cos(rad)
        val s = sin(rad)
        return Point2D(
            x = point.x * c - point.y * s + offsetX,
            y = point.x * s + point.y * c + offsetY
        )
    }

    fun worldCorners(room: Room): List<Point2D> =
        room.corners.map { transformPoint(it, room.offsetX, room.offsetY, room.rotationDeg) }

    /** Ensures counter-clockwise winding for consistent outward normals */
    fun signedArea(corners: List<Point2D>): Double {
        if (corners.size < 3) return 0.0
        var sum = 0.0
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            sum += (a.x * b.y - b.x * a.y)
        }
        return sum * 0.5
    }

    fun areaSqMeters(corners: List<Point2D>): Double = abs(signedArea(corners))

    fun areaSqMeters(room: Room): Double = areaSqMeters(room.corners)

    fun totalProjectAreaSqMeters(project: FloorplanProject): Double =
        project.rooms.sumOf { areaSqMeters(it) }

    fun perimeterMeters(corners: List<Point2D>): Double {
        if (corners.size < 2) return 0.0
        var total = 0.0
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            total += hypot(b.x - a.x, b.y - a.y)
        }
        return total
    }

    fun centroid(corners: List<Point2D>): Point2D {
        if (corners.isEmpty()) return Point2D(0.0, 0.0)
        val cx = corners.sumOf { it.x } / corners.size
        val cy = corners.sumOf { it.y } / corners.size
        return Point2D(cx, cy)
    }

    fun worldWalls(room: Room): List<WallSegment> {
        val wc = worldCorners(room)
        if (wc.size < 2) return emptyList()
        val ccw = signedArea(wc) >= 0.0
        return wc.indices.map { i ->
            val a = wc[i]
            val b = wc[(i + 1) % wc.size]
            val dx = b.x - a.x
            val dy = b.y - a.y
            val len = hypot(dx, dy).coerceAtLeast(0.001)
            // Outward normal
            val nx = if (ccw) dy / len else -dy / len
            val ny = if (ccw) -dx / len else dx / len
            WallSegment(
                roomId = room.id,
                wallIndex = i,
                start = a,
                end = b,
                lengthMeters = len,
                angleRad = atan2(dy, dx),
                normalX = nx,
                normalY = ny
            )
        }
    }

    data class Bounds2D(
        val minX: Double,
        val minY: Double,
        val maxX: Double,
        val maxY: Double
    ) {
        val width: Double get() = (maxX - minX).coerceAtLeast(0.5)
        val height: Double get() = (maxY - minY).coerceAtLeast(0.5)
        val centerX: Double get() = (minX + maxX) * 0.5
        val centerY: Double get() = (minY + maxY) * 0.5
    }

    fun projectBounds(project: FloorplanProject): Bounds2D {
        val allPts = project.rooms.flatMap { worldCorners(it) }
        if (allPts.isEmpty()) return Bounds2D(-2.0, -2.0, 2.0, 2.0)
        return Bounds2D(
            minX = allPts.minOf { it.x },
            minY = allPts.minOf { it.y },
            maxX = allPts.maxOf { it.x },
            maxY = allPts.maxOf { it.y }
        )
    }

    /** Snaps a candidate corner point so the incoming edge aligns to 90° orthogonal axes relative to the previous edge */
    fun snapCornerOrthogonal(existingCorners: List<Point2D>, candidate: Point2D, angleToleranceDeg: Double = 15.0): Point2D {
        return OrthogonalCornerSnapper.snapLiveCorner(
            existingCorners = existingCorners,
            candidate = candidate,
            angleToleranceDeg = angleToleranceDeg
        ).snappedPoint
    }

    /** Adjusts the length of wall [wallIndex] by moving its end corner along the wall direction */
    fun resizeWall(room: Room, wallIndex: Int, newLengthMeters: Double): Room {
        if (room.corners.size < 3 || wallIndex !in room.corners.indices) return room
        val clamped = newLengthMeters.coerceIn(0.3, 50.0)
        val start = room.corners[wallIndex]
        val endIdx = (wallIndex + 1) % room.corners.size
        val end = room.corners[endIdx]
        val dx = end.x - start.x
        val dy = end.y - start.y
        val curLen = hypot(dx, dy).coerceAtLeast(0.001)
        val scale = clamped / curLen
        val updatedEnd = Point2D(start.x + dx * scale, start.y + dy * scale)
        val newCorners = room.corners.toMutableList()
        newCorners[endIdx] = updatedEnd
        return room.copy(corners = newCorners)
    }

    /** Computes opening center point in world space */
    fun openingWorldCenter(room: Room, opening: WallOpening): Point2D? {
        val walls = worldWalls(room)
        val wall = walls.getOrNull(opening.wallIndex) ?: return null
        val t = opening.positionRatio.coerceIn(0.05, 0.95)
        return Point2D(
            x = wall.start.x + (wall.end.x - wall.start.x) * t,
            y = wall.start.y + (wall.end.y - wall.start.y) * t
        )
    }

    fun normalizeAngleDeg(deg: Double): Double {
        var a = deg % 360.0
        if (a > 180.0) a -= 360.0
        if (a <= -180.0) a += 360.0
        return a
    }

    fun pointToSegmentDistance(p: Point2D, a: Point2D, b: Point2D): Double {
        val dx = b.x - a.x
        val dy = b.y - a.y
        val lenSq = dx * dx + dy * dy
        if (lenSq < 1e-9) return hypot(p.x - a.x, p.y - a.y)
        val t = (((p.x - a.x) * dx + (p.y - a.y) * dy) / lenSq).coerceIn(0.0, 1.0)
        val projX = a.x + t * dx
        val projY = a.y + t * dy
        return hypot(p.x - projX, p.y - projY)
    }

    fun isPointInsidePolygon(point: Point2D, polygon: List<Point2D>): Boolean {
        if (polygon.size < 3) return false
        var inside = false
        var j = polygon.lastIndex
        for (i in polygon.indices) {
            val xi = polygon[i].x
            val yi = polygon[i].y
            val xj = polygon[j].x
            val yj = polygon[j].y
            val intersect = ((yi > point.y) != (yj > point.y)) &&
                (point.x < (xj - xi) * (point.y - yi) / ((yj - yi).takeIf { abs(it) > 1e-9 } ?: 1e-9) + xi)
            if (intersect) inside = !inside
            j = i
        }
        return inside
    }

    fun formatLength(meters: Double, unitSystem: UnitSystem): String {
        return when (unitSystem) {
            UnitSystem.METRIC -> String.format(Locale.US, "%.2f m", meters)
            UnitSystem.IMPERIAL -> {
                val totalInches = (meters * METERS_TO_FEET * 12.0).roundToInt()
                val feet = totalInches / 12
                val inches = totalInches % 12
                "${feet}' ${inches}\""
            }
        }
    }

    fun formatArea(sqMeters: Double, unitSystem: UnitSystem): String {
        return when (unitSystem) {
            UnitSystem.METRIC -> String.format(Locale.US, "%.1f m²", sqMeters)
            UnitSystem.IMPERIAL -> String.format(Locale.US, "%.0f ft²", sqMeters * SQ_METERS_TO_SQ_FEET)
        }
    }

    /** Multi-Room Alignment Engine: aligns doors face-to-face, walls flush, and snaps rooms magnetically */
    object RoomAlignmentEngine {

        /**
         * Aligns [movingRoom] so that [movingOpening] mates face-to-face with [anchorOpening] on [anchorRoom],
         * separated by the shared wall thickness.
         */
        fun alignBySharedDoor(
            movingRoom: Room,
            movingOpening: WallOpening,
            anchorRoom: Room,
            anchorOpening: WallOpening
        ): Room {
            val anchorWall = worldWalls(anchorRoom).getOrNull(anchorOpening.wallIndex) ?: return movingRoom
            val localMovingWall = worldWalls(movingRoom.copy(offsetX = 0.0, offsetY = 0.0, rotationDeg = 0.0))
                .getOrNull(movingOpening.wallIndex) ?: return movingRoom

            // Desired outward normal of moving wall is strictly opposite anchor wall's outward normal
            val targetNormalAngle = atan2(-anchorWall.normalY, -anchorWall.normalX)
            val localNormalAngle = atan2(localMovingWall.normalY, localMovingWall.normalX)
            val newRotDeg = normalizeAngleDeg(Math.toDegrees(targetNormalAngle - localNormalAngle))

            // Compute where movingOpening sits after rotation around origin
            val rotatedRoom = movingRoom.copy(offsetX = 0.0, offsetY = 0.0, rotationDeg = newRotDeg)
            val rotatedOpeningPos = openingWorldCenter(rotatedRoom, movingOpening) ?: return movingRoom
            val anchorOpeningPos = openingWorldCenter(anchorRoom, anchorOpening) ?: return movingRoom

            // Offset by half combined wall thickness along anchor outward normal
            val gap = (anchorRoom.wallThicknessMeters + movingRoom.wallThicknessMeters) * 0.5
            val targetPos = Point2D(
                x = anchorOpeningPos.x + anchorWall.normalX * gap,
                y = anchorOpeningPos.y + anchorWall.normalY * gap
            )
            return movingRoom.copy(
                offsetX = targetPos.x - rotatedOpeningPos.x,
                offsetY = targetPos.y - rotatedOpeningPos.y,
                rotationDeg = newRotDeg
            )
        }

        /**
         * Aligns [movingRoom]'s [movingWallIndex] flush and parallel against [anchorRoom]'s [anchorWallIndex].
         */
        fun alignBySharedWall(
            movingRoom: Room,
            movingWallIndex: Int,
            anchorRoom: Room,
            anchorWallIndex: Int
        ): Room {
            val anchorWall = worldWalls(anchorRoom).getOrNull(anchorWallIndex) ?: return movingRoom
            val localMovingWall = worldWalls(movingRoom.copy(offsetX = 0.0, offsetY = 0.0, rotationDeg = 0.0))
                .getOrNull(movingWallIndex) ?: return movingRoom

            val targetNormalAngle = atan2(-anchorWall.normalY, -anchorWall.normalX)
            val localNormalAngle = atan2(localMovingWall.normalY, localMovingWall.normalX)
            val newRotDeg = normalizeAngleDeg(Math.toDegrees(targetNormalAngle - localNormalAngle))

            val rotatedRoom = movingRoom.copy(offsetX = 0.0, offsetY = 0.0, rotationDeg = newRotDeg)
            val rotatedWall = worldWalls(rotatedRoom).getOrNull(movingWallIndex) ?: return movingRoom

            val movingMid = Point2D(
                (rotatedWall.start.x + rotatedWall.end.x) * 0.5,
                (rotatedWall.start.y + rotatedWall.end.y) * 0.5
            )
            val anchorMid = Point2D(
                (anchorWall.start.x + anchorWall.end.x) * 0.5,
                (anchorWall.start.y + anchorWall.end.y) * 0.5
            )
            val gap = (anchorRoom.wallThicknessMeters + movingRoom.wallThicknessMeters) * 0.5
            val targetMid = Point2D(
                anchorMid.x + anchorWall.normalX * gap,
                anchorMid.y + anchorWall.normalY * gap
            )
            return movingRoom.copy(
                offsetX = targetMid.x - movingMid.x,
                offsetY = targetMid.y - movingMid.y,
                rotationDeg = newRotDeg
            )
        }

        /**
         * Real-time magnetic snapping while dragging [movingRoom] near [otherRooms].
         * Delegates to SharedBoundaryAlignmentEngine for rotation + flush wall + doorway/corner snapping.
         */
        fun computeMagneticSnap(
            movingRoom: Room,
            candidateOffsetX: Double,
            candidateOffsetY: Double,
            otherRooms: List<Room>,
            snapDistanceMeters: Double = 0.32
        ): MagneticSnapResult {
            return SharedBoundaryAlignmentEngine.computeInteractiveMagneticSnap(
                movingRoom = movingRoom,
                candidateOffsetX = candidateOffsetX,
                candidateOffsetY = candidateOffsetY,
                otherRooms = otherRooms
            )
        }
    }
}

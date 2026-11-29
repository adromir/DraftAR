package com.example.domain

import java.util.Locale
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min
import kotlin.math.round
import kotlin.math.sin

/**
 * Result of real-time 90° corner snapping during AR spatial mapping.
 */
data class CornerSnapResult(
    val snappedPoint: Point2D,
    val isSnappedTo90: Boolean,
    val isSnappedToClosure: Boolean,
    val turnAngleDeg: Double
)

/**
 * Describes a detected shared wall or boundary between two separately scanned rooms.
 */
data class SharedBoundaryMatch(
    val movingRoomId: String,
    val movingWallIndex: Int,
    val anchorRoomId: String,
    val anchorWallIndex: Int,
    val angularErrorDeg: Double,
    val perpendicularErrorMeters: Double,
    val overlapLengthMeters: Double,
    val sharedSegmentStart: Point2D,
    val sharedSegmentEnd: Point2D,
    val matchedDoorPair: Pair<WallOpening, WallOpening>? = null,
    val confidence: Double
)

/**
 * Result of aligning a single room to a detected shared boundary.
 */
data class SingleRoomAutoAlignResult(
    val alignedRoom: Room,
    val match: SharedBoundaryMatch?,
    val snappedRotationDeg: Double,
    val translationMeters: Double
)

/**
 * Result of cohesively aligning an entire multi-room floorplan via BFS boundary graph traversal.
 */
data class CohesiveAlignmentReport(
    val alignedRooms: List<Room>,
    val detectedBoundaries: List<SharedBoundaryMatch>,
    val roomsAdjusted: Int,
    val summary: String
)

/**
 * 90° Corner Snapping & Polygon Orthogonalization Engine for ARCore floorplan scans.
 */
object OrthogonalCornerSnapper {

    /**
     * Real-time 90° corner snapper for live AR reticle aiming and corner placement.
     *
     * 1. Snaps the incoming wall edge to a 90°/180°/270° angle relative to the previous wall
     *    when within [angleToleranceDeg].
     * 2. When 3+ corners exist and the candidate is near the orthogonal projection of Corner #0
     *    (forming a crisp 90° closing corner back to the start of the room), snaps directly to
     *    the exact perpendicular intersection point!
     */
    fun snapLiveCorner(
        existingCorners: List<Point2D>,
        candidate: Point2D,
        angleToleranceDeg: Double = 15.0,
        closureSnapDistanceMeters: Double = 0.35
    ): CornerSnapResult {
        if (existingCorners.isEmpty()) {
            return CornerSnapResult(candidate, isSnappedTo90 = false, isSnappedToClosure = false, turnAngleDeg = 0.0)
        }

        // Check if aiming right on top of Corner #0 to close the room
        if (existingCorners.size >= 3) {
            val first = existingCorners.first()
            if (hypot(candidate.x - first.x, candidate.y - first.y) <= closureSnapDistanceMeters) {
                return CornerSnapResult(first, isSnappedTo90 = true, isSnappedToClosure = true, turnAngleDeg = 90.0)
            }
        }

        if (existingCorners.size < 2) {
            return CornerSnapResult(candidate, isSnappedTo90 = false, isSnappedToClosure = false, turnAngleDeg = 0.0)
        }

        val prev = existingCorners.last()
        val prevPrev = existingCorners[existingCorners.size - 2]
        val baseAngle = atan2(prev.y - prevPrev.y, prev.x - prevPrev.x)

        val dx = candidate.x - prev.x
        val dy = candidate.y - prev.y
        val dist = hypot(dx, dy)
        if (dist < 0.05) {
            return CornerSnapResult(candidate, isSnappedTo90 = false, isSnappedToClosure = false, turnAngleDeg = 0.0)
        }

        val candAngle = atan2(dy, dx)
        val relDeg = FloorplanGeometry.normalizeAngleDeg(Math.toDegrees(candAngle - baseAngle))
        val nearestRightDeg = round(relDeg / 90.0) * 90.0
        val angleDelta = abs(relDeg - nearestRightDeg)

        var snappedPoint = candidate
        var snapped90 = false

        if (angleDelta <= angleToleranceDeg) {
            val snappedRad = baseAngle + Math.toRadians(nearestRightDeg)
            val ux = cos(snappedRad)
            val uy = sin(snappedRad)
            snappedPoint = Point2D(prev.x + ux * dist, prev.y + uy * dist)
            snapped90 = true

            // Closing-corner alignment: if 3+ corners exist, check if extending along this 90° ray
            // passes close to the orthogonal closing line from Corner #0 (perpendicular to Wall 0).
            if (existingCorners.size >= 3) {
                val c0 = existingCorners[0]
                val c1 = existingCorners[1]
                val wall0Angle = atan2(c1.y - c0.y, c1.x - c0.x)
                val closeDirX = cos(wall0Angle + PI * 0.5)
                val closeDirY = sin(wall0Angle + PI * 0.5)
                val intersection = intersectLines(prev, Point2D(ux, uy), c0, Point2D(closeDirX, closeDirY))
                if (intersection != null) {
                    val distToInt = hypot(intersection.x - snappedPoint.x, intersection.y - snappedPoint.y)
                    if (distToInt <= 0.35) {
                        snappedPoint = intersection
                    }
                }
            }
        }

        return CornerSnapResult(
            snappedPoint = snappedPoint,
            isSnappedTo90 = snapped90,
            isSnappedToClosure = false,
            turnAngleDeg = if (snapped90) nearestRightDeg else relDeg
        )
    }

    /**
     * Squares off ARCore measurement drift across an entire closed room polygon by:
     * 1. Estimating the room's dominant cardinal orientation (modulo 90°), weighted by wall lengths.
     * 2. Snapping walls within [angleToleranceDeg] of a cardinal axis to exact 0°/90°/180°/270°,
     *    while leaving intentional diagonal/angled walls (e.g., 45° bay walls) untouched.
     * 3. Recomputing each corner as the exact intersection of its rectified adjacent walls.
     */
    fun rectifyRoomCornersTo90Deg(
        room: Room,
        angleToleranceDeg: Double = 16.0
    ): Room {
        val corners = room.corners
        if (corners.size < 3) return room

        // Step 1: Circular mean modulo 90° (multiply angles by 4 -> period 360°)
        var sumSin = 0.0
        var sumCos = 0.0
        for (i in corners.indices) {
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            val len = hypot(b.x - a.x, b.y - a.y)
            if (len < 0.05) continue
            val angle = atan2(b.y - a.y, b.x - a.x)
            sumCos += cos(4.0 * angle) * len
            sumSin += sin(4.0 * angle) * len
        }
        val dominantAngleRad = 0.25 * atan2(sumSin, sumCos)

        // Step 2: Build rectified infinite line (point + unit direction) for every wall
        data class WallLine(val origin: Point2D, val dir: Point2D)

        val wallLines = corners.indices.map { i ->
            val a = corners[i]
            val b = corners[(i + 1) % corners.size]
            val mid = Point2D((a.x + b.x) * 0.5, (a.y + b.y) * 0.5)
            val rawAngle = atan2(b.y - a.y, b.x - a.x)
            val relDeg = FloorplanGeometry.normalizeAngleDeg(Math.toDegrees(rawAngle - dominantAngleRad))
            val nearestCardinalDeg = round(relDeg / 90.0) * 90.0

            val finalAngle = if (abs(relDeg - nearestCardinalDeg) <= angleToleranceDeg) {
                dominantAngleRad + Math.toRadians(nearestCardinalDeg)
            } else {
                rawAngle // preserve genuinely diagonal walls (e.g., 45° bay window)
            }
            WallLine(mid, Point2D(cos(finalAngle), sin(finalAngle)))
        }

        // Step 3: Recompute every vertex as the intersection of wall (i-1) and wall i
        val rectified = corners.indices.map { i ->
            val prevWall = wallLines[(i - 1 + corners.size) % corners.size]
            val curWall = wallLines[i]
            val hit = intersectLines(prevWall.origin, prevWall.dir, curWall.origin, curWall.dir)
            // Guard against parallel adjacent edges exploding far away
            if (hit != null && hypot(hit.x - corners[i].x, hit.y - corners[i].y) < 1.5) {
                hit
            } else {
                corners[i]
            }
        }

        // Re-center local corners around centroid and fold centroid shift into room offset
        val oldCentroid = FloorplanGeometry.centroid(corners)
        val newCentroid = FloorplanGeometry.centroid(rectified)
        val shiftLocal = Point2D(newCentroid.x - oldCentroid.x, newCentroid.y - oldCentroid.y)
        val worldShift = FloorplanGeometry.transformPoint(shiftLocal, 0.0, 0.0, room.rotationDeg)

        val recentered = rectified.map { Point2D(it.x - newCentroid.x, it.y - newCentroid.y) }
        return room.copy(
            corners = recentered,
            offsetX = room.offsetX + worldShift.x,
            offsetY = room.offsetY + worldShift.y
        )
    }

    /** Intersects line (p1 + t*d1) with line (p2 + s*d2). Returns null if nearly parallel. */
    fun intersectLines(p1: Point2D, d1: Point2D, p2: Point2D, d2: Point2D): Point2D? {
        val cross = d1.x * d2.y - d1.y * d2.x
        if (abs(cross) < 1e-4) return null
        val rx = p2.x - p1.x
        val ry = p2.y - p1.y
        val t = (rx * d2.y - ry * d2.x) / cross
        return Point2D(p1.x + t * d1.x, p1.y + t * d1.y)
    }
}

/**
 * Spatial Shared-Wall / Boundary Detection and Multi-Room Auto-Alignment Engine.
 *
 * Detects when two separately scanned room mappings share a partition wall or boundary
 * using opposing wall normals, perpendicular separation vs. wall thickness, longitudinal
 * boundary overlap, and optional shared doorway correspondence—then solves the exact 2D
 * rigid transform (rotation + translation) to snap them into a cohesive floorplan.
 */
object SharedBoundaryAlignmentEngine {

    /**
     * Detects the highest-confidence shared wall/boundary between [movingRoom] and any room in [anchorRooms].
     *
     * @param maxAngleErrorDeg Maximum yaw drift tolerated between opposing wall normals (default 24° for AR scans).
     * @param maxPerpDistanceMeters Maximum perpendicular gap/overlap error from shared wall thickness (default 0.90m).
     * @param minOverlapMeters Minimum shared boundary overlap required along the wall axis.
     */
    fun detectBestSharedBoundary(
        movingRoom: Room,
        anchorRooms: List<Room>,
        maxAngleErrorDeg: Double = 24.0,
        maxPerpDistanceMeters: Double = 0.90,
        minOverlapMeters: Double = 0.40
    ): SharedBoundaryMatch? {
        val movingWalls = FloorplanGeometry.worldWalls(movingRoom)
        if (movingWalls.isEmpty()) return null

        var bestMatch: SharedBoundaryMatch? = null

        for (anchor in anchorRooms) {
            if (anchor.id == movingRoom.id) continue
            val anchorWalls = FloorplanGeometry.worldWalls(anchor)
            val expectedGap = (movingRoom.wallThicknessMeters + anchor.wallThicknessMeters) * 0.5

            for (mw in movingWalls) {
                val mMid = Point2D((mw.start.x + mw.end.x) * 0.5, (mw.start.y + mw.end.y) * 0.5)
                val movingDoors = movingRoom.openings.filter { it.wallIndex == mw.wallIndex && it.type.isDoor() }

                for (aw in anchorWalls) {
                    // 1. Opposing normal coherence: moving normal should face opposite anchor normal
                    val targetNormalX = -aw.normalX
                    val targetNormalY = -aw.normalY
                    val dot = (mw.normalX * targetNormalX + mw.normalY * targetNormalY).coerceIn(-1.0, 1.0)
                    val angleErrDeg = Math.toDegrees(kotlin.math.acos(dot))
                    if (angleErrDeg > maxAngleErrorDeg) continue

                    // 2. Perpendicular separation along anchor outward normal
                    val signedPerpDist = (mMid.x - aw.start.x) * aw.normalX + (mMid.y - aw.start.y) * aw.normalY
                    // Reject walls that are deep inside the anchor room (negative separation past wall thickness)
                    if (signedPerpDist < -max(0.35, expectedGap * 2.0)) continue
                    val perpError = abs(signedPerpDist - expectedGap)
                    if (perpError > maxPerpDistanceMeters) continue

                    // 3. Longitudinal overlap along anchor wall axis
                    val uAx = (aw.end.x - aw.start.x) / aw.lengthMeters
                    val uAy = (aw.end.y - aw.start.y) / aw.lengthMeters
                    val projStart = (mw.start.x - aw.start.x) * uAx + (mw.start.y - aw.start.y) * uAy
                    val projEnd = (mw.end.x - aw.start.x) * uAx + (mw.end.y - aw.start.y) * uAy
                    val segMin = min(projStart, projEnd)
                    val segMax = max(projStart, projEnd)

                    val overlapStart = max(0.0, segMin)
                    val overlapEnd = min(aw.lengthMeters, segMax)
                    val overlapLen = overlapEnd - overlapStart
                    val requiredOverlap = min(minOverlapMeters, min(mw.lengthMeters, aw.lengthMeters) * 0.45)
                    if (overlapLen < requiredOverlap) continue

                    // 4. Shared doorway correspondence bonus
                    val anchorDoors = anchor.openings.filter { it.wallIndex == aw.wallIndex && it.type.isDoor() }
                    var matchedDoors: Pair<WallOpening, WallOpening>? = null
                    var bestDoorDist = 0.75
                    for (md in movingDoors) {
                        val mdPos = FloorplanGeometry.openingWorldCenter(movingRoom, md) ?: continue
                        val mdProj = (mdPos.x - aw.start.x) * uAx + (mdPos.y - aw.start.y) * uAy
                        for (ad in anchorDoors) {
                            val adPos = FloorplanGeometry.openingWorldCenter(anchor, ad) ?: continue
                            val adProj = (adPos.x - aw.start.x) * uAx + (adPos.y - aw.start.y) * uAy
                            val alongDist = abs(mdProj - adProj)
                            if (alongDist < bestDoorDist) {
                                bestDoorDist = alongDist
                                matchedDoors = md to ad
                            }
                        }
                    }

                    // 5. Weighted confidence score [0..1]
                    val angleScore = 1.0 - (angleErrDeg / maxAngleErrorDeg)
                    val distScore = 1.0 - (perpError / maxPerpDistanceMeters)
                    val overlapRatio = (overlapLen / min(mw.lengthMeters, aw.lengthMeters)).coerceIn(0.0, 1.0)
                    val doorBonus = if (matchedDoors != null) 0.18 else 0.0
                    val confidence = (0.35 * angleScore + 0.35 * distScore + 0.30 * overlapRatio + doorBonus).coerceIn(0.0, 1.0)

                    val sharedStart = Point2D(aw.start.x + uAx * overlapStart, aw.start.y + uAy * overlapStart)
                    val sharedEnd = Point2D(aw.start.x + uAx * overlapEnd, aw.start.y + uAy * overlapEnd)

                    val candidateMatch = SharedBoundaryMatch(
                        movingRoomId = movingRoom.id,
                        movingWallIndex = mw.wallIndex,
                        anchorRoomId = anchor.id,
                        anchorWallIndex = aw.wallIndex,
                        angularErrorDeg = angleErrDeg,
                        perpendicularErrorMeters = perpError,
                        overlapLengthMeters = overlapLen,
                        sharedSegmentStart = sharedStart,
                        sharedSegmentEnd = sharedEnd,
                        matchedDoorPair = matchedDoors,
                        confidence = confidence
                    )

                    if (bestMatch == null || candidateMatch.confidence > bestMatch.confidence) {
                        bestMatch = candidateMatch
                    }
                }
            }
        }
        return bestMatch
    }

    /**
     * Finds all currently touching/aligned shared walls across a multi-room project for visual CAD highlighting.
     */
    fun detectAllActiveSharedBoundaries(
        rooms: List<Room>,
        maxAngleErrorDeg: Double = 8.0,
        maxPerpDistanceMeters: Double = 0.20
    ): List<SharedBoundaryMatch> {
        val result = mutableListOf<SharedBoundaryMatch>()
        for (i in rooms.indices) {
            for (j in i + 1 until rooms.size) {
                val match = detectBestSharedBoundary(
                    movingRoom = rooms[j],
                    anchorRooms = listOf(rooms[i]),
                    maxAngleErrorDeg = maxAngleErrorDeg,
                    maxPerpDistanceMeters = maxPerpDistanceMeters,
                    minOverlapMeters = 0.30
                )
                if (match != null) result.add(match)
            }
        }
        return result
    }

    /**
     * Solves the exact 2D rigid transform (rotation + perpendicular wall-thickness lock +
     * doorway or exterior corner collinear lock) to snap [movingRoom] flush against [anchorRoom]
     * along a detected [match].
     */
    fun applyBoundaryAlignment(
        movingRoom: Room,
        anchorRoom: Room,
        match: SharedBoundaryMatch,
        cornerFlushToleranceMeters: Double = 0.35
    ): SingleRoomAutoAlignResult {
        val anchorWall = FloorplanGeometry.worldWalls(anchorRoom).getOrNull(match.anchorWallIndex)
            ?: return SingleRoomAutoAlignResult(movingRoom, null, 0.0, 0.0)
        val localMovingWall = FloorplanGeometry.worldWalls(movingRoom.copy(offsetX = 0.0, offsetY = 0.0, rotationDeg = 0.0))
            .getOrNull(match.movingWallIndex)
            ?: return SingleRoomAutoAlignResult(movingRoom, null, 0.0, 0.0)

        // 1. Exact rotation so moving wall outward normal is strictly opposite anchor wall outward normal
        val targetNormalAngle = atan2(-anchorWall.normalY, -anchorWall.normalX)
        val localNormalAngle = atan2(localMovingWall.normalY, localMovingWall.normalX)
        val exactRotDeg = FloorplanGeometry.normalizeAngleDeg(Math.toDegrees(targetNormalAngle - localNormalAngle))
        val rotDelta = FloorplanGeometry.normalizeAngleDeg(exactRotDeg - movingRoom.rotationDeg)

        // Rotate movingRoom around its current world position first
        val rotatedRoom = movingRoom.copy(rotationDeg = exactRotDeg)
        val rotatedWall = FloorplanGeometry.worldWalls(rotatedRoom).getOrNull(match.movingWallIndex)
            ?: return SingleRoomAutoAlignResult(movingRoom, null, 0.0, 0.0)

        // 2. Perpendicular shift to exact shared wall thickness
        val sharedGap = (anchorRoom.wallThicknessMeters + movingRoom.wallThicknessMeters) * 0.5
        val rMid = Point2D((rotatedWall.start.x + rotatedWall.end.x) * 0.5, (rotatedWall.start.y + rotatedWall.end.y) * 0.5)
        val currentPerpDist = (rMid.x - anchorWall.start.x) * anchorWall.normalX + (rMid.y - anchorWall.start.y) * anchorWall.normalY
        val perpCorrection = sharedGap - currentPerpDist

        var shiftX = anchorWall.normalX * perpCorrection
        var shiftY = anchorWall.normalY * perpCorrection

        // 3. Longitudinal precision lock along anchor wall tangent
        val uAx = (anchorWall.end.x - anchorWall.start.x) / anchorWall.lengthMeters
        val uAy = (anchorWall.end.y - anchorWall.start.y) / anchorWall.lengthMeters

        val doorPair = match.matchedDoorPair
        if (doorPair != null) {
            // Priority 1: Lock shared doorway centers strictly face-to-face
            val mDoorPos = FloorplanGeometry.openingWorldCenter(rotatedRoom, doorPair.first)
            val aDoorPos = FloorplanGeometry.openingWorldCenter(anchorRoom, doorPair.second)
            if (mDoorPos != null && aDoorPos != null) {
                val mProj = (mDoorPos.x - anchorWall.start.x) * uAx + (mDoorPos.y - anchorWall.start.y) * uAy
                val aProj = (aDoorPos.x - anchorWall.start.x) * uAx + (aDoorPos.y - anchorWall.start.y) * uAy
                val alongShift = aProj - mProj
                shiftX += uAx * alongShift
                shiftY += uAy * alongShift
            }
        } else {
            // Priority 2: Flush corner-to-corner collinear lock if any endpoints are close
            val pStart = (rotatedWall.start.x - anchorWall.start.x) * uAx + (rotatedWall.start.y - anchorWall.start.y) * uAy
            val pEnd = (rotatedWall.end.x - anchorWall.start.x) * uAx + (rotatedWall.end.y - anchorWall.start.y) * uAy
            val endpointErrors = listOf(
                0.0 - pStart,
                0.0 - pEnd,
                anchorWall.lengthMeters - pStart,
                anchorWall.lengthMeters - pEnd
            )
            val bestFlushShift = endpointErrors.minByOrNull { abs(it) }
            if (bestFlushShift != null && abs(bestFlushShift) <= cornerFlushToleranceMeters) {
                shiftX += uAx * bestFlushShift
                shiftY += uAy * bestFlushShift
            }
        }

        val finalRoom = rotatedRoom.copy(
            offsetX = rotatedRoom.offsetX + shiftX,
            offsetY = rotatedRoom.offsetY + shiftY
        )

        // Safety check: ensure final room centroid doesn't collapse inside the anchor room
        val finalCentroid = FloorplanGeometry.centroid(FloorplanGeometry.worldCorners(finalRoom))
        if (FloorplanGeometry.isPointInsidePolygon(finalCentroid, FloorplanGeometry.worldCorners(anchorRoom))) {
            return SingleRoomAutoAlignResult(movingRoom, null, 0.0, 0.0)
        }

        return SingleRoomAutoAlignResult(
            alignedRoom = finalRoom,
            match = match,
            snappedRotationDeg = rotDelta,
            translationMeters = hypot(shiftX, shiftY)
        )
    }

    /**
     * Automatically detects if a newly scanned room shares a wall/boundary with any existing room
     * in the floorplan and snaps it into alignment immediately.
     */
    fun autoAlignNewlyScannedRoom(
        newRoom: Room,
        existingRooms: List<Room>
    ): SingleRoomAutoAlignResult {
        if (existingRooms.isEmpty()) {
            return SingleRoomAutoAlignResult(newRoom, null, 0.0, 0.0)
        }
        val match = detectBestSharedBoundary(
            movingRoom = newRoom,
            anchorRooms = existingRooms,
            maxAngleErrorDeg = 24.0,
            maxPerpDistanceMeters = 1.00,
            minOverlapMeters = 0.40
        ) ?: return SingleRoomAutoAlignResult(newRoom, null, 0.0, 0.0)

        val anchorRoom = existingRooms.firstOrNull { it.id == match.anchorRoomId }
            ?: return SingleRoomAutoAlignResult(newRoom, null, 0.0, 0.0)

        return applyBoundaryAlignment(newRoom, anchorRoom, match)
    }

    /**
     * Cohesive Multi-Room Graph Alignment Solver:
     * Starts from the first room as the world anchor and iteratively finds the highest-confidence
     * shared wall/boundary linking any unaligned room to the anchored cluster, aligning the entire
     * floorplan seamlessly (eliminating cumulative ARCore drift across 2, 3, 4+ rooms).
     */
    fun alignAllRoomsCohesively(
        rooms: List<Room>,
        rectifyCornersFirst: Boolean = true
    ): CohesiveAlignmentReport {
        if (rooms.size <= 1) {
            val squared = if (rectifyCornersFirst) {
                rooms.map { OrthogonalCornerSnapper.rectifyRoomCornersTo90Deg(it) }
            } else {
                rooms
            }
            return CohesiveAlignmentReport(
                alignedRooms = squared,
                detectedBoundaries = emptyList(),
                roomsAdjusted = 0,
                summary = if (rooms.isEmpty()) "No rooms to align" else "Rectified single room to 90° corners"
            )
        }

        val working = if (rectifyCornersFirst) {
            rooms.map { OrthogonalCornerSnapper.rectifyRoomCornersTo90Deg(it) }
        } else {
            rooms
        }

        val alignedMap = linkedMapOf<String, Room>()
        val unaligned = working.toMutableList()
        val detectedMatches = mutableListOf<SharedBoundaryMatch>()
        var adjustedCount = 0

        // Seed anchored cluster with Room 0
        val root = unaligned.removeAt(0)
        alignedMap[root.id] = root

        // BFS / Greedy maximum-confidence spanning-tree alignment
        while (unaligned.isNotEmpty()) {
            val anchoredList = alignedMap.values.toList()
            var bestCandidate: Room? = null
            var bestMatch: SharedBoundaryMatch? = null

            for (candidate in unaligned) {
                val match = detectBestSharedBoundary(
                    movingRoom = candidate,
                    anchorRooms = anchoredList,
                    maxAngleErrorDeg = 28.0,
                    maxPerpDistanceMeters = 1.25,
                    minOverlapMeters = 0.35
                )
                if (match != null && (bestMatch == null || match.confidence > bestMatch.confidence)) {
                    bestCandidate = candidate
                    bestMatch = match
                }
            }

            if (bestCandidate != null && bestMatch != null) {
                val anchor = alignedMap[bestMatch.anchorRoomId]!!
                val result = applyBoundaryAlignment(
                    movingRoom = bestCandidate,
                    anchorRoom = anchor,
                    match = bestMatch,
                    cornerFlushToleranceMeters = 0.50
                )
                alignedMap[bestCandidate.id] = result.alignedRoom
                unaligned.remove(bestCandidate)
                if (result.match != null) {
                    detectedMatches.add(result.match)
                    adjustedCount++
                }
            } else {
                // Disconnected wing or separate structure: anchor its first remaining room and continue
                val disconnected = unaligned.removeAt(0)
                alignedMap[disconnected.id] = disconnected
            }
        }

        // Preserve original room ordering
        val orderedFinal = rooms.map { orig -> alignedMap[orig.id] ?: orig }
        val summary = if (detectedMatches.isNotEmpty()) {
            val doorLocks = detectedMatches.count { it.matchedDoorPair != null }
            val doorSuffix = if (doorLocks > 0) " ($doorLocks doorway lock${if (doorLocks == 1) "" else "s"})" else ""
            "Auto-aligned $adjustedCount room${if (adjustedCount == 1) "" else "s"} across ${detectedMatches.size} shared wall${if (detectedMatches.size == 1) "" else "s"}$doorSuffix"
        } else {
            "No shared boundaries within range — drag rooms closer or align manually"
        }

        return CohesiveAlignmentReport(
            alignedRooms = orderedFinal,
            detectedBoundaries = detectedMatches,
            roomsAdjusted = adjustedCount,
            summary = summary
        )
    }

    /**
     * Interactive magnetic snapping while dragging a room on the 2D CAD Blueprint canvas.
     * Detects shared walls within proximity, snaps rotation & flush position, and returns
     * live snap guide segments with human-readable telemetry.
     */
    fun computeInteractiveMagneticSnap(
        movingRoom: Room,
        candidateOffsetX: Double,
        candidateOffsetY: Double,
        otherRooms: List<Room>
    ): MagneticSnapResult {
        val trialRoom = movingRoom.copy(offsetX = candidateOffsetX, offsetY = candidateOffsetY)
        val match = detectBestSharedBoundary(
            movingRoom = trialRoom,
            anchorRooms = otherRooms,
            maxAngleErrorDeg = 16.0,
            maxPerpDistanceMeters = 0.32,
            minOverlapMeters = 0.30
        )

        if (match != null) {
            val anchor = otherRooms.firstOrNull { it.id == match.anchorRoomId }
            if (anchor != null) {
                val aligned = applyBoundaryAlignment(trialRoom, anchor, match, cornerFlushToleranceMeters = 0.25)
                if (aligned.match != null) {
                    val gapCm = ((anchor.wallThicknessMeters + movingRoom.wallThicknessMeters) * 50.0).toInt()
                    val modeTag = if (match.matchedDoorPair != null) "Doorway Lock" else "Shared Wall Snap"
                    val pct = (match.confidence * 100).toInt()
                    return MagneticSnapResult(
                        offsetX = aligned.alignedRoom.offsetX,
                        offsetY = aligned.alignedRoom.offsetY,
                        rotationDeg = aligned.alignedRoom.rotationDeg,
                        snapped = true,
                        guides = listOf(
                            SnapGuide(
                                start = match.sharedSegmentStart,
                                end = match.sharedSegmentEnd,
                                label = "$modeTag • ${gapCm}cm wall ($pct%)"
                            )
                        )
                    )
                }
            }
        }

        // Fall back to soft 5 cm drafting grid snap
        return MagneticSnapResult(
            offsetX = round(candidateOffsetX * 20.0) / 20.0,
            offsetY = round(candidateOffsetY * 20.0) / 20.0,
            rotationDeg = movingRoom.rotationDeg,
            snapped = false
        )
    }
}

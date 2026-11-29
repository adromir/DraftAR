package com.example

import com.example.domain.FloorplanGeometry
import com.example.domain.OpeningType
import com.example.domain.OrthogonalCornerSnapper
import com.example.domain.Point2D
import com.example.domain.Room
import com.example.domain.SharedBoundaryAlignmentEngine
import com.example.domain.WallOpening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot

class SpatialAlignmentEngineTest {

    private fun rectRoom(
        id: String,
        name: String,
        width: Double,
        depth: Double,
        offsetX: Double = 0.0,
        offsetY: Double = 0.0,
        rotationDeg: Double = 0.0,
        wallThickness: Double = 0.16,
        openings: List<WallOpening> = emptyList()
    ): Room {
        val hw = width * 0.5
        val hd = depth * 0.5
        return Room(
            id = id,
            name = name,
            corners = listOf(
                Point2D(-hw, -hd),
                Point2D(hw, -hd),
                Point2D(hw, hd),
                Point2D(-hw, hd)
            ),
            openings = openings,
            offsetX = offsetX,
            offsetY = offsetY,
            rotationDeg = rotationDeg,
            wallThicknessMeters = wallThickness
        )
    }

    @Test
    fun liveCornerSnapLocksTo90DegreesAndClosesRectangle() {
        val corners = listOf(
            Point2D(0.0, 0.0),
            Point2D(4.0, 0.0),
            Point2D(4.0, 3.0)
        )
        // User aims slightly off 90° and slightly off X=0 for the 4th closing corner
        val result = OrthogonalCornerSnapper.snapLiveCorner(
            existingCorners = corners,
            candidate = Point2D(0.12, 3.15)
        )
        assertTrue(result.isSnappedTo90)
        // Closing intersection snaps precisely to (0.0, 3.0)
        assertEquals(0.0, result.snappedPoint.x, 1e-4)
        assertEquals(3.0, result.snappedPoint.y, 1e-4)
    }

    @Test
    fun rectifyRoomCornersSquaresDriftedArPolygon() {
        // Simulated AR room with ~4-5 degree drift on walls
        val drifted = Room(
            id = "drifted",
            name = "Drifted Living",
            corners = listOf(
                Point2D(0.0, 0.0),
                Point2D(4.0, 0.22),
                Point2D(3.82, 3.25),
                Point2D(-0.18, 3.05)
            )
        )
        val squared = OrthogonalCornerSnapper.rectifyRoomCornersTo90Deg(drifted)
        val walls = FloorplanGeometry.worldWalls(squared)
        assertEquals(4, walls.size)

        // Every consecutive pair of walls must be strictly perpendicular (dot product ~ 0)
        for (i in walls.indices) {
            val w1 = walls[i]
            val w2 = walls[(i + 1) % walls.size]
            val dot = w1.normalX * w2.normalX + w1.normalY * w2.normalY
            assertEquals("Corner $i should be 90°", 0.0, abs(dot), 1e-4)
        }
    }

    @Test
    fun autoDetectAndAlignSharedWallEliminatesArYawAndPositionDrift() {
        // Room A: 4m x 3m centered at (0,0), right wall is at X = +2.0
        val living = rectRoom(id = "living", name = "Living", width = 4.0, depth = 3.0, wallThickness = 0.20)
        // Room B: 3m x 3m scanned adjacent to Living's right wall, but with +7° AR yaw drift & 0.35m gap
        // Exact aligned X center should be 2.0 (living right) + 0.20 (wall thickness) + 1.5 (kitchen half-width) = 3.70
        val kitchenRaw = rectRoom(
            id = "kitchen",
            name = "Kitchen",
            width = 3.0,
            depth = 3.0,
            offsetX = 4.05,
            offsetY = 0.14,
            rotationDeg = 7.0,
            wallThickness = 0.20
        )

        val result = SharedBoundaryAlignmentEngine.autoAlignNewlyScannedRoom(kitchenRaw, listOf(living))
        assertNotNull("Expected shared wall detection", result.match)
        assertTrue(result.match!!.confidence > 0.55)

        // Yaw drift must be completely eliminated (rotation snapped to 0°)
        assertEquals(0.0, result.alignedRoom.rotationDeg, 1e-3)
        // Wall separation must be exact wall thickness (center X = 3.70)
        assertEquals(3.70, result.alignedRoom.offsetX, 1e-3)
        // Exterior walls must snap flush collinear (center Y = 0.0)
        assertEquals(0.0, result.alignedRoom.offsetY, 1e-3)
    }

    @Test
    fun autoDetectSharedDoorwayLocksDoorCentersFaceToFace() {
        val livingDoor = WallOpening(id = "d_living", wallIndex = 1, type = OpeningType.DOOR, positionRatio = 0.35)
        val hallDoor = WallOpening(id = "d_hall", wallIndex = 3, type = OpeningType.DOOR, positionRatio = 0.65)

        val living = rectRoom("living", "Living", 4.0, 4.0, wallThickness = 0.16, openings = listOf(livingDoor))
        // Hallway scanned slightly drifted near Living's right wall with connecting door
        val hall = rectRoom(
            id = "hall",
            name = "Hallway",
            width = 2.0,
            depth = 4.0,
            offsetX = 3.30,
            offsetY = 0.22,
            rotationDeg = -5.0,
            wallThickness = 0.16,
            openings = listOf(hallDoor)
        )

        val result = SharedBoundaryAlignmentEngine.autoAlignNewlyScannedRoom(hall, listOf(living))
        assertNotNull(result.match)
        assertNotNull("Expected doorway pair match", result.match!!.matchedDoorPair)

        val livingDoorWorld = FloorplanGeometry.openingWorldCenter(living, livingDoor)!!
        val hallDoorWorld = FloorplanGeometry.openingWorldCenter(result.alignedRoom, hallDoor)!!
        // Door centers should align strictly along Y (0.0m lateral error) and separated by 0.16m wall thickness along X
        assertEquals(livingDoorWorld.y, hallDoorWorld.y, 1e-3)
        assertEquals(0.16, hypot(hallDoorWorld.x - livingDoorWorld.x, hallDoorWorld.y - livingDoorWorld.y), 1e-3)
    }

    @Test
    fun cohesiveMultiRoomBfsAlignsThreeRoomLShapedFloorplan() {
        val room1 = rectRoom("r1", "Living", 4.0, 3.0, offsetX = 0.0, offsetY = 0.0, wallThickness = 0.16)
        // Room 2 sits to the right of Room 1 (expected center: x = 2.0 + 0.16 + 1.5 = 3.66, y = 0.0)
        val room2 = rectRoom("r2", "Dining", 3.0, 3.0, offsetX = 3.92, offsetY = 0.15, rotationDeg = 6.0, wallThickness = 0.16)
        // Room 3 sits below Room 2 (expected center: x = 3.66, y = 1.5 + 0.16 + 1.5 = 3.16)
        val room3 = rectRoom("r3", "Kitchen", 3.0, 3.0, offsetX = 4.10, offsetY = 3.55, rotationDeg = -8.0, wallThickness = 0.16)

        val report = SharedBoundaryAlignmentEngine.alignAllRoomsCohesively(listOf(room1, room2, room3))
        assertEquals(2, report.roomsAdjusted)
        assertEquals(2, report.detectedBoundaries.size)

        val aligned2 = report.alignedRooms[1]
        val aligned3 = report.alignedRooms[2]

        assertEquals(0.0, aligned2.rotationDeg, 1e-3)
        assertEquals(3.66, aligned2.offsetX, 1e-3)
        assertEquals(0.0, aligned2.offsetY, 1e-3)

        assertEquals(0.0, aligned3.rotationDeg, 1e-3)
        assertEquals(3.66, aligned3.offsetX, 1e-3)
        assertEquals(3.16, aligned3.offsetY, 1e-3)
    }
}

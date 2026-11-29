package com.example

import com.example.domain.DoorSwing
import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.OpeningType
import com.example.domain.Point2D
import com.example.domain.Room
import com.example.domain.UnitSystem
import com.example.domain.WallOpening
import com.example.export.DxfFloorplanExporter
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.hypot

class FloorplanGeometryTest {

    private fun rectRoom(id: String, name: String, width: Double, depth: Double): Room {
        val hw = width / 2.0
        val hd = depth / 2.0
        return Room(
            id = id,
            name = name,
            corners = listOf(
                Point2D(-hw, -hd),
                Point2D(hw, -hd),
                Point2D(hw, hd),
                Point2D(-hw, hd)
            ),
            wallThicknessMeters = 0.20
        )
    }

    @Test
    fun polygonAreaAndPerimeterAreAccurate() {
        val room = rectRoom("r1", "Studio", 5.0, 4.0)
        assertEquals(20.0, FloorplanGeometry.areaSqMeters(room), 1e-6)
        assertEquals(18.0, FloorplanGeometry.perimeterMeters(room.corners), 1e-6)
    }

    @Test
    fun alignBySharedDoorPlacesDoorwaysFaceToFaceAcrossWallThickness() {
        val anchorDoor = WallOpening(id = "d1", wallIndex = 1, type = OpeningType.DOOR, positionRatio = 0.5)
        val movingDoor = WallOpening(id = "d2", wallIndex = 0, type = OpeningType.DOOR, positionRatio = 0.5)

        val anchor = rectRoom("r1", "Living", 4.0, 3.0).copy(openings = listOf(anchorDoor))
        val moving = rectRoom("r2", "Kitchen", 3.0, 3.0).copy(
            offsetX = 10.0,
            offsetY = 5.0,
            rotationDeg = 35.0,
            openings = listOf(movingDoor)
        )

        val aligned = FloorplanGeometry.RoomAlignmentEngine.alignBySharedDoor(
            movingRoom = moving,
            movingOpening = movingDoor,
            anchorRoom = anchor,
            anchorOpening = anchorDoor
        )

        val anchorPos = FloorplanGeometry.openingWorldCenter(anchor, anchorDoor)!!
        val alignedPos = FloorplanGeometry.openingWorldCenter(aligned, movingDoor)!!
        val distanceBetweenDoorCenters = hypot(alignedPos.x - anchorPos.x, alignedPos.y - anchorPos.y)

        // Expected separation equals average combined wall thickness = (0.20 + 0.20) / 2 = 0.20m
        assertEquals(0.20, distanceBetweenDoorCenters, 1e-4)
    }

    @Test
    fun dxfExporterProducesValidLayeredCadDocument() {
        val room = rectRoom("r1", "Office", 4.0, 3.5).copy(
            openings = listOf(
                WallOpening(wallIndex = 0, type = OpeningType.WINDOW, positionRatio = 0.5),
                WallOpening(wallIndex = 2, type = OpeningType.DOOR, positionRatio = 0.4, swing = DoorSwing.INWARD_LEFT)
            )
        )
        val project = FloorplanProject(name = "Test Plan", rooms = listOf(room))
        val dxf = DxfFloorplanExporter.generateDxf(project, UnitSystem.METRIC)

        assertTrue(dxf.contains("SECTION\n2\nHEADER"))
        assertTrue(dxf.contains("LAYER\n2\nWALLS"))
        assertTrue(dxf.contains("LAYER\n2\nDOORS"))
        assertTrue(dxf.contains("LAYER\n2\nWINDOWS"))
        assertTrue(dxf.contains("0\nARC\n8\nDOOR_SWING"))
        assertTrue(dxf.trimEnd().endsWith("EOF"))
    }
}

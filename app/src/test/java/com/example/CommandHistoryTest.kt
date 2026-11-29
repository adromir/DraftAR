package com.example

import com.example.ar.Point3D
import com.example.domain.AddRoomCommand
import com.example.domain.ArScanSnapshot
import com.example.domain.ClearArScanCommand
import com.example.domain.CommandHistoryManager
import com.example.domain.DeleteRoomCommand
import com.example.domain.DoorSwing
import com.example.domain.FloorplanGeometry
import com.example.domain.OpeningType
import com.example.domain.PlaceArCornerCommand
import com.example.domain.PlaceArOpeningCommand
import com.example.domain.Point2D
import com.example.domain.ReplaceAllRoomsCommand
import com.example.domain.Room
import com.example.domain.TransformRoomCommand
import com.example.domain.UpdateRoomCommand
import com.example.domain.WallOpening
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CommandHistoryTest {

    private fun sampleRectRoom(
        id: String,
        name: String,
        width: Double = 4.0,
        depth: Double = 3.0,
        offsetX: Double = 0.0,
        offsetY: Double = 0.0,
        rotationDeg: Double = 0.0
    ): Room = Room(
        id = id,
        name = name,
        corners = listOf(
            Point2D(0.0, 0.0),
            Point2D(width, 0.0),
            Point2D(width, depth),
            Point2D(0.0, depth)
        ),
        offsetX = offsetX,
        offsetY = offsetY,
        rotationDeg = rotationDeg
    )

    @Test
    fun arScanPlaceCornersAndOpeningsUndoRedoSequence() {
        val history = CommandHistoryManager<ArScanSnapshot>(maxDepth = 20)
        var snapshot = ArScanSnapshot()

        val c1 = Point3D(0.0, 0.0, 0.0)
        val c2 = Point3D(4.0, 0.0, 0.0)
        val c3 = Point3D(4.0, 0.0, 3.0)
        val door = WallOpening(
            id = "door-1",
            wallIndex = 0,
            type = OpeningType.DOOR,
            positionRatio = 0.5,
            widthMeters = 0.90,
            swing = DoorSwing.INWARD_LEFT
        )
        val window = WallOpening(
            id = "win-1",
            wallIndex = 1,
            type = OpeningType.WINDOW,
            positionRatio = 0.4,
            widthMeters = 1.20
        )

        snapshot = history.execute(PlaceArCornerCommand(c1, 1), snapshot)
        snapshot = history.execute(PlaceArCornerCommand(c2, 2), snapshot)
        snapshot = history.execute(PlaceArOpeningCommand(door), snapshot)
        snapshot = history.execute(PlaceArCornerCommand(c3, 3), snapshot)
        snapshot = history.execute(PlaceArOpeningCommand(window), snapshot)

        assertEquals(3, snapshot.corners3D.size)
        assertEquals(2, snapshot.openings.size)
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)
        assertEquals("Place Standard Window on Wall 2", history.nextUndoDescription)

        // Undo window
        val undo1 = history.undo(snapshot)
        assertNotNull(undo1)
        snapshot = undo1!!.first
        assertEquals(1, snapshot.openings.size)
        assertEquals(3, snapshot.corners3D.size)
        assertTrue(history.canRedo)
        assertEquals("Place Standard Window on Wall 2", history.nextRedoDescription)

        // Undo corner 3
        val undo2 = history.undo(snapshot)
        assertNotNull(undo2)
        snapshot = undo2!!.first
        assertEquals(2, snapshot.corners3D.size)
        assertEquals(1, snapshot.openings.size)
        assertEquals("Place Corner 3", undo2.second)

        // Undo door
        val undo3 = history.undo(snapshot)
        assertNotNull(undo3)
        snapshot = undo3!!.first
        assertEquals(0, snapshot.openings.size)
        assertEquals(2, snapshot.corners3D.size)

        // Redo door, corner 3, and window
        snapshot = history.redo(snapshot)!!.first
        assertEquals(1, snapshot.openings.size)
        snapshot = history.redo(snapshot)!!.first
        assertEquals(3, snapshot.corners3D.size)
        snapshot = history.redo(snapshot)!!.first
        assertEquals(2, snapshot.openings.size)
        assertFalse(history.canRedo)
    }

    @Test
    fun executingNewCommandAfterUndoClearsRedoBranch() {
        val history = CommandHistoryManager<ArScanSnapshot>()
        var snapshot = ArScanSnapshot()

        snapshot = history.execute(PlaceArCornerCommand(Point3D(0.0, 0.0, 0.0), 1), snapshot)
        snapshot = history.execute(PlaceArCornerCommand(Point3D(3.0, 0.0, 0.0), 2), snapshot)
        snapshot = history.undo(snapshot)!!.first
        assertTrue(history.canRedo)

        // Branch with a different second corner
        val alternateCorner = Point3D(5.5, 0.0, 0.0)
        snapshot = history.execute(PlaceArCornerCommand(alternateCorner, 2), snapshot)

        assertFalse(history.canRedo)
        assertNull(history.redo(snapshot))
        assertEquals(2, snapshot.corners3D.size)
        assertEquals(5.5, snapshot.corners3D[1].x, 1e-6)
    }

    @Test
    fun clearArScanCommandIsFullyReversible() {
        val history = CommandHistoryManager<ArScanSnapshot>()
        var snapshot = ArScanSnapshot(
            corners3D = listOf(Point3D(0.0, 0.0, 0.0), Point3D(4.0, 0.0, 0.0), Point3D(4.0, 0.0, 3.0)),
            openings = listOf(WallOpening(id = "d1", wallIndex = 0, type = OpeningType.DOOR))
        )

        val beforeClear = snapshot
        snapshot = history.execute(ClearArScanCommand(beforeClear), snapshot)
        assertTrue(snapshot.corners3D.isEmpty())
        assertTrue(snapshot.openings.isEmpty())

        snapshot = history.undo(snapshot)!!.first
        assertEquals(beforeClear, snapshot)

        snapshot = history.redo(snapshot)!!.first
        assertTrue(snapshot.corners3D.isEmpty())
    }

    @Test
    fun blueprintWallResizeAndOpeningUpdatesUndoRedo() {
        val history = CommandHistoryManager<List<Room>>()
        val room = sampleRectRoom("r1", "Living Room", width = 4.0, depth = 3.0)
        var rooms = listOf(room)

        val resizedRoom = FloorplanGeometry.resizeWall(room, wallIndex = 0, newLengthMeters = 5.5)
        rooms = history.execute(
            UpdateRoomCommand(room.id, room, resizedRoom, "Resize Wall 1"),
            rooms
        )

        assertEquals(5.5, FloorplanGeometry.worldWalls(rooms[0])[0].lengthMeters, 1e-3)

        val addedDoor = WallOpening(id = "door-a", wallIndex = 0, type = OpeningType.DOOR)
        val withDoorRoom = resizedRoom.copy(openings = resizedRoom.openings + addedDoor)
        rooms = history.execute(
            UpdateRoomCommand(room.id, resizedRoom, withDoorRoom, "Add Single Door"),
            rooms
        )
        assertEquals(1, rooms[0].openings.size)

        // Undo door addition
        rooms = history.undo(rooms)!!.first
        assertTrue(rooms[0].openings.isEmpty())
        assertEquals(5.5, FloorplanGeometry.worldWalls(rooms[0])[0].lengthMeters, 1e-3)

        // Undo wall resize
        rooms = history.undo(rooms)!!.first
        assertEquals(4.0, FloorplanGeometry.worldWalls(rooms[0])[0].lengthMeters, 1e-3)

        // Redo both
        rooms = history.redo(rooms)!!.first
        assertEquals(5.5, FloorplanGeometry.worldWalls(rooms[0])[0].lengthMeters, 1e-3)
        rooms = history.redo(rooms)!!.first
        assertEquals(1, rooms[0].openings.size)
    }

    @Test
    fun coalescedDragViaRecordExecutedUndoesAndRedoesAtomically() {
        val history = CommandHistoryManager<List<Room>>()
        val startRoom = sampleRectRoom("r1", "Kitchen", offsetX = 0.0, offsetY = 0.0, rotationDeg = 0.0)
        // Simulate live drag updates already applied to state
        val movedRoom = startRoom.copy(offsetX = 4.15, offsetY = 0.0, rotationDeg = 90.0)
        var rooms = listOf(movedRoom)

        history.recordExecuted(
            TransformRoomCommand(
                roomId = startRoom.id,
                beforeOffsetX = startRoom.offsetX,
                beforeOffsetY = startRoom.offsetY,
                beforeRotationDeg = startRoom.rotationDeg,
                afterOffsetX = movedRoom.offsetX,
                afterOffsetY = movedRoom.offsetY,
                afterRotationDeg = movedRoom.rotationDeg,
                description = "Move Kitchen"
            )
        )

        assertEquals(1, history.undoCount)

        rooms = history.undo(rooms)!!.first
        assertEquals(0.0, rooms[0].offsetX, 1e-6)
        assertEquals(0.0, rooms[0].offsetY, 1e-6)
        assertEquals(0.0, rooms[0].rotationDeg, 1e-6)

        rooms = history.redo(rooms)!!.first
        assertEquals(4.15, rooms[0].offsetX, 1e-6)
        assertEquals(90.0, rooms[0].rotationDeg, 1e-6)
    }

    @Test
    fun deleteRoomCommandRestoresRoomAtOriginalIndex() {
        val history = CommandHistoryManager<List<Room>>()
        val r1 = sampleRectRoom("r1", "Living")
        val r2 = sampleRectRoom("r2", "Hallway")
        val r3 = sampleRectRoom("r3", "Bedroom")
        var rooms = listOf(r1, r2, r3)

        rooms = history.execute(DeleteRoomCommand(r2, originalIndex = 1), rooms)
        assertEquals(listOf("r1", "r3"), rooms.map { it.id })

        rooms = history.undo(rooms)!!.first
        assertEquals(listOf("r1", "r2", "r3"), rooms.map { it.id })

        rooms = history.redo(rooms)!!.first
        assertEquals(listOf("r1", "r3"), rooms.map { it.id })
    }

    @Test
    fun addAndReplaceAllRoomsCommandsUndoAndRedoCleanly() {
        val history = CommandHistoryManager<List<Room>>()
        val r1 = sampleRectRoom("r1", "Living", offsetX = 0.0, offsetY = 0.0)
        val r2 = sampleRectRoom("r2", "Kitchen", offsetX = 4.4, offsetY = 0.2)
        var rooms = listOf(r1)

        rooms = history.execute(AddRoomCommand(r2), rooms)
        assertEquals(2, rooms.size)

        val aligned = listOf(r1, r2.copy(offsetX = 4.15, offsetY = 0.0))
        rooms = history.execute(ReplaceAllRoomsCommand(rooms, aligned, "Auto-Align Rooms"), rooms)
        assertEquals(4.15, rooms[1].offsetX, 1e-6)
        assertEquals(0.0, rooms[1].offsetY, 1e-6)

        // Undo auto-align
        rooms = history.undo(rooms)!!.first
        assertEquals(4.4, rooms[1].offsetX, 1e-6)
        assertEquals(0.2, rooms[1].offsetY, 1e-6)

        // Undo add room
        rooms = history.undo(rooms)!!.first
        assertEquals(1, rooms.size)
        assertEquals("r1", rooms[0].id)
    }

    @Test
    fun historyRespectsMaxDepthAndHandlesEmptyStacks() {
        val history = CommandHistoryManager<ArScanSnapshot>(maxDepth = 3)
        var snapshot = ArScanSnapshot()

        assertNull(history.undo(snapshot))
        assertNull(history.redo(snapshot))

        for (i in 1..5) {
            snapshot = history.execute(PlaceArCornerCommand(Point3D(i.toDouble(), 0.0, 0.0), i), snapshot)
        }

        assertEquals(3, history.undoCount)
        assertEquals("Place Corner 5", history.nextUndoDescription)

        // Can undo at most 3 times
        repeat(3) {
            val res = history.undo(snapshot)
            assertNotNull(res)
            snapshot = res!!.first
        }
        assertFalse(history.canUndo)
        assertNull(history.undo(snapshot))
        assertEquals(2, snapshot.corners3D.size)
    }
}

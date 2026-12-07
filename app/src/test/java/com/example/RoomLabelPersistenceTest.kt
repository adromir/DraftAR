package com.example

import com.example.data.FloorplanJsonMapper
import com.example.data.RoomLabelEntity
import com.example.data.RoomLabelValidator
import com.example.domain.FloorplanProject
import com.example.domain.Point2D
import com.example.domain.Room
import com.example.ui.components.RoomLabelPreset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class RoomLabelPersistenceTest {

    @Test
    fun normalizeLabel_trimsCollapsesWhitespaceAndUsesFallback() {
        assertEquals("Kitchen", RoomLabelValidator.normalizeLabel("  Kitchen  ", "Room 1"))
        assertEquals("Master Bedroom", RoomLabelValidator.normalizeLabel("  Master   Bedroom ", "Room 1"))
        assertEquals("Room 1", RoomLabelValidator.normalizeLabel("   ", "Room 1"))
        assertEquals(
            RoomLabelValidator.MAX_LABEL_LENGTH,
            RoomLabelValidator.normalizeLabel("A".repeat(80), "Room 1").length
        )
    }

    @Test
    fun applyStoredRoomLabels_mergesRoomLabelEntitiesOntoMatchingProjectRooms() {
        val room1 = Room(
            id = "r1",
            name = "Room 1",
            corners = listOf(Point2D(0.0, 0.0), Point2D(4.0, 0.0), Point2D(4.0, 3.0), Point2D(0.0, 3.0))
        )
        val room2 = Room(
            id = "r2",
            name = "Room 2",
            corners = listOf(Point2D(0.0, 0.0), Point2D(3.0, 0.0), Point2D(3.0, 3.0), Point2D(0.0, 3.0))
        )
        val project = FloorplanProject(
            id = "proj_1",
            name = "Apartment",
            rooms = listOf(room1, room2)
        )

        val storedLabels = listOf(
            RoomLabelEntity(roomId = "r1", projectId = "proj_1", label = "Kitchen"),
            RoomLabelEntity(roomId = "r2", projectId = "proj_1", label = "Bedroom"),
            RoomLabelEntity(roomId = "r1", projectId = "other_project", label = "Wrong Project")
        )

        val merged = FloorplanJsonMapper.applyStoredRoomLabels(project, storedLabels)

        assertEquals("Kitchen", merged.rooms[0].name)
        assertEquals("Bedroom", merged.rooms[1].name)
        assertEquals(room1.corners, merged.rooms[0].corners)
    }

    @Test
    fun presets_includeKitchenAndBedroom() {
        assertTrue(RoomLabelPreset.KITCHEN in RoomLabelPreset.entries)
        assertTrue(RoomLabelPreset.BEDROOM in RoomLabelPreset.entries)
        assertEquals(8, RoomLabelPreset.entries.size)
    }
}

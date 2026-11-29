package com.example.network

import com.example.domain.FloorplanGeometry
import com.example.domain.FloorplanProject
import com.example.domain.UnitSystem
import com.squareup.moshi.JsonClass

@JsonClass(generateAdapter = true)
data class DesktopFloorplanPayload(
    val schemaVersion: String = "1.0",
    val exportedBy: String = "DraftAR-Android",
    val exportedAtEpochMs: Long = System.currentTimeMillis(),
    val projectId: String,
    val name: String,
    val description: String,
    val floorLevel: String,
    val unitSystem: String,
    val totalAreaSqMeters: Double,
    val roomCount: Int,
    val rooms: List<DesktopRoomPayload>,
    val dxfCadContent: String? = null
)

@JsonClass(generateAdapter = true)
data class DesktopRoomPayload(
    val id: String,
    val name: String,
    val areaSqMeters: Double,
    val perimeterMeters: Double,
    val ceilingHeightMeters: Double,
    val wallThicknessMeters: Double,
    val offsetX: Double,
    val offsetY: Double,
    val rotationDeg: Double,
    val worldPolygonMeters: List<DesktopPointPayload>,
    val walls: List<DesktopWallPayload>
)

@JsonClass(generateAdapter = true)
data class DesktopPointPayload(
    val x: Double,
    val y: Double
)

@JsonClass(generateAdapter = true)
data class DesktopWallPayload(
    val wallIndex: Int,
    val startX: Double,
    val startY: Double,
    val endX: Double,
    val endY: Double,
    val lengthMeters: Double,
    val openings: List<DesktopOpeningPayload>
)

@JsonClass(generateAdapter = true)
data class DesktopOpeningPayload(
    val id: String,
    val type: String,
    val positionRatio: Double,
    val widthMeters: Double,
    val heightMeters: Double,
    val sillHeightMeters: Double,
    val swing: String,
    val label: String
)

object DesktopPayloadBuilder {
    fun build(
        project: FloorplanProject,
        unitSystem: UnitSystem,
        dxfContent: String?
    ): DesktopFloorplanPayload {
        val rooms = project.rooms.map { room ->
            val worldPts = FloorplanGeometry.worldCorners(room)
            val worldWalls = FloorplanGeometry.worldWalls(room)
            DesktopRoomPayload(
                id = room.id,
                name = room.name,
                areaSqMeters = FloorplanGeometry.areaSqMeters(room),
                perimeterMeters = FloorplanGeometry.perimeterMeters(room.corners),
                ceilingHeightMeters = room.ceilingHeightMeters,
                wallThicknessMeters = room.wallThicknessMeters,
                offsetX = room.offsetX,
                offsetY = room.offsetY,
                rotationDeg = room.rotationDeg,
                worldPolygonMeters = worldPts.map { DesktopPointPayload(it.x, it.y) },
                walls = worldWalls.map { wall ->
                    val openings = room.openings.filter { it.wallIndex == wall.wallIndex }.map { op ->
                        DesktopOpeningPayload(
                            id = op.id,
                            type = op.type.name,
                            positionRatio = op.positionRatio,
                            widthMeters = op.widthMeters,
                            heightMeters = op.heightMeters,
                            sillHeightMeters = op.sillHeightMeters,
                            swing = op.swing.name,
                            label = op.label
                        )
                    }
                    DesktopWallPayload(
                        wallIndex = wall.wallIndex,
                        startX = wall.start.x,
                        startY = wall.start.y,
                        endX = wall.end.x,
                        endY = wall.end.y,
                        lengthMeters = wall.lengthMeters,
                        openings = openings
                    )
                }
            )
        }
        return DesktopFloorplanPayload(
            projectId = project.id,
            name = project.name,
            description = project.description,
            floorLevel = project.floorLevel,
            unitSystem = unitSystem.name,
            totalAreaSqMeters = FloorplanGeometry.totalProjectAreaSqMeters(project),
            roomCount = project.rooms.size,
            rooms = rooms,
            dxfCadContent = dxfContent
        )
    }
}

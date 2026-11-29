package com.example.domain

import com.squareup.moshi.JsonClass
import java.util.UUID

@JsonClass(generateAdapter = true)
data class Point2D(
    val x: Double, // meters
    val y: Double  // meters (plan view Z axis from ARCore)
)

enum class OpeningType(val label: String, val defaultWidthM: Double, val defaultHeightM: Double, val defaultSillM: Double) {
    DOOR("Single Door", 0.90, 2.10, 0.0),
    DOUBLE_DOOR("Double Door", 1.60, 2.10, 0.0),
    SLIDING_DOOR("Sliding Door", 1.50, 2.10, 0.0),
    WINDOW("Standard Window", 1.20, 1.30, 0.90),
    FLOOR_TO_CEILING_WINDOW("Full Window", 1.80, 2.20, 0.15)
}

fun OpeningType.isDoor(): Boolean =
    this == OpeningType.DOOR || this == OpeningType.DOUBLE_DOOR || this == OpeningType.SLIDING_DOOR

enum class DoorSwing(val label: String) {
    INWARD_LEFT("Inward Left"),
    INWARD_RIGHT("Inward Right"),
    OUTWARD_LEFT("Outward Left"),
    OUTWARD_RIGHT("Outward Right")
}

@JsonClass(generateAdapter = true)
data class WallOpening(
    val id: String = UUID.randomUUID().toString(),
    val wallIndex: Int,
    val type: OpeningType,
    /** Distance from wall start corner to opening center, normalized in [0.05..0.95] */
    val positionRatio: Double = 0.5,
    val widthMeters: Double = type.defaultWidthM,
    val heightMeters: Double = type.defaultHeightM,
    val sillHeightMeters: Double = type.defaultSillM,
    val swing: DoorSwing = DoorSwing.INWARD_LEFT,
    val label: String = ""
)

@JsonClass(generateAdapter = true)
data class Room(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    /** Closed polygon vertices in room-local meters (counter-clockwise or clockwise) */
    val corners: List<Point2D>,
    val openings: List<WallOpening> = emptyList(),
    /** World placement transform in meters & degrees for multi-room alignment */
    val offsetX: Double = 0.0,
    val offsetY: Double = 0.0,
    val rotationDeg: Double = 0.0,
    val ceilingHeightMeters: Double = 2.70,
    val wallThicknessMeters: Double = 0.15,
    val colorIndex: Int = 0
)

@JsonClass(generateAdapter = true)
data class FloorplanProject(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val description: String = "",
    val floorLevel: String = "Ground Floor",
    val rooms: List<Room> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis()
)

enum class UnitSystem(val shortLabel: String) {
    METRIC("Metric (m)"),
    IMPERIAL("Imperial (ft)")
}

data class ServerConfig(
    val baseUrl: String = "http://192.168.1.100:8080",
    val endpointPath: String = "/api/v1/floorplans",
    val healthPath: String = "/health",
    val apiKey: String = "",
    val includeDxfInJson: Boolean = true
)

data class SyncLogEntry(
    val id: Long = 0,
    val projectId: String,
    val projectName: String,
    val targetUrl: String,
    val statusCode: Int,
    val success: Boolean,
    val message: String,
    val latencyMs: Long,
    val timestamp: Long = System.currentTimeMillis()
)

data class WallSegment(
    val roomId: String,
    val wallIndex: Int,
    val start: Point2D,
    val end: Point2D,
    val lengthMeters: Double,
    val angleRad: Double,
    val normalX: Double,
    val normalY: Double
)

data class SnapGuide(
    val start: Point2D,
    val end: Point2D,
    val label: String
)

data class MagneticSnapResult(
    val offsetX: Double,
    val offsetY: Double,
    val rotationDeg: Double,
    val snapped: Boolean,
    val guides: List<SnapGuide> = emptyList()
)

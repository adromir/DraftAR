package com.example

import com.example.ar.FloorAlignmentState
import com.example.ar.FloorPlaneRole
import com.example.ar.PlaneCandidate
import com.example.ar.PlaneSelector
import com.example.ar.Point3D
import com.example.ar.TrackedPlaneKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class PlaneSelectorTest {

    private val identityVp = FloatArray(16).apply {
        this[0] = 1f; this[5] = 1f; this[10] = 1f; this[15] = 1f
    }

    /** Deterministic pure-JVM screen projector mapping (x, z) onto a 1080x1920 viewport. */
    private val testProjector: (Float, Float, Float, FloatArray, Int, Int) -> Pair<Float, Float>? =
        { wx, _, wz, _, w, h ->
            (w * 0.5f + wx * 120f) to (h * 0.5f + wz * 120f)
        }

    @Test
    fun select_returnsSearchingWhenOnlyWallsCeilingsOrSubsumedPlanesExist() {
        val candidates = listOf(
            PlaneCandidate(
                id = "wall_1",
                kind = TrackedPlaneKind.VERTICAL,
                isTracking = true,
                isSubsumed = false,
                centerWorld = Point3D(0.0, 0.5, -2.0),
                extentX = 3.0f,
                extentZ = 2.5f,
                worldPolygon = emptyList()
            ),
            PlaneCandidate(
                id = "ceiling_1",
                kind = TrackedPlaneKind.HORIZONTAL_DOWNWARD_FACING,
                isTracking = true,
                isSubsumed = false,
                centerWorld = Point3D(0.0, 2.7, -1.5),
                extentX = 4.0f,
                extentZ = 4.0f,
                worldPolygon = emptyList()
            ),
            PlaneCandidate(
                id = "subsumed_floor",
                kind = TrackedPlaneKind.HORIZONTAL_UPWARD_FACING,
                isTracking = true,
                isSubsumed = true,
                centerWorld = Point3D(0.0, 0.0, -1.5),
                extentX = 2.0f,
                extentZ = 2.0f,
                worldPolygon = emptyList()
            ),
            PlaneCandidate(
                id = "paused_floor",
                kind = TrackedPlaneKind.HORIZONTAL_UPWARD_FACING,
                isTracking = false,
                isSubsumed = false,
                centerWorld = Point3D(0.0, 0.0, -1.5),
                extentX = 2.0f,
                extentZ = 2.0f,
                worldPolygon = emptyList()
            )
        )

        val selection = PlaneSelector.select(
            candidates = candidates,
            cameraPositionY = 1.45,
            reticleWorldPoint = null,
            cameraTiltDownDegrees = 22f,
            viewProjMatrix = identityVp,
            viewportWidth = 1080,
            viewportHeight = 1920,
            projector = testProjector
        )

        assertEquals(FloorAlignmentState.SEARCHING, selection.alignmentState)
        assertTrue(selection.floorPlanes.isEmpty())
        assertFalse(selection.isReticleOnFloor)
    }

    @Test
    fun select_identifiesTrueFloorOverElevatedTableAndMergesCoplanarFloorPatch() {
        val table = PlaneCandidate(
            id = "table_surface",
            kind = TrackedPlaneKind.HORIZONTAL_UPWARD_FACING,
            isTracking = true,
            isSubsumed = false,
            centerWorld = Point3D(0.0, 0.78, -1.2),
            extentX = 1.8f,
            extentZ = 1.0f,
            worldPolygon = emptyList(),
            isReticleHit = false
        )
        val primaryFloor = PlaneCandidate(
            id = "main_floor",
            kind = TrackedPlaneKind.HORIZONTAL_UPWARD_FACING,
            isTracking = true,
            isSubsumed = false,
            centerWorld = Point3D(0.0, 0.0, -2.0),
            extentX = 3.2f,
            extentZ = 2.6f,
            worldPolygon = emptyList(),
            isReticleHit = true
        )
        val adjacentFloor = PlaneCandidate(
            id = "hallway_floor",
            kind = TrackedPlaneKind.HORIZONTAL_UPWARD_FACING,
            isTracking = true,
            isSubsumed = false,
            centerWorld = Point3D(2.5, 0.04, -2.0),
            extentX = 1.4f,
            extentZ = 1.6f,
            worldPolygon = emptyList(),
            isReticleHit = false
        )

        val selection = PlaneSelector.select(
            candidates = listOf(table, adjacentFloor, primaryFloor),
            cameraPositionY = 1.50,
            reticleWorldPoint = Point3D(0.1, 0.0, -1.9),
            cameraTiltDownDegrees = 38f,
            viewProjMatrix = identityVp,
            viewportWidth = 1080,
            viewportHeight = 1920,
            projector = testProjector
        )

        assertEquals(FloorAlignmentState.ALIGNED_READY, selection.alignmentState)
        assertEquals("main_floor", selection.primaryFloorId)
        assertEquals(2, selection.floorPlanes.size)
        assertTrue(selection.floorPlanes.none { it.id == "table_surface" })
        assertEquals(FloorPlaneRole.PRIMARY_FLOOR, selection.primaryFloor?.role)
        assertTrue(selection.isReticleOnFloor)
        assertEquals(24, selection.reticleFloorRing.size)
        assertTrue("Expected projected perspective grid lines", selection.primaryFloor!!.gridLines.isNotEmpty())
        assertEquals(4, selection.primaryFloor!!.screenPolygon.size)
        assertTrue(selection.alignmentProgress >= 0.85f)
    }

    @Test
    fun select_reportsFloorDetectedWhenReticleIsAimedAboveFloor() {
        val floor = PlaneCandidate(
            id = "floor_1",
            kind = TrackedPlaneKind.HORIZONTAL_UPWARD_FACING,
            isTracking = true,
            isSubsumed = false,
            centerWorld = Point3D(0.0, 0.0, -2.0),
            extentX = 2.5f,
            extentZ = 2.5f,
            worldPolygon = emptyList(),
            isReticleHit = false
        )

        val selection = PlaneSelector.select(
            candidates = listOf(floor),
            cameraPositionY = 1.45,
            reticleWorldPoint = Point3D(0.0, 1.15, -2.0), // aiming at wall mid-height
            cameraTiltDownDegrees = 10f,
            viewProjMatrix = identityVp,
            viewportWidth = 1080,
            viewportHeight = 1920,
            projector = testProjector
        )

        assertEquals(FloorAlignmentState.FLOOR_DETECTED, selection.alignmentState)
        assertFalse(selection.isReticleOnFloor)
        assertTrue(selection.reticleFloorRing.isEmpty())
        assertNotNull(selection.primaryFloor?.centerScreen)
    }
}

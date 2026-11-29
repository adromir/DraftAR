package com.example

import com.example.ar.Point3D
import com.example.domain.OpeningType
import com.example.domain.UnitSystem
import com.example.domain.WallOpening
import com.example.ui.components.ArDimensionOverlayCalculator
import com.example.ui.components.ArTrackedLineKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt
import kotlin.math.tan

class ArDimensionOverlayCalculatorTest {

    /** Pure-JVM column-major perspective * lookAt VP matrix matching OpenGL / ARCore conventions. */
    private fun buildViewProjMatrix(
        eyeX: Float,
        eyeY: Float,
        eyeZ: Float,
        centerX: Float,
        centerY: Float,
        centerZ: Float,
        fovYDeg: Float = 60f,
        aspect: Float = 1080f / 2340f,
        near: Float = 0.05f,
        far: Float = 100f
    ): List<Float> {
        // Forward (from eye toward center)
        var fx = centerX - eyeX
        var fy = centerY - eyeY
        var fz = centerZ - eyeZ
        val fLen = sqrt(fx * fx + fy * fy + fz * fz)
        fx /= fLen; fy /= fLen; fz /= fLen

        // Up = (0, 1, 0), Side = f x up
        var sx = fy * 0f - fz * 1f
        var sy = fz * 0f - fx * 0f
        var sz = fx * 1f - fy * 0f
        val sLen = sqrt(sx * sx + sy * sy + sz * sz)
        sx /= sLen; sy /= sLen; sz /= sLen

        // True up u = s x f
        val ux = sy * fz - sz * fy
        val uy = sz * fx - sx * fz
        val uz = sx * fy - sy * fx

        val view = floatArrayOf(
            sx, ux, -fx, 0f,
            sy, uy, -fy, 0f,
            sz, uz, -fz, 0f,
            -(sx * eyeX + sy * eyeY + sz * eyeZ),
            -(ux * eyeX + uy * eyeY + uz * eyeZ),
            (fx * eyeX + fy * eyeY + fz * eyeZ),
            1f
        )

        val f = (1.0 / tan(Math.toRadians(fovYDeg.toDouble()) / 2.0)).toFloat()
        val proj = floatArrayOf(
            f / aspect, 0f, 0f, 0f,
            0f, f, 0f, 0f,
            0f, 0f, (far + near) / (near - far), -1f,
            0f, 0f, (2f * far * near) / (near - far), 0f
        )

        val vp = FloatArray(16)
        for (col in 0 until 4) {
            for (row in 0 until 4) {
                var sum = 0f
                for (k in 0 until 4) {
                    sum += proj[k * 4 + row] * view[col * 4 + k]
                }
                vp[col * 4 + row] = sum
            }
        }
        return vp.toList()
    }

    @Test
    fun dimensionLabelsFloatAboveTrackedWallsAndLiveLineUpdatesDynamicallyWithCamera() {
        val corners = listOf(
            Point3D(-1.5, 0.0, -3.5),
            Point3D(1.5, 0.0, -3.5) // 3.00 m horizontal wall in front of camera
        )

        // Frame 1: camera aimed at (1.5, 0.0, -1.5) -> 2.00 m live measurement from corner 2
        val targetFrame1 = Point3D(1.5, 0.0, -1.5)
        val vp1 = buildViewProjMatrix(
            eyeX = 0f, eyeY = 1.5f, eyeZ = 1.0f,
            centerX = 0.2f, centerY = 0f, centerZ = -2.8f
        )
        val frame1 = ArDimensionOverlayCalculator.computeOverlay(
            placedCorners3D = corners,
            openings = emptyList(),
            projectedCornersFallback = emptyList(),
            viewProjMatrix = vp1,
            liveTargetPoint3D = targetFrame1,
            isSnapped90 = true,
            isReadyToClose = false,
            unitSystem = UnitSystem.METRIC,
            viewportWidth = 1080f,
            viewportHeight = 2340f,
            topSafeInsetPx = 220f,
            bottomSafeInsetPx = 320f,
            horizontalMarginPx = 80f,
            activeLabelOffsetPx = 64f,
            wallLabelOffsetPx = 52f
        )

        val wallLabel1 = frame1.labels.firstOrNull { it.segment.kind == ArTrackedLineKind.LOCKED_WALL }
        val liveLabel1 = frame1.labels.firstOrNull { it.segment.kind == ArTrackedLineKind.ACTIVE_MEASUREMENT }
        assertNotNull(wallLabel1)
        assertNotNull(liveLabel1)

        assertEquals("3.00 m", wallLabel1!!.formattedDistance)
        assertEquals("W1", wallLabel1.prefixTag)
        // Strictly positioned above the tracked wall line (smaller screen Y is higher)
        assertTrue("Expected label above line", wallLabel1.labelY < wallLabel1.anchorY)

        assertEquals("2.00 m", liveLabel1!!.formattedDistance)
        assertEquals("90°", liveLabel1.prefixTag)
        assertTrue("Expected live label above active line", liveLabel1.labelY < liveLabel1.anchorY)

        // Frame 2: user moves camera further along wall -> reticle shifts to (1.5, 0.0, -0.25) -> 3.25 m
        val targetFrame2 = Point3D(1.5, 0.0, -0.25)
        val vp2 = buildViewProjMatrix(
            eyeX = 0.5f, eyeY = 1.5f, eyeZ = 1.8f,
            centerX = 0.5f, centerY = 0f, centerZ = -2.2f
        )
        val frame2 = ArDimensionOverlayCalculator.computeOverlay(
            placedCorners3D = corners,
            openings = emptyList(),
            projectedCornersFallback = emptyList(),
            viewProjMatrix = vp2,
            liveTargetPoint3D = targetFrame2,
            isSnapped90 = false,
            isReadyToClose = false,
            unitSystem = UnitSystem.METRIC,
            viewportWidth = 1080f,
            viewportHeight = 2340f,
            topSafeInsetPx = 220f,
            bottomSafeInsetPx = 320f,
            horizontalMarginPx = 80f,
            activeLabelOffsetPx = 64f,
            wallLabelOffsetPx = 52f
        )

        val liveLabel2 = frame2.labels.firstOrNull { it.segment.kind == ArTrackedLineKind.ACTIVE_MEASUREMENT }
        assertNotNull(liveLabel2)
        assertEquals("3.25 m", liveLabel2!!.formattedDistance)
        assertNotEquals(liveLabel1.anchorX, liveLabel2.anchorX, 1f)
    }

    @Test
    fun nearPlaneClippingPreservesVisibleWallLabelWhenOneCornerMovesBehindCamera() {
        // Wall runs from behind the camera (z = +2.5) to in front of the camera (z = -4.0)
        val startBehindCamera = Point3D(0.0, 0.0, 2.5)
        val endInFrontOfCamera = Point3D(0.0, 0.0, -4.0) // True wall length = 6.50 m
        val vp = buildViewProjMatrix(
            eyeX = 0f, eyeY = 1.45f, eyeZ = 0f,
            centerX = 0f, centerY = 0f, centerZ = -3f
        )

        val data = ArDimensionOverlayCalculator.computeOverlay(
            placedCorners3D = listOf(startBehindCamera, endInFrontOfCamera),
            openings = emptyList(),
            projectedCornersFallback = emptyList(),
            viewProjMatrix = vp,
            liveTargetPoint3D = null,
            isSnapped90 = false,
            isReadyToClose = false,
            unitSystem = UnitSystem.METRIC,
            viewportWidth = 1080f,
            viewportHeight = 2340f,
            topSafeInsetPx = 220f,
            bottomSafeInsetPx = 320f,
            horizontalMarginPx = 80f,
            activeLabelOffsetPx = 64f,
            wallLabelOffsetPx = 52f
        )

        val wallLabel = data.labels.firstOrNull { it.segment.kind == ArTrackedLineKind.LOCKED_WALL }
        assertNotNull("Partially behind-camera wall should still keep a visible label", wallLabel)
        assertEquals("6.50 m", wallLabel!!.formattedDistance)
        assertTrue(wallLabel.labelX in 80f..1000f)
        assertTrue(wallLabel.labelY in 220f..2020f)
    }

    @Test
    fun imperialUnitFormattingAndOpeningProjectionAndCollisionDeOverlap() {
        val corners = listOf(
            Point3D(-1.0, 0.0, -3.5),
            Point3D(1.0, 0.0, -3.5),
            Point3D(1.0, 0.0, -3.45) // Close second segment to verify separation
        )
        val door = WallOpening(id = "d1", wallIndex = 0, type = OpeningType.DOOR, positionRatio = 0.5)
        val vp = buildViewProjMatrix(
            eyeX = 0f, eyeY = 1.45f, eyeZ = 0.8f,
            centerX = 0f, centerY = 0f, centerZ = -3.5f
        )

        val data = ArDimensionOverlayCalculator.computeOverlay(
            placedCorners3D = corners,
            openings = listOf(door),
            projectedCornersFallback = emptyList(),
            viewProjMatrix = vp,
            liveTargetPoint3D = Point3D(-1.0, 0.0, -3.4),
            isSnapped90 = false,
            isReadyToClose = false,
            unitSystem = UnitSystem.IMPERIAL,
            viewportWidth = 1080f,
            viewportHeight = 2340f,
            topSafeInsetPx = 200f,
            bottomSafeInsetPx = 300f,
            horizontalMarginPx = 80f,
            activeLabelOffsetPx = 64f,
            wallLabelOffsetPx = 52f,
            minLabelHorizontalGapPx = 150f,
            minLabelVerticalGapPx = 50f
        )

        assertEquals(1, data.openings.size)
        assertTrue(data.labels.isNotEmpty())
        assertTrue(data.labels.all { it.formattedDistance.contains("'") })

        // Verify no two labels overlap within threshold
        for (i in data.labels.indices) {
            for (j in i + 1 until data.labels.size) {
                val a = data.labels[i]
                val b = data.labels[j]
                val closeHoriz = abs(a.labelX - b.labelX) < 150f
                val closeVert = abs(a.labelY - b.labelY) < 46f
                assertTrue(
                    "Labels ${a.segment.id} and ${b.segment.id} should be separated",
                    !(closeHoriz && closeVert)
                )
            }
        }
    }

    @Test
    fun upwardNormalAlwaysPointsUpwardOnScreen() {
        val horizontal = ArDimensionOverlayCalculator.computeUpwardNormal(200f, 0f)
        assertTrue(horizontal.second < -0.9f)

        val reversedHorizontal = ArDimensionOverlayCalculator.computeUpwardNormal(-200f, 0f)
        assertTrue(reversedHorizontal.second < -0.9f)

        val diagonal = ArDimensionOverlayCalculator.computeUpwardNormal(120f, 90f)
        assertTrue(diagonal.second < 0f)
        assertEquals(1f, hypot(diagonal.first, diagonal.second), 1e-3f)

        val vertical = ArDimensionOverlayCalculator.computeUpwardNormal(0f, 200f)
        assertTrue(vertical.second < 0f)
        assertEquals(1f, hypot(vertical.first, vertical.second), 1e-3f)
    }
}

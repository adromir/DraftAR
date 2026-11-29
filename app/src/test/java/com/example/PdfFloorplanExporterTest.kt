package com.example

import com.example.domain.DoorSwing
import com.example.domain.FloorplanProject
import com.example.domain.OpeningType
import com.example.domain.Point2D
import com.example.domain.Room
import com.example.domain.WallOpening
import com.example.export.ExportFileManager
import com.example.export.PdfExportOptions
import com.example.export.PdfFloorplanExporter
import com.example.export.PdfScaleMode
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfFloorplanExporterTest {

    private fun buildSampleProject(): FloorplanProject {
        val living = Room(
            id = "living",
            name = "Living Room",
            corners = listOf(
                Point2D(-2.5, -2.0),
                Point2D(2.5, -2.0),
                Point2D(2.5, 2.0),
                Point2D(-2.5, 2.0)
            ),
            openings = listOf(
                WallOpening(wallIndex = 0, type = OpeningType.WINDOW, positionRatio = 0.5, widthMeters = 1.60),
                WallOpening(wallIndex = 1, type = OpeningType.DOOR, positionRatio = 0.5, widthMeters = 0.90, swing = DoorSwing.INWARD_LEFT),
                WallOpening(wallIndex = 2, type = OpeningType.DOUBLE_DOOR, positionRatio = 0.5, widthMeters = 1.60, swing = DoorSwing.OUTWARD_RIGHT)
            ),
            offsetX = 0.0,
            offsetY = 0.0
        )
        val kitchen = Room(
            id = "kitchen",
            name = "Kitchen",
            corners = listOf(
                Point2D(-1.5, -2.0),
                Point2D(1.5, -2.0),
                Point2D(1.5, 2.0),
                Point2D(-1.5, 2.0)
            ),
            openings = listOf(
                WallOpening(wallIndex = 0, type = OpeningType.FLOOR_TO_CEILING_WINDOW, positionRatio = 0.5, widthMeters = 1.80),
                WallOpening(wallIndex = 3, type = OpeningType.SLIDING_DOOR, positionRatio = 0.5, widthMeters = 1.40)
            ),
            offsetX = 4.15,
            offsetY = 0.0
        )
        return FloorplanProject(
            id = "proj_pdf_test",
            name = "Oak Residence (North)",
            floorLevel = "Ground Floor",
            rooms = listOf(living, kitchen)
        )
    }

    @Test
    fun autoScaleSelectsStandardArchitecturalDenominatorFittingA4Viewport() {
        val project = buildSampleProject()
        // Total span is ~8.15m x 4.0m + margins -> fits comfortably at 1:75 or 1:100 on A4 Landscape
        val autoScale = PdfFloorplanExporter.computeExactScaleDenominator(project, PdfScaleMode.AUTO_STANDARD)
        assertTrue("Expected standard architectural scale, got 1:$autoScale", autoScale in listOf(50, 75, 100, 125))

        // 1 meter at 1:100 on 72 pt/in PostScript A4 equals 28.346 pt (10 mm)
        val ptPerMeterAt100 = PdfFloorplanExporter.POINTS_PER_METER_1_TO_1 / 100.0
        assertEquals(28.346, ptPerMeterAt100, 0.01)
    }

    @Test
    fun fixedScaleModesOverrideAutoFitExactly() {
        val project = buildSampleProject()
        assertEquals(50, PdfFloorplanExporter.computeExactScaleDenominator(project, PdfScaleMode.SCALE_1_50))
        assertEquals(75, PdfFloorplanExporter.computeExactScaleDenominator(project, PdfScaleMode.SCALE_1_75))
        assertEquals(100, PdfFloorplanExporter.computeExactScaleDenominator(project, PdfScaleMode.SCALE_1_100))
        assertEquals(200, PdfFloorplanExporter.computeExactScaleDenominator(project, PdfScaleMode.SCALE_1_200))
    }

    @Test
    fun suggestedPdfFilenameSanitizesSpecialCharacters() {
        val project = buildSampleProject()
        assertEquals("oak_residence_north_draftar.pdf", ExportFileManager.suggestedPdfName(project))
        val defaults = PdfExportOptions()
        assertEquals(PdfScaleMode.AUTO_STANDARD, defaults.scaleMode)
        assertTrue(defaults.showGrid && defaults.showDimensions && defaults.showOpeningTags)
    }
}

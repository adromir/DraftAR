package com.example.export

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import com.example.domain.FloorplanProject
import com.example.domain.UnitSystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

data class GeneratedPdfResult(
    val file: File,
    val contentUri: Uri,
    val shareIntent: Intent,
    val viewIntent: Intent,
    val metadata: PdfRenderMetadata
)

object ExportFileManager {

    private fun safeFileName(projectName: String, ext: String): String {
        val clean = projectName.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifEmpty { "floorplan" }
        return "${clean}_draftar.$ext"
    }

    fun suggestedPdfName(project: FloorplanProject): String = safeFileName(project.name, "pdf")
    fun suggestedDxfName(project: FloorplanProject): String = safeFileName(project.name, "dxf")

    suspend fun writePdfToUri(
        context: Context,
        uri: Uri,
        project: FloorplanProject,
        unitSystem: UnitSystem,
        options: PdfExportOptions = PdfExportOptions()
    ): Result<PdfRenderMetadata> = withContext(Dispatchers.IO) {
        runCatching {
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                PdfFloorplanExporter.exportToStream(project, unitSystem, stream, options)
            } ?: error("Unable to open destination file stream")
        }
    }

    suspend fun writeDxfToUri(
        context: Context,
        uri: Uri,
        project: FloorplanProject,
        unitSystem: UnitSystem
    ): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val dxf = DxfFloorplanExporter.generateDxf(project, unitSystem)
            context.contentResolver.openOutputStream(uri)?.use { stream ->
                stream.write(dxf.toByteArray(Charsets.UTF_8))
                stream.flush()
            } ?: error("Unable to open destination file stream")
        }
    }

    /**
     * Generates a scaled PDF in app cache and prepares both a FileProvider Share Intent
     * (ACTION_SEND with ClipData + READ_URI_PERMISSION) and a direct PDF View Intent.
     */
    suspend fun generateShareablePdfResult(
        context: Context,
        project: FloorplanProject,
        unitSystem: UnitSystem,
        options: PdfExportOptions = PdfExportOptions()
    ): Result<GeneratedPdfResult> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, suggestedPdfName(project))
            val metadata = file.outputStream().use { stream ->
                PdfFloorplanExporter.exportToStream(project, unitSystem, stream, options)
            }
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val subject = "${project.name} — Floorplan Blueprint (1:${metadata.scaleDenominator})"

            val shareIntent = Intent(Intent.ACTION_SEND).apply {
                type = "application/pdf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, subject)
                putExtra(
                    Intent.EXTRA_TEXT,
                    "Architectural floorplan for ${project.name} (${metadata.roomCount} rooms, ${metadata.doorCount} doors, ${metadata.windowCount} windows) scaled at 1:${metadata.scaleDenominator}."
                )
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            val viewIntent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "application/pdf")
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }

            GeneratedPdfResult(
                file = file,
                contentUri = uri,
                shareIntent = shareIntent,
                viewIntent = viewIntent,
                metadata = metadata
            )
        }
    }

    suspend fun createShareablePdf(
        context: Context,
        project: FloorplanProject,
        unitSystem: UnitSystem,
        options: PdfExportOptions = PdfExportOptions()
    ): Result<Intent> = generateShareablePdfResult(context, project, unitSystem, options).map { it.shareIntent }

    suspend fun createShareableDxf(
        context: Context,
        project: FloorplanProject,
        unitSystem: UnitSystem
    ): Result<Intent> = withContext(Dispatchers.IO) {
        runCatching {
            val dir = File(context.cacheDir, "exports").apply { mkdirs() }
            val file = File(dir, suggestedDxfName(project))
            val dxf = DxfFloorplanExporter.generateDxf(project, unitSystem)
            file.writeText(dxf, Charsets.UTF_8)
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            Intent(Intent.ACTION_SEND).apply {
                type = "application/dxf"
                putExtra(Intent.EXTRA_STREAM, uri)
                putExtra(Intent.EXTRA_SUBJECT, "${project.name} - CAD Floorplan (DXF)")
                clipData = ClipData.newRawUri(file.name, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
        }
    }
}

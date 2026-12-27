package com.rnote.android.transfer

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

// Settings of import and export, with the names and defaults of desktop Rnote.

/** Writes defaults too, because the engine needs all fields. */
internal val prefsJson = Json { encodeDefaults = true; ignoreUnknownKeys = true }

@Serializable
enum class DocFormat {
    @SerialName("svg") SVG,
    @SerialName("pdf") PDF,
    @SerialName("xopp") XOPP,
}

@Serializable
enum class PageFormat {
    @SerialName("svg") SVG,
    @SerialName("png") PNG,
    @SerialName("jpeg") JPEG,
}

@Serializable
enum class PageOrder {
    @SerialName("row_major") ROWS,
    @SerialName("column_major") COLUMNS,
}

@Serializable
data class DocExportPrefs(
    @SerialName("with_background") val withBackground: Boolean = true,
    @SerialName("with_pattern") val withPattern: Boolean = true,
    /** Dark strokes on a light background, to save ink. */
    @SerialName("optimize_printing") val optimizePrinting: Boolean = false,
    @SerialName("export_format") val format: DocFormat = DocFormat.PDF,
    @SerialName("page_order") val order: PageOrder = PageOrder.ROWS,
)

@Serializable
data class PagesExportPrefs(
    @SerialName("with_background") val withBackground: Boolean = true,
    @SerialName("with_pattern") val withPattern: Boolean = true,
    @SerialName("optimize_printing") val optimizePrinting: Boolean = false,
    @SerialName("export_format") val format: PageFormat = PageFormat.SVG,
    @SerialName("page_order") val order: PageOrder = PageOrder.ROWS,
    @SerialName("bitmap_scalefactor") val bitmapScale: Double = 1.8,
    @SerialName("jpg_quality") val jpegQuality: Int = 85,
)

@Serializable
data class SelectionExportPrefs(
    @SerialName("with_background") val withBackground: Boolean = true,
    @SerialName("with_pattern") val withPattern: Boolean = false,
    @SerialName("optimize_printing") val optimizePrinting: Boolean = false,
    @SerialName("export_format") val format: PageFormat = PageFormat.SVG,
    @SerialName("bitmap_scalefactor") val bitmapScale: Double = 1.8,
    @SerialName("jpg_quality") val jpegQuality: Int = 85,
    val margin: Double = 12.0,
)

@Serializable
enum class PdfSpacing {
    @SerialName("continuous") CONTINUOUS,
    @SerialName("one_per_document_page") ONE_PER_PAGE,
}

@Serializable
enum class PdfPages {
    @SerialName("bitmap") BITMAP,
    @SerialName("vector") VECTOR,
}

@Serializable
data class PdfImportPrefs(
    /** Percent of the format width. Not used with [adjustDocument]. */
    @SerialName("page_width_perc") val widthPercent: Double = 50.0,
    @SerialName("page_spacing") val spacing: PdfSpacing = PdfSpacing.CONTINUOUS,
    @SerialName("pages_type") val pages: PdfPages = PdfPages.VECTOR,
    @SerialName("bitmap_scalefactor") val bitmapScale: Double = 1.8,
    /** Change format and layout of the document to fit the PDF. */
    @SerialName("adjust_document") val adjustDocument: Boolean = false,
)

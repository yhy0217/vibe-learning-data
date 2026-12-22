package com.faire.shipments.shipping_labels

import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import org.apache.pdfbox.multipdf.LayerUtility
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.rendering.PDFRenderer
import org.apache.pdfbox.util.Matrix
import java.awt.geom.AffineTransform
import java.awt.geom.Rectangle2D
import java.io.ByteArrayOutputStream
import kotlin.math.abs

private val logger = Logger.getLogger(ProductArea.SHIPPING)

internal object FedExLetterShippingLabelPdfNormalizer {
    fun normalize(pdfBytes: ByteArray): ByteArray {
        return PDDocument.load(pdfBytes).use { source ->
            if (source.numberOfPages != 1) {
                return pdfBytes
            }
            val page = source.getPage(0)
            if (!page.isLetterPage()) {
                return pdfBytes
            }
            if (page.rotation != 0 || !page.cropBoxEqualsMediaBox()) {
                logger.warn(
                    "Skipping FedEx letter PDF crop due to unexpected page layout",
                    CustomLogDetails.metadata(
                        "rotate" to page.rotation,
                        "CropBox" to page.cropBox.describe(),
                        "MediaBox" to page.mediaBox.describe(),
                    ),
                )
                return pdfBytes
            }
            val crop = detectInkCrop(source, 0, page) ?: return pdfBytes
            PDDocument().use { destination ->
                addNormalizedPage(source, crop, destination)
                save(destination)
            }
        }
    }

    private fun addNormalizedPage(
        source: PDDocument,
        crop: Rectangle2D.Float,
        destination: PDDocument,
    ) {
        val destPage = PDPage(PDRectangle(TARGET_WIDTH_PDF_PT, TARGET_HEIGHT_PDF_PT))
        destination.addPage(destPage)
        val form = LayerUtility(destination).importPageAsForm(source, 0)
        val transform = transformForCrop(crop)
        PDPageContentStream(destination, destPage).use { contentStream ->
            contentStream.addRect(0f, 0f, TARGET_WIDTH_PDF_PT, TARGET_HEIGHT_PDF_PT)
            contentStream.clip()
            contentStream.transform(Matrix(transform))
            contentStream.drawForm(form)
        }
    }

    /**
     * Finds a 4×6-like ink rectangle on a letter page, or null if the ink box is not label-sized.
     *
     * Rasterizes the page at `INK_DETECT_DPI`, then treats a pixel as ink when any RGB channel is
     * below `WHITE_THRESHOLD`. Image coordinates are top-left; PDF user space is bottom-left, so
     * pixel bounds are mapped through the media box (`scaleX`/`scaleY`, y flipped from the media
     * box top). The rectangle is padded by `CROP_PADDING` and returned only if
     * [looksLikeFourBySixLabel] is true.
     *
     * Callers skip pages with `/Rotate != 0` or CropBox ≠ MediaBox before this runs, so the pixel
     * mapping assumes Rotate 0 and CropBox == MediaBox.
     */
    private fun detectInkCrop(document: PDDocument, pageIndex: Int, page: PDPage): Rectangle2D.Float? {
        val media = page.mediaBox
        val image = PDFRenderer(document).renderImageWithDPI(pageIndex, INK_DETECT_DPI)
        val widthPx = image.width
        val heightPx = image.height
        var minPxX = widthPx
        var minPxY = heightPx
        var maxPxX = -1
        var maxPxY = -1
        for (y in 0 until heightPx) {
            for (x in 0 until widthPx) {
                val rgb = image.getRGB(x, y)
                val red = (rgb shr 16) and 0xff
                val green = (rgb shr 8) and 0xff
                val blue = rgb and 0xff
                if (red < WHITE_THRESHOLD || green < WHITE_THRESHOLD || blue < WHITE_THRESHOLD) {
                    if (x < minPxX) minPxX = x
                    if (y < minPxY) minPxY = y
                    if (x > maxPxX) maxPxX = x
                    if (y > maxPxY) maxPxY = y
                }
            }
        }
        if (maxPxX < 0) {
            return null
        }
        val scaleX = media.width / widthPx
        val scaleY = media.height / heightPx
        val minX = media.lowerLeftX + minPxX * scaleX
        val maxX = media.lowerLeftX + (maxPxX + 1) * scaleX
        val maxY = media.upperRightY - minPxY * scaleY
        val minY = media.upperRightY - (maxPxY + 1) * scaleY
        val crop = Rectangle2D.Float(
            maxOf(media.lowerLeftX, minX - CROP_PADDING),
            maxOf(media.lowerLeftY, minY - CROP_PADDING),
            minOf(media.upperRightX, maxX + CROP_PADDING) - maxOf(media.lowerLeftX, minX - CROP_PADDING),
            minOf(media.upperRightY, maxY + CROP_PADDING) - maxOf(media.lowerLeftY, minY - CROP_PADDING),
        )
        return crop.takeIf { looksLikeFourBySixLabel(it) }
    }

    private fun transformForCrop(crop: Rectangle2D.Float): AffineTransform {
        val transform = AffineTransform()
        if (crop.width > crop.height) {
            transform.translate(TARGET_WIDTH_PDF_PT.toDouble(), 0.0)
            transform.rotate(Math.PI / 2)
            val scale = minOf(TARGET_HEIGHT_PDF_PT / crop.width, TARGET_WIDTH_PDF_PT / crop.height)
            transform.scale(scale.toDouble(), scale.toDouble())
            transform.translate((-crop.x).toDouble(), (-crop.y).toDouble())
        } else {
            val scale = minOf(TARGET_WIDTH_PDF_PT / crop.width, TARGET_HEIGHT_PDF_PT / crop.height)
            val dx = (TARGET_WIDTH_PDF_PT - crop.width * scale) / 2f
            val dy = (TARGET_HEIGHT_PDF_PT - crop.height * scale) / 2f
            transform.translate(dx.toDouble(), dy.toDouble())
            transform.scale(scale.toDouble(), scale.toDouble())
            transform.translate((-crop.x).toDouble(), (-crop.y).toDouble())
        }
        return transform
    }

    private fun looksLikeFourBySixLabel(crop: Rectangle2D.Float): Boolean {
        val widthInches = crop.width / POINTS_PER_INCH
        val heightInches = crop.height / POINTS_PER_INCH
        val shortSide = minOf(widthInches, heightInches)
        val longSide = maxOf(widthInches, heightInches)
        return shortSide in MIN_SHORT_SIDE_INCHES..MAX_SHORT_SIDE_INCHES &&
            longSide in MIN_LONG_SIDE_INCHES..MAX_LONG_SIDE_INCHES
    }

    private fun PDPage.isLetterPage(): Boolean {
        val box = mediaBox
        val width = box.width
        val height = box.height
        val portrait = near(width, LETTER_WIDTH) && near(height, LETTER_HEIGHT)
        val landscape = near(width, LETTER_HEIGHT) && near(height, LETTER_WIDTH)
        return portrait || landscape
    }

    private fun PDPage.cropBoxEqualsMediaBox(): Boolean {
        val crop = cropBox
        val media = mediaBox
        return near(crop.lowerLeftX, media.lowerLeftX) &&
            near(crop.lowerLeftY, media.lowerLeftY) &&
            near(crop.width, media.width) &&
            near(crop.height, media.height)
    }

    private fun near(value: Float, expected: Float): Boolean = abs(value - expected) <= LETTER_SIZE_TOLERANCE

    private fun PDRectangle.describe(): String =
        "[$lowerLeftX,$lowerLeftY ${width}x$height]"

    private fun save(document: PDDocument): ByteArray =
        ByteArrayOutputStream().use { output ->
            document.save(output)
            output.toByteArray()
        }
}

/**
 * Destination thermal-label page width in PDF user-space points, not pixels.
 *
 * PDF default user space is 72 PostScript points per inch, which is not the same as
 * `INK_DETECT_DPI` (raster PPI used only for ink detection). 4 in × 72 pt/in = 288 pt.
 */
private const val TARGET_WIDTH_PDF_PT = 288f

/**
 * Destination thermal-label page height in PDF user-space points, not pixels.
 *
 * PDF default user space is 72 PostScript points per inch, which is not the same as
 * `INK_DETECT_DPI` (raster PPI used only for ink detection). 6 in × 72 pt/in = 432 pt.
 * Together with [TARGET_WIDTH_PDF_PT] this is a 4×6 portrait thermal page.
 */
private const val TARGET_HEIGHT_PDF_PT = 432f
private const val LETTER_WIDTH = 612f
private const val LETTER_HEIGHT = 792f
private const val LETTER_SIZE_TOLERANCE = 2f
private const val POINTS_PER_INCH = 72f
private const val INK_DETECT_DPI = 150f
private const val WHITE_THRESHOLD = 250
private const val CROP_PADDING = 2f
private const val MIN_SHORT_SIDE_INCHES = 3.5f
private const val MAX_SHORT_SIDE_INCHES = 4.6f
private const val MIN_LONG_SIDE_INCHES = 5.5f
private const val MAX_LONG_SIDE_INCHES = 6.6f

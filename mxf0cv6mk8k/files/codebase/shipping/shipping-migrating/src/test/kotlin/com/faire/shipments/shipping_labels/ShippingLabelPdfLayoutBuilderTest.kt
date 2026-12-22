package com.faire.shipments.shipping_labels

import com.faire.api.isInstanceOf
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.rendering.PDFRenderer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.assertj.core.api.Assertions.within
import org.junit.Rule
import org.junit.Test
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException

@TagProductArea(ProductArea.SHIPPING)
internal class ShippingLabelPdfLayoutBuilderTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    @Test
    fun `should leave a standard 4x6 label on its original page`() {
        val original = filledStandardPdf()
        val laidOut = ShippingLabelPdfLayoutBuilder.layout(
            labelPdfs = listOf(original),
            letter = false,
            twoPerPage = false,
        )
        assertThat(laidOut).isEqualTo(original)
        PDDocument.load(laidOut).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(288f)
                assertThat(height).isEqualTo(432f)
            }
        }
    }

    @Test
    fun `should show a standard 4x6 label on a letter page rotated 90 degrees with some margin`() {
        val laidOut = ShippingLabelPdfLayoutBuilder.layout(
            labelPdfs = listOf(filledStandardPdf()),
            letter = true,
            twoPerPage = false,
        )
        PDDocument.load(laidOut).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(612f)
                assertThat(height).isEqualTo(792f)
            }
            val image = PDFRenderer(document).renderImageWithDPI(0, 72f)
            assertLabelInk(image, yStart = 0, yEnd = 792, expectedLeft = 78f, expectedTop = 49.5f)
        }
    }

    @Test
    fun `should close previously loaded documents when a later pdf fails to load`() {
        val opened = mutableListOf<PDDocument>()
        assertThatThrownBy {
            ShippingLabelPdfLayoutBuilder.layout(
                labelPdfs = listOf(filledStandardPdf(), INVALID_PDF_BYTES),
                letter = true,
                twoPerPage = false,
                loadDocument = { bytes ->
                    val document = PDDocument.load(bytes)
                    opened.add(document)
                    document
                },
            )
        }.isInstanceOf<IOException>()
        assertThat(opened).hasSize(1)
        assertThat(opened.single().document.isClosed).isTrue()
    }

    @Test
    fun `should show two standard 4x6 labels on a letter page rotated 90 degrees spaced apart evenly`() {
        val laidOut = ShippingLabelPdfLayoutBuilder.layout(
            labelPdfs = listOf(filledStandardPdf(), filledStandardPdf()),
            letter = true,
            twoPerPage = true,
        )
        PDDocument.load(laidOut).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(612f)
                assertThat(height).isEqualTo(792f)
            }
            val image = PDFRenderer(document).renderImageWithDPI(0, RASTER_DPI.toFloat())
            assertLabelInk(
                image,
                yStart = RASTER_PAGE_TOP_PX,
                yEnd = TWO_UP_SLOT_GAP_MIDPOINT_RASTER_PX,
                expectedLeft = RASTER_FLUSH_LEFT_PX.toFloat(),
                expectedTop = RASTER_PAGE_TOP_PX.toFloat(),
            )
            assertLabelInk(
                image,
                yStart = TWO_UP_SLOT_GAP_MIDPOINT_RASTER_PX,
                yEnd = LETTER_HEIGHT_RASTER_PX,
                expectedLeft = RASTER_FLUSH_LEFT_PX.toFloat(),
                expectedTop = FOUR_AND_A_HALF_INCH_SLOT_RASTER_PX.toFloat(),
            )
        }
    }

    private fun filledStandardPdf(): ByteArray {
        return PDDocument().use { document ->
            val page = PDPage(PDRectangle(288f, 432f))
            document.addPage(page)
            PDPageContentStream(document, page).use { contentStream ->
                contentStream.setNonStrokingColor(Color.BLACK)
                contentStream.addRect(0f, 0f, 288f, 432f)
                contentStream.fill()
            }
            ByteArrayOutputStream().use { output ->
                document.save(output)
                output.toByteArray()
            }
        }
    }

    private fun assertLabelInk(
        image: BufferedImage,
        yStart: Int,
        yEnd: Int,
        expectedLeft: Float,
        expectedTop: Float,
    ) {
        var minX = Int.MAX_VALUE
        var minY = Int.MAX_VALUE
        var maxX = -1
        var maxY = -1
        for (y in yStart until yEnd) {
            for (x in 0 until image.width) {
                val red = (image.getRGB(x, y) shr RED_CHANNEL_BIT_SHIFT) and RGB_CHANNEL_MASK
                if (red < INK_VS_WHITE_RED_THRESHOLD) {
                    minX = minOf(minX, x)
                    minY = minOf(minY, y)
                    maxX = maxOf(maxX, x)
                    maxY = maxOf(maxY, y)
                }
            }
        }
        assertThat(maxX).isGreaterThanOrEqualTo(0)
        assertThat(minX.toFloat()).isCloseTo(expectedLeft, within(2f))
        assertThat(minY.toFloat()).isCloseTo(expectedTop, within(2f))
        assertThat((maxX - minX + 1).toFloat()).isCloseTo(432f, within(2f))
        assertThat((maxY - minY + 1).toFloat()).isCloseTo(288f, within(2f))
    }
}

private const val RED_CHANNEL_BIT_SHIFT = 16
private const val RGB_CHANNEL_MASK = 0xff
private const val INK_VS_WHITE_RED_THRESHOLD = 250
private const val RASTER_DPI = 72
private const val LETTER_HEIGHT_RASTER_PX = 11 * RASTER_DPI
private const val FOUR_AND_A_HALF_INCH_SLOT_RASTER_PX = 9 * RASTER_DPI / 2
private const val ROTATED_STANDARD_LABEL_HEIGHT_RASTER_PX = 4 * RASTER_DPI
private const val RASTER_PAGE_TOP_PX = 0
private const val RASTER_FLUSH_LEFT_PX = 0
private const val TWO_UP_SLOT_GAP_MIDPOINT_RASTER_PX =
    (ROTATED_STANDARD_LABEL_HEIGHT_RASTER_PX + FOUR_AND_A_HALF_INCH_SLOT_RASTER_PX) / 2
private val INVALID_PDF_BYTES = byteArrayOf(1, 2, 3, 4)

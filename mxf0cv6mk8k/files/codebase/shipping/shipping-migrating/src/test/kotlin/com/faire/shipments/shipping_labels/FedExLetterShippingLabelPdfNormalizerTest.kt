package com.faire.shipments.shipping_labels

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.text.PDFTextStripper
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayOutputStream

@TagProductArea(ProductArea.SHIPPING)
internal class FedExLetterShippingLabelPdfNormalizerTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    @Test
    fun `letter fedex postage pdf becomes 4 by 6 portrait`() {
        val normalized = FedExLetterShippingLabelPdfNormalizer.normalize(loadFixture("fedex-easypost-letter-source.pdf"))

        PDDocument.load(normalized).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(288f)
                assertThat(height).isEqualTo(432f)
            }
            assertThat(document.getPage(0).rotation).isEqualTo(0)
            val text = PDFTextStripper().getText(document)
            assertThat(text).contains("TEST LABEL - DO NOT SHIP")
            assertThat(text).contains("SAMPLE")
            assertThat(text).contains("Colonial Mustard US Boutique 1")
        }
    }

    @Test
    fun `already 4 by 6 pdf is unchanged`() {
        val original = fourBySixPdf()
        val normalized = FedExLetterShippingLabelPdfNormalizer.normalize(original)
        assertThat(normalized).isEqualTo(original)
    }

    @Test
    fun `letter page whose ink box is not 4 by 6 stays letter`() {
        val original = letterPdfWithInk(width = 72f, height = 72f)
        val normalized = FedExLetterShippingLabelPdfNormalizer.normalize(original)
        assertThat(normalized).isEqualTo(original)
        PDDocument.load(normalized).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(612f)
                assertThat(height).isEqualTo(792f)
            }
        }
    }

    @Test
    fun `multi page pdf is unchanged`() {
        val original = multiPageLetterPdf()
        val normalized = FedExLetterShippingLabelPdfNormalizer.normalize(original)
        assertThat(normalized).isEqualTo(original)
        PDDocument.load(normalized).use { document ->
            assertThat(document.numberOfPages).isEqualTo(2)
        }
    }

    @Test
    fun `rotated letter pdf is unchanged`() {
        val original = letterPdfWithInk(width = 288f, height = 432f, rotation = 90)
        val normalized = FedExLetterShippingLabelPdfNormalizer.normalize(original)
        assertThat(normalized).isEqualTo(original)
        PDDocument.load(normalized).use { document ->
            assertThat(document.getPage(0).rotation).isEqualTo(90)
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(612f)
                assertThat(height).isEqualTo(792f)
            }
        }
    }

    @Test
    fun `letter pdf with crop box different from media box is unchanged`() {
        val original = letterPdfWithInk(
            width = 288f,
            height = 432f,
            cropBox = PDRectangle(0f, 0f, 300f, 400f),
        )
        val normalized = FedExLetterShippingLabelPdfNormalizer.normalize(original)
        assertThat(normalized).isEqualTo(original)
        PDDocument.load(normalized).use { document ->
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(612f)
                assertThat(height).isEqualTo(792f)
            }
            with(document.getPage(0).cropBox) {
                assertThat(width).isEqualTo(300f)
                assertThat(height).isEqualTo(400f)
            }
        }
    }

    private fun loadFixture(name: String): ByteArray {
        val stream = javaClass.getResourceAsStream("/com/faire/shipments/shipping_labels/$name")
            ?: throw IllegalStateException("Missing fixture $name")
        return stream.use { it.readBytes() }
    }

    private fun fourBySixPdf(): ByteArray {
        return PDDocument().use { document ->
            document.addPage(PDPage(PDRectangle(288f, 432f)))
            save(document)
        }
    }

    private fun multiPageLetterPdf(): ByteArray {
        return PDDocument().use { document ->
            document.addPage(PDPage(PDRectangle.LETTER))
            document.addPage(PDPage(PDRectangle.LETTER))
            save(document)
        }
    }

    private fun letterPdfWithInk(
        width: Float,
        height: Float,
        rotation: Int = 0,
        cropBox: PDRectangle? = null,
    ): ByteArray {
        return PDDocument().use { document ->
            val page = PDPage(PDRectangle.LETTER)
            page.rotation = rotation
            if (cropBox != null) {
                page.cropBox = cropBox
            }
            document.addPage(page)
            PDPageContentStream(document, page).use { contentStream ->
                contentStream.setNonStrokingColor(0f, 0f, 0f)
                contentStream.addRect(36f, 36f, width, height)
                contentStream.fill()
            }
            save(document)
        }
    }

    private fun save(document: PDDocument): ByteArray {
        return ByteArrayOutputStream().use { output ->
            document.save(output)
            output.toByteArray()
        }
    }
}

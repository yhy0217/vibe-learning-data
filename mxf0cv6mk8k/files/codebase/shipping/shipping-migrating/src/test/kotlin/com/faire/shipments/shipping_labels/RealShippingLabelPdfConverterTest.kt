package com.faire.shipments.shipping_labels

import com.faire.api.isBadRequest
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.testing.datadog_product_area_test_tagger.junit4.ProductAreaTestSpanTagRule
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.PDImageXObject
import org.apache.pdfbox.rendering.PDFRenderer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.InputStream
import javax.imageio.ImageIO

@TagProductArea(ProductArea.SHIPPING)
internal class RealShippingLabelPdfConverterTest {
    @get:Rule
    val tagRule: ProductAreaTestSpanTagRule = ProductAreaTestSpanTagRule()

    private val fakeOkHttpClientConfiguration = FakeOkHttpClientConfiguration()
    private val converter: ShippingLabelPdfConverter =
        RealShippingLabelPdfConverter(fakeOkHttpClientConfiguration.getOkHttpClient())

    @Test
    fun `downloads and normalizes fedex letter pdf labels`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = loadFixture(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL, isFedExLabel = true)

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            assertThat(document.getPage(0).mediaBox.width).isEqualTo(FOUR_INCH_LABEL_PDF_POINTS)
            assertThat(document.getPage(0).mediaBox.height).isEqualTo(SIX_INCH_LABEL_PDF_POINTS)
        }
    }

    @Test
    fun `returns original bytes for non fedex labels`() {
        val original = loadFixture().use { it.readBytes() }
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = original.inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL, isFedExLabel = false)
        assertThat(pdfBytes).isEqualTo(original)
        PDDocument.load(pdfBytes).use { document ->
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(612f)
                assertThat(height).isEqualTo(792f)
            }
        }
    }

    @Test
    fun `returns original bytes when fedex normalize fails`() {
        val original = "%PDF-1.4 truncated".toByteArray()
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = original.inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL, isFedExLabel = true)
        assertThat(pdfBytes).isEqualTo(original)
    }

    @Test
    fun `rejects labels that are neither pdf nor png`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = "not-a-pdf",
            code = 200,
        )
        assertThatThrownBy {
            converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)
        }.isBadRequest("Shipping label PDF conversion requires PDF or PNG labels.")
    }

    @Test
    fun `converts a 4x7 ups ground saver png label to a pdf page with the same aspect ratio`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(width = UPS_GROUND_SAVER_PNG_WIDTH_PX, height = UPS_GROUND_SAVER_PNG_HEIGHT_PX).inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL, isFedExLabel = false)

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            assertThat(document.getPage(0).mediaBox.width).isEqualTo(FOUR_INCH_LABEL_PDF_POINTS)
            assertThat(document.getPage(0).mediaBox.height).isEqualTo(SEVEN_INCH_LABEL_PDF_POINTS)
        }
    }

    @Test
    fun `converts a 4x6 png label to a 4x6 pdf page`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(width = 1200, height = 1800).inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            assertThat(document.getPage(0).mediaBox.width).isEqualTo(FOUR_INCH_LABEL_PDF_POINTS)
            assertThat(document.getPage(0).mediaBox.height).isEqualTo(SIX_INCH_LABEL_PDF_POINTS)
        }
    }

    @Test
    fun `png conversion embeds the source pixels without resampling`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(width = UPS_GROUND_SAVER_PNG_WIDTH_PX, height = UPS_GROUND_SAVER_PNG_HEIGHT_PX)
                .inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)

        PDDocument.load(pdfBytes).use { document ->
            val resources = document.getPage(0).resources
            val image = resources.xObjectNames.map { resources.getXObject(it) }
                .filterIsInstance<PDImageXObject>()
                .single()
            assertThat(image.width).isEqualTo(UPS_GROUND_SAVER_PNG_WIDTH_PX)
            assertThat(image.height).isEqualTo(UPS_GROUND_SAVER_PNG_HEIGHT_PX)
        }
    }

    @Test
    fun `rejects a png label that cannot be decoded`() {
        val truncatedPng = pngBytes(width = 100, height = 100).copyOf(PNG_PARTIAL_HEADER_BYTES)
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = truncatedPng.inputStream(),
            code = 200,
        )

        assertThatThrownBy {
            converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)
        }.isBadRequest("Unable to convert shipping label PNG to PDF.")
    }

    @Test
    fun `rejects a png with a valid header and no decodable body`() {
        val headerOnly = pngBytes(width = 100, height = 100).copyOf(PNG_SIGNATURE_AND_IHDR_BYTES)
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = headerOnly.inputStream(),
            code = 200,
        )

        assertThatThrownBy {
            converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)
        }.isBadRequest("Unable to convert shipping label PNG to PDF.")
    }

    @Test
    fun `rejects a png with more pixels than the cap`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(width = 3_000, height = 3_000).inputStream(),
            code = 200,
        )

        assertThatThrownBy {
            converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)
        }.isBadRequest("Shipping label image dimensions are too large.")
    }

    @Test
    fun `rejects a png with a dimension above the cap`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(width = 4_097, height = 10).inputStream(),
            code = 200,
        )

        assertThatThrownBy {
            converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)
        }.isBadRequest("Shipping label image dimensions are too large.")
    }

    @Test
    fun `accepts a 300 dpi 4x7 png within the caps`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(width = 1_200, height = 2_100).inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.getPage(0).mediaBox.height).isEqualTo(SEVEN_INCH_LABEL_PDF_POINTS)
        }
    }

    @Test
    fun `rejects a label larger than the download cap`() {
        val oversized = "%PDF".toByteArray() + ByteArray(MAX_DOWNLOAD_BYTES)
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = oversized.inputStream(),
            code = 200,
        )

        assertThatThrownBy {
            converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)
        }.isBadRequest("Shipping label is too large.")
    }

    @Test
    fun `flattens a transparent png onto white instead of relying on a soft mask`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(width = 400, height = 600, argb = TRANSPARENT_BLACK_ARGB).inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL)

        PDDocument.load(pdfBytes).use { document ->
            val resources = document.getPage(0).resources
            val image = resources.xObjectNames.map { resources.getXObject(it) }
                .filterIsInstance<PDImageXObject>()
                .single()
            assertThat(image.softMask).isNull()
            assertThat(inkBounds(document)).isNull()
        }
    }

    @Test
    fun `letter one-up places a 4x7 png label rotated within its slot`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(
                width = UPS_GROUND_SAVER_PNG_WIDTH_PX,
                height = UPS_GROUND_SAVER_PNG_HEIGHT_PX,
                argb = OPAQUE_BLACK_ARGB,
            ).inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlsToPdf(
            labels = listOf(ShippingLabelPdfInput(labelUrl = EASYPOST_LABEL_URL)),
            letter = true,
            twoPerPage = false,
        )

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            assertInkNear(inkBounds(document), InkBounds(left = 78, top = 50, right = 582, bottom = 338))
        }
    }

    @Test
    fun `letter two-up places two 4x7 png labels in separate slots`() {
        for (url in listOf(FIRST_LABEL_URL, SECOND_LABEL_URL)) {
            fakeOkHttpClientConfiguration.returnResponseForUrl(
                matcher = url,
                responseBody = pngBytes(
                    width = UPS_GROUND_SAVER_PNG_WIDTH_PX,
                    height = UPS_GROUND_SAVER_PNG_HEIGHT_PX,
                    argb = OPAQUE_BLACK_ARGB,
                ),
                code = 200,
            )
        }

        val pdfBytes = converter.convertLabelUrlsToPdf(
            labels = listOf(
                ShippingLabelPdfInput(labelUrl = FIRST_LABEL_URL),
                ShippingLabelPdfInput(labelUrl = SECOND_LABEL_URL),
            ),
            letter = true,
            twoPerPage = true,
        )

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            assertInkNear(inkBounds(document), InkBounds(left = 0, top = 0, right = 504, bottom = 612))
            assertThat(inkBounds(document, rows = TWO_UP_GUTTER_ROWS)).isNull()
        }
    }

    @Test
    fun `fedex png labels are converted without fedex letter normalization`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = pngBytes(width = 800, height = 1200).inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlToPdf(EASYPOST_LABEL_URL, isFedExLabel = true)

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.getPage(0).mediaBox.width).isEqualTo(FOUR_INCH_LABEL_PDF_POINTS)
            assertThat(document.getPage(0).mediaBox.height).isEqualTo(SIX_INCH_LABEL_PDF_POINTS)
        }
    }

    @Test
    fun `merges png and pdf labels in order`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = FIRST_LABEL_URL,
            responseBody = pngBytes(width = UPS_GROUND_SAVER_PNG_WIDTH_PX, height = UPS_GROUND_SAVER_PNG_HEIGHT_PX),
            code = 200,
        )
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = SECOND_LABEL_URL,
            responseBody = onePagePdf(width = FOUR_INCH_LABEL_PDF_POINTS, height = SIX_INCH_LABEL_PDF_POINTS),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlsToPdf(
            listOf(
                ShippingLabelPdfInput(labelUrl = FIRST_LABEL_URL),
                ShippingLabelPdfInput(labelUrl = SECOND_LABEL_URL),
            ),
        )

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(2)
            assertThat(document.getPage(0).mediaBox.height).isEqualTo(SEVEN_INCH_LABEL_PDF_POINTS)
            assertThat(document.getPage(1).mediaBox.height).isEqualTo(SIX_INCH_LABEL_PDF_POINTS)
        }
    }

    @Test
    fun `letter layout fits two 4x7 png labels on one letter page`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = FIRST_LABEL_URL,
            responseBody = pngBytes(width = UPS_GROUND_SAVER_PNG_WIDTH_PX, height = UPS_GROUND_SAVER_PNG_HEIGHT_PX),
            code = 200,
        )
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = SECOND_LABEL_URL,
            responseBody = pngBytes(width = UPS_GROUND_SAVER_PNG_WIDTH_PX, height = UPS_GROUND_SAVER_PNG_HEIGHT_PX),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlsToPdf(
            labels = listOf(
                ShippingLabelPdfInput(labelUrl = FIRST_LABEL_URL),
                ShippingLabelPdfInput(labelUrl = SECOND_LABEL_URL),
            ),
            letter = true,
            twoPerPage = true,
        )

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            assertThat(document.getPage(0).mediaBox.width).isEqualTo(612f)
            assertThat(document.getPage(0).mediaBox.height).isEqualTo(792f)
        }
    }

    @Test
    fun `rejects labels hosted outside easypost`() {
        assertThatThrownBy {
            converter.convertLabelUrlToPdf("https://evil.example/label.pdf")
        }.isBadRequest("Shipping label URL host is not permitted.")
    }

    @Test
    fun `rejects other s3 buckets`() {
        assertThatThrownBy {
            converter.convertLabelUrlToPdf("https://other-bucket.s3.amazonaws.com/label.pdf")
        }.isBadRequest("Shipping label URL host is not permitted.")
    }

    @Test
    fun `accepts the easypost us-west-1 bucket host`() {
        val original = onePagePdf(width = FOUR_INCH_LABEL_PDF_POINTS, height = SIX_INCH_LABEL_PDF_POINTS)
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = US_WEST_1_LABEL_URL,
            responseBody = original,
            code = 200,
        )

        assertThat(converter.convertLabelUrlToPdf(US_WEST_1_LABEL_URL)).isEqualTo(original)
    }

    @Test
    fun `rejects an unowned bucket that shares the easypost files prefix`() {
        assertThatThrownBy {
            converter.convertLabelUrlToPdf(UNOWNED_BUCKET_LABEL_URL)
        }.isBadRequest("Shipping label URL host is not permitted.")
        assertThat(fakeOkHttpClientConfiguration.requests).isEmpty()
    }

    @Test
    fun `returns one pdf when every shipment shares the same label url`() {
        val original = loadFixture().use { it.readBytes() }
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = original.inputStream(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlsToPdf(
            listOf(
                ShippingLabelPdfInput(labelUrl = EASYPOST_LABEL_URL, isFedExLabel = false),
                ShippingLabelPdfInput(labelUrl = EASYPOST_LABEL_URL, isFedExLabel = false),
            ),
        )

        assertThat(pdfBytes).isEqualTo(original)
        assertThat(fakeOkHttpClientConfiguration.requests).hasSize(1)
        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
        }
    }

    @Test
    fun `merges distinct per parcel pdfs in order`() {
        val firstPdf = onePagePdf(width = 100f, height = 200f)
        val secondPdf = onePagePdf(width = 150f, height = 250f)
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = FIRST_LABEL_URL,
            responseBody = firstPdf,
            code = 200,
        )
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = SECOND_LABEL_URL,
            responseBody = secondPdf,
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlsToPdf(
            listOf(
                ShippingLabelPdfInput(labelUrl = FIRST_LABEL_URL, isFedExLabel = false),
                ShippingLabelPdfInput(labelUrl = SECOND_LABEL_URL, isFedExLabel = false),
            ),
        )

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(2)
            assertThat(document.getPage(0).mediaBox.width).isEqualTo(100f)
            assertThat(document.getPage(1).mediaBox.width).isEqualTo(150f)
        }
        assertThat(fakeOkHttpClientConfiguration.requests).hasSize(2)
    }

    @Test
    fun `returns bad request when merge fails`() {
        val firstPdf = "%PDF-1.4 truncated-a".toByteArray()
        val secondPdf = "%PDF-1.4 truncated-b".toByteArray()
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = FIRST_LABEL_URL,
            responseBody = firstPdf,
            code = 200,
        )
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = SECOND_LABEL_URL,
            responseBody = secondPdf,
            code = 200,
        )

        assertThatThrownBy {
            converter.convertLabelUrlsToPdf(
                listOf(
                    ShippingLabelPdfInput(labelUrl = FIRST_LABEL_URL, isFedExLabel = false),
                    ShippingLabelPdfInput(labelUrl = SECOND_LABEL_URL, isFedExLabel = false),
                ),
            )
        }.isBadRequest("Unable to merge shipping label PDFs.")
    }

    @Test
    fun `letter layout two 6in by 4in labels, spaced apart evenly on a letter page`() {
        val firstPdf = onePagePdf(width = FOUR_INCH_LABEL_PDF_POINTS, height = SIX_INCH_LABEL_PDF_POINTS)
        val secondPdf = onePagePdf(width = FOUR_INCH_LABEL_PDF_POINTS, height = SIX_INCH_LABEL_PDF_POINTS)
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = FIRST_LABEL_URL,
            responseBody = firstPdf,
            code = 200,
        )
        fakeOkHttpClientConfiguration.returnResponseForUrl(
            matcher = SECOND_LABEL_URL,
            responseBody = secondPdf,
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlsToPdf(
            labels = listOf(
                ShippingLabelPdfInput(labelUrl = FIRST_LABEL_URL, isFedExLabel = false),
                ShippingLabelPdfInput(labelUrl = SECOND_LABEL_URL, isFedExLabel = false),
            ),
            letter = true,
            twoPerPage = true,
        )

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            with(document.getPage(0).mediaBox) {
                assertThat(width).isEqualTo(612f)
                assertThat(height).isEqualTo(792f)
            }
        }
        assertThat(fakeOkHttpClientConfiguration.requests).hasSize(2)
    }

    @Test
    fun `single label conversion is unchanged when converting a list of one`() {
        fakeOkHttpClientConfiguration.returnResponse(
            responseBody = loadFixture(),
            code = 200,
        )

        val pdfBytes = converter.convertLabelUrlsToPdf(
            listOf(ShippingLabelPdfInput(labelUrl = EASYPOST_LABEL_URL, isFedExLabel = true)),
        )

        PDDocument.load(pdfBytes).use { document ->
            assertThat(document.numberOfPages).isEqualTo(1)
            assertThat(document.getPage(0).mediaBox.width).isEqualTo(FOUR_INCH_LABEL_PDF_POINTS)
            assertThat(document.getPage(0).mediaBox.height).isEqualTo(SIX_INCH_LABEL_PDF_POINTS)
        }
    }

    @Test
    fun `omitted formatting params are standard 4x6 and letter layout is explicit`() {
        assertThat(shippingLabelPdfPrintOptions(null, null))
            .isEqualTo(ShippingLabelPdfPrintOptions(letter = false, twoPerPage = false))
        assertThat(shippingLabelPdfPrintOptions("STANDARD", null))
            .isEqualTo(ShippingLabelPdfPrintOptions(letter = false, twoPerPage = false))
        assertThat(shippingLabelPdfPrintOptions("LETTER", null))
            .isEqualTo(ShippingLabelPdfPrintOptions(letter = true, twoPerPage = false))
        assertThat(shippingLabelPdfPrintOptions("LETTER", "TWO_PER_PAGE"))
            .isEqualTo(ShippingLabelPdfPrintOptions(letter = true, twoPerPage = true))
    }

    @Test
    fun `invalid size and layout combinations are bad request`() {
        assertThatThrownBy { shippingLabelPdfPrintOptions(null, "TWO_PER_PAGE") }
            .isBadRequest("labelLayout requires labelSize=LETTER.")
        assertThatThrownBy { shippingLabelPdfPrintOptions("STANDARD", "TWO_PER_PAGE") }
            .isBadRequest("labelLayout is only valid when labelSize=LETTER.")
        assertThatThrownBy { shippingLabelPdfPrintOptions("POSTCARD", null) }
            .isBadRequest("Unknown labelSize.")
        assertThatThrownBy { shippingLabelPdfPrintOptions("LETTER", "ONE_PER_PAGE") }
            .isBadRequest("Unknown labelLayout.")
    }

    private fun loadFixture(): InputStream {
        return javaClass.getResourceAsStream("/com/faire/shipments/shipping_labels/fedex-easypost-letter-source.pdf")
            ?: error("Missing FedEx letter PDF fixture")
    }

    private fun pngBytes(width: Int, height: Int, argb: Int? = null): ByteArray {
        val imageType = if (argb == null) BufferedImage.TYPE_INT_RGB else BufferedImage.TYPE_INT_ARGB
        val image = BufferedImage(width, height, imageType)
        if (argb != null) {
            for (y in 0 until height) {
                for (x in 0 until width) {
                    image.setRGB(x, y, argb)
                }
            }
        }
        return ByteArrayOutputStream().use { output ->
            ImageIO.write(image, "png", output)
            output.toByteArray()
        }
    }

    private fun inkBounds(document: PDDocument, rows: IntRange? = null): InkBounds? {
        val page = PDFRenderer(document).renderImageWithDPI(0, 72f)
        var bounds: InkBounds? = null
        for (y in rows ?: 0 until page.height) {
            for (x in 0 until page.width) {
                if (page.getRGB(x, y) and RGB_MASK != WHITE_RGB) {
                    bounds = bounds?.include(x, y) ?: InkBounds(left = x, top = y, right = x + 1, bottom = y + 1)
                }
            }
        }
        return bounds
    }

    private fun assertInkNear(actual: InkBounds?, expected: InkBounds) {
        assertThat(actual).isNotNull()
        assertThat(actual!!.left).isBetween(expected.left - INK_TOLERANCE_PX, expected.left + INK_TOLERANCE_PX)
        assertThat(actual.top).isBetween(expected.top - INK_TOLERANCE_PX, expected.top + INK_TOLERANCE_PX)
        assertThat(actual.right).isBetween(expected.right - INK_TOLERANCE_PX, expected.right + INK_TOLERANCE_PX)
        assertThat(actual.bottom).isBetween(expected.bottom - INK_TOLERANCE_PX, expected.bottom + INK_TOLERANCE_PX)
    }

    private data class InkBounds(val left: Int, val top: Int, val right: Int, val bottom: Int) {
        fun include(x: Int, y: Int): InkBounds =
            InkBounds(minOf(left, x), minOf(top, y), maxOf(right, x + 1), maxOf(bottom, y + 1))
    }

    private fun onePagePdf(width: Float, height: Float): ByteArray {
        return PDDocument().use { document ->
            document.addPage(PDPage(PDRectangle(width, height)))
            ByteArrayOutputStream().use { output ->
                document.save(output)
                output.toByteArray()
            }
        }
    }
}

// Standard 4×6 in label page. PDF points (72 pt/in): 4in=288, 6in=432.
private const val FOUR_INCH_LABEL_PDF_POINTS = 288f
private const val SIX_INCH_LABEL_PDF_POINTS = 432f
private const val SEVEN_INCH_LABEL_PDF_POINTS = 504f
private const val PNG_PARTIAL_HEADER_BYTES = 20
private const val PNG_SIGNATURE_AND_IHDR_BYTES = 33
private const val MAX_DOWNLOAD_BYTES = 10 * 1024 * 1024
private const val OPAQUE_BLACK_ARGB = 0xFF000000.toInt()
private const val TRANSPARENT_BLACK_ARGB = 0x00000000
private const val RGB_MASK = 0xFFFFFF
private const val WHITE_RGB = 0xFFFFFF
private const val INK_TOLERANCE_PX = 2
private val TWO_UP_GUTTER_ROWS = 296..316
private const val UPS_GROUND_SAVER_PNG_WIDTH_PX = 812
private const val UPS_GROUND_SAVER_PNG_HEIGHT_PX = 1421
private const val EASYPOST_LABEL_URL =
    "https://easypost-files.s3-us-west-2.amazonaws.com/files/labels/sample.pdf"
private const val US_WEST_1_LABEL_URL =
    "https://easypost-files-us-west-1.s3.us-west-1.amazonaws.com/files/labels/sample.pdf"
private const val UNOWNED_BUCKET_LABEL_URL =
    "https://easypost-files-unowned.s3.us-west-1.amazonaws.com/files/labels/sample.pdf"
private const val FIRST_LABEL_URL =
    "https://easypost-files.s3-us-west-2.amazonaws.com/files/labels/parcel-1.pdf"
private const val SECOND_LABEL_URL =
    "https://easypost-files.s3-us-west-2.amazonaws.com/files/labels/parcel-2.pdf"

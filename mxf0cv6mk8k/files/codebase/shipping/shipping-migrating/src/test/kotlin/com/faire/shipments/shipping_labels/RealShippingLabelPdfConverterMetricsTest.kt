package com.faire.shipments.shipping_labels

import com.faire.api.ApiException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.shipments.metrics.ShippingLabelPdfConversionDurationMetric
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Labels
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Layout
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Outcome
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Reason
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Source
import com.faire.shipments.metrics.ShippingLabelPdfDownloadSizeMetric
import com.faire.shipments.metrics.ShippingLabelPdfOutputPageCountMetric
import com.faire.shipments.metrics.ShippingLabelPdfOutputSizeMetric
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.IOException
import javax.imageio.ImageIO

@ExtendWith(TestMetricsExtension::class)
@TagProductArea(ProductArea.SHIPPING)
internal class RealShippingLabelPdfConverterMetricsTest {
    private val fakeOkHttpClientConfiguration = FakeOkHttpClientConfiguration()
    private val converter: ShippingLabelPdfConverter =
        RealShippingLabelPdfConverter(fakeOkHttpClientConfiguration.getOkHttpClient())

    @Test
    fun `records a successful png assembly`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, pngBytes(width = 1_200, height = 1_800), 200)

        converter.convertLabelUrlToPdf(LABEL_URL)

        assertAttempt(Source.PNG_ASSEMBLY, Outcome.SUCCESS, Layout.STANDARD, Reason.NONE)
    }

    @Test
    fun `records a successful pdf passthrough in the letter one-up layout`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, onePagePdf(), 200)

        converter.convertLabelUrlsToPdf(listOf(ShippingLabelPdfInput(LABEL_URL)), letter = true, twoPerPage = false)

        assertAttempt(Source.PDF_PASSTHROUGH, Outcome.SUCCESS, Layout.LETTER_ONE_UP, Reason.NONE)
    }

    @Test
    fun `records a successful fedex letter crop in the letter two per page layout`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, loadFedExLetterFixture(), 200)

        converter.convertLabelUrlsToPdf(
            listOf(ShippingLabelPdfInput(LABEL_URL, isFedExLabel = true)),
            letter = true,
            twoPerPage = true,
        )

        assertAttempt(Source.FEDEX_LETTER_CROP, Outcome.SUCCESS, Layout.LETTER_TWO_PER_PAGE, Reason.NONE)
    }

    @Test
    fun `records a failed attempt when fedex normalization falls back to the original bytes`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, "%PDF-1.4 truncated".toByteArray(), 200)

        converter.convertLabelUrlToPdf(LABEL_URL, isFedExLabel = true)

        assertAttempt(Source.FEDEX_LETTER_CROP, Outcome.FAILED, Layout.STANDARD, Reason.UNEXPECTED_ERROR)
    }

    @Test
    fun `records one attempt per distinct label url`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, onePagePdf(), 200)

        converter.convertLabelUrlsToPdf(listOf(ShippingLabelPdfInput(LABEL_URL), ShippingLabelPdfInput(LABEL_URL)))

        assertAttempt(Source.PDF_PASSTHROUGH, Outcome.SUCCESS, Layout.STANDARD, Reason.NONE)
    }

    @Test
    fun `records a rejection for a label above the download cap`() {
        val oversized = "%PDF".toByteArray() + ByteArray(MAX_DOWNLOAD_BYTES)
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, oversized, 200)

        assertThatThrownBy { converter.convertLabelUrlToPdf(LABEL_URL) }.isInstanceOf(ApiException::class.java)

        assertAttempt(Source.UNKNOWN, Outcome.REJECTED, Layout.STANDARD, Reason.DOWNLOAD_TOO_LARGE)
    }

    @Test
    fun `records a rejection for a png with a dimension above the cap`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, pngBytes(width = 4_097, height = 10), 200)

        assertThatThrownBy { converter.convertLabelUrlToPdf(LABEL_URL) }.isInstanceOf(ApiException::class.java)

        assertAttempt(Source.PNG_ASSEMBLY, Outcome.REJECTED, Layout.STANDARD, Reason.PNG_DIMENSIONS)
    }

    @Test
    fun `records a rejection for a png with more pixels than the cap`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, pngBytes(width = 3_000, height = 3_000), 200)

        assertThatThrownBy { converter.convertLabelUrlToPdf(LABEL_URL) }.isInstanceOf(ApiException::class.java)

        assertAttempt(Source.PNG_ASSEMBLY, Outcome.REJECTED, Layout.STANDARD, Reason.PNG_PIXELS)
    }

    @Test
    fun `records a rejection for a host that is not permitted`() {
        assertThatThrownBy { converter.convertLabelUrlToPdf(NON_EASYPOST_LABEL_URL) }
            .isInstanceOf(ApiException::class.java)

        assertAttempt(Source.UNKNOWN, Outcome.REJECTED, Layout.STANDARD, Reason.HOST_NOT_PERMITTED)
    }

    @Test
    fun `records a rejection for an invalid url`() {
        assertThatThrownBy { converter.convertLabelUrlToPdf("https://") }.isInstanceOf(ApiException::class.java)

        assertAttempt(Source.UNKNOWN, Outcome.REJECTED, Layout.STANDARD, Reason.INVALID_URL)
    }

    @Test
    fun `records a rejection for a label that is neither pdf nor png`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, "not-a-pdf".toByteArray(), 200)

        assertThatThrownBy { converter.convertLabelUrlToPdf(LABEL_URL) }.isInstanceOf(ApiException::class.java)

        assertAttempt(Source.UNKNOWN, Outcome.REJECTED, Layout.STANDARD, Reason.UNSUPPORTED_FORMAT)
    }

    @Test
    fun `records a failure for a download http error`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, "missing".toByteArray(), 404)

        assertThatThrownBy { converter.convertLabelUrlToPdf(LABEL_URL) }.isInstanceOf(ApiException::class.java)

        assertAttempt(Source.UNKNOWN, Outcome.FAILED, Layout.STANDARD, Reason.DOWNLOAD_HTTP_ERROR)
    }

    @Test
    fun `records a failure when the download throws`() {
        fakeOkHttpClientConfiguration.throwException(IOException("connection reset"))

        assertThatThrownBy { converter.convertLabelUrlToPdf(LABEL_URL) }.isInstanceOf(IOException::class.java)

        assertAttempt(Source.UNKNOWN, Outcome.FAILED, Layout.STANDARD, Reason.UNEXPECTED_ERROR)
    }

    @Test
    fun `records a failure for a png that cannot be decoded`() {
        val headerOnly = pngBytes(width = 100, height = 100).copyOf(PNG_SIGNATURE_AND_IHDR_BYTES)
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, headerOnly, 200)

        assertThatThrownBy { converter.convertLabelUrlToPdf(LABEL_URL) }.isInstanceOf(ApiException::class.java)

        assertAttempt(Source.PNG_ASSEMBLY, Outcome.FAILED, Layout.STANDARD, Reason.UNEXPECTED_ERROR)
    }

    @Test
    fun `records duration and download size for a converted label`() {
        val pdf = onePagePdf()
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, pdf, 200)

        converter.convertLabelUrlToPdf(LABEL_URL)

        assertThatMetric(ShippingLabelPdfConversionDurationMetric)
            .withLabels(
                ShippingLabelPdfConversionDurationMetric.Labels.SOURCE withValue Source.PDF_PASSTHROUGH,
                ShippingLabelPdfConversionDurationMetric.Labels.OUTCOME withValue Outcome.SUCCESS,
                ShippingLabelPdfConversionDurationMetric.Labels.LAYOUT withValue Layout.STANDARD,
            )
            .hasCountOf(1)
        assertThatMetric(ShippingLabelPdfDownloadSizeMetric)
            .withLabels(
                ShippingLabelPdfDownloadSizeMetric.Labels.SOURCE withValue Source.PDF_PASSTHROUGH,
                ShippingLabelPdfDownloadSizeMetric.Labels.LAYOUT withValue Layout.STANDARD,
            )
            .hasSumValueOf(pdf.size)
    }

    @Test
    fun `records duration for a rejected label but no download size when the download cap is exceeded`() {
        val oversized = "%PDF".toByteArray() + ByteArray(MAX_DOWNLOAD_BYTES)
        fakeOkHttpClientConfiguration.returnResponseForUrl(LABEL_URL, oversized, 200)

        assertThatThrownBy { converter.convertLabelUrlToPdf(LABEL_URL) }.isInstanceOf(ApiException::class.java)

        assertThatMetric(ShippingLabelPdfConversionDurationMetric)
            .withLabels(
                ShippingLabelPdfConversionDurationMetric.Labels.SOURCE withValue Source.UNKNOWN,
                ShippingLabelPdfConversionDurationMetric.Labels.OUTCOME withValue Outcome.REJECTED,
                ShippingLabelPdfConversionDurationMetric.Labels.LAYOUT withValue Layout.STANDARD,
            )
            .hasCountOf(1)
        assertThatMetric(ShippingLabelPdfDownloadSizeMetric).withAnyLabels().recordedNoMetrics()
    }

    @Test
    fun `records output size and page count for a letter two per page request`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(FIRST_LABEL_URL, onePagePdf(), 200)
        fakeOkHttpClientConfiguration.returnResponseForUrl(SECOND_LABEL_URL, onePagePdf(), 200)

        val pdf = converter.convertLabelUrlsToPdf(
            listOf(ShippingLabelPdfInput(FIRST_LABEL_URL), ShippingLabelPdfInput(SECOND_LABEL_URL)),
            letter = true,
            twoPerPage = true,
        )

        assertThatMetric(ShippingLabelPdfOutputSizeMetric)
            .withLabels(ShippingLabelPdfOutputSizeMetric.Labels.LAYOUT withValue Layout.LETTER_TWO_PER_PAGE)
            .hasSumValueOf(pdf.size)
        assertThatMetric(ShippingLabelPdfOutputPageCountMetric)
            .withLabels(ShippingLabelPdfOutputPageCountMetric.Labels.LAYOUT withValue Layout.LETTER_TWO_PER_PAGE)
            .hasSumValueOf(1)
    }

    @Test
    fun `records the page count of a merged standard layout request`() {
        fakeOkHttpClientConfiguration.returnResponseForUrl(FIRST_LABEL_URL, onePagePdf(), 200)
        fakeOkHttpClientConfiguration.returnResponseForUrl(SECOND_LABEL_URL, onePagePdf(), 200)

        converter.convertLabelUrlsToPdf(
            listOf(ShippingLabelPdfInput(FIRST_LABEL_URL), ShippingLabelPdfInput(SECOND_LABEL_URL)),
        )

        assertThatMetric(ShippingLabelPdfOutputPageCountMetric)
            .withLabels(ShippingLabelPdfOutputPageCountMetric.Labels.LAYOUT withValue Layout.STANDARD)
            .hasSumValueOf(2)
    }

    @Test
    fun `records no output metrics when a label in the request is rejected`() {
        assertThatThrownBy {
            converter.convertLabelUrlsToPdf(listOf(ShippingLabelPdfInput(NON_EASYPOST_LABEL_URL)))
        }.isInstanceOf(ApiException::class.java)

        assertThatMetric(ShippingLabelPdfOutputSizeMetric).withAnyLabels().recordedNoMetrics()
        assertThatMetric(ShippingLabelPdfOutputPageCountMetric).withAnyLabels().recordedNoMetrics()
    }

    private fun assertAttempt(source: Source, outcome: Outcome, layout: Layout, reason: Reason) {
        assertThatMetric(ShippingLabelPdfConversionMetric)
            .withLabels(
                Labels.SOURCE withValue source,
                Labels.OUTCOME withValue outcome,
                Labels.LAYOUT withValue layout,
                Labels.REASON withValue reason,
            )
            .hasCountOf(1)
    }

    private fun loadFedExLetterFixture(): ByteArray =
        javaClass.getResourceAsStream("/com/faire/shipments/shipping_labels/fedex-easypost-letter-source.pdf")
            ?.use { it.readBytes() }
            ?: error("Missing FedEx letter PDF fixture")

    private fun pngBytes(width: Int, height: Int): ByteArray =
        ByteArrayOutputStream().use { output ->
            ImageIO.write(BufferedImage(width, height, BufferedImage.TYPE_INT_RGB), "png", output)
            output.toByteArray()
        }

    private fun onePagePdf(): ByteArray =
        PDDocument().use { document ->
            document.addPage(PDPage(PDRectangle(FOUR_INCH_PDF_POINTS, SIX_INCH_PDF_POINTS)))
            ByteArrayOutputStream().use { output ->
                document.save(output)
                output.toByteArray()
            }
        }
}

private const val LABEL_URL = "https://easypost-files.s3-us-west-2.amazonaws.com/files/labels/sample.pdf"
private const val FIRST_LABEL_URL = "https://easypost-files.s3-us-west-2.amazonaws.com/files/labels/parcel-1.pdf"
private const val SECOND_LABEL_URL = "https://easypost-files.s3-us-west-2.amazonaws.com/files/labels/parcel-2.pdf"
private const val NON_EASYPOST_LABEL_URL = "https://evil.example/label.pdf"
private const val MAX_DOWNLOAD_BYTES = 10 * 1024 * 1024
private const val PNG_SIGNATURE_AND_IHDR_BYTES = 33
private const val FOUR_INCH_PDF_POINTS = 288f
private const val SIX_INCH_PDF_POINTS = 432f

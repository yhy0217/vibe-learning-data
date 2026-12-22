package com.faire.shipments.shipping_labels

import com.faire.api.ApiException
import com.faire.api.ApiException.Companion.badRequest
import com.faire.common.isPdf
import com.faire.common.isPng
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Layout
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Reason
import com.faire.shipments.metrics.ShippingLabelPdfConversionMetric.Source
import com.faire.shipments.metrics.ShippingLabelPdfOutputPageCountMetric
import com.faire.shipments.metrics.ShippingLabelPdfOutputSizeMetric
import com.faire.shipments.modules.ForShipmentsLabelDownload
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.pdfbox.pdmodel.PDDocument
import org.apache.pdfbox.pdmodel.PDPage
import org.apache.pdfbox.pdmodel.PDPageContentStream
import org.apache.pdfbox.pdmodel.common.PDRectangle
import org.apache.pdfbox.pdmodel.graphics.image.LosslessFactory
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import javax.imageio.ImageIO

private val logger = Logger.getLogger(ProductArea.SHIPPING)

@Singleton
internal class RealShippingLabelPdfConverter @Inject constructor(
    @ForShipmentsLabelDownload private val okHttpClient: OkHttpClient,
) : ShippingLabelPdfConverter {
    override fun convertLabelUrlToPdf(labelUrl: String, isFedExLabel: Boolean): ByteArray =
        convertLabel(labelUrl, isFedExLabel, Layout.STANDARD)

    private fun convertLabel(labelUrl: String, isFedExLabel: Boolean, layout: Layout): ByteArray {
        val attempt = ShippingLabelPdfConversionAttempt(layout)
        try {
            val pdf = downloadAndConvertLabel(labelUrl, isFedExLabel, attempt)
            attempt.markSucceededUnlessClassified()
            return pdf
        } finally {
            attempt.record()
        }
    }

    private fun downloadAndConvertLabel(
        labelUrl: String,
        isFedExLabel: Boolean,
        attempt: ShippingLabelPdfConversionAttempt,
    ): ByteArray {
        val labelBytes = downloadLabel(labelUrl, attempt)
        if (labelBytes.isPng()) {
            attempt.source = Source.PNG_ASSEMBLY
            return pngToPdf(labelBytes, attempt)
        }
        if (!isFedExLabel) {
            attempt.source = Source.PDF_PASSTHROUGH
            return labelBytes
        }
        attempt.source = Source.FEDEX_LETTER_CROP
        return try {
            FedExLetterShippingLabelPdfNormalizer.normalize(labelBytes)
        } catch (e: Exception) {
            logger.warn(e, "Failed to normalize FedEx shipping label PDF; returning original bytes")
            attempt.markFailedWithoutError()
            labelBytes
        }
    }

    override fun convertLabelUrlsToPdf(
        labels: List<ShippingLabelPdfInput>,
        letter: Boolean,
        twoPerPage: Boolean,
    ): ByteArray {
        if (labels.isEmpty()) {
            throw badRequest("Cannot build shipping label PDF: no label URLs supplied.")
        }
        val conversionLayout = Layout.of(letter = letter, twoPerPage = twoPerPage)
        val pdfs = labels.asSequence()
            .distinctBy { it.labelUrl }
            .map { convertLabel(it.labelUrl, it.isFedExLabel, conversionLayout) }
            .toList()
        val pdf = try {
            ShippingLabelPdfLayoutBuilder.layout(
                labelPdfs = pdfs,
                letter = letter,
                twoPerPage = twoPerPage,
            )
        } catch (e: ApiException) {
            throw e
        } catch (e: Exception) {
            logger.warn(e, "Failed to merge shipping label PDFs")
            throw badRequest("Unable to merge shipping label PDFs.")
        }
        recordOutput(pdf, conversionLayout)
        return pdf
    }

    private fun recordOutput(pdf: ByteArray, layout: Layout) {
        ShippingLabelPdfOutputSizeMetric.record(
            pdf.size,
            ShippingLabelPdfOutputSizeMetric.Labels.LAYOUT withValue layout,
        )
        val pageCount = try {
            PDDocument.load(pdf).use { it.numberOfPages }
        } catch (e: Exception) {
            logger.warn(e, "Unable to count pages of the shipping label PDF for metrics")
            return
        }
        ShippingLabelPdfOutputPageCountMetric.record(
            pageCount,
            ShippingLabelPdfOutputPageCountMetric.Labels.LAYOUT withValue layout,
        )
    }

    private fun downloadLabel(url: String, attempt: ShippingLabelPdfConversionAttempt): ByteArray {
        val httpUrl = ensureHttps(url).toHttpUrlOrNull()
            ?: throw attempt.reject(Reason.INVALID_URL, "Shipping label URL is not a valid HTTP URL.")
        if (!isPermittedLabelHost(httpUrl.host)) {
            throw attempt.reject(Reason.HOST_NOT_PERMITTED, "Shipping label URL host is not permitted.")
        }
        val request = Request.Builder().url(httpUrl).get().build()
        return okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw attempt.fail(
                    Reason.DOWNLOAD_HTTP_ERROR,
                    "Unable to download shipping label: HTTP ${response.code}.",
                )
            }
            val source = response.body.source()
            source.request(MAX_LABEL_DOWNLOAD_BYTES + 1)
            if (source.buffer.size > MAX_LABEL_DOWNLOAD_BYTES) {
                throw attempt.reject(Reason.DOWNLOAD_TOO_LARGE, "Shipping label is too large.")
            }
            val bytes = source.readByteArray()
            attempt.downloaded(bytes.size)
            if (!bytes.isPdf() && !bytes.isPng()) {
                throw attempt.reject(
                    Reason.UNSUPPORTED_FORMAT,
                    "Shipping label PDF conversion requires PDF or PNG labels.",
                )
            }
            bytes
        }
    }

    private fun pngToPdf(pngBytes: ByteArray, attempt: ShippingLabelPdfConversionAttempt): ByteArray {
        validatePngDimensions(pngBytes, attempt)
        return try {
            PDDocument().use { document ->
                val image = LosslessFactory.createFromImage(document, decodeOnWhite(pngBytes))
                val pageWidth = PNG_LABEL_PAGE_WIDTH_POINTS
                val pageHeight = pageWidth * image.height / image.width
                val page = PDPage(PDRectangle(pageWidth, pageHeight))
                document.addPage(page)
                PDPageContentStream(document, page).use { contentStream ->
                    contentStream.drawImage(image, 0f, 0f, pageWidth, pageHeight)
                }
                ByteArrayOutputStream().use { output ->
                    document.save(output)
                    output.toByteArray()
                }
            }
        } catch (e: ApiException) {
            throw e
        } catch (e: IOException) {
            throw pngConversionFailed(e)
        } catch (e: RuntimeException) {
            throw pngConversionFailed(e)
        }
    }

    private fun decodeOnWhite(pngBytes: ByteArray): BufferedImage {
        val decoded = ImageIO.read(ByteArrayInputStream(pngBytes)) ?: throw IOException("Unsupported PNG image")
        if (!decoded.colorModel.hasAlpha()) {
            return decoded
        }
        val flattened = BufferedImage(decoded.width, decoded.height, BufferedImage.TYPE_INT_RGB)
        val graphics = flattened.createGraphics()
        try {
            graphics.color = Color.WHITE
            graphics.fillRect(0, 0, decoded.width, decoded.height)
            graphics.drawImage(decoded, 0, 0, null)
        } finally {
            graphics.dispose()
        }
        return flattened
    }

    private fun validatePngDimensions(pngBytes: ByteArray, attempt: ShippingLabelPdfConversionAttempt) {
        if (pngBytes.size < PNG_IHDR_END_OFFSET || !pngBytes.hasIhdrChunk()) {
            throw pngConversionFailed(IOException("PNG header is incomplete"))
        }
        val buffer = ByteBuffer.wrap(pngBytes, PNG_IHDR_WIDTH_OFFSET, 2 * Int.SIZE_BYTES)
        val width = buffer.int
        val height = buffer.int
        if (width <= 0 || height <= 0) {
            throw pngConversionFailed(IOException("PNG has no pixels"))
        }
        if (width > MAX_PNG_DIMENSION_PX || height > MAX_PNG_DIMENSION_PX) {
            throw attempt.reject(Reason.PNG_DIMENSIONS, PNG_TOO_LARGE_MESSAGE)
        }
        if (width.toLong() * height > MAX_PNG_PIXELS) {
            throw attempt.reject(Reason.PNG_PIXELS, PNG_TOO_LARGE_MESSAGE)
        }
    }

    private fun ByteArray.hasIhdrChunk(): Boolean =
        String(this, PNG_IHDR_TYPE_OFFSET, IHDR_TYPE.length, Charsets.US_ASCII) == IHDR_TYPE

    private fun pngConversionFailed(cause: Exception): ApiException {
        logger.warn(cause, "Failed to convert PNG shipping label to PDF")
        return badRequest("Unable to convert shipping label PNG to PDF.")
    }

    private fun ensureHttps(url: String): String =
        when {
            url.startsWith("https://") -> url
            url.startsWith("http://") -> "https://${url.removePrefix("http://")}"
            else -> "https://$url"
        }
}

private fun isPermittedLabelHost(host: String): Boolean {
    val normalized = host.lowercase()
    if (normalized == EASYPOST_HOST || normalized.endsWith(".$EASYPOST_HOST")) {
        return true
    }
    return S3_VIRTUAL_HOST_REGEX.matchEntire(normalized)?.groupValues?.get(1) in PERMITTED_EASYPOST_S3_BUCKETS
}

private const val PNG_LABEL_PAGE_WIDTH_POINTS = 288f
private const val PNG_TOO_LARGE_MESSAGE = "Shipping label image dimensions are too large."

private const val MAX_LABEL_DOWNLOAD_BYTES = 10L * 1024 * 1024
private const val MAX_PNG_DIMENSION_PX = 4096
private const val MAX_PNG_PIXELS = 8_000_000L

private const val IHDR_TYPE = "IHDR"
private const val PNG_IHDR_TYPE_OFFSET = 12
private const val PNG_IHDR_WIDTH_OFFSET = 16
private const val PNG_IHDR_END_OFFSET = 24
private const val EASYPOST_HOST = "easypost.com"
private val PERMITTED_EASYPOST_S3_BUCKETS = setOf("easypost-files", "easypost-files-us-west-1")
private val S3_VIRTUAL_HOST_REGEX = Regex("""^([a-z0-9-]+)\.s3([.-][a-z0-9-]+)?\.amazonaws\.com$""")

package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.ImageDownloadResult
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.StringTranslator
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.persistence.FakeMysqlModule
import com.faire.resilience.Resilience
import com.faire.settings.Settings
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.net.HttpURLConnection

private const val IMAGE_URL = "https://cdn.example.com/image.jpg"
private const val MUCH_LARGER_BODY_MULTIPLIER = 3
private const val TOO_LARGE_REASON_KEY = "xlsx_bulk_uploader.error.image_size_too_large"
private const val MAX_IMAGE_SIZE_MB = 10
private const val SMALLER_IMAGE_SIZE_MB = 2
private const val UNKNOWN_CONTENT_LENGTH = -1L

private val ONE_PIXEL_GIF_HEADER = "GIF89a".toByteArray() + byteArrayOf(1, 0, 1, 0)
private val RETRY_SETTINGS = listOf(false, true)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportImageDownloaderSizeCapTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FakeMysqlModule,
            TestSettingsMementoModule,
            SeededLocaleKeyModule,
            TestStringTranslatorModule,
            FakeOkHttpClientModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<Resilience>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var bulkProductImageValidator: BulkProductImageValidator

    @Inject
    private lateinit var okHttpClientConfiguration: FakeOkHttpClientConfiguration

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var resilience: Resilience

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var retryAfterRecorder: RetryAfterRecorder

    @Test
    fun `hands a body up to the size limit to the processor whole`() {
        val sizeLimit = ImageDownloadLimits.DEFAULT.maxSizeInBytes
        for (retryTransientFailures in RETRY_SETTINGS) {
            for (sizeInBytes in listOf(sizeLimit - 1, sizeLimit)) {
                val processedByteCounts = mutableListOf<Int>()

                val result = download(ServingInterceptor(getBody = imageBody(sizeInBytes)), retryTransientFailures, processedByteCounts)

                assertThat(result).`as`(caseOf(retryTransientFailures, sizeInBytes)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
                assertThat(processedByteCounts).`as`(caseOf(retryTransientFailures, sizeInBytes)).containsExactly(sizeInBytes)
            }
        }
    }

    @Test
    fun `rejects a body over the size limit with no Content-Length as too large and closes the response`() {
        val sizeLimit = ImageDownloadLimits.DEFAULT.maxSizeInBytes
        for (retryTransientFailures in RETRY_SETTINGS) {
            for (sizeInBytes in listOf(sizeLimit + 1, sizeLimit * MUCH_LARGER_BODY_MULTIPLIER)) {
                val body = imageBody(sizeInBytes)

                val result = download(ServingInterceptor(getBody = body), retryTransientFailures)

                assertTooLarge(result, caseOf(retryTransientFailures, sizeInBytes))
                assertThat(body.isClosed).`as`(caseOf(retryTransientFailures, sizeInBytes)).isTrue()
            }
        }
    }

    @Test
    fun `rejects a body whose Content-Length is over the size limit without reading it`() {
        val sizeInBytes = ImageDownloadLimits.DEFAULT.maxSizeInBytes + 1
        for (retryTransientFailures in RETRY_SETTINGS) {
            val body = imageBody(sizeInBytes, reportedContentLength = sizeInBytes.toLong())
            val processedByteCounts = mutableListOf<Int>()

            val result = download(ServingInterceptor(getBody = body), retryTransientFailures, processedByteCounts)

            assertTooLarge(result, caseOf(retryTransientFailures, sizeInBytes))
            assertThat(body.bytesRead).`as`(caseOf(retryTransientFailures, sizeInBytes)).isZero()
            assertThat(processedByteCounts).`as`(caseOf(retryTransientFailures, sizeInBytes)).isEmpty()
        }
    }

    @Test
    fun `requests a body over the size limit once when retrying transient failures`() {
        val responses = ServingInterceptor(getBody = imageBody(ImageDownloadLimits.DEFAULT.maxSizeInBytes + 1))

        val result = download(responses, retryTransientFailures = true)

        assertTooLarge(result, "retryTransientFailures=true")
        assertThat(responses.getRequestCount).isEqualTo(1)
    }

    @Test
    fun `does not fail on a HEAD response whose Content-Length is over the size limit`() {
        val sizeLimit = ImageDownloadLimits.DEFAULT.maxSizeInBytes
        for (retryTransientFailures in RETRY_SETTINGS) {
            val headBody = RecordingBody(ByteArray(0), reportedContentLength = sizeLimit + 1L)
            val processedByteCounts = mutableListOf<Int>()

            val result = download(
                responses = ServingInterceptor(headBody = headBody, getBody = imageBody(sizeLimit - 1)),
                retryTransientFailures = retryTransientFailures,
                processedByteCounts = processedByteCounts,
            )

            assertThat(result).`as`("retryTransientFailures=$retryTransientFailures").isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
            assertThat(processedByteCounts).`as`("retryTransientFailures=$retryTransientFailures").containsExactly(sizeLimit - 1)
            assertThat(headBody.bytesRead).`as`("retryTransientFailures=$retryTransientFailures").isZero()
        }
    }

    @Test
    fun `stops a body over a smaller per-call limit with the too-large error naming that limit`() {
        val limits = ImageDownloadLimits.DEFAULT.copy(maxSizeInBytes = SMALLER_IMAGE_SIZE_MB * 1024 * 1024)
        for (retryTransientFailures in RETRY_SETTINGS) {
            val processedByteCounts = mutableListOf<Int>()

            val result = download(
                responses = ServingInterceptor(getBody = imageBody(limits.maxSizeInBytes + 1)),
                retryTransientFailures = retryTransientFailures,
                processedByteCounts = processedByteCounts,
                limits = limits,
            )

            assertTooLarge(result, "retryTransientFailures=$retryTransientFailures", SMALLER_IMAGE_SIZE_MB)
            assertThat(processedByteCounts).`as`("retryTransientFailures=$retryTransientFailures").isEmpty()
        }
    }

    private fun download(
        responses: ServingInterceptor,
        retryTransientFailures: Boolean,
        processedByteCounts: MutableList<Int> = mutableListOf(),
        limits: ImageDownloadLimits = ImageDownloadLimits.DEFAULT,
    ): ImageDownloadResult {
        val client = okHttpClientConfiguration.getOkHttpClientBuilder()
            .apply { interceptors().add(0, responses) }
            .build()
        val downloader = BulkImportImageDownloader(
            { client },
            stringTranslator,
            resilience,
            bulkProductImageValidator,
            settings,
            retryAfterRecorder,
        )
        return downloader.downloadImage(IMAGE_URL, limits, retryTransientFailures) { stream ->
            processedByteCounts += stream.readAllBytes().size
            ImageDownloadResult.SuccessWithoutPersist
        }
    }

    private fun assertTooLarge(result: ImageDownloadResult, case: String, limitInMb: Int = MAX_IMAGE_SIZE_MB) {
        val error = result as ImageDownloadResult.Error
        assertThat(error.reason).`as`(case).isEqualTo(BulkImageFailureReason.TOO_LARGE_BYTES)
        assertThat(error.error).`as`(case).isEqualTo(stringTranslator.getError(TOO_LARGE_REASON_KEY, limitInMb))
        assertThat(error.httpStatus).`as`(case).isNull()
    }
}

private fun caseOf(retryTransientFailures: Boolean, sizeInBytes: Int): String {
    return "retryTransientFailures=$retryTransientFailures, sizeInBytes=$sizeInBytes"
}

private fun imageBody(sizeInBytes: Int, reportedContentLength: Long = UNKNOWN_CONTENT_LENGTH): RecordingBody {
    return RecordingBody(ONE_PIXEL_GIF_HEADER.copyOf(sizeInBytes), reportedContentLength)
}

private class ServingInterceptor(
    private val headBody: ResponseBody = RecordingBody(ByteArray(0)),
    private val getBody: ResponseBody,
) : Interceptor {
    var getRequestCount = 0
        private set

    override fun intercept(chain: Interceptor.Chain): Response {
        val isGet = chain.request().method == "GET"
        if (isGet) getRequestCount++
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(HttpURLConnection.HTTP_OK)
            .message("")
            .body(if (isGet) getBody else headBody)
            .build()
    }
}

/** A response body that reports [reportedContentLength] as its Content-Length and records reads and closing. */
private class RecordingBody(
    content: ByteArray,
    private val reportedContentLength: Long = UNKNOWN_CONTENT_LENGTH,
) : ResponseBody() {
    var bytesRead = 0L
        private set

    var isClosed = false
        private set

    private val source = object : ForwardingSource(Buffer().write(content)) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            val count = super.read(sink, byteCount)
            if (count > 0) bytesRead += count
            return count
        }

        override fun close() {
            isClosed = true
            super.close()
        }
    }.buffer()

    override fun contentType(): MediaType? = null

    override fun contentLength(): Long = reportedContentLength

    override fun source(): BufferedSource = source
}

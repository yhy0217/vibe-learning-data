package com.faire.catalogs.bulk_products

import com.faire.api.isInstanceOf
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportError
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
import com.faire.persistence.FakeMysqlModule
import com.faire.resilience.Resilience
import com.faire.settings.Settings
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import okhttp3.Interceptor
import okhttp3.MediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import okio.BufferedSource
import okio.ForwardingSource
import okio.buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.time.Duration

private const val IMAGE_URL = "https://cdn.example.com/image.jpg"
private const val OK_THEN_READ_FAILS = "ok-then-read-fails"
private const val INTERRUPTED_THEN_TIMES_OUT = "interrupted-then-times-out"

private val successfulDownload: (InputStream) -> ImageDownloadResult = { ImageDownloadResult.SuccessWithoutPersist }
private val LLM_BULK_UPLOAD_LIMITS = ImageDownloadLimits.forExperiment(llmBulkUploadEnabled = true)
private val TRANSIENT_STATUSES = listOf(HttpURLConnection.HTTP_UNAVAILABLE, HttpURLConnection.HTTP_CLIENT_TIMEOUT)
private val SHORT_TIMEOUT_RETRY_WAIT = Duration.ofMillis(5)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportImageDownloaderRetryTest {
    @get:Rule
    val rule: FaireTestRule = FaireTestRule.Builder()
        .extraModules(
            FakeMysqlModule,
            TestSettingsMementoModule,
            SeededLocaleKeyModule,
            TestStringTranslatorModule,
            object : KAbstractModule() {
                override fun configure() {
                    bind<Resilience>()
                }
            },
        )
        .build()

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var resilience: Resilience

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var retryAfterRecorder: RetryAfterRecorder

    @Inject
    private lateinit var bulkProductImageValidator: BulkProductImageValidator

    @Test
    fun `retries a transient response and returns the image once it succeeds`() {
        val responses = ScriptedResponses(503, 200)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat(result).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(responses.requestCount).isEqualTo(3)
    }

    @Test
    fun `returns the bad response error after the last attempt fails`() {
        val responses = ScriptedResponses(503, 503, 503)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat((result as ImageDownloadResult.Error).error).isEqualTo(
            stringTranslator.getError(
                "xlsx_bulk_uploader.error.image_url_bad_response",
                mapOf("status" to "503 Service Unavailable"),
            ),
        )
        assertThat(responses.requestCount).isEqualTo(3)
    }

    @Test
    fun `retries a connection error`() {
        val responses = ScriptedResponses(ConnectException(), 200)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat(result).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
    }

    @Test
    fun `runs the processor once and does not download again when it fails`() {
        val responses = ScriptedResponses(200)
        val processedStreams = mutableListOf<ByteArray>()

        assertThatThrownBy {
            downloader(responses).downloadImage(IMAGE_URL, ImageDownloadLimits.DEFAULT, retryTransientFailures = true) { stream ->
                processedStreams += stream.readAllBytes()
                throw IOException("upload failed")
            }
        }.isInstanceOf<IOException>()
        assertThat(processedStreams).hasSize(1)
        assertThat(responses.requestCount).isEqualTo(2)
    }

    @Test
    fun `returns the last attempt's error instead of bytes read by an earlier attempt`() {
        val responses = ScriptedResponses(200, OK_THEN_READ_FAILS, 404)
        val processedStreams = mutableListOf<ByteArray>()

        val result = downloader(responses).downloadImage(IMAGE_URL, ImageDownloadLimits.DEFAULT, retryTransientFailures = true) { stream ->
            processedStreams += stream.readAllBytes()
            ImageDownloadResult.SuccessWithoutPersist
        }

        assertThat((result as ImageDownloadResult.Error).error).isEqualTo(
            stringTranslator.getError(
                "xlsx_bulk_uploader.error.image_url_bad_response",
                mapOf("status" to "404 Not Found"),
            ),
        )
        assertThat(processedStreams).isEmpty()
    }

    @Test
    fun `does not retry a permanent response`() {
        val responses = ScriptedResponses(404)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat(result).isInstanceOf<ImageDownloadResult.Error>()
        assertThat(responses.requestCount).isEqualTo(1)
    }

    @Test
    fun `does not retry a timed out request`() {
        val responses = ScriptedResponses(InterruptedIOException("timeout"))

        assertThatThrownBy {
            downloader(responses).downloadImage(
                url = IMAGE_URL,
                limits = ImageDownloadLimits.DEFAULT,
                retryTransientFailures = true,
                inputStreamProcessor = successfulDownload,
            )
        }.isInstanceOf<InterruptedIOException>()
        assertThat(responses.requestCount).isEqualTo(1)
    }

    @Test
    fun `does not retry a socket timeout under the default limits`() {
        val responses = ScriptedResponses(SocketTimeoutException(), 200)

        assertThatThrownBy {
            downloader(responses).downloadImage(
                url = IMAGE_URL,
                limits = ImageDownloadLimits.DEFAULT,
                retryTransientFailures = true,
                inputStreamProcessor = successfulDownload,
            )
        }.isInstanceOf<SocketTimeoutException>()
        assertThat(responses.requestCount).isEqualTo(1)
    }

    @Test
    fun `retries a socket timeout once when timeouts are retried`() {
        val responses = ScriptedResponses(SocketTimeoutException(), 200)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT.copy(retryTimeouts = true),
            retryTransientFailures = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat(result).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(responses.requestMethods).containsExactly("HEAD", "HEAD", "GET")
    }

    @Test
    fun `retries a socket timeout once under the LLM bulk upload limits whether or not transient failures are retried`() {
        listOf(false, true).forEach { retryTransientFailures ->
            val responses = ScriptedResponses(SocketTimeoutException(), 200)

            val result = downloader(responses).downloadImage(
                url = IMAGE_URL,
                limits = LLM_BULK_UPLOAD_LIMITS,
                retryTransientFailures = retryTransientFailures,
                inputStreamProcessor = successfulDownload,
            )

            assertThat(result).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
            assertThat(responses.requestMethods).containsExactly("HEAD", "HEAD", "GET")
        }
    }

    @Test
    fun `fails with the socket timeout after exactly two attempts under the LLM bulk upload limits`() {
        listOf(false, true).forEach { retryTransientFailures ->
            val responses = ScriptedResponses(SocketTimeoutException(), SocketTimeoutException(), 200)

            assertThatThrownBy {
                downloader(responses).downloadImage(
                    url = IMAGE_URL,
                    limits = LLM_BULK_UPLOAD_LIMITS,
                    retryTransientFailures = retryTransientFailures,
                    inputStreamProcessor = successfulDownload,
                )
            }.isInstanceOf<SocketTimeoutException>()
            assertThat(responses.requestCount).isEqualTo(2)
        }
    }

    @Test
    fun `does not retry a 503, a 408 or a connection error under the LLM bulk upload limits when transient failures are not retried`() {
        assertTransientFailuresFailAfter(retryTransientFailures = false, expectedRequestCount = 1)
    }

    @Test
    fun `retries a 503, a 408 and a connection error up to three attempts under the LLM bulk upload limits when transient failures are retried`() {
        assertTransientFailuresFailAfter(retryTransientFailures = true, expectedRequestCount = 3)
    }

    @Test
    fun `retries a timeout once after the timeout retry wait under the LLM bulk upload limits`() {
        val recovered = ScriptedResponses(SocketTimeoutException(), 200)
        val timedOutTwice = ScriptedResponses(SocketTimeoutException(), SocketTimeoutException(), 200)
        val timedOutThenTransient = ScriptedResponses(SocketTimeoutException(), 503, 503, 200)

        val recoveredResult = downloadUnderLlmBulkUploadLimits(recovered, retryTransientFailures = false)
        val timedOutThenTransientResult = downloadUnderLlmBulkUploadLimits(timedOutThenTransient, retryTransientFailures = true)

        assertThat(recoveredResult).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(recovered.requestMethods).containsExactly("HEAD", "HEAD", "GET")
        assertThatThrownBy { downloadUnderLlmBulkUploadLimits(timedOutTwice, retryTransientFailures = false) }
            .isInstanceOf<SocketTimeoutException>()
        assertThat(timedOutTwice.requestCount).isEqualTo(2)
        assertThat(timedOutThenTransientResult).isInstanceOf<ImageDownloadResult.Error>()
        assertThat(timedOutThenTransient.requestCount).isEqualTo(3)
    }

    @Test
    fun `keeps the interrupt and makes no second request when interrupted during the timeout retry wait`() {
        listOf(false, true).forEach { retryTransientFailures ->
            val responses = ScriptedResponses(INTERRUPTED_THEN_TIMES_OUT, 200)
            try {
                assertThatThrownBy { downloadUnderLlmBulkUploadLimits(responses, retryTransientFailures) }
                    .isInstanceOf<SocketTimeoutException>()
                assertThat(Thread.currentThread().isInterrupted).isTrue()
                assertThat(responses.requestCount).isEqualTo(1)
            } finally {
                Thread.interrupted()
            }
        }
    }

    @Test
    fun `does not retry an interrupted request when timeouts are retried`() {
        listOf(false, true).forEach { retryTransientFailures ->
            val responses = ScriptedResponses(InterruptedIOException("interrupted"), 200)

            assertThatThrownBy { downloadUnderLlmBulkUploadLimits(responses, retryTransientFailures) }
                .isInstanceOf<InterruptedIOException>()
            assertThat(responses.requestCount).isEqualTo(1)
        }
    }

    @Test
    fun `fails after three attempts when a timeout follows two transient responses under the LLM bulk upload limits`() {
        val responses = ScriptedResponses(503, 503, SocketTimeoutException(), 200)

        assertThatThrownBy { downloadUnderLlmBulkUploadLimits(responses, retryTransientFailures = true) }
            .isInstanceOf<SocketTimeoutException>()
        assertThat(responses.requestCount).isEqualTo(3)
    }

    @Test
    fun `fails after three attempts when two transient responses follow a timeout under the LLM bulk upload limits`() {
        val responses = ScriptedResponses(SocketTimeoutException(), 503, 503, 200)

        val result = downloadUnderLlmBulkUploadLimits(responses, retryTransientFailures = true)

        assertThat((result as ImageDownloadResult.Error).httpStatus).isEqualTo(HttpURLConnection.HTTP_UNAVAILABLE)
        assertThat(responses.requestCount).isEqualTo(3)
    }

    @Test
    fun `returns the image on the third attempt after a timeout and a transient response under the LLM bulk upload limits`() {
        val responses = ScriptedResponses(SocketTimeoutException(), 503, 200)

        val result = downloadUnderLlmBulkUploadLimits(responses, retryTransientFailures = true)

        assertThat(result).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(responses.requestMethods).containsExactly("HEAD", "HEAD", "HEAD", "GET")
    }

    @Test
    fun `does not retry when retries are not requested`() {
        val transientResponses = ScriptedResponses(503)
        val networkErrorResponses = ScriptedResponses(SocketTimeoutException())

        val result = downloader(transientResponses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            inputStreamProcessor = successfulDownload,
        )

        assertThat(result).isInstanceOf<ImageDownloadResult.Error>()
        assertThat(transientResponses.requestCount).isEqualTo(1)
        assertThatThrownBy {
            downloader(networkErrorResponses).downloadImage(
                url = IMAGE_URL,
                limits = ImageDownloadLimits.DEFAULT,
                inputStreamProcessor = successfulDownload,
            )
        }.isInstanceOf<SocketTimeoutException>()
        assertThat(networkErrorResponses.requestCount).isEqualTo(1)
    }

    @Test
    fun `tries the GET when HEAD is forbidden and the fallback is on`() {
        val responses = ScriptedResponses(403, 200)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = true,
            tryGetWhenHeadRejected = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat(result).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(responses.requestMethods).containsExactly("HEAD", "GET")
    }

    @Test
    fun `returns the GET's error when HEAD is a bad request and the GET fails too`() {
        val responses = ScriptedResponses(400, 404)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            tryGetWhenHeadRejected = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat((result as ImageDownloadResult.Error).error).isEqualTo(badResponseError("404 Not Found"))
        assertThat(responses.requestMethods).containsExactly("HEAD", "GET")
    }

    @Test
    fun `does not try the GET when HEAD is not found`() {
        val responses = ScriptedResponses(404)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            tryGetWhenHeadRejected = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat((result as ImageDownloadResult.Error).error).isEqualTo(badResponseError("404 Not Found"))
        assertThat(responses.requestMethods).containsExactly("HEAD")
    }

    @Test
    fun `does not try the GET when HEAD is forbidden and the fallback is off`() {
        val responses = ScriptedResponses(403, 200)

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat((result as ImageDownloadResult.Error).error).isEqualTo(badResponseError("403 Forbidden"))
        assertThat(responses.requestMethods).containsExactly("HEAD")
    }

    @Test
    fun `returns the too-large error after one GET for a body over the size limit`() {
        val responses = ScriptedResponses(ByteArray(ImageDownloadLimits.DEFAULT.maxSizeInBytes + 1))

        val result = downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = true,
            inputStreamProcessor = successfulDownload,
        )

        assertThat((result as ImageDownloadResult.Error).reason).isEqualTo(BulkImageFailureReason.TOO_LARGE_BYTES)
        assertThat(result.error).isEqualTo(stringTranslator.getError("xlsx_bulk_uploader.error.image_size_too_large", 10))
        assertThat(responses.requestMethods).containsExactly("HEAD", "GET")
    }

    private fun assertTransientFailuresFailAfter(retryTransientFailures: Boolean, expectedRequestCount: Int) {
        for (status in TRANSIENT_STATUSES) {
            val responses = ScriptedResponses(*Array(expectedRequestCount) { status }, 200)

            val result = downloadUnderLlmBulkUploadLimits(responses, retryTransientFailures)

            assertThat((result as ImageDownloadResult.Error).httpStatus).isEqualTo(status)
            assertThat(responses.requestCount).isEqualTo(expectedRequestCount)
        }
        val connectionErrors = ScriptedResponses(*Array(expectedRequestCount) { ConnectException() }, 200)

        assertThatThrownBy { downloadUnderLlmBulkUploadLimits(connectionErrors, retryTransientFailures) }
            .isInstanceOf<ConnectException>()
        assertThat(connectionErrors.requestCount).isEqualTo(expectedRequestCount)
    }

    private fun downloadUnderLlmBulkUploadLimits(
        responses: ScriptedResponses,
        retryTransientFailures: Boolean,
    ): ImageDownloadResult {
        return downloader(responses).downloadImage(
            url = IMAGE_URL,
            limits = LLM_BULK_UPLOAD_LIMITS,
            retryTransientFailures = retryTransientFailures,
            inputStreamProcessor = successfulDownload,
        )
    }

    private fun downloader(responses: ScriptedResponses): BulkImportImageDownloader {
        val client = OkHttpClient.Builder().addInterceptor(responses).build()
        return BulkImportImageDownloader(
            okHttpClientProvider = { client },
            stringTranslator = stringTranslator,
            resilience = resilience,
            bulkProductImageValidator = bulkProductImageValidator,
            settings = settings,
            retryAfterRecorder = retryAfterRecorder,
            timeoutRetryWait = SHORT_TIMEOUT_RETRY_WAIT,
        )
    }

    private fun badResponseError(status: String): BulkImportError {
        return stringTranslator.getError("xlsx_bulk_uploader.error.image_url_bad_response", mapOf("status" to status))
    }
}

private class ScriptedResponses(vararg outcomes: Any) : Interceptor {
    private val remaining = ArrayDeque(outcomes.toList())

    private val methods = mutableListOf<String>()

    val requestCount: Int
        get() = methods.size

    val requestMethods: List<String>
        get() = methods

    override fun intercept(chain: Interceptor.Chain): Response {
        methods += chain.request().method
        val outcome = if (remaining.size > 1) remaining.removeFirst() else remaining.first()
        if (outcome is IOException) throw outcome
        if (outcome == INTERRUPTED_THEN_TIMES_OUT) {
            Thread.currentThread().interrupt()
            throw SocketTimeoutException()
        }
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(if (outcome == OK_THEN_READ_FAILS || outcome is ByteArray) HttpURLConnection.HTTP_OK else outcome as Int)
            .message("")
            .body(responseBody(outcome))
            .build()
    }
}

private fun responseBody(outcome: Any): ResponseBody {
    return when (outcome) {
        OK_THEN_READ_FAILS -> ReadFailingBody()
        is ByteArray -> outcome.toResponseBody()
        else -> ByteArray(0).toResponseBody()
    }
}

private class ReadFailingBody : ResponseBody() {
    private val content = object : ForwardingSource(Buffer().writeUtf8("image")) {
        override fun read(sink: Buffer, byteCount: Long): Long {
            val count = super.read(sink, byteCount)
            if (count == -1L) throw IOException("connection reset")
            return count
        }
    }.buffer()

    override fun contentType(): MediaType? = null

    override fun contentLength(): Long = -1

    override fun source(): BufferedSource = content
}

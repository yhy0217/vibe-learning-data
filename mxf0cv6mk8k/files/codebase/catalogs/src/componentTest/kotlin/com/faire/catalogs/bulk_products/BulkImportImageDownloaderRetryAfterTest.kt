package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.ParsedRetryAfter.Form
import com.faire.catalogs.bulk_products.ParsedRetryAfter.WaitBucket
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.metrics.BulkImageDownloadMetric.HostClass
import com.faire.catalogs.bulk_products.metrics.BulkImageRetryAfterMetric
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.ImageDownloadFailureReasonResolver
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.ImageDownloadResult
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.observability.metrics.test.MetricAssert
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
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
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.io.InputStream
import java.net.HttpURLConnection
import java.time.Duration

private const val IMAGE_URL = "https://cdn.shopify.com/s/files/image.jpg"
private const val HTTP_TOO_MANY_REQUESTS = 429
private const val LONG_PAST_HTTP_DATE = "Fri, 31 Dec 1999 23:59:59 GMT"

private val successfulDownload: (InputStream) -> ImageDownloadResult = { ImageDownloadResult.SuccessWithoutPersist }

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportImageDownloaderRetryAfterTest {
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
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var resilience: Resilience

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var bulkProductImageValidator: BulkProductImageValidator

    @Inject
    private lateinit var okHttpClientConfiguration: FakeOkHttpClientConfiguration

    @Inject
    private lateinit var retryAfterRecorder: RetryAfterRecorder

    @Test
    fun `records a 429 with a Retry-After in seconds and returns the usual bad response error`() {
        val responses = StatusResponses(HTTP_TOO_MANY_REQUESTS, retryAfter = "30")

        val result = download(responses, retryTransientFailures = true)

        assertThat(result).usingRecursiveComparison().isEqualTo(badResponseError(HTTP_TOO_MANY_REQUESTS, "429 Too Many Requests"))
        assertThat(responses.requestMethods).containsExactly("HEAD")
        retryAfterMetric(HTTP_TOO_MANY_REQUESTS, Form.SECONDS, WaitBucket.UP_TO_30_SECONDS).hasCountOf(1)
    }

    @Test
    fun `records every attempt of a retried 503 with a Retry-After date and returns the usual bad response error`() {
        val responses = StatusResponses(HttpURLConnection.HTTP_UNAVAILABLE, retryAfter = LONG_PAST_HTTP_DATE)

        val result = download(responses, retryTransientFailures = true)

        assertThat(result).usingRecursiveComparison().isEqualTo(badResponseError(HttpURLConnection.HTTP_UNAVAILABLE, "503 Service Unavailable"))
        assertThat(responses.requestCount).isEqualTo(3)
        retryAfterMetric(HttpURLConnection.HTTP_UNAVAILABLE, Form.DATE, WaitBucket.ZERO).hasCountOf(3)
    }

    @Test
    fun `records a 503 without a Retry-After as absent`() {
        val responses = StatusResponses(HttpURLConnection.HTTP_UNAVAILABLE)

        val result = download(responses, retryTransientFailures = false)

        assertThat(result).usingRecursiveComparison().isEqualTo(badResponseError(HttpURLConnection.HTTP_UNAVAILABLE, "503 Service Unavailable"))
        assertThat(responses.requestCount).isEqualTo(1)
        retryAfterMetric(HttpURLConnection.HTTP_UNAVAILABLE, Form.ABSENT, waitBucket = null).hasCountOf(1)
    }

    @Test
    fun `records a 429 answered to the GET after the HEAD succeeds`() {
        val responses = StatusResponses(HttpURLConnection.HTTP_OK, HTTP_TOO_MANY_REQUESTS, retryAfter = "soon")

        val result = download(responses, retryTransientFailures = false)

        assertThat(result).usingRecursiveComparison().isEqualTo(badResponseError(HTTP_TOO_MANY_REQUESTS, "429 Too Many Requests"))
        assertThat(responses.requestMethods).containsExactly("HEAD", "GET")
        retryAfterMetric(HTTP_TOO_MANY_REQUESTS, Form.UNPARSEABLE, waitBucket = null).hasCountOf(1)
    }

    @Test
    fun `returns the same error after the same attempts for a 503 with a negative Retry-After as without one`() {
        assertSameOutcomeAsWithoutRetryAfter(retryAfter = "-5")
    }

    @Test
    fun `returns the same error after the same attempts for a 503 with a 400-character Retry-After as without one`() {
        assertSameOutcomeAsWithoutRetryAfter(retryAfter = "x".repeat(400))
    }

    private fun assertSameOutcomeAsWithoutRetryAfter(retryAfter: String) {
        val withHeader = StatusResponses(HttpURLConnection.HTTP_UNAVAILABLE, retryAfter = retryAfter)
        val withoutHeader = StatusResponses(HttpURLConnection.HTTP_UNAVAILABLE)

        val resultWithHeader = download(withHeader, retryTransientFailures = true)
        val resultWithoutHeader = download(withoutHeader, retryTransientFailures = true)

        assertThat(resultWithHeader).usingRecursiveComparison().isEqualTo(resultWithoutHeader)
        assertThat(resultWithHeader).usingRecursiveComparison()
            .isEqualTo(badResponseError(HttpURLConnection.HTTP_UNAVAILABLE, "503 Service Unavailable"))
        assertThat(withHeader.requestCount).isEqualTo(withoutHeader.requestCount).isEqualTo(3)
        retryAfterMetric(HttpURLConnection.HTTP_UNAVAILABLE, Form.UNPARSEABLE, waitBucket = null).hasCountOf(3)
    }

    private fun download(responses: StatusResponses, retryTransientFailures: Boolean): ImageDownloadResult {
        val client = okHttpClientConfiguration.getOkHttpClientBuilder()
            .apply { interceptors().add(0, responses) }
            .build()
        val downloader = BulkImportImageDownloader(
            okHttpClientProvider = { client },
            stringTranslator = stringTranslator,
            resilience = resilience,
            bulkProductImageValidator = bulkProductImageValidator,
            settings = settings,
            retryAfterRecorder = retryAfterRecorder,
            timeoutRetryWait = Duration.ZERO,
        )
        return downloader.downloadImage(
            url = IMAGE_URL,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = retryTransientFailures,
            inputStreamProcessor = successfulDownload,
        )
    }

    private fun badResponseError(status: Int, statusText: String): ImageDownloadResult.Error {
        return ImageDownloadResult.Error(
            error = stringTranslator.getError("xlsx_bulk_uploader.error.image_url_bad_response", mapOf("status" to statusText)),
            reason = ImageDownloadFailureReasonResolver.forStatus(status),
            httpStatus = status,
        )
    }

    private fun retryAfterMetric(
        status: Int,
        form: Form,
        waitBucket: WaitBucket?,
    ): MetricAssert.CounterAssert<BulkImageRetryAfterMetric, Long> =
        assertThatMetric(BulkImageRetryAfterMetric).withLabels(
            BulkImageRetryAfterMetric.Labels.STATUS withValue status,
            BulkImageRetryAfterMetric.Labels.HOST_CLASS withValue HostClass.SHOPIFY_CDN.name,
            BulkImageRetryAfterMetric.Labels.FORM withValue form,
            BulkImageRetryAfterMetric.Labels.WAIT_BUCKET withValue waitBucket,
        )
}

/** Answers each request with the next status, repeating the last one, and sends [retryAfter] on every answer. */
private class StatusResponses(vararg statuses: Int, private val retryAfter: String? = null) : Interceptor {
    private val remaining = ArrayDeque(statuses.toList())

    val requestMethods = mutableListOf<String>()

    val requestCount: Int
        get() = requestMethods.size

    override fun intercept(chain: Interceptor.Chain): Response {
        requestMethods += chain.request().method
        val status = if (remaining.size > 1) remaining.removeFirst() else remaining.first()
        return Response.Builder()
            .request(chain.request())
            .protocol(Protocol.HTTP_1_1)
            .code(status)
            .message("")
            .apply { retryAfter?.let { header("Retry-After", it) } }
            .body(ByteArray(0).toResponseBody())
            .build()
    }
}

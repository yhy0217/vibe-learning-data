package com.faire.catalogs.bulk_products

import com.faire.api.isInstanceOf
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.DEFAULT_BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.ImageDownloadResult
import com.faire.core.http.AllowPrivateAddresses
import com.faire.core.http.SsrfBlockingDns
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.StringTranslator
import com.faire.persistence.FakeMysqlModule
import com.faire.resilience.Resilience
import com.faire.settings.Settings
import com.faire.settings.SettingsMutator
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import com.google.common.net.HttpHeaders
import jakarta.inject.Inject
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import okio.Buffer
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.Duration
import org.junit.After
import org.junit.AssumptionViolatedException
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.Proxy
import java.net.SocketException
import java.net.SocketTimeoutException
import java.util.concurrent.TimeUnit

private const val STALL_MILLIS = 1_000L
private const val IMAGE_PATH = "/image.jpg"
private const val IMAGE_BODY = "image"
private const val LOOPBACK_ADDRESS = "127.0.0.1"
private const val IPV6_LOOPBACK_ADDRESS = "::1"
private const val PUBLIC_IMAGE_HOST = "cdn.example.com"

private val SHORT_TIMEOUT_RETRY_WAIT = java.time.Duration.ofMillis(5)
private val SHORT_READ_TIMEOUT = Duration.millis(200)
private val STALL_PAST_DEFAULT_MILLIS = DEFAULT_BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT.millis + STALL_MILLIS
private val LLM_BULK_UPLOAD_LIMITS = ImageDownloadLimits.forExperiment(llmBulkUploadEnabled = true)

private val successfulDownload: (InputStream) -> ImageDownloadResult = { stream ->
    assertThat(stream.readAllBytes()).isEqualTo(IMAGE_BODY.toByteArray())
    ImageDownloadResult.SuccessWithoutPersist
}

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportImageDownloaderTimeoutTest {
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
    private lateinit var bulkProductImageValidator: BulkProductImageValidator

    @Inject
    private lateinit var settings: Settings

    @Inject
    private lateinit var retryAfterRecorder: RetryAfterRecorder

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private val server = MockWebServer()

    @Before
    fun startServer() {
        server.start(InetAddress.getByName(LOOPBACK_ADDRESS), 0)
    }

    @After
    fun closeServer() {
        server.close()
    }

    @Test
    fun `rejects a loopback hostname without sending a request`() {
        server.enqueue(headResponse())
        server.enqueue(imageResponse())
        val url = server.url(IMAGE_PATH).newBuilder().host("localhost").build()

        val result = protectedDownloader(OkHttpClient()).downloadImage(
            url = url.toString(),
            limits = ImageDownloadLimits.DEFAULT,
            inputStreamProcessor = successfulDownload,
        )

        assertInvalidUrl(result)
        assertThat(server.requestCount).isEqualTo(0)
    }

    @Test
    fun `rejects an IPv6 loopback address without sending a request`() {
        MockWebServer().use { ipv6Server ->
            try {
                ipv6Server.start(InetAddress.getByName(IPV6_LOOPBACK_ADDRESS), 0)
            } catch (e: SocketException) {
                throw AssumptionViolatedException("IPv6 loopback is unavailable", e)
            }
            ipv6Server.enqueue(headResponse())
            ipv6Server.enqueue(imageResponse())

            val result = protectedDownloader(OkHttpClient()).downloadImage(
                url = "http://[$IPV6_LOOPBACK_ADDRESS]:${ipv6Server.port}$IMAGE_PATH",
                limits = ImageDownloadLimits.DEFAULT,
                inputStreamProcessor = successfulDownload,
            )

            assertInvalidUrl(result)
            assertThat(ipv6Server.requestCount).isEqualTo(0)
        }
    }

    @Test
    fun `rejects a redirect to a loopback address without retrying the public URL`() {
        server.enqueue(redirectResponse(server.url(IMAGE_PATH).newBuilder().host("localhost").build().toString()))
        val url = server.url(IMAGE_PATH).newBuilder().host(PUBLIC_IMAGE_HOST).build()
        val client = OkHttpClient().newBuilder()
            .proxy(Proxy.NO_PROXY)
            .dns { if (it == PUBLIC_IMAGE_HOST) listOf(InetAddress.getByName(LOOPBACK_ADDRESS)) else SsrfBlockingDns.lookup(it) }
            .build()

        val result = download(
            retryTransientFailures = true,
            client = client,
            url = url.toString(),
        )

        assertInvalidUrl(result)
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `downloads an image after twenty redirects`() {
        enqueueRedirects(20)
        server.enqueue(headResponse())
        server.enqueue(imageResponse())

        assertThat(download()).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
    }

    @Test
    fun `reports twenty-one HEAD redirects without trying GET`() {
        enqueueRedirects(21)
        server.enqueue(imageResponse())

        with(download() as ImageDownloadResult.Error) {
            assertThat(reason).isEqualTo(BulkImageFailureReason.TOO_MANY_REDIRECTS)
            assertThat(error.englishMessage).isEqualTo(
                "An image link sends us through too many other pages. Use a direct link to the image file, then upload again.",
            )
        }
        assertThat(server.requestCount).isEqualTo(21)
    }

    @Test
    fun `reports twenty-one GET redirects without retrying the download`() {
        server.enqueue(headResponse())
        enqueueRedirects(21)

        val result = download(retryTransientFailures = true, limits = LLM_BULK_UPLOAD_LIMITS) as ImageDownloadResult.Error
        assertThat(result.reason).isEqualTo(BulkImageFailureReason.TOO_MANY_REDIRECTS)
        assertThat(server.requestCount).isEqualTo(22)
    }

    @Test
    fun `times out a HEAD request that stalls past the read timeout`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT, SHORT_READ_TIMEOUT)
        server.enqueue(stalledHeadResponse())
        server.enqueue(imageResponse())

        assertDownloadTimesOut(retryTransientFailures = true)
        assertThat(server.requestCount).isEqualTo(1)
    }

    @Test
    fun `times out a GET whose body stalls past the read timeout`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT, SHORT_READ_TIMEOUT)
        server.enqueue(headResponse())
        server.enqueue(stalledImageResponse())

        assertDownloadTimesOut(retryTransientFailures = false)
    }

    @Test
    fun `times out a redirect hop that stalls past the read timeout`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT, SHORT_READ_TIMEOUT)
        server.enqueue(
            MockResponse.Builder()
                .code(HttpURLConnection.HTTP_MOVED_TEMP)
                .addHeader(HttpHeaders.LOCATION, server.url(IMAGE_PATH))
                .build(),
        )
        server.enqueue(stalledHeadResponse())
        server.enqueue(imageResponse())

        assertDownloadTimesOut(retryTransientFailures = false)
    }

    @Test
    fun `retries a HEAD that stalls past the read timeout once under the LLM bulk upload limits`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT, SHORT_READ_TIMEOUT)
        server.enqueue(stalledHeadResponse())
        server.enqueue(headResponse())
        server.enqueue(imageResponse())

        val result = download(retryTransientFailures = false, limits = LLM_BULK_UPLOAD_LIMITS)

        assertThat(result).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(server.requestCount).isEqualTo(3)
    }

    @Test
    fun `times out after exactly two stalled HEAD requests under the LLM bulk upload limits`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT, SHORT_READ_TIMEOUT)
        server.enqueue(stalledHeadResponse())
        server.enqueue(stalledHeadResponse())
        server.enqueue(headResponse())
        server.enqueue(imageResponse())

        assertDownloadTimesOut(retryTransientFailures = false, limits = LLM_BULK_UPLOAD_LIMITS)
        assertThat(server.requestCount).isEqualTo(2)
    }

    @Test
    fun `downloads a fast response within a short read timeout`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT, SHORT_READ_TIMEOUT)
        server.enqueue(headResponse())
        server.enqueue(imageResponse())

        assertThat(download()).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
    }

    @Test
    fun `waits out the same stall under the default read timeout`() {
        server.enqueue(stalledHeadResponse())
        server.enqueue(stalledImageResponse())

        assertThat(download()).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
    }

    @Test
    fun `still times out a stalled HEAD when the setting is zero`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT, Duration.ZERO)
        server.enqueue(stalledHeadResponse(STALL_PAST_DEFAULT_MILLIS))
        server.enqueue(imageResponse())

        assertDownloadTimesOut(retryTransientFailures = false)
    }

    @Test
    fun `downloads with the default read timeout when the setting is negative`() {
        settingsMutator.writeSingleValue(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT, Duration.millis(-1))
        server.enqueue(headResponse())
        server.enqueue(imageResponse())

        assertThat(download()).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
    }

    @Test
    fun `still rejects a body over the size limit as too large`() {
        server.enqueue(headResponse())
        server.enqueue(
            MockResponse.Builder()
                .code(HttpURLConnection.HTTP_OK)
                .body(Buffer().write(ByteArray(ImageDownloadLimits.DEFAULT.maxSizeInBytes + 1)))
                .build(),
        )

        val result = download() as ImageDownloadResult.Error

        assertThat(result.reason).isEqualTo(BulkImageFailureReason.TOO_LARGE_BYTES)
    }

    private fun assertInvalidUrl(result: ImageDownloadResult) {
        with(result as ImageDownloadResult.Error) {
            assertThat(reason).isEqualTo(BulkImageFailureReason.INVALID_URL)
            assertThat(error).isEqualTo(stringTranslator.getError("xlsx_bulk_uploader.error.invalid_url"))
            assertThat(httpStatus).isNull()
        }
    }

    private fun protectedDownloader(client: OkHttpClient): BulkImportImageDownloader {
        return BulkImportImageDownloader(
            okHttpClientProvider = { client },
            stringTranslator = stringTranslator,
            resilience = resilience,
            bulkProductImageValidator = bulkProductImageValidator,
            settings = settings,
            retryAfterRecorder = retryAfterRecorder,
        )
    }

    private fun assertDownloadTimesOut(
        retryTransientFailures: Boolean,
        limits: ImageDownloadLimits = ImageDownloadLimits.DEFAULT,
    ) {
        assertThatThrownBy { download(retryTransientFailures, limits) }.isInstanceOf<SocketTimeoutException>()
    }

    private fun download(
        retryTransientFailures: Boolean = false,
        limits: ImageDownloadLimits = ImageDownloadLimits.DEFAULT,
        client: OkHttpClient = OkHttpClient(),
        url: String = server.url(IMAGE_PATH).toString(),
    ): ImageDownloadResult {
        val downloader = BulkImportImageDownloader(
            okHttpClientProvider = { client },
            stringTranslator = stringTranslator,
            resilience = resilience,
            bulkProductImageValidator = bulkProductImageValidator,
            settings = settings,
            retryAfterRecorder = retryAfterRecorder,
            timeoutRetryWait = SHORT_TIMEOUT_RETRY_WAIT,
            ssrfClientProtection = AllowPrivateAddresses,
        )
        return downloader.downloadImage(
            url = url,
            limits = limits,
            retryTransientFailures = retryTransientFailures,
            inputStreamProcessor = successfulDownload,
        )
    }

    private fun enqueueRedirects(count: Int) {
        repeat(count) { hop -> server.enqueue(redirectResponse("/hop-${hop + 1}")) }
    }

    private fun redirectResponse(location: String): MockResponse {
        return MockResponse.Builder()
            .code(HttpURLConnection.HTTP_MOVED_TEMP)
            .addHeader(HttpHeaders.LOCATION, location)
            .build()
    }

    private fun headResponse(): MockResponse = MockResponse.Builder().code(HttpURLConnection.HTTP_OK).build()

    private fun stalledHeadResponse(stallMillis: Long = STALL_MILLIS): MockResponse {
        return MockResponse.Builder()
            .code(HttpURLConnection.HTTP_OK)
            .headersDelay(stallMillis, TimeUnit.MILLISECONDS)
            .build()
    }

    private fun imageResponse(): MockResponse {
        return MockResponse.Builder().code(HttpURLConnection.HTTP_OK).body(IMAGE_BODY).build()
    }

    private fun stalledImageResponse(): MockResponse {
        return MockResponse.Builder()
            .code(HttpURLConnection.HTTP_OK)
            .body(IMAGE_BODY)
            .bodyDelay(STALL_MILLIS, TimeUnit.MILLISECONDS)
            .build()
    }
}

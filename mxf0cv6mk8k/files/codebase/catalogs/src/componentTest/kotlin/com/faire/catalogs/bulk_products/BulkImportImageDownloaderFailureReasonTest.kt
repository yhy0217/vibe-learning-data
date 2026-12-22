package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.ImageDownloadResult
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.persistence.FakeMysqlModule
import com.faire.resilience.Resilience
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.Rule
import org.junit.Test
import java.net.UnknownHostException

private const val IMAGE_URL = "https://cdn.example.com/image.jpg"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportImageDownloaderFailureReasonTest {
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
    private lateinit var bulkImportImageDownloader: BulkImportImageDownloader

    @Inject
    private lateinit var okHttpClientConfiguration: FakeOkHttpClientConfiguration

    @Test
    fun `types a permanent response by its status class and keeps the status`() {
        okHttpClientConfiguration.returnResponseForUrl(IMAGE_URL, "", 404)

        val failure = downloadFailure()

        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_4XX)
        assertThat(failure.httpStatus).isEqualTo(404)
    }

    @Test
    fun `types a non-200 success response on the HEAD request as a 2xx failure`() {
        okHttpClientConfiguration.returnResponseForUrl(IMAGE_URL, "", 204)

        val failure = downloadFailure()

        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_2XX)
        assertThat(failure.httpStatus).isEqualTo(204)
    }

    @Test
    fun `types a transient response that outlasts its retries as a 5xx failure`() {
        okHttpClientConfiguration.returnResponseForUrl(IMAGE_URL, "", 503)

        val failure = downloadFailure(retryTransientFailures = true)

        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_5XX)
        assertThat(failure.httpStatus).isEqualTo(503)
    }

    @Test
    fun `types a transient response without retries as a 5xx failure`() {
        okHttpClientConfiguration.returnResponseForUrl(IMAGE_URL, "", 502)

        val failure = downloadFailure()

        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_5XX)
        assertThat(failure.httpStatus).isEqualTo(502)
    }

    @Test
    fun `types a redirect without a location as a 3xx failure`() {
        okHttpClientConfiguration.returnResponseForUrl(IMAGE_URL, "", 302)

        val failure = downloadFailure()

        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_3XX)
        assertThat(failure.httpStatus).isEqualTo(302)
    }

    @Test
    fun `types an unparseable url as an invalid url`() {
        val failure = downloadFailure(url = "https://")

        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.INVALID_URL)
        assertThat(failure.httpStatus).isNull()
    }

    @Test
    fun `retries and propagates an ordinary DNS failure`() {
        val dnsFailure = UnknownHostException("cdn.example.com")
        okHttpClientConfiguration.throwException(dnsFailure, matcher = IMAGE_URL)

        assertThatThrownBy {
            bulkImportImageDownloader.downloadImage(IMAGE_URL, ImageDownloadLimits.DEFAULT, retryTransientFailures = true) {
                ImageDownloadResult.SuccessWithoutPersist
            }
        }.isSameAs(dnsFailure)
        assertThat(okHttpClientConfiguration.requests).hasSize(3)
    }

    private fun downloadFailure(url: String = IMAGE_URL, retryTransientFailures: Boolean = false): ImageDownloadResult.Error {
        val result = bulkImportImageDownloader.downloadImage(url, ImageDownloadLimits.DEFAULT, retryTransientFailures) {
            ImageDownloadResult.SuccessWithoutPersist
        }
        return result as ImageDownloadResult.Error
    }
}

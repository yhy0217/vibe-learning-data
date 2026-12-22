package com.faire.catalogs.bulk_products

import com.faire.api.isInstanceOf
import com.faire.catalogs.bulk_products.errors.service.BulkImportIssueCodeInfo
import com.faire.catalogs.bulk_products.service.BulkImportError
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.ImageDownloadResult
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.TestInfoAppender
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.session.seedMap
import com.faire.images.ImageData
import com.faire.localization.LocaleKey
import com.faire.localization.StringTranslator
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.persistence.FakeMysqlModule
import com.faire.resilience.Resilience
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import com.faire.test.LogLevel
import com.faire.test.WithLogLevel
import jakarta.inject.Inject
import misk.scope.ActionScope
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.assertj.core.api.Assertions.assertThat
import org.junit.Rule
import org.junit.Test
import java.net.ProtocolException

private const val FAILED_TO_FETCH_IMAGE_KEY = "xlsx_bulk_uploader.error.failed_to_fetch_image"
private const val INVALID_URL_KEY = "xlsx_bulk_uploader.error.invalid_url"
private const val BAD_RESPONSE_KEY = "xlsx_bulk_uploader.error.image_url_bad_response"
private const val FAIRE_IMAGE_FETCHER_USER_AGENT = "Faire-ImageFetcher/1.0 (+https://www.faire.com/about)"

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportImageDownloaderTest {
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

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Inject
    private lateinit var actionScope: ActionScope

    @Test
    fun `URL images are accepted and downloaded`() {
        val validUrl = "https://cdn.faire.com/fastly/img.jpg"
        val validImage = "GIF12345678"
        okHttpClientConfiguration.returnResponseForUrl(validUrl, validImage, 200, "image/jpeg")

        bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) { stream ->
            assertThat(stream.readAllBytes()).isEqualTo(validImage.toByteArray())
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }
    }

    @Test
    fun `downloads an image when HEAD is not allowed`() {
        val validUrl = "https://cdn.faire.com/fastly/img.jpg"
        val validImage = "GIF12345678"
        okHttpClientConfiguration.returnResponseForUrl(validUrl, validImage, 405, method = "HEAD")
        okHttpClientConfiguration.returnResponseForUrl(validUrl, validImage, 200, "image/jpeg", method = "GET")

        val result = bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) { stream ->
            assertThat(stream.readAllBytes()).isEqualTo(validImage.toByteArray())
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }
        assertThat(result).isInstanceOf<ImageDownloadResult.Success>()
    }

    @Test
    @WithLogLevel(LogLevel.INFO)
    fun `URLs which throw protocol exception on HEAD succeed if the GET request succeeds`() {
        val validUrl = "https://cdn.faire.com/fastly/protocolExceptionOnHead"
        val validImage = "GIF12345678"
        okHttpClientConfiguration.throwException(exception = ProtocolException(), matcher = validUrl, method = "HEAD")
        okHttpClientConfiguration.returnResponseForUrl(validUrl, validImage, 200, "image/jpeg", method = "GET")

        bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) { stream ->
            assertThat(stream.readAllBytes()).isEqualTo(validImage.toByteArray())
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }

        with(TestInfoAppender.takeLastEntry()) {
            assertThat(this).isNotNull()
            assertThat(this!!.message).isEqualTo(
                "Encountered protocol exception while making HEAD request. Trying GET request directly",
            )
            assertThat(this.throwable).isNotNull()
        }
    }

    @Test
    fun `HEAD and GET declare the Faire image fetcher user agent when a rejected HEAD falls back to GET`() {
        val signedUrl = "https://storage.example.com/signed-for-get.jpg"
        okHttpClientConfiguration.returnResponseForUrl(signedUrl, "", 403, method = "HEAD")
        okHttpClientConfiguration.returnResponseForUrl(signedUrl, "GIF12345678", 200, "image/jpeg", method = "GET")

        val result = bulkImportImageDownloader.downloadImage(signedUrl, ImageDownloadLimits.DEFAULT, tryGetWhenHeadRejected = true) {
            ImageDownloadResult.Success(ImageData(url = signedUrl.toHttpUrl()))
        }

        assertThat(result).isInstanceOf<ImageDownloadResult.Success>()
        assertThat(okHttpClientConfiguration.requests.map { it.method to it.header("User-Agent") }).containsExactly(
            "HEAD" to FAIRE_IMAGE_FETCHER_USER_AGENT,
            "GET" to FAIRE_IMAGE_FETCHER_USER_AGENT,
        )
    }

    @Test
    fun `HEAD and GET declare the Faire image fetcher user agent when the fallback is off`() {
        val validUrl = "https://cdn.faire.com/fastly/img.jpg"
        okHttpClientConfiguration.returnResponseForUrl(validUrl, "GIF12345678", 200, "image/jpeg")

        val result = bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }

        assertThat(result).isInstanceOf<ImageDownloadResult.Success>()
        assertThat(okHttpClientConfiguration.requests.map { it.method to it.header("User-Agent") }).containsExactly(
            "HEAD" to FAIRE_IMAGE_FETCHER_USER_AGENT,
            "GET" to FAIRE_IMAGE_FETCHER_USER_AGENT,
        )
    }

    @Test
    fun `Bad redirects are rejected`() {
        val redirectUrl = "https://cdn.faire.com/fastly/redirect"
        val responseBody = ""

        // No location header
        okHttpClientConfiguration.returnResponseForUrl(redirectUrl, responseBody, 302)
        var result = bulkImportImageDownloader.downloadImage(redirectUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = redirectUrl.toHttpUrl()))
        } as ImageDownloadResult.Error
        assertThat(result.error).isEqualTo(
            englishError(
                message = "We couldn’t download an image from its link. Make sure the link is public and opens the image directly, then " +
                    "upload again.",
                key = FAILED_TO_FETCH_IMAGE_KEY,
            ),
        )

        // Empty location header
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = redirectUrl,
            responseBody = responseBody,
            code = 302,
            responseHeaders = mapOf("Location" to ""),
        )
        result = bulkImportImageDownloader.downloadImage(redirectUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = redirectUrl.toHttpUrl()))
        } as ImageDownloadResult.Error
        assertThat(result.error).isEqualTo(
            englishError(
                message = "We couldn’t download an image from its link. Make sure the link is public and opens the image directly, then " +
                    "upload again.",
                key = FAILED_TO_FETCH_IMAGE_KEY,
            ),
        )
    }

    @Test
    fun `Invalid URLs are rejected`() {
        val notAUrl = "not/a/url"
        val invalidImage = "<html></html>"
        okHttpClientConfiguration.returnResponseForUrl(notAUrl, invalidImage, 404, "text/html")

        val result = bulkImportImageDownloader.downloadImage(notAUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = notAUrl.toHttpUrl()))
        } as ImageDownloadResult.Error
        assertThat(result.error).isEqualTo(
            englishError(
                message = "An image link isn’t a valid web address. Check it for typos or spaces, and make sure it starts " +
                    "with http:// or https://.",
                key = INVALID_URL_KEY,
            ),
        )
    }

    @Test
    fun `Failed HTTP call with code and reason`() {
        val failedUrl = "https://valid.com/something_happened.jpg"
        val invalidImage = "<html></html>"

        // Fail HEAD request with 500 Internal Server Error reason
        okHttpClientConfiguration.returnResponseForUrl(failedUrl, invalidImage, 500, "image/jpeg", method = "HEAD")

        var result = bulkImportImageDownloader.downloadImage(failedUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = failedUrl.toHttpUrl()))
        } as ImageDownloadResult.Error
        assertThat(result.error).isEqualTo(
            englishError(
                message = "We couldn’t download an image from its link (error 500 Internal Server Error). Make sure the link works and " +
                    "is public, then upload again.",
                key = BAD_RESPONSE_KEY,
            ),
        )

        // Pass HEAD request but fail GET request with 500 Internal Server Error reason
        okHttpClientConfiguration.returnResponseForUrl(failedUrl, invalidImage, 200, "image/jpeg", method = "HEAD")
        okHttpClientConfiguration.returnResponseForUrl(failedUrl, invalidImage, 500, "image/jpeg", method = "GET")

        result = bulkImportImageDownloader.downloadImage(failedUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = failedUrl.toHttpUrl()))
        } as ImageDownloadResult.Error
        assertThat(result.error).isEqualTo(
            englishError(
                message = "We couldn’t download an image from its link (error 500 Internal Server Error). Make sure the link works and " +
                    "is public, then upload again.",
                key = BAD_RESPONSE_KEY,
            ),
        )
    }

    @Test
    fun `Failed HTTP call with code and no reason`() {
        val failedUrl = "https://valid.com/something_happened.jpg"
        val invalidImage = "<html></html>"

        // Fail HEAD request with unknown reason (no reason for code 499 since it's not valid)
        okHttpClientConfiguration.returnResponseForUrl(failedUrl, invalidImage, 499, "image/jpeg", method = "HEAD")

        var result = bulkImportImageDownloader.downloadImage(failedUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = failedUrl.toHttpUrl()))
        } as ImageDownloadResult.Error
        assertThat(result.error).isEqualTo(
            englishError(
                message = "We couldn’t download an image from its link (error 499). Make sure the link works and is public, then upload " +
                    "again.",
                key = BAD_RESPONSE_KEY,
            ),
        )

        // Pass HEAD request but fail GET request with unknown reason (no reason for code 499 since it's not valid)
        okHttpClientConfiguration.returnResponseForUrl(failedUrl, invalidImage, 200, "image/jpeg", method = "HEAD")
        okHttpClientConfiguration.returnResponseForUrl(failedUrl, invalidImage, 499, "image/jpeg", method = "GET")

        result = bulkImportImageDownloader.downloadImage(failedUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = failedUrl.toHttpUrl()))
        } as ImageDownloadResult.Error
        assertThat(result.error).isEqualTo(
            englishError(
                message = "We couldn’t download an image from its link (error 499). Make sure the link works and is public, then upload " +
                    "again.",
                key = BAD_RESPONSE_KEY,
            ),
        )
    }

    @Test
    fun `Valid images with invalid mediaTypes are accepted because image hosters won't guarantee correct type`() {
        val validUrl = "https://valid.com/not_supported"
        val validImage = "GIF12345678"

        // Fail HEAD request image validation
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = validUrl,
            responseBody = validImage,
            code = 200,
            mediaType = "application/json",
            method = "HEAD",
        )
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = validUrl,
            responseBody = validImage,
            code = 200,
            mediaType = "application/json",
            method = "GET",
        )

        // Response should be successfully validated
        val response = bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }
        assertThat(response).isInstanceOf<ImageDownloadResult.Success>()
    }

    @Test
    fun `Empty image formats in HEAD are accepted`() {
        val validUrl = "https://cdn.faire.com/fastly/img.jpg"
        val validImage = "GIF12345678"

        // Set empty media type
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = validUrl,
            responseBody = validImage,
            code = 200,
            mediaType = "",
            method = "HEAD",
        )
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = validUrl,
            responseBody = validImage,
            code = 200,
            mediaType = "image/png",
            method = "GET",
        )

        // Response should be successfully validated
        val response = bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }
        assertThat(response).isInstanceOf<ImageDownloadResult.Success>()
    }

    @Test
    fun `Empty image formats in GET are accepted`() {
        val validUrl = "https://cdn.faire.com/fastly/img.jpg"
        val validImage = "GIF12345678"

        // Set empty media type
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = validUrl,
            responseBody = validImage,
            code = 200,
            mediaType = "image/png",
            method = "HEAD",
        )
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = validUrl,
            responseBody = validImage,
            code = 200,
            mediaType = "",
            method = "GET",
        )

        // Response should be successfully validated
        val response = bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }
        assertThat(response).isInstanceOf<ImageDownloadResult.Success>()
    }

    @Test
    fun `Empty image formats in both HEAD, GET are accepted`() {
        val validUrl = "https://cdn.faire.com/fastly/img.jpg"
        val validImage = "GIF12345678"

        // Set empty media type
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = validUrl,
            responseBody = validImage,
            code = 200,
            mediaType = "",
            method = "HEAD",
        )
        okHttpClientConfiguration.returnResponseForUrl(
            matcher = validUrl,
            responseBody = validImage,
            code = 200,
            mediaType = "",
            method = "GET",
        )

        // Response should be successfully validated
        val response = bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }
        assertThat(response).isInstanceOf<ImageDownloadResult.Success>()
    }

    @Test
    fun `does not follow a redirect response that OkHttp leaves unfollowed`() {
        val validUrl = "https://cdn.faire.com/fastly/redirect"
        val redirectUrl1 = "https://cdn.faire.com/fastly/redirect1"
        val redirectUrl2 = "https://cdn.faire.com/fastly/redirect2"
        val validImage = "GIF12345678"
        okHttpClientConfiguration.returnResponseForUrl(
            validUrl,
            "",
            302,
            responseHeaders = mapOf("Location" to redirectUrl1),
        )
        okHttpClientConfiguration.returnResponseForUrl(
            redirectUrl1,
            "",
            302,
            responseHeaders = mapOf("Location" to redirectUrl2),
        )
        okHttpClientConfiguration.returnResponseForUrl(redirectUrl2, validImage, 200, "image/jpeg")

        val result = bulkImportImageDownloader.downloadImage(validUrl, ImageDownloadLimits.DEFAULT) {
            ImageDownloadResult.Success(ImageData(url = validUrl.toHttpUrl()))
        }
        assertThat((result as ImageDownloadResult.Error).error.key).isEqualTo(FAILED_TO_FETCH_IMAGE_KEY)
        assertThat(okHttpClientConfiguration.requests.map { it.url.toString() }).containsExactly(validUrl)
    }

    @Test
    fun `english and localized errors`() {
        val notAUrl = "not/a/url"
        val invalidImage = "<html></html>"
        okHttpClientConfiguration.returnResponseForUrl(notAUrl, invalidImage, 404, "text/html")

        actionScope.create(LocaleKey.FRENCH.seedMap()).inScope {
            val result = bulkImportImageDownloader.downloadImage(notAUrl, ImageDownloadLimits.DEFAULT) {
                ImageDownloadResult.Success(ImageData(url = notAUrl.toHttpUrl()))
            } as ImageDownloadResult.Error
            assertThat(result.error.englishMessage).isEqualTo(
                "An image link isn’t a valid web address. Check it for typos or spaces, and make sure it starts with http:// or https://.",
            )
            assertThat(result.error.localizedMessage).isEqualTo(
                stringTranslator.get(LocaleKey.FRENCH, "xlsx_bulk_uploader.error.invalid_url"),
            )
        }
    }
}

private fun englishError(message: String, key: String? = null): BulkImportError {
    return BulkImportError(
        englishMessage = message,
        localizedMessage = message,
        key = key,
        code = key?.let { BulkImportIssueCodeInfo.codeForKey(it) },
    )
}

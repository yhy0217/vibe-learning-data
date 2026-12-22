package com.faire.catalogs.bulk_products

import com.faire.api.isInstanceOf
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.BulkImportImageDownloader
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator
import com.faire.catalogs.bulk_products.service.BulkProductImageValidator.ImageValidationResult
import com.faire.catalogs.bulk_products.service.ImageDownloadLimits
import com.faire.catalogs.bulk_products.service.ImageDownloadResult
import com.faire.catalogs.bulk_products.service.key
import com.faire.core.http.SsrfBlockedHostException
import com.faire.core.localization.SeededLocaleKeyModule
import com.faire.core.localization.TestStringTranslatorModule
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.misk.inject.KAbstractModule
import com.faire.localization.StringTranslator
import com.faire.okhttp.FakeOkHttpClientConfiguration
import com.faire.okhttp.FakeOkHttpClientModule
import com.faire.persistence.FakeMysqlModule
import com.faire.proto.data.BulkProductImportIssue.Code.IMAGE_FETCH_FAILED
import com.faire.resilience.Resilience
import com.faire.settings.TestSettingsMementoModule
import com.faire.test.FaireTestRule
import com.google.common.net.HttpHeaders
import jakarta.inject.Inject
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.catchThrowable
import org.junit.Rule
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.SocketTimeoutException

private const val DRIVE_FILE_URL = "https://drive.google.com/file/d/abc123/view?usp=sharing"
private const val DRIVE_DOWNLOAD_URL = "https://drive.google.com/uc?export=download&id=abc123"
private const val DRIVE_FOLDER_URL = "https://drive.google.com/drive/folders/xyz789"
private const val DRIVE_ACCOUNT_URL = "https://drive.google.com/drive/my-drive"
private const val DRIVE_CONTENT_HOP_URL = "https://drive.usercontent.google.com/download?id=abc123"
private const val DOCS_UC_URL = "https://docs.google.com/uc?export=download&id=abc123"
private const val DRIVE_THUMBNAIL_URL = "https://drive.google.com/thumbnail?id=abc123&sz=w1000"
private const val DROPBOX_SHARE_URL = "https://www.dropbox.com/s/abc/hero.jpg"
private const val DROPBOX_SHARE_DIRECT_URL = "https://www.dropbox.com/s/abc/hero.jpg?dl=1"
private const val DROPBOX_SCL_URL = "https://www.dropbox.com/scl/fi/abc/hero.jpg?rlkey=key1&dl=0"
private const val DROPBOX_SCL_DIRECT_URL = "https://www.dropbox.com/scl/fi/abc/hero.jpg?rlkey=key1&dl=1"
private const val DROPBOX_FOLDER_URL = "https://www.dropbox.com/scl/fo/abc/def?rlkey=key1"
private const val CDN_URL = "https://cdn.example.com/image.gif"
private const val PROXY_URL = "https://wsrv.nl/?url=https%3A%2F%2Fcdn.example.com%2Fimage.gif"
private const val WETRANSFER_URL = "https://we.tl/t-example"
private const val BOX_DIRECT_URL = "https://app.box.com/shared/static/example.gif"
private const val FOLDER_KEY = "xlsx_bulk_uploader.error.image_url_folder"
private const val UNREADABLE_KEY = "xlsx_bulk_uploader.error.image_url_share_link_unreadable"
private const val UNSERVABLE_HOST_KEY = "xlsx_bulk_uploader.error.image_url_unservable_host"
private const val UNSUPPORTED_TYPE_KEY = "xlsx_bulk_uploader.error.unsupported_image_type"
private const val TOO_LARGE_KEY = "xlsx_bulk_uploader.error.image_size_too_large"
private const val BAD_RESPONSE_KEY = "xlsx_bulk_uploader.error.image_url_bad_response"
private const val PROXY_FALLBACK_BAD_RESPONSE_KEY = "xlsx_bulk_uploader.error.image_url_proxy_fallback_bad_response"
private const val HTML_PAGE = "<!DOCTYPE html><html><head><title>Google Drive</title></head><body></body></html>"
private const val MAX_IMAGE_SIZE_MB = 10
private const val TOO_MANY_REQUESTS = 429

private val SMALL_GIF = "GIF89a".toByteArray() + byteArrayOf(1, 0, 1, 0) + ByteArray(54)
private val DIRECT_DRIVE_URLS = listOf(DOCS_UC_URL, DRIVE_CONTENT_HOP_URL, DRIVE_THUMBNAIL_URL)

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class BulkImportImageDownloaderShareLinkTest {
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
    private lateinit var bulkProductImageValidator: BulkProductImageValidator

    @Inject
    private lateinit var stringTranslator: StringTranslator

    @Test
    fun `requests a drive file link as written when share links are not rewritten`() {
        assertRequestedAsWritten(DRIVE_FILE_URL)
    }

    @Test
    fun `requests a dropbox s link as written when share links are not rewritten`() {
        assertRequestedAsWritten(DROPBOX_SHARE_URL)
    }

    @Test
    fun `requests a dropbox scl link as written when share links are not rewritten`() {
        assertRequestedAsWritten(DROPBOX_SCL_URL)
    }

    @Test
    fun `requests the drive download url for a drive file link`() {
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)

        assertThat(download(DRIVE_FILE_URL)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactly(DRIVE_DOWNLOAD_URL, DRIVE_DOWNLOAD_URL)
    }

    @Test
    fun `requests a drive file link from its trimmed cell value`() {
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)

        assertThat(download("  $DRIVE_FILE_URL ")).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactly(DRIVE_DOWNLOAD_URL, DRIVE_DOWNLOAD_URL)
    }

    @Test
    fun `requests dropbox share links with dl=1 and keeps their rlkey`() {
        okHttpClientConfiguration.returnResponseForUrl("https://www.dropbox.com/", SMALL_GIF, HttpURLConnection.HTTP_OK)

        assertThat(download(DROPBOX_SHARE_URL)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(download(DROPBOX_SCL_URL)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)

        assertThat(requestedUrls()).containsExactly(
            DROPBOX_SHARE_DIRECT_URL,
            DROPBOX_SHARE_DIRECT_URL,
            DROPBOX_SCL_DIRECT_URL,
            DROPBOX_SCL_DIRECT_URL,
        )
    }

    @Test
    fun `fails a drive folder link with the folder message and no request when share links are rewritten`() {
        assertFailsWithoutRequest(DRIVE_FOLDER_URL, rewriteShareLinks = true, errorKey = FOLDER_KEY)
    }

    @Test
    fun `fails a drive folder link with the folder message and no request when share links are not rewritten`() {
        assertFailsWithoutRequest(DRIVE_FOLDER_URL, rewriteShareLinks = false, errorKey = FOLDER_KEY)
    }

    @Test
    fun `fails a dropbox folder link with the folder message and no request when share links are rewritten`() {
        assertFailsWithoutRequest(DROPBOX_FOLDER_URL, rewriteShareLinks = true, errorKey = FOLDER_KEY)
    }

    @Test
    fun `fails a dropbox folder link with the folder message and no request when share links are not rewritten`() {
        assertFailsWithoutRequest(DROPBOX_FOLDER_URL, rewriteShareLinks = false, errorKey = FOLDER_KEY)
    }

    @Test
    fun `fails a drive account page with the unreadable link message and no request when share links are rewritten`() {
        assertFailsWithoutRequest(DRIVE_ACCOUNT_URL, rewriteShareLinks = true, errorKey = UNREADABLE_KEY)
    }

    @Test
    fun `fails a drive account page with the unreadable link message and no request when share links are not rewritten`() {
        assertFailsWithoutRequest(DRIVE_ACCOUNT_URL, rewriteShareLinks = false, errorKey = UNREADABLE_KEY)
    }

    @Test
    fun `requests and fails a url that is not a share link as before when share links are rewritten`() {
        assertNotShareLinksUnchanged(rewriteShareLinks = true)
    }

    @Test
    fun `requests and fails a url that is not a share link as before when share links are not rewritten`() {
        assertNotShareLinksUnchanged(rewriteShareLinks = false)
    }

    @Test
    fun `fails a known share page with a host specific message without sending a request in treatment`() {
        okHttpClientConfiguration.returnResponseForUrl(WETRANSFER_URL, HTML_PAGE, HttpURLConnection.HTTP_OK)

        val failure = downloadFailure("  $WETRANSFER_URL ", rewriteShareLinks = true)

        with(failure) {
            assertThat(reason).isEqualTo(BulkImageFailureReason.INVALID_URL)
            assertThat(httpStatus).isNull()
        }
        with(failure.error) {
            assertThat(key).isEqualTo(UNSERVABLE_HOST_KEY)
            assertThat(code).isEqualTo(IMAGE_FETCH_FAILED)
            assertThat(englishMessage)
                .startsWith("We can’t read an image from this WeTransfer link.")
                .endsWith("Download the image and upload the file, or paste a direct link to the image.")
        }
        assertThat(requestedUrls()).isEmpty()
    }

    @Test
    fun `requests a known share page as written and keeps the generic failure in control`() {
        okHttpClientConfiguration.returnResponseForUrl(WETRANSFER_URL, HTML_PAGE, HttpURLConnection.HTTP_OK)

        val failure = downloadFailure(WETRANSFER_URL, rewriteShareLinks = false)

        with(failure) {
            assertThat(error.key).isEqualTo(UNSUPPORTED_TYPE_KEY)
            assertThat(reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
        }
        assertThat(requestedUrls()).containsExactly(WETRANSFER_URL, WETRANSFER_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD", "GET")
    }

    @Test
    fun `downloads a direct box image as written in treatment`() {
        okHttpClientConfiguration.returnResponseForUrl(BOX_DIRECT_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)

        assertThat(download(BOX_DIRECT_URL, rewriteShareLinks = true)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactly(BOX_DIRECT_URL, BOX_DIRECT_URL)
    }

    @Test
    fun `requests a pasted drive download link as written`() {
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)

        assertThat(download(DRIVE_DOWNLOAD_URL)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactly(DRIVE_DOWNLOAD_URL, DRIVE_DOWNLOAD_URL)
    }

    @Test
    fun `does not follow a redirect left over from a rewritten drive link`() {
        okHttpClientConfiguration.returnResponseForUrl(
            DRIVE_DOWNLOAD_URL,
            "",
            HttpURLConnection.HTTP_SEE_OTHER,
            responseHeaders = mapOf(HttpHeaders.LOCATION to DRIVE_CONTENT_HOP_URL),
        )

        assertThat(downloadFailure(DRIVE_FILE_URL).reason).isEqualTo(BulkImageFailureReason.HTTP_3XX)
        assertThat(requestedUrls()).containsExactly(DRIVE_DOWNLOAD_URL)
    }

    @Test
    fun `fails a drive preview page that downloads as html with the unreadable link message`() {
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_FILE_URL, HTML_PAGE, HttpURLConnection.HTTP_OK)

        val failure = downloadFailure(DRIVE_FILE_URL, rewriteShareLinks = false)

        assertThat(failure.error).isEqualTo(stringTranslator.getError(UNREADABLE_KEY))
        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
        assertThat(failure.httpStatus).isNull()
    }

    @Test
    fun `fails a rewritten drive link that downloads as html with the unreadable link message`() {
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, HTML_PAGE, HttpURLConnection.HTTP_OK)

        val failure = downloadFailure(DRIVE_FILE_URL)

        assertThat(failure.error).isEqualTo(stringTranslator.getError(UNREADABLE_KEY))
        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
    }

    @Test
    fun `fails a share link answering 401 with the unreadable link message and keeps its status`() {
        assertUnreadableShareLinkStatus(HttpURLConnection.HTTP_UNAUTHORIZED, rewriteShareLinks = true)
    }

    @Test
    fun `fails a rewritten share link answering 403 with the unreadable link message and keeps its status`() {
        assertUnreadableShareLinkStatus(HttpURLConnection.HTTP_FORBIDDEN, rewriteShareLinks = true)
    }

    @Test
    fun `fails a share link answering 403 as written with the unreadable link message and keeps its status`() {
        assertUnreadableShareLinkStatus(HttpURLConnection.HTTP_FORBIDDEN, rewriteShareLinks = false)
    }

    @Test
    fun `fails a share link answering 404 with the unreadable link message and keeps its status`() {
        assertUnreadableShareLinkStatus(HttpURLConnection.HTTP_NOT_FOUND, rewriteShareLinks = true)
    }

    @Test
    fun `keeps the bad response message for a share link answering 408`() {
        assertShareLinkKeepsBadResponseMessage(HttpURLConnection.HTTP_CLIENT_TIMEOUT)
    }

    @Test
    fun `keeps the bad response message for a share link answering 429`() {
        assertShareLinkKeepsBadResponseMessage(TOO_MANY_REQUESTS)
    }

    @Test
    fun `keeps the bad response message for a share link with a 5xx response`() {
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, "", HttpURLConnection.HTTP_INTERNAL_ERROR)

        val failure = downloadFailure(DRIVE_FILE_URL)

        assertThat(failure.error).isEqualTo(
            stringTranslator.getError(BAD_RESPONSE_KEY, mapOf("status" to "500 Internal Server Error")),
        )
        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_5XX)
        assertThat(failure.httpStatus).isEqualTo(HttpURLConnection.HTTP_INTERNAL_ERROR)
    }

    @Test
    fun `keeps the too large message for a share link whose image is over the size limit`() {
        val oversizedGif = SMALL_GIF.copyOf(ImageDownloadLimits.DEFAULT.maxSizeInBytes + 1)
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, oversizedGif, HttpURLConnection.HTTP_OK)

        val failure = downloadFailure(DRIVE_FILE_URL)

        assertThat(failure.error).isEqualTo(stringTranslator.getError(TOO_LARGE_KEY, MAX_IMAGE_SIZE_MB))
        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.TOO_LARGE_BYTES)
    }

    @Test
    fun `surfaces a timeout on a rewritten drive link without retrying it`() {
        okHttpClientConfiguration.throwException(SocketTimeoutException(), DRIVE_DOWNLOAD_URL)

        val failure = catchThrowable { download(DRIVE_FILE_URL, retryTransientFailures = true) }

        assertThat(failure).isInstanceOf<InterruptedIOException>()
        assertThat(requestedUrls()).containsExactly(DRIVE_DOWNLOAD_URL)
    }

    @Test
    fun `requests direct drive links as written when share links are rewritten`() {
        for (url in DIRECT_DRIVE_URLS) {
            okHttpClientConfiguration.returnResponseForUrl(url, SMALL_GIF, HttpURLConnection.HTTP_OK)
        }

        assertThat(DIRECT_DRIVE_URLS.map { download(it) }).containsOnly(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactlyElementsOf(DIRECT_DRIVE_URLS.flatMap { listOf(it, it) })
    }

    @Test
    fun `fails direct drive links and download as html with the unreadable link message when share links are rewritten`() {
        val failures = directDriveLinkFailures(HTML_PAGE, HttpURLConnection.HTTP_OK, rewriteShareLinks = true)

        assertThat(failures).allSatisfy { failure ->
            assertThat(failure.error).isEqualTo(stringTranslator.getError(UNREADABLE_KEY))
            assertThat(failure.reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
            assertThat(failure.httpStatus).isNull()
        }
        assertThat(requestedUrls()).containsExactlyElementsOf(DIRECT_DRIVE_URLS.flatMap { listOf(it, it) })
    }

    @Test
    fun `keeps the unsupported type message for direct drive links when share links are not rewritten`() {
        val failures = directDriveLinkFailures(HTML_PAGE, HttpURLConnection.HTTP_OK, rewriteShareLinks = false)

        assertThat(failures).allSatisfy { failure ->
            assertThat(failure.error).isEqualTo(stringTranslator.getError(UNSUPPORTED_TYPE_KEY))
            assertThat(failure.reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
        }
    }

    @Test
    fun `fails direct drive links answering 401 with the unreadable link message when share links are rewritten`() {
        assertDirectDriveLinksUnreadableStatus(HttpURLConnection.HTTP_UNAUTHORIZED)
    }

    @Test
    fun `fails direct drive links answering 403 with the unreadable link message when share links are rewritten`() {
        assertDirectDriveLinksUnreadableStatus(HttpURLConnection.HTTP_FORBIDDEN)
    }

    @Test
    fun `fails direct drive links answering 404 with the unreadable link message when share links are rewritten`() {
        assertDirectDriveLinksUnreadableStatus(HttpURLConnection.HTTP_NOT_FOUND)
    }

    @Test
    fun `keeps the bad response message for direct drive links answering 401, 403 or 404 when share links are not rewritten`() {
        listOf(HttpURLConnection.HTTP_UNAUTHORIZED, HttpURLConnection.HTTP_FORBIDDEN, HttpURLConnection.HTTP_NOT_FOUND).forEach { status ->
            assertThat(directDriveLinkFailures("", status, rewriteShareLinks = false)).allSatisfy { failure ->
                assertThat(failure.error.key).isEqualTo(BAD_RESPONSE_KEY)
                assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_4XX)
                assertThat(failure.httpStatus).isEqualTo(status)
            }
        }
    }

    @Test
    fun `keeps the bad response message for direct drive links answering 429 when share links are rewritten`() {
        assertThat(directDriveLinkFailures("", TOO_MANY_REQUESTS, rewriteShareLinks = true)).allSatisfy { failure ->
            assertThat(failure.error.key).isEqualTo(BAD_RESPONSE_KEY)
            assertThat(failure.httpStatus).isEqualTo(TOO_MANY_REQUESTS)
        }
    }

    @Test
    fun `downloads the decoded inner URL after a failed proxy HEAD in treatment`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_NOT_FOUND)
        okHttpClientConfiguration.returnResponseForUrl(CDN_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)

        assertThat(download(PROXY_URL)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactly(PROXY_URL, CDN_URL, CDN_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD", "HEAD", "GET")
    }

    @Test
    fun `tries the inner URL after a failed proxy GET and reports its host and HTTP status without a retry`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_FORBIDDEN, method = "HEAD")
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_NOT_FOUND, method = "GET")
        okHttpClientConfiguration.returnResponseForUrl(CDN_URL, "", HttpURLConnection.HTTP_UNAVAILABLE)

        val failure = download(
            PROXY_URL,
            retryTransientFailures = true,
            tryGetWhenHeadRejected = true,
        ) as ImageDownloadResult.Error

        with(failure) {
            assertThat(error.key).isEqualTo(PROXY_FALLBACK_BAD_RESPONSE_KEY)
            assertThat(error.englishMessage).contains("cdn.example.com (error 503 Service Unavailable)")
            assertThat(error.code).isEqualTo(IMAGE_FETCH_FAILED)
            assertThat(reason).isEqualTo(BulkImageFailureReason.HTTP_5XX)
            assertThat(httpStatus).isEqualTo(HttpURLConnection.HTTP_UNAVAILABLE)
        }
        assertThat(requestedUrls()).containsExactly(PROXY_URL, PROXY_URL, CDN_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD", "GET", "HEAD")
    }

    @Test
    fun `keeps the proxy HTTP failure when the inner HEAD throws an IO exception`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_NOT_FOUND)
        okHttpClientConfiguration.throwException(SsrfBlockedHostException("cdn.example.com"), CDN_URL)

        assertOriginalProxyFailure(downloadFailure(PROXY_URL))
        assertThat(requestedUrls()).containsExactly(PROXY_URL, CDN_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD", "HEAD")
    }

    @Test
    fun `keeps the proxy HTTP failure when the inner download exceeds the redirect limit`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_NOT_FOUND)
        okHttpClientConfiguration.throwException(
            exception = ProtocolException("Too many follow-up requests: 21"),
            matcher = CDN_URL,
        )

        assertOriginalProxyFailure(downloadFailure(PROXY_URL))
        assertThat(requestedUrls()).containsExactly(PROXY_URL, CDN_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD", "HEAD")
    }

    @Test
    fun `keeps the proxy HTTP failure when the inner GET times out`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_NOT_FOUND)
        okHttpClientConfiguration.returnResponseForUrl(CDN_URL, "", HttpURLConnection.HTTP_OK, method = "HEAD")
        okHttpClientConfiguration.throwException(SocketTimeoutException(), CDN_URL, method = "GET")

        assertOriginalProxyFailure(downloadFailure(PROXY_URL))
        assertThat(requestedUrls()).containsExactly(PROXY_URL, CDN_URL, CDN_URL)
        assertThat(okHttpClientConfiguration.requests.map { it.method }).containsExactly("HEAD", "HEAD", "GET")
    }

    @Test
    fun `does not replace an image processing exception with the proxy HTTP failure`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_NOT_FOUND)
        okHttpClientConfiguration.returnResponseForUrl(CDN_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)
        val processingException = IOException("Could not save image")

        val failure = catchThrowable {
            bulkImportImageDownloader.downloadImage(
                url = PROXY_URL,
                limits = ImageDownloadLimits.DEFAULT,
                rewriteShareLinks = true,
            ) { throw processingException }
        }

        assertThat(failure).isSameAs(processingException)
        assertThat(requestedUrls()).containsExactly(PROXY_URL, CDN_URL, CDN_URL)
    }

    @Test
    fun `keeps the proxy HTTP failure in control`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_NOT_FOUND)

        val failure = downloadFailure(PROXY_URL, rewriteShareLinks = false)

        assertOriginalProxyFailure(failure)
        assertThat(requestedUrls()).containsExactly(PROXY_URL)
    }

    private fun assertOriginalProxyFailure(failure: ImageDownloadResult.Error) {
        with(failure) {
            assertThat(error).isEqualTo(stringTranslator.getError(BAD_RESPONSE_KEY, mapOf("status" to "404 Not Found")))
            assertThat(reason).isEqualTo(BulkImageFailureReason.HTTP_4XX)
            assertThat(httpStatus).isEqualTo(HttpURLConnection.HTTP_NOT_FOUND)
        }
    }

    @Test
    fun `keeps the original error for a proxy redirect with no location`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, "", HttpURLConnection.HTTP_MOVED_TEMP)
        okHttpClientConfiguration.returnResponseForUrl(CDN_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)

        with(downloadFailure(PROXY_URL)) {
            assertThat(error.key).isEqualTo("xlsx_bulk_uploader.error.failed_to_fetch_image")
            assertThat(reason).isEqualTo(BulkImageFailureReason.HTTP_3XX)
            assertThat(httpStatus).isEqualTo(HttpURLConnection.HTTP_MOVED_TEMP)
        }
        assertThat(requestedUrls()).containsExactly(PROXY_URL)
    }

    @Test
    fun `does not try the inner URL when the proxy serves a valid image`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)

        assertThat(download(PROXY_URL)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactly(PROXY_URL, PROXY_URL)
    }

    @Test
    fun `does not try the inner URL for an unsupported image type`() {
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, HTML_PAGE, HttpURLConnection.HTTP_OK)

        assertThat(downloadFailure(PROXY_URL).reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
        assertThat(requestedUrls()).containsExactly(PROXY_URL, PROXY_URL)
    }

    @Test
    fun `does not try the inner URL for an oversized proxy image`() {
        val oversizedGif = SMALL_GIF.copyOf(ImageDownloadLimits.DEFAULT.maxSizeInBytes + 1)
        okHttpClientConfiguration.returnResponseForUrl(PROXY_URL, oversizedGif, HttpURLConnection.HTTP_OK)

        assertThat(downloadFailure(PROXY_URL).reason).isEqualTo(BulkImageFailureReason.TOO_LARGE_BYTES)
        assertThat(requestedUrls()).containsExactly(PROXY_URL, PROXY_URL)
    }

    @Test
    fun `does not unwrap another proxy when the inner URL fails`() {
        val innerProxyUrl = "https://images.weserv.nl/?url=$CDN_URL"
        val outerProxyUrl = "https://wsrv.nl/?url=$innerProxyUrl"
        okHttpClientConfiguration.returnResponseForUrl(outerProxyUrl, "", HttpURLConnection.HTTP_NOT_FOUND)
        okHttpClientConfiguration.returnResponseForUrl(innerProxyUrl, "", HttpURLConnection.HTTP_GONE)

        assertThat(downloadFailure(outerProxyUrl).httpStatus).isEqualTo(HttpURLConnection.HTTP_GONE)
        assertThat(requestedUrls()).containsExactly(outerProxyUrl, innerProxyUrl)
    }

    @Test
    fun `rejects a wrapped WeTransfer share page without requesting it`() {
        assertProxySharingPageRejected(WETRANSFER_URL, "WeTransfer")
    }

    @Test
    fun `rejects a wrapped iCloud share page without requesting it`() {
        assertProxySharingPageRejected("https://www.icloud.com/photos/example", "iCloud")
    }

    private fun assertProxySharingPageRejected(innerUrl: String, serviceName: String) {
        val proxyUrl = "https://wsrv.nl/?url=$innerUrl"
        okHttpClientConfiguration.returnResponseForUrl(proxyUrl, "", HttpURLConnection.HTTP_NOT_FOUND)

        val failure = downloadFailure(proxyUrl)

        with(failure) {
            assertThat(error).isEqualTo(stringTranslator.getError(UNSERVABLE_HOST_KEY, mapOf("host" to serviceName)))
            assertThat(reason).isEqualTo(BulkImageFailureReason.INVALID_URL)
            assertThat(httpStatus).isNull()
        }
        assertThat(requestedUrls()).containsExactly(proxyUrl)
    }

    private fun assertRequestedAsWritten(url: String) {
        okHttpClientConfiguration.returnResponseForUrl(url, SMALL_GIF, HttpURLConnection.HTTP_OK)

        assertThat(download(url, rewriteShareLinks = false)).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactly(url, url)
    }

    private fun assertFailsWithoutRequest(url: String, rewriteShareLinks: Boolean, errorKey: String) {
        okHttpClientConfiguration.returnResponse("", HttpURLConnection.HTTP_OK)

        val failure = downloadFailure(url, rewriteShareLinks)

        assertThat(failure.error).isEqualTo(stringTranslator.getError(errorKey))
        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.INVALID_URL)
        assertThat(failure.httpStatus).isNull()
        assertThat(okHttpClientConfiguration.requests).isEmpty()
    }

    private fun assertNotShareLinksUnchanged(rewriteShareLinks: Boolean) {
        okHttpClientConfiguration.returnResponseForUrl(CDN_URL, HTML_PAGE, HttpURLConnection.HTTP_OK)
        okHttpClientConfiguration.returnResponseForUrl(DROPBOX_SHARE_DIRECT_URL, SMALL_GIF, HttpURLConnection.HTTP_OK)

        val failure = downloadFailure(CDN_URL, rewriteShareLinks)
        val directDropbox = download(DROPBOX_SHARE_DIRECT_URL, rewriteShareLinks)

        assertThat(failure.error).isEqualTo(stringTranslator.getError(UNSUPPORTED_TYPE_KEY))
        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.UNSUPPORTED_FORMAT)
        assertThat(directDropbox).isEqualTo(ImageDownloadResult.SuccessWithoutPersist)
        assertThat(requestedUrls()).containsExactly(CDN_URL, CDN_URL, DROPBOX_SHARE_DIRECT_URL, DROPBOX_SHARE_DIRECT_URL)
    }

    private fun assertUnreadableShareLinkStatus(status: Int, rewriteShareLinks: Boolean) {
        okHttpClientConfiguration.returnResponseForUrl("https://www.dropbox.com/", "", status)

        val failure = downloadFailure(DROPBOX_SCL_URL, rewriteShareLinks)

        assertThat(failure.error).isEqualTo(stringTranslator.getError(UNREADABLE_KEY))
        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_4XX)
        assertThat(failure.httpStatus).isEqualTo(status)
    }

    private fun assertShareLinkKeepsBadResponseMessage(status: Int) {
        okHttpClientConfiguration.returnResponseForUrl(DRIVE_DOWNLOAD_URL, "", status)

        val failure = downloadFailure(DRIVE_FILE_URL)

        assertThat(failure.error.key).isEqualTo(BAD_RESPONSE_KEY)
        assertThat(failure.error.englishMessage).contains(status.toString())
        assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_4XX)
        assertThat(failure.httpStatus).isEqualTo(status)
    }

    private fun assertDirectDriveLinksUnreadableStatus(status: Int) {
        assertThat(directDriveLinkFailures("", status, rewriteShareLinks = true)).allSatisfy { failure ->
            assertThat(failure.error).isEqualTo(stringTranslator.getError(UNREADABLE_KEY))
            assertThat(failure.reason).isEqualTo(BulkImageFailureReason.HTTP_4XX)
            assertThat(failure.httpStatus).isEqualTo(status)
        }
    }

    private fun directDriveLinkFailures(body: String, status: Int, rewriteShareLinks: Boolean): List<ImageDownloadResult.Error> {
        for (url in DIRECT_DRIVE_URLS) {
            okHttpClientConfiguration.returnResponseForUrl(url, body, status)
        }
        return DIRECT_DRIVE_URLS.map { downloadFailure(it, rewriteShareLinks) }
    }

    private fun downloadFailure(url: String, rewriteShareLinks: Boolean = true): ImageDownloadResult.Error {
        return download(url, rewriteShareLinks) as ImageDownloadResult.Error
    }

    private fun download(
        url: String,
        rewriteShareLinks: Boolean = true,
        retryTransientFailures: Boolean = false,
        tryGetWhenHeadRejected: Boolean = false,
    ): ImageDownloadResult {
        return bulkImportImageDownloader.downloadImage(
            url = url,
            limits = ImageDownloadLimits.DEFAULT,
            retryTransientFailures = retryTransientFailures,
            tryGetWhenHeadRejected = tryGetWhenHeadRejected,
            rewriteShareLinks = rewriteShareLinks,
            inputStreamProcessor = ::validateImage,
        )
    }

    private fun validateImage(stream: InputStream): ImageDownloadResult {
        val imageBytes = stream.readAllBytes()
        val typeResult = bulkProductImageValidator.validateImageType(ByteArrayInputStream(imageBytes), mentionWebp = false)
        val validationResult = if (typeResult is ImageValidationResult.Success) {
            bulkProductImageValidator.validateImageDimensionsAndSize(
                typeResult.simpleImageInfo,
                imageBytes.size,
                ImageDownloadLimits.DEFAULT.maxSizeInBytes,
            )
        } else {
            typeResult
        }
        return when (validationResult) {
            is ImageValidationResult.Success -> ImageDownloadResult.SuccessWithoutPersist
            is ImageValidationResult.Error -> ImageDownloadResult.Error(validationResult.error, validationResult.reason)
        }
    }

    private fun requestedUrls(): List<String> = okHttpClientConfiguration.requests.map { it.url.toString() }
}

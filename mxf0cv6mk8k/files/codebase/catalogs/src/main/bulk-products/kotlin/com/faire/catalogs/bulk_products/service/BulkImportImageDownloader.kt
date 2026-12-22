package com.faire.catalogs.bulk_products.service

import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT
import com.faire.catalogs.bulk_products.BulkProductsMigratingSharedSetting.DEFAULT_BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT
import com.faire.catalogs.bulk_products.GoogleDriveDirectLinkClassifier
import com.faire.catalogs.bulk_products.ImageProxyUrlUnwrapper
import com.faire.catalogs.bulk_products.RetryAfterRecorder
import com.faire.catalogs.bulk_products.UnservableImageHostClassifier
import com.faire.catalogs.bulk_products.errors.service.getError
import com.faire.catalogs.bulk_products.service.ImageDownloadResult.Error
import com.faire.common.url.ShareLinkNormalizer
import com.faire.common.url.ShareLinkResult
import com.faire.common.url.UnfetchableReason
import com.faire.core.http.BlockPrivateAddresses
import com.faire.core.http.SsrfClientProtection
import com.faire.core.http.findSsrfBlock
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.okhttp.MaxSizeInterceptor
import com.faire.okhttp.StreamSizeException
import com.faire.resilience.Resilience
import com.faire.settings.Settings
import com.google.common.net.HttpHeaders
import com.google.inject.Provider
import io.github.resilience4j.core.IntervalBiFunction
import io.github.resilience4j.core.IntervalFunction
import io.github.resilience4j.retry.RetryConfig
import jakarta.inject.Inject
import jakarta.inject.Singleton
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import org.apache.http.impl.EnglishReasonPhraseCatalog
import java.io.ByteArrayInputStream
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException
import java.net.HttpURLConnection
import java.net.ProtocolException
import java.net.SocketTimeoutException
import java.time.Duration
import java.util.Locale
import java.util.concurrent.TimeUnit

private const val RETRY_NAME = "bulk-import-image-download"
private const val TIMEOUT_RETRY_NAME = "bulk-import-image-download-timeout"
private const val MAX_DOWNLOAD_ATTEMPTS = 3
private const val MAX_TIMEOUT_ATTEMPTS = 2
private const val USER_AGENT = "Faire-ImageFetcher/1.0 (+https://www.faire.com/about)"
private const val FOLDER_LINK_ERROR_KEY = "xlsx_bulk_uploader.error.image_url_folder"
private const val UNREADABLE_SHARE_LINK_ERROR_KEY = "xlsx_bulk_uploader.error.image_url_share_link_unreadable"
private const val UNSERVABLE_HOST_ERROR_KEY = "xlsx_bulk_uploader.error.image_url_unservable_host"
private const val OKHTTP_FOLLOW_UP_LIMIT_MESSAGE_PREFIX = "Too many follow-up requests:"
private val INITIAL_RETRY_INTERVAL = Duration.ofMillis(200)

/**
 * The fixed wait before the one retry of a timed-out download. A timeout usually means a slow host rather than a dead
 * one, so the host gets time to recover before it is asked again.
 */
private val TIMEOUT_RETRY_WAIT = Duration.ofSeconds(10)
private val UNREADABLE_SHARE_LINK_STATUSES = setOf(
    HttpURLConnection.HTTP_UNAUTHORIZED,
    HttpURLConnection.HTTP_FORBIDDEN,
    HttpURLConnection.HTTP_NOT_FOUND,
)

/**
 * The shared client's connect timeout, pinned here so a download's worst-case wait does not change when someone
 * retunes the shared client for other callers.
 */
private val CONNECT_TIMEOUT = Duration.ofSeconds(2)

/**
 * The read timeouts OkHttp honors as a bound: zero means no read timeout at all, and a negative value or one past
 * [Int.MAX_VALUE] milliseconds makes its builder throw.
 */
private val BOUNDED_READ_TIMEOUT_MILLIS = 1L..Int.MAX_VALUE.toLong()

private val HEAD_CODES_CONTINUING_TO_GET = setOf(HttpURLConnection.HTTP_OK, HttpURLConnection.HTTP_BAD_METHOD)
private val HEAD_REJECTION_CODES = setOf(HttpURLConnection.HTTP_BAD_REQUEST, HttpURLConnection.HTTP_FORBIDDEN)

private val logger = Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD)

/**
 * Fetches images from spreadsheet links without letting them reach private IPv4 or IPv6 destinations, even after
 * a redirect. A deliberate connection block returns the standard invalid-URL result even when OkHttp wraps the
 * exception. Ordinary DNS and connection failures still reach the caller so they retain their usual handling.
 * OkHttp follows redirects and owns the 20-hop limit, so address checks stay in effect on every hop.
 */
@Singleton
internal class BulkImportImageDownloader(
    private val okHttpClientProvider: Provider<OkHttpClient>,
    private val stringTranslator: StringTranslator,
    resilience: Resilience,
    private val bulkProductImageValidator: BulkProductImageValidator,
    private val settings: Settings,
    private val retryAfterRecorder: RetryAfterRecorder,
    private val timeoutRetryWait: Duration,
    private val ssrfClientProtection: SsrfClientProtection = BlockPrivateAddresses,
) {
    @Inject
    constructor(
        okHttpClientProvider: Provider<OkHttpClient>,
        stringTranslator: StringTranslator,
        resilience: Resilience,
        bulkProductImageValidator: BulkProductImageValidator,
        settings: Settings,
        retryAfterRecorder: RetryAfterRecorder,
    ) : this(
        okHttpClientProvider,
        stringTranslator,
        resilience,
        bulkProductImageValidator,
        settings,
        retryAfterRecorder,
        TIMEOUT_RETRY_WAIT,
    )

    /**
     * Used when the caller asks to retry transient failures: retries connection errors, 408 and 5xx responses with
     * exponential backoff, and also the first timeout when [ImageDownloadLimits.retryTimeouts] is set, after the fixed
     * [timeoutRetryWait] instead of the backoff. A timeout usually means a slow host rather than a dead one, so the wait
     * gives it time to recover; [timeoutRetry] says what that costs for a dead host. All of them share one budget of
     * [MAX_DOWNLOAD_ATTEMPTS] attempts per download, so mixing timeouts with other failures never adds attempts. Other
     * responses, bodies over the size limit and invalid files are never retried, and only the fetch is retried:
     * validation and upload run once on the final bytes.
     */
    private val retry = resilience.retry(transientFailureRetryConfig())

    /**
     * Used when [ImageDownloadLimits.retryTimeouts] is set and transient failures are not retried: repeats only a
     * download that ended in a [SocketTimeoutException], once, after the fixed [timeoutRetryWait] that gives a slow host
     * time to recover. Any other [InterruptedIOException], such as a thread interrupt, stays unretried. On either path a
     * download retries at most one timeout, so it makes at most [MAX_TIMEOUT_ATTEMPTS] timed-out requests, fewer than
     * the [MAX_DOWNLOAD_ATTEMPTS] of [retry]. Sheets download one URL after another, so a dead host now costs each URL
     * two timed-out requests of up to about 9.5 seconds each plus the 10-second wait, about 25 to 29 seconds instead of
     * the control arm's 9.5 seconds. Resilience keeps one retry per name, so this one runs under [TIMEOUT_RETRY_NAME].
     */
    private val timeoutRetry = resilience.retry(timeoutRetryConfig())

    /**
     * Try to download image specified by url. Yields the image byte stream to inputStreamProcessor if successful.
     *
     * Brands often paste Google Drive and Dropbox share links, which open a preview page rather than the file, so the
     * trimmed url goes through [ShareLinkNormalizer]. When [rewriteShareLinks] is set, a file link is downloaded
     * from the URL that serves the file, but only when that URL differs from the cell's; otherwise url is requested
     * as written. Folder links and Drive account pages can never yield an image, so they fail without any request.
     *
     * A share link to a file looks the same whether or not the file is shared publicly, and whatever its format. So
     * when a file link downloads as something other than a supported image (an HTML page, for example) or answers
     * 401, 403 or 404, the error says the link may point to a file that isn't shared or isn't a supported image,
     * keeping its reason and status. Some Drive links already point at the file, so the normalizer leaves them alone;
     * when [rewriteShareLinks] is set, [GoogleDriveDirectLinkClassifier] recognizes them so their failures get the same
     * message, while the URL requested stays as written.
     *
     * With [rewriteShareLinks] enabled, a final 4xx or 5xx from a recognized image proxy allows one download attempt
     * from the decoded URL. Known sharing pages are rejected before the attempt, and private addresses are blocked.
     * An inner 4xx or 5xx is reported with the inner host. An inner fetch error without an HTTP status or an I/O
     * failure preserves the proxy's error.
     */
    fun downloadImage(
        url: String,
        limits: ImageDownloadLimits,
        retryTransientFailures: Boolean = false,
        tryGetWhenHeadRejected: Boolean = false,
        rewriteShareLinks: Boolean = false,
        inputStreamProcessor: (InputStream) -> ImageDownloadResult,
    ): ImageDownloadResult {
        val trimmedUrl = url.trim()
        if (rewriteShareLinks) {
            val error = unservableHostError(trimmedUrl)
            if (error != null) return error
        }

        return when (val shareLink = ShareLinkNormalizer.normalize(trimmedUrl)) {
            is ShareLinkResult.Unfetchable -> unfetchableShareLinkError(shareLink.reason)
            is ShareLinkResult.DirectDownload -> {
                val requestUrl = if (rewriteShareLinks && shareLink.url != trimmedUrl) shareLink.url else url
                fetch(requestUrl, limits, retryTransientFailures, tryGetWhenHeadRejected, inputStreamProcessor)
                    .withUnreadableShareLinkMessage()
            }
            ShareLinkResult.NotShareLink -> {
                val fetchResult = fetch(url, limits, retryTransientFailures, tryGetWhenHeadRejected, inputStreamProcessor)
                when {
                    !rewriteShareLinks -> fetchResult
                    GoogleDriveDirectLinkClassifier.isDirectFileLink(trimmedUrl) -> fetchResult.withUnreadableShareLinkMessage()
                    else -> tryImageProxyFallback(trimmedUrl, fetchResult, limits, tryGetWhenHeadRejected, inputStreamProcessor)
                }
            }
        }
    }

    private fun tryImageProxyFallback(
        proxyUrl: String,
        proxyResult: ImageDownloadResult,
        limits: ImageDownloadLimits,
        tryGetWhenHeadRejected: Boolean,
        inputStreamProcessor: (InputStream) -> ImageDownloadResult,
    ): ImageDownloadResult {
        if (proxyResult.failedHttpStatus() == null) return proxyResult

        val innerUrl = ImageProxyUrlUnwrapper.unwrap(proxyUrl) ?: return proxyResult
        val innerUrlString = innerUrl.toString()
        val error = unservableHostError(innerUrlString)
        if (error != null) return error

        var imageBytes: ByteArray? = null
        val result = try {
            fetch(
                url = innerUrlString,
                limits = limits.copy(retryTimeouts = false),
                retryTransientFailures = false,
                tryGetWhenHeadRejected = tryGetWhenHeadRejected,
                inputStreamProcessor = { stream ->
                    imageBytes = stream.readAllBytes()
                    ImageDownloadResult.SuccessWithoutPersist
                },
                blockPrivateAddresses = true,
            )
        } catch (e: IOException) {
            if (Thread.currentThread().isInterrupted) throw e
            return proxyResult
        }
        val status = result.failedHttpStatus()
        if (status != null) return badResponseError(status, host = innerUrl.host)
        if (result is Error) return if (result.httpStatus == null) proxyResult else result

        val fetchedBytes = imageBytes ?: return result
        return inputStreamProcessor(ByteArrayInputStream(fetchedBytes))
    }

    private fun unservableHostError(url: String): Error? {
        val hostName = UnservableImageHostClassifier.classify(url) ?: return null
        return Error(
            error = stringTranslator.getError(UNSERVABLE_HOST_ERROR_KEY, mapOf("host" to hostName)),
            reason = BulkImageFailureReason.INVALID_URL,
        )
    }

    private fun fetch(
        url: String,
        limits: ImageDownloadLimits,
        retryTransientFailures: Boolean,
        tryGetWhenHeadRejected: Boolean,
        inputStreamProcessor: (InputStream) -> ImageDownloadResult,
        blockPrivateAddresses: Boolean = false,
    ): ImageDownloadResult {
        return try {
            val client = downloadClient(limits, blockPrivateAddresses)
            if (retryTransientFailures || limits.retryTimeouts) {
                downloadWithRetry(url, client, limits, retryTransientFailures, tryGetWhenHeadRejected, inputStreamProcessor)
            } else {
                download(url, client, tryGetWhenHeadRejected, inputStreamProcessor)
            }
        } catch (e: TransientResponseException) {
            badResponseError(e.code)
        } catch (e: StreamSizeException) {
            val fileSizeError = bulkProductImageValidator.fileSizeError(limits.maxSizeInBytes)
            Error(error = fileSizeError.error, reason = fileSizeError.reason)
        } catch (e: IOException) {
            if (e.findSsrfBlock() == null) throw e
            invalidUrlError()
        }
    }

    private fun invalidUrlError(): Error {
        return Error(
            error = stringTranslator.getError("xlsx_bulk_uploader.error.invalid_url"),
            reason = BulkImageFailureReason.INVALID_URL,
        )
    }

    private fun unfetchableShareLinkError(reason: UnfetchableReason): Error {
        val errorKey = when (reason) {
            UnfetchableReason.FOLDER -> FOLDER_LINK_ERROR_KEY
            UnfetchableReason.ACCOUNT_GATED -> UNREADABLE_SHARE_LINK_ERROR_KEY
        }
        return Error(error = stringTranslator.getError(errorKey), reason = BulkImageFailureReason.INVALID_URL)
    }

    private fun ImageDownloadResult.withUnreadableShareLinkMessage(): ImageDownloadResult {
        if (this !is Error || !isUnreadableShareLink()) return this
        return Error(
            error = stringTranslator.getError(UNREADABLE_SHARE_LINK_ERROR_KEY),
            reason = reason,
            httpStatus = httpStatus,
        )
    }

    private fun Error.isUnreadableShareLink(): Boolean {
        return reason == BulkImageFailureReason.UNSUPPORTED_FORMAT || httpStatus in UNREADABLE_SHARE_LINK_STATUSES
    }

    /**
     * Only the first timeout is marked retryable, so a URL waits [timeoutRetryWait] at most once: the wait gives a host
     * that just timed out, usually slow rather than dead, time to recover before the one retry. The marker carries the
     * wait because Resilience keeps the first config registered under a name, so the config itself must not depend on
     * the instance. An interrupt during the wait ends the download with the timeout and the interrupt flag set.
     */
    private fun downloadWithRetry(
        url: String,
        client: OkHttpClient,
        limits: ImageDownloadLimits,
        retryTransientFailures: Boolean,
        tryGetWhenHeadRejected: Boolean,
        inputStreamProcessor: (InputStream) -> ImageDownloadResult,
    ): ImageDownloadResult {
        var imageBytes: ByteArray? = null
        var timedOut = false
        val (downloadRetry, retryName) = if (retryTransientFailures) retry to RETRY_NAME else timeoutRetry to TIMEOUT_RETRY_NAME
        val fetchResult = try {
            downloadRetry.execute(retryName) {
                imageBytes = null
                try {
                    download(url, client, tryGetWhenHeadRejected) { stream ->
                        imageBytes = stream.readAllBytes()
                        ImageDownloadResult.SuccessWithoutPersist
                    }
                } catch (e: SocketTimeoutException) {
                    if (!limits.retryTimeouts || timedOut) throw e
                    timedOut = true
                    throw RetryableTimeoutException(e, timeoutRetryWait)
                }
            }
        } catch (e: RetryableTimeoutException) {
            throw e.timeout
        }
        val fetchedBytes = imageBytes
        if (fetchResult != ImageDownloadResult.SuccessWithoutPersist || fetchedBytes == null) {
            return fetchResult
        }
        return inputStreamProcessor(ByteArrayInputStream(fetchedBytes))
    }

    private fun download(
        url: String,
        client: OkHttpClient,
        tryGetWhenHeadRejected: Boolean,
        inputStreamProcessor: (InputStream) -> ImageDownloadResult,
    ): ImageDownloadResult {
        val httpUrl = url.toHttpUrlOrNull() ?: return invalidUrlError()

        // Make a HEAD request first
        // however some servers do not respond well to HEAD request therefore we try to do a get request directly if
        // we encounter a protocol exception
        try {
            client.newCall(
                imageRequestBuilder(httpUrl).method("HEAD", null).build(),
            ).execute().use { resp ->
                // OkHttp leaves unfollowable redirects here, for example when Location is missing.
                if (resp.code in REDIRECT_STATUS_CODES) {
                    return Error(
                        error = stringTranslator.getError("xlsx_bulk_uploader.error.failed_to_fetch_image"),
                        reason = BulkImageFailureReason.HTTP_3XX,
                        httpStatus = resp.code,
                    )
                }

                // google drive images don't play nice with HEAD requests so we just continue to GET request
                if (!headResponseContinuesToGet(resp.code, tryGetWhenHeadRejected)) {
                    retryAfterRecorder.recordIfRateLimited(
                        resp.code,
                        resp.headers[HttpHeaders.RETRY_AFTER],
                        ImageHostClassResolver.resolve(url).name,
                    )
                    return badResponse(resp.code)
                }
            }
        } catch (e: ProtocolException) {
            val redirectError = redirectLimitError(e)
            if (redirectError != null) return redirectError

            logger.info(e, "Encountered protocol exception while making HEAD request. Trying GET request directly")
        }

        val response = try {
            client.newCall(imageRequestBuilder(httpUrl).build()).execute()
        } catch (e: ProtocolException) {
            return redirectLimitError(e) ?: throw e
        }
        response.use { resp ->
            if (resp.code != HttpURLConnection.HTTP_OK) {
                retryAfterRecorder.recordIfRateLimited(
                    resp.code,
                    resp.headers[HttpHeaders.RETRY_AFTER],
                    ImageHostClassResolver.resolve(url).name,
                )
                return badResponse(resp.code)
            }

            if (resp.body == null) {
                return Error(
                    error = stringTranslator.getError("xlsx_bulk_uploader.error.failed_to_fetch_image"),
                    reason = BulkImageFailureReason.EMPTY_BODY,
                    httpStatus = resp.code,
                )
            }

            return inputStreamProcessor(resp.body.byteStream())
        }
    }

    private fun redirectLimitError(exception: ProtocolException): Error? {
        if (exception.message?.startsWith(OKHTTP_FOLLOW_UP_LIMIT_MESSAGE_PREFIX) != true) return null

        return Error(
            error = stringTranslator.getError("xlsx_bulk_uploader.error.image_url_too_many_redirects"),
            reason = BulkImageFailureReason.TOO_MANY_REDIRECTS,
        )
    }

    /**
     * Sheets are downloaded one URL after another, so every second a dead host holds a request delays the whole
     * upload. The shared client's read timeout is too generous for that, so each download bounds its own wait. A
     * timeout surfaces as a [SocketTimeoutException], which is repeated once when [ImageDownloadLimits.retryTimeouts] is
     * set and never otherwise. The client derives from the shared one, so it keeps the shared connection pool.
     *
     * The client also stops any image body at [ImageDownloadLimits.maxSizeInBytes], so an oversized or endless
     * response is never pulled into memory whole. The interceptor goes first in the chain so it also bounds a response
     * that a later application interceptor answers without calling the network.
     */
    private fun downloadClient(limits: ImageDownloadLimits, blockPrivateAddresses: Boolean): OkHttpClient {
        val builder = ssrfClientProtection.protect(okHttpClientProvider.get().newBuilder())
            .apply { interceptors().add(0, MaxSizeInterceptor(limits.maxSizeInBytes.toLong())) }
            .connectTimeout(CONNECT_TIMEOUT)
            .readTimeout(readTimeoutMillis(), TimeUnit.MILLISECONDS)
        if (blockPrivateAddresses) BlockPrivateAddresses.protect(builder)
        return builder.build()
    }

    /**
     * The read timeout is a hand-edited rollback setting, so a typo in it must neither lift the bound nor fail every
     * download: a value OkHttp would treat as unbounded or reject falls back to the setting's default.
     */
    private fun readTimeoutMillis(): Long {
        val configuredMillis = settings.get(BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT).millis
        if (configuredMillis in BOUNDED_READ_TIMEOUT_MILLIS) {
            return configuredMillis
        }
        return DEFAULT_BULK_IMPORT_IMAGE_DOWNLOAD_READ_TIMEOUT.millis
    }

    private fun imageRequestBuilder(httpUrl: HttpUrl): Request.Builder {
        return Request.Builder().url(httpUrl).header(HttpHeaders.USER_AGENT, USER_AGENT)
    }

    private fun headResponseContinuesToGet(code: Int, tryGetWhenHeadRejected: Boolean): Boolean {
        return code in HEAD_CODES_CONTINUING_TO_GET || (tryGetWhenHeadRejected && code in HEAD_REJECTION_CODES)
    }

    private fun badResponse(code: Int): ImageDownloadResult {
        if (code == HttpURLConnection.HTTP_CLIENT_TIMEOUT || code >= HttpURLConnection.HTTP_INTERNAL_ERROR) {
            throw TransientResponseException(code)
        }
        return badResponseError(code)
    }

    private fun badResponseError(code: Int, host: String? = null): Error {
        require(code != HttpURLConnection.HTTP_OK) { "Message code was HTTP_OK [$code]" }
        val reason = EnglishReasonPhraseCatalog.INSTANCE.getReason(code, Locale.ENGLISH)
        val status = listOfNotNull(code, reason).joinToString(" ")
        val error = if (host == null) {
            stringTranslator.getError("xlsx_bulk_uploader.error.image_url_bad_response", mapOf("status" to status))
        } else {
            stringTranslator.getError(
                "xlsx_bulk_uploader.error.image_url_proxy_fallback_bad_response",
                mapOf("host" to host, "status" to status),
            )
        }
        return Error(
            error = error,
            reason = ImageDownloadFailureReasonResolver.forStatus(code),
            httpStatus = code,
        )
    }

    companion object {
        val REDIRECT_STATUS_CODES = setOf(
            HttpURLConnection.HTTP_MULT_CHOICE,
            HttpURLConnection.HTTP_MOVED_PERM,
            HttpURLConnection.HTTP_MOVED_TEMP,
            HttpURLConnection.HTTP_SEE_OTHER,
        )
    }
}

private fun ImageDownloadResult.failedHttpStatus(): Int? {
    return (this as? Error)?.httpStatus?.takeIf { it >= HttpURLConnection.HTTP_BAD_REQUEST }
}

private fun transientFailureRetryConfig(): RetryConfig {
    return downloadRetryConfig(MAX_DOWNLOAD_ATTEMPTS) { it is RetryableTimeoutException || isRetryableTransientFailure(it) }
}

private fun timeoutRetryConfig(): RetryConfig {
    return downloadRetryConfig(MAX_TIMEOUT_ATTEMPTS) { it is RetryableTimeoutException }
}

private fun downloadRetryConfig(maxAttempts: Int, isRetryable: (Throwable) -> Boolean): RetryConfig {
    return RetryConfig.custom<Any>()
        .maxAttempts(maxAttempts)
        .intervalBiFunction(
            IntervalBiFunction<Any> { attempt, outcome ->
                ImageDownloadRetryIntervalResolver.intervalMillis(attempt, outcome?.takeIf { it.isLeft }?.left)
            },
        )
        .retryOnException { isRetryable(it) }
        .build()
}

internal object ImageDownloadRetryIntervalResolver {
    private val transientFailureBackoff = IntervalFunction.ofExponentialRandomBackoff(INITIAL_RETRY_INTERVAL)

    fun intervalMillis(attempt: Int, failure: Throwable?): Long {
        return if (failure is RetryableTimeoutException) failure.wait.toMillis() else transientFailureBackoff.apply(attempt)
    }
}

private fun isRetryableTransientFailure(throwable: Throwable): Boolean {
    return when (throwable) {
        is TransientResponseException -> true
        is InterruptedIOException, is StreamSizeException -> false
        else -> throwable is IOException && throwable.findSsrfBlock() == null
    }
}

internal class TransientResponseException(val code: Int) : Exception("Transient image download response $code")

internal class RetryableTimeoutException(
    val timeout: SocketTimeoutException,
    val wait: Duration = TIMEOUT_RETRY_WAIT,
) : Exception(timeout)

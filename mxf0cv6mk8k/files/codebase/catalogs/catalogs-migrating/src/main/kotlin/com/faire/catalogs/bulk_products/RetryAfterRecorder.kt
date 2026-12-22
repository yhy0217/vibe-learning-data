package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.metrics.BulkImageRetryAfterMetric
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.Logger
import com.faire.core.logging.SlowLogger
import com.faire.core.logging.proto.ProductArea
import jakarta.inject.Inject
import jakarta.inject.Singleton
import java.net.HttpURLConnection

private const val LOG_KEY = "bulk-image-download-rate-limit-response"
private const val MAX_LOGGED_HEADER_LENGTH = 64
private val RATE_LIMIT_STATUSES = setOf(429, HttpURLConnection.HTTP_UNAVAILABLE)

private val slowLogger = SlowLogger(Logger.getLogger(ProductArea.BULK_PRODUCT_UPLOAD))

/**
 * Records the `Retry-After` header of 429 and 503 answers to both bulk uploaders' image downloads, to learn whether
 * hosts send it and what they ask for before anyone builds retries that honor it. It only observes, once per attempt.
 * [BulkImageRetryAfterMetric] is the statistic; the log line is a sample of raw values, throttled to one per minute per
 * JVM per key, with the host class but never the URL or host.
 */
@Singleton
class RetryAfterRecorder @Inject internal constructor(private val retryAfterHeaderParser: RetryAfterHeaderParser) {
    fun recordIfRateLimited(status: Int, header: String?, hostClass: String) {
        if (status !in RATE_LIMIT_STATUSES) return

        val retryAfter = retryAfterHeaderParser.parse(header)
        BulkImageRetryAfterMetric.increment(
            BulkImageRetryAfterMetric.Labels.STATUS withValue status,
            BulkImageRetryAfterMetric.Labels.HOST_CLASS withValue hostClass,
            BulkImageRetryAfterMetric.Labels.FORM withValue retryAfter.form,
            BulkImageRetryAfterMetric.Labels.WAIT_BUCKET withValue retryAfter.waitBucket,
        )
        slowLogger.info(LOG_KEY, { "Image download was answered with 429 or 503" }) {
            CustomLogDetails.metadata(
                buildMap {
                    put("http-status", status)
                    put("host-class", hostClass)
                    put("retry-after-form", retryAfter.form.name)
                    header?.let { put("retry-after-header", it.take(MAX_LOGGED_HEADER_LENGTH)) }
                    retryAfter.seconds?.let { put("retry-after-seconds", it) }
                },
            )
        }
    }
}

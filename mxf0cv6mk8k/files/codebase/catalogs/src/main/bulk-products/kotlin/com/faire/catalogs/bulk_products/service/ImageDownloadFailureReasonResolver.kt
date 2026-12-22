package com.faire.catalogs.bulk_products.service

import java.io.InterruptedIOException
import javax.net.ssl.SSLException

internal object ImageDownloadFailureReasonResolver {
    fun forStatus(code: Int): BulkImageFailureReason {
        return when (code) {
            in 200..299 -> BulkImageFailureReason.HTTP_2XX
            in 300..399 -> BulkImageFailureReason.HTTP_3XX
            in 400..499 -> BulkImageFailureReason.HTTP_4XX
            in 500..599 -> BulkImageFailureReason.HTTP_5XX
            else -> BulkImageFailureReason.HTTP_OTHER
        }
    }

    /**
     * Types a download that failed before any response arrived. Timeouts and SSL failures are split out because they
     * usually point at the image host rather than at the URL the brand entered.
     */
    fun forException(exception: Exception): BulkImageFailureReason {
        return when (exception) {
            is InterruptedIOException -> BulkImageFailureReason.TIMEOUT
            is SSLException -> BulkImageFailureReason.SSL_ERROR
            else -> BulkImageFailureReason.OTHER_EXCEPTION
        }
    }
}

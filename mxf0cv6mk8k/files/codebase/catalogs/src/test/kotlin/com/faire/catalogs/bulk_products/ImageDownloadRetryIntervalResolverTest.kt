package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.ImageDownloadRetryIntervalResolver
import com.faire.catalogs.bulk_products.service.RetryableTimeoutException
import com.faire.catalogs.bulk_products.service.TransientResponseException
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import java.net.HttpURLConnection
import java.net.SocketTimeoutException

private const val TIMEOUT_RETRY_WAIT_MILLIS = 10_000L
private const val MAX_FIRST_BACKOFF_MILLIS = 300L

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageDownloadRetryIntervalResolverTest {
    @Test
    fun `waits 10 seconds before retrying a timeout`() {
        val interval = ImageDownloadRetryIntervalResolver.intervalMillis(1, RetryableTimeoutException(SocketTimeoutException()))

        assertThat(interval).isEqualTo(TIMEOUT_RETRY_WAIT_MILLIS)
    }

    @Test
    fun `backs off at most 300 ms before retrying a 503`() {
        val interval = ImageDownloadRetryIntervalResolver.intervalMillis(
            1,
            TransientResponseException(HttpURLConnection.HTTP_UNAVAILABLE),
        )

        assertThat(interval).isLessThanOrEqualTo(MAX_FIRST_BACKOFF_MILLIS)
    }
}

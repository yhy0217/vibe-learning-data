package com.faire.catalogs.bulk_products

import com.faire.catalogs.bulk_products.service.BulkImageFailureReason
import com.faire.catalogs.bulk_products.service.ImageDownloadFailureReasonResolver
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.CsvSource
import java.io.IOException
import java.io.InterruptedIOException
import java.net.ProtocolException
import java.net.SocketTimeoutException
import javax.net.ssl.SSLHandshakeException

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class ImageDownloadFailureReasonResolverTest {
    @ParameterizedTest
    @CsvSource(
        "204, HTTP_2XX",
        "302, HTTP_3XX",
        "403, HTTP_4XX",
        "404, HTTP_4XX",
        "500, HTTP_5XX",
        "599, HTTP_5XX",
        "199, HTTP_OTHER",
        "600, HTTP_OTHER",
    )
    fun `types a status by its class`(code: Int, expected: BulkImageFailureReason) {
        assertThat(ImageDownloadFailureReasonResolver.forStatus(code)).isEqualTo(expected)
    }

    @Test
    fun `types socket and call timeouts as timeouts`() {
        assertThat(ImageDownloadFailureReasonResolver.forException(SocketTimeoutException()))
            .isEqualTo(BulkImageFailureReason.TIMEOUT)
        assertThat(ImageDownloadFailureReasonResolver.forException(InterruptedIOException("timeout")))
            .isEqualTo(BulkImageFailureReason.TIMEOUT)
    }

    @Test
    fun `types ssl failures as ssl errors`() {
        assertThat(ImageDownloadFailureReasonResolver.forException(SSLHandshakeException("bad certificate")))
            .isEqualTo(BulkImageFailureReason.SSL_ERROR)
    }

    @Test
    fun `types any other exception as other`() {
        assertThat(ImageDownloadFailureReasonResolver.forException(ProtocolException("Too many follow-up requests")))
            .isEqualTo(BulkImageFailureReason.OTHER_EXCEPTION)
        assertThat(ImageDownloadFailureReasonResolver.forException(IOException("connection reset")))
            .isEqualTo(BulkImageFailureReason.OTHER_EXCEPTION)
        assertThat(ImageDownloadFailureReasonResolver.forException(IllegalStateException()))
            .isEqualTo(BulkImageFailureReason.OTHER_EXCEPTION)
    }
}

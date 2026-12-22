package com.faire.catalogs.bulk_products

import com.faire.api.ApiException.Companion.internalServiceException
import com.faire.catalogs.bulk_products.service.PrepackRejectionReasonExtractor
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.ApiError
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PrepackRejectionReasonExtractorTest {
    @Test
    fun `returns the localized message of a forwarded client error`() {
        val exception = internalServiceException(
            ApiError(
                statusCode = 400,
                message = "Prepack could not be activated. Prepacks cannot have testers",
                localizedMessage = "Prepack konnte nicht aktiviert werden",
            ),
        )

        assertThat(PrepackRejectionReasonExtractor.extract(exception)).isEqualTo("Prepack konnte nicht aktiviert werden")
    }

    @Test
    fun `falls back to the message when the forwarded client error has no localized message`() {
        val exception = internalServiceException(
            ApiError(statusCode = 400, message = "Prepack could not be activated"),
        )

        assertThat(PrepackRejectionReasonExtractor.extract(exception)).isEqualTo("Prepack could not be activated")
    }

    @Test
    fun `returns null for forwarded client errors other than bad request`() {
        for (statusCode in listOf(401, 403, 404, 409, 429)) {
            val exception = internalServiceException(ApiError(statusCode = statusCode, message = "Rejected"))

            assertThat(PrepackRejectionReasonExtractor.extract(exception)).isNull()
        }
    }

    @Test
    fun `returns null for a forwarded server error`() {
        val exception = internalServiceException(ApiError(statusCode = 500, message = "Boom"))

        assertThat(PrepackRejectionReasonExtractor.extract(exception)).isNull()
    }

    @Test
    fun `returns null for a client error without a message`() {
        val exception = internalServiceException(ApiError(statusCode = 400))

        assertThat(PrepackRejectionReasonExtractor.extract(exception)).isNull()
    }
}

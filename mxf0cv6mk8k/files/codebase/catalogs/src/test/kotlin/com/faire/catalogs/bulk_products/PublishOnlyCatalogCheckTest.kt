package com.faire.catalogs.bulk_products

import com.faire.api.ApiException.Companion.internalServiceException
import com.faire.api.InternalServiceException
import com.faire.catalogs.bulk_products.service.PublishOnlyCatalogCheck
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.localization.StringTranslator
import com.faire.product.exceptions.ProductValidationException
import com.faire.product.exceptions.ProductValidationException.Type.EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST
import com.faire.product.exceptions.ProductValidationException.Type.NAME_TOO_LONG
import com.faire.proto.data.ApiError
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_MISSING_SHIP_DATE
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_PAST_ORDER_BY_DATE
import com.faire.proto.data.BulkProductImportIssue.Code.DRAFT_PRICE_RATIO
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BULK_PRODUCT_UPLOAD)
internal class PublishOnlyCatalogCheckTest {
    private val stringTranslator = mockk<StringTranslator>(relaxed = true)

    @Test
    fun `in-process product validation exception resolves to its publish-only check`() {
        for (check in PublishOnlyCatalogCheck.entries) {
            assertThat(PublishOnlyCatalogCheck.forWriteFailure(ProductValidationException(check.type))).isEqualTo(check)
        }
    }

    @Test
    fun `rpc api exception resolves to its publish-only check by service error code`() {
        for (check in PublishOnlyCatalogCheck.entries) {
            assertThat(PublishOnlyCatalogCheck.forWriteFailure(apiException(ProductValidationException(check.type).errorCode)))
                .isEqualTo(check)
        }
    }

    @Test
    fun `other catalog validation errors do not resolve`() {
        assertThat(PublishOnlyCatalogCheck.forWriteFailure(ProductValidationException(NAME_TOO_LONG))).isNull()
        assertThat(PublishOnlyCatalogCheck.forWriteFailure(ProductValidationException(EXPECTED_STARTING_SHIP_DATE_IS_IN_THE_PAST))).isNull()
        assertThat(PublishOnlyCatalogCheck.forWriteFailure(apiException(ProductValidationException(NAME_TOO_LONG).errorCode))).isNull()
    }

    @Test
    fun `failures without a service error code do not resolve`() {
        assertThat(PublishOnlyCatalogCheck.forWriteFailure(apiException(serviceErrorCode = null))).isNull()
        assertThat(PublishOnlyCatalogCheck.forWriteFailure(IllegalStateException("boom"))).isNull()
    }

    @Test
    fun `warning carries the draft issue code and column`() {
        with(PublishOnlyCatalogCheck.PRICE_RATIO.warning(stringTranslator)) {
            assertThat(code).isEqualTo(DRAFT_PRICE_RATIO)
            assertThat(columnIdentifier).isNull()
        }
        with(PublishOnlyCatalogCheck.PAST_ORDER_BY_DATE.warning(stringTranslator)) {
            assertThat(code).isEqualTo(DRAFT_PAST_ORDER_BY_DATE)
            assertThat(columnIdentifier).isEqualTo(ProductColumnIdentifier.ORDER_BY_DATE.name)
        }
        with(PublishOnlyCatalogCheck.MISSING_SHIP_DATE.warning(stringTranslator)) {
            assertThat(code).isEqualTo(DRAFT_MISSING_SHIP_DATE)
            assertThat(columnIdentifier).isEqualTo(ProductColumnIdentifier.SHIP_BY_START_DATE.name)
        }
    }

    private fun apiException(serviceErrorCode: String?): InternalServiceException = internalServiceException(
        ApiError(statusCode = 400, message = "Catalogs validation failed", serviceErrorCode = serviceErrorCode),
    )
}

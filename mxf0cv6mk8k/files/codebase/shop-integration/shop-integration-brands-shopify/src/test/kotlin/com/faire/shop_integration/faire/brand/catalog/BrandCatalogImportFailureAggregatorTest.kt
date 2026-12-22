package com.faire.shop_integration.faire.brand.catalog

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureReason
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal class BrandCatalogImportFailureAggregatorTest {

    @Test
    fun `returns a single failure unchanged`() {
        val failure = ApiFailure(reason = ApiFailureReason.SERVICE_UNAVAILABLE_ERROR, message = "down")

        assertThat(BrandCatalogImportFailureAggregator.aggregate(listOf(failure))).isEqualTo(failure)
    }

    @Test
    fun `returns the shared reason and message when every failure matches`() {
        val failures = listOf(
            ApiFailure(reason = ApiFailureReason.NETWORK_ERROR, message = "boom"),
            ApiFailure(reason = ApiFailureReason.NETWORK_ERROR, message = "boom"),
        )

        assertThat(BrandCatalogImportFailureAggregator.aggregate(failures))
            .isEqualTo(ApiFailure(reason = ApiFailureReason.NETWORK_ERROR, message = "boom"))
    }

    @Test
    fun `falls back to INTERNAL_SERVER_ERROR when reasons differ`() {
        val failures = listOf(
            ApiFailure(reason = ApiFailureReason.NETWORK_ERROR, message = "boom"),
            ApiFailure(reason = ApiFailureReason.UNPROCESSABLE_ENTITY, message = "boom"),
        )

        assertThat(BrandCatalogImportFailureAggregator.aggregate(failures).reason).isEqualTo(ApiFailureReason.INTERNAL_SERVER_ERROR)
    }

    @Test
    fun `joins every distinct message with a newline`() {
        val failures = listOf(
            ApiFailure(reason = ApiFailureReason.NETWORK_ERROR, message = "first failure"),
            ApiFailure(reason = ApiFailureReason.NETWORK_ERROR, message = "second failure"),
        )

        assertThat(BrandCatalogImportFailureAggregator.aggregate(failures).message).isEqualTo("first failure\nsecond failure")
    }
}

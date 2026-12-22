package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.api.isInstanceOf
import com.faire.catalogs.proto.UpdateProductResponse
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.client.ApiFailure
import com.faire.shop_integration.client.ApiFailureException
import com.faire.shop_integration.client.ApiFailureReason
import com.faire.shop_integration.faire.brand.sync.content_sync.BrandProductUpdatesPushService.UpdateProductResult
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal class BrandPosProductOptionImporterImportResultTest {
    @Test
    fun `maps a successful update to Imported`() {
        val result = BrandPosProductOptionImporter.ImportResult.fromUpdateProductResult(
            UpdateProductResult.Success(message = "updated", response = UpdateProductResponse()),
        )

        assertThat(result).isEqualTo(BrandPosProductOptionImporter.ImportResult.Imported)
    }

    @Test
    fun `maps a transient failure to Failed with retriable true`() {
        val exception = apiFailureException(reason = ApiFailureReason.NETWORK_ERROR)

        val result = BrandPosProductOptionImporter.ImportResult.fromUpdateProductResult(
            UpdateProductResult.TransientFailure(message = "network blip", exception = exception),
        )

        assertThat(result).isInstanceOf<BrandPosProductOptionImporter.ImportResult.Failed>()
        val failedResult = result as BrandPosProductOptionImporter.ImportResult.Failed
        assertThat(failedResult.reason).isEqualTo("network blip")
        assertThat(failedResult.retriable).isTrue()
        assertThat(failedResult.apiFailureException).isSameAs(exception)
    }

    @Test
    fun `maps a permanent failure to Failed with retriable false`() {
        val exception = apiFailureException(reason = ApiFailureReason.BAD_REQUEST)

        val result = BrandPosProductOptionImporter.ImportResult.fromUpdateProductResult(
            UpdateProductResult.Error(message = "invalid product data", exception = exception),
        )

        assertThat(result).isInstanceOf<BrandPosProductOptionImporter.ImportResult.Failed>()
        val failedResult = result as BrandPosProductOptionImporter.ImportResult.Failed
        assertThat(failedResult.reason).isEqualTo("invalid product data")
        assertThat(failedResult.retriable).isFalse()
        assertThat(failedResult.apiFailureException).isSameAs(exception)
    }

    private fun apiFailureException(reason: ApiFailureReason): ApiFailureException {
        return ApiFailureException(
            ApiFailure(
                requestMethod = "POST",
                message = "failure",
                reason = reason,
            ),
        )
    }
}

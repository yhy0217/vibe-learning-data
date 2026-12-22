package com.faire.shop_integration.faire.brand.sync.content_sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.product.GlobalTradeItemNumber
import com.faire.shop_integration.converters.ShopifyGtinConversion
import com.faire.shop_integration.converters.classifyShopifyGtin
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_CONTENT_SYNC)
internal class ShopifyGtinConversionTest {
    @Test
    fun `trims a valid Shopify barcode before validating`() {
        val conversion = classifyShopifyGtin(" 798239339588 ")

        assertThat(conversion).isEqualTo(
            ShopifyGtinConversion.Valid(GlobalTradeItemNumber("798239339588")),
        )
    }

    @Test
    fun `preserves the raw barcode and validation error for invalid Shopify barcode`() {
        val conversion = classifyShopifyGtin("70147385")

        assertThat(conversion).isEqualTo(
            ShopifyGtinConversion.Invalid(
                rawUpc = "70147385",
                validationError = GlobalTradeItemNumber.ValidationError.INVALID_CHECK_DIGIT,
            ),
        )
    }

    @Test
    fun `treats blank Shopify barcode as empty`() {
        assertThat(classifyShopifyGtin("   ")).isEqualTo(ShopifyGtinConversion.Empty)
        assertThat(classifyShopifyGtin(null)).isEqualTo(ShopifyGtinConversion.Empty)
    }
}

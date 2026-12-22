package com.faire.shop_integration.converters

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.shopify.ShopifyLineItem
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.BRAND_SHOPIFY_ORDER_SYNC)
internal class ShopifyLineItemCustomizationPropertiesTest {
    @Test
    fun `uses label and prefers file url for images`() {
        assertThat(
            LineItemCustomization(
                label = "Logo",
                value = "logo.png",
                fileUrl = "https://cdn.example.com/logo.png",
            ).toShopifyProperty(),
        ).isEqualTo(ShopifyLineItem.Property("Customization - Logo", "https://cdn.example.com/logo.png"))

        assertThat(
            LineItemCustomization(value = "Red Bank").toShopifyProperty(),
        ).isEqualTo(ShopifyLineItem.Property("Customization", "Red Bank"))

        assertThat(
            LineItemCustomization(label = "  ", value = "Red Bank").toShopifyProperty(),
        ).isEqualTo(ShopifyLineItem.Property("Customization", "Red Bank"))

        assertThat(
            LineItemCustomization(
                label = "Logo",
                value = "logo.png",
                fileUrl = "   ",
            ).toShopifyProperty(),
        ).isEqualTo(ShopifyLineItem.Property("Customization - Logo", "logo.png"))
    }
}

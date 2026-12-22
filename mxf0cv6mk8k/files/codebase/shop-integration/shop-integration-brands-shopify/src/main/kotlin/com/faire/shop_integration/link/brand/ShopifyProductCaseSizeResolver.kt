package com.faire.shop_integration.link.brand

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import jakarta.inject.Inject
import jakarta.inject.Singleton

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRICE_SYNC)
@Singleton
internal class ShopifyProductCaseSizeResolver @Inject internal constructor() {
    fun resolve(
        shopifySellingMethod: ShopifySellingMethod,
        faireProductUnitMultiplier: Long?,
        defaultCaseSize: Long,
    ): Long {
        return when (shopifySellingMethod) {
            ShopifySellingMethod.UNIT -> 1L
            ShopifySellingMethod.CASE, ShopifySellingMethod.MIXED -> {
                faireProductUnitMultiplier ?: defaultCaseSize
            }
        }
    }
}

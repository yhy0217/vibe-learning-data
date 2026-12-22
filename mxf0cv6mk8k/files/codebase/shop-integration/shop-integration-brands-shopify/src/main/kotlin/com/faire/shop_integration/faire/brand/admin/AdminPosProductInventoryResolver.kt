package com.faire.shop_integration.faire.brand.admin

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.link.brand.DbBrandLink.ShopifySellingMethod
import com.faire.shop_integration.link.brand.ShopifyProductCaseSizeResolver

@TagProductArea(ProductArea.BRAND_SHOPIFY_ADMIN)
internal object AdminPosProductInventoryResolver {
    fun resolve(
        trackInventory: Boolean?,
        isMatched: Boolean,
        syncedLocationQuantity: Long?,
        allLocationQuantity: Long?,
        unitMultiplier: Long?,
        shopifySellingMethod: ShopifySellingMethod,
        defaultCaseSize: Long,
        useLegacyCasePackLogic: Boolean,
        shopifyCaseSizeResolver: ShopifyProductCaseSizeResolver,
    ): AdminPosProductInventoryValues {
        val isTracked = trackInventory != false

        val effectiveCaseSize = if (!isMatched) {
            null
        } else if (useLegacyCasePackLogic) {
            unitMultiplier ?: 1L
        } else {
            shopifyCaseSizeResolver.resolve(
                shopifySellingMethod = shopifySellingMethod,
                faireProductUnitMultiplier = unitMultiplier,
                defaultCaseSize = defaultCaseSize,
            )
        }

        return AdminPosProductInventoryValues(
            shopifyInventoryQuantity = if (isTracked) syncedLocationQuantity ?: 0L else null,
            shopifyInventoryQuantityAllLocations = if (isTracked) allLocationQuantity ?: 0L else null,
            effectiveCaseSize = effectiveCaseSize,
        )
    }
}

internal data class AdminPosProductInventoryValues(
    val shopifyInventoryQuantity: Long?,
    val shopifyInventoryQuantityAllLocations: Long?,
    val effectiveCaseSize: Long?,
)

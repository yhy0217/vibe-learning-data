package com.faire.shop_integration.faire.brand.catalog.sync

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.BrandCatalogImport.ProductCreationLifecycleState

@TagProductArea(ProductArea.BRAND_SHOPIFY_PRODUCT_IMPORT)
internal object ProductCreationLifecycleStateResolver {
    fun resolve(
        importProductsToFaireAs: ProductCreationLifecycleState,
        hasMissingRequiredInfo: Boolean,
    ): ProductCreationLifecycleState {
        return when (importProductsToFaireAs) {
            ProductCreationLifecycleState.DRAFT -> ProductCreationLifecycleState.DRAFT
            ProductCreationLifecycleState.PUBLISHED -> {
                if (hasMissingRequiredInfo) {
                    ProductCreationLifecycleState.DRAFT
                } else {
                    ProductCreationLifecycleState.PUBLISHED
                }
            }
            ProductCreationLifecycleState.PRODUCT_CREATION_LIFECYCLE_STATE_UNKNOWN -> {
                error("Unknown product creation lifecycle state")
            }
        }
    }
}

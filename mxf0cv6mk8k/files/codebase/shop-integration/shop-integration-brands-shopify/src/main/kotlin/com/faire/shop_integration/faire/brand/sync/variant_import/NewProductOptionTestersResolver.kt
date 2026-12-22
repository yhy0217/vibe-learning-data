package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.proto.data.Product.LifecycleState.PUBLISHED
import com.faire.retailers.internal_service.InternalProductOption

@TagProductArea(ProductArea.BRAND_SHOPIFY_VARIANT_IMPORT)
internal object NewProductOptionTestersResolver {
    fun resolve(existingFaireProductOptions: List<InternalProductOption>): Boolean {
        val publishedOptions = existingFaireProductOptions.filter { it.lifecycleState == PUBLISHED }
        return publishedOptions.isNotEmpty() && publishedOptions.all { it.hasTesters == true }
    }
}

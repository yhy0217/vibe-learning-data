package com.faire.shop_integration.faire.brand

import com.faire.common.mapNotNullToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.retailers.internal_service.InternalProductOption
import com.faire.shop_integration.faire.brand.DbFaireBrandProductOptionVariation.ProductOptionVariation

@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal object ProductOptionVariationsResolver {
    fun resolveOrderByName(options: List<InternalProductOption>): Map<String, Int> {
        return options
            .asSequence()
            .flatMap { it.variations }
            .mapNotNull { it.name }
            .distinct()
            .withIndex()
            .associate { (index, name) -> name to index }
    }

    fun resolveVariations(
        variations: List<InternalProductOption.Variation>,
        orderByName: Map<String, Int>,
    ): Set<ProductOptionVariation> {
        return variations.mapNotNullToSet { variation ->
            val productVariationOrder = orderByName[variation.name] ?: return@mapNotNullToSet null
            ProductOptionVariation.fromInternalProto(variation, productVariationOrder)
        }
    }
}

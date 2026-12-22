package com.faire.shop_integration.faire.brand.sync.variant_import

import com.faire.proto.data.ProductVariation
import com.faire.retailers.internal_service.InternalProductOption

internal object UnchangedVariationUpdateDetector {
    fun isUnchanged(
        requestedVariations: List<ProductVariation>,
        currentVariations: List<InternalProductOption.Variation>?,
    ): Boolean {
        if (currentVariations == null) {
            return false
        }

        val requested = requestedVariations.map { it.name to it.value_ }
        val current = currentVariations.map { it.name to it.value_ }
        val requestedSet = requested.toSet()

        return requested.size == current.size && requestedSet.size == requested.size && requestedSet == current.toSet()
    }
}

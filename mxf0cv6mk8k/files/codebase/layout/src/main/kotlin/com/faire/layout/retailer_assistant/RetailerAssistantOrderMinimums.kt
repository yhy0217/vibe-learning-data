package com.faire.layout.retailer_assistant

import com.faire.core.protos.MinimumPurchaseCalculator
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.ProductOption

internal object RetailerAssistantOrderMinimums {
    fun hasPrePacks(options: List<ProductOption>): Boolean {
        return options.any { it.type == ProductOption.Type.PRE_PACK }
    }

    fun perStyleMinOrderQuantity(product: LayoutProduct): Long? {
        return product.perStyleMinOrderQuantity?.takeIf { it > 0 }
    }

    fun optionMinOrderQuantity(option: ProductOption, product: LayoutProduct): Long? {
        return option.minOrderQuantity ?: product.minOrderQuantity
    }

    fun minCartItems(option: ProductOption, product: LayoutProduct, requiredCustomizationMinOrderQuantity: Long?): Long {
        val minimum = if (option.type == ProductOption.Type.PRE_PACK) {
            optionMinOrderQuantity(option, product) ?: 1L
        } else {
            perStyleMinOrderQuantity(product)
                ?: requiredCustomizationMinOrderQuantity
                ?: optionMinOrderQuantity(option, product)
                ?: 1L
        }
        return MinimumPurchaseCalculator.fewestOrderableUnits(
            minOrderQuantity = minimum,
            caseSize = option.unitMultiplier ?: 1L,
        ) ?: minimum
    }
}

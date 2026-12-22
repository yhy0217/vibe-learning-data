package com.faire.layout_compiler.product_tiles.producers

import com.faire.common.TokenType.PREPACK
import com.faire.common.isValidTokenOf
import com.faire.core.protos.ProductAvailabilityStatusCalculator
import com.faire.enrichment.products.QuickAddProduct
import com.faire.proto.data.LayoutProduct
import com.faire.proto.data.Product.LifecycleState.PUBLISHED

object SoldOutQuickAddOptionResolver {
    fun withSoldOutOptionFallback(
        quickAddProduct: QuickAddProduct,
        product: LayoutProduct,
    ): QuickAddProduct {
        if (quickAddProduct.optionCount > 0) return quickAddProduct

        val soldOutOptions = product.options.filter { option ->
            option.lifecycleState == PUBLISHED && ProductAvailabilityStatusCalculator.isOutOfStock(option.state)
        }
        val onlySoldOutOption = soldOutOptions.singleOrNull() ?: return quickAddProduct.copy(optionCount = soldOutOptions.size)
        val isPrepack = onlySoldOutOption.token.isValidTokenOf(PREPACK)

        return quickAddProduct.copy(
            optionCount = 1,
            onlyProductOptionToken = onlySoldOutOption.token,
            onlyProductOptionAvailableUnits = onlySoldOutOption.availableUnits,
            onlyProductOptionUnitMultiplier = if (isPrepack) 1 else product.unitMultiplier,
            onlyProductOptionItemsPerPrepack = onlySoldOutOption.unitCountPerCartItem
                ?.takeIf { isPrepack && it > 0L },
        )
    }
}

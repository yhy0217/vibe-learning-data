package com.faire.shop_integration.converters

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal object ShopifyProductOutOfStockPolicyResolver {
    enum class VariantAgreement {
        AGREE,
        DISAGREE,
        NO_VARIANTS,
    }

    fun determineProductSellsWhenOutOfStock(optionSellsWhenOutOfStock: Collection<Boolean?>): Boolean {
        return optionSellsWhenOutOfStock.isNotEmpty() && optionSellsWhenOutOfStock.all { it == true }
    }

    fun resolveVariantAgreement(optionSellsWhenOutOfStock: Collection<Boolean?>): VariantAgreement {
        if (optionSellsWhenOutOfStock.isEmpty()) {
            return VariantAgreement.NO_VARIANTS
        }
        val continueCount = optionSellsWhenOutOfStock.count { it == true }
        return if (continueCount == 0 || continueCount == optionSellsWhenOutOfStock.size) {
            VariantAgreement.AGREE
        } else {
            VariantAgreement.DISAGREE
        }
    }
}

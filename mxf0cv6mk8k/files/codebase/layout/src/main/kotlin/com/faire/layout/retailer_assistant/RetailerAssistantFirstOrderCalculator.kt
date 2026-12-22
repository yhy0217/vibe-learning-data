package com.faire.layout.retailer_assistant

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.protos.filterActive
import com.faire.proto.data.LayoutProduct

internal object RetailerAssistantFirstOrderCalculator {
    fun isFirstOrder(brandToken: Token<BRAND>, orderedBrandTokens: Set<Token<BRAND>>): Boolean {
        return brandToken !in orderedBrandTokens
    }

    fun hasFreeReturnsOnFirstOrder(
        product: LayoutProduct,
        brandToken: Token<BRAND>,
        orderedBrandTokens: Set<Token<BRAND>>,
    ): Boolean {
        if (!isFirstOrder(brandToken, orderedBrandTokens)) return false

        return product.nonReturnableReason == null && product.customizations.filterActive().none { it.required == true }
    }
}

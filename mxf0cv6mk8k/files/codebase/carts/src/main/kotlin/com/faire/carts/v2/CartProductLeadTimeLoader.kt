package com.faire.carts.v2

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.product.LeadTimeBounds

internal interface CartProductLeadTimeLoader {
    /**
     * Batch-loads replicated product-level lead time overrides for [productTokens]. Products without
     * an override row are omitted from the returned map.
     */
    fun loadProductLeadTimeOverrides(
        productTokens: Collection<Token<PRODUCT>>,
    ): Map<Token<PRODUCT>, LeadTimeBounds>
}

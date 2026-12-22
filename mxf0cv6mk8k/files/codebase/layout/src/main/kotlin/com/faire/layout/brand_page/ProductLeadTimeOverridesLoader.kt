package com.faire.layout.brand_page

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT
import com.faire.product.LeadTimeBounds

internal fun interface ProductLeadTimeOverridesLoader {
    fun loadOverrides(productTokens: Collection<Token<PRODUCT>>): Map<Token<PRODUCT>, LeadTimeBounds>
}

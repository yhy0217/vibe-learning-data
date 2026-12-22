package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT_OPTION

/**
 * Provides access to product option tokens by brand code without depending on the persistence layer directly.
 */
interface ProductOptionTokenFetcher {
    fun getTokensByBrandCodes(
        brandToken: Token<BRAND>,
        brandCodes: Collection<String>,
    ): Map<String, List<Token<PRODUCT_OPTION>>>
}

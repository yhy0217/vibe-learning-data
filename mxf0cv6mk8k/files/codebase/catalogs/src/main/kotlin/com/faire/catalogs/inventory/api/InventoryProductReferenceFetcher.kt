package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession

/**
 * Loads product identity and option refs for inventory flows without exposing persistence entities.
 */
interface InventoryProductReferenceFetcher {
    fun findOptionRefsForProducts(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        includeDeleted: Boolean,
    ): List<InventoryProductOptionRef>

    fun findUndeletedProductTokensForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int? = null,
    ): List<Token<PRODUCT>>
}

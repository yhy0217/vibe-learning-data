package com.faire.catalogs.persistence.service

import com.faire.catalogs.inventory.api.InventoryProductOptionRef
import com.faire.catalogs.inventory.api.InventoryProductReferenceFetcher
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.catalogs.persistence.service.CatalogProductFetcher
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.PRODUCT
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealInventoryProductReferenceFetcher @Inject internal constructor(
    private val catalogProductFetcher: CatalogProductFetcher,
) : InventoryProductReferenceFetcher {
    override fun findOptionRefsForProducts(
        session: ReadSession,
        productTokens: Collection<Token<PRODUCT>>,
        includeDeleted: Boolean,
    ): List<InventoryProductOptionRef> {
        val options = ProductOptionQueries.findByProductTokens(session, productTokens)
        val filtered = if (includeDeleted) options else options.filter { !it.states.isDeleted }
        return filtered.map { option ->
            InventoryProductOptionRef(
                token = option.token,
                productToken = option.productToken,
                brandToken = option.brandToken,
                states = option.states,
            )
        }
    }

    override fun findUndeletedProductTokensForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        maxResults: Int?,
    ): List<Token<PRODUCT>> {
        return catalogProductFetcher.findUndeletedProductTokensForBrand(session, brandToken, maxResults)
    }
}

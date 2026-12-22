package com.faire.catalogs.persistence.service

import com.faire.catalogs.inventory.api.InventoryProductOptionRef
import com.faire.catalogs.inventory.api.InventoryProductOptionReferenceFetcher
import com.faire.catalogs.persistence.queries.ProductOptionQueries
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
class RealInventoryProductOptionReferenceFetcher @Inject internal constructor() : InventoryProductOptionReferenceFetcher {
    override fun findByToken(session: ReadSession, token: Token<PRODUCT_OPTION>): InventoryProductOptionRef {
        return ProductOptionQueries.findInventoryProductOptionRefByToken(session, token)
    }

    override fun findByTokensAndAssociate(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryProductOptionRef> =
        ProductOptionQueries.findInventoryProductOptionRefsByTokens(session, tokens)
            .associateBy { it.token }

    override fun findByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<InventoryProductOptionRef> {
        return ProductOptionQueries.findInventoryProductOptionRefsByTokens(session, tokens)
    }
}

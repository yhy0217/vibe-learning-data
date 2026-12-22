package com.faire.catalogs.inventory.api

import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.ReadSession

/**
 * Loads [InventoryProductOptionRef] values for inventory flows without exposing persistence entities.
 */
interface InventoryProductOptionReferenceFetcher {
    fun findByToken(session: ReadSession, token: Token<PRODUCT_OPTION>): InventoryProductOptionRef

    fun findByTokens(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<InventoryProductOptionRef>

    fun findByTokensAndAssociate(
        session: ReadSession,
        tokens: Collection<Token<PRODUCT_OPTION>>,
    ): Map<Token<PRODUCT_OPTION>, InventoryProductOptionRef>
}

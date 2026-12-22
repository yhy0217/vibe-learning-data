package com.faire.product.inventory

import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductOptionLocationAvailableInventoryUnitQueries :
    EntityQueries<DbBackendProductOptionLocationAvailableInventoryUnit>(
        DbBackendProductOptionLocationAvailableInventoryUnit::class.java,
    ) {

    fun singleOrNullByProductOptionTokenAndInventoryLocationToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): DbBackendProductOptionLocationAvailableInventoryUnit? {
        return session.createYawnCriteria(DbBackendProductOptionLocationAvailableInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.uniqueResult()
    }

    fun findByProductOptionTokensAndInventoryLocationToken(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): List<DbBackendProductOptionLocationAvailableInventoryUnit> {
        if (productOptionTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbBackendProductOptionLocationAvailableInventoryUnitTable) { units ->
            addIn(units.productOptionToken, productOptionTokens)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.list()
    }

    fun listByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): List<DbBackendProductOptionLocationAvailableInventoryUnit> {
        return session.createYawnCriteria(DbBackendProductOptionLocationAvailableInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
        }.list()
    }
}

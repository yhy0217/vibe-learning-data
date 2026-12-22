package com.faire.catalogs.inventory.persistence.queries

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationAvailableInventoryUnitTable
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnLockMode

object ProductOptionLocationAvailableInventoryUnitQueries :
    EntityQueries<DbCatalogsProductOptionLocationAvailableInventoryUnit>(
        DbCatalogsProductOptionLocationAvailableInventoryUnit::class.java,
    ) {

    fun singleOrNullByProductOptionTokenAndInventoryLocationToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): DbCatalogsProductOptionLocationAvailableInventoryUnit? {
        return session.createYawnCriteria(DbCatalogsProductOptionLocationAvailableInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.uniqueResult()
    }

    fun findByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): List<DbCatalogsProductOptionLocationAvailableInventoryUnit> {
        return session.createYawnCriteria(DbCatalogsProductOptionLocationAvailableInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
        }.list()
    }

    fun findByProductOptionTokensAndInventoryLocationToken(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): List<DbCatalogsProductOptionLocationAvailableInventoryUnit> {
        if (productOptionTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbCatalogsProductOptionLocationAvailableInventoryUnitTable) { units ->
            addIn(units.productOptionToken, productOptionTokens)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.list()
    }

    /**
     * Takes a pessimistic write lock (`select ... for update`) on the returned rows, held for the rest of the
     * transaction, so concurrent writers to the same options block instead of racing.
     */
    fun findByProductOptionTokensAndInventoryLocationTokenForUpdate(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): List<DbCatalogsProductOptionLocationAvailableInventoryUnit> {
        if (productOptionTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbCatalogsProductOptionLocationAvailableInventoryUnitTable) { units ->
            addIn(units.productOptionToken, productOptionTokens)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .list()
    }

    fun findByProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogsProductOptionLocationAvailableInventoryUnit> {
        if (productOptionTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbCatalogsProductOptionLocationAvailableInventoryUnitTable) { units ->
            addIn(units.productOptionToken, productOptionTokens)
        }.list()
    }
}

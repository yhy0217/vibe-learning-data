package com.faire.catalogs.inventory.persistence.queries

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnitTable
import com.faire.common.Token
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.yawn.query.YawnLockMode

object ProductOptionLocationOnHandInventoryUnitQueries :
    EntityQueries<DbCatalogsProductOptionLocationOnHandInventoryUnit>(
        DbCatalogsProductOptionLocationOnHandInventoryUnit::class.java,
    ) {

    fun singleOrNullByProductOptionTokenAndInventoryLocationToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): DbCatalogsProductOptionLocationOnHandInventoryUnit? {
        return session.createYawnCriteria(DbCatalogsProductOptionLocationOnHandInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.uniqueResult()
    }

    fun singleOrNullByProductOptionTokenAndInventoryLocationTokenForUpdate(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): DbCatalogsProductOptionLocationOnHandInventoryUnit? {
        return session.createYawnCriteria(DbCatalogsProductOptionLocationOnHandInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .uniqueResult()
    }

    fun findByProductOptionTokensAndInventoryLocationTokenForUpdate(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): List<DbCatalogsProductOptionLocationOnHandInventoryUnit> {
        if (productOptionTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbCatalogsProductOptionLocationOnHandInventoryUnitTable) { units ->
            addIn(units.productOptionToken, productOptionTokens)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.setLockMode(YawnLockMode.PESSIMISTIC_WRITE)
            .list()
    }

    fun findByProductOptionToken(
        session: ReadSession,
        productOptionToken: Token<PRODUCT_OPTION>,
    ): List<DbCatalogsProductOptionLocationOnHandInventoryUnit> {
        return session.createYawnCriteria(DbCatalogsProductOptionLocationOnHandInventoryUnitTable) { units ->
            addEq(units.productOptionToken, productOptionToken)
        }.list()
    }

    fun findByProductOptionTokensAndInventoryLocationToken(
        session: ReadSession,
        productOptionTokens: Collection<Token<PRODUCT_OPTION>>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): List<DbCatalogsProductOptionLocationOnHandInventoryUnit> {
        if (productOptionTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbCatalogsProductOptionLocationOnHandInventoryUnitTable) { units ->
            addIn(units.productOptionToken, productOptionTokens)
            addEq(units.inventoryLocationToken, inventoryLocationToken)
        }.list()
    }
}

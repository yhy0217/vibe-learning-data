package com.faire.catalogs.inventory.persistence.queries

import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionAvailableInventoryUnitTable
import com.faire.common.Token
import com.faire.common.TokenType.PRODUCT_OPTION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object ProductOptionInventoryUnitQueries :
    EntityWithTokenQueries<DbCatalogsProductOptionAvailableInventoryUnit, PRODUCT_OPTION>(
        DbCatalogsProductOptionAvailableInventoryUnit::class.java,
    ) {
    fun listFromProductOptionTokens(
        session: ReadSession,
        productOptionTokens: Set<Token<PRODUCT_OPTION>>,
    ): List<DbCatalogsProductOptionAvailableInventoryUnit> {
        return productOptionTokens.chunked(1000).flatMap { tokens ->
            session.createYawnCriteria(DbCatalogsProductOptionAvailableInventoryUnitTable) { availableInventoryUnit ->
                addIn(availableInventoryUnit.token, tokens)
            }.list()
        }
    }
}

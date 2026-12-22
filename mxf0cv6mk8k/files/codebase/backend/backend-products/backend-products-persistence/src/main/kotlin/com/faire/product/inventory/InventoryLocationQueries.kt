package com.faire.product.inventory

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.persistence.createYawnProjectedCriteria

object InventoryLocationQueries :
    EntityWithTokenQueries<DbBackendInventoryLocation, INVENTORY_LOCATION>(DbBackendInventoryLocation::class.java) {

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbBackendInventoryLocation> {
        return session.createYawnCriteria(DbBackendInventoryLocationTable) { locations ->
            addEq(locations.brandToken, brandToken)
        }.list()
    }

    fun singleOrNullByBrandTokenAndManagedBy(
        session: ReadSession,
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy,
    ): DbBackendInventoryLocation? {
        return session.createYawnCriteria(DbBackendInventoryLocationTable) { locations ->
            addEq(locations.brandToken, brandToken)
            addEq(locations.managedBy, managedBy)
        }.uniqueResult()
    }

    fun findBrandTokensWithLocationManagedBy(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
        managedBy: InventoryLocationManagedBy,
    ): Set<Token<BRAND>> {
        if (brandTokens.isEmpty()) {
            return setOf()
        }
        return session.createYawnProjectedCriteria(DbBackendInventoryLocationTable) { locations ->
            addIn(locations.brandToken, brandTokens)
            addEq(locations.managedBy, managedBy)
            project(locations.brandToken)
        }.distinct().set()
    }

    fun singleOrNullUnmappedByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbBackendInventoryLocation? {
        return session.createYawnCriteria(DbBackendInventoryLocationTable) { locations ->
            addEq(locations.brandToken, brandToken)
            addIsNull(locations.brandShippingOriginToken)
        }.uniqueResult()
    }
}

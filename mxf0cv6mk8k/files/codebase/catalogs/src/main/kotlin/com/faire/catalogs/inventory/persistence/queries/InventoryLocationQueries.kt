package com.faire.catalogs.inventory.persistence.queries

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocationTable
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria

object InventoryLocationQueries :
    EntityWithTokenQueries<DbInventoryLocation, INVENTORY_LOCATION>(DbInventoryLocation::class.java) {

    fun findByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): List<DbInventoryLocation> {
        return session.createYawnCriteria(DbInventoryLocationTable) { locations ->
            addEq(locations.brandToken, brandToken)
        }.list()
    }

    fun findByBrandTokenAndManagedBy(
        session: ReadSession,
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy,
    ): List<DbInventoryLocation> {
        return session.createYawnCriteria(DbInventoryLocationTable) { locations ->
            addEq(locations.brandToken, brandToken)
            addEq(locations.managedBy, managedBy)
        }.list()
    }

    fun findByBrandTokens(
        session: ReadSession,
        brandTokens: Collection<Token<BRAND>>,
    ): List<DbInventoryLocation> {
        if (brandTokens.isEmpty()) {
            return listOf()
        }
        return session.createYawnCriteria(DbInventoryLocationTable) { locations ->
            addIn(locations.brandToken, brandTokens)
        }.list()
    }

    fun singleOrNullByBrandTokenAndManagedBy(
        session: ReadSession,
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy,
    ): DbInventoryLocation? {
        return session.createYawnCriteria(DbInventoryLocationTable) { locations ->
            addEq(locations.brandToken, brandToken)
            addEq(locations.managedBy, managedBy)
        }.uniqueResult()
    }

    fun singleOrNullByBrandShippingOriginToken(
        session: ReadSession,
        brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>,
    ): DbInventoryLocation? {
        return session.createYawnCriteria(DbInventoryLocationTable) { locations ->
            addEq(locations.brandShippingOriginToken, brandShippingOriginToken)
        }.uniqueResult()
    }

    internal fun singleOrNullUnmappedByBrandToken(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): DbInventoryLocation? {
        return session.createYawnCriteria(DbInventoryLocationTable) { locations ->
            addEq(locations.brandToken, brandToken)
            addIsNull(locations.brandShippingOriginToken)
        }.uniqueResult()
    }
}

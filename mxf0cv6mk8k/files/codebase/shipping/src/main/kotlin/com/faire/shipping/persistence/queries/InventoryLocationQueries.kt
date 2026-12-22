package com.faire.shipping.persistence.queries

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.persistence.EntityWithTokenQueries
import com.faire.persistence.ReadSession
import com.faire.persistence.createYawnCriteria
import com.faire.shipping.persistence.entities.DbShippingInventoryLocation
import com.faire.shipping.persistence.entities.DbShippingInventoryLocationTable

object InventoryLocationQueries :
    EntityWithTokenQueries<DbShippingInventoryLocation, INVENTORY_LOCATION>(
        DbShippingInventoryLocation::class.java,
    ) {

    fun getInventoryLocationsForBrand(
        session: ReadSession,
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy? = null,
    ): List<DbShippingInventoryLocation> {
        return session.createYawnCriteria(DbShippingInventoryLocationTable) { locations ->
            addEq(locations.brandToken, brandToken)
            if (managedBy != null) {
                addEq(locations.managedBy, managedBy)
            }
        }.list()
    }
}

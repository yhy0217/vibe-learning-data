package com.faire.catalogs.inventory.client.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.persistence.ReadSession

internal object InventoryWriteLocationResolver {
    fun resolve(
        session: ReadSession,
        brandToken: Token<BRAND>,
        requestedInventoryLocationToken: Token<INVENTORY_LOCATION>?,
    ): Token<INVENTORY_LOCATION>? {
        return requestedInventoryLocationToken ?: InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = brandToken,
            managedBy = InventoryLocationManagedBy.BRAND,
        )?.token
    }
}

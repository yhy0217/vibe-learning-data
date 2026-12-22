package com.faire.catalogs.inventory.api

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.persistence.ReadSession
import com.faire.proto.data.InventoryLocation

interface InventoryLocationReader {
    fun getInventoryLocationsInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy?,
    ): List<InventoryLocation>
}

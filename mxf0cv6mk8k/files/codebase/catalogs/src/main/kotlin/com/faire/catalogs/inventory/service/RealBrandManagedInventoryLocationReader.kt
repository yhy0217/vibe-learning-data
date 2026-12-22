package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.BrandManagedInventoryLocationReader
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RealBrandManagedInventoryLocationReader @Inject constructor() : BrandManagedInventoryLocationReader {
    override fun findBrandManagedLocationTokenInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
    ): Token<INVENTORY_LOCATION>? {
        return InventoryLocationQueries.singleOrNullByBrandTokenAndManagedBy(
            session = session,
            brandToken = brandToken,
            managedBy = InventoryLocationManagedBy.BRAND,
        )?.token
    }
}

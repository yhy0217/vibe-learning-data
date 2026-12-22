package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.api.InventoryLocationReader
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.catalogs.products.inventory.sortedForDisplay
import com.faire.catalogs.products.inventory.toProto
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.ReadSession
import com.faire.proto.data.InventoryLocation
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class RealInventoryLocationReader @Inject constructor() : InventoryLocationReader {
    override fun getInventoryLocationsInSession(
        session: ReadSession,
        brandToken: Token<BRAND>,
        managedBy: InventoryLocationManagedBy?,
    ): List<InventoryLocation> {
        val dbLocations = if (managedBy == null) {
            InventoryLocationQueries.findByBrandToken(session, brandToken)
        } else {
            InventoryLocationQueries.findByBrandTokenAndManagedBy(session, brandToken, managedBy)
        }
        return dbLocations
            .map { location ->
                InventoryLocation(
                    inventoryLocationToken = location.token.id,
                    displayName = location.displayName,
                    brandShippingOriginToken = location.brandShippingOriginToken?.id,
                    managedBy = location.managedBy.toProto(),
                )
            }
            .sortedForDisplay()
    }
}

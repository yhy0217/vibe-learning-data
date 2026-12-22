package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val UNMAPPED_INVENTORY_LOCATION_DISPLAY_NAME = "brand"

@Singleton
@TagProductArea(ProductArea.INVENTORY)
class InventoryLocationService @Inject internal constructor(
    private val inventoryLocationFactory: DbInventoryLocation.Factory,
) {
    fun create(
        session: WriteSession,
        brandToken: Token<BRAND>,
        brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>,
        displayName: String = UNMAPPED_INVENTORY_LOCATION_DISPLAY_NAME,
        managedBy: InventoryLocationManagedBy = InventoryLocationManagedBy.BRAND,
    ): DbInventoryLocation {
        return inventoryLocationFactory.create(
            session = session,
            brandToken = brandToken,
            brandShippingOriginToken = brandShippingOriginToken,
            displayName = displayName,
            managedBy = managedBy,
        )
    }

    fun findOrCreate(session: WriteSession, brandToken: Token<BRAND>): DbInventoryLocation {
        val unmapped = InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, brandToken)
        if (unmapped != null) {
            return unmapped
        }

        require(InventoryLocationQueries.findByBrandToken(session, brandToken).isEmpty()) {
            "Inventory locations already exist for $brandToken"
        }

        return inventoryLocationFactory.create(
            session = session,
            brandToken = brandToken,
            displayName = UNMAPPED_INVENTORY_LOCATION_DISPLAY_NAME,
        )
    }

    fun remapBrandShippingOrigin(
        session: WriteSession,
        brandToken: Token<BRAND>,
        fromBrandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>?,
        toBrandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>,
    ): DbInventoryLocation? {
        val fromLocation = if (fromBrandShippingOriginToken != null) {
            InventoryLocationQueries.singleOrNullByBrandShippingOriginToken(
                session = session,
                brandShippingOriginToken = fromBrandShippingOriginToken,
            ) ?: return null
        } else {
            InventoryLocationQueries.singleOrNullUnmappedByBrandToken(session, brandToken) ?: return null
        }

        require(fromLocation.brandToken == brandToken) {
            "Inventory location for $fromBrandShippingOriginToken belongs to ${fromLocation.brandToken}"
        }

        if (fromBrandShippingOriginToken == toBrandShippingOriginToken) {
            return fromLocation
        }

        val toLocation = InventoryLocationQueries.singleOrNullByBrandShippingOriginToken(
            session = session,
            brandShippingOriginToken = toBrandShippingOriginToken,
        )
        require(toLocation == null) {
            "Inventory location already exists for $toBrandShippingOriginToken"
        }

        fromLocation.remapBrandShippingOrigin(toBrandShippingOriginToken)
        session.update(fromLocation)
        return fromLocation
    }
}

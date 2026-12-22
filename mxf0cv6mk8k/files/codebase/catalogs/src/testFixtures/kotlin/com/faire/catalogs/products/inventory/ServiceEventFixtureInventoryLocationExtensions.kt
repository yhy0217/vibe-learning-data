@file:TagProductArea(ProductArea.INVENTORY)

package com.faire.catalogs.products.inventory

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.BRAND_SHIPPING_ORIGIN
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.event.ServiceEventFixture
import com.faire.core.event.ServiceEventFixture.Companion.eventIdentifier
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea

private val INVENTORY_LOCATION_EVENT by eventIdentifier<Token<INVENTORY_LOCATION>, InventoryLocationEvent>()

fun ServiceEventFixture.createInventoryLocation(
    brandToken: Token<BRAND>,
    displayName: String,
    managedBy: InventoryLocationManagedBy,
    brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>? = null,
    token: Token<INVENTORY_LOCATION> = Token.generate(),
): InventoryLocationEvent {
    return createEvent(INVENTORY_LOCATION_EVENT, token) {
        InventoryLocationEvent(
            token = token,
            version = 0L,
            brandToken = brandToken,
            brandShippingOriginToken = brandShippingOriginToken,
            displayName = displayName,
            managedBy = managedBy,
        )
    }
}

fun ServiceEventFixture.createBrandInventoryLocation(
    brandToken: Token<BRAND>,
    brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN>? = null,
): InventoryLocationEvent {
    return createInventoryLocation(
        brandToken = brandToken,
        displayName = "brand",
        managedBy = InventoryLocationManagedBy.BRAND,
        brandShippingOriginToken = brandShippingOriginToken,
    )
}

fun ServiceEventFixture.createFaireInventoryLocation(
    brandToken: Token<BRAND>,
    brandShippingOriginToken: Token<BRAND_SHIPPING_ORIGIN> = Token.generate(),
): InventoryLocationEvent {
    return createInventoryLocation(
        brandToken = brandToken,
        displayName = "Faire",
        managedBy = InventoryLocationManagedBy.FAIRE,
        brandShippingOriginToken = brandShippingOriginToken,
    )
}

fun ServiceEventFixture.getInventoryLocations(brandToken: Token<BRAND>): List<InventoryLocationEvent> {
    return getEvents(INVENTORY_LOCATION_EVENT).filter { it.brandToken == brandToken }
}

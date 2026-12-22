package com.faire.shop_integration.faire.brand.sync.inventory

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.common.mapToSet
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.shop_integration.PosLocationInventorySyncMode
import com.faire.shop_integration.PosLocationInventorySyncMode.ACTIVE_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.ALL_LOCATIONS
import com.faire.shop_integration.PosLocationInventorySyncMode.POS_LOCATION_INVENTORY_SYNC_MODE_UNKNOWN
import com.faire.shop_integration.PosLocationInventorySyncMode.SELECTED_LOCATIONS

@TagProductArea(ProductArea.BRAND_SHOPIFY_INVENTORY_SYNC)
internal object SyncedPosLocationResolver {
    data class SelectedLocation(val externalId: String, val isActive: Boolean)

    fun resolve(
        inventorySyncMode: PosLocationInventorySyncMode,
        brandLinkToken: Token<RETAILER_POS_BRAND_LINK>,
        selectedLocations: () -> List<SelectedLocation>,
        activeLocationExternalIds: () -> Set<String>,
    ): Set<String> {
        return when (inventorySyncMode) {
            ACTIVE_LOCATIONS, ALL_LOCATIONS -> activeLocationExternalIds()
            SELECTED_LOCATIONS -> selectedLocations().filter { it.isActive }.mapToSet { it.externalId }
            POS_LOCATION_INVENTORY_SYNC_MODE_UNKNOWN -> {
                throw IllegalStateException("PosLocationInventorySyncMode is unknown for brand link $brandLinkToken")
            }
        }
    }
}

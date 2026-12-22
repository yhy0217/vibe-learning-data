package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.inventory.persistence.queries.CatalogsBrandShippingOriginQueries
import com.faire.catalogs.inventory.persistence.queries.InventoryLocationQueries
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.CustomLogDetails
import com.faire.core.logging.LogMetadataKeys
import com.faire.core.logging.Logger
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.persistence.WriteSession
import com.faire.shipments.ShippingOriginManagedBy
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val FAIRE_LOCATION_DISPLAY_NAME = "Faire"

private val logger = Logger.getLogger(ProductArea.INVENTORY)

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class FaireManagedInventoryLocationCreator @Inject constructor(
    private val inventoryLocationService: InventoryLocationService,
) {
    fun findOrCreate(session: WriteSession, brandToken: Token<BRAND>): DbInventoryLocation? {
        val dbFaireManagedLocation = InventoryLocationQueries.findByBrandTokenAndManagedBy(
            session = session,
            brandToken = brandToken,
            managedBy = InventoryLocationManagedBy.FAIRE,
        ).firstOrNull()
        if (dbFaireManagedLocation != null) {
            logResult(
                brandToken,
                "Returned the existing FAIRE inventory location",
                mapOf("inventoryLocationToken" to dbFaireManagedLocation.token.id),
            )
            return dbFaireManagedLocation
        }

        val dbFaireDefaultShippingOrigin = CatalogsBrandShippingOriginQueries.findLiveDefault(
            session = session,
            brandToken = brandToken,
            managedBy = ShippingOriginManagedBy.FAIRE,
        )
        if (dbFaireDefaultShippingOrigin == null) {
            logResult(brandToken, "Returned no location because the brand has no live default FAIRE shipping origin")
            return null
        }
        val dbLocationForOrigin = InventoryLocationQueries.singleOrNullByBrandShippingOriginToken(
            session = session,
            brandShippingOriginToken = dbFaireDefaultShippingOrigin.token,
        )
        if (dbLocationForOrigin != null) {
            logResult(
                brandToken,
                "Returned no location because the default FAIRE shipping origin already has another location",
                mapOf(
                    "shippingOriginToken" to dbFaireDefaultShippingOrigin.token.id,
                    "existingLocationToken" to dbLocationForOrigin.token.id,
                    "existingLocationManagedBy" to dbLocationForOrigin.managedBy.name,
                ),
            )
            return null
        }

        val dbCreatedLocation = inventoryLocationService.create(
            session = session,
            brandToken = brandToken,
            brandShippingOriginToken = dbFaireDefaultShippingOrigin.token,
            displayName = FAIRE_LOCATION_DISPLAY_NAME,
            managedBy = InventoryLocationManagedBy.FAIRE,
        )
        logResult(
            brandToken,
            "Created the FAIRE inventory location",
            mapOf("inventoryLocationToken" to dbCreatedLocation.token.id),
        )
        return dbCreatedLocation
    }

    private fun logResult(brandToken: Token<BRAND>, reason: String, details: Map<String, String> = mapOf()) {
        logger.info(
            "Find or create FAIRE inventory location: $reason",
            mapOf(LogMetadataKeys.BRAND_TOKEN to brandToken.id) + CustomLogDetails.metadata(details),
        )
    }
}

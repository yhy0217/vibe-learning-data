package com.faire.catalogs.inventory.persistence.entities

import com.faire.catalogs.inventory.InventoryLocationManagedBy
import com.faire.catalogs.inventory.metrics.OnHandChangeHistoryMissingLocationMetric
import com.faire.catalogs.inventory.persistence.entities.DbCatalogsProductOptionLocationOnHandInventoryUnit
import com.faire.catalogs.inventory.persistence.entities.DbInventoryLocation
import com.faire.catalogs.product_change_history.api.ProductChangeHistoryLoggingFilter
import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.common.TokenType.INVENTORY_LOCATION
import com.faire.core.logging.Logger
import com.faire.core.logging.proto.ProductArea
import com.faire.settings.FulfilledByFaireSetting.ENABLE_FBF_MULTI_LOCATION_261026
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton
import org.hibernate.Session

private val logger = Logger.getLogger(ProductArea.INVENTORY)

/**
 * Records on-hand change history from the location rows. Faire-managed location rows are only logged once
 * [ENABLE_FBF_MULTI_LOCATION_261026] is on, since the history shows their location.
 */
@Singleton
internal class InventoryOnHandChangeHistoryLoggingFilter @Inject constructor(
    private val settings: Settings,
) : ProductChangeHistoryLoggingFilter {
    override fun shouldLog(session: Session, entity: Any): Boolean {
        return when (entity) {
            is DbCatalogsProductOptionLocationOnHandInventoryUnit ->
                shouldLogLocation(session, entity.brandToken, entity.inventoryLocationToken)
            else -> true
        }
    }

    private fun shouldLogLocation(
        session: Session,
        brandToken: Token<BRAND>,
        inventoryLocationToken: Token<INVENTORY_LOCATION>,
    ): Boolean {
        val location = session.get(DbInventoryLocation::class.java, inventoryLocationToken)
        if (location == null) {
            logger.error(
                "Inventory location not found; skipping on-hand change history",
                mapOf("inventoryLocationToken" to inventoryLocationToken),
            )
            OnHandChangeHistoryMissingLocationMetric.increment()
            return false
        }
        return location.managedBy == InventoryLocationManagedBy.BRAND ||
            settings.get(brandToken, ENABLE_FBF_MULTI_LOCATION_261026)
    }
}

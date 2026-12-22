package com.faire.catalogs.products.inventory_signals.service

import com.faire.catalogs.inventory.api.ProductInventoryStatus
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERTS_ENABLED_261006
import com.faire.catalogs.inventory.settings.CatalogsInventorySetting.INVENTORY_ALERT_TARGET_STATUSES
import com.faire.catalogs.persistence.entities.DbCatalogProduct
import com.faire.catalogs.persistence.entities.DbProductInventoryStatusTransition
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.Clock
import com.faire.persistence.WriteSession
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
@TagProductArea(ProductArea.INVENTORY)
internal class InventoryAlertTransitionRecorder @Inject constructor(
    private val settings: Settings,
    private val clock: Clock,
    private val listeners: Set<InventoryAlertTransitionListener>,
) {

    fun maybeRecord(
        session: WriteSession,
        dbProduct: DbCatalogProduct,
        fromStatus: ProductInventoryStatus,
        toStatus: ProductInventoryStatus,
    ): ProductInventoryStatus? {
        if (!settings.get(dbProduct.brandToken, INVENTORY_ALERTS_ENABLED_261006)) {
            return null
        }
        val alertable = InventoryAlertTransitionClassifier.isAlertable(
            fromStatus = fromStatus,
            toStatus = toStatus,
            targetStatusNames = settings.get(INVENTORY_ALERT_TARGET_STATUSES),
        )
        if (!alertable) {
            return null
        }
        val transition = DbProductInventoryStatusTransition(
            brandToken = dbProduct.brandToken,
            productToken = dbProduct.token,
            fromStatus = fromStatus,
            toStatus = toStatus,
            now = clock.currentDateTime(),
        )
        session.save(transition)
        for (listener in listeners) {
            listener.onTransitionRecorded(
                session,
                transition,
            )
        }
        return toStatus
    }
}

package com.faire.catalogs.products.inventory_signals

import com.faire.catalogs.products.inventory_signals.service.InventoryAlertTransitionListener
import com.faire.core.misk.inject.KAbstractModule

internal object InventoryAlertTransitionModule : KAbstractModule() {
    override fun configure() {
        newMultibinder<InventoryAlertTransitionListener>()
    }
}

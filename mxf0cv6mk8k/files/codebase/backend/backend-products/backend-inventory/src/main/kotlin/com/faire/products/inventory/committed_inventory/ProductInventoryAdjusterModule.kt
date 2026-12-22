package com.faire.products.inventory.committed_inventory

import com.faire.core.misk.inject.KAbstractModule
import com.faire.products.inventory.ProductInventoryAdjuster

object ProductInventoryAdjusterModule : KAbstractModule() {
    override fun configure() {
        bind<ProductInventoryAdjuster>().to<RealProductInventoryAdjuster>()
    }
}

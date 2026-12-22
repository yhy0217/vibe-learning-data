package com.faire.shop_integration.faire.brand.sync

import com.faire.core.misk.inject.KAbstractModule
import com.faire.shop_integration.faire.brand.sync.inventory.InventoryPushStateStore
import com.faire.shop_integration.faire.brand.sync.inventory.RealInventoryPushStateStore
import misk.web.WebActionModule

internal class FaireBrandSyncModule : KAbstractModule() {
    override fun configure() {
        install(WebActionModule.create<GetFaireBrandSyncTimesAction>())
        install(WebActionModule.create<RunFaireBrandSyncJobAction>())

        bind<InventoryPushStateStore>().to<RealInventoryPushStateStore>()
    }
}

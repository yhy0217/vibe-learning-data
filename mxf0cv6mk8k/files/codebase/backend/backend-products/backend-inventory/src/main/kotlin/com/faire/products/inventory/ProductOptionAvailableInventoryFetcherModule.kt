package com.faire.products.inventory

import com.faire.core.misk.inject.KAbstractModule

object ProductOptionAvailableInventoryFetcherModule : KAbstractModule() {
    override fun configure() {
        bind<ProductOptionAvailableInventoryFetcher>().to<BackendProductOptionAvailableInventoryFetcher>()
        bind<ProductOptionAvailableInventoryFetcher.DataLoader>()
            .to<BackendProductOptionAvailableInventoryFetcherDataLoader>()
    }
}

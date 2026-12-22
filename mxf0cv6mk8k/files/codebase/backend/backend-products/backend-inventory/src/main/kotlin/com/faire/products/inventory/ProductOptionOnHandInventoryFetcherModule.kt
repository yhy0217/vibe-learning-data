package com.faire.products.inventory

import com.faire.core.misk.inject.KAbstractModule

object ProductOptionOnHandInventoryFetcherModule : KAbstractModule() {
    override fun configure() {
        bind<ProductOptionOnHandInventoryFetcher>().to<BackendProductOptionOnHandInventoryFetcher>()
    }
}

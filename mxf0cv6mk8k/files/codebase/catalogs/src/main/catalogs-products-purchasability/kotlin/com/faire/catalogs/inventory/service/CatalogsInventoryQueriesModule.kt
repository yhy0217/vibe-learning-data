package com.faire.catalogs.inventory.service

import com.faire.catalogs.inventory.api.ProductOptionInventoryQueryableFetcher
import com.faire.core.misk.inject.KAbstractModule

object CatalogsInventoryQueriesModule : KAbstractModule() {
    override fun configure() {
        bind<ProductOptionInventoryQueryableFetcher>().to<CatalogsProductOptionInventoryQueryableFetcher>()
    }
}

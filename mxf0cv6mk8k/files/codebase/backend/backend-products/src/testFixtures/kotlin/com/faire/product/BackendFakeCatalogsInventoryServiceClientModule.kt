package com.faire.product

import com.faire.catalogs.products.inventory.CatalogsServiceRPCInventoryClientModule
import com.faire.catalogs.products.inventory.FakeCatalogsInventoryServiceClientModule
import com.faire.core.misk.inject.KAbstractModule
import com.google.inject.util.Modules

object BackendFakeCatalogsInventoryServiceClientModule : KAbstractModule() {
    override fun configure() {
        install(
            Modules.override(CatalogsServiceRPCInventoryClientModule)
                .with(FakeCatalogsInventoryServiceClientModule),
        )
    }
}

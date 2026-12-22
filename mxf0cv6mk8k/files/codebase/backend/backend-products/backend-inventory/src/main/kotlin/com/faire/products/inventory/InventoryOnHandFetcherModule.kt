package com.faire.products.inventory

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.WireGsonFilterModule

internal object InventoryOnHandFetcherModule : KAbstractModule() {
    override fun configure() {
        install(ProductOptionOnHandInventoryFetcherModule)
        install(
            object : WireGsonFilterModule() {
                override fun configureFilters() {
                    bindFilter<ProductOptionAvailableUnitsWireFilter>()
                }
            },
        )
    }
}

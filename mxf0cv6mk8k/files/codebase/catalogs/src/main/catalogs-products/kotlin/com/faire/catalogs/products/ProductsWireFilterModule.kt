package com.faire.catalogs.products

import com.faire.core.misk.inject.KAbstractModule
import com.faire.core.wire.WireGsonFilterModule
import com.faire.wire.response_filters.AddUsdPricesFilter
import com.faire.wire.response_filters.NewProductFilter
import com.faire.wire.response_filters.ProductIsApparelFilter

internal object ProductsWireFilterModule : KAbstractModule() {
    override fun configure() {
        install(object : WireGsonFilterModule() {
            override fun configureFilters() {
                // Product and ProductOption protos are being changed to stop wiring their
                // wholesale/retailer Price fields in favour of the nested option.prices fields.
                // However we still need to populate these fields for clients, we will do that
                // during the wire filters. This filter is designed to populate the fields with USD
                // prices based on the option.prices fields (if they exist). For non-USD prices that
                // might need to be used, those are handled
                // in subsequent filters.
                bindFilter<AddUsdPricesFilter>()

                bindFilter<NewProductFilter>()
                bindFilter<ProductIsApparelFilter>()
            }
        })
    }
}

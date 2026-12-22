package com.faire.product.wire.response_filters

import com.faire.core.wire.WireGsonFilterModule

object ProductWireFiltersModule : WireGsonFilterModule() {
    override fun configureFilters() {
        bindFilter<ProductTextCapitalizationFilter>()
        bindFilter<ProductOptionProductDataFilter>()
    }
}

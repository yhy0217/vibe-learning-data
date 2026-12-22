package com.faire.layout.persistence

import com.faire.proto.data.ProductTesterPrice

internal object ProductTesterPriceOrder {
    private val geoConstraintOrder = compareBy<ProductTesterPrice, String?>(nullsFirst()) {
        it.geoConstraint?.country?.name
    }.thenBy(nullsFirst()) { it.geoConstraint?.countryGroup?.name }

    fun sortByGeoConstraint(testerPrices: List<ProductTesterPrice>): List<ProductTesterPrice> {
        return testerPrices.sortedWith(geoConstraintOrder)
    }
}

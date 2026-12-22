package com.faire.carts.filter_sections.aggregations

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.persistence.DbBrandCartEntityQueryScope
import com.faire.carts.persistence.DbBrandCartTableDefType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OnSaleAggregator @Inject constructor() :
    BrandCartToggleAggregator(optionKeyPrefix = CartFilters.SALE_PREFIX, optionValue = CartFilters.ON_SALE_VALUE) {
    override fun DbBrandCartEntityQueryScope.applyAggregationCriteria(
        brandCarts: DbBrandCartTableDefType,
    ) {
        val brandCartDetails = join(brandCarts.brandCartDetails)
        addEq(brandCartDetails.containsSale, true)
    }
}

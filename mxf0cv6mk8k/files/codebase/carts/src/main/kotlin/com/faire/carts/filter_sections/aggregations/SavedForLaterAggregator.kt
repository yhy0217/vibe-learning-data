package com.faire.carts.filter_sections.aggregations

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.persistence.DbBrandCartEntityQueryScope
import com.faire.carts.persistence.DbBrandCartTableDefType
import com.faire.proto.carts.BrandCart
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SavedForLaterAggregator @Inject constructor() :
    BrandCartToggleAggregator(optionKeyPrefix = CartFilters.SAVED_FOR_LATER_KEY_PREFIX, optionValue = CartFilters.SAVED_FOR_LATER_VALUE) {
    override fun DbBrandCartEntityQueryScope.applyAggregationCriteria(
        brandCarts: DbBrandCartTableDefType,
    ) {
        addEq(brandCarts.state, BrandCart.State.SAVED_FOR_LATER)
    }
}

package com.faire.carts.filter_sections.appliers

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.filter_sections.FilterArguments
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class OnSaleFilterApplier @Inject constructor() : FilterApplier {
    override fun updateFilterValues(filterKeys: Set<String>, filter: FilterArguments): FilterArguments {
        val selectedValue = CartFilters.getFilterValue(CartFilters.SALE_PREFIX, filterKeys)

        return filter.copy(onlyContainsSale = selectedValue == CartFilters.ON_SALE_VALUE)
    }
}

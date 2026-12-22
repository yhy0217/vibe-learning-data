package com.faire.carts.filter_sections.appliers

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.filter_sections.FilterArguments
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SavedForLaterFilterApplier @Inject constructor() : FilterApplier {
    override fun updateFilterValues(filterKeys: Set<String>, filter: FilterArguments): FilterArguments {
        val selectedValue = CartFilters.getFilterValue(CartFilters.SAVED_FOR_LATER_KEY_PREFIX, filterKeys)

        return filter.copy(onlySavedForLater = selectedValue == CartFilters.SAVED_FOR_LATER_VALUE)
    }
}

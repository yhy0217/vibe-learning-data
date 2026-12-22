package com.faire.carts.filter_sections.appliers

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.filter_sections.FilterArguments
import com.faire.common.toToken
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartCollaboratorsFilterApplier @Inject constructor() : FilterApplier {
    override fun updateFilterValues(filterKeys: Set<String>, filter: FilterArguments): FilterArguments {
        val selectedValues = CartFilters.getFilterValues(CartFilters.USER_KEY_PREFIX, filterKeys)

        return filter.copy(collaboratorUserTokens = selectedValues.map { it.toToken() })
    }
}

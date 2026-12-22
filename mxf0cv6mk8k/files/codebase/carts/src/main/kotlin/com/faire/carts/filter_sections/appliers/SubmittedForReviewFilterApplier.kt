package com.faire.carts.filter_sections.appliers

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.filter_sections.FilterArguments
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SubmittedForReviewFilterApplier @Inject constructor() : FilterApplier {
    override fun updateFilterValues(filterKeys: Set<String>, filter: FilterArguments): FilterArguments {
        val selectedValue = CartFilters.getFilterValue(CartFilters.SUBMITTED_FOR_REVIEW_KEY_PREFIX, filterKeys)

        return filter.copy(submittedForReview = selectedValue == CartFilters.SUBMITTED_FOR_REVIEW_VALUE)
    }
}

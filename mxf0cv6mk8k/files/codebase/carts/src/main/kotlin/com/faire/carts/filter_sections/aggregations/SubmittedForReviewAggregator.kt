package com.faire.carts.filter_sections.aggregations

import com.faire.carts.filter_sections.CartFilters
import com.faire.carts.persistence.DbBrandCartEntityQueryScope
import com.faire.carts.persistence.DbBrandCartTableDefType
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SubmittedForReviewAggregator @Inject constructor() : BrandCartToggleAggregator(
    optionKeyPrefix = CartFilters.SUBMITTED_FOR_REVIEW_KEY_PREFIX,
    optionValue = CartFilters.SUBMITTED_FOR_REVIEW_VALUE,
) {
    override fun DbBrandCartEntityQueryScope.applyAggregationCriteria(
        brandCarts: DbBrandCartTableDefType,
    ) {
        val reviewEvents = join(brandCarts.brandCartReviewEvents)
        addIsNull(reviewEvents.cancelledAt)
    }
}

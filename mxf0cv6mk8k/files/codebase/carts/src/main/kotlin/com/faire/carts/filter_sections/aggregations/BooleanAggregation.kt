package com.faire.carts.filter_sections.aggregations

import com.faire.carts.filter_sections.CartFilters

internal data class BooleanAggregation(
    private val optionKeyPrefix: String,
    private val optionValue: String,
    private val hasResult: Boolean,
) : AggregationResult {
    override val resultCountsByOptionKey: Map<String, Long> = mapOf(
        CartFilters.buildOptionKey(optionKeyPrefix, optionValue) to if (hasResult) 1L else 0L,
    )
}

package com.faire.carts.filter_sections.aggregations

/**
 * Computed aggregations for a retailer's cart.
 *
 * The aggregations should contain all possible filter options, including those that have zero results.
 */
internal interface AggregationResult {
    val resultCountsByOptionKey: Map<String, Long>
}

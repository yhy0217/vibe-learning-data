package com.faire.carts.filter_sections.aggregations

internal interface ConditionalAggregator {
    fun canApplyFilter(): Boolean
}

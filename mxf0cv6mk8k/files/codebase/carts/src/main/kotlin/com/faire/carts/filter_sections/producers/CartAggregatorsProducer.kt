package com.faire.carts.filter_sections.producers

import com.faire.carts.filter_sections.aggregations.CartAggregator
import com.faire.carts.filter_sections.aggregations.ConditionalAggregator
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class CartAggregatorsProducer @Inject constructor(
    private val cartAggregators: Set<@JvmSuppressWildcards CartAggregator>,
) : Producer {
    @Produces
    fun produce(): Set<CartAggregator> {
        return cartAggregators.filter { it !is ConditionalAggregator || it.canApplyFilter() }.toSet()
    }
}

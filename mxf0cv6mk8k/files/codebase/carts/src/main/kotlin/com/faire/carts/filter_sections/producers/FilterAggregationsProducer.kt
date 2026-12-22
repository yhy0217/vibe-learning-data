package com.faire.carts.filter_sections.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.filter_sections.aggregations.CartAggregator
import com.faire.common.reduceMerge
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FilterAggregationsProducer @Inject constructor() : Producer {
    @Produces
    fun produces(
        cachedResult: CachedFilterSectionsProducer.CachedFilterSectionsResult,
        @Batched(batchSize = 1) cartAggregators: Set<CartAggregator>,
        request: ValidatedGetCartRequest,
    ): Map<String, Long> {
        // This implies the filters have been cached, so we don't need to compute aggregations since they will never be used downstream
        if (!cachedResult.shouldComputeAggregations) return mapOf()

        return cartAggregators
            .map { it.computeAggregations(request.retailerToken, request.cartToken).resultCountsByOptionKey }
            .reduceMerge(Long::plus)
    }
}

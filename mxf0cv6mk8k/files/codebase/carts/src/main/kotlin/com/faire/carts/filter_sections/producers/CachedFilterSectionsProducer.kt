package com.faire.carts.filter_sections.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.filter_sections.cache.CartFilterSectionsCache
import com.faire.carts.filter_sections.producers.CachedFilterSectionsProducer.CachedFilterSectionsResult
import com.faire.carts.producers.qualifiers.IsOnSaleCartPrioritizationEnabled
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.FilterSection
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val CACHE_MISS = CachedFilterSectionsResult(filterSections = listOf(), shouldComputeAggregations = true)

@Singleton
internal class CachedFilterSectionsProducer @Inject constructor(
    private val cartFilterSectionsCache: CartFilterSectionsCache,
) : Producer {

    @Produces
    fun produce(
        validatedGetCartRequest: ValidatedGetCartRequest,
        @IsOnSaleCartPrioritizationEnabled isOnSaleCartPrioritizationEnabled: Boolean,
    ): CachedFilterSectionsResult {
        val retrievalParams = validatedGetCartRequest.retrievalParams as? PaginatedFilteredBrandCartRetrievalParams
            ?: return CACHE_MISS

        val cachedSections = cartFilterSectionsCache.get(
            cartToken = validatedGetCartRequest.cartToken,
            cursor = retrievalParams.cursor,
            isOnSaleCartPrioritizationEnabled = isOnSaleCartPrioritizationEnabled,
        ) ?: return CACHE_MISS

        return CachedFilterSectionsResult(cachedSections, shouldComputeAggregations = false)
    }

    data class CachedFilterSectionsResult(
        val filterSections: List<FilterSection>,
        val shouldComputeAggregations: Boolean,
    )
}

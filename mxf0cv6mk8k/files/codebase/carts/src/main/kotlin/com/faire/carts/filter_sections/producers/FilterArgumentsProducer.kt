package com.faire.carts.filter_sections.producers

import com.faire.carts.ValidatedGetCartRequest
import com.faire.carts.ValidatedGetCartRequest.BrandCartRetrievalParams.FilteredBrandCartRetrievalParams.PaginatedFilteredBrandCartRetrievalParams
import com.faire.carts.filter_sections.FilterArguments
import com.faire.carts.filter_sections.appliers.FilterApplier
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class FilterArgumentsProducer @Inject internal constructor(
    private val filterAppliers: Set<@JvmSuppressWildcards FilterApplier>,
) : Producer {
    @Produces
    fun produces(
        validatedGetCartRequest: ValidatedGetCartRequest,
    ): FilterArguments {
        val retrievalParams = validatedGetCartRequest.retrievalParams as? PaginatedFilteredBrandCartRetrievalParams
            ?: return FilterArguments()

        val filterArguments = FilterArguments(retrievalParams.query)
        return filterAppliers.fold(filterArguments) { filter, applier ->
            applier.updateFilterValues(retrievalParams.filterBrandCartsByKeys, filter)
        }
    }
}

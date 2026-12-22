package com.faire.search_suggestions.producers.typeahead

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutElement.Platform

/**
 * Producer graph for empty state search suggestions.
 */
@ProducerGraph
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@TypeaheadSearchSuggestionsExecutor
@Dependency(BrandMetadataNeededProducer::class, NeedsBrandMetadata::class)
@Dependency(BrandNewProductsCountProducer::class)
@Dependency(EmptyStateBrandVisitsProducer::class)
@Dependency(EmptyStateBrandsProducer::class, TypeaheadMetadataBrands::class)
@Dependency(EmptyStatePillsProducer::class)
@Dependency(EmptyStateRecentSearchesProducer::class, EmptyStateRecentSearches::class)
@Dependency(RetailerBrandLastOrderProducer::class)
internal interface EmptyStateSearchSuggestionsProducerGraph : Producer {
    @Produces
    fun produce(
        sessionData: SessionData?,
        retailerToken: Token<RETAILER>,
        platform: Platform,
    ): EmptyStateSuggestionGroups
}

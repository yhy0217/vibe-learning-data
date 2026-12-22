package com.faire.search_suggestions.producers.typeahead

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.SessionData
import com.faire.producers.api.Dependency
import com.faire.producers.api.OptInProducerMetric.OptInGraphMetric
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.data.LayoutElement.Platform
import jakarta.inject.Qualifier

/**
 * Producer graph for typeahead search suggestions.
 *
 * Graph structure (parallel execution where possible):
 *
 * Level 1 (all in parallel):
 * - TypeaheadRecentSearchesProducer -> recentSearches
 * - TypeaheadBrandSuggestionsProducer -> brands
 * - TypeaheadQuerySuggestionsProducer -> querySuggestions
 *
 * Level 2 (all in parallel):
 * - RetailerBrandLastOrderProducer -> brandLastOrderDates (depends on the retrieved brands, not the
 *   display set, so a brand winning a slot from the pool still has a last-order date to show)
 *
 * Level 3 (all in parallel):
 * - BrandNewProductsCountProducer -> newProductsCounts (depends on the retrieved brands, sessionData,
 *   brandLastOrderDates)
 *
 * Level 4 (depends on all):
 * - TypeaheadPillsProducer -> final result
 */
@ProducerGraph(optInMetrics = [OptInGraphMetric.GRAPH_OVERHEAD])
@TagProductArea(ProductArea.SEARCH_SUGGESTIONS)
@TypeaheadSearchSuggestionsExecutor
@Dependency(BrandMetadataNeededProducer::class, NeedsBrandMetadata::class)
@Dependency(BrandNewProductsCountProducer::class)
@Dependency(RetailerBrandLastOrderProducer::class)
@Dependency(RetailerCartBrandsProducer::class)
@Dependency(TypeaheadBrandSuggestionsProducer::class)
@Dependency(TypeaheadDisplayBrandSuggestionsProducer::class)
@Dependency(TypeaheadMetadataBrandSuggestionsProducer::class, TypeaheadMetadataBrands::class)
@Dependency(TypeaheadPillsProducer::class)
@Dependency(TypeaheadQuerySuggestionsProducer::class, TypeaheadQuerySuggestions::class)
@Dependency(TypeaheadRecentSearchesProducer::class)
internal interface TypeaheadSearchSuggestionsProducerGraph : Producer {
    @Produces
    fun produce(
        sessionData: SessionData?,
        query: String,
        platform: Platform,
        @TypeaheadRequestId requestId: String,
    ): TypeaheadSuggestionGroups
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class TypeaheadSearchSuggestionsExecutor

package com.faire.search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.data.GetSearchSuggestionsEmptyPageResponse
import com.faire.search_suggestions.producers.RecentQueryTermsProducer.RecentQueryTermsComponent
import com.faire.search_suggestions.producers.RecentlyViewedBrandsProducer.RecentViewedBrandsComponent
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@SearchSuggestionsEmptyPageExecutor
@Dependency(MobileRecentItemsProducer::class, MobileRecentItemsProducer.MobileRecentItemsComponent::class)
@Dependency(NaturalLanguageSearchSuggestionsProducer::class)
@Dependency(RecentQueryTermsProducer::class, RecentQueryTermsComponent::class)
@Dependency(RecentlyViewedBrandsProducer::class, RecentViewedBrandsComponent::class)
@Dependency(SearchRecommendationsProducer::class)
@Dependency(SearchSuggestionsEmptyPageComponentsProducer::class)
@Dependency(TrendingSearchTermsProducer::class)
internal interface SearchSuggestionsEmptyPageComponentsProducerGraph : Producer {
    @Produces
    fun produce(
        requestId: String,
        retailerToken: Token<RETAILER>,
    ): GetSearchSuggestionsEmptyPageResponse
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class SearchSuggestionsEmptyPageExecutor

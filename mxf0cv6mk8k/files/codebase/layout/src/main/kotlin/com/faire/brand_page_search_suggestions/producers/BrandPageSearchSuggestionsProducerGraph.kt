package com.faire.brand_page_search_suggestions.producers

import com.faire.common.Token
import com.faire.common.TokenType.BRAND
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.data.ViewLayout
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.BRAND_PRODUCT_SEARCH_SUGGESTIONS)
@BrandPageSearchSuggestionsExecutor
@Dependency(BrandPageSearchSuggestionBrandDataProducer::class, BrandPageSearchSuggestionsBrand::class)
@Dependency(BrandPageSearchSuggestionCapitalizationProducer::class, BrandPageSearchSuggestionsCapitalizedProducts::class)
@Dependency(BrandPageSearchSuggestionProductDataProducer::class, BrandPageSearchSuggestionsProducts::class)
@Dependency(BrandPageSearchSuggestionProductsProducer::class, BrandPageProductSuggestionItems::class)
@Dependency(BrandPageSearchSuggestionRecentSearchesProducer::class, BrandPageRecentSearchSuggestionItems::class)
@Dependency(BrandPageSearchSuggestionTrendingSearchesProducer::class, BrandPageTrendingSearchSuggestionItems::class)
@Dependency(BrandPageSearchSuggestionTypePartitioner::class)
@Dependency(BrandPageSearchSuggestionsContainerProducer::class)
@Dependency(BrandPageSearchSuggestionsProducer::class)
@Dependency(BrandPageSearchSuggestionsViewLayoutProducer::class)
internal interface BrandPageSearchSuggestionsProducerGraph : Producer {
    @Produces
    fun produce(
        brandToken: Token<BRAND>,
        @Query query: String,
        @RequestId requestId: String,
    ): ViewLayout
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class BrandPageSearchSuggestionsExecutor

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class Query

@Qualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.VALUE_PARAMETER)
internal annotation class RequestId

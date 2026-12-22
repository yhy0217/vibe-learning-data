package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.events.DataFetchIdentifiers
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.ProducerGraphExecutorQualifier
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchPageFilteredComponents
import jakarta.inject.Qualifier

@ProducerGraph
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@SearchPageSDUIFilteredComponentsExecutor
@Dependency(PageSizeFromPageTemplateProducer::class, PageSize::class)
@Dependency(PageTemplateProducer::class)
@Dependency(ProcessQueryTextResponseProducer::class)
@Dependency(QueryProductsRequestProducer::class)
@Dependency(SearchBrandsProductAwareHitsProducer::class)
@Dependency(SearchPageFilteredComponentsProducer::class)
@Dependency(SearchProductsRpcSduiResponseProducer::class)
@Dependency(SearchRefinementCardProductsProducer::class)
@Dependency(SearchRefinementCardsProducer::class)
@Dependency(SearchRefinementEligibilityProducer::class)
internal interface SearchPageFilteredComponentsProducerGraph : Producer {
    @Produces
    fun produce(
        @Query query: String,
        pageNumber: Long,
        filterKeys: List<String>,
        @ReturnRetrievalAndRankingDebugInfo returnRetrievalAndRankingDebugInfo: Boolean,
        @DoQuerySpellCheck doQuerySpellCheck: Boolean,
        @RequestId requestId: String,
        dataFetchIdentifiers: DataFetchIdentifiers,
        referrerType: SearchRequestReferrerType?,
        inputType: SearchInputType?,
        @EnableBrandOffFaireQueryRewrite enableBrandOffFaireQueryRewrite: Boolean,
        imageId: String?,
        sessionData: SessionData?,
        requestInformation: RequestInformation?,
        resultType: SearchPageResultType,
        productContainerDefinition: ProductContainerDefinition? = null,
        // Not used by this graph
        missionSearchResults: List<MissionSearchResult> = listOf(),
        // Consumed by ProcessQueryTextResponseProducer; this graph does not skip translation.
        @SkipQueryTranslation skipQueryTranslation: Boolean = false,
        @ProvidedProcessQueryTextResponse processQueryTextResponse: ProcessQueryTextResponse? = null,
    ): SearchPageFilteredComponents
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class SearchPageSDUIFilteredComponentsExecutor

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
import com.faire.search.producers.SearchPageProductTilesDataProducer.Companion.SearchPageProductTilesData
import jakarta.inject.Qualifier

/*
 * Non-SDUI implementation of SearchPageFilteredComponentsProducerGraph
 */
@ProducerGraph
@TagProductArea(ProductArea.LOGGED_OUT_RETAILERS)
@SearchPageProductTilesExecutor
@Dependency(ProcessQueryTextResponseProducer::class)
@Dependency(QueryProductsRequestProducer::class)
@Dependency(SearchPageProductTilesDataProducer::class)
@Dependency(SearchProductsRpcSduiResponseProducer::class)
internal interface SearchPageProductTilesProducerGraph : Producer {
    @Produces
    fun produce(
        @Query query: String,
        pageNumber: Long,
        @PageSize pageSize: Long,
        filterKeys: List<String>,
        @ReturnRetrievalAndRankingDebugInfo returnRetrievalAndRankingDebugInfo: Boolean,
        @DoQuerySpellCheck doQuerySpellCheck: Boolean,
        @RequestId requestId: String,
        dataFetchIdentifiers: DataFetchIdentifiers,
        referrerType: SearchRequestReferrerType?,
        inputType: SearchInputType?,
        @EnableBrandOffFaireQueryRewrite enableBrandOffFaireQueryRewrite: Boolean = true,
        sessionData: SessionData?,
        imageId: String?,
        requestInformation: RequestInformation?,
        resultType: SearchPageResultType,
        productContainerDefinition: ProductContainerDefinition? = null,
        @SkipQueryTranslation skipQueryTranslation: Boolean = false,
        @ProvidedProcessQueryTextResponse processQueryTextResponse: ProcessQueryTextResponse? = null,
    ): SearchPageProductTilesData
}

@Qualifier
@ProducerGraphExecutorQualifier
@Retention(AnnotationRetention.RUNTIME)
@Target(AnnotationTarget.FUNCTION, AnnotationTarget.CLASS, AnnotationTarget.VALUE_PARAMETER)
internal annotation class SearchPageProductTilesExecutor

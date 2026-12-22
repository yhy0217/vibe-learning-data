package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.SessionData
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.SearchBrandsClient.SearchBrandsProductAwareResponse
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchPageFilteredComponents

@ProducerGraph
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@SearchPageSDUIFilteredComponentsExecutor
@Dependency(MissionSearchQueryProducer::class)
@Dependency(MissionSearchResultsProducer::class)
@Dependency(PageTemplateProducer::class)
@Dependency(ProcessQueryTextResponseProducer::class)
@Dependency(SearchPageFilteredComponentsProducer::class)
@Dependency(SearchRefinementCardProductsProducer::class)
@Dependency(SearchRefinementCardsProducer::class)
@Dependency(SearchRefinementEligibilityProducer::class)
internal interface MissionSearchProducerGraph : Producer {
    @Produces
    fun produce(
        @Query query: String,
        pageNumber: Long,
        @DoQuerySpellCheck doQuerySpellCheck: Boolean,
        @RequestId requestId: String,
        dataFetchIdentifiers: DataFetchIdentifiers,
        referrerType: SearchRequestReferrerType?,
        inputType: SearchInputType?,
        sessionData: SessionData?,
        requestInformation: RequestInformation?,
        resultType: SearchPageResultType,
        mission: SearchMission,
        filterKeys: List<String>,
        productContainerDefinition: ProductContainerDefinition? = null,
        // Defaulted inputs for SearchPageFilteredComponentsProducer (not produced in this graph)
        searchProductsRpcSduiResponse: SearchProductsRpcSduiResponse? = null,
        searchBrandsRpcResponse: SearchBrandsProductAwareResponse? = null,
        queryProductsRequest: QueryProductsRequest = QueryProductsRequest(),
        // Consumed by ProcessQueryTextResponseProducer; this graph does not skip translation.
        @SkipQueryTranslation skipQueryTranslation: Boolean = false,
        @ProvidedProcessQueryTextResponse processQueryTextResponse: ProcessQueryTextResponse? = null,
    ): SearchPageFilteredComponents
}

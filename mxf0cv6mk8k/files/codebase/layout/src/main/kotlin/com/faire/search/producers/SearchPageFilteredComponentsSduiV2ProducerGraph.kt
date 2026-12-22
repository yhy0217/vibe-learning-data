package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.events.DataFetchIdentifiers
import com.faire.producers.api.Dependency
import com.faire.producers.api.Producer
import com.faire.producers.api.ProducerGraph
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchPageResultType
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.retailers.discovery_speed.DiscoverySpeedBundleH127XpResolver
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchPageFilteredComponents
import jakarta.inject.Inject
import jakarta.inject.Singleton

@ProducerGraph
@TagProductArea(ProductArea.LAYOUT_SERVICE)
@SearchPageSDUIFilteredComponentsExecutor
@Dependency(PageSizeFromPageTemplateProducer::class, PageSize::class)
@Dependency(PageTemplateProducer::class)
@Dependency(ProcessQueryTextResponseProducer::class)
@Dependency(QueryProductsRequestProducer::class)
@Dependency(SearchPageFilteredComponentsSduiV2Producer::class)
@Dependency(SearchProductsSduiV2ResponseProducer::class)
@Dependency(SearchRefinementCardProductsProducer::class)
@Dependency(SearchRefinementCardsProducer::class)
@Dependency(SearchSduiV2RefinementEligibilityProducer::class)
internal interface SearchPageFilteredComponentsSduiV2ProducerGraph : Producer {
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
        @SkipQueryTranslation skipQueryTranslation: Boolean = false,
        @ProvidedProcessQueryTextResponse processQueryTextResponse: ProcessQueryTextResponse? = null,
    ): SearchPageFilteredComponents
}

@Singleton
internal class SearchSduiV2RefinementEligibilityProducer @Inject constructor(
    private val searchRefinementEligibilityProducer: SearchRefinementEligibilityProducer,
    private val discoverySpeedBundleH127XpResolver: DiscoverySpeedBundleH127XpResolver,
    private val searchRefinementPlacementFetchResolver: SearchRefinementPlacementFetchResolver,
) : Producer {
    @Produces
    fun produces(
        sessionData: SessionData?,
        pageNumber: Long,
        resultType: SearchPageResultType,
        referrerType: SearchRequestReferrerType?,
        processQueryTextResponse: ProcessQueryTextResponse,
    ): Boolean {
        val isEligible = searchRefinementEligibilityProducer.produces(
            sessionData = sessionData,
            pageNumber = pageNumber,
            resultType = resultType,
            referrerType = referrerType,
            processQueryTextResponse = processQueryTextResponse,
        )
        if (!isEligible) return false

        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        val isSpeedXpEnabled = discoverySpeedBundleH127XpResolver.isWave1Active(
            retailerSessionData = retailerSessionData,
            recordAssignment = true,
        )
        if (!isSpeedXpEnabled) return true

        return RefinementCardPlacement.entries.any { placement ->
            searchRefinementPlacementFetchResolver.shouldFetch(retailerSessionData, placement)
        }
    }
}

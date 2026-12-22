package com.faire.search.producers

import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.search.producers.RefinementCardPlacement.GRID_END
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchPageFilteredComponents
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchResults
import com.faire.search.toQueryCorrection
import com.faire.settings.Settings

internal object SearchPageFilteredComponentsFactory {
    fun createSearchPageFilteredComponents(
        requestId: String,
        sessionData: SessionData?,
        pageTemplate: PageTemplateSelector.PageTemplateData,
        searchResults: SearchResults,
        queryProductsRequest: QueryProductsRequest,
        processQueryTextResponse: ProcessQueryTextResponse,
        refinementCards: RefinementCardsByPlacement,
        settings: Settings,
    ): SearchPageFilteredComponents {
        val englishQuery = processQueryTextResponse.processedQueryTexts?.englishQuery
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData)

        return SearchPageFilteredComponents(
            requestId = requestId,
            pageTemplate = pageTemplate,
            searchResults = searchResults,
            queryProductsRequest = queryProductsRequest,
            englishQuery = englishQuery,
            queryCorrection = processQueryTextResponse.toQueryCorrection(),
            refinementCards = retailerSessionData
                ?.let { refinementCards.filterPlacements { placement -> settings.get(it, placement.setting) } }
                ?: RefinementCardsByPlacement(mapOf()),
            eligibleForGridEndRefinement = refinementCards[GRID_END].isNotEmpty(),
        )
    }
}

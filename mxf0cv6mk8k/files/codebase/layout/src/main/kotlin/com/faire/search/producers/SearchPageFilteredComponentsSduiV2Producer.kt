package com.faire.search.producers

import com.faire.core.session.SessionData
import com.faire.layout.page_template.PageTemplateSelector
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchProductsSduiV2Response
import com.faire.proto.search.ContainerType
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchPageFilteredComponents
import com.faire.search.producers.SearchPageFilteredComponentsProducer.SearchResults
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

@Singleton
internal class SearchPageFilteredComponentsSduiV2Producer @Inject constructor(
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        @RequestId requestId: String,
        sessionData: SessionData?,
        pageTemplate: PageTemplateSelector.PageTemplateData,
        searchProductsSduiV2Response: SearchProductsSduiV2Response,
        queryProductsRequest: QueryProductsRequest,
        processQueryTextResponse: ProcessQueryTextResponse,
        refinementCards: RefinementCardsByPlacement,
    ): SearchPageFilteredComponents {
        return SearchPageFilteredComponentsFactory.createSearchPageFilteredComponents(
            requestId = requestId,
            sessionData = sessionData,
            pageTemplate = pageTemplate,
            searchResults = SearchResults.ProductSearchResults(
                v2Response = normalizePrimaryGridPageNumber(
                    response = searchProductsSduiV2Response,
                    isOneBasedPageNumber = queryProductsRequest.isOneBasedPageNumber,
                ),
            ),
            queryProductsRequest = queryProductsRequest,
            processQueryTextResponse = processQueryTextResponse,
            refinementCards = refinementCards,
            settings = settings,
        )
    }

    companion object {
        internal fun normalizePrimaryGridPageNumber(
            response: SearchProductsSduiV2Response,
            isOneBasedPageNumber: Boolean?,
        ): SearchProductsSduiV2Response {
            return response.copy(
                containers = response.containers.map { container ->
                    if (container.type != ContainerType.PRIMARY_GRID) {
                        return@map container
                    }
                    val pagination = container.sduiPaginationData ?: return@map container
                    container.copy(
                        sduiPaginationData = pagination.copy(
                            pageNumber = ProductSearchSduiPageNumberNormalizer.toClientFacingPageNumber(
                                responsePageNumber = pagination.pageNumber,
                                isOneBasedPageNumber = isOneBasedPageNumber,
                            ),
                        ),
                    )
                },
            )
        }
    }
}

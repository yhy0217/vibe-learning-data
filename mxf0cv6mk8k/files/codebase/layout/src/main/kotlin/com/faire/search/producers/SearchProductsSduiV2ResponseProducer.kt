package com.faire.search.producers

import com.faire.core.session.RequestInformation
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.events.DataFetchIdentifiers
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchProductsSduiV2Response
import com.faire.proto.data.SearchSduiContainerRequest
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.proto.search.ContainerType
import com.faire.search.SearchProductsClient
import com.faire.search.settings.SearchProductPageSettings
import com.faire.settings.Settings
import jakarta.inject.Inject
import jakarta.inject.Singleton

private val TOP_PICKS_CONTAINER_REQUEST = SearchSduiContainerRequest(
    type = ContainerType.TOP_PICKS,
    productContainerDefinition = ProductContainerDefinition(
        productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_TOP_PICKS,
    ),
)

@Singleton
internal class SearchProductsSduiV2ResponseProducer @Inject constructor(
    private val searchClient: SearchProductsClient,
    private val settings: Settings,
) : Producer {
    @Produces
    fun produces(
        dataFetchIdentifiers: DataFetchIdentifiers,
        processQueryTextResponse: ProcessQueryTextResponse,
        queryProductsRequest: QueryProductsRequest,
        sessionData: SessionData?,
        requestInformation: RequestInformation?,
    ): SearchProductsSduiV2Response {
        // disableAds is not on this request; if a container must skip ads, set it on that
        // SearchSduiContainerRequest.
        // returnCalibratedRankingScore is for legacy search missions only; if a v2 caller needs
        // it, migrate that caller onto search multi-container infra.
        val response = searchClient.fetchProductsSduiV2(
            processQueryTextResponse = processQueryTextResponse,
            queryProductsRequest = queryProductsRequest,
            dataFetchIdentifiers = dataFetchIdentifiers,
            requestedContainers = requestedContainers(queryProductsRequest, sessionData),
        )
        val primaryGrid = response.containers.firstOrNull { it.type == ContainerType.PRIMARY_GRID }
        ProductSearchSduiPageSizeValidator.validate(
            responseGridProductCount = primaryGrid?.products?.size ?: 0,
            responsePageNumber = primaryGrid?.sduiPaginationData?.pageNumber,
            responsePageCount = primaryGrid?.sduiPaginationData?.pageCount,
            queryProductsRequest = queryProductsRequest,
            sessionData = sessionData,
            requestInformation = requestInformation,
        )
        return response
    }

    private fun requestedContainers(
        queryProductsRequest: QueryProductsRequest,
        sessionData: SessionData?,
    ): List<SearchSduiContainerRequest> {
        return if (isTopPicksEnabled(queryProductsRequest, sessionData)) {
            DEFAULT_REQUESTED_CONTAINERS + TOP_PICKS_CONTAINER_REQUEST
        } else {
            DEFAULT_REQUESTED_CONTAINERS
        }
    }

    private fun isTopPicksEnabled(queryProductsRequest: QueryProductsRequest, sessionData: SessionData?): Boolean {
        if (queryProductsRequest.filterKeys.isEmpty()) return false
        val retailerSessionData = RetailerSessionData.fromSessionData(sessionData) ?: return false
        return settings.getAndRecordAssignment(retailerSessionData, SearchProductPageSettings.PRODUCT_SEARCH_TOP_PICKS_261118)
    }

    companion object {
        // IRRELEVANCE_CAROUSEL and BRAND_RELATED have no productContainerDefinition on purpose: no retrieval strategy
        // fills them in product search. Their products are segmented out of the primary ranking, and a surface is only
        // logged for a strategy that runs, so a definition here would never be read.
        val DEFAULT_REQUESTED_CONTAINERS = listOf(
            SearchSduiContainerRequest(
                type = ContainerType.PRIMARY_GRID,
                returnSettingsToAssignOnResultsView = true,
                productContainerDefinition = ProductContainerDefinition(
                    productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_PRIMARY_RESULTS,
                ),
            ),
            SearchSduiContainerRequest(type = ContainerType.IRRELEVANCE_CAROUSEL),
            SearchSduiContainerRequest(type = ContainerType.BRAND_RELATED),
        )
    }
}

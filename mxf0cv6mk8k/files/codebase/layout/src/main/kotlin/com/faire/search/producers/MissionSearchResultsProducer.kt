package com.faire.search.producers

import com.faire.events.DataFetchIdentifiers
import com.faire.producers.api.Batched
import com.faire.producers.api.Producer
import com.faire.producers.api.Produces
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.search.SearchProductsClient
import com.faire.search.SearchQueryProcessingClient
import jakarta.inject.Inject
import jakarta.inject.Singleton

private const val MISSION_SEARCH_BATCH_SIZE = 1
private const val DEFAULT_MISSION_PAGE_SIZE = 1000L

@Singleton
internal class MissionSearchResultsProducer @Inject constructor(
    private val searchProductsClient: SearchProductsClient,
    private val searchQueryProcessingClient: SearchQueryProcessingClient,
) : Producer {
    @Produces
    fun produces(
        @Batched(MISSION_SEARCH_BATCH_SIZE) missionSearchQueries: List<MissionSearchQuery>,
        filterKeys: List<String>,
        dataFetchIdentifiers: DataFetchIdentifiers,
        productContainerDefinition: ProductContainerDefinition? = null,
    ): List<MissionSearchResult> {
        if (missionSearchQueries.isEmpty()) return listOf()

        // All fan-out branches share the boundary root data fetch ID so that the per-branch
        // `search_data_fetch_requests` rows can be joined back to Layout's `impression_requests`
        // row. Each branch's service hop still gets its own `serviceDataFetchId`, minted by the
        // search RPC handler from the proto envelope.
        val rootDataFetchId = dataFetchIdentifiers.rootDataFetchId
        return missionSearchQueries.map { missionQuery ->
            val processQueryTextResponse = searchQueryProcessingClient.processQueryText(
                query = missionQuery.query,
                requestId = rootDataFetchId,
                doQuerySpellCheck = false,
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
            )
            val queryProductsRequest = QueryProductsRequest(
                query = processQueryTextResponse.rawQueryText,
                pageNumber = 1,
                pageSize = DEFAULT_MISSION_PAGE_SIZE,
                isOneBasedPageNumber = true,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
                filterKeys = filterKeys,
                referrer = SearchRequestReferrer(referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION),
                productContainerDefinition = productContainerDefinition,
            )
            // Part of the post-ranking cache key, so this must match LayoutSDUISearchPageFetcher.
            val returnCalibratedRankingScore = missionQuery.retailerToken != null
            val response = searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = processQueryTextResponse,
                requestId = rootDataFetchId,
                returnSettingsToAssignOnResultsView = false,
                queryProductsRequest = queryProductsRequest,
                retrievalTopKOverride = missionQuery.retrievalTopKOverride,
                disableAds = true,
                returnCalibratedRankingScore = returnCalibratedRankingScore,
                dataFetchIdentifiers = dataFetchIdentifiers,
            )

            MissionSearchResult(
                query = missionQuery.query,
                missionToken = missionQuery.missionToken,
                missionSummary = missionQuery.missionSummary,
                basisQueries = missionQuery.basisQueries,
                requestId = rootDataFetchId,
                response = response,
            )
        }
    }
}

data class MissionSearchResult(
    val query: String,
    val missionToken: String,
    val missionSummary: String,
    val basisQueries: List<String>,
    val requestId: String,
    val response: SearchProductsRpcSduiResponse,
)

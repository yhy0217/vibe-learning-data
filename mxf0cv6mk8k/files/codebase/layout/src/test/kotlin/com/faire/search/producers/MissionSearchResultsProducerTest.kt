package com.faire.search.producers

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.events.DataFetchIdentifiers
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchRequestReferrer
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.proto.logging.ProductContainerDefinition
import com.faire.proto.logging.ProductSurfaceContainer
import com.faire.search.SearchProductsClient
import com.faire.search.SearchQueryProcessingClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

private val MISSIONS_GRID_CONTAINER_DEFINITION = ProductContainerDefinition(
    productSurfaceContainer = ProductSurfaceContainer.SEARCH_PRODUCT_RESULTS_MISSIONS_RESULTS_GRID,
)

@TagProductArea(ProductArea.SEARCH)
internal class MissionSearchResultsProducerTest {

    private val searchProductsClient = mockk<SearchProductsClient>()
    private val searchQueryProcessingClient = mockk<SearchQueryProcessingClient>()
    private val producer = MissionSearchResultsProducer(
        searchProductsClient = searchProductsClient,
        searchQueryProcessingClient = searchQueryProcessingClient,
    )

    private val dataFetchIdentifiers = DataFetchIdentifiers(
        rootDataFetchId = "root_id",
        serviceDataFetchId = "service_id",
    )

    @Test
    fun `returns empty list when input is empty`() {
        val result = producer.produces(
            missionSearchQueries = listOf(),
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `processes single query and returns result`() {
        val query = createQuery(query = "candles", missionToken = "m_token1")
        val processQueryTextResponse = ProcessQueryTextResponse(rawQueryText = "candles")
        val sduiResponse = SearchProductsRpcSduiResponse()

        every {
            searchQueryProcessingClient.processQueryText(
                query = "candles",
                requestId = any(),
                doQuerySpellCheck = false,
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
            )
        } returns processQueryTextResponse

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = processQueryTextResponse,
                requestId = any(),
                returnSettingsToAssignOnResultsView = false,
                queryProductsRequest = any(),
                disableAds = true,
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } returns sduiResponse

        val result = producer.produces(
            missionSearchQueries = listOf(query),
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(result).hasSize(1)
        assertThat(result[0].query).isEqualTo("candles")
        assertThat(result[0].missionToken).isEqualTo("m_token1")
        assertThat(result[0].response).isEqualTo(sduiResponse)
        assertThat(result[0].requestId).isEqualTo("root_id")
    }

    @Test
    fun `processes multiple queries and returns results in order`() {
        val queries = listOf(
            createQuery(query = "candles", missionToken = "m_token1"),
            createQuery(query = "vases", missionToken = "m_token1"),
        )
        val processQueryTextResponse1 = ProcessQueryTextResponse(rawQueryText = "candles")
        val processQueryTextResponse2 = ProcessQueryTextResponse(rawQueryText = "vases")
        val sduiResponse1 = SearchProductsRpcSduiResponse(suggestedBrandToken = "candles_brand")
        val sduiResponse2 = SearchProductsRpcSduiResponse(suggestedBrandToken = "vases_brand")

        every {
            searchQueryProcessingClient.processQueryText(
                query = "candles",
                requestId = any(),
                doQuerySpellCheck = false,
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
            )
        } returns processQueryTextResponse1

        every {
            searchQueryProcessingClient.processQueryText(
                query = "vases",
                requestId = any(),
                doQuerySpellCheck = false,
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
            )
        } returns processQueryTextResponse2

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = processQueryTextResponse1,
                requestId = any(),
                returnSettingsToAssignOnResultsView = false,
                queryProductsRequest = any(),
                disableAds = true,
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } returns sduiResponse1

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = processQueryTextResponse2,
                requestId = any(),
                returnSettingsToAssignOnResultsView = false,
                queryProductsRequest = any(),
                disableAds = true,
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } returns sduiResponse2

        val result = producer.produces(
            missionSearchQueries = queries,
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(result).hasSize(2)
        assertThat(result[0].query).isEqualTo("candles")
        assertThat(result[0].response).isEqualTo(sduiResponse1)
        assertThat(result[1].query).isEqualTo("vases")
        assertThat(result[1].response).isEqualTo(sduiResponse2)
    }

    @Test
    fun `uses SEARCH_INPUT_TYPE_MISSION and disables spell check`() {
        val query = createQuery(query = "test", missionToken = "m_token")
        var capturedInputType: SearchInputType? = null
        var capturedDoSpellCheck: Boolean? = null
        var capturedDisableQueryRewrite: Boolean? = null

        every {
            searchQueryProcessingClient.processQueryText(
                query = any(),
                requestId = any(),
                doQuerySpellCheck = any(),
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = any(),
                disableQueryRewrite = any(),
            )
        } answers {
            capturedDoSpellCheck = arg(2)
            capturedInputType = arg(4)
            capturedDisableQueryRewrite = arg(6)
            ProcessQueryTextResponse(rawQueryText = "test")
        }

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = any(),
                requestId = any(),
                returnSettingsToAssignOnResultsView = false,
                queryProductsRequest = any(),
                disableAds = true,
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } returns SearchProductsRpcSduiResponse()

        val result = producer.produces(
            missionSearchQueries = listOf(query),
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(result).hasSize(1)
        assertThat(capturedInputType).isEqualTo(SearchInputType.SEARCH_INPUT_TYPE_MISSION)
        assertThat(capturedDoSpellCheck).isFalse()
        assertThat(capturedDisableQueryRewrite).isFalse()
    }

    @Test
    fun `passes filterKeys to QueryProductsRequest`() {
        val query = createQuery(query = "candles", missionToken = "m_token")
        val processQueryTextResponse = ProcessQueryTextResponse(rawQueryText = "candles")
        var capturedRequest: QueryProductsRequest? = null

        every {
            searchQueryProcessingClient.processQueryText(
                query = any(),
                requestId = any(),
                doQuerySpellCheck = any(),
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = any(),
            )
        } returns processQueryTextResponse

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = any(),
                requestId = any(),
                returnSettingsToAssignOnResultsView = any(),
                queryProductsRequest = any(),
                disableAds = any(),
                dataFetchIdentifiers = any(),
            )
        } answers {
            capturedRequest = arg(3)
            SearchProductsRpcSduiResponse()
        }

        producer.produces(
            missionSearchQueries = listOf(query),
            filterKeys = listOf("filter_key_1", "filter_key_2"),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(capturedRequest).isNotNull()
        assertThat(capturedRequest!!.filterKeys).containsExactly("filter_key_1", "filter_key_2")
    }

    @Test
    fun `constructs QueryProductsRequest with correct parameters`() {
        val query = createQuery(query = "candles", missionToken = "m_token")
        val processQueryTextResponse = ProcessQueryTextResponse(rawQueryText = "candles")
        var capturedRequest: QueryProductsRequest? = null

        every {
            searchQueryProcessingClient.processQueryText(
                query = any(),
                requestId = any(),
                doQuerySpellCheck = any(),
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = any(),
            )
        } returns processQueryTextResponse

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = any(),
                requestId = any(),
                returnSettingsToAssignOnResultsView = any(),
                queryProductsRequest = any(),
                disableAds = any(),
                dataFetchIdentifiers = any(),
            )
        } answers {
            capturedRequest = arg(3)
            SearchProductsRpcSduiResponse()
        }

        producer.produces(
            missionSearchQueries = listOf(query),
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
            productContainerDefinition = MISSIONS_GRID_CONTAINER_DEFINITION,
        )

        assertThat(capturedRequest).isNotNull()
        assertThat(capturedRequest!!.productContainerDefinition).isEqualTo(MISSIONS_GRID_CONTAINER_DEFINITION)
        assertThat(capturedRequest!!.query).isEqualTo("candles")
        assertThat(capturedRequest!!.pageNumber).isEqualTo(1)
        assertThat(capturedRequest!!.pageSize).isEqualTo(1000L)
        assertThat(capturedRequest!!.isOneBasedPageNumber).isTrue()
        assertThat(capturedRequest!!.inputType).isEqualTo(SearchInputType.SEARCH_INPUT_TYPE_MISSION)
        assertThat(capturedRequest!!.referrer).isEqualTo(
            SearchRequestReferrer(referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION),
        )
    }

    @Test
    fun `all fan-out branches share the same root data fetch ID`() {
        val queries = listOf(
            createQuery(query = "q1", missionToken = "m_token"),
            createQuery(query = "q2", missionToken = "m_token"),
        )
        val processQueryTextResponse = ProcessQueryTextResponse(rawQueryText = "q")

        every {
            searchQueryProcessingClient.processQueryText(
                query = any(),
                requestId = any(),
                doQuerySpellCheck = any(),
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = any(),
            )
        } returns processQueryTextResponse

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = any(),
                requestId = any(),
                returnSettingsToAssignOnResultsView = any(),
                queryProductsRequest = any(),
                disableAds = any(),
                dataFetchIdentifiers = any(),
            )
        } returns SearchProductsRpcSduiResponse()

        val result = producer.produces(
            missionSearchQueries = queries,
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(result).hasSize(2)
        assertThat(result[0].requestId).isEqualTo("root_id")
        assertThat(result[1].requestId).isEqualTo("root_id")
    }

    @Test
    fun `propagates dataFetchIdentifiers to fetchProductsSdui`() {
        val query = createQuery(query = "candles", missionToken = "m_token")
        val processQueryTextResponse = ProcessQueryTextResponse(rawQueryText = "candles")
        var capturedRequestId: String? = null
        var capturedDataFetchIdentifiers: DataFetchIdentifiers? = null

        every {
            searchQueryProcessingClient.processQueryText(
                query = any(),
                requestId = any(),
                doQuerySpellCheck = any(),
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = any(),
            )
        } returns processQueryTextResponse

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = any(),
                requestId = any(),
                returnSettingsToAssignOnResultsView = any(),
                queryProductsRequest = any(),
                disableAds = any(),
                dataFetchIdentifiers = any(),
            )
        } answers {
            capturedRequestId = arg(1)
            capturedDataFetchIdentifiers = arg(7)
            SearchProductsRpcSduiResponse()
        }

        producer.produces(
            missionSearchQueries = listOf(query),
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(capturedRequestId).isEqualTo("root_id")
        assertThat(capturedDataFetchIdentifiers).isEqualTo(dataFetchIdentifiers)
    }

    @Test
    fun `requests calibrated scores only when the query carries a retailer token`() {
        val signedIn = createQuery("candles", "m_token", retailerToken = Token.generate<RETAILER>())
        val cacheRefresh = createQuery("vases", "m_token")
        val signedInQuery = stubQueryProcessing("candles")
        val cacheRefreshQuery = stubQueryProcessing("vases")
        stubProductSearch(signedInQuery, returnCalibratedRankingScore = true)
        stubProductSearch(cacheRefreshQuery, returnCalibratedRankingScore = false)

        val result = producer.produces(
            missionSearchQueries = listOf(signedIn, cacheRefresh),
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(result.map { it.query }).containsExactly("candles", "vases")
    }

    @Test
    fun `passes the query's retrieval top K override to the product search`() {
        val query = createQuery("candles", "m_token").copy(retrievalTopKOverride = 100)
        val processQueryTextResponse = stubQueryProcessing("candles")
        var capturedRetrievalTopKOverride: Int? = null
        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = processQueryTextResponse,
                requestId = any(),
                returnSettingsToAssignOnResultsView = any(),
                queryProductsRequest = any(),
                retrievalTopKOverride = any(),
                disableAds = any(),
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } answers {
            capturedRetrievalTopKOverride = arg(4)
            SearchProductsRpcSduiResponse()
        }

        producer.produces(
            missionSearchQueries = listOf(query),
            filterKeys = listOf(),
            dataFetchIdentifiers = dataFetchIdentifiers,
        )

        assertThat(capturedRetrievalTopKOverride).isEqualTo(100)
    }

    private fun stubProductSearch(
        processQueryTextResponse: ProcessQueryTextResponse,
        returnCalibratedRankingScore: Boolean,
    ) {
        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = processQueryTextResponse,
                requestId = any(),
                returnSettingsToAssignOnResultsView = false,
                queryProductsRequest = any(),
                disableAds = true,
                returnCalibratedRankingScore = returnCalibratedRankingScore,
                dataFetchIdentifiers = any(),
            )
        } returns SearchProductsRpcSduiResponse()
    }

    private fun createQuery(
        query: String,
        missionToken: String,
        retailerToken: Token<RETAILER>? = null,
    ): MissionSearchQuery = MissionSearchQuery(
        query = query,
        missionToken = missionToken,
        missionSummary = "summary",
        basisQueries = listOf(),
        retailerToken = retailerToken,
    )

    private fun stubQueryProcessing(query: String): ProcessQueryTextResponse {
        val response = ProcessQueryTextResponse(rawQueryText = query)
        every {
            searchQueryProcessingClient.processQueryText(
                query = query,
                requestId = any(),
                doQuerySpellCheck = false,
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = SearchInputType.SEARCH_INPUT_TYPE_MISSION,
            )
        } returns response
        return response
    }
}

package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.events.DataFetchIdentifiers
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.proto.data.ProcessQueryTextResponse
import com.faire.proto.data.QueryProductsRequest
import com.faire.proto.data.SearchInputType
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.proto.data.SearchRequestReferrer.SearchRequestReferrerType
import com.faire.search.SearchProductsClient
import com.faire.search.SearchQueryProcessingClient
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

/**
 * Tests the mission-specific producer chain that MissionSearchProducerGraph wires together:
 * MissionSearchQueryProducer -> MissionSearchResultsProducer.
 */
@TagProductArea(ProductArea.SEARCH)
internal class MissionSearchProducerGraphTest {

    private val searchProductsClient = mockk<SearchProductsClient>()
    private val searchQueryProcessingClient = mockk<SearchQueryProcessingClient>()

    private val queryProducer = MissionSearchQueryProducer()
    private val resultsProducer = MissionSearchResultsProducer(
        searchProductsClient = searchProductsClient,
        searchQueryProcessingClient = searchQueryProcessingClient,
    )

    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    private val dataFetchIdentifiers = DataFetchIdentifiers(
        rootDataFetchId = "root_id",
        serviceDataFetchId = "service_id",
    )

    @BeforeEach
    fun setUp() {
        setupDefaultQueryProcessing()
    }

    @Test
    fun `produces search results for matching mission`() {
        val missionToken = "m_token"
        val mission = createMission(missionToken = missionToken, newQueries = listOf("candles", "vases"))
        val candlesResponse = SearchProductsRpcSduiResponse(
            suggestedBrandToken = "candles_brand",
        )
        val vasesResponse = SearchProductsRpcSduiResponse(
            suggestedBrandToken = "vases_brand",
        )

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = match { it.rawQueryText == "candles" },
                requestId = any(),
                returnSettingsToAssignOnResultsView = false,
                queryProductsRequest = any(),
                disableAds = true,
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } returns candlesResponse

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = match { it.rawQueryText == "vases" },
                requestId = any(),
                returnSettingsToAssignOnResultsView = false,
                queryProductsRequest = any(),
                disableAds = true,
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } returns vasesResponse

        val queries = runQueryProducer(mission = mission, sessionData = sessionData)
        val results = runResultsProducer(queries)

        assertThat(results).hasSize(2)
        assertThat(results.map { it.query }).containsExactly("candles", "vases")
        assertThat(results.map { it.missionToken }).containsOnly(missionToken)
        assertThat(results[0].response).isEqualTo(candlesResponse)
        assertThat(results[1].response).isEqualTo(vasesResponse)
        // Both fan-out branches share the boundary rootDataFetchId so downstream
        // search_data_fetch_requests rows join back to one impression_requests row.
        assertThat(results[0].requestId).isEqualTo("root_id")
        assertThat(results[1].requestId).isEqualTo("root_id")
    }

    @Test
    fun `produces search results for each query`() {
        val missionToken = "m_token"
        val queryStrings = (1..5).map { "query_$it" }
        val mission = createMission(missionToken = missionToken, newQueries = queryStrings)

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = any(),
                requestId = any(),
                returnSettingsToAssignOnResultsView = any(),
                queryProductsRequest = any(),
                disableAds = any(),
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } returns SearchProductsRpcSduiResponse()

        val queries = runQueryProducer(mission = mission, sessionData = sessionData)
        val results = runResultsProducer(queries)

        assertThat(queries).hasSize(5)
        assertThat(results).hasSize(5)
        assertThat(results.map { it.query }).containsExactly("query_1", "query_2", "query_3", "query_4", "query_5")
    }

    @Test
    fun `passes correct input type through the chain`() {
        val missionToken = "m_token"
        val mission = createMission(missionToken = missionToken, newQueries = listOf("candles"))
        var capturedQueryProductsRequest: QueryProductsRequest? = null

        every {
            searchProductsClient.fetchProductsSdui(
                processQueryTextResponse = any(),
                requestId = any(),
                returnSettingsToAssignOnResultsView = any(),
                queryProductsRequest = any(),
                disableAds = any(),
                returnCalibratedRankingScore = any(),
                dataFetchIdentifiers = any(),
            )
        } answers {
            capturedQueryProductsRequest = arg(3)
            SearchProductsRpcSduiResponse()
        }

        val queries = runQueryProducer(mission = mission, sessionData = sessionData)
        val results = runResultsProducer(queries)

        assertThat(results).hasSize(1)
        assertThat(capturedQueryProductsRequest).isNotNull()
        assertThat(capturedQueryProductsRequest!!.inputType)
            .isEqualTo(SearchInputType.SEARCH_INPUT_TYPE_MISSION)
        assertThat(capturedQueryProductsRequest!!.query).isEqualTo("candles")
    }

    private fun runQueryProducer(
        mission: SearchMission,
        sessionData: RetailerSessionData?,
    ): List<MissionSearchQuery> = queryProducer.produces(
        mission = mission,
        sessionData = sessionData,
    )

    private fun runResultsProducer(
        queries: List<MissionSearchQuery>,
        filterKeys: List<String> = listOf(),
    ): List<MissionSearchResult> = resultsProducer.produces(
        missionSearchQueries = queries,
        filterKeys = filterKeys,
        dataFetchIdentifiers = dataFetchIdentifiers,
    )

    private fun setupDefaultQueryProcessing() {
        every {
            searchQueryProcessingClient.processQueryText(
                query = any(),
                requestId = any(),
                doQuerySpellCheck = any(),
                referrerType = SearchRequestReferrerType.SUGGESTIONS_MISSION,
                inputType = any(),
            )
        } answers {
            ProcessQueryTextResponse(rawQueryText = arg(1))
        }
    }

    private fun createMission(
        missionToken: String,
        newQueries: List<String>,
    ): SearchMission = SearchMission(
        missionToken = missionToken,
        missionSummary = "summary",
        productToken = "p_token",
        basisQueries = listOf(),
        newQueries = newQueries,
    )
}

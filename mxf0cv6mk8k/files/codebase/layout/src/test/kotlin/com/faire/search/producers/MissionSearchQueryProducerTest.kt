package com.faire.search.producers

import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.session.SessionData
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test

@TagProductArea(ProductArea.SEARCH)
internal class MissionSearchQueryProducerTest {

    private val producer = MissionSearchQueryProducer()

    private val sessionData = mockk<RetailerSessionData>(relaxed = true)

    @Test
    fun `returns empty list when sessionData is null`() {
        val result = producer.produces(
            mission = createMission(newQueries = listOf("candles")),
            sessionData = null,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `returns empty list when sessionData is not RetailerSessionData`() {
        val nonRetailerSession = mockk<SessionData>(relaxed = true) {
            every { retailerToken } returns null
        }

        val result = producer.produces(
            mission = createMission(newQueries = listOf("candles")),
            sessionData = nonRetailerSession,
        )

        assertThat(result).isEmpty()
    }

    @Test
    fun `maps each mission query to a mission search query`() {
        val result = producer.produces(
            mission = createMission(newQueries = listOf("candles", "aromatherapy")),
            sessionData = sessionData,
        )

        assertThat(result).containsExactly(
            createExpectedQuery(query = "candles"),
            createExpectedQuery(query = "aromatherapy"),
        )
    }

    private fun createMission(newQueries: List<String>): SearchMission = SearchMission(
        missionToken = "m_token1",
        missionSummary = "summary",
        productToken = "p_token",
        basisQueries = listOf(),
        newQueries = newQueries,
    )

    private fun createExpectedQuery(query: String): MissionSearchQuery = MissionSearchQuery(
        query = query,
        missionToken = "m_token1",
        missionSummary = "summary",
        basisQueries = listOf(),
        retailerToken = sessionData.retailerToken,
    )
}

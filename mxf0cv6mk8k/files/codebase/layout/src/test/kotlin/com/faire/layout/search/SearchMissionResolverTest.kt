package com.faire.layout.search

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.session.RetailerSessionData
import com.faire.core.time.TestClock
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate.Status
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration
import java.time.Instant
import org.joda.time.Instant as JodaInstant

private const val MISSION_TOKEN = "sm_1"
private val NOW = Instant.ofEpochMilli(1_800_000_000_000L)

@TagProductArea(ProductArea.SEARCH)
internal class SearchMissionResolverTest {
    private val searchMissionsDynamoBackedDataProvider = mockk<SearchMissionsDynamoBackedDataProvider>()
    private val searchMissionEmailCandidatesDynamoDataProvider = mockk<SearchMissionEmailCandidatesDynamoDataProvider>()
    private val retailerToken = Token.generate<RETAILER>()
    private val retailerSessionData = mockk<RetailerSessionData> {
        every { retailerToken } returns this@SearchMissionResolverTest.retailerToken
    }

    private val resolver = SearchMissionResolver(
        searchMissionsDynamoBackedDataProvider = searchMissionsDynamoBackedDataProvider,
        searchMissionEmailCandidatesDynamoDataProvider = searchMissionEmailCandidatesDynamoDataProvider,
        clock = TestClock(JodaInstant(NOW.toEpochMilli())),
    )

    @BeforeEach
    fun setUp() {
        every { searchMissionsDynamoBackedDataProvider.getMission(retailerToken, MISSION_TOKEN) } returns null
        every { searchMissionEmailCandidatesDynamoDataProvider.get(retailerToken, MISSION_TOKEN) } returns null
    }

    @Test
    fun `returns the live mission without reading the email candidate`() {
        val liveMission = SearchMission(
            missionToken = MISSION_TOKEN,
            missionSummary = "Live summary",
            productToken = "p_anchor",
            basisQueries = listOf("candles"),
            newQueries = listOf("soy candles"),
        )
        every { searchMissionsDynamoBackedDataProvider.getMission(retailerToken, MISSION_TOKEN) } returns liveMission

        assertThat(resolver.resolve(retailerSessionData, MISSION_TOKEN)).isEqualTo(liveMission)
        verify(exactly = 0) { searchMissionEmailCandidatesDynamoDataProvider.get(any(), any()) }
    }

    @Test
    fun `falls back to the email candidate when the mission is no longer live`() {
        every { searchMissionEmailCandidatesDynamoDataProvider.get(retailerToken, MISSION_TOKEN) } returns
            candidate(expirationAfter = NOW.plus(Duration.ofDays(1)))

        assertThat(resolver.resolve(retailerSessionData, MISSION_TOKEN)).isEqualTo(
            SearchMission(
                missionToken = MISSION_TOKEN,
                missionSummary = "Summer candles",
                productToken = "",
                basisQueries = listOf("candles", "summer decor"),
                newQueries = listOf("citronella candles", "outdoor lanterns"),
            ),
        )
    }

    @Test
    fun `returns null when the email candidate has expired`() {
        every { searchMissionEmailCandidatesDynamoDataProvider.get(retailerToken, MISSION_TOKEN) } returns
            candidate(expirationAfter = NOW)

        assertThat(resolver.resolve(retailerSessionData, MISSION_TOKEN)).isNull()
    }

    @Test
    fun `returns null when neither the live mission nor an email candidate exists`() {
        assertThat(resolver.resolve(retailerSessionData, MISSION_TOKEN)).isNull()
    }

    private fun candidate(expirationAfter: Instant): SearchMissionEmailCandidate = SearchMissionEmailCandidate(
        retailerToken = retailerToken,
        missionToken = MISSION_TOKEN,
        missionSummary = "Summer candles",
        basisQueries = listOf("candles", "summer decor"),
        newQueries = listOf("citronella candles", "outdoor lanterns"),
        productTokens = listOf("p_1", "p_2"),
        computedAt = NOW.minus(Duration.ofDays(10)),
        status = Status.SENT,
        sentAt = NOW.minus(Duration.ofDays(9)),
        expirationAfter = expirationAfter,
    )
}

package com.faire.layout.search

import com.faire.common.TokenType.RETAILER
import com.faire.common.toToken
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.core.time.TestClock
import com.faire.layout.search.SearchMissionEmailCandidateOutcomeMetric.Labels.OUTCOME
import com.faire.layout.search.SearchMissionEmailCandidateOutcomeMetric.Outcome
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider.SearchMissionEmailCandidate.Status
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.proto.data.CalibratedRankingScore
import com.faire.proto.data.CalibratedRankingScores
import com.faire.proto.data.RpcProduct
import com.faire.proto.data.SearchProductsRpcSduiResponse
import com.faire.search.producers.MissionExecutionProducerGraph
import com.faire.search.producers.MissionSearchQuery
import com.faire.search.producers.MissionSearchResult
import io.mockk.every
import io.mockk.mockk
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import java.time.Duration
import java.time.Instant
import org.joda.time.Instant as JodaInstant

private val NOW = Instant.parse("2026-10-21T00:00:00Z")

@TagProductArea(ProductArea.SEARCH)
@ExtendWith(TestMetricsExtension::class)
internal class SearchMissionEmailCandidateJobHandlerTest {
    private val retailerToken = "r_test".toToken<RETAILER>()
    private val mission = SearchMission(
        missionToken = "sm_1",
        missionSummary = "Boxed chocolate gifts",
        productToken = "p_1",
        basisQueries = listOf("chocolate"),
        newQueries = listOf("truffles", "chocolate box"),
    )
    private val searchedQueries = mutableListOf<List<MissionSearchQuery>>()
    private val updatedStatuses = mutableListOf<Triple<String, Status, Instant?>>()
    private val writtenCandidates = mutableListOf<SearchMissionEmailCandidate>()
    private var missions = listOf(mission)
    private var existingCandidates = listOf<SearchMissionEmailCandidate>()
    private var searchResults = listOf(missionResult((1..15).map { "p_$it" }))

    private val searchMissionsDynamoBackedDataProvider = mockk<SearchMissionsDynamoBackedDataProvider> {
        every { invalidateCache(retailerToken) } returns Unit
        every { getMissions(retailerToken) } answers { missions }
    }
    private val candidatesDynamoDataProvider = mockk<SearchMissionEmailCandidatesDynamoDataProvider> {
        every { getCandidates(retailerToken) } answers { existingCandidates }
        every { putIfAbsent(any()) } answers {
            writtenCandidates += firstArg<SearchMissionEmailCandidate>()
            true
        }
        every { updateStatusIfPending(any(), any(), any()) } answers {
            updatedStatuses += Triple(firstArg<SearchMissionEmailCandidate>().missionToken, secondArg(), thirdArg())
        }
    }
    private val missionExecutionProducerGraph = mockk<MissionExecutionProducerGraph> {
        every { produce(any(), any(), any()) } answers {
            searchedQueries += firstArg<List<MissionSearchQuery>>()
            searchResults
        }
    }
    private val sentCandidates = mutableListOf<List<SearchMissionEmailCandidate>>()
    private val searchMissionEmailSendService = mockk<SearchMissionEmailSendService> {
        every { send(retailerToken, any()) } answers {
            sentCandidates += secondArg<List<SearchMissionEmailCandidate>>()
        }
    }
    private val handler = SearchMissionEmailCandidateJobHandler(
        searchMissionsDynamoBackedDataProvider = searchMissionsDynamoBackedDataProvider,
        searchMissionEmailCandidatesDynamoDataProvider = candidatesDynamoDataProvider,
        missionExecutionProducerGraph = missionExecutionProducerGraph,
        searchMissionEmailSendService = searchMissionEmailSendService,
        clock = TestClock(JodaInstant(NOW.toEpochMilli())),
    )

    @Test
    fun `writes a pending candidate with the top 12 products searched with the retailer and top K override`() {
        val jobRun = handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(writtenCandidates).containsExactly(
            SearchMissionEmailCandidate(
                retailerToken = retailerToken,
                missionToken = "sm_1",
                missionSummary = "Boxed chocolate gifts",
                basisQueries = listOf("chocolate"),
                newQueries = listOf("truffles", "chocolate box"),
                productTokens = (1..12).map { "p_$it" },
                computedAt = NOW,
                status = SearchMissionEmailCandidate.Status.PENDING,
                sentAt = null,
                expirationAfter = NOW.plus(Duration.ofDays(7)),
            ),
        )
        val queries = searchedQueries.single()
        assertThat(queries.map { it.query }).containsExactly("truffles", "chocolate box")
        assertThat(queries).allSatisfy { query ->
            assertThat(query.retailerToken).isEqualTo(retailerToken)
            assertThat(query.retrievalTopKOverride).isEqualTo(100)
        }
        assertThatMetric(SearchMissionEmailCandidateSearchRpcsMetric).withLabels().hasCountOf(1L).hasSumValueOf(2)
        assertOnlyOutcome(Outcome.CANDIDATE_WRITTEN)
    }

    @Test
    fun `skips the job without searching when every mission already has a candidate`() {
        existingCandidates = listOf(existingCandidate("sm_1", SearchMissionEmailCandidate.Status.SENT))

        val jobRun = handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(searchedQueries).isEmpty()
        assertThat(writtenCandidates).isEmpty()
    }

    @Test
    fun `only searches missions without an existing candidate`() {
        missions = listOf(mission, mission.copy(missionToken = "sm_2", newQueries = listOf("vases")))
        existingCandidates = listOf(existingCandidate("sm_1", SearchMissionEmailCandidate.Status.SENT))

        handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(searchedQueries.flatten().map { it.missionToken }).containsExactly("sm_2")
        assertThat(writtenCandidates.map { it.missionToken }).containsExactly("sm_2")
    }

    @Test
    fun `sends the email with the candidates written by this run`() {
        missions = listOf(mission, mission.copy(missionToken = "sm_2"))

        handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(sentCandidates.single()).isEqualTo(writtenCandidates)
        assertThat(sentCandidates.single().map { it.missionToken }).containsExactly("sm_1", "sm_2")
    }

    @Test
    fun `sends still-pending candidates from earlier runs before the newly written ones`() {
        missions = listOf(mission, mission.copy(missionToken = "sm_pending"))
        existingCandidates = listOf(
            existingCandidate("sm_pending", SearchMissionEmailCandidate.Status.PENDING),
            existingCandidate("sm_sent", SearchMissionEmailCandidate.Status.SENT),
            existingCandidate("sm_expired", SearchMissionEmailCandidate.Status.PENDING).copy(expirationAfter = NOW),
        )

        handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(sentCandidates.single().map { it.missionToken }).containsExactly("sm_pending", "sm_1")
    }

    @Test
    fun `marks pending candidates for missions the retailer no longer has SKIPPED instead of sending them`() {
        existingCandidates = listOf(existingCandidate("sm_gone", SearchMissionEmailCandidate.Status.PENDING))

        handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(updatedStatuses).containsExactly(Triple("sm_gone", Status.SKIPPED, null))
        assertThat(sentCandidates.single().map { it.missionToken }).containsExactly("sm_1")
    }

    @Test
    fun `sends still-pending candidates when there are no new missions`() {
        existingCandidates = listOf(existingCandidate("sm_1", SearchMissionEmailCandidate.Status.PENDING))

        val jobRun = handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(searchedQueries).isEmpty()
        assertThat(sentCandidates.single()).isEqualTo(existingCandidates)
    }

    @Test
    fun `propagates a send failure after writing the candidates`() {
        val sendError = IllegalStateException("braze down")
        every { searchMissionEmailSendService.send(any(), any()) } throws sendError

        assertThatThrownBy { handler.handle(SearchMissionEmailCandidateJob(retailerToken)) }.isSameAs(sendError)

        assertThat(writtenCandidates.map { it.missionToken }).containsExactly("sm_1")
    }

    @Test
    fun `records a duplicate when the conditional put loses the race`() {
        every { candidatesDynamoDataProvider.putIfAbsent(any()) } returns false

        val jobRun = handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(sentCandidates.single()).isEmpty()
        assertOnlyOutcome(Outcome.CANDIDATE_SKIPPED_DUPLICATE)
    }

    @Test
    fun `writes nothing when the blend is empty`() {
        searchResults = listOf(missionResult(listOf()))

        val jobRun = handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(writtenCandidates).isEmpty()
        assertOnlyOutcome(Outcome.CANDIDATE_SKIPPED_EMPTY)
    }

    @Test
    fun `retries without searching remaining missions when a candidate write fails`() {
        missions = listOf(mission, mission.copy(missionToken = "sm_2"))
        every { candidatesDynamoDataProvider.putIfAbsent(any()) } throws IllegalStateException("dynamo down")

        val jobRun = handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(searchedQueries.flatten().map { it.missionToken }.distinct()).containsExactly("sm_1")
        assertThat(sentCandidates).isEmpty()
        assertThatMetric(SearchMissionEmailCandidateSearchRpcsMetric).withLabels().hasCountOf(1L).hasSumValueOf(2)
        assertOnlyOutcome(Outcome.CANDIDATE_WRITE_FAILED)
    }

    @Test
    fun `retries and records a search failure when the mission search throws`() {
        every { missionExecutionProducerGraph.produce(any(), any(), any()) } throws IllegalStateException("search down")

        val jobRun = handler.handle(SearchMissionEmailCandidateJob(retailerToken))

        assertThat(jobRun.state).isEqualTo(RunState.RETRY)
        assertThat(writtenCandidates).isEmpty()
        assertOnlyOutcome(Outcome.CANDIDATE_SEARCH_FAILED)
    }

    private fun existingCandidate(
        missionToken: String,
        status: SearchMissionEmailCandidate.Status,
    ): SearchMissionEmailCandidate =
        SearchMissionEmailCandidate(
            retailerToken = retailerToken,
            missionToken = missionToken,
            missionSummary = "summary $missionToken",
            basisQueries = listOf("query"),
            newQueries = listOf(),
            productTokens = listOf("p_$missionToken"),
            computedAt = NOW.minus(Duration.ofDays(1)),
            status = status,
            sentAt = null,
            expirationAfter = NOW.plus(Duration.ofDays(6)),
        )

    private fun assertOnlyOutcome(outcome: Outcome) {
        assertThatMetric(SearchMissionEmailCandidateOutcomeMetric)
            .withLabels(OUTCOME withValue outcome)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun missionResult(productTokens: List<String>): MissionSearchResult = MissionSearchResult(
        query = "truffles",
        missionToken = mission.missionToken,
        missionSummary = mission.missionSummary,
        basisQueries = mission.basisQueries,
        requestId = "request",
        response = SearchProductsRpcSduiResponse(
            gridProducts = productTokens.map { RpcProduct(token = it) },
            calibratedRankingScores = CalibratedRankingScores(
                scores = productTokens.mapIndexed { index, token ->
                    CalibratedRankingScore(productToken = token, calibratedScore = 1.0 - index * 0.01)
                },
            ),
        ),
    )
}

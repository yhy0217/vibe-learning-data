package com.faire.search.events

import com.amazonaws.services.dynamodbv2.model.AttributeValue
import com.amazonaws.services.dynamodbv2.model.StreamRecord
import com.faire.common.Token
import com.faire.common.TokenType.RETAILER
import com.faire.core.jobqueue.JobPublisher
import com.faire.core.jobqueue.MqJob
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.observability.metrics.test.MetricAssert.Companion.assertThatMetric
import com.faire.core.observability.metrics.test.TestMetricsExtension
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_DYNAMO_EVENT_CONSUMER_260415
import com.faire.layout.LayoutServiceSetting.ENABLE_SEARCH_MISSIONS_EMAIL_CANDIDATES_261022
import com.faire.layout.search.SearchMissionEmailCandidateJob
import com.faire.layout.search.SearchMissionEmailCandidatesDynamoDataProvider
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider
import com.faire.layout.search.SearchMissionsDynamoBackedDataProvider.SearchMission
import com.faire.search.events.SearchMissionsDynamoChangeEventOutcomeMetric.Labels.OUTCOME
import com.faire.search.events.SearchMissionsDynamoChangeEventOutcomeMetric.Outcome
import com.faire.settings.Settings
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import io.mockk.verifyOrder
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith

private const val OLD_TTL = "1761091200"
private const val NEW_TTL = "1761177600"

@TagProductArea(ProductArea.SEARCH)
@ExtendWith(TestMetricsExtension::class)
internal class SearchMissionsDynamoChangeEventConsumerTest {

    private val settings = mockk<Settings> {
        every { get(any<Token<RETAILER>>(), ENABLE_SEARCH_MISSIONS_DYNAMO_EVENT_CONSUMER_260415) } returns true
        every { get(any<Token<RETAILER>>(), ENABLE_SEARCH_MISSIONS_EMAIL_CANDIDATES_261022) } returns true
    }
    private var currentMissionTokens = listOf<String>()
    private val searchMissionsDynamoBackedDataProvider = mockk<SearchMissionsDynamoBackedDataProvider>(relaxUnitFun = true) {
        every { getMissions(any()) } answers { currentMissionTokens.map { buildMission(it) } }
    }
    private val searchMissionEmailCandidatesDynamoDataProvider = mockk<SearchMissionEmailCandidatesDynamoDataProvider> {
        every { getExistingMissionTokens(any()) } returns setOf()
    }
    private val publishedJobs = mutableListOf<MqJob>()
    private val jobPublisher = mockk<JobPublisher> {
        every { publish(any<MqJob>()) } answers { publishedJobs += firstArg<MqJob>() }
    }

    private val consumer = SearchMissionsDynamoChangeEventConsumer(
        settings = settings,
        searchMissionsDynamoBackedDataProvider = searchMissionsDynamoBackedDataProvider,
        searchMissionEmailCandidatesDynamoDataProvider = searchMissionEmailCandidatesDynamoDataProvider,
        jobPublisher = jobPublisher,
    )

    private val retailerToken = Token.valueOf<RETAILER>("r_test")

    @Test
    fun `feature toggle gates entire flow`() {
        every { settings.get(retailerToken, ENABLE_SEARCH_MISSIONS_DYNAMO_EVENT_CONSUMER_260415) } returns false

        consumer.consume(buildEvent(oldMissionTokens = null, newMissionTokens = listOf("sm_1")))

        verify(exactly = 0) { searchMissionsDynamoBackedDataProvider.invalidateCache(any()) }
        verify(exactly = 0) { searchMissionsDynamoBackedDataProvider.getMissions(any()) }
        assertThat(publishedJobs).isEmpty()
    }

    @Test
    fun `invalidates mission list cache before fetching missions`() {
        consumer.consume(buildEvent(oldMissionTokens = listOf("sm_1"), newMissionTokens = listOf("sm_1", "sm_2")))

        verifyOrder {
            searchMissionsDynamoBackedDataProvider.invalidateCache(retailerToken)
            searchMissionsDynamoBackedDataProvider.getMissions(retailerToken)
        }
    }

    @Test
    fun `publishes one candidate job for a retailer with a new mission`() {
        every { searchMissionEmailCandidatesDynamoDataProvider.getExistingMissionTokens(retailerToken) } returns
            setOf("sm_1")

        consumer.consume(buildEvent(oldMissionTokens = listOf("sm_1"), newMissionTokens = listOf("sm_1", "sm_2")))

        assertPublishedOneJobForRetailer()
        assertOnlyOutcome(Outcome.JOB_PUBLISHED)
    }

    @Test
    fun `publishes a candidate job for an inserted item`() {
        consumer.consume(buildEvent(oldMissionTokens = null, newMissionTokens = listOf("sm_1")))

        assertPublishedOneJobForRetailer()
        assertOnlyOutcome(Outcome.JOB_PUBLISHED)
    }

    @Test
    fun `skips when mission tokens are unchanged`() {
        consumer.consume(buildEvent(oldMissionTokens = listOf("sm_1", "sm_2"), newMissionTokens = listOf("sm_2", "sm_1")))

        verify { searchMissionsDynamoBackedDataProvider.invalidateCache(retailerToken) }
        verify(exactly = 0) { searchMissionsDynamoBackedDataProvider.getMissions(any()) }
        verify(exactly = 0) { searchMissionEmailCandidatesDynamoDataProvider.getExistingMissionTokens(any()) }
        assertThat(publishedJobs).isEmpty()
        assertOnlyOutcome(Outcome.EVENT_SKIPPED_UNCHANGED)
    }

    @Test
    fun `skips when all missions already have candidates`() {
        every { searchMissionEmailCandidatesDynamoDataProvider.getExistingMissionTokens(retailerToken) } returns
            setOf("sm_1", "sm_2")

        consumer.consume(buildEvent(oldMissionTokens = listOf("sm_1"), newMissionTokens = listOf("sm_1", "sm_2")))

        assertThat(publishedJobs).isEmpty()
        assertOnlyOutcome(Outcome.EVENT_SKIPPED_NO_NEW_MISSIONS)
    }

    @Test
    fun `skips when missions are only removed`() {
        consumer.consume(buildEvent(oldMissionTokens = listOf("sm_1", "sm_2"), newMissionTokens = listOf()))

        assertThat(publishedJobs).isEmpty()
        assertOnlyOutcome(Outcome.EVENT_SKIPPED_NO_NEW_MISSIONS)
    }

    @Test
    fun `skips when the email candidates setting is off`() {
        every { settings.get(retailerToken, ENABLE_SEARCH_MISSIONS_EMAIL_CANDIDATES_261022) } returns false

        consumer.consume(buildEvent(oldMissionTokens = null, newMissionTokens = listOf("sm_1")))

        verify { searchMissionsDynamoBackedDataProvider.invalidateCache(retailerToken) }
        verify(exactly = 0) { searchMissionsDynamoBackedDataProvider.getMissions(any()) }
        verify(exactly = 0) { searchMissionEmailCandidatesDynamoDataProvider.getExistingMissionTokens(any()) }
        assertThat(publishedJobs).isEmpty()
        assertOnlyOutcome(Outcome.EVENT_SKIPPED_SETTING_OFF)
    }

    @Test
    fun `records a failure but keeps the invalidation when fetching missions throws`() {
        every { searchMissionsDynamoBackedDataProvider.getMissions(retailerToken) } throws
            IllegalStateException("dynamo down")

        consumer.consume(buildEvent(oldMissionTokens = null, newMissionTokens = listOf("sm_1")))

        verify { searchMissionsDynamoBackedDataProvider.invalidateCache(retailerToken) }
        assertThat(publishedJobs).isEmpty()
        assertOnlyOutcome(Outcome.EMAIL_PATH_FAILED)
    }

    @Test
    fun `invalidation still succeeds and records a failure when the publish throws`() {
        every { jobPublisher.publish(any<MqJob>()) } throws IllegalStateException("sqs down")

        consumer.consume(buildEvent(oldMissionTokens = null, newMissionTokens = listOf("sm_1")))

        verify { searchMissionsDynamoBackedDataProvider.invalidateCache(retailerToken) }
        assertOnlyOutcome(Outcome.EMAIL_PATH_FAILED)
    }

    private fun assertPublishedOneJobForRetailer() {
        assertThat(publishedJobs).singleElement()
            .isInstanceOfSatisfying(SearchMissionEmailCandidateJob::class.java) {
                assertThat(it.retailerToken()).isEqualTo(retailerToken)
            }
    }

    private fun assertOnlyOutcome(outcome: Outcome) {
        assertThatMetric(SearchMissionsDynamoChangeEventOutcomeMetric)
            .withLabels(OUTCOME withValue outcome)
            .hasCountOf(1)
            .recordedNoOtherMetrics()
    }

    private fun buildEvent(
        oldMissionTokens: List<String>?,
        newMissionTokens: List<String>,
    ): SearchMissionsDynamoChangeEvent {
        currentMissionTokens = newMissionTokens
        val event = SearchMissionsDynamoChangeEvent()
        event.dynamodb = StreamRecord()
        event.dynamodb.keys = mutableMapOf(
            "retailer_token" to AttributeValue().withS(retailerToken.id),
        )
        event.dynamodb.oldImage = oldMissionTokens?.let { buildImage(missionTokens = it, ttl = OLD_TTL) }
        event.dynamodb.newImage = buildImage(missionTokens = newMissionTokens, ttl = NEW_TTL)
        return event
    }

    private fun buildImage(missionTokens: List<String>, ttl: String): Map<String, AttributeValue> = mapOf(
        "missions" to AttributeValue().withL(
            missionTokens.map { missionToken ->
                AttributeValue().withM(
                    mapOf(
                        "mission_token" to AttributeValue().withS(missionToken),
                        "mission_summary" to AttributeValue().withS(buildMission(missionToken).missionSummary),
                    ),
                )
            },
        ),
        "ttl" to AttributeValue().withN(ttl),
    )

    private fun buildMission(missionToken: String): SearchMission = SearchMission(
        missionToken = missionToken,
        missionSummary = "Summary for $missionToken",
        productToken = "p_1",
        basisQueries = listOf(),
        newQueries = listOf(),
    )
}

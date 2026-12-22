package com.faire.shop_integration.faire.brand.entity_resolution

import com.faire.api.isInstanceOf
import com.faire.common.Token
import com.faire.common.TokenType.BRAND_ENTITY_RESOLUTION_REQUEST
import com.faire.common.TokenType.RETAILER_POS_BRAND_LINK
import com.faire.core.jobqueue.JobHandler
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Transactor
import com.faire.persistence.WriteSession
import com.faire.persistence.load
import com.faire.persistence.migrations.TestDatabaseResetter
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.testers.ShopifySalesChannelBrandLinkTesterBuilder
import com.google.gson.Gson
import com.google.inject.Provider
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.assertj.core.api.Assertions.assertThatThrownBy
import org.joda.time.DateTime
import org.joda.time.DateTimeZone
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val SHOPIFY_OPTION_COUNT = 3
private const val FAIRE_OPTION_COUNT = 5
private const val UNKNOWN_RUN_ID = "unknown_run_id"

@MiskTest(startService = false)
@TagProductArea(ProductArea.BRAND_SHOPIFY_SETUP)
internal class EntityResolutionRunFinishedJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var databaseResetter: TestDatabaseResetter

    @Inject
    private lateinit var shopifySalesChannelBrandLinkTesterBuilder: Provider<ShopifySalesChannelBrandLinkTesterBuilder>

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var requestFactory: DbBrandEntityResolutionRequest.Factory

    @Inject
    private lateinit var requestStateFactory: DbBrandEntityResolutionRequestState.Factory

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var gson: Gson

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var handler: EntityResolutionRunFinishedJobHandler

    private lateinit var brandLinkToken: Token<RETAILER_POS_BRAND_LINK>
    private lateinit var requestToken: Token<BRAND_ENTITY_RESOLUTION_REQUEST>
    private lateinit var runId: String

    @BeforeEach
    fun setUp() {
        databaseResetter.resetDatabase()
        val brandsPosTester = shopifySalesChannelBrandLinkTesterBuilder.get().buildBrandTester()
        val brandLinkId = brandsPosTester.getBrandLinkId()
        brandLinkToken = brandsPosTester.brandLinkToken!!
        jobPublisher.runJobs(false)
        transactor.callPrimary { session ->
            val dbRequest = requestFactory.create(
                session = session,
                dbBrandLink = session.load(brandLinkId),
                scheduledAt = DateTime(2026, 11, 12, 9, 30, DateTimeZone.UTC),
                shopifyOptionCount = SHOPIFY_OPTION_COUNT,
                faireOptionCount = FAIRE_OPTION_COUNT,
            )
            requestStateFactory.create(session, dbRequest)
            requestToken = dbRequest.token
            runId = dbRequest.runId
        }
    }

    @Test
    fun `pending request is marked entity resolution completed with results received now`() {
        val jobRun = handle(runId)

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        with(findState()) {
            assertThat(status).isEqualTo(BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED)
            assertThat(resultsReceivedAt!!.millis).isEqualTo(clock.currentTimeMillis())
        }
    }

    @Test
    fun `completing the request publishes the first product processor job`() {
        handle(runId)

        assertThat(jobPublisher.publishedJobs<LinkOrImportEntityResolutionMatchesJob>()).containsExactly(
            LinkOrImportEntityResolutionMatchesJob(
                brandLinkToken = brandLinkToken,
                requestToken = requestToken,
                lastSortKey = null,
            ),
        )
    }

    @Test
    fun `a request that is not completed publishes no product processor job`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106, false)

        handle(runId)

        assertThat(jobPublisher.publishedJobs<LinkOrImportEntityResolutionMatchesJob>()).isEmpty()
    }

    @Test
    fun `duplicate message after completion is acknowledged without changing the state`() {
        handle(runId)
        val firstResultsReceivedAt = findState().resultsReceivedAt!!
        clock.advance(Duration.ofMinutes(5))

        val jobRun = handle(runId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Entity resolution request is ENTITY_RESOLUTION_COMPLETED, not PENDING.")
        with(findState()) {
            assertThat(status).isEqualTo(BrandEntityResolutionRequestStatus.ENTITY_RESOLUTION_COMPLETED)
            assertThat(resultsReceivedAt!!.millis).isEqualTo(firstResultsReceivedAt.millis)
        }
    }

    @Test
    fun `cancelled request is acknowledged without changing the state`() {
        transactor.callPrimary { session ->
            val dbState = loadDbState(session)
            dbState.status = BrandEntityResolutionRequestStatus.CANCELLED
            session.update(dbState)
        }

        val jobRun = handle(runId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("Entity resolution request is CANCELLED, not PENDING.")
        assertStateUnchanged(BrandEntityResolutionRequestStatus.CANCELLED)
    }

    @Test
    fun `unknown run id skips the job`() {
        assertThatThrownBy { handle(UNKNOWN_RUN_ID) }
            .isInstanceOf<JobHandler.SkipJobException>()
            .hasMessage("Entity resolution request not found for run ID: $UNKNOWN_RUN_ID")
        assertStateUnchanged(BrandEntityResolutionRequestStatus.PENDING)
    }

    @Test
    fun `toggle off for the brand is acknowledged without changing the state`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106, false)

        val jobRun = handle(runId)

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobRun.message).isEqualTo("ENABLE_SHOPIFY_ENTITY_RESOLUTION_MATCHING_261106 is off for this brand.")
        assertStateUnchanged(BrandEntityResolutionRequestStatus.PENDING)
    }

    @Test
    fun `snake case json body from data science deserializes into the job`() {
        val body = """{"run_id":"$runId"}"""

        val job = gson.fromJson(body, EntityResolutionRunFinishedJob::class.java)

        assertThat(job).isEqualTo(EntityResolutionRunFinishedJob(runId = runId))
    }

    private fun handle(jobRunId: String): JobRun {
        return handler.handle(EntityResolutionRunFinishedJob(runId = jobRunId))
    }

    private fun assertStateUnchanged(expectedStatus: BrandEntityResolutionRequestStatus) {
        with(findState()) {
            assertThat(status).isEqualTo(expectedStatus)
            assertThat(resultsReceivedAt).isNull()
        }
    }

    private fun findState(): StateSnapshot {
        return transactor.callPrimary { session ->
            val dbState = loadDbState(session)
            StateSnapshot(status = dbState.status, resultsReceivedAt = dbState.resultsReceivedAt)
        }
    }

    private fun loadDbState(session: WriteSession): DbBrandEntityResolutionRequestState {
        return BrandEntityResolutionRequestStateQueries.singleOrNullByRequestToken(session, requestToken)!!
    }
}

private data class StateSnapshot(
    val status: BrandEntityResolutionRequestStatus,
    val resultsReceivedAt: DateTime?,
)

package com.faire.shop_integration.syncpos.shopify.selling_plan

import com.faire.common.Token
import com.faire.common.TokenType.RETAILER_POS_LINK
import com.faire.core.jobqueue.JobLocker
import com.faire.core.jobqueue.JobRun
import com.faire.core.jobqueue.RunState
import com.faire.core.logging.TagProductArea
import com.faire.core.logging.proto.ProductArea
import com.faire.core.time.TestClock
import com.faire.jobqueue.TestJobPublisher
import com.faire.persistence.Id
import com.faire.persistence.Transactor
import com.faire.persistence.load
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110
import com.faire.shop_integration.PreorderSignalSource
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.time.Duration

private const val REFETCH_BATCH_SIZE = 50
private const val FIRST_DUE_VARIANT_EXTERNAL_ID = 900_000L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyBrandSellingPlanRefetchJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: ShopifyBrandSellingPlanRefetchJobHandler

    @Inject
    private lateinit var refetchRequestPersistor: ShopifySellingPlanRefetchRequestPersistor

    @Inject
    private lateinit var jobLocker: JobLocker

    @Inject
    private lateinit var transactor: Transactor

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        val onboarded = helper.onboardSalesChannelBrand()
        posLinkToken = onboarded.posLinkToken
        posLinkId = onboarded.posLinkId
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.PREORDER_APP)
        jobPublisher.runJobs(false)
        jobPublisher.clearAllJobs()
        sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.set(0)
    }

    @Test
    fun `with selling plan sync off the job is skipped without asking Shopify`() {
        createDueRequests(variantExternalIds = setOf("101"))
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        val jobRun = handle()

        assertThat(jobRun.state).isEqualTo(RunState.SKIPPED)
        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
        with(helper.findSellingPlanRefetchRequestsForOption(posLinkId, "101").single()) {
            assertThat(status).isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
            assertThat(attemptCount).isEqualTo(0)
        }
    }

    @Test
    fun `a brand link that is still linking refetches without preorder sync with selling plans selected`() {
        createDueRequests(variantExternalIds = setOf("101"))
        helper.savePreorderSignalSources(posLinkId, PreorderSignalSource.Source.TAGS)
        helper.moveBrandLinkToLinking(posLinkId)

        val jobRun = handle()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, "101").single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
    }

    @Test
    fun `due requests are refetched and no follow-up job is published when none remain`() {
        createDueRequests(variantExternalIds = setOf("101"))

        val jobRun = handle()

        assertThat(jobRun.state).isEqualTo(RunState.DONE)
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, "101").single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
        assertThat(jobPublisher.takePublishedJobs<ShopifyBrandSellingPlanRefetchJob>()).isEmpty()
    }

    @Test
    fun `more due requests than the batch size publish a follow-up job that finishes the rest`() {
        val variantExternalIds = List(REFETCH_BATCH_SIZE + 1) { index -> (FIRST_DUE_VARIANT_EXTERNAL_ID + index).toString() }
        createDueRequests(variantExternalIds = variantExternalIds.toSet())

        handle()

        val followUpJob = jobPublisher.takePublishedJobs<ShopifyBrandSellingPlanRefetchJob>().single()
        assertThat(followUpJob.posLinkToken).isEqualTo(posLinkToken)

        handle(followUpJob)

        assertThat(variantExternalIds.map { externalId -> helper.findSellingPlanRefetchRequestsForOption(posLinkId, externalId).single().status })
            .containsOnly(ShopifySellingPlanRefetchRequestStatus.SUCCEEDED)
        assertThat(jobPublisher.takePublishedJobs<ShopifyBrandSellingPlanRefetchJob>()).isEmpty()
    }

    @Test
    fun `a job for a link whose refetch lock is held retries without asking Shopify`() {
        createDueRequests(variantExternalIds = setOf("101"))

        jobLocker.getLockAndDoWork(lockName = ShopifySellingPlanRefetchLock.lockName(posLinkToken)) {
            assertThat(handle().state).isEqualTo(RunState.RETRY)
            JobRun.done()
        }

        assertThat(sellingPlanGroupsGraphQLClient.variantGroupIdsFetchCalls.get()).isEqualTo(0)
        assertThat(helper.findSellingPlanRefetchRequestsForOption(posLinkId, "101").single().status)
            .isEqualTo(ShopifySellingPlanRefetchRequestStatus.PENDING)
    }

    private fun createDueRequests(variantExternalIds: Set<String>) {
        val optionIdsByExternalId = helper.createProduct(posLinkId, "100", variantExternalIds)
        transactor.callPrimary { session ->
            refetchRequestPersistor.recordFailedFetch(
                session = session,
                dbPosLink = session.load(posLinkId),
                dbProductOptions = optionIdsByExternalId.values.map { optionId -> session.load(optionId) },
                failure = IllegalStateException("Selling plan fetch failed"),
            )
        }
        clock.advance(Duration.ofMinutes(30))
    }

    private fun handle(job: ShopifyBrandSellingPlanRefetchJob = ShopifyBrandSellingPlanRefetchJob(posLinkToken = posLinkToken)): JobRun {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            handler.handleInTokenScope(job)
        }
    }
}

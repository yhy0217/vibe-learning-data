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
import com.faire.settings.SettingsMutator
import com.faire.settings.ShopIntegrationSetting.ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110
import com.faire.shop_integration.syncpos.PosLinkScoping
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
import com.faire.test.shop_integration.clients.shopify.FakeGraphQLKtorClient
import com.faire.test.shop_integration.clients.shopify.FakeSellingPlanGroupsGraphQLClient
import jakarta.inject.Inject
import misk.testing.MiskTest
import misk.testing.MiskTestModule
import org.assertj.core.api.Assertions.assertThat
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

private const val PAGE_SIZE = 200
private const val FULL_PAGE_PULL_DELAY_MILLIS = 800_000L

@MiskTest(startService = true)
@TagProductArea(ProductArea.PREORDERS)
internal class ShopifyPullNewSellingPlanGroupsJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: ShopifyPullNewSellingPlanGroupsJobHandler

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var jobLocker: JobLocker

    @Inject
    private lateinit var clock: TestClock

    @Inject
    private lateinit var sellingPlanGroupsGraphQLClient: FakeSellingPlanGroupsGraphQLClient

    @Inject
    private lateinit var helper: ShopifySellingPlanGroupSyncTestHelper

    @Inject
    private lateinit var settingsMutator: SettingsMutator

    private lateinit var posLinkToken: Token<RETAILER_POS_LINK>
    private lateinit var posLinkId: Id<DbPosLink>

    @BeforeEach
    fun setUp() {
        val onboarded = helper.onboardSalesChannelBrand()
        posLinkToken = onboarded.posLinkToken
        posLinkId = onboarded.posLinkId
        jobPublisher.immediatelyProcessJobsWithZeroDelay = false
    }

    @Test
    fun `a full page publishes the next page from the Shopify cursor once its pulls are due, and the last page stops`() {
        repeat(PAGE_SIZE + 1) { helper.addSellingPlanGroupOnShopify() }

        val firstRun = runPage(ShopifyPullNewSellingPlanGroupsJob(posLinkToken = posLinkToken))
        val nextPage = jobPublisher.getDelayedJobsByType<ShopifyPullNewSellingPlanGroupsJob>().single()
        jobPublisher.clearDelayedJobQueue()
        val lastRun = runPage(nextPage.job)

        assertThat(firstRun.state).isEqualTo(RunState.DONE)
        assertThat(nextPage.job).isEqualTo(
            ShopifyPullNewSellingPlanGroupsJob(posLinkToken = posLinkToken, lastFetchedShopifyGroupCursor = "2"),
        )
        assertThat(nextPage.publishAt.millis - clock.currentTimeMillis()).isEqualTo(FULL_PAGE_PULL_DELAY_MILLIS)
        assertThat(lastRun.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.getDelayedJobsByType<ShopifyPullNewSellingPlanGroupsJob>()).isEmpty()
        assertThat(jobPublisher.getDelayedJobsByType<ShopifySellingPlanGroupPullerJob>()).hasSize(1)
    }

    @Test
    fun `retries while its own page lock is held and runs while the existing-groups page lock is held`() {
        helper.addSellingPlanGroupOnShopify()
        val job = ShopifyPullNewSellingPlanGroupsJob(posLinkToken = posLinkToken)

        val runWithOwnLockHeld = runPageWhileLockHeld(
            lockName = ShopifySellingPlanGroupPullPageLock.newGroupsLockName(posLinkToken),
            job = job,
        )
        val runWithOtherLockHeld = runPageWhileLockHeld(
            lockName = ShopifySellingPlanGroupPullPageLock.existingGroupsLockName(posLinkToken),
            job = job,
        )

        assertThat(runWithOwnLockHeld.state).isEqualTo(RunState.RETRY)
        assertThat(runWithOtherLockHeld.state).isEqualTo(RunState.DONE)
        assertThat(sellingPlanGroupsGraphQLClient.groupListFetchCalls.get()).isEqualTo(1)
    }

    @Test
    fun `skips when the Shopify token is missing the scopes to read selling plans`() {
        sellingPlanGroupsGraphQLClient.throwOnGroupListFetch = FakeGraphQLKtorClient.FakeGraphQLAccessDeniedError(
            requiredAccess = "`read_products` access scope.",
            field = "sellingPlanGroups",
        )

        val run = runPage(ShopifyPullNewSellingPlanGroupsJob(posLinkToken = posLinkToken))

        assertThat(run.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.getDelayedJobsByType<ShopifyPullNewSellingPlanGroupsJob>()).isEmpty()
    }

    @Test
    fun `a brand with selling plan sync off skips without calling Shopify`() {
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        val run = runPage(ShopifyPullNewSellingPlanGroupsJob(posLinkToken = posLinkToken))

        assertThat(run.state).isEqualTo(RunState.SKIPPED)
        assertThat(sellingPlanGroupsGraphQLClient.groupListFetchCalls.get()).isEqualTo(0)
    }

    private fun runPage(job: ShopifyPullNewSellingPlanGroupsJob): JobRun {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            handler.handleInTokenScope(job)
        }
    }

    private fun runPageWhileLockHeld(lockName: String, job: ShopifyPullNewSellingPlanGroupsJob): JobRun {
        var run: JobRun? = null
        jobLocker.getLockAndDoWork(
            lockName = lockName,
            handleNotAcquired = { reason -> JobRun.abort(reason) },
        ) {
            run = runPage(job)
            JobRun.done()
        }
        return run!!
    }
}

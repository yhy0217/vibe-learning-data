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
import com.faire.shop_integration.syncpos.common.ExternalSellingPlanGroupId
import com.faire.shop_integration.syncpos.common.persistence.DbPosLink
import com.faire.test.shop_integration.TestBrandsShopifyModule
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
internal class ShopifyPullExistingSellingPlanGroupsJobHandlerTest {
    @MiskTestModule
    val module = TestBrandsShopifyModule()

    @Inject
    private lateinit var handler: ShopifyPullExistingSellingPlanGroupsJobHandler

    @Inject
    private lateinit var posLinkScoping: PosLinkScoping

    @Inject
    private lateinit var jobPublisher: TestJobPublisher

    @Inject
    private lateinit var jobLocker: JobLocker

    @Inject
    private lateinit var clock: TestClock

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
    fun `a full page publishes the next page after its last stored group once its pulls are due, and the last page stops`() {
        val externalIds = (1..PAGE_SIZE + 1).map { index -> "%03d".format(index) }
        helper.storeSellingPlanGroups(posLinkId, externalIds = externalIds)

        val firstRun = runPage(ShopifyPullExistingSellingPlanGroupsJob(posLinkToken = posLinkToken))
        val nextPage = jobPublisher.getDelayedJobsByType<ShopifyPullExistingSellingPlanGroupsJob>().single()
        jobPublisher.clearDelayedJobQueue()
        val lastRun = runPage(nextPage.job)

        assertThat(firstRun.state).isEqualTo(RunState.DONE)
        assertThat(nextPage.job).isEqualTo(
            ShopifyPullExistingSellingPlanGroupsJob(
                posLinkToken = posLinkToken,
                lastFetchedExistingGroupCursor = ExternalSellingPlanGroupId(externalIds[PAGE_SIZE - 1]),
            ),
        )
        assertThat(nextPage.publishAt.millis - clock.currentTimeMillis()).isEqualTo(FULL_PAGE_PULL_DELAY_MILLIS)
        assertThat(lastRun.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.getDelayedJobsByType<ShopifyPullExistingSellingPlanGroupsJob>()).isEmpty()
        assertThat(
            jobPublisher.getDelayedJobsByType<ShopifySellingPlanGroupPullerJob>()
                .map { delayedJob -> delayedJob.job.sellingPlanGroupExternalId.id },
        ).containsExactly(externalIds.last())
    }

    @Test
    fun `retries while its own page lock is held and runs while the new-groups page lock is held`() {
        helper.storeSellingPlanGroups(posLinkId, externalIds = listOf("1"))
        val job = ShopifyPullExistingSellingPlanGroupsJob(posLinkToken = posLinkToken)

        val runWithOwnLockHeld = runPageWhileLockHeld(
            lockName = ShopifySellingPlanGroupPullPageLock.existingGroupsLockName(posLinkToken),
            job = job,
        )
        val runWithOtherLockHeld = runPageWhileLockHeld(
            lockName = ShopifySellingPlanGroupPullPageLock.newGroupsLockName(posLinkToken),
            job = job,
        )

        assertThat(runWithOwnLockHeld.state).isEqualTo(RunState.RETRY)
        assertThat(runWithOtherLockHeld.state).isEqualTo(RunState.DONE)
        assertThat(jobPublisher.getDelayedJobsByType<ShopifySellingPlanGroupPullerJob>()).hasSize(1)
    }

    @Test
    fun `a brand with selling plan sync off skips and queues no pulls`() {
        helper.storeSellingPlanGroups(posLinkId, externalIds = listOf("1"))
        settingsMutator.writeSingleValue(ENABLE_SHOPIFY_SELLING_PLAN_SYNC_261110, false)

        val run = runPage(ShopifyPullExistingSellingPlanGroupsJob(posLinkToken = posLinkToken))

        assertThat(run.state).isEqualTo(RunState.SKIPPED)
        assertThat(jobPublisher.getDelayedJobsByType<ShopifySellingPlanGroupPullerJob>()).isEmpty()
    }

    private fun runPage(job: ShopifyPullExistingSellingPlanGroupsJob): JobRun {
        return posLinkScoping.inTokenScopedContext(posLinkToken, useReplica = false) {
            handler.handleInTokenScope(job)
        }
    }

    private fun runPageWhileLockHeld(lockName: String, job: ShopifyPullExistingSellingPlanGroupsJob): JobRun {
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
